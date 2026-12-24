package legend.game.inventory;

import legend.core.gte.MV;
import legend.game.i18n.ChineseMenus;
import legend.game.inventory.ChineseLabels.Piece;
import legend.game.types.Renderable58;
import legend.game.types.RenderableMetrics14;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChineseLabelsTest {
  /** The second half of "Don't Select" */
  private static final Piece EMPTY = new Piece(176, 80, 64, 16, false);

  @Test
  void usesTheOriginalWithoutTheChineseDiscs() {
    final RenderableMetrics14 metrics = new RenderableMetrics14(128, 176, 0, 0, 0xfc69, 0x102c, 8, 8, 8, 8);
    assertNull(ChineseLabels.queue(new Renderable58(), metrics, 0x7c69, new MV()));
  }

  @Test
  void everyNumberHasALabel() throws IOException {
    final Map<Piece, Integer> cells = ChineseLabels.readCells();

    for(int digit = 0; digit < 10; digit++) {
      assertEquals(digit, cells.get(new Piece(128 + digit * 8, 176, 8, 8, false)));
      assertTrue(cells.containsKey(new Piece(digit == 0 ? 88 : 8 + digit * 8, 32, 8, 8, true)));
    }
  }

  @Test
  void picturesHaveAllLabels() throws IOException {
    final Map<Piece, Integer> cells = ChineseLabels.readCells();

    for(final String name : new String[] {"labels.png", "labels-tw.png"}) {
      final BufferedImage image = ImageIO.read(new ByteArrayInputStream(ChineseMenus.resource(name)));
      assertEquals(ChineseLabels.COLUMNS * ChineseLabels.CELL_WIDTH * ChineseLabels.SCALE, image.getWidth());
      assertEquals(ChineseLabels.imageHeight(cells.size()), image.getHeight());

      cells.forEach((piece, cell) -> assertEquals(!piece.equals(EMPTY), hasInk(image, cell), name + ' ' + piece));
    }
  }

  @Test
  void coloursStayDifferent() {
    final int normal = ChineseLabels.colour(0x7c69);
    assertNotEquals(normal, ChineseLabels.colour(0x7c2b));
    assertNotEquals(normal, ChineseLabels.colour(0x7cab));
    assertNotEquals(normal, ChineseLabels.colour(0x7c6b));
    assertEquals(-1, ChineseLabels.colour(0x1234));
    assertEquals(0xff_ff_ff, ChineseLabels.resultsColour(0x7c6e));
    assertEquals(-1, ChineseLabels.resultsColour(0x7c69));
  }

  /** Also checks that nothing touches the edge of its cell, where it would show up in the next one */
  private static boolean hasInk(final BufferedImage image, final int cell) {
    final int width = ChineseLabels.CELL_WIDTH * ChineseLabels.SCALE;
    final int height = ChineseLabels.CELL_HEIGHT * ChineseLabels.SCALE;
    final int left = cell % ChineseLabels.COLUMNS * width;
    final int top = cell / ChineseLabels.COLUMNS * height;
    boolean ink = false;

    for(int y = 0; y < height; y++) {
      for(int x = 0; x < width; x++) {
        if(image.getRGB(left + x, top + y) >>> 24 != 0) {
          assertTrue(x >= 8 && y >= 8 && x < width - 8 && y < height - 8, "Cell " + cell);
          ink = true;
        }
      }
    }

    return ink;
  }
}
