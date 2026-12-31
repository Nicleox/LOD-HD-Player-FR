package legend.game.inventory;

import legend.core.gte.MV;
import legend.game.inventory.FrenchLabels.Piece;
import legend.game.types.Renderable58;
import legend.game.types.RenderableMetrics14;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.io.ByteArrayInputStream;
import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Runs with -Dlod.discs=french. */
class FrenchLabelsTest {
  @Test
  void everyWordIsDrawnAndNoneTouchesTheEdgeOfItsCell() throws IOException {
    final var cells = FrenchLabels.readCells();
    final var image = ImageIO.read(new ByteArrayInputStream(FrenchLabels.resource("labels.png")));
    assertEquals(9, cells.size());
    assertEquals(FrenchLabels.COLUMNS * FrenchLabels.CELL_WIDTH * FrenchLabels.SCALE, image.getWidth());
    assertEquals(FrenchLabels.imageHeight(cells.size()), image.getHeight());

    final int width = FrenchLabels.CELL_WIDTH * FrenchLabels.SCALE;
    final int height = FrenchLabels.CELL_HEIGHT * FrenchLabels.SCALE;
    for(final var entry : cells.entrySet()) {
      final int left = entry.getValue() % FrenchLabels.COLUMNS * width;
      final int top = entry.getValue() / FrenchLabels.COLUMNS * height;
      int ink = 0;
      for(int y = 0; y < height; y++) {
        for(int x = 0; x < width; x++) {
          if(image.getRGB(left + x, top + y) >>> 24 != 0) {
            ink++;
            assertTrue(x > 0 && y > 0 && x < width - 1 && y < height - 1, entry.getKey().toString());
          }
        }
      }
      assertTrue(ink > 1000, entry.getKey().toString());
    }
    assertTrue(cells.containsKey(new Piece(184, 168, 32, 8)));
  }

  @Test
  void theDiscsWordsStayWithoutTheHdMenus() {
    assertNull(FrenchLabels.queue(new Renderable58(), new RenderableMetrics14(184, 168, 0, 0, 0xfc69, 0x102c, 32, 8, 32, 8), 0x7c69, new MV()));
    assertTrue(FrenchLabels.hdMenus("hd_markers,hd_menus"));
    assertFalse(FrenchLabels.hdMenus("hd_menus_other"));
    assertFalse(FrenchLabels.hdMenus(""));
  }
}
