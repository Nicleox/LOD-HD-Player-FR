package legend.game.combat;

import legend.game.combat.effects.DeffTmdRenderer14;
import legend.game.tmd.TmdObjTable1c;
import legend.game.unpacker.FileData;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Some effects of the fights draw a piece of a monster or of the arena. The monster is still there when the effect ends. */
class FrenchBorrowedPieceTest {
  private static final class Piece extends TmdObjTable1c {
    private int deletes;

    private Piece() {
      super("piece", new FileData(new byte[0x1c]), new FileData(new byte[0x1c]));
    }

    @Override
    public void delete() {
      this.deletes++;
    }
  }

  private static int deletesAfter(final boolean borrowed) {
    final var piece = new Piece();
    final var effect = new DeffTmdRenderer14();
    effect.tmd_08 = piece;
    effect.borrowed = borrowed;
    effect.destroy(null);
    return piece.deletes;
  }

  @Test
  void anEffectFreesItsOwnPiecesOnly() {
    assertEquals(1, deletesAfter(false));
    assertEquals(0, deletesAfter(true));
  }
}
