package legend.game.i18n;

import legend.game.types.LodString;
import legend.game.unpacker.DevelopmentAssetSource;
import legend.game.unpacker.FileData;
import legend.game.unpacker.FrenchDiscs;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import javax.annotation.Nullable;
import java.io.BufferedReader;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.stream.Collectors;

/**
 * French menus for the French discs. Names and descriptions are read from the player's own unpacked files, so that no text from the discs
 * has to be distributed: disc-text.tsv says where they are. The rest is in lang/*.fr.lang, and in menus.lang for texts written in the code.
 * They're added after the mod loader's own, because it loads the English texts in the lang folder last and doesn't find fr.lang if the
 * locale has a country.
 * Empty unless the game is started with {@code -Dlod.discs=french}.
 */
public final class FrenchMenus {
  private FrenchMenus() { }

  private static final Logger LOGGER = LogManager.getFormatterLogger(FrenchMenus.class);

  private static final Path FOLDER = Path.of("lang");
  private static final List<String> FILES = List.of("core", "lod", "turnorder", "unpacker");
  private static final String RESOURCES = "/french/";

  private static final int STRING_END = 0xa0ff;
  /** Longer than any text we read, only there to catch a wrong offset */
  private static final int MAX_LENGTH = 100;

  /** Widths of the title screen menu's words in title_menu.png, with the margins. Printed by tools/lang/title_menu_fr.py. */
  public static final int[] TITLE_MENU_WIDTHS = {354, 243, 193, 218, 182};
  /** Where the keys go after "update available" and "convert memcard" */
  public static final float TITLE_HOTKEY_X = 119.0f;
  public static final float TITLE_MEMCARD_HOTKEY_X = 117.0f;

  private static Map<String, String> discText;
  private static Map<String, String> codeText;

  public static Map<String, String> menus(final Locale locale) {
    if(!FrenchDiscs.enabled() || !locale.getLanguage().equals("fr")) {
      return Map.of();
    }

    final Map<String, String> menus = new HashMap<>();
    for(final String name : FILES) {
      try(final BufferedReader reader = Files.newBufferedReader(FOLDER.resolve(name + ".fr.lang"))) {
        load(reader, menus);
      } catch(final IOException e) {
        LOGGER.error("Failed to load French menus, some will be in English", e);
      }
    }

    menus.putAll(discText());
    menus.putAll(codeText());
    return menus;
  }

  /** The words of the title screen menu are a picture, laid out like gfx/ui/title_menu.png */
  public static byte[] titleMenu() throws IOException {
    return picture("title_menu.png");
  }

  /** The launcher's icon, so that the game's window doesn't look like another program in the taskbar */
  public static byte[] windowIcon() throws IOException {
    return picture("icon.png");
  }

  private static byte[] picture(final String name) throws IOException {
    try(final InputStream stream = FrenchMenus.class.getResourceAsStream(RESOURCES + name)) {
      if(stream == null) {
        throw new FileNotFoundException(RESOURCES + name);
      }

      return stream.readAllBytes();
    }
  }

  /** For English text that's written in the code */
  static String text(final String english) {
    final String key = "text." + english.strip().replaceAll("\\s+", " ");
    final String own = codeText().get(key);
    return own != null ? own : discText().getOrDefault(key, english);
  }

  static String monster(final int id, final String english) {
    return discText().getOrDefault("monster." + id, english);
  }

  private static synchronized Map<String, String> codeText() {
    if(codeText == null) {
      codeText = new HashMap<>();

      try(final BufferedReader reader = open("menus.lang")) {
        load(reader, codeText);
      } catch(final IOException e) {
        LOGGER.error("Failed to load French menus, some will be in English", e);
      }
    }

    return codeText;
  }

  /** Empty until the discs are unpacked */
  private static synchronized Map<String, String> discText() {
    if(discText == null) {
      final Path root = DevelopmentAssetSource.root();

      if(!Files.isRegularFile(root.resolve(FrenchDiscs.ENGINE)) || !Files.isRegularFile(root.resolve(FrenchDiscs.MARKER))) {
        return Map.of();
      }

      try {
        discText = readDiscText(root);
        LOGGER.info("Read %d names and descriptions from the French discs", discText.size());
      } catch(final IOException | RuntimeException e) {
        LOGGER.error("Failed to read names and descriptions from the French discs, they will be in English", e);
        discText = Map.of();
      }
    }

    return discText;
  }

  /** A text that can't be read is left out, so that only that one is in English */
  static Map<String, String> readDiscText(final Path root) throws IOException {
    final Map<String, String> texts = new HashMap<>();
    final Map<String, FileData> files = new HashMap<>();

    try(final BufferedReader reader = open("disc-text.tsv")) {
      for(String line = reader.readLine(); line != null; line = reader.readLine()) {
        if(line.isEmpty() || line.charAt(0) == '#') {
          continue;
        }

        final String[] row = line.split("\t");

        if(!files.containsKey(row[1])) {
          files.put(row[1], readFile(root, row[1]));
        }

        final FileData file = files.get(row[1]);

        if(file == null) {
          continue;
        }

        try {
          final String text = decode(file, Integer.parseInt(row[2], 16));
          final boolean formatted = !row[0].startsWith("text.") && !row[0].startsWith("monster.");
          texts.put(row[0], formatted ? text.replace("%", "%%") : text);
        } catch(final IOException | RuntimeException e) {
          LOGGER.warn("Failed to read %s from the French discs, it will be in English: %s", row[0], e.getMessage());
        }
      }
    }

    return texts;
  }

  @Nullable
  private static FileData readFile(final Path root, final String name) {
    try {
      return new FileData(Files.readAllBytes(FrenchDiscs.ENGINE.equals(name) ? root.resolve(name) : root.resolve("OVL").resolve(name + ".OV_")));
    } catch(final IOException e) {
      LOGGER.warn("Failed to read " + name + " from the French discs, its names and descriptions will be in English", e);
      return null;
    }
  }

  private static String decode(final FileData file, final int start) throws IOException {
    final StringBuilder out = new StringBuilder();

    for(int i = 0; i < MAX_LENGTH; i++) {
      final int code = file.readUShort(start + i * 2);

      if(code == STRING_END) {
        // Most lines have spaces at the end, which would put centred text off centre
        final String text = out.toString().lines().map(String::strip).collect(Collectors.joining("\n")).strip();

        if(text.isEmpty()) {
          break;
        }

        return text;
      }

      out.append(LodString.fromLodChar(code));
    }

    throw new IOException("No text at %x".formatted(start));
  }

  private static void load(final BufferedReader reader, final Map<String, String> out) throws IOException {
    final Properties texts = new Properties();
    texts.load(reader);
    texts.forEach((key, value) -> out.put((String)key, (String)value));
  }

  private static BufferedReader open(final String name) throws IOException {
    final InputStream in = FrenchMenus.class.getResourceAsStream(RESOURCES + name);

    if(in == null) {
      throw new FileNotFoundException(RESOURCES + name);
    }

    return new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
  }
}
