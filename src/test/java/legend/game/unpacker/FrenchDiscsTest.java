package legend.game.unpacker;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Runs with -Dlod.discs=french. Every disc image here is synthetic. */
class FrenchDiscsTest {
  @TempDir
  private Path dir;

  /** An otherwise empty raw image with a PlayStation volume descriptor */
  private Path disc(final String volume) throws Exception {
    final byte[] image = new byte[2352 * 20];
    final int descriptor = 2352 * 16 + 24;
    image[descriptor] = 1;
    put(image, descriptor + 1, "CD001");
    image[descriptor + 6] = 1;
    put(image, descriptor + 8, "%-32s".formatted("PLAYSTATION"));
    put(image, descriptor + 40, "%-32s".formatted(volume));
    return Files.write(this.dir.resolve(volume + ".bin"), image);
  }

  private static void put(final byte[] image, final int offset, final String text) {
    System.arraycopy(text.getBytes(StandardCharsets.US_ASCII), 0, image, offset, text.length());
  }

  private static int numberOf(final Path disc) throws Exception {
    final var found = Unpacker.getIsoReader(disc, new String[4]);
    assertNotNull(found, disc.toString());
    found.a().close();
    return found.b();
  }

  @Test
  void onlyTheRequestedDiscsAreEnabled() {
    assertTrue(FrenchDiscs.enabled());
    assertFalse(ChineseDiscs.enabled());
  }

  @Test
  void acceptsTheFourFrenchDiscsInOrder() throws Exception {
    assertEquals(0, numberOf(this.disc("SCES03044")));
    assertEquals(1, numberOf(this.disc("SCES13044")));
    assertEquals(2, numberOf(this.disc("SCES23044")));
    assertEquals(3, numberOf(this.disc("SCES33044")));
  }

  @Test
  void refusesOtherEditions() throws Exception {
    assertNull(Unpacker.getIsoReader(this.disc("SCUS94491"), new String[4]));
    assertNull(Unpacker.getIsoReader(this.disc("SCES03043"), new String[4]));
  }

  private static FileData engine(final int shadowMagic, final int fontMagic) {
    final FileData engine = new FileData(new byte[0xb7000]);
    engine.writeInt(FrenchDiscs.SHADOW_TIM, shadowMagic);
    engine.writeInt(FrenchDiscs.FONT_TIM, fontMagic);
    return engine;
  }

  @Test
  void checksThatTheProgramIsTheExpectedOne() {
    FrenchDiscs.checkEngine(engine(0x10, 0x10));
    assertThrows(UnpackerException.class, () -> FrenchDiscs.checkEngine(engine(0, 0x10)));
    assertThrows(UnpackerException.class, () -> FrenchDiscs.checkEngine(engine(0x10, 0)));
    assertThrows(UnpackerException.class, () -> FrenchDiscs.checkEngine(new FileData(new byte[0x100])));
  }

  @Test
  void marksTheExtractedFiles() throws Exception {
    FrenchDiscs.finish(this.dir);
    assertEquals("sces-03044-fr-v1", Files.readString(this.dir.resolve("disc-region")));
  }
}
