package legend.game.release;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static legend.core.GameEngine.SCRIPTS;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Runs with -Dlod.discs=french. The scripts are made up. */
class FrenchScriptsTest {
  @TempDir
  private Path dir;
  private Path patches;
  private Path files;

  @BeforeEach
  void installation() throws Exception {
    this.patches = Files.createDirectories(this.dir.resolve("patches/scripts")).getParent();
    this.files = Files.createDirectories(this.dir.resolve("files"));
    Files.write(this.files.resolve("talk"), script("0x2"));
    this.release("diff,talk,scripts/talk.diff,\"Test\"\n", "0x9");
  }

  private static byte[] script(final String value) {
    return SCRIPTS.assemble("talk", "entrypoint :START\nSTART:\nmov 0x1, stor[1]\nmov " + value + ", stor[2]\nreturn\n");
  }

  private void release(final String list, final String value) throws Exception {
    Files.writeString(this.patches.resolve("scripts.csv"), list);
    Files.writeString(this.patches.resolve("scripts/talk.diff"), "--- original\n+++ modified\n@@ -3,3 +3,3 @@\n mov 0x1, stor[1]\n-mov 0x2, stor[2]\n+mov " + value + ", stor[2]\n return\n");
    FrenchScripts.apply(this.patches, this.files);
  }

  private byte[] talk() throws IOException {
    return Files.readAllBytes(this.files.resolve("talk"));
  }

  @Test
  void aNewVersionPatchesTheScriptOfTheDiscAgain() throws Exception {
    assertArrayEquals(script("0x9"), this.talk());
    this.release("diff,talk,scripts/talk.diff,\"Test\"\n", "0x7");
    assertArrayEquals(script("0x7"), this.talk());
  }

  @Test
  void aDamagedOrHalfPatchedScriptIsRepaired() throws Exception {
    Files.write(this.files.resolve("talk"), new byte[] {1, 2, 3, 4});
    assertEquals(1, FrenchScripts.apply(this.patches, this.files));
    assertArrayEquals(script("0x9"), this.talk());
  }

  @Test
  void aPatchThatNoLongerExistsIsUndone() throws Exception {
    this.release("", "0x9");
    assertArrayEquals(script("0x2"), this.talk());
  }

  @Test
  void missingPatchesChangeNothing() throws Exception {
    Files.delete(this.patches.resolve("scripts.csv"));
    assertThrows(IOException.class, () -> FrenchScripts.apply(this.patches, this.files));
    assertArrayEquals(script("0x9"), this.talk());
  }
}
