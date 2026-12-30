package legend.game.saves;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/** Runs with -Dlod.discs=french. A memory card can have saves of other games, so it's never deleted. */
class FrenchMemcardTest {
  private static final String ARCHIVE = "cartes-memoire-converties/";

  @TempDir
  private Path saves;

  private Path card(final String name, final String content) throws Exception {
    return Files.writeString(this.saves.resolve(name), content);
  }

  private Map<String, String> files() throws Exception {
    final Map<String, String> files = new TreeMap<>();
    try(final Stream<Path> found = Files.walk(this.saves)) {
      for(final Path file : found.filter(Files::isRegularFile).toList()) {
        files.put(this.saves.relativize(file).toString().replace('\\', '/'), Files.readString(file));
      }
    }
    return files;
  }

  @Test
  void everyConvertedCardIsKept() throws Exception {
    SaveManager.putAwayMemcards(List.of(this.card("epsxe000.mcr", "first"), this.card("epsxe001.mcr", "second")));
    assertEquals(Map.of(ARCHIVE + "epsxe000.mcr", "first", ARCHIVE + "epsxe001.mcr", "second"), this.files());
  }

  @Test
  void anEarlierCardWithTheSameNameIsKept() throws Exception {
    for(final String content : List.of("first", "second", "third")) {
      SaveManager.putAwayMemcards(List.of(this.card("card.mcr", content), this.card("card", content)));
    }

    assertEquals(Map.of(
      ARCHIVE + "card.mcr", "first", ARCHIVE + "card (2).mcr", "second", ARCHIVE + "card (3).mcr", "third",
      ARCHIVE + "card", "first", ARCHIVE + "card (2)", "second", ARCHIVE + "card (3)", "third"
    ), this.files());
  }

  /** Or its cards would be mixed up with the saves of a campaign */
  @Test
  void noCampaignCanUseTheArchive() {
    assertFalse(ARCHIVE.startsWith(legend.core.IoHelper.slugName("Cartes-mémoire converties") + '/'));
  }
}
