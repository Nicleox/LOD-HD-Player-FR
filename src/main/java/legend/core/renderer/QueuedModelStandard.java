package legend.core.renderer;

import legend.core.LitModel;
import legend.core.gte.MV;
import legend.game.combat.hd.HdEffects;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

import javax.annotation.Nullable;
import java.nio.FloatBuffer;

import static legend.core.GameEngine.RENDERER;

public class QueuedModelStandard extends QueuedModel<ShaderOptionsStandard, QueuedModelStandard> implements LitModel {
  private Translucency translucency;
  private boolean hasTranslucencyOverride;
  private float alpha;
  private boolean useTextureAlpha;
  private int spriteMode;
  private int resolvedSpriteMode;
  private int spriteClutX;
  private int spriteClutY;
  private int spriteUsedClutMask;
  private final Vector4f spriteRect = new Vector4f();
  /** Test aid: while this says true the model is queued but not drawn (used to draw the same scene two ways, one after the other) */
  @Nullable
  private java.util.function.BooleanSupplier hideWhen;

  final Matrix4f lightTransforms = new Matrix4f();
  final FloatBuffer lightingBuffer;

  final Matrix4f lightDirection = new Matrix4f();
  /** The global light direction that {@link #lightDirection} was made from, kept so that the model can be re-lit for another transform */
  private final Matrix3f lightGlobal = new Matrix3f();
  final Matrix3f lightColour = new Matrix3f();
  final Vector4f backgroundColour = new Vector4f();
  private boolean lightUsed;

  public QueuedModelStandard(final RenderBatch batch, final Shader<ShaderOptionsStandard> shader, final ShaderOptionsStandard shaderOptions, final FloatBuffer lightingBuffer) {
    super(batch, shader, shaderOptions);
    this.lightingBuffer = lightingBuffer;
  }

  public QueuedModelStandard translucency(@Nullable final Translucency translucency) {
    this.translucency = translucency;
    this.hasTranslucencyOverride = true;
    return this;
  }

  /** Changes translucency mode to true alpha */
  public QueuedModelStandard alpha(final float alpha) {
    this.alpha = alpha;
    return this;
  }

  /** Use texture's alpha channel */
  public QueuedModelStandard useTextureAlpha() {
    this.useTextureAlpha = true;
    return this;
  }

  /** Enables clamped palette-aware smoothing inside the given sprite rectangle (in 4-bit texels). */
  public QueuedModelStandard smoothSprite(final float u, final float v, final float w, final float h) {
    this.spriteMode = 1;
    this.spriteRect.set(u, v, w, h);
    return this;
  }

  /** Enables procedural rendering for {@code shape} inside the given sprite rectangle (in 4-bit texels). */
  public QueuedModelStandard mathSprite(final int shape, final float u, final float v, final float w, final float h, final int clutX, final int clutY) {
    this.spriteMode = shape;
    this.spriteRect.set(u, v, w, h);
    this.spriteClutX = clutX;
    this.spriteClutY = clutY;
    return this;
  }

  /** Enables analytic untextured SDF rendering (negative {@link HdEffects} procedural mode). */
  public QueuedModelStandard proceduralMode(final int mode) {
    this.spriteMode = mode;
    return this;
  }

  /** Sets the 16-bit mask of CLUT indices referenced by visible pixels of a data-driven sprite shape. */
  public QueuedModelStandard spriteUsedClutMask(final int mask) {
    this.spriteUsedClutMask = mask;
    return this;
  }

  @Override
  void acquire(final Obj obj, final int sequence) {
    super.acquire(obj, sequence);
    this.geometryVariant = 0;
    this.hasTranslucencyOverride = false;
    this.alpha = -1.0f;
    this.useTextureAlpha = false;
    this.spriteMode = 0;
    this.resolvedSpriteMode = 0;
    this.spriteClutX = 0;
    this.spriteClutY = 0;
    this.spriteUsedClutMask = 0;
    this.spriteRect.zero();
    this.hideWhen = null;
  }

  public QueuedModelStandard hideWhen(@Nullable final java.util.function.BooleanSupplier hideWhen) {
    this.hideWhen = hideWhen;
    return this;
  }

  @Override
  public boolean hasTranslucency() {
    return super.hasTranslucency() || this.hasTranslucencyOverride;
  }

  @Override
  public boolean hasTranslucency(final int index) {
    return super.hasTranslucency(index) || this.hasTranslucencyOverride;
  }

  @Override
  public boolean shouldRender(@Nullable final Translucency translucency) {
    if(this.hideWhen != null && this.hideWhen.getAsBoolean()) {
      return false;
    }

    if(this.hasTranslucencyOverride) {
      return this.translucency == translucency;
    }

    return super.shouldRender(translucency);
  }

  @Override
  public boolean shouldRender(@Nullable final Translucency translucency, final int layer) {
    if(this.hideWhen != null && this.hideWhen.getAsBoolean()) {
      return false;
    }

    if(this.hasTranslucencyOverride) {
      return this.translucency == translucency;
    }

    return super.shouldRender(translucency, layer);
  }


  public QueuedModelStandard lightDirection(final Matrix3f lightDirection) {
    this.lightGlobal.set(lightDirection);
    this.lightDirection.set(lightDirection).mul(this.lightTransforms).setTranslation(0.0f, 0.0f, 0.0f);
    this.lightUsed = true;
    return this;
  }

  @Override
  @Nullable
  Matrix4f getLightDirection() {
    return this.lightUsed ? this.lightDirection : null;
  }

  /**
   * Re-lights the model for a new light transform (the model's root), with the same global light matrix it was queued with. Used by bodies that blend
   * themselves, so that lighting follows the blended root exactly like it follows the real one.
   */
  public void relight(final MV light) {
    this.setLightTransforms(light);
    this.lightDirection.set(this.lightGlobal).mul(this.lightTransforms).setTranslation(0.0f, 0.0f, 0.0f);
  }

  public QueuedModelStandard lightColour(final Matrix3f lightColour) {
    this.lightColour.set(lightColour);
    this.lightUsed = true;
    return this;
  }

  public QueuedModelStandard backgroundColour(final Vector3f backgroundColour) {
    this.backgroundColour.set(backgroundColour, 0.0f);
    this.lightUsed = true;
    return this;
  }

  @Override
  public void setLightTransforms(MV light) {
    this.lightTransforms.set(light).setTranslation(light.transfer);
  }

  @Override
  void storeTransforms(final int modelIndex, final FloatBuffer transforms2Buffer) {
    super.storeTransforms(modelIndex, transforms2Buffer);

    if(this.lightUsed) {
      this.lightDirection.get(modelIndex * 32, this.lightingBuffer);
      this.lightColour.get3x4(modelIndex * 32 + 16, this.lightingBuffer);
      this.backgroundColour.get(modelIndex * 32 + 28, this.lightingBuffer);
    }
  }

  private int geometryVariant;

  public void geometryVariant(final boolean rounded) {
    this.geometryVariant = rounded ? 1 : -1;
  }

  /** Restricts this queued draw to {@link HdEffects#proceduralPass()} ({@code true}) or its complement ({@code false}). */
  public void proceduralVariant(final boolean procedural) {
    this.geometryVariant = procedural ? 2 : -2;
  }

  @Override
  public void useShader(final int modelIndex, final int discardMode) {
    super.useShader(modelIndex, discardMode);
    // Resolve once per pass so the blend state and shader share animated-palette and comparison fallbacks.
    int spriteMode = this.spriteMode;
    if(HdEffects.isMath() && spriteMode >= 2 && RENDERER != null) {
      final int effClutX = this.clutOverride.x != 0.0f ? (int)this.clutOverride.x : (this.spriteClutX & 0x3f0);
      final int effClutY = this.clutOverride.x != 0.0f ? (int)this.clutOverride.y : this.spriteClutY;
      if(RENDERER.isClutAnimated(effClutX, effClutY)) {
        spriteMode = 1;
      }
    }
    this.resolvedSpriteMode = HdEffects.resolveSpriteMode(HdEffects.MODE, spriteMode, HdEffects.compareStep());
  }

  @Override
  RenderApi.AdditiveBlend additiveBlend() {
    return additiveBlend(this.resolvedSpriteMode);
  }

  static RenderApi.AdditiveBlend additiveBlend(final int resolvedMode) {
    return switch(resolvedMode) {
      // White Silver Dragon sparkle and glow, Star Children arrow stars.
      case 4, 6, HdEffects.SHAPE_STAR -> RenderApi.AdditiveBlend.SCREEN;
      default -> RenderApi.AdditiveBlend.ADD;
    };
  }

  @Override
  void render(@Nullable final Translucency translucency, final int layer) {
    if(this.geometryVariant != 0) {
      final boolean active = Math.abs(this.geometryVariant) == 2 ? HdEffects.proceduralPass() : HdEffects.geometryPass();
      if((this.geometryVariant > 0) != active) {
        return;
      }
    }
    if(translucency != null) {
      this.shaderOptions.translucency(translucency);
    } else {
      this.shaderOptions.opaque();
    }

    this.shaderOptions.alpha(this.alpha);
    this.shaderOptions.useTextureAlpha(this.useTextureAlpha);
    this.shaderOptions.smoothSpriteMode(this.resolvedSpriteMode);
    this.shaderOptions.spriteRect(this.spriteRect);
    if(this.resolvedSpriteMode >= 100) {
      this.shaderOptions.spriteUsedClutMask(this.spriteUsedClutMask);
    }

    if(this.hasTranslucencyOverride) {
      // Translucency override
      this.updateColours(translucency);
      this.obj.render(layer, this.startVertex, this.vertexCount);
      return;
    }

    super.render(translucency, layer);
  }
}
