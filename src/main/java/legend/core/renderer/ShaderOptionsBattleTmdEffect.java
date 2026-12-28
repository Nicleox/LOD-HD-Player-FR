package legend.core.renderer;

import java.nio.FloatBuffer;

/** Shader options for the separate {@code battle_tmd_effect} program used only by eligible 3D effect draws. */
public class ShaderOptionsBattleTmdEffect extends ShaderOptionsBattleTmd {
  private final ShaderUniformInt effectTmdMode;
  private final ShaderUniformInt effectRectCount;
  private final ShaderUniformInt effectRectOverflowMode;
  private final ShaderUniformVec4 effectRects;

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
    final ShaderUniformInt effectRectCount,
    final ShaderUniformInt effectRectOverflowMode,
    final ShaderUniformVec4 effectRects
  ) {
    super(modelIndex, colourUniform, uvOffsetUniform, clutUniform, tpageUniform, discardTranslucency, tmdTranslucency, usePs1Depth, ctmdFlags, battleColour);
    this.effectTmdMode = effectTmdMode;
    this.effectRectCount = effectRectCount;
    this.effectRectOverflowMode = effectRectOverflowMode;
    this.effectRects = effectRects;
  }

  public ShaderOptionsBattleTmdEffect effectTmdMode(final int mode) {
    this.effectTmdMode.set(mode);
    return this;
  }

  public ShaderOptionsBattleTmdEffect effectRectCount(final int count) {
    this.effectRectCount.set(count);
    return this;
  }

  public ShaderOptionsBattleTmdEffect effectRectOverflowMode(final int overflowMode) {
    this.effectRectOverflowMode.set(overflowMode);
    return this;
  }

  public ShaderOptionsBattleTmdEffect effectRects(final FloatBuffer packed) {
    this.effectRects.set(packed);
    return this;
  }
}
