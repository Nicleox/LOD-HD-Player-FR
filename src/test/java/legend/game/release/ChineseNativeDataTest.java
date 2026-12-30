package legend.game.release;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ChineseNativeDataTest {
  @Test
  void restoresAllFuenoSizesWithoutChangingTextOrCode(@TempDir final Path root) throws IOException {
    final byte[] original = new byte[19948];
    final var input = java.nio.ByteBuffer.wrap(original).order(java.nio.ByteOrder.LITTLE_ENDIAN);
    final int[] text = {1, 2, 0xa708, 3, 0xa1ff, 4, 0xb001, 5, 0xa1ff, 6, 0xa0ff};
    for(int i = 0; i < text.length; i++) input.putShort(0x4700 + i * 2, (short)text[i]);
    for(int i = 0; i < 36; i++) input.putInt(0x458c + i * 4, (0x4700 - 0x458c) / 4);
    final byte[] fixed = ChineseNativeData.restoreFuenoTextboxSizes(original);
    assertEquals(original.length + 288, fixed.length);
    final var output = java.nio.ByteBuffer.wrap(fixed).order(java.nio.ByteOrder.LITTLE_ENDIAN);
    for(int i = 0; i < 36; i++) {
      final int address = 0x461c + output.getInt(0x461c + i * 4) * 4;
      assertEquals(original.length + i * 8, address);
      assertEquals(3, output.getInt(address));
      assertEquals(3, output.getInt(address + 4));
    }
    final byte[] prefix = java.util.Arrays.copyOf(fixed, original.length);
    System.arraycopy(original, 0x461c, prefix, 0x461c, 36 * 4);
    assertArrayEquals(original, prefix);

    final String name = "SECT/DRGN22.BIN/942/1";
    final Path path = root.resolve(name);
    Files.createDirectories(path.getParent());
    final byte[] custom = original.clone();
    custom[0] = 1;
    Files.write(path, custom);
    ChineseNativeData.repairFueno(root, name, ReleaseFiles.sha256(original), ReleaseFiles.sha256(fixed));
    assertArrayEquals(custom, Files.readAllBytes(path));
    assertFalse(Files.exists(root.resolve("tmp")));

    Files.write(path, original);
    assertThrows(IOException.class, () -> ChineseNativeData.repairFueno(root, name, ReleaseFiles.sha256(original), "wrong"));
    assertArrayEquals(original, Files.readAllBytes(path));
    assertFalse(Files.exists(root.resolve("tmp")));
    for(int pass = 0; pass < 2; pass++) {
      ChineseNativeData.repairFueno(root, name, ReleaseFiles.sha256(original), ReleaseFiles.sha256(fixed));
      assertArrayEquals(fixed, Files.readAllBytes(path));
    }
    try(final var left = Files.list(root.resolve("tmp"))) { assertEquals(0, left.count()); }
  }

  @Test
  void rejectsTruncatedFuenoText() {
    final byte[] original = new byte[19948];
    final var input = java.nio.ByteBuffer.wrap(original).order(java.nio.ByteOrder.LITTLE_ENDIAN);
    input.putInt(0x458c, (19948 - 0x458c) / 4);
    assertThrows(IllegalArgumentException.class, () -> ChineseNativeData.restoreFuenoTextboxSizes(original));
  }

  @Test
  void relocatesOnlyKnownGarbageRoomScripts(@TempDir final Path root) throws IOException {
    for(final String name : ChineseNativeData.GARBAGE_ROOM) {
      final String disc = name.substring(5, 11);
      try(final var config = ChineseNativeData.class.getResourceAsStream("/legend/game/unpacker/chinese/scripts/" + disc + "/597/1.config.csv")) {
        assertEquals("table_length, 19b4, 16", new String(config.readAllBytes(), StandardCharsets.UTF_8).strip());
      }
      final Path file = root.resolve(name);
      Files.createDirectories(file.getParent());
      final byte[] broken = new byte[9376];
      final byte[] fixed = broken.clone();
      for(int offset = 6256; offset <= 6268; offset += 4) {
        java.nio.ByteBuffer.wrap(broken).order(java.nio.ByteOrder.LITTLE_ENDIAN).putInt(offset, -991);
        java.nio.ByteBuffer.wrap(fixed).order(java.nio.ByteOrder.LITTLE_ENDIAN).putInt(offset, -938);
      }
      Files.write(file, broken);
      for(int pass = 0; pass < 2; pass++) {
        ChineseNativeData.repairGarbageRoom(root, name, ReleaseFiles.sha256(broken), ReleaseFiles.sha256(fixed));
        assertArrayEquals(fixed, Files.readAllBytes(file));
      }
      final byte[] custom = broken.clone();
      custom[0] = 1;
      Files.write(file, custom);
      ChineseNativeData.repairGarbageRoom(root, name, ReleaseFiles.sha256(broken), ReleaseFiles.sha256(fixed));
      assertArrayEquals(custom, Files.readAllBytes(file));
    }
  }

  @Test
  void repairsOnlyTheBrokenSewerDoorScript(@TempDir final Path root) throws IOException {
    // Stands in for the script, which can't be shared
    final byte[] broken = new byte[6768];
    final byte[] fixed = broken.clone();
    fixed[0x1a24] = 7;
    final byte[] other = broken.clone();
    other[0] = 1;

    final String name = ChineseNativeData.SEWER_DOOR.getFirst();
    final Path script = root.resolve(name);
    Files.createDirectories(script.getParent());

    Files.write(script, other);
    ChineseNativeData.repair(root, name, ReleaseFiles.sha256(broken), ReleaseFiles.sha256(fixed));
    assertArrayEquals(other, Files.readAllBytes(script));
    assertFalse(Files.exists(root.resolve("tmp")));

    Files.write(script, broken);
    ChineseNativeData.repair(root, name, ReleaseFiles.sha256(broken), ReleaseFiles.sha256(fixed));
    assertArrayEquals(fixed, Files.readAllBytes(script));

    try(final var left = Files.list(root.resolve("tmp"))) {
      assertEquals(0, left.count());
    }
  }

  @Test
  void bothDiscsRebuildTheDoorScriptWithItsSizeTable() throws IOException {
    for(final String disc : new String[] {"DRGN21", "DRGN22"}) {
      try(final var config = ChineseNativeData.class.getResourceAsStream("/legend/game/unpacker/chinese/scripts/" + disc + "/270/1.config.csv")) {
        assertEquals("table_length, 1bfc, 2", new String(config.readAllBytes(), StandardCharsets.UTF_8).strip());
      }
    }
  }
}
