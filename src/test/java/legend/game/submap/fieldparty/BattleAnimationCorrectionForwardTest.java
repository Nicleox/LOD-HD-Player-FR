package legend.game.submap.fieldparty;

import legend.core.gte.GsCOORDINATE2;
import legend.core.gte.ModelPart10;
import legend.game.combat.hd.BattleCalibrationFingerprint;
import legend.game.types.Keyframe0c;
import legend.game.types.Model124;
import org.joml.Matrix3f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

final class BattleAnimationCorrectionForwardTest {
  private static final String CHAR = "lavitz";
  private static final String SRC_SHA = "a".repeat(64);
  private static final String NATIVE_SHA = "b".repeat(64);
  private static final String WEAPON_SHA = "c".repeat(64);
  private static final String CAL_FP = "d".repeat(64);
  private static final String WEAPON_NAME = "spear";
  private static final int RIGHT_HAND_JOINT = 10;
  private static final int LEFT_HAND_JOINT = 20;

  private static BattleAnimationCorrection.RigSchema stubV3Rig() {
    final int joints = 40;
    final int[] order = new int[joints];
    final Matrix3f[] frames = new Matrix3f[joints];
    for(int i = 0; i < joints; i++) {
      order[i] = i;
      frames[i] = new Matrix3f();
    }
    return new BattleAnimationCorrection.RigSchema() {
      @Override public int joints() { return joints; }
      @Override public int bindVersion() { return 3; }
      @Override public int[] jointOrder() { return order; }
      @Override public int jointIndex(final String name) {
        if("RightHand".equals(name)) return RIGHT_HAND_JOINT;
        if("LeftHand".equals(name)) return LEFT_HAND_JOINT;
        return -1;
      }
      @Override public int parentOf(final int joint) { return joint - 1; }
      @Override public Vector3f pivotOf(final int joint) { return new Vector3f(); }
      @Override public float scale() { return 1000f; }
      @Override public String calibrationFingerprint() { return CAL_FP; }
      @Override public boolean importedCalibration() { return false; }
      @Override public Matrix3f[] frames() { return frames; }
    };
  }

  private static Model124 makeClipModel() {
    final Model124 m = new Model124("test-clip");
    m.modelParts_00 = new ModelPart10[2];
    for(int i = 0; i < 2; i++) {
      m.modelParts_00[i] = new ModelPart10();
      m.modelParts_00[i].coord2_04 = new GsCOORDINATE2();
    }
    m.keyframes_90 = new Keyframe0c[3][2];
    for(int k = 0; k < 3; k++) {
      for(int p = 0; p < 2; p++) {
        m.keyframes_90[k][p] = new Keyframe0c();
        m.keyframes_90[k][p].translate_06.set(k * 5f, p * 2f, 0f);
      }
    }
    m.partCount_98 = 2;
    m.totalFrames_9a = 6;
    m.currentKeyframe_94 = 1;
    m.subFrameIndex = 0;
    m.interpolationScale = 1.0f;
    m.remainingFrames_9e = 2;
    return m;
  }

  private static String correctionJson(final String clipSha, final String handJointField, final String keyframesArrayJson) {
    return "{\n"
      + "  \"version\": 1,\n"
      + "  \"format\": \"hd-pose-studio-correction\",\n"
      + "  \"domain\": \"battle\",\n"
      + "  \"character\": \"" + CHAR + "\",\n"
      + "  \"source_sha256\": \"" + SRC_SHA + "\",\n"
      + "  \"native_model_sha256\": \"" + NATIVE_SHA + "\",\n"
      + "  \"" + BattleCalibrationFingerprint.KEY + "\": \"" + CAL_FP + "\",\n"
      + "  \"weapon_name\": \"" + WEAPON_NAME + "\",\n"
      + "  \"weapon_sha256\": \"" + WEAPON_SHA + "\",\n"
      + "  \"scope\": \"WEAPON_ONLY\",\n"
      + handJointField
      + "  \"keyframe_count\": 3,\n"
      + "  \"total_frames\": 6,\n"
      + "  \"keyframe_fingerprint\": \"" + clipSha + "\",\n"
      + "  \"keyframes\": " + keyframesArrayJson + "\n"
      + "}\n";
  }

  @Test
  void mixedWorldAndHandRelativeCorrectionIsExcludedFromForwardLookahead(@TempDir final Path dir) throws Exception {
    final Model124 model = makeClipModel();
    final String clipSha = BattleAnimationCorrection.fingerprint(model.keyframes_90);
    final var rig = stubV3Rig();
    final var weapon = new BattleAnimationCorrection.WeaponIdentity(WEAPON_NAME, WEAPON_SHA);

    // 1. Pure HAND_RELATIVE correction -> allowed for forward lookahead
    final Path handOnlyFile = dir.resolve("hand-only.json");
    Files.writeString(handOnlyFile, correctionJson(clipSha,
      "  \"hand_joint\": \"RightHand\",\n",
      "[\n"
        + "    {\"key_pos\": 0.0, \"weapon_attach_mode\": \"HAND_RELATIVE\", \"hand_rel_pos_m\": [0.0, 0.05, 0.0], \"hand_rel_euler\": [0.0, 0.0, 0.0], \"pose\": {}},\n"
        + "    {\"key_pos\": 2.0, \"weapon_attach_mode\": \"HAND_RELATIVE\", \"hand_rel_pos_m\": [0.0, 0.05, 0.0], \"hand_rel_euler\": [0.0, 0.0, 0.0], \"pose\": {}}\n"
        + "  ]"));
    final BattleAnimationCorrection handOnly = BattleAnimationCorrection.load(handOnlyFile, rig, CHAR, SRC_SHA, NATIVE_SHA, weapon, false);
    final var handOnlyReplay = new BattleAnimationCorrection.Replay(List.of(handOnly), null);
    assertFalse(handOnlyReplay.hasWorldWeaponOrRootShift(model), "pure HAND_RELATIVE should remain eligible for forward lookahead");
    assertEquals(1.0f, handOnlyReplay.handRelativeWeight(model, RIGHT_HAND_JOINT), 1.0e-5f, "authored holder hand should have full weight");
    assertEquals(0.0f, handOnlyReplay.handRelativeWeight(model, LEFT_HAND_JOINT), 1.0e-5f, "non-authored holder hand must not get weight");

    // 2. WORLD-only correction -> excluded from forward lookahead
    final Path worldOnlyFile = dir.resolve("world-only.json");
    Files.writeString(worldOnlyFile, correctionJson(clipSha,
      "",
      "[\n"
        + "    {\"key_pos\": 1.0, \"has_weapon_pos\": true, \"has_weapon_rot\": true, \"pose\": {\"weapon\": {\"pos_m\": [0.1, 0.2, 0.3], \"euler\": [0.0, 0.0, 0.0]}}}\n"
        + "  ]"));
    final BattleAnimationCorrection worldOnly = BattleAnimationCorrection.load(worldOnlyFile, rig, CHAR, SRC_SHA, NATIVE_SHA, weapon, false);
    final var worldOnlyReplay = new BattleAnimationCorrection.Replay(List.of(worldOnly), null);
    assertTrue(worldOnlyReplay.hasWorldWeaponOrRootShift(model), "WORLD weapon correction must be excluded from forward lookahead");

    // 3. Mixed WORLD + HAND_RELATIVE correction -> MUST be excluded (hasWorldWeapon == true)
    final Path mixedFile = dir.resolve("mixed.json");
    Files.writeString(mixedFile, correctionJson(clipSha,
      "  \"hand_joint\": \"RightHand\",\n",
      "[\n"
        + "    {\"key_pos\": 0.0, \"weapon_attach_mode\": \"HAND_RELATIVE\", \"hand_rel_pos_m\": [0.0, 0.05, 0.0], \"hand_rel_euler\": [0.0, 0.0, 0.0], \"pose\": {}},\n"
        + "    {\"key_pos\": 1.0, \"has_weapon_pos\": true, \"has_weapon_rot\": true, \"pose\": {\"weapon\": {\"pos_m\": [0.1, 0.2, 0.3], \"euler\": [0.0, 0.0, 0.0]}}}\n"
        + "  ]"));
    final BattleAnimationCorrection mixed = BattleAnimationCorrection.load(mixedFile, rig, CHAR, SRC_SHA, NATIVE_SHA, weapon, false);
    assertTrue(mixed.hasHandRelative, "mixed correction has HAND_RELATIVE key");
    final var mixedReplay = new BattleAnimationCorrection.Replay(List.of(mixed), null);
    assertTrue(mixedReplay.hasWorldWeaponOrRootShift(model), "mixed WORLD + HAND_RELATIVE correction must be excluded from forward lookahead");
  }
}
