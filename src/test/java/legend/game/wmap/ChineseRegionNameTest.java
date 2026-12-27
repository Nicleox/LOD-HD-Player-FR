package legend.game.wmap;

import legend.game.i18n.ChineseMenus;
import legend.game.i18n.TraditionalText;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChineseRegionNameTest {
  private static final String[] FILES = {ChineseRegionName.FILE, "regions-tw.png"};

  @Test
  void picturesHaveEveryRegion() throws IOException {
    for(final String name : FILES) {
      final BufferedImage image = ImageIO.read(new ByteArrayInputStream(ChineseMenus.resource(name)));
      assertEquals(ChineseRegionName.WIDTH * ChineseRegionName.SCALE, image.getWidth());
      assertEquals(ChineseRegionName.COUNT * ChineseRegionName.HEIGHT * ChineseRegionName.SCALE, image.getHeight());
      assertTrue(Math.max(image.getWidth(), image.getHeight()) <= 4096);

      final List<Integer> names = new ArrayList<>();
      for(int region = 0; region < ChineseRegionName.COUNT; region++) {
        names.add(cell(image, region));
      }
      assertEquals(names.size(), names.stream().distinct().count(), name + " has the same name twice");
    }
  }

  /** The names are only in the script that draws them */
  @Test
  void traditionalNamesMatchTheTable() throws IOException {
    final BufferedImage simplified = ImageIO.read(new ByteArrayInputStream(ChineseMenus.resource(FILES[0])));
    final BufferedImage traditional = ImageIO.read(new ByteArrayInputStream(ChineseMenus.resource(FILES[1])));
    final var names = Pattern.compile("^ {4}\\('([^']+)', '([^']+)'\\),$", Pattern.MULTILINE).matcher(Files.readString(Path.of("tools", "lang", "region_names.py")));

    int region = 0;
    while(names.find()) {
      assertEquals(TraditionalText.instance().convert(names.group(1)), names.group(2));
      assertEquals(names.group(1).equals(names.group(2)), cell(simplified, region) == cell(traditional, region), names.group(1));
      region++;
    }
    assertEquals(ChineseRegionName.COUNT, region);
  }

  @Test
  void otherRegionsUseTheDisc() {
    assertEquals(ChineseRegionName.COUNT, Continent.NONE_8.continentNum);
    assertNull(ChineseRegionName.load(Continent.NONE_8.continentNum));
    assertNull(ChineseRegionName.load(-1));
  }

  /** @return Something that is different for every picture */
  private static int cell(final BufferedImage image, final int region) {
    final int height = ChineseRegionName.HEIGHT * ChineseRegionName.SCALE;
    boolean ink = false;
    int hash = 1;

    for(int y = 0; y < height; y++) {
      for(int x = 0; x < image.getWidth(); x++) {
        final int colour = image.getRGB(x, region * height + y);
        final boolean visible = colour >>> 24 != 0;
        // Would show up in the next name
        assertFalse(visible && (y < 2 || y >= height - 8 || x < 2 || x >= image.getWidth() - 2), "Region " + region);
        ink |= visible;
        hash = 31 * hash + (visible ? colour : 0);
      }
    }

    assertTrue(ink, "Region " + region);
    return hash;
  }
}
