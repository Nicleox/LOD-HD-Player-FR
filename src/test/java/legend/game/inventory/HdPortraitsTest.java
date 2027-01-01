package legend.game.inventory;

import legend.game.textures.Image;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.legendofdragoon.modloader.registries.RegistryId;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class HdPortraitsTest {
  @Test
  void onlyTheModuleTheLauncherSelectedIsRead() {
    assertEquals(Path.of("m.jar"), HdPortraits.module("hd_markers,hd_menus", "m.jar"));
    assertNull(HdPortraits.module("hd_markers", "m.jar"));
    assertNull(HdPortraits.module("hd_menus", null));
    assertNull(HdPortraits.find(new RegistryId("lod", "dart")), "no HD menus in the tests");
  }

  @Test
  void portraitsAreReadFromTheModuleAndReduced(@TempDir final Path dir) throws IOException {
    final Path jar = dir.resolve("menus.jar");
    try(final ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(jar))) {
      for(final int[] size : new int[][]{{1024, 1024}, {64, 32}}) {
        final BufferedImage picture = new BufferedImage(size[0], size[1], BufferedImage.TYPE_INT_ARGB);
        picture.setRGB(0, 0, 0xff2040a0);
        zip.putNextEntry(new ZipEntry(HdPortraits.FOLDER + (size[0] == 1024 ? "dart" : "wide") + ".png"));
        ImageIO.write(picture, "png", zip);
        zip.closeEntry();
      }
    }

    final Image dart = HdPortraits.read(jar, "dart");
    assertNotNull(dart);
    assertEquals(HdPortraits.MAX_SIZE, dart.width);
    assertEquals(HdPortraits.MAX_SIZE, dart.height);
    assertEquals(0x20, dart.data[0]);
    assertNull(HdPortraits.read(jar, "nobody"));
    assertThrows(IOException.class, () -> HdPortraits.read(jar, "wide"));
    assertThrows(IOException.class, () -> HdPortraits.read(dir.resolve("missing.jar"), "dart"));
  }

  @Test
  void transparentPixelsDoNotDarkenTheEdge() {
    final byte[] pixels = {(byte)200, 100, 50, (byte)255, 0, 0, 0, 0, (byte)200, 100, 50, (byte)255, 0, 0, 0, 0};
    assertArrayEquals(new byte[]{(byte)200, 100, 50, (byte)128}, HdPortraits.half(new Image(pixels, 2, 2)).data);
    assertArrayEquals(new byte[4], HdPortraits.half(new Image(new byte[16], 2, 2)).data);
  }
}
