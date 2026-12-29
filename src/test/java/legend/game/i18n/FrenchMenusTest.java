package legend.game.i18n;

import com.google.gson.JsonParser;
import legend.game.Main;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.legendofdragoon.modloader.i18n.LangManager;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Checks lang/*.fr.lang against the English texts */
class FrenchMenusTest {
  private static final Pattern FORMAT = Pattern.compile("%%|%[\\d.]*[a-z]");
  /** Read from the discs instead */
  private static final Pattern ON_DISC = Pattern.compile("lod\\.(?:equipment|items|goods|spells|additions|character_templates)\\..*(?<!\\.use)");

  private static Properties read(final String file) throws IOException {
    final Properties texts = new Properties();
    try(final var reader = Files.newBufferedReader(Path.of(file))) {
      texts.load(reader);
    }
    return texts;
  }

  private static List<String> formats(final String text) {
    return FORMAT.matcher(text).results().map(result -> result.group()).toList();
  }

  @ParameterizedTest
  @CsvSource({"core,src/main/resources/lod_core/lang/en.lang", "lod,src/main/resources/lod/lang/en.lang", "turnorder,src/main/resources/turn_order/lang/en.lang", "unpacker,lang/unpacker.en.lang"})
  void everyEngineTextIsTranslated(final String name, final String englishFile) throws IOException {
    final Properties english = read(englishFile);
    final Properties french = read("lang/" + name + ".fr.lang");
    final Set<String> expected = english.stringPropertyNames().stream().filter(key -> !ON_DISC.matcher(key).matches()).collect(Collectors.toCollection(TreeSet::new));
    assertEquals(expected, new TreeSet<>(french.stringPropertyNames()));

    for(final String key : expected) {
      assertEquals(formats(english.getProperty(key)), formats(french.getProperty(key)), key);
    }
  }

  @ParameterizedTest
  @CsvSource({"default", "smooth"})
  void theFontHasEveryCharacter(final String font) throws IOException {
    final Set<Integer> available = JsonParser.parseString(Files.readString(Path.of("gfx/fonts/" + font + ".json"))).getAsJsonObject().getAsJsonObject("glyphs").keySet().stream()
      .map(key -> key.length() == 1 ? key.charAt(0) : Integer.parseUnsignedInt(key.substring(2), 16)).collect(Collectors.toSet());
    final Set<String> missing = new TreeSet<>();

    for(final String name : List.of("core", "lod", "turnorder", "unpacker")) {
      read("lang/" + name + ".fr.lang").values().forEach(text -> text.toString().chars()
        .filter(chr -> chr > ' ' && !available.contains(chr))
        .forEach(chr -> missing.add(Character.toString(chr))));
    }

    assertTrue(missing.isEmpty(), "Missing from " + font + ": " + missing);
  }

  private static String shown(final Locale locale, final String key) throws IOException {
    final LangManager.Access[] access = new LangManager.Access[1];
    final LangManager lang = new LangManager(a -> access[0] = a);
    access[0].loadLangOverrides(Path.of("lang"), locale);
    access[0].addLangOverrides(FrenchMenus.menus(locale));
    return lang.getTranslation(key);
  }

  /** This JVM's language is fr-CH, for which the mod loader finds no translation. It also loads English last, over any other language. */
  @Test
  void frenchDiscsStartInFrenchWhateverTheComputersLanguage() throws IOException {
    assertEquals("introuvable", shown(Main.ORIGINAL_LOCALE, "unpacker.disk_not_found"));
    assertEquals("Charger", shown(Main.ORIGINAL_LOCALE, "lod_core.ui.ingame_menu.load"));
  }

  @Test
  void anotherLanguageCanStillBeChosen() throws IOException {
    assertEquals("not found", shown(Locale.ENGLISH, "unpacker.disk_not_found"));
  }

  @Test
  void noTypographicPunctuation() throws IOException {
    for(final String name : List.of("core", "lod", "turnorder", "unpacker")) {
      assertTrue(Files.readString(Path.of("lang/" + name + ".fr.lang")).chars().noneMatch(chr -> "\u2014\u2013\u2019\u00a0\u202f\u2026".indexOf(chr) != -1), name);
    }
  }
}
