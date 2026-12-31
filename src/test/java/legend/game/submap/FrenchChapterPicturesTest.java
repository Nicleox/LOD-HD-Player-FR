package legend.game.submap;

import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.io.ByteArrayInputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Runs with -Dlod.discs=french. */
class FrenchChapterPicturesTest {
  @Test
  void everyStepOfEveryTitleHasTheShapeOfThePictureOnTheDisc() throws Exception {
    final var layout = ChapterTitleCard.Layout.FRENCH;
    for(int chapter = 1; chapter <= FrenchChapterPictures.CHAPTERS; chapter++) {
      for(final boolean number : new boolean[] {true, false}) {
        final int width = number ? layout.numberWidth() : 256;
        final int height = number ? 36 : layout.nameHeight();
        for(int step = -1; step < FrenchChapterPictures.STEPS; step++) {
          final String path = FrenchChapterPictures.path(chapter, number, step);
          final var image = ImageIO.read(new ByteArrayInputStream(FrenchChapterPictures.bytes(path)));
          final int scale = step <= 0 ? 8 : 4;
          assertEquals(width * scale, image.getWidth(), path);
          assertEquals(height * scale, image.getHeight(), path);
          assertEquals(step < 0, image.getColorModel().hasAlpha(), path);
          assertTrue(ink(image) > 0.02, path);
        }
      }
    }
  }

  private static double ink(final java.awt.image.BufferedImage image) {
    long sum = 0;
    for(int y = 0; y < image.getHeight(); y++) {
      for(int x = 0; x < image.getWidth(); x++) {
        final int argb = image.getRGB(x, y);
        sum += (argb & 0xff) * (argb >>> 24) / 255;
      }
    }
    return sum / 255.0 / image.getWidth() / image.getHeight();
  }
}
