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

class ChineseNativeDataTest {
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
