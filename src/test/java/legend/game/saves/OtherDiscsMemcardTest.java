package legend.game.saves;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Runs without -Dlod.discs */
class OtherDiscsMemcardTest {
  @Test
  void aCardIsDeletedAsTheQuestionSays(@TempDir final Path saves) throws Exception {
    SaveManager.putAwayMemcards(List.of(Files.writeString(saves.resolve("card.mcr"), "made up")));

    try(final Stream<Path> left = Files.list(saves)) {
      assertEquals(List.of(), left.toList());
    }
  }
}
