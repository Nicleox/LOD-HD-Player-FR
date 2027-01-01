package legend.game.submap;

import legend.core.gte.ModelPart10;
import legend.game.tmd.TmdObjTable1c;
import legend.game.types.Model124;
import legend.game.unpacker.FileData;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SobjModelsTest {
  private static final class Table extends TmdObjTable1c {
    private int deletes;

    private Table() {
      super("Table", new FileData(new byte[0x1c]), new FileData(new byte[0x1c]));
    }

    @Override
    public void delete() {
      this.deletes++;
    }
  }

  private static Model124 actor(final Table... tables) {
    final Model124 model = new Model124("Actor");
    model.modelParts_00 = Arrays.stream(tables).map(table -> {
      final ModelPart10 part = new ModelPart10();
      part.tmd_08 = table;
      return part;
    }).toArray(ModelPart10[]::new);
    return model;
  }

  /** Map 12: actor 5 takes the model of actor 7, then actor 7 takes another one. */
  @Test
  void aLentModelStaysUntilItsLastActorLeaves() {
    final Table body = new Table();
    final Table head = new Table();
    final Model124 lender = actor(body, head);
    final Model124 borrower = actor(body, head);

    SobjModels.release(lender, List.of(lender, borrower));
    assertEquals(0, body.deletes, "the other actor is still drawn with it");
    assertEquals(0, head.deletes);

    SobjModels.release(borrower, List.of(borrower, actor(new Table())));
    assertEquals(1, body.deletes);
    assertEquals(1, head.deletes);
  }

  @Test
  void anActorWithoutAModelIsIgnored() {
    final Table body = new Table();
    final Model124 empty = new Model124("Empty");
    empty.modelParts_00 = null;

    SobjModels.release(empty, List.of(empty));
    SobjModels.release(actor(body), List.of(empty));
    assertEquals(1, body.deletes);
  }
}
