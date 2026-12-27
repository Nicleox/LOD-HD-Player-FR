package legend.game.hdactor;

import com.google.gson.*;
import legend.core.gte.GsCOORDINATE2;
import legend.core.gte.ModelPart10;
import legend.game.submap.feyrbrand.FeyrbrandSkin;
import legend.game.submap.fieldparty.FieldPartyRigSkin;
import legend.game.types.Model124;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.*;
import java.nio.file.*;
import static org.junit.jupiter.api.Assertions.*;

class HdPoseProducerTest {
  @TempDir Path dir;

  private static Model124 model(final int n) {
    final var model = new Model124("test");
    model.modelParts_00 = new ModelPart10[n];
    for(int j = 0; j < n; j++) {
      final var part = model.modelParts_00[j] = new ModelPart10();
      part.coord2_04 = new GsCOORDINATE2();
      part.coord2_04.coord.rotationZYX(j * .02f, -.13f, .34f);
      part.coord2_04.coord.transfer.set(j, j * 2, -j);
    }
    return model;
  }

  @Test void flatMatchesFeyrbrand() throws Exception {
    final var rig = JsonParser.parseString("""
      {"mode":"flat_parts_v1","native_parts":53,"source_scale":2,"source_axis_diagonal":[1,-1,-1],"source_offset":[2,1,3]}
      """).getAsJsonObject();
    final var refs = new JsonArray();
    for(int i = 0; i < 53; i++) refs.add(JsonParser.parseString("[121,55,-57,2,5,7]"));
    rig.add("reference_raw_xyz_translation", refs);
    final var pose = HdPoseProducer.create(rig.toString());
    rig.addProperty("version", 1);
    rig.addProperty("source_sha256", FeyrbrandSkin.SOURCE_SHA);
    rig.addProperty("native_sha256", FeyrbrandSkin.NATIVE_SHA);
    Files.writeString(this.dir.resolve("bind.json"), rig.toString());
    final var weights = ByteBuffer.allocate(40).order(ByteOrder.LITTLE_ENDIAN);
    weights.putInt(0x57525946).putInt(1).putInt(1).putInt(4).putShort((short)32).putShort((short)4);
    weights.position(24).putFloat(.25f).putFloat(.75f);
    Files.write(this.dir.resolve("weights.bin"), weights.array());
    final var source = new float[16];
    source[0] = 3; source[1] = 2; source[5] = 1;
    final var model = model(53);
    final float[] expected = new float[16], actual = new float[16], palette = new float[53 * 21];
    new FeyrbrandSkin(source, this.dir).apply(model, expected);
    pose.solve(model, palette);
    FieldPartyRigSkin.skinVertices(palette, source, new int[]{32,4,0,0}, new float[]{.25f,.75f,0,0}, 1, actual);
    assertArrayEquals(expected, actual, 1e-5f);
  }

  private static JsonObject live(final int count) {
    final var rig = JsonParser.parseString("""
      {"mode":"live_rig_v1","native_parts":4,"scale":1.7,"root_part":0,"root_reference":[1,1,2],"root_target":[3,2,1],
       "parents":[],"pivots":[],"native_drivers":[],"rotation_bases":[],"joint_limits":[{"joint":3,"reference":0,"max_degrees":2}]}
      """).getAsJsonObject();
    for(int j = 0; j < count; j++) {
      rig.getAsJsonArray("parents").add(j - 1);
      rig.getAsJsonArray("pivots").add(JsonParser.parseString("[" + j + ",2,3]"));
      rig.getAsJsonArray("native_drivers").add(j % 4);
      rig.getAsJsonArray("rotation_bases").add(JsonParser.parseString("[[1,0,0],[0,-1,0],[0,0,-1]]"));
    }
    return rig;
  }

  @Test void blendsAcrossWrapAndHalfTurnWithoutChangingOtherDrivers() {
    final var rig = live(4);
    rig.addProperty("scale", 1);
    final var model = model(4);
    final float[] before = new float[84], after = new float[84];
    final var original = HdPoseProducer.create(rig.toString());
    rig.add("rotation_blends", JsonParser.parseString("[{\"joint\":2,\"second\":1,\"weight\":0.5}]"));
    final var pose = HdPoseProducer.create(rig.toString());
    for(final int start : new int[]{170, 0}) {
      model.modelParts_00[2].coord2_04.coord.rotationZ((float)Math.toRadians(start));
      model.modelParts_00[1].coord2_04.coord.rotationZ((float)Math.toRadians(start == 0 ? 180 : -170));
      original.solve(model, before);
      pose.solve(model, after);
      for(int i = 0; i < 42; i++) assertEquals(before[i], after[i]);
      assertEquals(start == 0 ? 0 : -1, after[42], 1e-5f);
      assertEquals(start == 0 ? 1 : 0, Math.abs(after[46]), 1e-5f);
      assertEquals(-1, after[52], 1e-5f);
    }
  }

  @Test void rejectsAmbiguousOrInvalidBlends() {
    final var rig = live(4);
    for(final String entry : new String[]{"2,1,1.1", "2,1,-0.1", "4,1,0.5", "2,4,0.5", "2,1,0.5"}) {
      final var v = entry.split(",");
      final String b = "{\"joint\":" + v[0] + ",\"second\":" + v[1] + ",\"weight\":" + v[2] + "}";
      rig.add("rotation_blends", JsonParser.parseString("[" + b + (entry.equals("2,1,0.5") ? "," + b : "") + "]"));
      assertThrows(IllegalArgumentException.class, () -> HdPoseProducer.create(rig.toString()));
    }
  }

  @Test void matchesFieldRigPalette() throws Exception {
    final var rig = live(40);
    final var pose = HdPoseProducer.create(rig.toString());
    rig.addProperty("version", 3);
    rig.addProperty("mode", "source_rig_preserve_lengths");
    rig.addProperty("source_sha256", "test");
    rig.add("source_pivots", rig.remove("pivots"));
    rig.add("native_hips_reference", rig.remove("root_reference"));
    rig.add("hips_part", rig.remove("root_part"));
    Files.writeString(this.dir.resolve("bind.json"), rig.toString());
    Files.write(this.dir.resolve("native-weights.bin"), ByteBuffer.allocate(20).order(ByteOrder.LITTLE_ENDIAN)
      .putInt(0x52574754).putInt(1).putInt(0).putInt(4).putInt(40).array());
    final var legacy = new FieldPartyRigSkin(new float[0], this.dir, "test");
    final var model = model(4);
    final float[] expected = new float[840], actual = new float[840];
    legacy.solve(model);
    legacy.capturePalette(expected);
    pose.solve(model, actual);
    assertArrayEquals(expected, actual, 1e-5f);
  }

  @Test void nearHalfTurnKeepsTheJointLimit() {
    final var rig = live(4);
    rig.addProperty("scale", 1);
    rig.getAsJsonArray("joint_limits").get(0).getAsJsonObject().addProperty("max_degrees", 30);
    final var pose = HdPoseProducer.create(rig.toString());
    final var model = model(4);
    final float[] out = new float[84];
    final var random = new java.util.Random(9);
    for(int i = 0; i < 5000; i++) {
      for(final int joint : new int[]{0, 3}) {
        model.modelParts_00[joint].coord2_04.coord.rotationZYX(random.nextFloat() * 6, random.nextFloat() * 6, random.nextFloat() * 6);
        random.nextInt(100); // retain the translation draw from the regression sequence
      }
      pose.solve(model, out);
      double trace = 0;
      for(int r = 0; r < 3; r++) for(int c = 0; c < 3; c++) trace += out[r * 4 + c] * out[63 + r * 4 + c];
      assertTrue(Math.toDegrees(Math.acos(Math.clamp((trace - 1) / 2, -1, 1))) <= 30.01, "pose " + i);
    }
  }

  @Test void jointLimitPreservesDirectionAcrossAHalfTurnAndLeavesSmallTurnsAlone() {
    final var rig = live(4);
    rig.addProperty("scale", 1);
    rig.getAsJsonArray("joint_limits").get(0).getAsJsonObject().addProperty("max_degrees", 30);
    final var bases = rig.getAsJsonArray("rotation_bases");
    for(int j = 0; j < bases.size(); j++) bases.set(j, JsonParser.parseString("[[1,0,0],[0,1,0],[0,0,1]]"));
    final var pose = HdPoseProducer.create(rig.toString());
    final var model = model(4);
    model.modelParts_00[0].coord2_04.coord.identity();
    final var joint = model.modelParts_00[3].coord2_04.coord;
    final float[] palette = new float[84];

    // Rotate about the unit axis (3/5, 4/5, 0). Its half-turn matrix is 2aaᵀ - I.
    for(final double degrees : new double[]{17, 179.999, 180, 180.001}) {
      if(degrees == 180) joint.set(-.28f, .96f, 0, .96f, .28f, 0, 0, 0, -1);
      else joint.rotation((float)Math.toRadians(degrees), .6f, .8f, 0);
      pose.solve(model, palette);

      final double capped = Math.toRadians(degrees == 17 ? 17 : 30);
      // Third column: where the joint actually sends the unit Z direction.
      final float x = palette[65], y = palette[69], z = palette[73];
      // At precisely 180 degrees both directions are equally short.
      final int sign = degrees > 180 || degrees == 180 && x < 0 ? -1 : 1;
      assertEquals(sign * .8 * Math.sin(capped), x, 1e-5, "x at " + degrees);
      assertEquals(-sign * .6 * Math.sin(capped), y, 1e-5, "y at " + degrees);
      assertEquals(Math.cos(capped), z, 1e-5, "z at " + degrees);
    }
  }

  @Test void detachedNativePartTranslatesIndependently() {
    final var rig = live(96);
    rig.add("detached_parts", JsonParser.parseString("[2]"));
    final var pose = HdPoseProducer.create(rig.toString());
    final var model = model(4);
    final var out = new float[96 * 21];
    pose.solve(model, out);
    final float before = out[45];
    model.modelParts_00[2].coord2_04.coord.transfer.x += 9;
    pose.solve(model, out);
    assertEquals(before + 9, out[45], 1e-5f);
    assertEquals(-1, pose.parentOf(2));
    assertThrows(IllegalArgumentException.class, () -> HdPoseProducer.create(live(97).toString()));
  }
}
