package legend.game.textures;

import legend.core.gpu.Rect4i;
import org.lwjgl.system.MemoryStack;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.nio.file.Path;
import java.util.Arrays;

import static legend.core.IoHelper.pathToByteBuffer;
import static org.lwjgl.stb.STBImage.stbi_failure_reason;
import static org.lwjgl.stb.STBImage.stbi_image_free;
import static org.lwjgl.stb.STBImage.stbi_load_from_memory;
import static org.lwjgl.system.MemoryStack.stackPush;

public class Image {
  public final byte[] data;
  public final int width;
  public final int height;

  public Image(final byte[] data, final int width, final int height) {
    this.data = data;
    this.width = width;
    this.height = height;
  }

  public static Image load(final Path path) {
    final ByteBuffer imageBuffer;
    try {
      imageBuffer = pathToByteBuffer(path);
    } catch(final IOException e) {
      throw new RuntimeException(e);
    }

    return load(imageBuffer);
  }

  /** @param imageBuffer A whole image file, in a direct buffer */
  public static Image load(final ByteBuffer imageBuffer) {
    try(final MemoryStack stack = stackPush()) {
      final IntBuffer w = stack.mallocInt(1);
      final IntBuffer h = stack.mallocInt(1);
      final IntBuffer comp = stack.mallocInt(1);

      final ByteBuffer data = stbi_load_from_memory(imageBuffer, w, h, comp, 4);
      if(data == null) {
        throw new RuntimeException("Failed to load image: " + stbi_failure_reason());
      }

      try {
        final byte[] decompressed = new byte[data.limit()];
        data.get(0, decompressed);

        return new Image(decompressed, w.get(0), h.get(0));
      } finally {
        // The bytes are copied above, so the native decode buffer is no longer needed
        stbi_image_free(data);
      }
    }
  }

  /** Whether this region holds exactly the same picture as another image */
  public boolean regionEquals(final Rect4i region, final Image other) {
    if(region.w != other.width || region.h != other.height || region.x < 0 || region.y < 0 || region.x + region.w > this.width || region.y + region.h > this.height) {
      return false;
    }

    final int row = region.w * 4;
    for(int y = 0; y < region.h; y++) {
      final int from = ((region.y + y) * this.width + region.x) * 4;
      if(!Arrays.equals(this.data, from, from + row, other.data, y * row, (y + 1) * row)) {
        return false;
      }
    }

    return true;
  }
}
