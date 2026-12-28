package legend.game.i18n;

import legend.game.types.TextboxText84;
import legend.game.unpacker.ChineseDiscs;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Converts the Simplified Chinese of the discs to Traditional Chinese. Many characters have more than one Traditional form, so words are
 * looked up before single characters, the longest first. The length never changes, so line breaks and text boxes stay as they are.
 * Simplified has a very small table of its own, see {@link #simplified()}.
 */
public final class TraditionalText {
  private static final Logger LOGGER = LogManager.getFormatterLogger(TraditionalText.class);

  private static TraditionalText instance;
  private static TraditionalText simplified;

  private final Map<String, String> words = new HashMap<>();
  /** Length of the longest word for each first character */
  private final Map<Character, Integer> longest = new HashMap<>();

  /** What each code stands for, and the other way around */
  private final char[] characters;
  private final Map<Character, Integer> codes = new HashMap<>();

  /**
   * @param table Simplified and Traditional, later rows replace earlier ones
   * @param characters see {@link ChineseDiscs#characters()}
   * @param extra see {@link ChineseDiscs#traditionalCharacters()}
   */
  TraditionalText(final List<String[]> table, final char[] characters, final String extra) {
    for(final String[] row : table) {
      if(row.length != 2 || row[0].isEmpty() || row[0].length() != row[1].length()) {
        throw new IllegalArgumentException("Bad row in the Traditional Chinese table: " + String.join(" ", row));
      }

      this.words.put(row[0], row[1]);
      this.longest.merge(row[0].charAt(0), row[0].length(), Math::max);
    }

    this.characters = characters;
    for(int i = 0; i < characters.length; i++) {
      if(characters[i] != ChineseDiscs.NO_CHARACTER) {
        this.codes.putIfAbsent(characters[i], i);
      }
    }
    for(int i = 0; i < extra.length(); i++) {
      this.codes.putIfAbsent(extra.charAt(i), ChineseDiscs.traditionalCode(i));
    }
  }

  public static synchronized TraditionalText instance() {
    if(instance == null) {
      try {
        final List<String[]> table = ChineseMenus.table("traditional.tsv");
        table.addAll(ChineseMenus.table("traditional-own.tsv"));
        instance = new TraditionalText(table, ChineseDiscs.characters(), ChineseDiscs.traditionalCharacters());
      } catch(final IOException | RuntimeException e) {
        LOGGER.error("Failed to load the Traditional Chinese table, texts from the discs stay Simplified", e);
        instance = new TraditionalText(List.of(), new char[0], "");
      }
    }

    return instance;
  }

  /** For Simplified text from the discs: only the Japanese and Traditional forms of characters that they have by mistake */
  public static synchronized TraditionalText simplified() {
    if(simplified == null) {
      try {
        simplified = new TraditionalText(ChineseMenus.table("simplified-own.tsv"), ChineseDiscs.characters(), ChineseDiscs.traditionalCharacters());
      } catch(final IOException | RuntimeException e) {
        LOGGER.error("Failed to load the Simplified Chinese table, texts from the discs stay as they are", e);
        simplified = new TraditionalText(List.of(), new char[0], "");
      }
    }

    return simplified;
  }

  public String convert(final String text) {
    final StringBuilder out = new StringBuilder(text.length());

    for(int start = 0; start < text.length(); ) {
      final char first = text.charAt(start);
      int length = Math.min(this.longest.getOrDefault(first, 0), text.length() - start);
      String word = null;

      for(; length > 0; length--) {
        word = this.words.get(text.substring(start, start + length));

        if(word != null) {
          break;
        }
      }

      if(word == null) {
        out.append(first);
        start++;
      } else {
        out.append(word);
        start += length;
      }
    }

    return out.toString();
  }

  /** Converts text in the codes of the discs, in place. Everything that isn't a character on the discs is left alone. */
  public void convert(final int[] text) {
    final StringBuilder part = new StringBuilder();
    final int[] positions = new int[text.length];

    for(int i = 0; i < text.length; i++) {
      final int code = text[i];
      final int control = code >>> 8;

      if(code < this.characters.length) {
        positions[part.length()] = i;
        part.append(this.characters[code]);
      } else if(control == TextboxText84.ACTION) {
        this.convert(text, part, positions);
        // The name of the action follows, with two letters in each code
        i += ((code & 0xff) + 1) / 2;
      } else if(control != TextboxText84.LINE && control != TextboxText84.COLOUR && control != TextboxText84.SPEED) {
        // Words can go on in the next line
        this.convert(text, part, positions);

        if(control == TextboxText84.END) {
          return;
        }
      }
    }

    this.convert(text, part, positions);
  }

  private void convert(final int[] text, final StringBuilder part, final int[] positions) {
    final String converted = this.convert(part.toString());

    for(int i = 0; i < part.length(); i++) {
      if(converted.charAt(i) != part.charAt(i)) {
        text[positions[i]] = this.codes.getOrDefault(converted.charAt(i), text[positions[i]]);
      }
    }

    part.setLength(0);
  }
}
