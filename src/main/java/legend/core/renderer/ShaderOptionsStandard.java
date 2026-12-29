package legend.core.renderer;

import org.joml.Vector4fc;

import java.nio.FloatBuffer;

public class ShaderOptionsStandard extends ShaderOptionsBase {
  private static final ShaderUniformFloat NO_UNIFORM_FLOAT = value -> { };
  private static final ShaderUniformInt NO_UNIFORM_INT = value -> { };
  private static final ShaderUniformVec4 NO_UNIFORM_VEC4 = new ShaderUniformVec4() {
    @Override
    public void set(final FloatBuffer buffer) { }

    @Override
    public void set(final Vector4fc vec) { }

    @Override
    public void set(final float x, final float y, final float z, final float w) { }
  };

  private final ShaderUniformFloat translucency;
  private final ShaderUniformFloat alpha;
  private final ShaderUniformFloat useTextureAlpha;
  private final ShaderUniformFloat smoothSprite;
  private final ShaderUniformVec4 spriteRect;
  private final ShaderUniformInt spriteUsedClutMask;

  public ShaderOptionsStandard(final ShaderUniformFloat modelIndex, final ShaderUniformVec3 colourUniform, final ShaderUniformVec2 uvOffsetUniform, final ShaderUniformVec2 clutUniform, final ShaderUniformVec2 tpageUniform, final ShaderUniformFloat discardTranslucency, final ShaderUniformFloat translucency, final ShaderUniformFloat alpha, final ShaderUniformFloat useTextureAlpha) {
    this(modelIndex, colourUniform, uvOffsetUniform, clutUniform, tpageUniform, discardTranslucency, translucency, alpha, useTextureAlpha, NO_UNIFORM_FLOAT, NO_UNIFORM_VEC4, NO_UNIFORM_INT);
  }

  public ShaderOptionsStandard(final ShaderUniformFloat modelIndex, final ShaderUniformVec3 colourUniform, final ShaderUniformVec2 uvOffsetUniform, final ShaderUniformVec2 clutUniform, final ShaderUniformVec2 tpageUniform, final ShaderUniformFloat discardTranslucency, final ShaderUniformFloat translucency, final ShaderUniformFloat alpha, final ShaderUniformFloat useTextureAlpha, final ShaderUniformFloat smoothSprite, final ShaderUniformVec4 spriteRect) {
    this(modelIndex, colourUniform, uvOffsetUniform, clutUniform, tpageUniform, discardTranslucency, translucency, alpha, useTextureAlpha, smoothSprite, spriteRect, NO_UNIFORM_INT);
  }

  public ShaderOptionsStandard(final ShaderUniformFloat modelIndex, final ShaderUniformVec3 colourUniform, final ShaderUniformVec2 uvOffsetUniform, final ShaderUniformVec2 clutUniform, final ShaderUniformVec2 tpageUniform, final ShaderUniformFloat discardTranslucency, final ShaderUniformFloat translucency, final ShaderUniformFloat alpha, final ShaderUniformFloat useTextureAlpha, final ShaderUniformFloat smoothSprite, final ShaderUniformVec4 spriteRect, final ShaderUniformInt spriteUsedClutMask) {
    super(modelIndex, colourUniform, uvOffsetUniform, clutUniform, tpageUniform, discardTranslucency);
    this.translucency = translucency;
    this.alpha = alpha;
    this.useTextureAlpha = useTextureAlpha;
    this.smoothSprite = smoothSprite;
    this.spriteRect = spriteRect;
    this.spriteUsedClutMask = spriteUsedClutMask;
  }

  public ShaderOptionsStandard opaque() {
    this.translucency.set(0);
    return this;
  }

  public ShaderOptionsStandard translucency(final Translucency translucency) {
    this.translucency.set(translucency.ordinal() + 1);
    return this;
  }

  public ShaderOptionsStandard alpha(final float alpha) {
    this.alpha.set(alpha);
    return this;
  }

  /** Whether or not to use texture's alpha channel */
  public ShaderOptionsStandard useTextureAlpha(final boolean val) {
    this.useTextureAlpha.set(val ? 1.0f : 0.0f);
    return this;
  }

  public ShaderOptionsStandard smoothSpriteMode(final float mode) {
    this.smoothSprite.set(mode);
    return this;
  }

  public ShaderOptionsStandard spriteRect(final Vector4fc rect) {
    this.spriteRect.set(rect);
    return this;
  }

  public ShaderOptionsStandard spriteUsedClutMask(final int mask) {
    this.spriteUsedClutMask.set(mask);
    return this;
  }
}
