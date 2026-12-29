package legend.game.release;

import legend.game.unpacker.FrenchDiscs;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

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
}
