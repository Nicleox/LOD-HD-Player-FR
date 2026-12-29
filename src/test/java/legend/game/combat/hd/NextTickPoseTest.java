package legend.game.combat.hd;

import legend.core.gte.GsCOORDINATE2;
import legend.core.gte.MV;
import legend.core.gte.ModelPart10;
import legend.game.Graphics;
import legend.game.Models;
import legend.game.types.Keyframe0c;
import legend.game.types.Model124;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class NextTickPoseTest {
  private static final float EPS = 1.0e-4f;

  private static Model124 makeModel(final float interpScale, final boolean disableInterp) {
    final Model124 m = new Model124("test-model");
    m.modelParts_00 = new ModelPart10[3];
    for(int i = 0; i < 3; i++) {
      final ModelPart10 p = new ModelPart10();
      p.coord2_04 = new GsCOORDINATE2();
      m.modelParts_00[i] = p;
    }
    m.coord2_14.coord.rotation(new Quaternionf().rotationY((float)Math.toRadians(25.0)));
    m.coord2_14.coord.transfer.set(100.0f, 10.0f, -50.0f);
    m.coord2_14.flg = 0;

    // Hierarchy: part 0 -> coord2_14, part 1 -> part 0, part 2 -> part 1
    m.modelParts_00[0].coord2_04.super_ = m.coord2_14;
    m.modelParts_00[1].coord2_04.super_ = m.modelParts_00[0].coord2_04;
    m.modelParts_00[2].coord2_04.super_ = m.modelParts_00[1].coord2_04;

    final Keyframe0c[][] keys = new Keyframe0c[4][3];
    for(int k = 0; k < 4; k++) {
      for(int p = 0; p < 3; p++) {
        final Keyframe0c kf = new Keyframe0c();
        kf.quat.rotationZYX(
          (float)Math.toRadians((k * 15 + p * 7)),
          (float)Math.toRadians((k * 10 - p * 5)),
          (float)Math.toRadians((k * 8 + p * 12)));
        kf.translate_06.set(k * 10.0f + p * 3.0f, k * 4.0f - p * 2.0f, p * 5.0f - k * 2.0f);
        keys[k][p] = kf;
      }
    }

    m.keyframes_90 = keys;
    m.partCount_98 = 3;
    m.totalFrames_9a = keys.length * 2;
    m.animationState_9c = 1;
    m.remainingFrames_9e = keys.length;
    m.currentKeyframe_94 = 0;
    m.subFrameIndex = 0;
    m.interpolationScale = interpScale;
    m.disableInterpolation_a2 = disableInterp;
    Models.applyKeyframe(m);
    m.currentKeyframe_94 = 1;
    m.remainingFrames_9e = keys.length - 1;
    return m;
  }

  private static void assertMvClose(final MV expected, final MV actual, final String label) {
    assertEquals(expected.m00(), actual.m00(), EPS, label + " m00");
    assertEquals(expected.m01(), actual.m01(), EPS, label + " m01");
    assertEquals(expected.m02(), actual.m02(), EPS, label + " m02");
    assertEquals(expected.m10(), actual.m10(), EPS, label + " m10");
    assertEquals(expected.m11(), actual.m11(), EPS, label + " m11");
    assertEquals(expected.m12(), actual.m12(), EPS, label + " m12");
    assertEquals(expected.m20(), actual.m20(), EPS, label + " m20");
    assertEquals(expected.m21(), actual.m21(), EPS, label + " m21");
    assertEquals(expected.m22(), actual.m22(), EPS, label + " m22");
    assertEquals(expected.transfer.x, actual.transfer.x, EPS, label + " tx");
    assertEquals(expected.transfer.y, actual.transfer.y, EPS, label + " ty");
    assertEquals(expected.transfer.z, actual.transfer.z, EPS, label + " tz");
  }

  @Test
  void predictionMatchesModelsAnimateModelAcrossScalesAndSuperCoordHierarchy() {
    for(final float scale : new float[] {1.0f, 1.5f, 2.0f}) {
      for(final boolean disableInterp : new boolean[] {false, true}) {
        final Model124 live = makeModel(scale, disableInterp);
        final Model124 ref = makeModel(scale, disableInterp);
        final NextTickPose predictor = new NextTickPose();

        // Walk through every remaining tick of the clip and verify bit-exact match + GsGetLw world hierarchy
        int steps = 0;
        while(live.remainingFrames_9e > 0 && steps < 20) {
          // Force cached flg = 1 on live to verify scratch clears flg = 0
          live.coord2_14.flg = 1;
          for(final ModelPart10 p : live.modelParts_00) {
            p.coord2_04.flg = 1;
          }

          final int kfBefore = live.currentKeyframe_94;
          final int subBefore = live.subFrameIndex;
          final int remBefore = live.remainingFrames_9e;
          final MV part2Before = new MV().set(live.modelParts_00[2].coord2_04.coord);
          final Quaternionf quat2Before = new Quaternionf(live.modelParts_00[2].coord2_04.transforms.quat);
          final Vector3f trans2Before = new Vector3f(live.modelParts_00[2].coord2_04.transforms.trans);

          assertTrue(predictor.predict(live), "predict should succeed at step " + steps + " scale=" + scale + " disable=" + disableInterp);

          // Live model must be completely untouched
          assertEquals(kfBefore, live.currentKeyframe_94);
          assertEquals(subBefore, live.subFrameIndex);
          assertEquals(remBefore, live.remainingFrames_9e);
          assertMvClose(part2Before, live.modelParts_00[2].coord2_04.coord, "live immutability");
          assertEquals(quat2Before, live.modelParts_00[2].coord2_04.transforms.quat);
          assertEquals(trans2Before, live.modelParts_00[2].coord2_04.transforms.trans);

          // Advance ref by one tick via the real engine method
          Models.animateModel(ref);
          final Model124 predicted = predictor.scratch();
          assertEquals(ref.currentKeyframe_94, predicted.currentKeyframe_94, "next keyframe");
          assertEquals(ref.subFrameIndex, predicted.subFrameIndex, "next subFrame");
          assertEquals(ref.remainingFrames_9e, predicted.remainingFrames_9e, "next remainingFrames");

          // Verify local coord AND world-space GsGetLw hierarchy (super_ chain + flg = 0)
          ref.coord2_14.flg = 0;
          for(int i = 0; i < 3; i++) {
            ref.modelParts_00[i].coord2_04.flg = 0;
            assertMvClose(ref.modelParts_00[i].coord2_04.coord, predicted.modelParts_00[i].coord2_04.coord, "local part " + i);
            final MV refWorld = new MV();
            final MV predWorld = new MV();
            Graphics.GsGetLw(ref.modelParts_00[i].coord2_04, refWorld);
            Graphics.GsGetLw(predicted.modelParts_00[i].coord2_04, predWorld);
            assertMvClose(refWorld, predWorld, "world part " + i);
          }

          Models.animateModel(live);
          steps++;
        }
        assertTrue(steps > 0);
      }
    }
  }

  @Test
  void predictionRefusesPausedEndedRepeatGuardedAndInvalidClips() {
    final NextTickPose predictor = new NextTickPose();

    final Model124 paused = makeModel(1.0f, false);
    paused.animationState_9c = 2;
    assertFalse(predictor.predict(paused), "paused clip must not predict");

    final Model124 restarting = makeModel(1.0f, false);
    restarting.animationState_9c = 0;
    restarting.currentKeyframe_94 = 1;
    assertFalse(predictor.predict(restarting), "a restart resets the key before the next weapon pose");

    final Model124 ended = makeModel(1.0f, false);
    ended.remainingFrames_9e = 0;
    assertFalse(predictor.predict(ended), "final frame must not predict");

    final Model124 guarded = makeModel(1.0f, false);
    guarded.ub_a3 = 1;
    assertFalse(predictor.predict(guarded), "repeat-frame guarded clip must not predict");

    final Model124 noKeys = makeModel(1.0f, false);
    noKeys.keyframes_90 = null;
    assertFalse(predictor.predict(noKeys), "null keyframes must not predict");

    final Model124 oob = makeModel(1.0f, false);
    oob.currentKeyframe_94 = 99;
    assertFalse(predictor.predict(oob), "out-of-bounds keyframe must not predict");
  }

  @Test
  void forwardAnimFlagDefaultsOnAndSupportsExplicitOptOut() {
    assertTrue(NextTickPose.ENABLED, "hdbattle.forwardAnim should default ON when unset");
    assertTrue(NextTickPose.isEnabled(null), "null property defaults ON");
    assertTrue(NextTickPose.isEnabled("true"), "explicit true enables forwardAnim");
    assertFalse(NextTickPose.isEnabled("false"), "explicit false opts out");
    assertFalse(NextTickPose.isEnabled("FALSE"), "case-insensitive false opts out");
  }
}
