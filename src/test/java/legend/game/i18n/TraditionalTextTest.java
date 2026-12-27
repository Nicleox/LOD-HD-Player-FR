package legend.game.i18n;

import legend.game.unpacker.ChineseDiscs;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Made-up sentences and codes, nothing from the discs */
class TraditionalTextTest {
  private static final int END = 0xa0ff;
  private static final int LINE = 0xa1ff;

  private static final char[] CHARACTERS = {'头', '发', '后', '出', '王', '甲', ChineseDiscs.NO_CHARACTER};
  private static final TraditionalText TEXT = new TraditionalText(List.of(
    row("头", "頭"), row("发", "發"), row("后", "後"), row("头发", "頭髮"), row("王后", "王后")
  ), CHARACTERS, "頭發髮後");
  private static final int HEAD = ChineseDiscs.traditionalCode(0);
  private static final int SEND = ChineseDiscs.traditionalCode(1);
  private static final int HAIR = ChineseDiscs.traditionalCode(2);
  private static final int AFTER = ChineseDiscs.traditionalCode(3);

  private static String[] row(final String simplified, final String traditional) {
    return new String[] {simplified, traditional};
  }

  private static int[] convert(final int... codes) {
    TEXT.convert(codes);
    return codes;
  }

  @Test
  void wordsComeBeforeCharacters() {
    assertEquals("頭髮", TEXT.convert("头发"));
    assertEquals("出發後", TEXT.convert("出发后"));
    assertEquals("王后後", TEXT.convert("王后后"));
    assertEquals("Lv 3\n", TEXT.convert("Lv 3\n"));
    assertEquals("", TEXT.convert(""));
  }

  @Test
  void convertsCodesInPlace() {
    assertArrayEquals(new int[] {HEAD, HAIR, 5, END}, convert(0, 1, 5, END));
    assertArrayEquals(new int[] {3, SEND, AFTER, END}, convert(3, 1, 2, END));
    assertArrayEquals(new int[] {4, 2, END}, convert(4, 2, END));
  }

  @Test
  void wordsGoOnInTheNextLineButNotInTheNextBox() {
    assertArrayEquals(new int[] {HEAD, LINE, HAIR, END}, convert(0, LINE, 1, END));
    assertArrayEquals(new int[] {HEAD, 0xa703, HAIR, END}, convert(0, 0xa703, 1, END));
    assertArrayEquals(new int[] {HEAD, 0xa300, SEND, END}, convert(0, 0xa300, 1, END));
    assertArrayEquals(new int[] {HEAD, 0xa800, SEND, END}, convert(0, 0xa800, 1, END));
  }

  @Test
  void leavesEverythingElseAlone() {
    // Engine text, input actions with their names, a gap in the character table, and what comes after the end
    assertArrayEquals(new int[] {0x9001, SEND, END}, convert(0x9001, 1, END));
    assertArrayEquals(new int[] {0xc003, 0x0001, 0x0000, SEND, END}, convert(0xc003, 0x0001, 0x0000, 1, END));
    assertArrayEquals(new int[] {6, 0x20, END, 1}, convert(6, 0x20, END, 1));
  }

  @Test
  void keepsTheOldCharacterIfTheNewOneCannotBeDrawn() {
    final TraditionalText text = new TraditionalText(List.<String[]>of(row("头", "頭")), CHARACTERS, "");
    final int[] codes = {0, END};
    text.convert(codes);
    assertArrayEquals(new int[] {0, END}, codes);
  }

  @Test
  void newCharactersCanBeDrawn() {
    final String extra = ChineseDiscs.traditionalCharacters();
    assertTrue(extra.length() > 0);
    for(int i = 0; i < extra.length(); i++) {
      assertEquals(extra.charAt(i), ChineseDiscs.toChar(ChineseDiscs.traditionalCode(i)));
    }
    assertEquals('\ue3ff', ChineseDiscs.toChar(ChineseDiscs.traditionalCode(extra.length())));
    assertEquals(ChineseDiscs.FIRST_CHAR, ChineseDiscs.toChar(0));
  }

  @Test
  void aChangedLengthIsRefused() {
    assertThrows(IllegalArgumentException.class, () -> new TraditionalText(List.<String[]>of(row("头", "頭髮")), CHARACTERS, ""));
  }

  @Test
  void theTablesAreCompleteAndHaveEveryCharacter() throws IOException {
    final Set<Character> drawable = new HashSet<>();
    for(final char chr : (new String(ChineseDiscs.characters()) + ChineseDiscs.traditionalCharacters()).toCharArray()) {
      drawable.add(chr);
    }

    for(final String name : List.of("traditional.tsv", "traditional-own.tsv", "simplified-own.tsv")) {
      final Set<String> words = new HashSet<>();
      for(final String[] row : ChineseMenus.table(name)) {
        assertEquals(2, row.length, row[0]);
        assertEquals(row[0].length(), row[1].length(), row[0]);
        assertTrue(words.add(row[0]), "Listed twice in " + name + ": " + row[0]);
        for(final char chr : row[1].toCharArray()) {
          assertTrue(drawable.contains(chr), "No character " + chr + " for " + row[0]);
        }
      }
    }

    // Loads without falling back to an empty table
    final TraditionalText text = TraditionalText.instance();
    assertEquals("皇后以後發現頭髮", text.convert("皇后以后发现头发"));
    assertEquals("乾淨的麵粉和一隻鳥", text.convert("干净的面粉和一只鸟"));
    // The project's own table wins, for names too
    assertEquals("亞格里斯的岩石好像在心裡", text.convert("亚格里斯的岩石好象在心里"));
  }

  /** Chosen by a player in Taiwan */
  @Test
  void everydayWordsOfTaiwan() {
    final TraditionalText text = TraditionalText.instance();
    assertEquals("追加技和追加技", text.convert("连击技和连续技"));
    assertEquals("連擊數", text.convert("连击数"));
    assertEquals("在櫃台和台階上，颱風", text.convert("在柜台和台阶上，台风"));
    assertEquals("潮濕又凶惡", text.convert("潮湿又凶恶"));
    assertEquals("砲台發砲，如法炮製，鞭炮", text.convert("炮台发炮，如法炮制，鞭炮"));
  }

  /** The discs have both forms */
  @Test
  void japaneseFormsAreReplacedInBothScripts() throws IOException {
    final String characters = new String(ChineseDiscs.characters());
    final int japanese = characters.indexOf('帯');
    final int simplified = characters.indexOf('带');
    final int other = characters.indexOf('头');
    assertTrue(japanese != -1 && simplified != -1 && other != -1);

    // Nothing else changes in Simplified
    final int[] codes = {other, japanese, LINE, simplified, 0x9001, END, japanese};
    TraditionalText.simplified().convert(codes);
    assertArrayEquals(new int[] {other, simplified, LINE, simplified, 0x9001, END, japanese}, codes);
    assertEquals("山地带的头发", TraditionalText.simplified().convert("山地帯的头发"));

    assertEquals("山地帶，山地帶", TraditionalText.instance().convert("山地帯，山地带"));
  }

  @Test
  void otherFormsAreReplacedInBothScripts() throws IOException {
    final TraditionalText simplified = TraditionalText.simplified();
    final TraditionalText traditional = TraditionalText.instance();
    assertEquals("绿战晚斗每赝", simplified.convert("緑戦晩闘毎贋"));
    assertEquals("綠戰晚鬥每贗", traditional.convert("緑戦晩闘毎贋"));

    // Traditional ones are only wrong in Simplified
    assertEquals("别阶员现骑场强胜诗钟爱长结呐", simplified.convert("別階員現騎場強勝詩鍾愛長結吶"));
    assertEquals("別階員現騎場強勝詩鍾愛長結吶", traditional.convert("別階員現騎場強勝詩鍾愛長結吶"));
    assertEquals("鐘乳石", traditional.convert("鍾乳石"));

    // This one is only in the second font picture
    final int[] codes = {new String(ChineseDiscs.characters()).indexOf('贋'), END};
    simplified.convert(codes);
    assertEquals('赝', ChineseDiscs.toChar(codes[0]));
  }
}
