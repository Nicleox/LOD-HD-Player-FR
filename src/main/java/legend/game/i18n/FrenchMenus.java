package legend.game.i18n;

import legend.game.unpacker.FrenchDiscs;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;

/**
 * French menus for the French discs, from lang/*.fr.lang. They're added after the mod loader's own, because it loads the English texts
 * in that folder last and doesn't find fr.lang if the locale has a country.
 * Empty unless the game is started with {@code -Dlod.discs=french}.
 */
public final class FrenchMenus {
  private FrenchMenus() { }

  private static final Logger LOGGER = LogManager.getFormatterLogger(FrenchMenus.class);

  private static final Path FOLDER = Path.of("lang");
  private static final List<String> FILES = List.of("core", "lod", "turnorder", "unpacker");

  public static Map<String, String> menus(final Locale locale) {
    if(!FrenchDiscs.enabled() || !locale.getLanguage().equals("fr")) {
      return Map.of();
    }

    final Map<String, String> menus = new HashMap<>();
    for(final String name : FILES) {
      final Properties texts = new Properties();

      try(final BufferedReader reader = Files.newBufferedReader(FOLDER.resolve(name + ".fr.lang"))) {
        texts.load(reader);
      } catch(final IOException e) {
        LOGGER.error("Failed to load French menus, some will be in English", e);
      }

      texts.forEach((key, value) -> menus.put((String)key, (String)value));
    }

    return menus;
  }
}
