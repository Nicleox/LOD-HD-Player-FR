package legend.game.combat.hd;

import legend.core.renderer.BufferUsage;
import legend.core.renderer.Mesh;
import legend.core.renderer.StreamingPolyBuffer;
import legend.core.renderer.Translucency;
import legend.core.renderer.VertexOrder;
import legend.core.renderer.noop.NoopApi;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class Phase2EEffectsTest {
  private static NoopApi capturingApi(final float[][] captured) {
    return new NoopApi() {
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
  }

  @Test
  void streamingPolyBufferBlendsXYAndSnapsOnJumpOrCountChange() {
    final float[][] captured = {null};
    final StreamingPolyBuffer buf = new StreamingPolyBuffer("Blend test", VertexOrder.TRIANGLES, Translucency.B_PLUS_F, () -> capturingApi(captured));
    buf.enableSubframeBlend();

    // Tick 1: no previous snapshot yet -> must snap to exact tick-1 coordinates.
    buf.begin();
    buf.vertex(10.0f, 20.0f, 5.0f, 0.25f, 0.75f, 0.2f, 0.4f, 0.6f);
    assertNotNull(buf.upload());
    buf.blendSubframe(0.5f);
    assertEquals(10.0f, captured[0][0], 1e-6f);
    assertEquals(20.0f, captured[0][1], 1e-6f);
    assertEquals(5.0f, captured[0][2], 1e-6f);

    // Tick 2: same vertex count, delta within 300 -> lerp (x, y) only, restore exact at 1.0f.
    buf.begin();
    buf.vertex(30.0f, 60.0f, 9.0f, 0.5f, 0.5f, 0.8f, 0.9f, 1.0f);
    assertNotNull(buf.upload());
    buf.blendSubframe(0.5f);
    assertEquals(20.0f, captured[0][0], 1e-6f);
    assertEquals(40.0f, captured[0][1], 1e-6f);
    assertEquals(9.0f, captured[0][2], 1e-6f);
    assertEquals(0.5f, captured[0][7], 1e-6f);
    assertEquals(0.5f, captured[0][8], 1e-6f);
    assertEquals(0.8f, captured[0][11], 1e-6f);
    assertEquals(0.9f, captured[0][12], 1e-6f);
    assertEquals(1.0f, captured[0][13], 1e-6f);

    buf.blendSubframe(1.0f);
    assertEquals(30.0f, captured[0][0], 1e-6f);
    assertEquals(60.0f, captured[0][1], 1e-6f);

    // Tick 3: jump > 300 -> must snap immediately even at ratio 0.25f.
    buf.begin();
    buf.vertex(400.0f, 60.0f, 9.0f, 0.5f, 0.5f, 1.0f, 1.0f, 1.0f);
    assertNotNull(buf.upload());
    buf.blendSubframe(0.25f);
    assertEquals(400.0f, captured[0][0], 1e-6f);
    assertEquals(60.0f, captured[0][1], 1e-6f);

    // Tick 4: vertex count changed -> must snap immediately even at ratio 0.5f.
    buf.begin();
    buf.vertex(50.0f, 70.0f, 9.0f, 0.5f, 0.5f, 1.0f, 1.0f, 1.0f);
    buf.vertex(55.0f, 75.0f, 9.0f, 0.5f, 0.5f, 1.0f, 1.0f, 1.0f);
    assertNotNull(buf.upload());
    buf.blendSubframe(0.5f);
    assertEquals(50.0f, captured[0][0], 1e-6f);
    assertEquals(70.0f, captured[0][1], 1e-6f);

    // After delete(), next upload starts fresh without blending against stale state.
    buf.delete();
    buf.begin();
    buf.vertex(100.0f, 120.0f, 3.0f, 0.5f, 0.5f, 1.0f, 1.0f, 1.0f);
    assertNotNull(buf.upload(1L, false));
    buf.blendSubframe(0.1f);
    assertEquals(100.0f, captured[0][0], 1e-6f);
    assertEquals(120.0f, captured[0][1], 1e-6f);

    // Continuous tick 2 with 15 px move blends smoothly.
    buf.begin();
    buf.vertex(115.0f, 120.0f, 3.0f, 0.5f, 0.5f, 1.0f, 1.0f, 1.0f);
    assertNotNull(buf.upload(2L, false));
    buf.blendSubframe(0.5f);
    assertEquals(107.5f, captured[0][0], 1e-6f);

    // Skipped tick (2 -> 4) must snap instead of blending across the gap.
    buf.begin();
    buf.vertex(130.0f, 120.0f, 3.0f, 0.5f, 0.5f, 1.0f, 1.0f, 1.0f);
    assertNotNull(buf.upload(4L, false));
    buf.blendSubframe(0.5f);
    assertEquals(130.0f, captured[0][0], 1e-6f);

    // Camera cut on continuous tick (4 -> 5) must snap.
    buf.begin();
    buf.vertex(140.0f, 120.0f, 3.0f, 0.5f, 0.5f, 1.0f, 1.0f, 1.0f);
    assertNotNull(buf.upload(5L, true));
    buf.blendSubframe(0.5f);
    assertEquals(140.0f, captured[0][0], 1e-6f);

    // 150 px screen jump (> 120 px limit) on continuous tick (5 -> 6) must snap.
    buf.begin();
    buf.vertex(290.0f, 120.0f, 3.0f, 0.5f, 0.5f, 1.0f, 1.0f, 1.0f);
    assertNotNull(buf.upload(6L, false));
    buf.blendSubframe(0.25f);
    assertEquals(290.0f, captured[0][0], 1e-6f);

    // Blend-time cameraCut (checked after FrameInterpolator.capture) must snap even when upload saw cameraCut=false.
    buf.begin();
    buf.vertex(300.0f, 120.0f, 3.0f, 0.5f, 0.5f, 1.0f, 1.0f, 1.0f);
    assertNotNull(buf.upload(7L, false));
    buf.blendSubframe(0.5f, true);
    assertEquals(300.0f, captured[0][0], 1e-6f);
    buf.delete();
  }

  @Test
  void hdrShadersEnforceZeroBloomOnSdrAndDarkSafety() throws IOException {
    final String down = Files.readString(Path.of("gfx/shaders/hdr_bloom_down.fsh"));
    assertTrue(down.contains("clamp(max(c, vec3(0.0)), vec3(0.0), vec3(12.0))"));
    assertTrue(down.contains("extractEmissive(sum)"));

    final String up = Files.readString(Path.of("gfx/shaders/hdr_bloom_up.fsh"));
    assertTrue(up.contains("sum / 12.0"));

    final String tonemap = Files.readString(Path.of("gfx/shaders/hdr_tonemap.fsh"));
    assertTrue(tonemap.contains("const float knee = 0.85;"));
    assertTrue(tonemap.contains("max(texture(hdrScene, vertUv).rgb, vec3(0.0))"));
    assertTrue(tonemap.contains("tonemapIdentityShoulder(hdr)"));

    final String engine = Files.readString(Path.of("src/main/java/legend/core/renderer/RenderEngine.java"));
    assertTrue(engine.contains("final boolean hdrWanted = HdEffects.proceduralPass()"),
      "HDR must gate on proceduralPass() so 3-way COMPARE steps 0 and 1 stay on GL_RGBA8");
    assertTrue(engine.contains("this.hdrPipeline.onShadersReloaded();"));
    assertTrue(engine.contains("this.hdrActive ? RenderApi.AdditiveBlend.ADD : entry.additiveBlend()"),
      "HDR scene buffer must use linear ADD so GL_ONE_MINUS_DST_COLOR cannot turn negative when dst > 1.0");

    final String line = Files.readString(Path.of("src/main/java/legend/game/combat/particles/LineParticle.java"));
    assertTrue(line.contains("this.capsuleBuffer.blendSubframe(ratio, RENDERER.isCameraCut())"),
      "LineParticle must read isCameraCut() at blend time (after capture()), not upload time");

    final String hdr = Files.readString(Path.of("src/main/java/legend/core/renderer/HdrPipeline.java"));
    assertTrue(hdr.contains("TextureInternalFormat.R11F_G11F_B10F"),
      "HDR scene/bloom must use unsigned R11F_G11F_B10F so B_MINUS_F floors at 0.0 instead of erasing subsequent B_PLUS_F sparks");
    assertTrue(hdr.contains("this.tonemapOptions.hdrScene.set(0);"));
    assertTrue(hdr.contains("this.tonemapOptions.bloomTex.set(1);"));
    assertTrue(hdr.contains("ShaderManager.removeShader(BLOOM_DOWN_SHADER);"));
    assertTrue(hdr.contains("void onShadersReloaded()"));
    assertTrue(!hdr.contains("shader.uniformInt(\"bloomTex\").set("),
      "sampler uniforms must be bound after shader.use(), never inside the ShaderType factory lambda");
  }

  @Test
  void shaderHoistsDerivativesAndRemovesDeadSubtractiveCheck() throws IOException {
    final String std = Files.readString(Path.of("gfx/shaders/standard.fsh"));
    final int covFwIdx = std.indexOf("float covFw = fwidth(coverage);");
    final int covDiscardIdx = std.indexOf("if(coverage <= 0.001 || (useTextureAlpha != 0.0 && stpWeight <= 0.0))");
    assertTrue(covFwIdx > 0 && covDiscardIdx > covFwIdx, "covFw = fwidth(coverage) must precede conditional discard");

    final int flareAaIdx = std.indexOf("float procFlareAa = max(fwidth(procR), 0.03);");
    final int procDiscardIdx = std.indexOf("if(procMask <= 0.001)");
    assertTrue(flareAaIdx > 0 && procDiscardIdx > flareAaIdx, "procFlareAa must precede conditional discard");

    assertTrue(std.contains("bool isAdditive = sampleHasStp && (translucencyMode == 2 || translucencyMode == 4);"));
  }

  @Test
  void orthoInterpolationOptInAndPhase2E1WiringHold() throws IOException {
    final String queued = Files.readString(Path.of("src/main/java/legend/core/renderer/QueuedModel.java"));
    assertTrue(queued.contains("boolean interpolateOrtho;"));
    assertTrue(queued.contains("this.interpolateOrtho = false;"));
    assertTrue(queued.contains("this.interpolateOrtho = true;"));

    final String interp = Files.readString(Path.of("src/main/java/legend/core/renderer/FrameInterpolator.java"));
    assertTrue(interp.contains("this.capturePool(batch.modelPool, false);"));
    assertTrue(interp.contains("this.capturePool(batch.orthoPool, true);"));
    assertTrue(interp.contains("orthoOnly && !model.interpolateOrtho"));
    assertTrue(interp.contains("blend.jumped = this.cameraCut || jumped(blend.to.motion, blend.from.motion, ORTHO_SCREEN_JUMP, ORTHO_SCREEN_JUMP_MAX);"));

    assertTrue(Files.readString(Path.of("src/main/java/legend/game/combat/particles/PixelParticle.java")).contains(".interpolateOrtho("));
    assertTrue(Files.readString(Path.of("src/main/java/legend/game/combat/effects/AdditionSparksEffect08.java")).contains(".interpolateOrtho("));
    assertTrue(Files.readString(Path.of("src/main/java/legend/game/combat/particles/QuadParticle.java")).contains(".interpolateOrtho("));
    assertTrue(Files.readString(Path.of("src/main/java/legend/game/combat/particles/LineParticle.java")).contains("this.capsuleBuffer.enableSubframeBlend()"));

    assertTrue(Files.readString(Path.of("src/main/java/legend/game/submap/SnowEffect.java")).contains(".smoothSprite("));
    assertTrue(Files.readString(Path.of("src/main/java/legend/game/submap/SmokeParticleEffect.java")).contains(".smoothSprite("));
    assertTrue(Files.readString(Path.of("src/main/java/legend/game/submap/AttachedSobjEffect.java")).contains("lawPodBuffers"));
    assertTrue(Files.readString(Path.of("src/main/java/legend/game/wmap/WMap.java")).contains(".smoothSprite("));
  }
}
