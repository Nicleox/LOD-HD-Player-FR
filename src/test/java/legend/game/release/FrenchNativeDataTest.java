package legend.game.release;

import legend.game.unpacker.FrenchDiscs;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FrenchNativeDataTest {
  @TempDir
  private Path root;

  private String refusal() {
    return assertThrows(IOException.class, () -> FrenchNativeData.verify(this.root)).getMessage();
  }

  @Test
  void refusesFilesFromOtherDiscs() throws IOException {
    assertTrue(this.refusal().contains("extracted from the French discs"));
    Files.writeString(this.root.resolve(FrenchDiscs.MARKER), "scps-10119-zh-v1");
    assertTrue(this.refusal().contains("extracted from the French discs"));
  }

  @Test
  void refusesAnOldOrUnfinishedExtraction() throws IOException {
    Files.writeString(this.root.resolve(FrenchDiscs.MARKER), FrenchDiscs.MARKER_VALUE);
    assertTrue(this.refusal().contains("out of date"));
    Files.writeString(this.root.resolve("version"), "5");
    assertThrows(IOException.class, () -> FrenchNativeData.verify(this.root));
  }

  @Test
  void refusesDamagedOrMissingTexts() throws IOException {
    final Path folder = Files.createDirectories(this.root.resolve("OVL"));
    assertTrue(assertThrows(IOException.class, () -> FrenchNativeData.checkTexts(this.root)).getMessage().contains("OVL"));

    for(final String name : FrenchNativeData.TEXTS.keySet()) {
      Files.writeString(folder.resolveSibling(name), "damaged");
    }

    assertTrue(assertThrows(IOException.class, () -> FrenchNativeData.checkTexts(this.root)).getMessage().contains("run Setup again"));
  }

  /** The unpacked main program also has texts, and is one of the files that are always checked */
  @Test
  void everyFileWithTextsIsChecked() throws IOException {
    final Set<String> files = Files.readAllLines(Path.of("src/main/resources/french/disc-text.tsv")).stream().filter(row -> !row.startsWith("#")).map(row -> row.split("\t")[1])
      .filter(name -> !name.equals(FrenchDiscs.ENGINE)).map(name -> "OVL/" + name + ".OV_").collect(Collectors.toSet());
    assertEquals(files, FrenchNativeData.TEXTS.keySet());
  }
}
