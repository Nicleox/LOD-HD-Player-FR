package legend.game.inventory;

import legend.core.renderer.Texture;
import legend.core.renderer.TextureDataFormat;
import legend.core.renderer.TextureDataType;
import legend.core.renderer.TextureInternalFormat;
import legend.game.textures.Image;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.legendofdragoon.modloader.registries.RegistryId;
import org.lwjgl.BufferUtils;

import javax.annotation.Nullable;
import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * The HD menus of the 4K pack replace the portraits once a game is running. The save cards of the title screen come before
 * that, so they ask for the same pictures here. They are read from the player's own copy of the pack, never shipped with the game.
 */
public final class HdPortraits {
  private HdPortraits() { }

  private static final Logger LOGGER = LogManager.getFormatterLogger(HdPortraits.class);

  static final String FOLDER = "seraphim/hdmenus/portraits/";
  /** A portrait is 48 units wide, 432 pixels on a 4K screen */
  static final int MAX_SIZE = 512;
  private static final long MAX_BYTES = 16 << 20;

  @Nullable
  private static final Path MODULE = module(System.getProperty("scenery.managed", ""), System.getProperty("scenery.module.hd_menus"));
  private static final Map<String, Texture> TEXTURES = new HashMap<>();

  @Nullable
  static Path module(final String modules, @Nullable final String path) {
    return FrenchLabels.hdMenus(modules) && path != null ? Path.of(path) : null;
  }

  /** @return Null without the HD menus, or if they have no portrait for this character */
  @Nullable
  public static Texture find(final RegistryId character) {
    // Only the game's own characters, another mod may well have a Dart too
    if(MODULE == null || !"lod".equals(character.modId())) {
      return null;
    }

    final String name = character.entryId();
    if(!TEXTURES.containsKey(name)) {
      Texture texture = null;
      try {
        final Image image = read(MODULE, name);
        texture = image != null ? upload(name, image) : null;
      } catch(final IOException | RuntimeException e) {
        LOGGER.warn("Failed to load the HD portrait of %s, keeping the original", name, e);
      }
      TEXTURES.put(name, texture);
    }

    return TEXTURES.get(name);
  }

  @Nullable
  static Image read(final Path module, final String name) throws IOException {
    try(final ZipFile zip = new ZipFile(module.toFile())) {
      final ZipEntry entry = zip.getEntry(FOLDER + name + ".png");
      if(entry == null) {
        return null;
      }
      if(entry.getSize() > MAX_BYTES) {
        throw new IOException("Portrait too large");
      }

      final byte[] png = zip.getInputStream(entry).readNBytes((int)MAX_BYTES);
      Image image = Image.load(BufferUtils.createByteBuffer(png.length).put(png).flip());
      if(image.width != image.height) {
        throw new IOException("Expected a square portrait");
      }
      while(image.width > MAX_SIZE && image.width % 2 == 0) {
        image = half(image);
      }
      return image;
    }
  }

  /** Averages blocks of four pixels. Transparent ones don't count towards the colour, or the edges would darken. */
  static Image half(final Image image) {
    final int width = image.width / 2;
    final int height = image.height / 2;
    final byte[] out = new byte[width * height * 4];

    for(int y = 0; y < height; y++) {
      for(int x = 0; x < width; x++) {
        int alpha = 0;
        final int[] colour = new int[3];
        for(int i = 0; i < 4; i++) {
          final int from = ((y * 2 + i / 2) * image.width + x * 2 + i % 2) * 4;
          final int a = image.data[from + 3] & 0xff;
          alpha += a;
          for(int c = 0; c < 3; c++) {
            colour[c] += (image.data[from + c] & 0xff) * a;
          }
        }

        final int to = (y * width + x) * 4;
        for(int c = 0; c < 3 && alpha != 0; c++) {
          out[to + c] = (byte)((colour[c] + alpha / 2) / alpha);
        }
        out[to + 3] = (byte)((alpha + 2) / 4);
      }
    }

    return new Image(out, width, height);
  }

  private static Texture upload(final String name, final Image image) {
    final Texture texture = Texture.create("HD save portrait " + name, builder -> {
      builder.internalFormat(TextureInternalFormat.RGBA_8);
      builder.dataFormat(TextureDataFormat.RGBA);
      builder.dataType(TextureDataType.UBYTE);
      builder.minFilter(true);
      builder.magFilter(true);
      builder.data(BufferUtils.createByteBuffer(image.data.length).put(image.data).flip(), image.width, image.height);
    });
    texture.generateMipmaps();
    texture.persistent = true;
    return texture;
  }
}
