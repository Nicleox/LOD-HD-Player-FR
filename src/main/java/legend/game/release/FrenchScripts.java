package legend.game.release;

import legend.game.Main;
import legend.game.unpacker.FrenchDiscs;
import legend.game.unpacker.scripts.ScriptPatcher;
import org.apache.commons.io.FileUtils;

import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.stream.Stream;

import static legend.game.release.ReleaseFiles.require;

/**
 * Fixes the scripts of an existing French installation again, for a new version of the engine or of its script patches. Setup fixes them once
 * and the game only reads them. Can be stopped and run again at any time, because it always starts from the scripts of the discs.
 */
public final class FrenchScripts {
  private FrenchScripts() { }

  public static void main(final String[] args) throws Exception {
    require(args.length == 1 && FrenchDiscs.enabled(), "Usage: -Dlod.discs=french FrenchScripts <files>, started in the state directory");
    final Path files = ReleaseFiles.directory(ReleaseRuntime.decodePath(args[0]));
    FrenchNativeData.sentinels(files);
    Class.forName(Main.class.getName());
    System.out.printf("Script patches applied again, scripts=%d%n", apply(Path.of("patches"), files));
  }

  /** Returns how many scripts of the discs were put back before patching */
  static int apply(final Path patches, final Path files) throws Exception {
    final Path backups = files.resolve("patches/backups");
    final Path cache = files.resolve("patches/cache");
    require(Files.isRegularFile(patches.resolve("scripts.csv"), LinkOption.NOFOLLOW_LINKS), "The script patches are missing: " + patches);

    // Without the cache, every patch counts as new
    FileUtils.deleteDirectory(cache.toFile());

    final List<Path> originals;
    try(final Stream<Path> found = Files.exists(backups) ? Files.walk(backups) : Stream.empty()) {
      originals = found.filter(file -> Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)).toList();
    }

    for(final Path original : originals) {
      Files.copy(original, files.resolve(backups.relativize(original).toString()), StandardCopyOption.REPLACE_EXISTING);
    }

    new ScriptPatcher(patches, files, cache, backups).apply();
    return originals.size();
  }
}
