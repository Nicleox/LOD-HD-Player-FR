package legend.game.unpacker;

import legend.game.i18n.I18n;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

/** Runs with -Dlod.discs=french. Every disc image here is synthetic: one small file and the empty directory that the unpacker expects. */
class FrenchExtractionTest {
  private static final int SECTOR_SIZE = 2352;
  private static final int DIRECTORY_SECTOR = 17;
  private static final int FILE_SECTOR = 18;
  private static final int EMPTY_SECTOR = 19;
  private static final byte[] CONTENT = "made up".getBytes(StandardCharsets.US_ASCII);

  @TempDir
  private Path dir;
  private Path usualRoot;

  @BeforeEach
  void output() {
    this.usualRoot = Unpacker.ROOT;
    Unpacker.ROOT = this.dir.resolve("output/files");
  }

  @AfterEach
  void restore() {
    Unpacker.ROOT = this.usualRoot;
  }

  private static int record(final ByteBuffer image, final int offset, final String name, final int sector, final int length, final boolean directory) {
    final byte[] bytes = name.getBytes(StandardCharsets.ISO_8859_1);
    final int size = 33 + bytes.length + (bytes.length + 1) % 2;
    image.put(offset, (byte)size).putInt(offset + 2, sector).putInt(offset + 10, length).put(offset + 25, (byte)(directory ? 2 : 0)).put(offset + 32, (byte)bytes.length).put(offset + 33, bytes);
    return offset + size;
  }

  private static int data(final int sector) {
    return sector * SECTOR_SIZE + 24;
  }

  private Path disc(final String volume, final String file) throws Exception {
    final ByteBuffer image = ByteBuffer.allocate(SECTOR_SIZE * 20).order(ByteOrder.LITTLE_ENDIAN);
    final int descriptor = data(16);
    image.put(descriptor, (byte)1).put(descriptor + 1, "CD001".getBytes(StandardCharsets.US_ASCII)).put(descriptor + 6, (byte)1);
    image.put(descriptor + 8, "%-32s%-32s".formatted("PLAYSTATION", volume).getBytes(StandardCharsets.US_ASCII));
    record(image, descriptor + 0x9c, "\0", DIRECTORY_SECTOR, 0x800, true);
    int offset = record(image, data(DIRECTORY_SECTOR), "\0", DIRECTORY_SECTOR, 0x800, true);
    offset = record(image, offset, "\1", DIRECTORY_SECTOR, 0x800, true);
    offset = record(image, offset, file, FILE_SECTOR, CONTENT.length, false);
    record(image, offset, "SECT", EMPTY_SECTOR, 0x800, true);
    image.put(data(FILE_SECTOR), CONTENT);
    return Files.write(this.dir.resolve(volume + ".bin"), image.array());
  }

  /** The first disc has the file with this name */
  private void extract(final String name) throws Exception {
    Unpacker.unpackFromDiscs(new Path[] {this.disc("SCES03044", name), this.disc("SCES13044", "TWO.DAT;1"), this.disc("SCES23044", "THREE.DAT;1"), this.disc("SCES33044", "FOUR.DAT;1")});
  }

  private List<String> files() throws Exception {
    try(final Stream<Path> found = Files.walk(this.dir)) {
      return found.filter(Files::isRegularFile).map(file -> this.dir.relativize(file).toString().replace('\\', '/')).filter(file -> !file.endsWith(".bin")).sorted().toList();
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {"SYSTEM.CNF;1", "S_ITEM.OV_;1", "SCES_030.45;1", "README", "NOTES.;1", "two words-3.txt;1"})
  void ordinaryNamesAreExtracted(final String name) throws Exception {
    this.extract(name);
    // Windows drops the dot at the end of a file name
    final String expected = name.replace(";1", "").replaceFirst(File.separatorChar == '\\' ? "\\.$" : "^$", "");
    assertEquals(Stream.of("FOUR.DAT", "THREE.DAT", "TWO.DAT", "disc-region", "version", expected).map(file -> "output/files/" + file).sorted().toList(), this.files());
  }

  @ParameterizedTest
  @ValueSource(strings = {"../OUT.TXT;1", "..\\OUT.TXT;1", "/OUT.TXT;1", "OVL/OUT.TXT;1", "OVL\\OUT.TXT;1", "C:OUT.TXT;1", "C:\\OUT.TXT;1", "OUT.TXT:MORE;1", "..;1", "..", ".;1", ";1", "", "OUT\n.TXT;1"})
  void aNameThatIsNotOneFileNameStopsTheExtractionBeforeAnythingIsWritten(final String name) throws Exception {
    final UnpackerException refusal = assertThrows(UnpackerException.class, () -> this.extract(name));
    assertEquals("The disc image has an unexpected file name", refusal.getMessage().split(":")[0]);
    assertEquals(List.of(), this.files());
  }

  @ParameterizedTest
  @ValueSource(strings = {"../OUT.TXT", "OVL/../../OUT.TXT", "/OUT.TXT", ".", "OVL/.."})
  void nothingIsEverWrittenOutsideTheOutput(final String path) {
    assertThrows(UnpackerException.class, () -> Unpacker.destination(path));
  }

  /** Like a full disk: a directory takes the file's place just before the files are written */
  @Test
  void aFileThatCannotBeWrittenStopsTheExtractionInsteadOfWaitingForever() {
    Unpacker.setStatusListener(status -> {
      if(!status.equals(I18n.translate("unpacker.transforming_directories"))) {
        return;
      }

      try {
        Files.createDirectories(Unpacker.ROOT.resolve("README"));
      } catch(final IOException e) {
        throw new UncheckedIOException(e);
      }
    });

    try {
      assertTimeoutPreemptively(Duration.ofSeconds(20), () -> assertThrows(UnpackerException.class, () -> this.extract("README")));
      assertFalse(Files.exists(Unpacker.ROOT.resolve("version")), "It must not look complete");
    } finally {
      Unpacker.setStatusListener(status -> { });
    }
  }

  @Test
  void theOutputCanBeARelativeDirectory() {
    Unpacker.ROOT = Path.of(".", "files");
    assertEquals(Path.of(".", "files", "OVL", "S_ITEM.OV_"), Unpacker.destination("OVL/S_ITEM.OV_"));
  }
}
