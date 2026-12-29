package legend.game.submap;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Runs with -Dlod.discs=french. The numbers come from the code of the French disc: "Chapitre 1" is wider than "Chapter 1", and the names use other colours. */
class FrenchChapterTitleCardTest {
  private static final int ORIGIN_X = 192;
  private static final int ORIGIN_Y = 120;

  @Test
  void theFrenchDiscsHaveTheirOwnLayout() {
    assertEquals(ChapterTitleCard.Layout.FRENCH, ChapterTitleCard.Layout.current());
  }

  @Test
  void theFrenchNumberIsShownWhole() {
    final var layout = ChapterTitleCard.Layout.FRENCH;
    assertEquals(128, layout.numberWidth());
    assertEquals(ORIGIN_X - 76, ORIGIN_X - layout.numberLeft());
    assertEquals(ORIGIN_X + 52, ORIGIN_X - layout.numberLeft() + layout.numberWidth());
  }

  @Test
  void theFrenchNameHasTheSizeAndColoursOfItsPicture() {
    final var layout = ChapterTitleCard.Layout.FRENCH;
    assertEquals(ORIGIN_Y + 30, ORIGIN_Y - 16 + layout.nameHeight());
    assertEquals(510, layout.nameClut());
  }

  @Test
  void theOtherDiscsKeepTheirs() {
    final var layout = ChapterTitleCard.Layout.RETAIL;
    assertEquals(92, layout.numberWidth());
    assertEquals(58, layout.numberLeft());
    assertEquals(61, layout.nameHeight());
    assertEquals(508, layout.nameClut());
  }
}
