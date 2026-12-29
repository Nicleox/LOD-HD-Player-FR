package legend.core.renderer;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import javax.annotation.Nullable;

import static legend.core.renderer.RenderEngine.loadShader;

/**
 * Internal desktop-GL unsigned HDR ({@code GL_R11F_G11F_B10F}) battle framebuffer + 4-level Dual-Kawase emissive bloom
 * + identity-preserving shoulder tone-mapping back to the standard {@code GL_RGBA8} render buffer.
 * <p>
 * Using unsigned {@code GL_R11F_G11F_B10F} (instead of signed {@code GL_RGBA16F}) keeps {@code B_MINUS_F}
 * subtractive blending automatically floored at {@code 0.0} between draws — preventing dark spells like
 * Rose's transform sphere from accumulating negative values that erase subsequent {@code B_PLUS_F} sparkles —
 * while preserving full {@code [0, +65024]} HDR headroom at half the memory bandwidth.
 * <p>
 * Allocated lazily only when HDR is active ({@code HdEffects.isMath()} in battle on desktop GL),
 * leaving {@code ORIGINAL}, {@code SMOOTH}, GLES, UI, and non-battle paths untouched on {@code GL_RGBA8}.
 */
final class HdrPipeline {
  private static final Logger LOGGER = LogManager.getFormatterLogger(HdrPipeline.class);
  private static final int BLOOM_LEVELS = 4;
  // threshold - knee == 1.00 guarantees zero bloom on opaque [0, 1] 4K backgrounds, characters, and white UI/HUD/text.
  static final float BLOOM_THRESHOLD = 1.08f;
  static final float BLOOM_KNEE = 0.08f;
  static final float BLOOM_STRENGTH = 0.28f;

  private static final ShaderType<BloomDownOptions> BLOOM_DOWN_SHADER = new ShaderType<>(
    options -> loadShader("HDR Bloom Down", "post", "hdr_bloom_down", options),
    shader -> {
      final ShaderUniformInt sourceTex = shader.uniformInt("sourceTex");
      final ShaderUniformVec2 texelSize = shader.uniformVec2("texelSize");
      final ShaderUniformInt brightPass = shader.uniformInt("brightPass");
      final ShaderUniformFloat threshold = shader.uniformFloat("threshold");
      final ShaderUniformFloat knee = shader.uniformFloat("knee");
      return () -> new BloomDownOptions(sourceTex, texelSize, brightPass, threshold, knee);
    }
  );

  private static final ShaderType<BloomUpOptions> BLOOM_UP_SHADER = new ShaderType<>(
    options -> loadShader("HDR Bloom Up", "post", "hdr_bloom_up", options),
    shader -> {
      final ShaderUniformInt sourceTex = shader.uniformInt("sourceTex");
      final ShaderUniformVec2 texelSize = shader.uniformVec2("texelSize");
      return () -> new BloomUpOptions(sourceTex, texelSize);
    }
  );

  private static final ShaderType<TonemapOptions> TONEMAP_SHADER = new ShaderType<>(
    options -> loadShader("HDR Tonemap", "post", "hdr_tonemap", options),
    shader -> {
      final ShaderUniformInt hdrScene = shader.uniformInt("hdrScene");
      final ShaderUniformInt bloomTex = shader.uniformInt("bloomTex");
      final ShaderUniformFloat bloomStrength = shader.uniformFloat("bloomStrength");
      return () -> new TonemapOptions(hdrScene, bloomTex, bloomStrength);
    }
  );

  private static final class BloomDownOptions implements ShaderOptions {
    final ShaderUniformInt sourceTex;
    final ShaderUniformVec2 texelSize;
    final ShaderUniformInt brightPass;
    final ShaderUniformFloat threshold;
    final ShaderUniformFloat knee;

    BloomDownOptions(final ShaderUniformInt sourceTex, final ShaderUniformVec2 texelSize, final ShaderUniformInt brightPass, final ShaderUniformFloat threshold, final ShaderUniformFloat knee) {
      this.sourceTex = sourceTex;
      this.texelSize = texelSize;
      this.brightPass = brightPass;
      this.threshold = threshold;
      this.knee = knee;
    }

    @Override
    public void apply() { }
  }

  private static final class BloomUpOptions implements ShaderOptions {
    final ShaderUniformInt sourceTex;
    final ShaderUniformVec2 texelSize;

    BloomUpOptions(final ShaderUniformInt sourceTex, final ShaderUniformVec2 texelSize) {
      this.sourceTex = sourceTex;
      this.texelSize = texelSize;
    }

    @Override
    public void apply() { }
  }

  private static final class TonemapOptions implements ShaderOptions {
    final ShaderUniformInt hdrScene;
    final ShaderUniformInt bloomTex;
    final ShaderUniformFloat bloomStrength;

    TonemapOptions(final ShaderUniformInt hdrScene, final ShaderUniformInt bloomTex, final ShaderUniformFloat bloomStrength) {
      this.hdrScene = hdrScene;
      this.bloomTex = bloomTex;
      this.bloomStrength = bloomStrength;
    }

    @Override
    public void apply() { }
  }

  @Nullable private Shader<BloomDownOptions> downShader;
  @Nullable private BloomDownOptions downOptions;
  @Nullable private Shader<BloomUpOptions> upShader;
  @Nullable private BloomUpOptions upOptions;
  @Nullable private Shader<TonemapOptions> tonemapShader;
  @Nullable private TonemapOptions tonemapOptions;
  private boolean shadersTried;
  private boolean shadersOk;

  @Nullable private Texture sceneTex;
  @Nullable private FrameBuffer sceneFbo;
  @Nullable private Texture attachedDepth;
  private final Texture[] bloomTex = new Texture[BLOOM_LEVELS];
  private final FrameBuffer[] bloomFbo = new FrameBuffer[BLOOM_LEVELS];
  private final int[] bloomW = new int[BLOOM_LEVELS];
  private final int[] bloomH = new int[BLOOM_LEVELS];
  private int width;
  private int height;

  boolean ensureReady(final RenderApi api, final int w, final int h, @Nullable final Texture depthTexture) {
    if(w <= 0 || h <= 0 || depthTexture == null) {
      return false;
    }
    if(!this.shadersTried) {
      this.shadersTried = true;
      try {
        this.downShader = ShaderManager.addShader(BLOOM_DOWN_SHADER);
        if(!this.downShader.usable()) {
          throw new IllegalStateException("HDR Bloom Down shader unusable");
        }
        this.downOptions = this.downShader.makeOptions();

        this.upShader = ShaderManager.addShader(BLOOM_UP_SHADER);
        if(!this.upShader.usable()) {
          throw new IllegalStateException("HDR Bloom Up shader unusable");
        }
        this.upOptions = this.upShader.makeOptions();

        this.tonemapShader = ShaderManager.addShader(TONEMAP_SHADER);
        if(!this.tonemapShader.usable()) {
          throw new IllegalStateException("HDR Tonemap shader unusable");
        }
        this.tonemapOptions = this.tonemapShader.makeOptions();

        this.shadersOk = true;
      } catch(final RuntimeException e) {
        LOGGER.warn("HDR pipeline disabled: shader setup failed", e);
        this.discardShaders();
        this.shadersOk = false;
      }
    }
    if(!this.shadersOk) {
      return false;
    }

    if(this.sceneFbo != null && this.width == w && this.height == h && this.attachedDepth == depthTexture) {
      return true;
    }

    this.releaseTargets();
    try {
      this.sceneTex = api.makeTexture(null, "HDR battle scene", w, h,
        TextureInternalFormat.R11F_G11F_B10F, TextureDataFormat.RGB, TextureDataType.FLOAT, true, true, false, false);
      this.sceneTex.persistent = true;
      this.sceneFbo = api.makeFrameBuffer("HDR battle scene", new FrameBufferAttachment[] {
        new FrameBufferAttachment(FrameBufferAttachmentType.COLOUR, this.sceneTex),
        new FrameBufferAttachment(FrameBufferAttachmentType.DEPTH, depthTexture),
      });

      int lw = w;
      int lh = h;
      for(int i = 0; i < BLOOM_LEVELS; i++) {
        lw = Math.max(1, lw / 2);
        lh = Math.max(1, lh / 2);
        this.bloomW[i] = lw;
        this.bloomH[i] = lh;
        final Texture tex = api.makeTexture(null, "HDR bloom " + i, lw, lh,
          TextureInternalFormat.R11F_G11F_B10F, TextureDataFormat.RGB, TextureDataType.FLOAT, true, true, false, false);
        tex.persistent = true;
        this.bloomTex[i] = tex;
        this.bloomFbo[i] = api.makeFrameBuffer("HDR bloom " + i, new FrameBufferAttachment[] {
          new FrameBufferAttachment(FrameBufferAttachmentType.COLOUR, tex),
        });
      }

      this.width = w;
      this.height = h;
      this.attachedDepth = depthTexture;
      return true;
    } catch(final RuntimeException e) {
      LOGGER.warn("HDR pipeline disabled: FBO creation failed", e);
      this.releaseTargets();
      this.shadersOk = false;
      return false;
    }
  }

  void bindScene() {
    if(this.sceneFbo != null) {
      this.sceneFbo.bind();
    }
  }

  @Nullable
  FrameBuffer sceneFbo() {
    return this.sceneFbo;
  }

  void resolve(final RenderApi api, final Mesh postQuad, final FrameBuffer destSdrFbo, final int fullW, final int fullH) {
    if(this.sceneTex == null || this.downShader == null || this.upShader == null || this.tonemapShader == null) {
      return;
    }

    api.wireframe(false);
    api.backfaceCulling(false);
    api.disableDepthTest();
    api.translucency(null);

    // Downsample chain: level 0 runs emissive bright-pass (> 1.0 only).
    this.downShader.use();
    this.downOptions.sourceTex.set(0);
    this.downOptions.threshold.set(BLOOM_THRESHOLD);
    this.downOptions.knee.set(BLOOM_KNEE);
    Texture src = this.sceneTex;
    int srcW = fullW;
    int srcH = fullH;
    for(int i = 0; i < BLOOM_LEVELS; i++) {
      this.bloomFbo[i].bind();
      api.viewport(0, 0, this.bloomW[i], this.bloomH[i]);
      this.downOptions.texelSize.set(1.0f / Math.max(1, srcW), 1.0f / Math.max(1, srcH));
      this.downOptions.brightPass.set(i == 0 ? 1 : 0);
      src.use(0);
      postQuad.draw();
      src = this.bloomTex[i];
      srcW = this.bloomW[i];
      srcH = this.bloomH[i];
    }

    // Upsample chain: Dual-Kawase tent filter back to level 0.
    this.upShader.use();
    this.upOptions.sourceTex.set(0);
    for(int i = BLOOM_LEVELS - 1; i > 0; i--) {
      final int dst = i - 1;
      this.bloomFbo[dst].bind();
      api.viewport(0, 0, this.bloomW[dst], this.bloomH[dst]);
      this.upOptions.texelSize.set(1.0f / Math.max(1, this.bloomW[i]), 1.0f / Math.max(1, this.bloomH[i]));
      this.bloomTex[i].use(0);
      postQuad.draw();
    }

    // Tone-map composite back into the standard GL_RGBA8 render buffer (preserves getLastFrame() & CRT shader).
    destSdrFbo.bind();
    api.viewport(0, 0, fullW, fullH);
    this.tonemapShader.use();
    this.tonemapOptions.hdrScene.set(0);
    this.tonemapOptions.bloomTex.set(1);
    this.tonemapOptions.bloomStrength.set(BLOOM_STRENGTH);
    this.sceneTex.use(0);
    this.bloomTex[0].use(1);
    postQuad.draw();
    api.unbindTexture();
  }

  void releaseTargets() {
    for(int i = 0; i < BLOOM_LEVELS; i++) {
      if(this.bloomFbo[i] != null) {
        this.bloomFbo[i].delete();
        this.bloomFbo[i] = null;
      }
      if(this.bloomTex[i] != null) {
        this.bloomTex[i].delete();
        this.bloomTex[i] = null;
      }
      this.bloomW[i] = 0;
      this.bloomH[i] = 0;
    }
    if(this.sceneFbo != null) {
      this.sceneFbo.delete();
      this.sceneFbo = null;
    }
    if(this.sceneTex != null) {
      this.sceneTex.delete();
      this.sceneTex = null;
    }
    this.attachedDepth = null;
    this.width = 0;
    this.height = 0;
  }

  /** Refreshes cached uniform locations after {@link ShaderManager#reload()}, discarding HDR cleanly if any shader broke. */
  void onShadersReloaded() {
    if(!this.shadersOk || this.downShader == null || this.upShader == null || this.tonemapShader == null) {
      return;
    }
    try {
      if(!this.downShader.usable() || !this.upShader.usable() || !this.tonemapShader.usable()) {
        throw new IllegalStateException("HDR shader unusable after reload");
      }
      this.downOptions = this.downShader.makeOptions();
      this.upOptions = this.upShader.makeOptions();
      this.tonemapOptions = this.tonemapShader.makeOptions();
    } catch(final RuntimeException e) {
      LOGGER.warn("HDR pipeline disabled after shader reload", e);
      this.discardShaders();
      this.shadersOk = false;
    }
  }

  private void discardShaders() {
    this.releaseTargets();
    if(this.downShader != null) {
      this.downShader.delete();
      ShaderManager.removeShader(BLOOM_DOWN_SHADER);
      this.downShader = null;
      this.downOptions = null;
    }
    if(this.upShader != null) {
      this.upShader.delete();
      ShaderManager.removeShader(BLOOM_UP_SHADER);
      this.upShader = null;
      this.upOptions = null;
    }
    if(this.tonemapShader != null) {
      this.tonemapShader.delete();
      ShaderManager.removeShader(TONEMAP_SHADER);
      this.tonemapShader = null;
      this.tonemapOptions = null;
    }
    // Drain errors produced by the failed shader build so they are not attributed to the game.
    while(org.lwjgl.opengl.GL11C.glGetError() != org.lwjgl.opengl.GL11C.GL_NO_ERROR) {
      // drain
    }
  }

  void delete() {
    this.releaseTargets();
  }
}
