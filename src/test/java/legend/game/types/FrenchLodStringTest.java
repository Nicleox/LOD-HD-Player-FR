package legend.game.types;

import legend.game.unpacker.FrenchDiscs;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Runs with -Dlod.discs=french */
class FrenchLodStringTest {
  @Test
  void readsTextFromTheDiscs() {
    // "Forêt déjà" in the codes of the French discs
    assertEquals("For\u00eat d\u00e9j\u00e0", new LodString(new int[] {0x20, 0x46, 0x49, 0x5c, 0x4b, 0x00, 0x3b, 0x5b, 0x41, 0x56, 0xa0ff}).get());
  }

  @Test
  void readsTheLettersThatPullRequest2801DidNotHave() {
    assertEquals("\u00f4 \u00f9 \u00fb", new LodString(new int[] {0x61, 0x00, 0x62, 0x00, 0x63, 0xa0ff}).get());
  }

  @Test
  void readsPunctuationInTheOrderOfTheDiscs() {
    assertEquals("50%", new LodString(new int[] {0x13, 0x0e, 0x03, 0xa0ff}).get());
    assertEquals("Sandor & Serdio", new LodString(new int[] {0x2d, 0x38, 0x45, 0x3b, 0x46, 0x49, 0x00, 0x04, 0x00, 0x2d, 0x3c, 0x49, 0x3b, 0x40, 0x46, 0xa0ff}).get());
  }

  @Test
  void readsTheSightAndButtons() {
    assertEquals("\u25a1", new LodString(new int[] {0x68, 0xa0ff}).get());
    assertTrue(FrenchDiscs.isButton(0x65));
    assertTrue(FrenchDiscs.isButton(0x66));
    assertFalse(FrenchDiscs.isButton(0x46));
  }

  @ParameterizedTest
  @ValueSource(strings = {"0123456789", "Dart", "HP 100%", "[A] ; ~ @ &", "D\u00e9g\u00e2ts re\u00e7us", "a\nb"})
  void engineTextReadsBackUnchanged(final String text) {
    assertEquals(text, new LodString(text).get());
  }

  @Test
  void unknownCodesAreNotMistakenForLetters() {
    assertEquals('?', LodString.fromLodChar(0x80));
  }

  @Test
  void lineBreaksAndEndsKeepTheirCodes() {
    assertEquals(0xa1ff, LodString.toLodChar('\n'));
    assertEquals('\n', LodString.fromLodChar(0xa1ff));
  }
}
