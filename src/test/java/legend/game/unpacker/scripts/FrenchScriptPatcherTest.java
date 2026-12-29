package legend.game.unpacker.scripts;

import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static legend.core.GameEngine.SCRIPTS;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** Runs with -Dlod.discs=french. The scripts are made up: the patch is written for one, and the "French" one has the same code further down. */
class FrenchScriptPatcherTest {
  private static final String ENTRY = "entrypoint :START\n";
  private static final String PATCH = "--- original\n+++ modified\n@@ -%d,3 +%d,3 @@\n mov 0x1, stor[1]\n-mov 0x2, stor[2]\n+mov 0x9, stor[2]\n return\n";

  @TempDir
  private Path dir;
  private Path patches;
  private Path files;

  @BeforeEach
  void folders() throws Exception {
    this.patches = Files.createDirectories(this.dir.resolve("patches/scripts")).getParent();
    this.files = Files.createDirectories(this.dir.resolve("files"));
    Files.writeString(this.patches.resolve("scripts.csv"), "diff,talk,scripts/talk.diff,\"Test\"\n");
    Files.writeString(this.patches.resolve("scripts/talk.diff"), PATCH.formatted(3, 3));
  }

  private static byte[] script(final String body) {
    return SCRIPTS.assemble("talk", ENTRY + "START:\n" + body);
  }

  private void patch() throws Exception {
    new ScriptPatcher(this.patches, this.files, this.dir.resolve("cache"), this.dir.resolve("backups")).apply();
  }

  @Test
  void movesAPatchToWhereTheFrenchScriptHasTheSameCode() throws Exception {
    Files.write(this.files.resolve("talk"), script("yield\nyield\nyield\nmov 0x1, stor[1]\nmov 0x2, stor[2]\nreturn\n"));
    this.patch();
    assertArrayEquals(script("yield\nyield\nyield\nmov 0x1, stor[1]\nmov 0x9, stor[2]\nreturn\n"), Files.readAllBytes(this.files.resolve("talk")));
  }

  @Test
  void leavesAScriptAloneWhenItsPatchDoesNotFit() throws Exception {
    final byte[] original = script("mov 0x1, stor[1]\nmov 0x3, stor[2]\nreturn\n");
    Files.write(this.files.resolve("talk"), original);
    this.patch();
    assertArrayEquals(original, Files.readAllBytes(this.files.resolve("talk")));
  }

  @Test
  void patchingTwiceChangesNothingMore() throws Exception {
    Files.write(this.files.resolve("talk"), script("yield\nyield\nmov 0x1, stor[1]\nmov 0x2, stor[2]\nreturn\n"));
    this.patch();
    final byte[] once = Files.readAllBytes(this.files.resolve("talk"));
    this.patch();
    assertArrayEquals(once, Files.readAllBytes(this.files.resolve("talk")));
  }

  @Test
  void theMadeUpScriptsAreValid() {
    final var script = SCRIPTS.disassemble("talk", script("yield\nreturn\n"), new IntArrayList(), new Int2IntOpenHashMap());
    assertEquals(3, script.entries.length);
  }
}
