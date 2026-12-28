package legend.game.combat.hd;

import legend.core.gte.GsCOORDINATE2;
import legend.core.gte.ModelPart10;
import legend.game.submap.fieldparty.FieldPartyRigSkin;
import legend.game.types.Model124;
import org.joml.Matrix3f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;

import static legend.game.combat.hd.RigBattleHdModel.victoryWeight;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DartVictoryHandTest {
  @Test
  void onlyDartsVictorySlots() {
    for(int id = -1; id <= 8; id++) {
      for(int slot = -1; slot < 32; slot++) {
        assertEquals(id == 0 && (slot == 15 || slot == 31) ? 1f : 0f, victoryWeight(id, slot, 12, 0));
      }
    }
  }

  @Test
  void continuousThroughEntryHoldLoopAndFade() {
    for(final int samples : new int[] {1, 3}) {
      float previous = 0f;
      for(int frame = 0; frame <= 114 * samples; frame++) {
        final float tick = (float)frame / samples;
        final int slot = tick < 46 ? 15 : 31;
        final int fade = Math.round(Math.max(0f, tick - 94) * 255 / 20);
        final float weight = victoryWeight(0, slot, slot == 15 ? tick : (tick - 46) % 24, fade);
        assertTrue(Math.abs(weight - previous) <= 0.25f / samples);
        if(tick >= 6 && tick <= 94) assertEquals(1f, weight);
        previous = weight;
      }
      assertEquals(0f, previous);
    }
  }

  @Test
  void correctedAxesFollowEveryKeyAndShareOnlySkinTwist(@TempDir final Path dir) throws Exception {
    final String identity = "[[1,0,0],[0,1,0],[0,0,1]]";
    Files.writeString(dir.resolve("bind.json"), """
      {"version":3,"mode":"source_rig_preserve_lengths","source_sha256":"test","native_parts":3,
       "scale":1,"hips_part":0,"native_hips_reference":[0,0,0],"root_target":[0,0,0],
       "joint_names":["Hips","LeftForeArm","LeftHand","LeftHandIndex1","RightHand"],
       "parents":[-1,0,1,2,0%s],"source_pivots":[[0,0,0],[1,0,0],[2,0,0],[3,0,0],[-1,0,0]%s],
       "native_drivers":[0,1,2,2,0%s],"rotation_bases":[%s]}
      """.formatted(",0".repeat(35), ",[0,0,0]".repeat(35), ",0".repeat(35), identity + ("," + identity).repeat(39)));
    Files.write(dir.resolve("native-weights.bin"), ByteBuffer.allocate(20).order(ByteOrder.LITTLE_ENDIAN)
      .putInt(0x52574754).putInt(1).putInt(0).putInt(4).putInt(40).array());
    final FieldPartyRigSkin rig = new FieldPartyRigSkin(new float[0], dir, "test");
    final Model124 model = new Model124("test");
    model.modelParts_00 = new ModelPart10[3];
    for(int i = 0; i < 3; i++) {
      model.modelParts_00[i] = new ModelPart10();
      model.modelParts_00[i].coord2_04 = new GsCOORDINATE2();
    }
    // Test the full target independently of its short entry and exit ramps.
    rig.setFinalCorrector((skin, mappings, pose) -> RigBattleHdModel.applyVictoryRoll(skin, mappings, pose, 1f));
    final Vector3f thumb = new Vector3f(0, 0.036f, -0.999f).normalize();
    // The fingers tilt about nine degrees away from the wrist axis, even after roll correction.
    final Vector3f palm = new Vector3f(1, 0, 0).cross(thumb).rotateAxis(0.156f, thumb.x, thumb.y, thumb.z);
    for(int key = 0; key < 23 + 12; key++) {
      final Matrix3f fore = model.modelParts_00[1].coord2_04.coord.rotationZYX(key * 0.1f, -0.4f, 0.3f);
      final float twist = key < 23 ? 0.2f - key * 0.1f : -1.6f;
      final Matrix3f fist = model.modelParts_00[2].coord2_04.coord.set(fore).rotateX(twist);
      rig.solve(model);
      final Matrix3f local = new Matrix3f(fist).transpose().mul(rig.jointMapping(2));
      assertTrue(local.transform(new Vector3f(thumb)).angle(new Vector3f(0, 1, 0)) < 0.01f);
      assertTrue(local.transform(new Vector3f(palm)).angle(new Vector3f(0, 0, 1)) < Math.toRadians(10));
      assertTrue(rig.jointMapping(3).equals(rig.jointMapping(2), 1e-5f));
      assertTrue(rig.jointMapping(4).equals(new Matrix3f(), 1e-5f));
      assertTrue(rig.jointMapping(1).equals(fore, 1e-5f));
      final float[] skin = rig.jointAffine(1);
      final Vector3f up = new Matrix3f(fore).transpose().transform(new Vector3f(skin[1], skin[5], skin[9]));
      assertEquals((twist + Math.toRadians(87.95)) / 2, Math.atan2(up.z, up.y), 1e-5);
    }
  }
}
