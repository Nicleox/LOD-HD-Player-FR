package legend.game.combat.hd;

import legend.core.renderer.Texture;
import legend.game.hdactor.HdActorGlb;
import legend.game.hdactor.HdActorRegistry;
import org.lwjgl.stb.STBImage;
import org.lwjgl.system.MemoryStack;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayDeque;
import java.util.IdentityHashMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

/** CPU work owns only decoded pixels. The battle thread alone constructs, transfers or releases GPU objects. */
final class DragoonPreload implements AutoCloseable {
  private record Pixels(byte[] key, ByteBuffer data, int width, int height) {
    Texture upload(final String label) {
      return Texture.create(label, builder -> {
        builder.minFilter(true);
        builder.magFilter(true);
        builder.data(this.data, this.width, this.height);
      });
    }

    void free() { STBImage.stbi_image_free(this.data); }
  }

  static final class Decoded {
    final HdActorRegistry.Actor actor;
    private final ArrayDeque<Pixels> images = new ArrayDeque<>();

    Decoded(final HdActorRegistry.Actor actor) { this.actor = actor; }

    private void decode(final byte[] key) {
      if(key == null || this.images.stream().anyMatch(p -> p.key == key)) return;
      try(final var stack = MemoryStack.stackPush()) {
        final var width = stack.mallocInt(1);
        final var height = stack.mallocInt(1);
        final var data = STBImage.stbi_load_from_memory(ByteBuffer.allocateDirect(key.length).put(key).flip(),
          width, height, stack.mallocInt(1), 4);
        if(data == null) throw new IllegalArgumentException("Invalid actor texture");
        this.images.add(new Pixels(key, data, width.get(0), height.get(0)));
      }
    }

    private void decode(final HdActorGlb.Asset mesh, final boolean pbr) {
      for(final var primitive : mesh.primitives()) {
        final var m = mesh.materials().get(primitive.materialIndex());
        this.decode(m.baseColor());
        if(pbr) {
          this.decode(m.normal());
          this.decode(m.metallicRoughness());
          this.decode(m.emissive());
        }
      }
    }

    void free() {
      while(!this.images.isEmpty()) this.images.remove().free();
    }
  }

  private final CompletableFuture<Decoded> future;
  private final IdentityHashMap<byte[], Texture> textures = new IdentityHashMap<>();
  private HdBattleBody ready;
  private boolean closed;

  DragoonPreload(final CompletableFuture<Decoded> future) { this.future = future; }

  static DragoonPreload start(final HdActorRegistry registry, final String form, final boolean pbr) {
    return new DragoonPreload(CompletableFuture.supplyAsync(() -> {
      try {
        final var actor = registry.dragoon(form);
        final var decoded = new Decoded(actor);
        try {
          final boolean maps = pbr && actor.manifest().pbr();
          decoded.decode(actor.mesh(), maps);
          for(final var prop : actor.props()) decoded.decode(prop.mesh(), maps);
          return decoded;
        } catch(final RuntimeException | Error failure) {
          decoded.free();
          throw failure;
        }
      } catch(final IOException failure) {
        throw new CompletionException(failure);
      }
    }));
  }

  /** Advance by at most one texture or the geometry. Never wait on a drawing callback. */
  HdBattleBody advance(final java.util.function.BiFunction<HdActorRegistry.Actor, java.util.Map<byte[], Texture>, HdBattleBody> create) {
    if(this.closed || this.ready != null) return this.ready;
    final var decoded = this.future.getNow(null);
    if(decoded == null) return null;
    final var pixels = decoded.images.poll();
    if(pixels != null) {
      try {
        this.textures.put(pixels.key, pixels.upload(decoded.actor.manifest().label()));
      } finally {
        pixels.free();
      }
      return null;
    }
    this.ready = create.apply(decoded.actor, this.textures);
    this.textures.clear();
    return this.ready;
  }

  HdBattleBody take() {
    final var body = this.ready;
    this.ready = null;
    this.close();
    return body;
  }

  @Override public void close() {
    if(this.closed) return;
    this.closed = true;
    // A cancelled future would lose any native pixels still being decoded.
    this.future.thenAccept(Decoded::free);
    this.textures.values().forEach(Texture::delete);
    this.textures.clear();
    if(this.ready != null) this.ready.delete();
    this.ready = null;
  }
}
