package legend.game.inventory;

import legend.core.gpu.Bpp;
import legend.core.gte.MV;
import legend.core.renderer.Obj;
import legend.core.renderer.QuadBuilder;
import legend.core.renderer.QueuedModelStandard;
import legend.core.renderer.Texture;
import legend.core.renderer.Translucency;
import legend.game.types.Renderable58;
import legend.game.types.RenderableMetrics14;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import javax.annotation.Nullable;
import java.io.IOException;

import static legend.core.GameEngine.RENDERER;
import static legend.game.Menus.uiFile_800bdc3c;

/**
 * The cut corner of a save card is a staircase of four pieces. The HD menus of the 4K pack draw three of them shifted to the
 * wrong side, which leaves a hole in the frame. This draws the same corner in one picture, sliced like the pieces it replaces.
 * The picture is made by tools/french/images/coin.py. Without the HD menus the corner comes from the discs, as before.
 */
public final class SaveCardCorner {
  private SaveCardCorner() { }

  private static final Logger LOGGER = LogManager.getFormatterLogger(SaveCardCorner.class);

  static final String PICTURE = "/menus/save-card-corner.png";
  /** Both sides of the corner, same as in coin.py */
  static final int SIZE = 32;
  static final int SLICE = 8;

  private static final boolean ACTIVE = FrenchLabels.hdMenus(System.getProperty("scenery.managed", ""));

  private static Texture texture;
  private static Obj obj;
  private static boolean failed;

  /** Which slice of the corner a piece of the menus is, from top to bottom, or -1 */
  static int slice(final RenderableMetrics14 metrics) {
    final int row = (int)metrics.v_01 - 120;
    final boolean corner = metrics.u_00 == 16 && row >= 0 && row < SIZE && row % SLICE == 0 && metrics.height_0a == SLICE
      && metrics.width_08 == (row == SIZE - SLICE ? 8 : 16) && (metrics.clut_04 & 0x7fff) >>> 6 == 496;
    // Only where the pieces form the corner, not if another menu were to use one alone
    return corner && metrics.y_03 == row && metrics.x_02 == Math.max(0, 16 - row) ? row / SLICE : -1;
  }

  /** @return Null if the original should be drawn */
  @Nullable
  public static QueuedModelStandard queue(final Renderable58 renderable, final RenderableMetrics14 metrics, final MV transforms) {
    if(!ACTIVE || failed || uiFile_800bdc3c == null || renderable.uiType_20 != uiFile_800bdc3c.uiElements_0000() || renderable.useOriginalTpage || renderable.widthCut != 0 || renderable.heightCut != 0) {
      return null;
    }

    final int slice = slice(metrics);
    if(slice < 0) {
      return null;
    }

    try {
      load();
    } catch(final IOException | RuntimeException e) {
      LOGGER.error("Failed to load the corner of the save cards", e);
      failed = true;
      return null;
    }

    final float scaleX = transforms.m00() / metrics.width_08;
    final MV place = new MV();
    place.scaling(scaleX, transforms.m11() / metrics.height_0a, 1.0f);
    place.transfer.set(transforms.transfer).sub(metrics.x_02 * scaleX, 0.0f, 0.0f);

    return RENDERER.queueOrthoModel(obj, place, QueuedModelStandard.class)
      .texture(texture)
      .vertices(slice * 4, 4)
      .colour(renderable.colour)
      .translucency(Translucency.HALF_B_PLUS_HALF_F)
      .useTextureAlpha()
    ;
  }

  private static void load() throws IOException {
    if(obj != null) {
      return;
    }

    try(final var in = SaveCardCorner.class.getResourceAsStream(PICTURE)) {
      if(in == null) {
        throw new IOException(PICTURE + " is missing");
      }
      texture = Texture.filteredPngBytes("Save card corner", in.readAllBytes());
    }
    texture.generateMipmaps();
    texture.persistent = true;

    final QuadBuilder builder = new QuadBuilder("Save card corner");
    for(int y = 0; y < SIZE; y += SLICE) {
      builder
        .add()
        .bpp(Bpp.BITS_24)
        .uv(0.0f, y / (float)SIZE)
        .uvSize(1.0f, SLICE / (float)SIZE)
        .posSize(SIZE, SLICE)
      ;
    }
    obj = builder.build();
    obj.persistent = true;
  }
}
