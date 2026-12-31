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
import legend.game.unpacker.FrenchDiscs;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import javax.annotation.Nullable;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static legend.core.GameEngine.GPU;
import static legend.core.GameEngine.RENDERER;
import static legend.game.Menus.uiFile_800bdc3c;

/**
 * The HD menus of the 4K pack write nine words of the menus in English. These are the same words in French, drawn by tools/french/images/libelles.py
 * in the places they have on the French discs. Without the HD menus the words come from the discs, as before.
 */
public final class FrenchLabels {
  private FrenchLabels() { }

  private static final Logger LOGGER = LogManager.getFormatterLogger(FrenchLabels.class);

  // Same as in libelles.py
  static final int SCALE = 12;
  static final int COLUMNS = 3;
  static final int CELL_WIDTH = 48;
  static final int CELL_HEIGHT = 24;
  static final int ORIGIN = 4;

  /** A piece's place in the picture of the menus */
  record Piece(int u, int v, int width, int height) { }

  private static final boolean ACTIVE = FrenchDiscs.enabled() && hdMenus(System.getProperty("scenery.managed", ""));

  private static Map<Piece, Integer> cells;
  private static Texture texture;
  private static Obj obj;
  private static boolean failed;

  static boolean hdMenus(final String modules) {
    return List.of(modules.split(",")).contains("hd_menus");
  }

  /**
   * @param clut       The colours the original piece would be drawn with
   * @param transforms Where it would be drawn, and its size
   * @return Null if the original should be drawn
   */
  @Nullable
  public static QueuedModelStandard queue(final Renderable58 renderable, final RenderableMetrics14 metrics, final int clut, final MV transforms) {
    if(!ACTIVE || failed || uiFile_800bdc3c == null || renderable.uiType_20 != uiFile_800bdc3c.uiElements_0000() || renderable.useOriginalTpage || renderable.widthCut != 0 || renderable.heightCut != 0) {
      return null;
    }

    try {
      final Integer cell = cells().get(new Piece((int)metrics.u_00, (int)metrics.v_01, metrics.width_08, metrics.height_0a));
      if(cell == null) {
        return null;
      }

      load();

      final MV place = new MV();
      place.scaling(transforms.m00() / metrics.width_08, transforms.m11() / metrics.height_0a, 1.0f);
      place.transfer.set(transforms.transfer);

      // The darkest colour of the palette, like the other words of the HD menus
      final int colour = GPU.getPixel15((clut & 0b111111) * 16 - 512 + 1, clut >>> 6);
      return RENDERER.queueOrthoModel(obj, place, QueuedModelStandard.class)
        .texture(texture)
        .vertices(cell * 4, 4)
        .colour((colour & 0x1f) / 31.0f * renderable.colour.x, (colour >>> 5 & 0x1f) / 31.0f * renderable.colour.y, (colour >>> 10 & 0x1f) / 31.0f * renderable.colour.z)
        .translucency(Translucency.HALF_B_PLUS_HALF_F)
        .useTextureAlpha()
      ;
    } catch(final IOException | RuntimeException e) {
      LOGGER.error("Failed to load the French labels", e);
      failed = true;
      return null;
    }
  }

  private static Map<Piece, Integer> cells() throws IOException {
    if(cells == null) {
      cells = readCells();
    }

    return cells;
  }

  static Map<Piece, Integer> readCells() throws IOException {
    final Map<Piece, Integer> cells = new HashMap<>();

    for(final String line : new String(resource("labels.tsv"), StandardCharsets.UTF_8).split("\n")) {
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

  static byte[] resource(final String name) throws IOException {
    try(final var in = FrenchLabels.class.getResourceAsStream("/french/menus/" + name)) {
      if(in == null) {
        throw new IOException(name + " is missing");
      }
      return in.readAllBytes();
    }
  }

  static int imageHeight(final int count) {
    return Math.ceilDiv(count, COLUMNS) * CELL_HEIGHT * SCALE;
  }

  private static void load() throws IOException {
    if(obj != null) {
      return;
    }

    final int count = cells().size();
    texture = Texture.filteredPngBytes("French menu labels", resource("labels.png"));
    if(texture.width != COLUMNS * CELL_WIDTH * SCALE || texture.height != imageHeight(count)) {
      texture.delete();
      throw new IOException("The labels have the wrong size");
    }
    texture.generateMipmaps();
    texture.persistent = true;

    final float width = CELL_WIDTH * SCALE / (float)texture.width;
    final float height = CELL_HEIGHT * SCALE / (float)texture.height;
    final QuadBuilder builder = new QuadBuilder("French menu labels");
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
    obj = builder.build();
    obj.persistent = true;
  }
}
