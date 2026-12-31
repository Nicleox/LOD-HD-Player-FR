package legend.game.i18n;

import com.google.gson.JsonParser;
import legend.game.Main;
import legend.game.types.LodString;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.legendofdragoon.modloader.i18n.LangManager;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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

  /** With these discs, converted memory cards are put away. The question in lang/core.fr.lang is for the others, where they're deleted. */
  @Test
  void theMemoryCardQuestionDoesNotSpeakOfDeleting() throws IOException {
    final String question = shown(Main.ORIGINAL_LOCALE, "lod_core.ui.title.ps1_memcard_delete_confirm");
    assertTrue(question.startsWith("Ranger"), question);
    assertFalse(question.toLowerCase(Locale.ROOT).contains("supprimer"), question);
  }

  @Test
  void anotherLanguageCanStillBeChosen() throws IOException {
    assertEquals("not found", shown(Locale.ENGLISH, "unpacker.disk_not_found"));
  }

  /** Made-up files laid out like the discs' */
  private static Path discs(final Path root, final String text) throws IOException {
    final int[] codes = IntStream.concat(text.chars().map(chr -> LodString.toLodChar((char)chr)), IntStream.of(0xa0ff)).toArray();
    final byte[] file = new byte[0xe1000];
    for(final String row : Files.readAllLines(Path.of("src/main/resources/french/disc-text.tsv"))) {
      if(!row.startsWith("#")) {
        final int offset = Integer.parseInt(row.split("\t")[2], 16);
        for(int i = 0; i < codes.length; i++) {
          final int code = codes[i] >= 0x9000 && codes[i] < 0xa000 ? 0 : codes[i];
          file[offset + i * 2] = (byte)code;
          file[offset + i * 2 + 1] = (byte)(code >> 8);
        }
      }
    }

    Files.createDirectories(root.resolve("OVL"));
    for(final String name : List.of("S_ITEM", "S_BTLD", "WMAP", "BTTL")) {
      Files.write(root.resolve("OVL").resolve(name + ".OV_"), file);
    }
    Files.write(root.resolve("engine"), file);
    return root;
  }

  @Test
  void namesAreReadFromTheDiscs(@TempDir final Path root) throws IOException {
    final Map<String, String> texts = FrenchMenus.readDiscText(discs(root, " \u00e9\u00f4 \n\u00fb"));
    assertEquals("\u00e9\u00f4\n\u00fb", texts.get("lod.equipment.broad_sword.name"));
    assertEquals("\u00e9\u00f4\n\u00fb", texts.get("monster.0"));
  }

  private static final String BROAD_SWORD = "lod.equipment.broad_sword.name";

  private static Set<String> missing(final Path root) throws IOException {
    final Set<String> keys = Files.readAllLines(Path.of("src/main/resources/french/disc-text.tsv")).stream().filter(row -> !row.startsWith("#")).map(row -> row.split("\t")[0]).collect(Collectors.toCollection(TreeSet::new));
    keys.removeAll(FrenchMenus.readDiscText(root).keySet());
    return keys;
  }

  /** 0xa0ff ends a text, and none of them are empty on the discs */
  @Test
  void anEmptyNameIsTheOnlyOneLost(@TempDir final Path root) throws IOException {
    final Path file = discs(root, "\u00e9").resolve("OVL/S_ITEM.OV_");
    final byte[] data = Files.readAllBytes(file);
    data[0x1bf20] = (byte)0xff;
    data[0x1bf21] = (byte)0xa0;
    Files.write(file, data);
    assertEquals(Set.of(BROAD_SWORD), missing(root));
  }

  @Test
  void aNameWithoutAnEndIsTheOnlyOneLost(@TempDir final Path root) throws IOException {
    final Path file = discs(root, "\u00e9").resolve("OVL/S_ITEM.OV_");
    final byte[] data = Files.readAllBytes(file);
    data[0x21904 + 3] = 0;
    Files.write(file, data);
    assertEquals(Set.of("text.Endiness"), missing(root));
  }

  @Test
  void aShortFileOnlyLosesWhatItLacks(@TempDir final Path root) throws IOException {
    final Path file = discs(root, "\u00e9").resolve("OVL/S_BTLD.OV_");
    Files.write(file, Arrays.copyOf(Files.readAllBytes(file), 0x16790));
    assertEquals(Set.of("monster.397"), missing(root));
  }

  @Test
  void aMissingFileOnlyLosesItsOwnNames(@TempDir final Path root) throws IOException {
    Files.delete(discs(root, "\u00e9").resolve("OVL/WMAP.OV_"));
    final Set<String> expected = Files.readAllLines(Path.of("src/main/resources/french/disc-text.tsv")).stream().map(row -> row.split("\t")).filter(row -> row.length > 1 && row[1].equals("WMAP")).map(row -> row[0]).collect(Collectors.toCollection(TreeSet::new));
    assertEquals(38, expected.size());
    assertEquals(expected, missing(root));
  }

  @Test
  void everyNameHasAPlaceOnTheDiscsOrATranslation() throws IOException {
    final Set<String> available = Files.readAllLines(Path.of("src/main/resources/french/disc-text.tsv")).stream().map(row -> row.split("\t")[0]).collect(Collectors.toCollection(TreeSet::new));
    available.addAll(read("src/main/resources/french/menus.lang").stringPropertyNames());
    final Properties english = read("src/main/resources/lod/lang/en.lang");
    assertEquals(Set.of(), english.stringPropertyNames().stream().filter(key -> ON_DISC.matcher(key).matches() && !english.getProperty(key).isBlank() && !available.contains(key)).collect(Collectors.toCollection(TreeSet::new)));
  }

  @Test
  void textInTheCodeIsTranslated() {
    assertEquals("Oui", ChineseMenus.text("Yes"));
    assertEquals("Not translated", ChineseMenus.text("Not translated"));
    assertEquals("Nouvelle partie 3", ChineseMenus.saveName("New Campaign 3"));
  }

  @Test
  void proposedSaveNameIsShownInFrenchAndKeptInEnglish() {
    assertEquals("Nouvelle partie 3", ChineseMenus.proposedSaveName("New Campaign 3"));
    assertEquals("New Campaign 3", ChineseMenus.typedSaveName("Nouvelle partie 3", "New Campaign 3"));
    assertEquals("Avant le dragon", ChineseMenus.typedSaveName("Avant le dragon", "New Campaign 3"));
  }

  @Test
  void theWindowHasTheIconOfTheLauncher() throws IOException {
    assertArrayEquals(Files.readAllBytes(Path.of("launcher/images/icone.png")), FrenchMenus.windowIcon());
    final BufferedImage icon = ImageIO.read(new ByteArrayInputStream(FrenchMenus.windowIcon()));
    assertEquals(64, icon.getWidth());
    assertEquals(64, icon.getHeight());
  }

  @Test
  void noTypographicPunctuation() throws IOException {
    for(final String name : List.of("core", "lod", "turnorder", "unpacker")) {
      assertTrue(Files.readString(Path.of("lang/" + name + ".fr.lang")).chars().noneMatch(chr -> "\u2014\u2013\u2019\u00a0\u202f\u2026".indexOf(chr) != -1), name);
    }
  }
}
