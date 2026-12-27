package legend.game.wmap;

import legend.core.gpu.Bpp;
import legend.core.renderer.Obj;
import legend.core.renderer.QuadBuilder;
import legend.core.renderer.QueuedModelStandard;
import legend.core.renderer.Texture;
import legend.core.renderer.Translucency;
import legend.game.i18n.ChineseMenus;
import legend.game.i18n.ChineseScript;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import javax.annotation.Nullable;
import java.io.IOException;

/**
 * The name of the region in the corner of the world map, from a picture made by tools/lang/region_names.py. The one from the discs is in low resolution
 * and only in Simplified. Drawing our own also keeps mods from replacing the name by an English one, since they look for the original by its name.
 */
final class ChineseRegionName {
  private static final Logger LOGGER = LogManager.getFormatterLogger(ChineseRegionName.class);

  // Same as in region_names.py
  static final int SCALE = 8;
  static final int WIDTH = 128;
  static final int HEIGHT = 24;
  static final int COUNT = 8;

  static final String FILE = "regions.png";

  private final Texture texture;

  private ChineseRegionName(final Texture texture) {
    this.texture = texture;
  }

  /** @return Null if there is no picture for it, the one from the discs should be used then */
  @Nullable
  static ChineseRegionName load(final int region) {
    if(region < 0 || region >= COUNT) {
      return null;
    }

    try {
      final Texture texture = Texture.filteredPngBytes("Region names", ChineseMenus.resource(ChineseScript.current().fileName(FILE)));

      if(texture.width != WIDTH * SCALE || texture.height != COUNT * HEIGHT * SCALE) {
        texture.delete();
        throw new IOException("The region names have the wrong size");
      }

      texture.generateMipmaps();
      return new ChineseRegionName(texture);
    } catch(final IOException | RuntimeException e) {
      LOGGER.error("Failed to load the names of the regions, using the ones from the discs", e);
      return null;
    }
  }

  Obj build(final int region, final float x, final float y, final float z) {
    return new QuadBuilder("Chinese region name")
      .bpp(Bpp.BITS_24)
      .uv(0.0f, region / (float)COUNT)
      .uvSize(1.0f, 1.0f / COUNT)
      .pos(x, y, z)
      .posSize(WIDTH, HEIGHT)
      .build();
  }

  void prepare(final QueuedModelStandard model) {
    model
      .texture(this.texture)
      .translucency(Translucency.HALF_B_PLUS_HALF_F)
      .alpha(1.0f)
      .useTextureAlpha()
    ;
  }

  void delete() {
    this.texture.delete();
  }
}
