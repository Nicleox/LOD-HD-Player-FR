package legend.game.textures;

import legend.core.gpu.Rect4i;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Freeing the native decode buffer must not corrupt the copied bytes, even across many loads. */
class ImageLoadTest {
  @Test
  void decodedBytesSurviveFreeingTheNativeBuffer(@TempDir final Path dir) throws IOException {
    final BufferedImage source = new BufferedImage(4, 2, BufferedImage.TYPE_INT_ARGB);
    source.setRGB(0, 0, 0xff102030);
    source.setRGB(3, 1, 0x80a0b0c0);
    final Path png = dir.resolve("t.png");
    ImageIO.write(source, "png", png.toFile());

    for(int i = 0; i < 200; i++) {
      final Image image = Image.load(png);
      assertEquals(4, image.width);
      assertEquals(2, image.height);
      assertEquals(4 * 2 * 4, image.data.length);
      assertEquals(0x10, image.data[0] & 0xff);
      assertEquals(0x20, image.data[1] & 0xff);
      assertEquals(0x30, image.data[2] & 0xff);
      assertEquals(0xff, image.data[3] & 0xff);
      assertEquals(0xa0, image.data[(1 * 4 + 3) * 4] & 0xff);
      assertEquals(0x80, image.data[(1 * 4 + 3) * 4 + 3] & 0xff);
    }
  }

  /** Save cards show the game's own portrait only when the copy in the save is the same picture. */
  @Test
  void aRegionIsComparedPixelByPixel() {
    final byte[] atlas = new byte[4 * 3 * 4];
    for(int i = 0; i < atlas.length; i++) {
      atlas[i] = (byte)i;
    }
    final Image sheet = new Image(atlas, 4, 3);
    final byte[] part = new byte[2 * 2 * 4];
    System.arraycopy(atlas, (1 * 4 + 1) * 4, part, 0, 8);
    System.arraycopy(atlas, (2 * 4 + 1) * 4, part, 8, 8);

    assertTrue(sheet.regionEquals(new Rect4i(1, 1, 2, 2), new Image(part, 2, 2)));
    assertFalse(sheet.regionEquals(new Rect4i(0, 1, 2, 2), new Image(part, 2, 2)));
    assertFalse(sheet.regionEquals(new Rect4i(1, 1, 2, 2), new Image(part, 1, 4)));
    assertFalse(sheet.regionEquals(new Rect4i(3, 2, 2, 2), new Image(part, 2, 2)), "outside the sheet");

    part[15]++;
    assertFalse(sheet.regionEquals(new Rect4i(1, 1, 2, 2), new Image(part, 2, 2)));
  }
}
