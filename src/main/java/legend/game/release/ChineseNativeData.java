package legend.game.release;

import legend.game.unpacker.ChineseDiscs;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static legend.game.release.ReleaseFiles.require;

/**
 * Checks files extracted from the experimental Chinese discs against the tested extraction of the v1.0 translation. Starting the game
 * checks the name and size of every file. Setup and Verify also check the contents. Converted audio only has to be undamaged, because
 * some computers convert it slightly differently.
 */
final class ChineseNativeData {
  private ChineseNativeData() { }

  private static final int FILES = 113_406;
  private static final String NAMES_AND_SIZES_SHA = "d76992083c62d70fa3f38ccae6bd7e28cab36d7bc8237d0d8598bed2e72604ac";
  private static final String CONTENTS_SHA = "8c9c095a219e77e7736a8753e7d46c9e1024bcc29a492a2802263d51f42c8856";
  private static final String EXECUTABLE_SHA = "b6873cd146d1385d36af67374468572205f535ac97bf9325f3f369a9f46defd6";
  private static final String COMBAT_SCRIPT_SHA = "0f24cd26638b67e658c206ed49bc9f8cc52f87197b021f427fcd9fb0c6fb836b";
  private static final String AGAIN = " To fix this, run Uninstall (your saves are kept), delete the extracted data folder, then run Setup with your four v1.0 Chinese discs.";

  /**
   * The scripts for the locked door in Bale's sewer, one on each of the first two discs. Versions up to 0.2.1 rebuilt them with the
   * size pointer of the first message box set to 0, which crashed the game. Updates keep the extracted files, so they're fixed here.
   */
  static final List<String> SEWER_DOOR = List.of("SECT/DRGN21.BIN/270/1", "SECT/DRGN22.BIN/270/1");
  private static final String SEWER_DOOR_BROKEN_SHA = "ae89cb2f10cec2d30e610dc34ede67d3cf42068c30774d7a2cb2464a9d96ac00";
  private static final String SEWER_DOOR_FIXED_SHA = "b1f8f10a33372f9a370faa64712fcf2f2e82ed2c5b810dc883363e49fe655e6a";
  private static final int SEWER_DOOR_POINTER = 0x1a24;

  static final List<String> GARBAGE_ROOM = List.of("SECT/DRGN21.BIN/597/1", "SECT/DRGN22.BIN/597/1");
  private static final String GARBAGE_BROKEN_SHA = "6800e28101788489c363bf1c24f17e76f3b7946a0152da263b79436cd9ad6800";
  private static final String GARBAGE_FIXED_SHA = "24f65427ea9506c96d25592157fd30c715306e27767cd5230c126ab34fee5d5c";

  private static final String FUENO = "SECT/DRGN22.BIN/942/1";
  private static final String FUENO_BROKEN_SHA = "344b76a3163ce81846ca59bd4125bb1968fafc8791179f0dcd31d1eba38f22d1";
  private static final String FUENO_FIXED_SHA = "4663ecdbfbc1fdbe6a1dfadd7c8a684c5cc5f5859b17db0e44dde128be7b507a";

  static void repairFueno(final Path root, final String name, final String brokenSha, final String fixedSha) throws IOException {
    repairResized(root, name, brokenSha, fixedSha, ChineseNativeData::restoreFuenoTextboxSizes);
  }

  /** The disc-2 translation omitted 36 size records; their pointers address the next string instead. */
  static byte[] restoreFuenoTextboxSizes(final byte[] original) {
    final byte[] fixed = java.util.Arrays.copyOf(original, original.length + 36 * 8);
    final var script = java.nio.ByteBuffer.wrap(fixed).order(java.nio.ByteOrder.LITTLE_ENDIAN);
    for(int entry = 0; entry < 36; entry++) {
      int cursor = 0x458c + script.getInt(0x458c + entry * 4) * 4;
      int column = 0;
      int width = 1;
      int lines = 1;
      while(true) {
        // Read only the original text, never the newly appended size records.
        if(cursor < 0x46ac || cursor + 2 > original.length) throw new IllegalArgumentException("Invalid Fueno string");
        final int chr = script.getShort(cursor) & 0xffff;
        cursor += 2;
        if(chr == 0xa0ff) break;
        if(chr >>> 8 == 0xa1) {
          width = Math.max(width, column);
          column = 0;
          lines++;
        } else if(chr < 0xa000) {
          column++;
        } else if(chr >>> 8 != 0xa7 && chr >>> 8 != 0xb0) {
          throw new IllegalArgumentException("Unexpected Fueno text control");
        }
      }
      final int size = original.length + entry * 8;
      script.putInt(0x461c + entry * 4, (size - 0x461c) / 4);
      script.putInt(size, Math.max(width, column));
      script.putInt(size + 4, lines);
    }
    return fixed;
  }

  static void repair(final Path root, final String name, final String brokenSha, final String fixedSha) throws IOException {
    repair(root, name, brokenSha, fixedSha, data -> data[SEWER_DOOR_POINTER] = 7);
  }

  static void repairGarbageRoom(final Path root, final String name, final String brokenSha, final String fixedSha) throws IOException {
    repair(root, name, brokenSha, fixedSha, data -> {
      // The final four entries of the rebuilt table at 0x1840 must point to 0x998.
      final var script = java.nio.ByteBuffer.wrap(data).order(java.nio.ByteOrder.LITTLE_ENDIAN);
      for(int entry = 12; entry < 16; entry++) {
        script.putInt(0x1840 + entry * 4, (0x998 - 0x1840) / 4);
      }
    });
  }

  private static void repair(final Path root, final String name, final String brokenSha, final String fixedSha, final java.util.function.Consumer<byte[]> correction) throws IOException {
    repairResized(root, name, brokenSha, fixedSha, data -> {
      correction.accept(data);
      return data;
    });
  }

  private static void repairResized(final Path root, final String name, final String brokenSha, final String fixedSha, final java.util.function.UnaryOperator<byte[]> correction) throws IOException {
    final Path file = ReleaseFiles.member(root, name);
    if(!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) || !ReleaseFiles.sha256(file).equals(brokenSha)) {
      return;
    }

    final byte[] data = correction.apply(Files.readAllBytes(file));
    require(ReleaseFiles.sha256(data).equals(fixedSha), "Could not repair " + name);

    // Not next to the script, where a leftover would count as an extra file
    final Path temp = Files.createTempFile(Files.createDirectories(root.resolve("tmp")), "repair", null);
    try {
      Files.write(temp, data);
      Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    } finally {
      Files.deleteIfExists(temp);
    }
    System.out.println("Repaired the game script " + name);
  }

  static void sentinels(final Path root) throws IOException {
    final Path marker = root.resolve(ChineseDiscs.MARKER);
    require(Files.isRegularFile(marker, LinkOption.NOFOLLOW_LINKS) && Files.readString(marker).strip().equals(ChineseDiscs.MARKER_VALUE),
        "Select a files directory extracted from the Chinese discs: " + root);
    final Path version = root.resolve("version");
    require(Files.isRegularFile(version, LinkOption.NOFOLLOW_LINKS) && Files.readString(version).strip().equals("5"), "The extracted files in " + root + " are out of date." + AGAIN);
    for(final String name : SEWER_DOOR) {
      repair(root, name, SEWER_DOOR_BROKEN_SHA, SEWER_DOOR_FIXED_SHA);
    }
    for(final String name : GARBAGE_ROOM) {
      repairGarbageRoom(root, name, GARBAGE_BROKEN_SHA, GARBAGE_FIXED_SHA);
    }
    repairFueno(root, FUENO, FUENO_BROKEN_SHA, FUENO_FIXED_SHA);
    ReleaseFiles.verifiedMember(root, RetailNativeProfile.DART, RetailNativeProfile.DART_SHA);
    ReleaseFiles.verifiedMember(root, "player_combat_script", COMBAT_SCRIPT_SHA);
    for(final String name : ChineseDiscs.EXECUTABLES) {
      ReleaseFiles.verifiedMember(root, name, EXECUTABLE_SHA);
    }
  }

  static RetailNativeProfile.Result verify(final Path root, final boolean contents) throws IOException {
    final long start = System.nanoTime();
    sentinels(root);
    final Map<String, Long> sizes = new TreeMap<>();
    Files.walkFileTree(root, new SimpleFileVisitor<>() {
      @Override
      public FileVisitResult preVisitDirectory(final Path directory, final BasicFileAttributes attrs) throws IOException {
        require(ReleaseFiles.ordinary(attrs), "Linked native-data directory: " + directory);
        return directory.equals(root.resolve("patches")) || directory.equals(root.resolve("tmp")) ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
      }

      @Override
      public FileVisitResult visitFile(final Path file, final BasicFileAttributes attrs) throws IOException {
        require(ReleaseFiles.ordinary(attrs) && attrs.isRegularFile(), "Linked or non-regular native-data entry: " + file);
        if(!file.getFileName().toString().equals("version") && !file.getFileName().toString().equals(".gitignore")) {
          sizes.put(root.relativize(file).toString().replace('\\', '/'), attrs.size());
        }
        return FileVisitResult.CONTINUE;
      }
    });
    require(sizes.size() == FILES, "Expected " + FILES + " extracted files, found " + sizes.size() + "." + AGAIN);

    final var namesAndSizes = ReleaseFiles.digest();
    final var tree = ReleaseFiles.digest();
    long bytes = 0;
    for(final var entry : sizes.entrySet()) {
      final String name = entry.getKey();
      final boolean audio = name.endsWith(".opus");
      namesAndSizes.update((name + '\t' + (audio ? "audio" : entry.getValue()) + '\n').getBytes(StandardCharsets.UTF_8));
      bytes += entry.getValue();

      if(contents) {
        final Path file = ReleaseFiles.member(root, name);
        tree.update((name + '\t' + (audio ? "audio" : ReleaseFiles.sha256(file)) + '\n').getBytes(StandardCharsets.UTF_8));
      }

      if(audio) {
        verifyAudio(root.resolve(name), name);
      }
    }

    check(namesAndSizes.digest(), NAMES_AND_SIZES_SHA, "names and sizes");
    if(contents) {
      check(tree.digest(), CONTENTS_SHA, "contents");
    }
    return new RetailNativeProfile.Result(ChineseDiscs.MARKER_VALUE, sizes.size(), bytes, (System.nanoTime() - start) / 1_000_000, 0);
  }

  private static void verifyAudio(final Path file, final String name) throws IOException {
    try(final var input = new BufferedInputStream(Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS))) {
      RetailNativeProfile.oggIdentity(input, RetailNativeProfile.ANY_PAGES);
    } catch(final IOException e) {
      throw new IOException(name + " is damaged (" + e.getMessage() + ")." + AGAIN, e);
    }
  }

  private static void check(final byte[] digest, final String expected, final String what) throws IOException {
    final String actual = HexFormat.of().formatHex(digest);
    require(actual.equals(expected), "The extracted files don't match the tested v1.0 Chinese discs (" + what + ' ' + actual + ")." + AGAIN);
  }
}
