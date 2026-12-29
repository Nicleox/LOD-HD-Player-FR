package legend.game.combat.hd;

import legend.core.renderer.BufferUsage;
import legend.core.renderer.Mesh;
import legend.core.renderer.StreamingPolyBuffer;
import legend.core.renderer.Translucency;
import legend.core.renderer.VertexOrder;
import legend.core.renderer.noop.NoopApi;
import legend.game.combat.effects.SpriteWithTrailEffect30;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class Phase2CEffectsTest {
  @Test
  void phase2CProceduralModesStayOffInOriginalAndSmooth() {
    for(final int mode : new int[] {HdEffects.PROC_LENS_FLARE, HdEffects.PROC_ELECTRIC_BOLT}) {
      assertEquals(0, HdEffects.resolveSpriteMode(HdEffects.Mode.ORIGINAL, mode, 0));
      assertEquals(0, HdEffects.resolveSpriteMode(HdEffects.Mode.SMOOTH, mode, 0));
      assertEquals(mode, HdEffects.resolveSpriteMode(HdEffects.Mode.MATH, mode, 0));
      final int finalStep = HdEffects.FOUR_WAY ? 3 : 2;
      for(int step = 0; step <= finalStep; step++) {
        assertEquals(step == finalStep ? mode : 0, HdEffects.resolveSpriteMode(HdEffects.Mode.COMPARE, mode, step));
      }
    }
  }

  @Test
  void clampedBoltChannelPreventsNegativeWrapAndOverflow() {
    assertEquals(0.0f, HdEffects.clampedBoltChannel(-1), 0.0f);
    assertEquals(0.0f, HdEffects.clampedBoltChannel(-256), 0.0f);
    assertEquals(0.0f, HdEffects.clampedBoltChannel(Integer.MIN_VALUE), 0.0f);
    assertEquals(0.0f, HdEffects.clampedBoltChannel(0), 0.0f);
    assertEquals(128.0f / 255.0f, HdEffects.clampedBoltChannel(128 << 8), 1e-6f);
    assertEquals(1.0f, HdEffects.clampedBoltChannel(255 << 8), 0.0f);
    assertEquals(1.0f, HdEffects.clampedBoltChannel(0x12000), 0.0f);
  }

  @Test
  void catmullRomInterpolatesEndpointsAndMidpointCleanly() {
    // Endpoints must pass exactly through p1 and p2.
    assertEquals(10.0f, SpriteWithTrailEffect30.catmullRom(0.0f, 10.0f, 20.0f, 30.0f, 0.0f), 1e-6f);
    assertEquals(20.0f, SpriteWithTrailEffect30.catmullRom(0.0f, 10.0f, 20.0f, 30.0f, 1.0f), 1e-6f);
    // Uniform collinear control points interpolate linearly.
    assertEquals(15.0f, SpriteWithTrailEffect30.catmullRom(0.0f, 10.0f, 20.0f, 30.0f, 0.5f), 1e-6f);
    // Curved arc bows smoothly above the chord midpoint (10).
    final float curvedMid = SpriteWithTrailEffect30.catmullRom(0.0f, 10.0f, 10.0f, 0.0f, 0.5f);
    assertTrue(curvedMid > 10.0f && curvedMid < 12.0f, "Expected smooth outward bow, got " + curvedMid);
  }

  @Test
  void electricBoltCapsuleEmitsValidUvsAndClampedColours() {
    final float[][] captured = {null};
    final NoopApi api = new NoopApi() {
      @Override
      public Mesh makeMesh(
        final String name, final VertexOrder vertexOrder, final float[] vertexData, final int vertexCount,
        final boolean textured, final boolean translucent, final Translucency translucencyMode, final BufferUsage bufferUsage
      ) {
        captured[0] = vertexData;
        return new Mesh() {
          @Override public void update() { }
          @Override public void delete() { }
          @Override public void attribute(final int index, final long offset, final int size, final int stride) { }
          @Override public void draw() { }
          @Override public void draw(final int start, final int count) { }
          @Override public float[] vertices() { return vertexData; }
          @Override public boolean textured() { return textured; }
          @Override public boolean translucent() { return translucent; }
          @Override public Translucency translucencyMode() { return translucencyMode; }
        };
      }
    };
    final StreamingPolyBuffer buf = new StreamingPolyBuffer("Bolt test", VertexOrder.TRIANGLES, Translucency.B_PLUS_F, () -> api);
    buf.begin();
    buf.capsuleSegment(
      0.0f, 0.0f, 4.0f,
      HdEffects.clampedBoltChannel(-512), HdEffects.clampedBoltChannel(128 << 8), HdEffects.clampedBoltChannel(0x14000),
      20.0f, 0.0f, 4.0f,
      HdEffects.clampedBoltChannel(255 << 8), HdEffects.clampedBoltChannel(-1), HdEffects.clampedBoltChannel(64 << 8),
      2.0f
    );
    assertEquals(6, buf.vertexCount());
    assertNotNull(buf.upload());
    // TmdCpuMesh 16-float layout: pos(0..3), norm(4..6), uv(7..8), tpage(9), clut(10), colour(11..14), flags(15).
    final float[][] expectedUv = {{0, 0}, {1, 0}, {0, 1}, {1, 0}, {1, 1}, {0, 1}};
    final float[] startRgb = {0.0f, 128.0f / 255.0f, 1.0f};
    final float[] endRgb = {1.0f, 0.0f, 64.0f / 255.0f};
    final float[][] expectedRgb = {startRgb, startRgb, endRgb, startRgb, endRgb, endRgb};
    for(int v = 0; v < 6; v++) {
      final int base = v * 16;
      final float u = captured[0][base + 7];
      final float vv = captured[0][base + 8];
      final float r = captured[0][base + 11];
      final float g = captured[0][base + 12];
      final float b = captured[0][base + 13];
      assertEquals(expectedUv[v][0], u, 1e-6f, "vertex " + v + " u");
      assertEquals(expectedUv[v][1], vv, 1e-6f, "vertex " + v + " v");
      assertEquals(expectedRgb[v][0], r, 1e-6f, "vertex " + v + " r");
      assertEquals(expectedRgb[v][1], g, 1e-6f, "vertex " + v + " g");
      assertEquals(expectedRgb[v][2], b, 1e-6f, "vertex " + v + " b");
    }
    buf.delete();
  }

  @Test
  void phase2CShadersAndReviewFixesHold() throws IOException {
    final String stdShader = Files.readString(Path.of("gfx/shaders/standard.fsh"));
    assertTrue(stdShader.contains("if(mode == -4)"));
    assertTrue(stdShader.contains("if(mode == -5)"));
    assertTrue(stdShader.contains("vec3 safeRgb = clamp(baseRgb, vec3(0.0), vec3(1.0));"));
    assertTrue(stdShader.contains("applyProceduralTint(procMode, vertUv, outColour.rgb, procMask, procFlareAa)"));
    assertTrue(stdShader.contains("float bsplineWeight(float x)"));
    assertTrue(stdShader.contains("else if(useSmooth && translucencyMode == 3)"));
    assertTrue(stdShader.contains("int procMode = int(smoothSprite + (smoothSprite < 0.0 ? -0.5 : 0.5));"),
      "negative smoothSprite must truncate toward zero, not floor() toward -infinity (off-by-one bug)");

    final String elec = Files.readString(Path.of("src/main/java/legend/game/combat/effects/ElectricityEffect38.java"));
    assertTrue(elec.contains("HdEffects.PROC_ELECTRIC_BOLT"));
    assertTrue(elec.contains("HdEffects.clampedBoltChannel("));
    assertTrue(elec.contains("this.type0CapsuleBuffer.delete()"));
    assertTrue(elec.contains("this.type1CapsuleBuffer.delete()"));

    final String seffe = Files.readString(Path.of("src/main/java/legend/game/combat/SEffe.java"));
    assertTrue(seffe.contains("HdEffects.PROC_ELECTRIC_BOLT"));
    assertTrue(seffe.contains("HdEffects.clampedBoltChannel("));
    assertTrue(seffe.contains("data.boltBuffer"));
    assertTrue(seffe.contains("d.deleteBoltBuffer()"));

    final String lens = Files.readString(Path.of("src/main/java/legend/game/combat/effects/LensFlareEffect50.java"));
    assertTrue(lens.contains("HdEffects.PROC_LENS_FLARE"));
    assertTrue(lens.contains("this.flareBuffer.delete()"));
    assertTrue(lens.contains("final PolyBuilder builder = buildNative"));

    final String trail = Files.readString(Path.of("src/main/java/legend/game/combat/effects/SpriteWithTrailEffect30.java"));
    assertTrue(trail.contains("Uniform Catmull-Rom"));
    assertTrue(trail.contains("HdEffects.proceduralPass()"));

    final String meteor = Files.readString(Path.of("src/main/java/legend/game/combat/effects/StarChildrenMeteorEffect10.java"));
    assertTrue(meteor.contains("HdEffects.normalizeSpriteRect"));
    assertTrue(meteor.contains("this.mathUsedClutMask"));

    final String impact = Files.readString(Path.of("src/main/java/legend/game/combat/effects/StarChildrenImpactEffect20.java"));
    assertTrue(impact.contains("HdEffects.applyTmdEffect"));

    final String lmb = Files.readString(Path.of("src/main/java/legend/game/combat/effects/LmbAnimationEffect5c.java"));
    assertTrue(lmb.contains("HdEffects.normalizeSpriteRect"));
    assertTrue(lmb.contains("spriteHints.clear()"));

    final String feathers = Files.readString(Path.of("src/main/java/legend/game/combat/effects/WsDragoonTransformationFeathersEffect14.java"));
    assertTrue(feathers.contains("this.cachedSprite.delete()"));

    final String moon = Files.readString(Path.of("src/main/java/legend/game/combat/effects/MoonlightStarsEffect18.java"));
    assertTrue(moon.contains("this.cachedSprite.delete()"));

    // Owner explicitly approved keeping Guard shield radial spokes (PROC_RAY_SOFT).
    final String guard = Files.readString(Path.of("src/main/java/legend/game/combat/effects/GuardEffect06.java"));
    assertTrue(guard.contains("HdEffects.PROC_CAPSULE_STREAK"));
    assertTrue(guard.contains("HdEffects.PROC_RAY_SOFT"));
    assertTrue(guard.contains("this.shieldBuffer.delete()"));
    assertTrue(guard.contains("this.capsuleLine.delete()"));

    final String rain = Files.readString(Path.of("src/main/java/legend/game/combat/effects/RainEffect08.java"));
    assertTrue(rain.contains("HdEffects.PROC_CAPSULE_STREAK"));
    assertTrue(rain.contains("this.capsuleObj.delete()"));
  }
}
