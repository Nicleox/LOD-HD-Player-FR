package legend.game.combat.hd;

import legend.core.renderer.BufferUsage;
import legend.core.renderer.Mesh;
import legend.core.renderer.MeshObj;
import legend.core.renderer.StreamingPolyBuffer;
import legend.core.renderer.Translucency;
import legend.core.renderer.VertexOrder;
import legend.core.renderer.noop.NoopApi;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class Phase2BEffectsTest {
  @Test
  void negativeProceduralModesStayOffOutsideMathOrFinalCompareStep() {
    for(final int mode : new int[] {HdEffects.PROC_BOKEH_DOT, HdEffects.PROC_CAPSULE_STREAK, HdEffects.PROC_RAY_SOFT}) {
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
  void phase2AReviewCleanupInvariantsHold() throws IOException {
    final String renderEngine = Files.readString(Path.of("src/main/java/legend/core/renderer/RenderEngine.java"));
    final int captureIdx = renderEngine.indexOf("this.opaqueDepthCopy.capture(");
    final int orthoIdx = renderEngine.indexOf("this.renderPool(batch.orthoPool, false);");
    assertTrue(captureIdx > 0 && orthoIdx > captureIdx, "opaqueDepthCopy must capture before orthoPool renders");

    final String glTex = Files.readString(Path.of("src/main/java/legend/core/renderer/opengl/GlTexture.java"));
    assertTrue(glTex.contains("currentTextures[i] == this.id"), "GlTexture.performDelete must invalidate texture cache");

    final String glesTex = Files.readString(Path.of("src/main/java/legend/core/renderer/opengles/GlesTexture.java"));
    assertTrue(glesTex.contains("currentTextures[i] == this.id"), "GlesTexture.performDelete must invalidate texture cache");

    final String glesFbo = Files.readString(Path.of("src/main/java/legend/core/renderer/opengles/GlesFrameBuffer.java"));
    assertTrue(glesFbo.contains("glDrawBuffers(new int[] { GL_NONE })"));
    assertTrue(glesFbo.contains("glReadBuffer(GL_NONE)"));

    final String tmdShader = Files.readString(Path.of("gfx/shaders/battle_tmd_effect.fsh"));
    assertTrue(tmdShader.contains("effectTmdMode == 8"));
    assertTrue(tmdShader.contains("effectTmdMode >= 3 && effectTmdMode <= 7"));
    assertTrue(tmdShader.contains("pow(max(rgb, vec3(0.0)), vec3(2.2))"));
    assertTrue(tmdShader.contains("pow(max(ndotv, 0.0), 0.45)"));
    assertTrue(tmdShader.contains("pow(max(light.rgb / coverage, vec3(0.0)), vec3(1.0 / 2.2))"));

    final String stdShader = Files.readString(Path.of("gfx/shaders/standard.fsh"));
    assertTrue(stdShader.contains("evalProceduralMask(int mode, vec2 uv)"));
    assertTrue(stdShader.contains("pow(max(c00.rgb, vec3(0.0)), vec3(2.2))"));
    assertTrue(stdShader.contains("pow(max(rgbSum / coverage, vec3(0.0)), vec3(1.0 / 2.2))"));

    // Phase 2B independent review regression guards
    final String lineParticle = Files.readString(Path.of("src/main/java/legend/game/combat/particles/LineParticle.java"));
    assertTrue(lineParticle.contains("this.identity.translation(widescreenOffsetX, 0.0f, 0.0f)"), "LineParticle must apply widescreenOrthoOffsetX");
    assertTrue(lineParticle.contains("this.nativeBuffer.lineSegment("), "LineParticle native fallback must use exact lineSegment");

    final String starburst = Files.readString(Path.of("src/main/java/legend/game/combat/effects/AdditionStarburstEffect10.java"));
    assertTrue(starburst.contains("this.completedBuffer.vertex(xArray[1], yArray[1], 0.0f, 0.5f, 0.5f, 0.0f, 0.0f, 0.0f);"),
      "Completed Addition starburst vertex 1 must preserve black RGB inheritance");

    final String hdEffects = Files.readString(Path.of("src/main/java/legend/game/combat/hd/HdEffects.java"));
    assertTrue(hdEffects.contains("MODE == Mode.COMPARE ? compareStep == (FOUR_WAY ? 3 : 2) : MODE == Mode.MATH"),
      "proceduralPass must gate 3-way COMPARE mode to step 2");
  }

  @Test
  void lineSegmentMatchesExactEndpointsWithoutCapExtension() {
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
    final StreamingPolyBuffer buf = new StreamingPolyBuffer("Exact line", VertexOrder.TRIANGLES, Translucency.B_PLUS_F, () -> api);
    buf.begin();
    buf.lineSegment(10.0f, 20.0f, 5.0f, 1.0f, 0.0f, 0.0f, 30.0f, 20.0f, 5.0f, 0.0f, 1.0f, 0.0f);
    assertEquals(6, buf.vertexCount());
    assertNotNull(buf.upload());
    // Stride = 16 floats: vertex 0 = (x0, y0, z0), vertex 2 = (x1, y1, z1) with no extension along X.
    assertEquals(10.0f, captured[0][0], 1e-6f);
    assertEquals(20.0f, captured[0][1], 1e-6f);
    assertEquals(30.0f, captured[0][2 * 16], 1e-6f);
    assertEquals(20.0f, captured[0][2 * 16 + 1], 1e-6f);
    buf.delete();
  }

  @Test
  void streamingPolyBufferReusesGpuMeshAndGrowsCleanly() throws Exception {
    final AtomicInteger meshesCreated = new AtomicInteger();
    final AtomicInteger meshUpdates = new AtomicInteger();
    final AtomicInteger meshDeletes = new AtomicInteger();

    final NoopApi api = new NoopApi() {
      @Override
      public Mesh makeMesh(
        final String name, final VertexOrder vertexOrder, final float[] vertexData, final int vertexCount,
        final boolean textured, final boolean translucent, final Translucency translucencyMode, final BufferUsage bufferUsage
      ) {
        assertFalse(textured, "analytic procedural buffer must stay untextured");
        assertEquals(BufferUsage.STREAMING, bufferUsage);
        meshesCreated.incrementAndGet();
        return new Mesh() {
          @Override public void update() { meshUpdates.incrementAndGet(); }
          @Override public void delete() { meshDeletes.incrementAndGet(); }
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

    final StreamingPolyBuffer buf = new StreamingPolyBuffer("Test stream", VertexOrder.TRIANGLES, Translucency.B_PLUS_F, () -> api);
    buf.begin();
    assertNull(buf.upload());

    buf.capsuleSegment(0, 0, 10, 1, 0.5f, 0.25f, 20, 0, 10, 0.5f, 0.25f, 0, 1.5f);
    assertEquals(6, buf.vertexCount());
    final MeshObj first = buf.upload();
    assertNotNull(first);
    assertEquals(1, meshesCreated.get());
    assertEquals(0, meshUpdates.get());

    // Second frame with same capacity must reuse the exact same MeshObj and only update().
    buf.begin();
    buf.capsuleSegment(1, 2, 10, 1, 1, 1, 30, 2, 10, 0, 0, 0, 1.5f);
    final MeshObj second = buf.upload();
    assertSame(first, second);
    assertEquals(1, meshesCreated.get());
    assertEquals(1, meshUpdates.get());

    // Degenerate zero-length segment is ignored.
    buf.begin();
    buf.capsuleSegment(5, 5, 0, 1, 1, 1, 5, 5, 0, 1, 1, 1, 1.5f);
    assertTrue(buf.isEmpty());

    // Exceeding initial 64-vertex capacity reallocates once and marks previous obj deleted.
    buf.begin();
    for(int i = 0; i < 12; i++) {
      buf.capsuleSegment(i, 0, 0, 1, 1, 1, i + 10, 1, 0, 0, 0, 0, 1.0f);
    }
    assertEquals(72, buf.vertexCount());
    final MeshObj grown = buf.upload();
    assertNotSame(first, grown);
    assertEquals(2, meshesCreated.get());

    buf.delete();
    assertTrue(buf.isEmpty());
  }
}
