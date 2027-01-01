package legend.game.submap;

import legend.core.gte.ModelPart10;
import legend.game.tmd.TmdObjTable1c;
import legend.game.types.Model124;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

final class SobjModels {
  private SobjModels() { }

  /**
   * Frees the draw objects of an actor's model, except those another actor of the map is still drawn with. Scripts lend models:
   * in Seles one actor takes the model of a second one, which then takes the model of a third. Freeing the lent model made the
   * game build it again from the disc, without its HD shape, and stop if a texture pack covers it.
   */
  static void release(final Model124 model, final Iterable<Model124> actors) {
    if(model.modelParts_00 == null) {
      return;
    }

    final Set<TmdObjTable1c> used = Collections.newSetFromMap(new IdentityHashMap<>());
    for(final Model124 other : actors) {
      if(other != model && other.modelParts_00 != null) {
        for(final ModelPart10 part : other.modelParts_00) {
          used.add(part.tmd_08);
        }
      }
    }

    for(final ModelPart10 part : model.modelParts_00) {
      if(!used.contains(part.tmd_08)) {
        part.delete();
      }
    }
  }
}
