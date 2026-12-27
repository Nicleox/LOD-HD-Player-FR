package legend.game.i18n;

import legend.core.Config;
import legend.game.Main;
import legend.game.unpacker.ChineseDiscs;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.json.JSONObject;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;

/**
 * Whether the Chinese version is shown in Simplified or Traditional Chinese. The discs are Simplified, and nothing is changed for it.
 * The player can choose on the title screen. Until then, it's the language of the Setup program.
 */
public enum ChineseScript {
  SIMPLIFIED("zh", ""),
  TRADITIONAL("tw", "-tw");

  private static final Logger LOGGER = LogManager.getFormatterLogger(ChineseScript.class);

  /** Same as in tools/release/chinese/Player-Text.ps1 */
  private static final Pattern TRADITIONAL_LANGUAGES = Pattern.compile("^(?:tw$|zh-(?:TW|HK|MO|Hant|CHT)\\b)", Pattern.CASE_INSENSITIVE);

  private static ChineseScript current;

  private final String id;
  private final String suffix;

  ChineseScript(final String id, final String suffix) {
    this.id = id;
    this.suffix = suffix;
  }

  /** Files in the chinese resource folder that differ, "menus.lang" and "menus-tw.lang" for example */
  public String fileName(final String name) {
    final int dot = name.lastIndexOf('.');
    return name.substring(0, dot) + this.suffix + name.substring(dot);
  }

  public ChineseScript other() {
    return this == SIMPLIFIED ? TRADITIONAL : SIMPLIFIED;
  }

  public static boolean traditional() {
    return ChineseDiscs.enabled() && current() == TRADITIONAL;
  }

  public static synchronized ChineseScript current() {
    if(current == null) {
      current = initial(Config.getChineseScript(), System.getenv("LOD_HD_LANGUAGE"), setupLanguage(System.getenv("LOCALAPPDATA")), Main.ORIGINAL_LOCALE.toLanguageTag());
      LOGGER.info("Chinese script: %s", current);
    }

    return current;
  }

  /** Remembers the player's choice. Use {@link legend.core.GameEngine#setChineseScript} to also change the menus. */
  public static synchronized void select(final ChineseScript script) {
    current = script;
    Config.setChineseScript(script.id);

    try {
      Config.save();
    } catch(final IOException e) {
      LOGGER.warn("Failed to remember the language", e);
    }
  }

  /** The first one that says anything counts */
  static ChineseScript initial(final String... languages) {
    for(final String language : languages) {
      if(language != null && !language.isBlank()) {
        return TRADITIONAL_LANGUAGES.matcher(language.strip()).find() ? TRADITIONAL : SIMPLIFIED;
      }
    }

    return SIMPLIFIED;
  }

  /** What the player chose in the Setup program */
  static String setupLanguage(final String localAppData) {
    if(localAppData == null) {
      return "";
    }

    try {
      final Path file = Path.of(localAppData, "LOD HD Player Chinese Setup", "install.json");
      return Files.isRegularFile(file) ? new JSONObject(Files.readString(file).replace("\ufeff", "")).optString("language", "") : "";
    } catch(final IOException | RuntimeException e) {
      LOGGER.warn("Failed to read the language chosen in Setup: %s", e.getClass().getSimpleName());
      return "";
    }
  }
}
