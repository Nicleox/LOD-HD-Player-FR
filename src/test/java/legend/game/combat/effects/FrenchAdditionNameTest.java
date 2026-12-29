package legend.game.combat.effects;

import org.junit.jupiter.api.Test;

import static legend.game.combat.Battle.asciiTable_800fa788;
import static legend.game.combat.Battle.charWidthAdjustTable_800fa7cc;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Runs with -Dlod.discs=french, whose battle letters have accents after the ones that the US discs have */
class FrenchAdditionNameTest {
  @Test
  void accentsUseTheBattleLetters() {
    for(final char chr : "Az09'-& \u00e9\u00ea\u00ef\u00e2\u00fb.,".toCharArray()) {
      assertTrue(AdditionNameTextEffect1c.isBattleLetter(chr), Character.toString(chr));
      assertFalse(AdditionNameTextEffect1c.usesFont(chr), Character.toString(chr));
    }
  }

  @Test
  void theyAreInTheOrderOfTheTexture() {
    assertEquals('\u00dc', asciiTable_800fa788[66]);
    assertEquals('\u00e9', asciiTable_800fa788[70]);
    assertEquals(',', asciiTable_800fa788[79]);
    assertEquals(0, asciiTable_800fa788[80]);
    assertEquals(5, charWidthAdjustTable_800fa7cc[72]);
    assertTrue(charWidthAdjustTable_800fa7cc.length >= 80);
  }

  @Test
  void lettersThatTheTextureLacksUseTheFont() {
    assertTrue(AdditionNameTextEffect1c.usesFont('\u00e7'));
  }
}
