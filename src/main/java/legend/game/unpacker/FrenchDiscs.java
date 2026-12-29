package legend.game.unpacker;

import legend.core.platform.input.InputAction;
import legend.lodmod.LodMod;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Experimental support for the French release (SCES-03044, 13044, 23044 and 33044).
 * Everything here is inactive unless the game is started with {@code -Dlod.discs=french}.
 * Program offsets and most of the character order come from Severed Chains pull request 2801 by dougnottdougie (AGPL-3.0).
 */
public final class FrenchDiscs {
  private FrenchDiscs() { }

  private static final Logger LOGGER = LogManager.getFormatterLogger(FrenchDiscs.class);

  private static final boolean ENABLED = "french".equals(System.getProperty("lod.discs"));

  static final String[] DISK_IDS = {"SCES03044", "SCES13044", "SCES23044", "SCES33044"};
  public static final List<String> EXECUTABLES = List.of("SCES_030.44", "SCES_130.44", "SCES_230.44", "SCES_330.44");

  /** Written to the extracted files so that they can't be mistaken for those of another release */
  public static final String MARKER = ChineseDiscs.MARKER;
  public static final String MARKER_VALUE = "sces-03044-fr-v1";

  /** The unpacked main program, which has some of the menu text */
  public static final String ENGINE = "engine";

  // Where the images and the shadow model are in the unpacked main program
  static final int SHADOW_CTMD = 0x3dc;
  static final int SHADOW_ANIM = 0x528;
  static final int SHADOW_TIM = 0x550;
  static final int FONT_TIM = 0xb6a3c;
  private static final int TIM_MAGIC = 0x10;

  /** The character that each code on the discs stands for */
  private static final String CHARACTERS =
    " !\"%&'()*+,-./0123456789:;?" +
    "ABCDEFGHIJKLMNOPQRSTUVWXYZ" +
    "\u00ab\u00bb_" +
    "abcdefghijklmnopqrstuvwxyz" +
    "\u00b7\u00b0\u00c7\u00c9" +
    "\u00e0\u00e1\u00e2\u00e7" +
    "\u00e8\u00e9\u00ea\u00eb" +
    "\u00ee\u00ef\ufffd" +
    "\u00f4\u00f9\u00fb";

  private static final int CIRCLE = 0x65;
  private static final int CROSS = 0x66;
  /** The square in the middle of the addition sight */
  private static final int SIGHT = 0x68;

  /** Codes from here up are button icons, control codes and textbox input */
  private static final int FIRST_CONTROL_CODE = 0xa000;
  private static final char UNKNOWN = '?';

  private static final Set<Integer> reported = ConcurrentHashMap.newKeySet();

  public static boolean enabled() {
    return ENABLED;
  }

  // Unpacking

  /** Refuses other printings of the discs, where the images would be cut out of the wrong place */
  static void checkEngine(final FileData engine) {
    if(engine.size() < FONT_TIM + 4 || engine.readInt(SHADOW_TIM) != TIM_MAGIC || engine.readInt(FONT_TIM) != TIM_MAGIC) {
      throw new UnpackerException("The program on disc 1 is not the expected French version (SCES-03044)");
    }
  }

  /** Runs once all files are on disk */
  static void finish(final Path root) throws IOException {
    Files.writeString(root.resolve(MARKER), MARKER_VALUE);
  }

  // Battle letters

  /** The big letters of addition names. In the texture on the French discs, these follow the ones that the US discs have. */
  private static final String ACCENTED_BATTLE_LETTERS = "\u00dc\u00e1\u00e4\u00e2\u00e9\u00ea\u00ef\u00f1\u00f3\u00f6\u00fb_.,";
  private static final int[] ACCENTED_BATTLE_LETTER_WIDTHS = {-1, 1, 1, 1, 1, 1, 5, 1, 1, 1, 1, -1, 2, 2};

  /** @return the characters in the order of the texture, up to the first 0 */
  public static int[] battleLetters(final int[] us) {
    if(!ENABLED) {
      return us;
    }

    final int count = battleLetterCount(us);
    final int[] letters = Arrays.copyOf(us, Math.max(us.length, count + ACCENTED_BATTLE_LETTERS.length() + 1));
    for(int i = 0; i < ACCENTED_BATTLE_LETTERS.length(); i++) {
      letters[count + i] = ACCENTED_BATTLE_LETTERS.charAt(i);
    }
    letters[count + ACCENTED_BATTLE_LETTERS.length()] = 0;
    return letters;
  }

  public static int[] battleLetterWidths(final int[] us) {
    if(!ENABLED) {
      return us;
    }

    final int[] widths = Arrays.copyOf(us, us.length + ACCENTED_BATTLE_LETTER_WIDTHS.length);
    System.arraycopy(ACCENTED_BATTLE_LETTER_WIDTHS, 0, widths, us.length, ACCENTED_BATTLE_LETTER_WIDTHS.length);
    return widths;
  }

  private static int battleLetterCount(final int[] letters) {
    int count = 0;
    while(letters[count] != 0) {
      count++;
    }
    return count;
  }

  // Text

  /** @return whether the code is a character on the discs, rather than engine text or a control code */
  public static boolean isDiscCode(final int code) {
    return ENABLED && code < ChineseDiscs.ENGINE_TEXT;
  }

  /** Whether the code is the circle or cross button. Text shows the player's own button instead, like the US script patches do. */
  public static boolean isButton(final int code) {
    return ENABLED && (code == CIRCLE || code == CROSS);
  }

  public static InputAction buttonAction(final int code, final boolean battle) {
    if(code == CIRCLE) {
      return LodMod.INPUT_ACTION_BTTL_COUNTER.get();
    }

    return battle ? LodMod.INPUT_ACTION_BTTL_ATTACK.get() : LodMod.INPUT_ACTION_SMAP_INTERACT.get();
  }

  public static char toChar(final int code) {
    if(code == SIGHT) {
      return '\u25a1';
    }

    if(code < CHARACTERS.length() && CHARACTERS.charAt(code) != ChineseDiscs.NO_CHARACTER) {
      return CHARACTERS.charAt(code);
    }

    if(reported.add(code)) {
      LOGGER.warn("Unknown character code %x on the French discs", code);
    }

    return UNKNOWN;
  }

  /** Accented letters have no US code, so they use the one on the discs. Everything else is moved out of the way of the disc's codes. */
  public static int engineTextCode(final char chr, final int usCode) {
    if(usCode >= FIRST_CONTROL_CODE) {
      return usCode;
    }

    final int discCode = CHARACTERS.indexOf(chr);
    return chr >= 0x80 && discCode != -1 ? discCode : ChineseDiscs.engineTextCode(usCode);
  }
}
