package legend.core.renderer;

import java.nio.FloatBuffer;

/** Shader options for the separate {@code battle_tmd_effect} program used only by eligible 3D effect draws. */
public class ShaderOptionsBattleTmdEffect extends ShaderOptionsBattleTmd {
  private final ShaderUniformInt effectTmdMode;
  private final ShaderUniformInt effectBlockCount;
  private final ShaderUniformVec4 effectBlocks;

  public ShaderOptionsBattleTmdEffect(
    final ShaderUniformFloat modelIndex,
    final ShaderUniformVec3 colourUniform,
    final ShaderUniformVec2 uvOffsetUniform,
    final ShaderUniformVec2 clutUniform,
    final ShaderUniformVec2 tpageUniform,
    final ShaderUniformFloat discardTranslucency,
    final ShaderUniformInt tmdTranslucency,
    final ShaderUniformInt usePs1Depth,
    final ShaderUniformInt ctmdFlags,
    final ShaderUniformVec3 battleColour,
    final ShaderUniformInt effectTmdMode,
    final ShaderUniformInt effectBlockCount,
    final ShaderUniformVec4 effectBlocks
  ) {
    super(modelIndex, colourUniform, uvOffsetUniform, clutUniform, tpageUniform, discardTranslucency, tmdTranslucency, usePs1Depth, ctmdFlags, battleColour);
    this.effectTmdMode = effectTmdMode;
    this.effectBlockCount = effectBlockCount;
    this.effectBlocks = effectBlocks;
  }

  public ShaderOptionsBattleTmdEffect effectTmdMode(final int mode) {
    this.effectTmdMode.set(mode);
    return this;
  }

  public ShaderOptionsBattleTmdEffect effectBlockCount(final int count) {
    this.effectBlockCount.set(count);
    return this;
  }

  public ShaderOptionsBattleTmdEffect effectBlocks(final FloatBuffer packed) {
    this.effectBlocks.set(packed);
    return this;
  }
}
