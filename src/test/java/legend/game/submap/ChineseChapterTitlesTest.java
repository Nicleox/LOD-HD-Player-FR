package legend.game.submap;

import legend.game.i18n.TraditionalText;
import legend.game.unpacker.FileData;
import org.junit.jupiter.api.Test;

import java.awt.image.Raster;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** With made-up files in the disc's format */
class ChineseChapterTitlesTest {
  private static final int CLUT = 0x14;
  private static final int IMAGE = 0x8 + 0xc + 64;
  private static final int PIXELS = IMAGE + 0xc;
  private static final int OTHER_FILES = 7;

  /** 16 shades from transparent to white, and an unknown picture */
  private static List<FileData> files(final int height) {
    final List<FileData> files = new ArrayList<>();

    for(int step = 0; step < ChineseChapterTitles.STEPS; step++) {
      final FileData file = new FileData(new byte[PIXELS + ChineseChapterTitles.WIDTH / 2 * height]);
      file.writeInt(0x0, 0x10);
      file.writeInt(0x4, 0x8);
      file.writeInt(0x8, 0xc + 64);
      file.writeShort(0x10, 16);
      file.writeShort(0x12, 2);
      for(int i = 1; i < 16; i++) {
        final int shade = i * 2 + 1;
        file.writeShort(CLUT + i * 2, 0x8000 | shade << 10 | shade << 5 | shade);
      }
      file.writeInt(IMAGE, 0xc + ChineseChapterTitles.WIDTH / 2 * height);
      file.writeShort(IMAGE + 0x8, ChineseChapterTitles.WIDTH / 4);
      file.writeShort(IMAGE + 0xa, height);
      for(int i = PIXELS; i < file.size(); i++) {
        file.writeByte(i, 0x77);
      }
      files.add(file);
    }

    for(int i = 0; i < OTHER_FILES; i++) {
      files.add(new FileData(new byte[] {(byte)i}));
    }

    return files;
  }

  private static byte[] bytes(final FileData file) {
    final byte[] bytes = new byte[file.size()];
    file.read(bytes);
    return bytes;
  }

  @Test
  void nothingChangesWithoutTheChineseDiscs() {
    final List<FileData> files = files(ChineseChapterTitles.HEIGHT);
    assertSame(files, ChineseChapterTitles.translate(files, 0));
  }

  @Test
  void onlyThePixelsOfTheTitleAreReplaced() throws IOException {
    final Raster picture = ChineseChapterTitles.picture();

    for(int chapter = 0; chapter < ChineseChapterTitles.CHAPTERS; chapter++) {
      final List<FileData> files = files(ChineseChapterTitles.HEIGHT);
      final List<FileData> replaced = ChineseChapterTitles.replace(files, chapter, picture);
      assertEquals(files.size(), replaced.size());

      for(int i = ChineseChapterTitles.STEPS; i < files.size(); i++) {
        assertSame(files.get(i), replaced.get(i));
      }

      for(int step = 0; step < ChineseChapterTitles.STEPS; step++) {
        final byte[] before = bytes(files.get(step));
        final byte[] after = bytes(replaced.get(step));
        assertArrayEquals(bytes(files(ChineseChapterTitles.HEIGHT).get(step)), before, "The disc's own file was changed");
        assertEquals(before.length, after.length);

        int transparent = 0;
        int brightest = 0;
        for(int i = 0; i < after.length; i++) {
          if(i < PIXELS) {
            assertEquals(before[i], after[i]);
          } else {
            transparent += after[i] == 0 ? 1 : 0;
            brightest = Math.max(brightest, after[i] & 0xf);
          }
        }

        assertEquals(15, brightest, "Chapter " + chapter + ", picture " + step);
        assertTrue(transparent > (after.length - PIXELS) / 4, "Chapter " + chapter + ", picture " + step);

        // First pixel in the lower half, as on the discs
        final int x = chapter * ChineseChapterTitles.WIDTH;
        for(int i = 0; i < ChineseChapterTitles.WIDTH; i++) {
          final int colour = after[PIXELS + 30 * ChineseChapterTitles.WIDTH / 2 + i / 2] >> (i % 2 * 4) & 0xf;
          final int brightness = picture.getSample(x + i, step * ChineseChapterTitles.HEIGHT + 30, 0);
          assertTrue(brightness > 0 || colour == 0);
          assertTrue(brightness < 128 || colour >= 7);
        }
      }
    }
  }

  @Test
  void otherFilesAreNotTouched() throws IOException {
    final Raster picture = ChineseChapterTitles.picture();
    assertThrows(IOException.class, () -> ChineseChapterTitles.replace(files(60), 0, picture));
  }

  /** The titles are only in the script that draws them */
  @Test
  void titlesMatchTheTable() throws IOException {
    final var titles = Pattern.compile("\\('([^']+)', '([^']+)', \\d+, \\d+\\)").matcher(Files.readString(Path.of("tools", "lang", "chapter_titles.py")));

    int count = 0;
    while(titles.find()) {
      assertEquals(TraditionalText.instance().convert(titles.group(1)), titles.group(2));
      count++;
    }
    assertEquals(5, count);
  }
}
