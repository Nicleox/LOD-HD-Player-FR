package legend.game.submap;

import legend.core.gpu.Rect4i;
import legend.game.i18n.ChineseMenus;
import legend.game.i18n.ChineseScript;
import legend.game.tim.Tim;
import legend.game.unpacker.FileData;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.awt.image.Raster;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * The titles of the chapters in Traditional Chinese, from a picture made by tools/lang/chapter_titles.py. The discs only have them in Simplified. Ours are
 * put into the disc's files, with its colours, so nothing else has to know about them. The numbers of the chapters are the same in both scripts.
 */
final class ChineseChapterTitles {
  private ChineseChapterTitles() { }

  private static final Logger LOGGER = LogManager.getFormatterLogger(ChineseChapterTitles.class);

  // Same as in chapter_titles.py
  static final String FILE = "titles-tw.png";
  static final int CHAPTERS = 4;
  /** From sharp to blurred, the first files of each chapter */
  static final int STEPS = 6;
  static final int WIDTH = 256;
  static final int HEIGHT = 61;

  /**
   * @param files   The files of the chapter's title
   * @param chapter Starts at 0
   * @return The same files, unless the game is shown in Traditional Chinese
   */
  static List<FileData> translate(final List<FileData> files, final int chapter) {
    if(!ChineseScript.traditional()) {
      return files;
    }

    try {
      return replace(files, chapter, picture());
    } catch(final IOException | RuntimeException e) {
      LOGGER.error("Failed to load the Traditional chapter title, using the one from the disc", e);
      return files;
    }
  }

  static Raster picture() throws IOException {
    final BufferedImage image = ImageIO.read(new ByteArrayInputStream(ChineseMenus.resource(FILE)));

    if(image == null || image.getWidth() != CHAPTERS * WIDTH || image.getHeight() != STEPS * HEIGHT) {
      throw new IOException("The chapter titles have the wrong size");
    }

    return image.getRaster();
  }

  static List<FileData> replace(final List<FileData> files, final int chapter, final Raster picture) throws IOException {
    final List<FileData> replaced = new ArrayList<>(files);

    for(int step = 0; step < STEPS; step++) {
      replaced.set(step, replace(files.get(step), chapter * WIDTH, step * HEIGHT, picture));
    }

    return replaced;
  }

  private static FileData replace(final FileData file, final int left, final int top, final Raster picture) throws IOException {
    final FileData copy = new FileData(file.getBytes().clone());
    final Tim tim = new Tim(copy);
    final Rect4i rect = tim.getImageRect();

    // 16 colours, 4 pixels for one of the video memory
    if((tim.getFlags() & 0xf) != 0x8 || rect.w != WIDTH / 4 || rect.h != HEIGHT) {
      throw new IOException("Unexpected title on the disc");
    }

    int brightest = 1;
    for(int y = 0; y < HEIGHT; y++) {
      for(int x = 0; x < WIDTH; x++) {
        brightest = Math.max(brightest, picture.getSample(left + x, top + y, 0));
      }
    }

    final int[] colours = colours(copy, tim.getClutOffset(), brightest);
    final int offset = tim.getImageOffset();
    for(int y = 0; y < HEIGHT; y++) {
      for(int x = 0; x < WIDTH; x += 2) {
        final int first = colours[picture.getSample(left + x, top + y, 0)];
        final int second = colours[picture.getSample(left + x + 1, top + y, 0)];
        copy.writeByte(offset + (y * WIDTH + x) / 2, first | second << 4);
      }
    }

    return copy;
  }

  /** The closest of the disc's shades of grey for every brightness up to the highest one */
  private static int[] colours(final FileData file, final int offset, final int brightest) {
    final int[] shades = new int[16];
    int lightest = 0;
    for(int i = 0; i < shades.length; i++) {
      shades[i] = file.readUShort(offset + i * 2) & 0x1f;
      lightest = Math.max(lightest, shades[i]);
    }

    final int[] colours = new int[brightest + 1];
    for(int brightness = 0; brightness < colours.length; brightness++) {
      final float shade = brightness * lightest / (float)brightest;

      for(int i = 1; i < shades.length; i++) {
        if(Math.abs(shades[i] - shade) < Math.abs(shades[colours[brightness]] - shade)) {
          colours[brightness] = i;
        }
      }
    }

    return colours;
  }
}
