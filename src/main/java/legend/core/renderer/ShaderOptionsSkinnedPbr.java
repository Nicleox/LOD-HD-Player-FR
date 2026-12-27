package legend.core.renderer;

/** Options of the surface shader (skinned_pbr): the skinned options plus the material factors */
public class ShaderOptionsSkinnedPbr extends ShaderOptionsSkinned {
  private final ShaderUniformVec4 baseColorFactor;
  private final ShaderUniformVec4 pbrFactors;
  private final ShaderUniformVec4 emissiveFactor;

  public ShaderOptionsSkinnedPbr(final ShaderUniformFloat modelIndex, final ShaderUniformVec3 colourUniform, final ShaderUniformVec2 uvOffsetUniform, final ShaderUniformVec2 clutUniform, final ShaderUniformVec2 tpageUniform, final ShaderUniformFloat discardTranslucency, final ShaderUniformFloat translucency, final ShaderUniformFloat alpha, final ShaderUniformFloat useTextureAlpha, final ShaderUniformVec4 jointPalette, final ShaderUniformVec4 baseColorFactor, final ShaderUniformVec4 pbrFactors, final ShaderUniformVec4 emissiveFactor) {
    super(modelIndex, colourUniform, uvOffsetUniform, clutUniform, tpageUniform, discardTranslucency, translucency, alpha, useTextureAlpha, jointPalette);
    this.baseColorFactor = baseColorFactor;
    this.pbrFactors = pbrFactors;
    this.emissiveFactor = emissiveFactor;
  }

  public ShaderOptionsSkinnedPbr baseColorFactor(final float r, final float g, final float b, final float a) {
    this.baseColorFactor.set(r, g, b, a);
    return this;
  }

  public ShaderOptionsSkinnedPbr pbrFactors(final float metallic, final float roughness, final float normalScale, final float alphaCutoff) {
    this.pbrFactors.set(metallic, roughness, normalScale, alphaCutoff);
    return this;
  }

  public ShaderOptionsSkinnedPbr emissiveFactor(final float r, final float g, final float b, final int maps) {
    this.emissiveFactor.set(r, g, b, maps);
    return this;
  }
}
