package legend.game.release;

import legend.game.unpacker.FrenchDiscs;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.List;
import java.util.Map;

import static legend.game.release.ReleaseFiles.require;

/**
 * Checks files extracted from the French discs: that they are from those discs, that none are missing, and that the files with texts and
 * the converted audio aren't damaged. Unlike {@link RetailNativeProfile} it doesn't have the hash of every file.
 */
final class FrenchNativeData {
  private FrenchNativeData() { }

  static final int FILES = 114279;
  private static final String AGAIN = " Use the repair button of the launcher, which keeps your files, then install again with your four French discs (SCES-03044 to SCES-33044).";

  private static final Map<String, String> SENTINELS = Map.of(
    FrenchDiscs.EXECUTABLES.get(0), "37ba28e3d899c0da4fc1179d3883c1b9fc9b6cc396717f314dd34ce206a49d44",
    FrenchDiscs.EXECUTABLES.get(1), "37ba28e3d899c0da4fc1179d3883c1b9fc9b6cc396717f314dd34ce206a49d44",
    FrenchDiscs.EXECUTABLES.get(2), "37ba28e3d899c0da4fc1179d3883c1b9fc9b6cc396717f314dd34ce206a49d44",
    FrenchDiscs.EXECUTABLES.get(3), "37ba28e3d899c0da4fc1179d3883c1b9fc9b6cc396717f314dd34ce206a49d44",
    FrenchDiscs.ENGINE, "384f2f5672456c91de3dd3978df24fc2e0509fca26a09fbe490633aea441c9ba",
    RetailNativeProfile.DART, RetailNativeProfile.DART_SHA
  );

  /** The files that have names and descriptions, the same on the four discs. The rest of these are in the unpacked main program. */
  static final Map<String, String> TEXTS = Map.of(
    "OVL/BTTL.OV_", "0d57d5a27dcc8b12123cff876a91a29a7531ff78d59e5d3436d4a502a035028e",
    "OVL/S_BTLD.OV_", "008993d70ba915d318739a4861256278d0effd1f200da79c99964571734089c1",
    "OVL/S_ITEM.OV_", "4719edebaf45b5db19c190069f39d212eeb0b192d067362b9b895aa7592bdd3e",
    "OVL/WMAP.OV_", "8e8b97025dbc89d5720540f4fdd260e7f0a1d8ab95fc7ad71cf55c95458c9da3"
  );

  static void sentinels(final Path root) throws IOException {
    final Path marker = root.resolve(FrenchDiscs.MARKER);
    require(Files.isRegularFile(marker, LinkOption.NOFOLLOW_LINKS) && Files.readString(marker).strip().equals(FrenchDiscs.MARKER_VALUE),
      "Select a files directory extracted from the French discs: " + root);
    final Path version = root.resolve("version");
    require(Files.isRegularFile(version, LinkOption.NOFOLLOW_LINKS) && Files.readString(version).strip().equals("5"), "The extracted files in " + root + " are out of date." + AGAIN);

    for(final var sentinel : SENTINELS.entrySet()) {
      ReleaseFiles.verifiedMember(root, sentinel.getKey(), sentinel.getValue());
    }
  }

  static void checkTexts(final Path root) throws IOException {
    for(final var text : TEXTS.entrySet()) {
      final Path file = root.resolve(text.getKey());
      require(Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) && ReleaseFiles.sha256(file).equals(text.getValue()), text.getKey() + " is missing or damaged." + AGAIN);
    }
  }

  static RetailNativeProfile.Result verify(final Path root) throws IOException {
    final long start = System.nanoTime();
    sentinels(root);
    checkTexts(root);

    final List<Path> skipped = List.of(root.resolve("patches"), root.resolve("tmp"));
    final int[] files = {0};
    final long[] bytes = {0};
    Files.walkFileTree(root, new SimpleFileVisitor<>() {
      @Override
      public FileVisitResult preVisitDirectory(final Path directory, final BasicFileAttributes attrs) throws IOException {
        require(ReleaseFiles.ordinary(attrs), "Linked native-data directory: " + directory);
        return skipped.contains(directory) ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
      }

      @Override
      public FileVisitResult visitFile(final Path file, final BasicFileAttributes attrs) throws IOException {
        require(ReleaseFiles.ordinary(attrs) && attrs.isRegularFile(), "Linked or non-regular native-data entry: " + file);
        final String name = file.getFileName().toString();

        if(!name.equals("version") && !name.equals(".gitignore")) {
          files[0]++;
          bytes[0] += attrs.size();
        }

        if(name.endsWith(".opus")) {
          try(final var input = new BufferedInputStream(Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS))) {
            RetailNativeProfile.oggIdentity(input, RetailNativeProfile.ANY_PAGES);
          } catch(final IOException e) {
            throw new IOException(root.relativize(file) + " is damaged (" + e.getMessage() + ")." + AGAIN, e);
          }
        }

        return FileVisitResult.CONTINUE;
      }
    });

    require(files[0] == FILES, "Expected " + FILES + " extracted files, found " + files[0] + "." + AGAIN);
    return new RetailNativeProfile.Result(FrenchDiscs.MARKER_VALUE, files[0], bytes[0], (System.nanoTime() - start) / 1_000_000, 0);
  }
}
