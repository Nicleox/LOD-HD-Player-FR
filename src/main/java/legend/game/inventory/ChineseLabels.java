package legend.game.inventory;

import legend.core.gpu.Bpp;
import legend.core.gte.MV;
import legend.core.renderer.Obj;
import legend.core.renderer.QuadBuilder;
import legend.core.renderer.QueuedModelStandard;
import legend.core.renderer.Texture;
import legend.core.renderer.Translucency;
import legend.game.i18n.ChineseMenus;
import legend.game.i18n.ChineseScript;
import legend.game.types.Renderable58;
import legend.game.types.RenderableMetrics14;
import legend.game.types.UiType;
import legend.game.unpacker.ChineseDiscs;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import javax.annotation.Nullable;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;

import static legend.core.GameEngine.RENDERER;
import static legend.game.Menus.uiFile_800bdc3c;

/**
 * Sharp numbers and Chinese words for the menus. On the discs they are pieces of one picture, in low resolution and in English. Ours are drawn
 * in the same places, from pictures made by tools/lang/menu_labels.py. The original piece is drawn if ours can't be loaded, if we have none for it,
 * or without the Chinese discs.
 */
public final class ChineseLabels {
  private ChineseLabels() { }

  private static final Logger LOGGER = LogManager.getFormatterLogger(ChineseLabels.class);

  // Same as in menu_labels.py
  static final int SCALE = 10;
  static final int COLUMNS = 6;
  static final int CELL_WIDTH = 60;
  static final int CELL_HEIGHT = 28;
  static final int ORIGIN = 6;

  /** A piece's place in the picture of the menus */
  record Piece(int u, int v, int width, int height) { }

  private record Sheet(Texture texture, Obj obj) { }

  private static Map<Piece, Integer> cells;
  private static final Map<ChineseScript, Sheet> sheets = new EnumMap<>(ChineseScript.class);
  private static boolean failed;

  /**
   * @param clut       The colours the original piece would be drawn with
   * @param transforms Where it would be drawn, and its size
   * @return Null if the original should be drawn
   */
  @Nullable
  public static QueuedModelStandard queue(final Renderable58 renderable, final RenderableMetrics14 metrics, final int clut, final MV transforms) {
    if(failed || !ChineseDiscs.enabled() || !isMenuPicture(renderable.uiType_20) || renderable.useOriginalTpage) {
      return null;
    }

    final int colour = colour(clut);
    if(colour == -1) {
      return null;
    }

    try {
      final Integer cell = cells().get(new Piece((int)metrics.u_00, (int)metrics.v_01, metrics.width_08, metrics.height_0a));
      if(cell == null) {
        return null;
      }

      final Sheet sheet = sheet(ChineseScript.current(), cells().size());
      final MV place = new MV();
      place.scaling(transforms.m00() / metrics.width_08, transforms.m11() / metrics.height_0a, 1.0f);
      place.transfer.set(transforms.transfer);

      return RENDERER.queueOrthoModel(sheet.obj, place, QueuedModelStandard.class)
        .texture(sheet.texture)
        .vertices(cell * 4, 4)
        .colour((colour >>> 16) / 255.0f * renderable.colour.x, (colour >>> 8 & 0xff) / 255.0f * renderable.colour.y, (colour & 0xff) / 255.0f * renderable.colour.z)
        .translucency(Translucency.HALF_B_PLUS_HALF_F)
        .alpha(1.0f)
        .useTextureAlpha()
      ;
    } catch(final IOException | RuntimeException e) {
      LOGGER.error("Failed to load the Chinese labels, using the ones from the discs", e);
      failed = true;
      return null;
    }
  }

  private static boolean isMenuPicture(final UiType type) {
    return uiFile_800bdc3c != null && type == uiFile_800bdc3c.uiElements_0000();
  }

  /** The darkest colour of each palette, or -1 for those that aren't used for text */
  static int colour(final int clut) {
    return switch(clut) {
      case 0x7c69 -> 0x40_30_28;
      case 0x7c29 -> 0x40_20_08;
      case 0x7ca9 -> 0x88_60_40; // Row numbers, colons
      case 0x7c2b -> 0xb0_10_08; // Worse, or low HP
      case 0x7cab -> 0xb8_60_00; // Half HP
      case 0x7c6b -> 0x40_68_b0; // Better
      case 0x7fa9 -> 0x78_00_00; // Can't be selected
      default -> -1;
    };
  }

  private static Map<Piece, Integer> cells() throws IOException {
    if(cells == null) {
      cells = readCells();
    }

    return cells;
  }

  static Map<Piece, Integer> readCells() throws IOException {
    final Map<Piece, Integer> cells = new HashMap<>();

    for(final String line : new String(ChineseMenus.resource("labels.tsv"), StandardCharsets.UTF_8).split("\n")) {
      if(!line.startsWith("#") && !line.isBlank()) {
        final String[] parts = line.strip().split("\t");
        final Piece piece = new Piece(Integer.parseInt(parts[0]), Integer.parseInt(parts[1]), Integer.parseInt(parts[2]), Integer.parseInt(parts[3]));

        if(cells.put(piece, cells.size()) != null) {
          throw new IOException("Two labels for " + piece);
        }
      }
    }

    return cells;
  }

  static int imageHeight(final int count) {
    return Math.ceilDiv(count, COLUMNS) * CELL_HEIGHT * SCALE;
  }

  private static Sheet sheet(final ChineseScript script, final int count) throws IOException {
    Sheet sheet = sheets.get(script);

    if(sheet == null) {
      final Texture texture = Texture.filteredPngBytes("Menu labels", ChineseMenus.resource(script.fileName("labels.png")));

      if(texture.width != COLUMNS * CELL_WIDTH * SCALE || texture.height != imageHeight(count)) {
        texture.delete();
        throw new IOException("The labels have the wrong size");
      }

      texture.generateMipmaps();
      texture.persistent = true;

      final float width = CELL_WIDTH * SCALE / (float)texture.width;
      final float height = CELL_HEIGHT * SCALE / (float)texture.height;
      final QuadBuilder builder = new QuadBuilder("Menu labels");

      for(int i = 0; i < count; i++) {
        builder
          .add()
          .bpp(Bpp.BITS_24)
          .uv(i % COLUMNS * width, i / COLUMNS * height)
          .uvSize(width, height)
          .pos(-ORIGIN, -ORIGIN, 0.0f)
          .posSize(CELL_WIDTH, CELL_HEIGHT)
        ;
      }

      sheet = new Sheet(texture, builder.build());
      sheet.obj.persistent = true;
      sheets.put(script, sheet);
    }

    return sheet;
  }
}
