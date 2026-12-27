package legend.core.renderer;

import java.nio.FloatBuffer;

/**
 * A card-skinned model drawn with the surface shader (skinned_pbr). Textures: the base colour on unit 0, the normal map on unit 2, the
 * metallic-roughness map on unit 3, the emissive map on unit 4; {@link #maps} says which of the last three are bound. A newly queued model has
 * no maps, metallic 0 and roughness 1.
 */
public class QueuedModelSkinnedPbr extends QueuedModelSkinned {
  public static final int MAP_NORMAL = 1;
  public static final int MAP_METALLIC_ROUGHNESS = 2;
  public static final int MAP_EMISSIVE = 4;

  private final float[] base = new float[4];
  private final float[] factors = new float[4];
  private final float[] emissive = new float[3];
  private int maps;

  public QueuedModelSkinnedPbr(final RenderBatch batch, final Shader<?> shader, final ShaderOptionsSkinnedPbr shaderOptions, final FloatBuffer lightingBuffer) {
    super(batch, shader, shaderOptions, lightingBuffer);
  }

  public QueuedModelSkinnedPbr baseColorFactor(final float r, final float g, final float b, final float a) {
    this.base[0] = r;
    this.base[1] = g;
    this.base[2] = b;
    this.base[3] = a;
    return this;
  }

  /** {@code alphaCutoff} is 0 for an opaque material */
  public QueuedModelSkinnedPbr pbrFactors(final float metallic, final float roughness, final float normalScale, final float alphaCutoff) {
    this.factors[0] = metallic;
    this.factors[1] = roughness;
    this.factors[2] = normalScale;
    this.factors[3] = alphaCutoff;
    return this;
  }

  public QueuedModelSkinnedPbr emissiveFactor(final float r, final float g, final float b) {
    this.emissive[0] = r;
    this.emissive[1] = g;
    this.emissive[2] = b;
    return this;
  }

  public QueuedModelSkinnedPbr maps(final int maps) {
    this.maps = maps;
    return this;
  }

  @Override
  void acquire(final Obj obj, final int sequence) {
    super.acquire(obj, sequence);
    this.baseColorFactor(1.0f, 1.0f, 1.0f, 1.0f);
    this.pbrFactors(0.0f, 1.0f, 1.0f, 0.0f);
    this.emissiveFactor(0.0f, 0.0f, 0.0f);
    this.maps = 0;
  }

  @Override
  public void useShader(final int modelIndex, final int discardMode) {
    super.useShader(modelIndex, discardMode);

    ((ShaderOptionsSkinnedPbr)this.shaderOptions)
      .baseColorFactor(this.base[0], this.base[1], this.base[2], this.base[3])
      .pbrFactors(this.factors[0], this.factors[1], this.factors[2], this.factors[3])
      .emissiveFactor(this.emissive[0], this.emissive[1], this.emissive[2], this.maps);
  }
}
