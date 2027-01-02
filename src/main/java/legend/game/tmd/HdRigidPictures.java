package legend.game.tmd;

import legend.core.renderer.Texture;
import legend.core.renderer.TextureDataFormat;
import legend.core.renderer.TextureDataType;
import legend.core.renderer.TextureInternalFormat;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.lwjgl.BufferUtils;
import org.lwjgl.system.MemoryStack;

import javax.annotation.Nullable;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import static org.lwjgl.stb.STBImage.stbi_failure_reason;
import static org.lwjgl.stb.STBImage.stbi_image_free;
import static org.lwjgl.stb.STBImage.stbi_load_from_memory;

/**
 * The pictures of the painted {@link HdRigidParts}: a PNG next to the shape, with the same name. Several actors of a map can be the same
 * creature, so they share one texture, which is freed with the last of them. The file is decoded while the map loads, away from the
 * thread that draws.
 */
public final class HdRigidPictures {
  private static final Logger LOGGER = LogManager.getLogger(HdRigidPictures.class);

  private record Pixels(ByteBuffer data, int width, int height) { }

  private static final class Shared {
    private final Texture texture;
    private int users;

    private Shared(final Texture texture) {
      this.texture = texture;
    }
  }

  /** Decoded, not on the graphics card yet */
  private static final Map<String, Pixels> DECODED = new HashMap<>();
  private static final Map<String, Shared> SHARED = new HashMap<>();

  private HdRigidPictures() { }

  static boolean exists(final String modelSha) {
    return HdRigidPictures.class.getResource(file(modelSha)) != null;
  }

  private static String file(final String modelSha) {
    return HdRigidParts.FOLDER + modelSha + ".png";
  }

  /** From any thread. The map that is being left may still show the picture, but frees it before the next one draws. */
  static synchronized void prepare(final String modelSha) {
    if(!DECODED.containsKey(modelSha)) {
      final Pixels pixels = decode(modelSha);
      if(pixels != null) {
        DECODED.put(modelSha, pixels);
      }
    }
  }

  /** Another map loads: frees what was decoded for actors that never came. */
  public static synchronized void forgetUnused() {
    List.copyOf(DECODED.keySet()).forEach(HdRigidPictures::forget);
  }

  private static void forget(final String modelSha) {
    final Pixels pixels = DECODED.remove(modelSha);
    if(pixels != null) {
      stbi_image_free(pixels.data);
    }
  }

  /**
   * The picture of this model for one more actor, or null when it cannot be read: the original is then drawn from now on.
   * Each call needs one {@link #release}.
   */
  @Nullable
  public static Texture acquire(final String modelSha) {
    final Texture texture = acquire(modelSha, HdRigidPictures::upload);
    if(texture == null) {
      HdRigidParts.refuse(modelSha);
    }
    return texture;
  }

  @Nullable
  static synchronized Texture acquire(final String modelSha, final Function<String, Texture> upload) {
    if(!inUse(modelSha)) {
      final Texture texture = upload.apply(modelSha);
      if(texture == null) {
        return null;
      }
      SHARED.put(modelSha, new Shared(texture));
    }

    forget(modelSha);
    final Shared shared = SHARED.get(modelSha);
    shared.users++;
    return shared.texture;
  }

  /** One actor less. False when the texture is not one of these: its owner then deletes it. */
  public static synchronized boolean release(final Texture texture) {
    for(final var entry : SHARED.entrySet()) {
      final Shared shared = entry.getValue();
      if(shared.texture == texture) {
        shared.users--;
        if(shared.users <= 0) {
          texture.delete();
          SHARED.remove(entry.getKey());
        }
        return true;
      }
    }

    return false;
  }

  /** The engine can free every texture at once when it changes state */
  private static boolean inUse(final String modelSha) {
    final Shared shared = SHARED.get(modelSha);
    return shared != null && !shared.texture.isDeleted();
  }

  @Nullable
  private static Texture upload(final String modelSha) {
    final Pixels ready = DECODED.remove(modelSha);
    final Pixels pixels = ready != null ? ready : decode(modelSha);
    if(pixels == null) {
      return null;
    }

    try {
      final Texture texture = Texture.create("HD picture of model " + modelSha.substring(0, 8), builder -> {
        builder.internalFormat(TextureInternalFormat.RGBA_8);
        builder.dataFormat(TextureDataFormat.RGBA);
        builder.dataType(TextureDataType.UBYTE);
        builder.minFilter(true);
        builder.magFilter(true);
        builder.wrapS(false);
        builder.wrapT(false);
        builder.data(pixels.data, pixels.width, pixels.height);
      });
      texture.generateMipmaps();
      return texture;
    } finally {
      stbi_image_free(pixels.data);
    }
  }

  @Nullable
  private static Pixels decode(final String modelSha) {
    try(final InputStream resource = HdRigidPictures.class.getResourceAsStream(file(modelSha)); final MemoryStack stack = MemoryStack.stackPush()) {
      if(resource == null) {
        throw new IOException("No picture");
      }

      final byte[] png = resource.readAllBytes();
      final ByteBuffer compressed = BufferUtils.createByteBuffer(png.length).put(png).flip();
      final IntBuffer width = stack.mallocInt(1);
      final IntBuffer height = stack.mallocInt(1);
      final ByteBuffer pixels = stbi_load_from_memory(compressed, width, height, stack.mallocInt(1), 4);
      if(pixels == null) {
        throw new IOException(stbi_failure_reason());
      }

      return new Pixels(pixels, width.get(0), height.get(0));
    } catch(final IOException failure) {
      LOGGER.warn("HD picture of model {} is unreadable, drawing the original", modelSha, failure);
      return null;
    }
  }
}
