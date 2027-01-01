package legend.game.inventory;

import legend.core.gte.MV;
import legend.game.types.Renderable58;
import legend.game.types.RenderableMetrics14;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SaveCardCornerTest {
  private static RenderableMetrics14 piece(final int u, final int v, final int x, final int y, final int width, final int clut) {
    return new RenderableMetrics14(u, v, x, y, clut, 0x2c, width, 8, width, 8);
  }

  /** The four pieces as the discs place them, and the others of the same card. */
  @Test
  void onlyTheStaircaseOfTheSaveCardIsReplaced() {
    final int clut = 64553;
    assertEquals(0, SaveCardCorner.slice(piece(16, 120, 16, 0, 16, clut)));
    assertEquals(1, SaveCardCorner.slice(piece(16, 128, 8, 8, 16, clut)));
    assertEquals(2, SaveCardCorner.slice(piece(16, 136, 0, 16, 16, clut)));
    assertEquals(3, SaveCardCorner.slice(piece(16, 144, 0, 24, 8, clut)));

    assertEquals(-1, SaveCardCorner.slice(piece(16, 152, 120, 56, 56, clut)));
    assertEquals(-1, SaveCardCorner.slice(piece(16, 96, 32, 0, 96, clut)));
    assertEquals(-1, SaveCardCorner.slice(piece(0, 128, 0, 32, 8, clut)));
    assertEquals(-1, SaveCardCorner.slice(piece(16, 128, 40, 8, 16, clut)), "used alone elsewhere");
    assertEquals(-1, SaveCardCorner.slice(piece(16, 128, 8, 8, 16, 64617)), "other colours");
  }

  @Test
  void theDiscsCornerStaysWithoutTheHdMenus() {
    assertNull(SaveCardCorner.queue(new Renderable58(), piece(16, 120, 16, 0, 16, 64553), new MV()));
  }

  /** No row may be empty, and the frame must leave the picture where its straight sides begin. */
  @Test
  void thePictureJoinsTheTwoSidesWithoutAHole() throws IOException {
    final BufferedImage image = ImageIO.read(SaveCardCorner.class.getResource(SaveCardCorner.PICTURE));
    final int scale = image.getWidth() / SaveCardCorner.SIZE;
    assertEquals(image.getWidth(), image.getHeight());

    for(int y = 0; y < image.getHeight(); y++) {
      int ink = 0;
      for(int x = 0; x < image.getWidth(); x++) {
        ink += image.getRGB(x, y) >>> 24 > 250 ? 1 : 0;
      }
      assertTrue(ink >= 2 * scale - 2, "row " + y);
    }

    final int last = image.getWidth() - 1;
    for(int i = 0; i < image.getWidth(); i++) {
      final boolean frame = i > 1 && i < 2 * scale - 2;
      final boolean empty = i > 2 * scale + 1;
      if(frame || empty) {
        assertEquals(frame ? 255 : 0, image.getRGB(last, i) >>> 24, "right side, row " + i);
        assertEquals(frame ? 255 : 0, image.getRGB(i, last) >>> 24, "bottom, column " + i);
      }
    }
  }
}
