package legend.game.combat.hd;

import legend.core.gpu.Rect4i;
import legend.core.gte.MV;
import legend.core.renderer.*;
import legend.game.combat.trellis.HdLighting;
import legend.game.combat.trellis.HdRenderContext;
import legend.game.hdactor.*;
import legend.game.types.Model124;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import java.util.*;

import static legend.core.GameEngine.RENDERER;
import static legend.game.Graphics.GsGetLw;

/** Each draw owns its entire index buffer. A rigid socket is a one-influence primitive in bind space. */
final class GenericHdBattleBody implements HdBattleBody.SceneBody, HdPoseBlend.Rig, HdPoseBlend.Output {
  private record Draw(HdGpuSkin gpu, HdActorGlb.Material material, long hide, boolean glow) { }
  private final ConstructionScope resources = new ConstructionScope();
  private final List<Draw> draws = new ArrayList<>();
  private final Map<byte[], Texture> textures = new IdentityHashMap<>();
  private final List<QueuedModelSkinned> queued = new ArrayList<>();
  private final MV root = new MV();
  private final Matrix4f world = new Matrix4f();
  private final HdActorManifest manifest;
  private final HdPoseProducer pose;
  private final HdPoseBlend blend;
  private NextTickPose nextPose;
  private float[] nextPalette;
  private final float[] palette;
  private final boolean pbr;
  private final long props, supported;

  GenericHdBattleBody(final HdActorRegistry.Actor actor) {
    this(actor, Map.of());
  }

  GenericHdBattleBody(final HdActorRegistry.Actor actor, final Map<byte[], Texture> prepared) {
    this.textures.putAll(prepared);
    this.manifest = actor.manifest();
    this.pose = HdPoseProducer.create(actor.rig());
    if(this.joints() != actor.mesh().joints().size()) throw new IllegalArgumentException("Rig and skin differ");
    this.palette = new float[this.joints() * 21];
    this.blend = new HdPoseBlend(this, new float[0], this);
    this.blend.label = this.manifest.label();
    this.props = this.manifest.sockets().stream().mapToLong(HdActorManifest.Socket::bit).reduce(0, (a,b) -> a | b);
    this.supported = this.manifest.groups().values().stream().reduce(this.props | this.manifest.retained(), (a,b) -> a | b);
    this.pbr = this.manifest.pbr() && RENDERER.enablePbrSkinning();
    requireGlowShader(this.manifest.additiveMaterials(), this.pbr);
    if(!RENDERER.enableSkinning()) throw new IllegalStateException("Card skinning unavailable");
    construct(this.resources, () -> {
      this.upload(actor.mesh(), -1, null, 0);
      for(final var prop : actor.props()) {
        final int j = prop.anchor().joint();
        final var bind = matrix(actor.mesh().joints().get(j).restWorld()).mul(matrix(prop.anchor().offset()));
        this.upload(prop.mesh(), j, bind, prop.socket().bit());
      }
      // Ownership passes only once every mesh has uploaded successfully.
      for(final Texture texture : prepared.values()) this.resources.add(texture, Texture::delete);
    });
  }

  // Keep the same release stack for battle end. Draining it twice is harmless.
  static void construct(final ConstructionScope scope, final Runnable upload) {
    try {
      upload.run();
    } catch(final RuntimeException | Error error) {
      scope.rollback();
      throw error;
    }
  }

  private static Matrix4f matrix(final double[] data) {
    final var m = new Matrix4f();
    for(int i = 0; i < 16; i++) m.set(i / 4, i % 4, (float)data[i]);
    if(!m.isFinite()) throw new IllegalArgumentException("Invalid socket transform");
    return m;
  }

  private void texture(final byte[] bytes) {
    if(bytes != null) this.textures.computeIfAbsent(bytes, data -> this.resources.add(
      Texture.filteredPngBytes(this.manifest.label(), data), Texture::delete));
  }

  private static void put(final float[] data, final int i, final Vector3f v) {
    if(!v.isFinite()) throw new IllegalArgumentException("Invalid prop vertex");
    data[i] = v.x;
    data[i + 1] = v.y;
    data[i + 2] = v.z;
  }

  private void upload(final HdActorGlb.Asset asset, final int joint, final Matrix4f socket, final long propBit) {
    int index = 0;
    for(final var p : asset.primitives()) {
      final var material = asset.materials().get(p.materialIndex());
      this.texture(material.baseColor());
      if(this.pbr) {
        this.texture(material.normal());
        this.texture(material.metallicRoughness());
        this.texture(material.emissive());
      }
      final int n = p.vertexCount();
      final float[] vertices = new float[n * 16];
      final float[] tangents = this.pbr ? p.tangents().clone() : null;
      final int[] drivers = joint < 0 ? p.joints4() : new int[n * 4];
      final float[] weights = joint < 0 ? p.weights4() : new float[n * 4];
      if(drivers == null || weights == null) throw new IllegalArgumentException("Unbound body primitive");
      final var transform = socket == null ? null : new Matrix4f(socket).mul(matrix(p.nodeWorld()));
      final var normal = transform == null ? null : validatePropTransform(transform);
      final var v = new Vector3f();
      for(int i = 0; i < n; i++) {
        final int at = i * 16;
        System.arraycopy(p.positions(), i * 3, vertices, at, 3);
        System.arraycopy(p.normals(), i * 3, vertices, at + 4, 3);
        System.arraycopy(p.uvs(), i * 2, vertices, at + 7, 2);
        vertices[at + 9] = 3 << 7;
        Arrays.fill(vertices, at + 11, at + 15, 1f);
        if(!this.pbr) System.arraycopy(material.baseColorFactor(), 0, vertices, at + 11, 4);
        if(transform != null) {
          drivers[i * 4] = joint;
          weights[i * 4] = 1;
          put(vertices, at, transform.transformPosition(v.set(vertices[at], vertices[at + 1], vertices[at + 2])));
          put(vertices, at + 4, normal.transform(v.set(vertices[at + 4], vertices[at + 5], vertices[at + 6])).normalize());
          final int t = i * 4;
          if(tangents != null) put(tangents, t, transform.transformDirection(v.set(tangents[t], tangents[t + 1], tangents[t + 2])).normalize());
        }
      }
      HdLighting.vertices(vertices);
      final var gpu = this.resources.add(HdGpuSkin.createGeneric(this.manifest.label(), this.joints(), vertices, vertices,
        p.indices(), drivers, weights, tangents, true, this.manifest.cull() && !material.doubleSided()), HdGpuSkin::delete);
      if(gpu == null) throw new IllegalStateException("Actor mesh upload failed");
      this.draws.add(new Draw(gpu, material, joint >= 0 ? propBit : this.manifest.groups().getOrDefault(index, 0L),
        glows(this.manifest.additiveMaterials(), material, joint >= 0)));
      index++;
    }
  }

  static Matrix3f validatePropTransform(final Matrix4f transform) {
    if(!transform.isFinite()) throw new IllegalArgumentException("Invalid prop transform");
    final float det = transform.determinant();
    if(!Float.isFinite(det) || det < 0f) throw new IllegalArgumentException("Mirrored prop transform");
    if(det == 0f) throw new IllegalArgumentException("Singular prop");
    final var normal = transform.normal(new Matrix3f());
    if(!normal.isFinite()) throw new IllegalArgumentException("Singular prop");
    return normal;
  }

  /** Glowing surfaces need the surface shader; without it the actor is refused, so that they are never drawn solid */
  static void requireGlowShader(final List<String> additive, final boolean pbr) {
    if(!additive.isEmpty() && !pbr) throw new IllegalStateException("Glowing materials need the surface shader");
  }

  /** Only body materials named in the settings file glow; props never do */
  static boolean glows(final List<String> additive, final HdActorGlb.Material material, final boolean prop) {
    return !prop && material.name() != null && additive.contains(material.name());
  }

  /**
   * Draws a queued surface as added light, or leaves it exactly as queued. Texture alpha is used so that a texel with alpha 0 is never drawn solid in
   * the opaque pass, and the scene's lights are zeroed so that only the emissive colour is added.
   */
  static void blend(final QueuedModelSkinned q, final boolean glow) {
    if(!glow) return;
    q.translucency(Translucency.B_PLUS_F);
    q.useTextureAlpha();
    q.lightColour(new Matrix3f().zero());
    q.backgroundColour(new Vector3f());
  }

  public boolean matches(final Model124 model) throws Exception {
    return model.modelParts_00.length == this.manifest.parts() && this.manifest.fingerprint().equals(HdBattleFiles.fingerprint(model));
  }

  @Override public boolean supportsClonedDraw() { return true; }
  public boolean blendsPose() { return true; }
  public boolean skinsOnCard() { return true; }
  public long propMask() { return this.props; }
  public boolean hasProp() { return this.props != 0; }
  public boolean supportsPartVisibility(final long hidden) { return (hidden & ~this.supported) == 0; }
  public long retainedNativeMask(final long hidden) { return this.manifest.retained() & ~hidden; }
  static boolean visible(final long hidden, final long group) { return group == 0 || (hidden & group) != group; }

  private void surface(final QueuedModelSkinnedPbr q, final HdActorGlb.Material m) {
    final var base = m.baseColorFactor();
    final var e = m.emissiveFactor();
    q.baseColorFactor(base[0], base[1], base[2], base[3]).emissiveFactor(e[0], e[1], e[2])
      .pbrFactors(m.metallicFactor(), m.roughnessFactor(), m.normalScale(), m.alphaMode() == HdActorGlb.AlphaMode.MASK ? m.alphaCutoff() : 0);
    int maps = 0;
    if(m.normal() != null) { q.texture(this.textures.get(m.normal()), 2); maps |= QueuedModelSkinnedPbr.MAP_NORMAL; }
    if(m.metallicRoughness() != null) { q.texture(this.textures.get(m.metallicRoughness()), 3); maps |= QueuedModelSkinnedPbr.MAP_METALLIC_ROUGHNESS; }
    if(m.emissive() != null) { q.texture(this.textures.get(m.emissive()), 4); maps |= QueuedModelSkinnedPbr.MAP_EMISSIVE; }
    q.maps(maps);
  }

  public void queue(final Model124 model, final boolean useScissor, final Rect4i scissor, final boolean propVisible) {
    this.queue(model, useScissor, scissor, 0x40, null);
  }

  @Override public void queueScene(final Model124 model, final int flags, final org.joml.Vector3i tint) {
    this.queue(model, false, null, flags, tint);
  }

  private void queue(final Model124 model, final boolean useScissor, final Rect4i scissor, final int flags, final org.joml.Vector3i tint) {
    this.pose.solve(model, this.palette);
    GsGetLw(model.coord2_14, this.root);
    this.world.set(this.root).setTranslation(this.root.transfer);
    this.queued.clear();
    for(final var draw : this.draws) {
      if(!visible(model.partInvisible_f4, draw.hide())) continue;
      final QueuedModelSkinned q = this.pbr
        ? HdLighting.queueSkinnedPbr(RENDERER, draw.gpu().object, this.world, this.root)
        : HdLighting.queueSkinned(RENDERER, draw.gpu().object, this.world, this.root);
      if(q instanceof QueuedModelSkinnedPbr surface) this.surface(surface, draw.material());
      blend(q, draw.glow());
      HdBattleBody.sceneColour(q, flags, tint, draw.glow());
      q.palette(this.palette, this.joints());
      q.texture(this.textures.get(draw.material().baseColor()), 0).depthOffset(HdRenderContext.depthOffset(model));
      if(useScissor) q.scissor(scissor);
      this.queued.add(q);
    }
    if(tint == null && RENDERER.isInterpolating()) {
      if(NextTickPose.ENABLED) {
        float[] lookahead = null;
        if(this.nextPose == null) {
          this.nextPose = new NextTickPose();
        }
        if(this.nextPose.predict(model)) {
          if(this.nextPalette == null) {
            this.nextPalette = new float[this.palette.length];
          }
          this.pose.solve(this.nextPose.scratch(), this.nextPalette);
          lookahead = this.nextPalette;
        }
        this.blend.recordForward(RENDERER.interpolationTick() + 1, this.palette, lookahead, this.world, null, -1, model.keyframes_90, true);
      } else {
        this.blend.record(RENDERER.interpolationTick() + 1, this.palette, this.world, null, -1);
      }
      RENDERER.addPoseBlender(this.blend);
    } else {
      this.blend.forget();
    }
  }

  public int joints() { return this.pose.joints(); }
  public Vector3f pivot(final int j) { return this.pose.pivotOf(j); }
  public int parent(final int j) { return this.pose.parentOf(j); }
  public int[] order() { return this.pose.jointOrder(); }
  public void skin(final float[] p, final float[] v) { throw new UnsupportedOperationException(); }
  public void upload() { throw new UnsupportedOperationException(); }
  public void weapon(final Matrix4f world) { /* Socket meshes share the body palette. */ }
  public void palette(final float[] p) {
    for(final var q : this.queued) q.palette(p, this.joints());
  }
  public void body(final Matrix4f world) {
    this.root.set(world);
    this.root.transfer.set(world.m30(), world.m31(), world.m32());
    for(final var q : this.queued) {
      q.blendTransform(world);
      q.relight(this.root);
    }
  }

  public void delete() {
    this.resources.rollback();
    this.queued.clear();
    this.draws.clear();
    this.textures.clear();
  }
}
