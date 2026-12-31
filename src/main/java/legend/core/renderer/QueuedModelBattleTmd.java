package legend.core.renderer;

import legend.core.LitModel;
import legend.core.gte.MV;
import legend.game.combat.hd.HdEffectSpriteLogger;
import legend.game.combat.hd.HdEffects;
import legend.game.tmd.TmdRingSubdivider;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.lwjgl.BufferUtils;

import javax.annotation.Nullable;
import java.nio.FloatBuffer;

import static legend.core.GameEngine.RENDERER;

public class QueuedModelBattleTmd extends QueuedModel<ShaderOptionsBattleTmd, QueuedModelBattleTmd> implements LitModel {
  // Not final: texture mods copy a draw into their own field by field, and only know the final fields of the original engine.
  @Nullable
  private Shader<ShaderOptionsBattleTmdEffect> effectShader;
  @Nullable
  private ShaderOptionsBattleTmdEffect effectShaderOptions;
  @Nullable
  private FloatBuffer effectBlockBuffer;
  private final Vector3f tempColour = new Vector3f();

  /** Estimate the projected radius in pixels from the queued transform. Use broad tiers to avoid churn. */
  public int effectSegments(final float radius) {
    final int height = RENDERER == null ? 720 : RENDERER.getRenderHeight();
    final Vector3f scale = this.transforms.getScale(new Vector3f());
    final float extent = radius * Math.max(scale.x, Math.max(scale.y, scale.z));
    final float depth = Math.abs(this.transforms.m32());
    final float pixels = depth > extent ? height * Math.min(1.0f, 1.5f * extent / depth) : height;
    return pixels <= 160 ? 64 : pixels <= 640 ? 96 : pixels <= 1440 ? 128 : 160;
  }

  private final Matrix4f lightTransforms = new Matrix4f();
  private final FloatBuffer lightingBuffer;

  private final Matrix4f lightDirection = new Matrix4f();
  private final Matrix3f lightColour = new Matrix3f();
  private final Vector4f backgroundColour = new Vector4f();
  private boolean lightUsed;

  /** The untextured translucency override from the TMD header */
  private int tmdTranslucency;
  boolean usePs1Depth;

  private int ctmdFlags;
  private final Vector3f battleColour = new Vector3f();
  @Nullable
  private HdEffects.TmdEffectPlan effectPlan;
  @Nullable
  private Obj originalObj;
  @Nullable
  private Obj roundedObj;
  @Nullable
  private TmdRingSubdivider.Stats roundedStats;
  private boolean usingEffectShader;
  private boolean analyticShadow;

  public QueuedModelBattleTmd(final RenderBatch batch, final Shader<ShaderOptionsBattleTmd> shader, final ShaderOptionsBattleTmd shaderOptions, final FloatBuffer lightingBuffer) {
    this(batch, shader, shaderOptions, null, null, lightingBuffer);
  }

  public QueuedModelBattleTmd(
    final RenderBatch batch,
    final Shader<ShaderOptionsBattleTmd> shader,
    final ShaderOptionsBattleTmd shaderOptions,
    @Nullable final Shader<ShaderOptionsBattleTmdEffect> effectShader,
    @Nullable final ShaderOptionsBattleTmdEffect effectShaderOptions,
    final FloatBuffer lightingBuffer
  ) {
    super(batch, shader, shaderOptions);
    this.effectShader = effectShader;
    this.effectShaderOptions = effectShaderOptions;
    this.lightingBuffer = lightingBuffer;
  }

  public QueuedModelBattleTmd lightDirection(final Matrix3f lightDirection) {
    this.lightDirection.set(lightDirection).mul(this.lightTransforms).setTranslation(0.0f, 0.0f, 0.0f);
    this.lightUsed = true;
    return this;
  }

  public QueuedModelBattleTmd lightColour(final Matrix3f lightColour) {
    this.lightColour.set(lightColour);
    this.lightUsed = true;
    return this;
  }

  public QueuedModelBattleTmd backgroundColour(final Vector3f backgroundColour) {
    this.backgroundColour.set(backgroundColour, 0.0f);
    this.lightUsed = true;
    return this;
  }

  public QueuedModelBattleTmd tmdTranslucency(final int tmdTranslucency) {
    this.tmdTranslucency = tmdTranslucency;
    return this;
  }

  public QueuedModelBattleTmd usePs1Depth(final boolean use) {
    this.usePs1Depth = use;
    return this;
  }

  public QueuedModelBattleTmd ctmdFlags(final int flags) {
    this.ctmdFlags = flags;
    return this;
  }

  public QueuedModelBattleTmd battleColour(final Vector3f colour) {
    this.battleColour.set(colour);
    return this;
  }

  /** Attaches a texture-block effect plan (and optional cached rounded mesh) to this draw. */
  public QueuedModelBattleTmd effectTmdPlan(@Nullable final HdEffects.TmdEffectPlan plan) {
    return this.effectTmdPlan(plan, null, null);
  }

  public QueuedModelBattleTmd effectTmdPlan(
    final Obj originalObj,
    @Nullable final HdEffects.TmdEffectPlan plan,
    @Nullable final Obj roundedObj,
    @Nullable final TmdRingSubdivider.Stats roundedStats
  ) {
    this.obj = originalObj;
    return this.effectTmdPlan(plan, roundedObj, roundedStats);
  }

  public QueuedModelBattleTmd effectTmdPlan(
    @Nullable final HdEffects.TmdEffectPlan plan,
    @Nullable final Obj roundedObj,
    @Nullable final TmdRingSubdivider.Stats roundedStats
  ) {
    this.effectPlan = plan;
    this.roundedObj = roundedObj;
    this.roundedStats = roundedStats;
    this.originalObj = this.obj;
    return this;
  }

  public Obj activeObj() {
    return this.obj;
  }

  public boolean isUsingEffectShader() {
    return this.usingEffectShader;
  }

  @Nullable
  /** Enables analytic radial ellipse rendering for battle ground shadows in {@code battle_tmd_effect.fsh}. */
  public QueuedModelBattleTmd analyticShadow(final boolean analyticShadow) {
    this.analyticShadow = analyticShadow;
    return this;
  }

  public HdEffects.TmdEffectPlan effectTmdPlan() {
    return this.effectPlan;
  }

  public boolean isTranslucent() {
    return (this.ctmdFlags & 0x2) != 0;
  }

  public boolean isUniformLit() {
    return (this.ctmdFlags & 0x10) != 0;
  }

  public boolean isCtmd() {
    return (this.ctmdFlags & 0x20) != 0;
  }

  @Override
  void acquire(final Obj obj, final int sequence) {
    super.acquire(obj, sequence);

    this.lightTransforms.set(this.transforms);
    this.lightUsed = false;
    this.tmdTranslucency = 0;
    this.usePs1Depth = false;
    this.ctmdFlags = 0;
    this.battleColour.zero();
    this.effectPlan = null;
    this.originalObj = null;
    this.roundedObj = null;
    this.roundedStats = null;
    this.usingEffectShader = false;
    this.analyticShadow = false;
  }

  @Override
  void setTransforms(final MV transforms) {
    super.setTransforms(transforms);
    this.lightTransforms.set(this.transforms);
  }

  @Override
  void setTransforms(final Matrix4f transforms) {
    super.setTransforms(transforms);
    this.lightTransforms.set(this.transforms);
  }

  @Override
  public void setLightTransforms(final MV light) {
    this.lightTransforms.set(light).setTranslation(light.transfer);
  }

  @Override
  public boolean hasTranslucency() {
    return super.hasTranslucency() || (this.ctmdFlags & 0x2) != 0;
  }

  // Select only known translucent effect surfaces. Texture pages alone are shared across spells.
  static int surfaceMode(@Nullable final HdEffects.EffectPartSource source) {
    if(source == null || source.objIndex() != 0) {
      return 2;
    }
    final int part = source.partIndex();
    return switch(source.packageId()) {
      case 4176 -> part == 6 || part == 10 ? 3 : 2; // Demon's Gate curtains
      case 4178 -> part == 13 || part == 14 ? 4 : 2; // Dark Dragon ribbons
      case 4328 -> part == 2 ? 4 : 2; // Dark Mist item, scrolling translucent mesh
      case 4274 -> part == 6 ? 5 : part >= 8 && part <= 10 ? 6 : 2; // Gates floor and beam
      case 4170 -> part == 14 || part == 15 ? 6 : 2; // Astral Drain, scrolling ring meshes
      case 4172 -> part == 14 || part == 15 ? 7 : 2; // Death Dimension retains only its prior colour lift
      case 4166 -> part == 16 ? 6 : 2; // White Silver Dragon tube
      default -> 2;
    };
  }

  @Override
  RenderApi.AdditiveBlend additiveBlend() {
    if(this.usingEffectShader && HdEffects.geometryPass() && this.effectPlan != null) {
      final HdEffects.EffectPartSource source = this.effectPlan.source();
      // Only the stacked luminous rings and tube, never the dragon body or other packages.
      if(source != null && source.packageId() == 4166 && source.objIndex() == 0
        && (source.partIndex() == 16 || source.partIndex() >= 5 && source.partIndex() <= 9)) {
        return RenderApi.AdditiveBlend.SCREEN;
      }
    }
    return RenderApi.AdditiveBlend.ADD;
  }

  @Override
  public boolean hasTranslucency(final int index) {
    return super.hasTranslucency(index) || (this.ctmdFlags & 0x2) != 0;
  }

  private boolean needsOpaqueDepth() {
    return this.shouldRender(Translucency.HALF_B_PLUS_HALF_F)
      || this.shouldRender(Translucency.B_PLUS_F)
      || this.shouldRender(Translucency.B_PLUS_QUARTER_F);
  }

  @Override
  public void useShader(final int modelIndex, final int discardMode) {
    this.useShaderForMode(modelIndex, discardMode, HdEffects.MODE);
  }

  public void useShaderForMode(final int modelIndex, final int discardMode, final HdEffects.Mode configuredMode) {
    final boolean hasOverrides = hasEffectDrawOverrides(this.clutOverride.x, this.clutOverride.y, this.tpageOverride.x, this.tpageOverride.y);
    final HdEffects.TmdEffectPlan plan = this.effectPlan;
    final boolean hasAnimatedClut = plan != null && RENDERER != null && HdEffects.hasAnimatedClut(plan, RENDERER::isClutAnimated);
    final int mode = HdEffects.resolveBattleTmdMode(configuredMode, plan != null && plan.hasAnyEligible() && !hasOverrides && !hasAnimatedClut, HdEffects.compareStep());
    // A mod's own draw keeps the shader it was made with.
    final boolean shaderUsable = this.getClass() == QueuedModelBattleTmd.class && this.effectShader != null && this.effectShaderOptions != null && this.effectShader.usable();
    final boolean rangedDraw = this.startVertex != 0 || this.vertexCount != 0;
    final boolean useRoundedMesh = (!HdEffects.FOUR_WAY || HdEffects.geometryPass()) && resolveUseRoundedMesh(mode, shaderUsable, this.roundedObj != null, rangedDraw);
    final boolean useAnalyticShadow = this.analyticShadow && HdEffects.proceduralPass() && shaderUsable && discardMode != 1;
    final boolean eligible = mode != 0 && shaderUsable && !(HdEffects.FOUR_WAY && HdEffects.compareStep() == 2);
    final boolean useEffect = useAnalyticShadow || (eligible && discardMode != 1);
    final int surface = useAnalyticShadow ? HdEffects.PROC_SHADOW_ELLIPSE : (eligible && HdEffects.geometryPass() ? surfaceMode(plan.source()) : mode);
    final boolean softIntersection = !useAnalyticShadow && surface >= 3 && surface <= 6 && this.textures[2] == null;
    if(discardMode == 1 && softIntersection && this.needsOpaqueDepth() && RENDERER != null) {
      RENDERER.requestOpaqueDepth();
    }
    this.usingEffectShader = useEffect;

    if(this.originalObj != null) {
      this.obj = !useAnalyticShadow && useRoundedMesh ? this.roundedObj : this.originalObj;
    }

    if(plan != null && discardMode != 1 && HdEffectSpriteLogger.ENABLED) {
      final String roundOverrideReason = rangedDraw ? "ranged_draw" : null;
      HdEffects.logTmdPartDraw(plan, configuredMode, mode, useEffect, hasOverrides, hasAnimatedClut, shaderUsable, this.roundedStats, roundOverrideReason);
    }

    if(useEffect) {
      this.effectShader.use();
      final ShaderOptionsBattleTmdEffect opts = this.effectShaderOptions;
      opts.discardMode(discardMode);
      opts.modelIndex(modelIndex);
      opts.clut(this.clutOverride);
      opts.tpage(this.tpageOverride);
      opts.uvOffset(this.uvOffset);
      opts.tmdTranslucency(this.tmdTranslucency);
      opts.usePs1Depth(this.usePs1Depth);
      opts.ctmdFlags(this.ctmdFlags);
      opts.battleColour(this.battleColour);
      if(this.effectBlockBuffer == null) {
        this.effectBlockBuffer = BufferUtils.createFloatBuffer(HdEffects.TMD_BLOCK_BUFFER_FLOATS);
      }
      final int blockCount = useAnalyticShadow ? 0 : HdEffects.packTmdBlockBuffer(
        plan,
        mode,
        this.effectBlockBuffer,
        RENDERER != null ? RENDERER::isClutAnimated : null
      );
      this.effectBlockBuffer.position(0).limit(HdEffects.TMD_BLOCK_BUFFER_FLOATS);
      opts.effectTmdMode(surface);
      opts.surface(RENDERER == null ? 0.0f : RENDERER.effectTimeSeconds(), softIntersection && RENDERER != null && RENDERER.bindOpaqueDepth());
      opts.effectBlockCount(blockCount);
      opts.effectBlocks(this.effectBlockBuffer);
      return;
    }

    super.useShader(modelIndex, discardMode);
    this.shaderOptions.tmdTranslucency(this.tmdTranslucency);
    this.shaderOptions.usePs1Depth(this.usePs1Depth);
    this.shaderOptions.ctmdFlags(this.ctmdFlags);
    this.shaderOptions.battleColour(this.battleColour);
  }

  public static boolean resolveUseRoundedMesh(final int mode, final boolean shaderUsable, final boolean hasRoundedObj, final boolean rangedDraw) {
    return mode != 0 && shaderUsable && hasRoundedObj && !rangedDraw;
  }

  public static boolean hasEffectDrawOverrides(final float clutX, final float clutY, final float tpageX, final float tpageY) {
    return clutX != 0.0f || clutY != 0.0f || tpageX != 0.0f || tpageY != 0.0f;
  }

  @Override
  protected void updateColours(@Nullable final Translucency translucency) {
    final ShaderOptionsBattleTmd active = this.usingEffectShader && this.effectShaderOptions != null ? this.effectShaderOptions : this.shaderOptions;
    switch(translucency) {
      case B_PLUS_QUARTER_F -> active.colour(this.colour.mul(0.25f, this.tempColour));
      case null, default -> active.colour(this.colour);
    }
  }

  @Override
  public boolean shouldRender(@Nullable final Translucency translucency) {
    if(this.hasTranslucency() && (!this.obj.hasTexture() || this.isUniformLit())) {
      return translucency != null && this.tmdTranslucency == translucency.ordinal();
    }

    return super.shouldRender(translucency) || (this.ctmdFlags & 0x2) != 0 && translucency != null && this.tmdTranslucency == translucency.ordinal();
  }

  @Override
  public boolean shouldRender(@Nullable final Translucency translucency, final int layer) {
    if(this.hasTranslucency(layer) && (!this.obj.hasTexture(layer) || this.isUniformLit())) {
      return translucency != null && this.tmdTranslucency == translucency.ordinal();
    }

    return super.shouldRender(translucency, layer) || (this.ctmdFlags & 0x2) != 0 && translucency != null && this.tmdTranslucency == translucency.ordinal();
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

  @Override
  void render(@Nullable final Translucency translucency, final int layer) {
    if(this.isTranslucent() || this.obj.hasTranslucency(layer) && (!this.obj.hasTexture(layer) || this.isUniformLit())) {
      // Translucency override
      this.updateColours(translucency);
      this.obj.render(layer, this.startVertex, this.vertexCount);
      return;
    }

    super.render(translucency, layer);
  }
}
