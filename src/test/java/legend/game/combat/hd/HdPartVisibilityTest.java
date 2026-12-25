package legend.game.combat.hd;

import legend.core.gpu.Rect4i;
import legend.game.types.Model124;
import org.junit.jupiter.api.Test;
import sun.misc.Unsafe;

import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Truth table for the removal of the Urobolus special case from {@link HdBattleMod}: the body's answers equal what the two old expressions
 * computed, for bodies with and without a prop and for Urobolus with and without its cove partition.
 */
class HdPartVisibilityTest {
  private static final long COVE = 0x3f80000L;

  private record Fake(long propMask, boolean hasProp) implements HdBattleBody {
    @Override public boolean matches(final Model124 model) { return false; }
    @Override public void queue(final Model124 model, final boolean useScissor, final Rect4i scissor, final boolean propVisible) { }
    @Override public void delete() { }
  }

  private static final long[] MASKS = {0, 1, 2, 3, 0x8000, 0x18000, 0x18001, 0x7, 1L << 23, COVE, COVE | 1, COVE & ~1L << 19, 0x3f00000L, -1L, 1L << 63};

  private static void sameAsBefore(final HdBattleBody body) {
    final long propBits = body.propMask();

    for(final long mask : MASKS) {
      final boolean before = (mask & ~propBits) == 0
        || body instanceof final UrobolusBattleHdModel uro && uro.supportsCove(mask);
      assertEquals(before, body.supportsPartVisibility(mask), "supports " + Long.toHexString(mask) + " props " + Long.toHexString(propBits));

      final long hiddenBefore = body.hasProp() ? -1L : ~(propBits & ~mask);
      assertEquals(hiddenBefore, ~body.retainedNativeMask(mask), "retained " + Long.toHexString(mask) + " props " + Long.toHexString(propBits));
    }
  }

  @Test
  void bodiesWithAndWithoutPropsAnswerAsBefore() {
    for(final long props : new long[] {0, 1, 0x8000, 0x18000, 0x7, COVE, -1L}) {
      sameAsBefore(new Fake(props, true));
      sameAsBefore(new Fake(props, false));
    }
  }

  /** The real class without its constructor (which needs the private payload and a graphics card); only the partition size is read. */
  private static UrobolusBattleHdModel urobolus(final int coveIndices) throws Exception {
    final Field theUnsafe = Unsafe.class.getDeclaredField("theUnsafe");
    theUnsafe.setAccessible(true);
    final UrobolusBattleHdModel body = (UrobolusBattleHdModel)((Unsafe)theUnsafe.get(null)).allocateInstance(UrobolusBattleHdModel.class);
    final Field cove = UrobolusBattleHdModel.class.getDeclaredField("coveIndices");
    cove.setAccessible(true);
    cove.setInt(body, coveIndices);
    return body;
  }

  @Test
  void urobolusAnswersAsBeforeWithAndWithoutItsCovePartition() throws Exception {
    final UrobolusBattleHdModel battle = urobolus(300);
    final UrobolusBattleHdModel field = urobolus(0);
    sameAsBefore(battle);
    sameAsBefore(field);
    assertTrue(battle.supportsPartVisibility(COVE));
    assertEquals(false, field.supportsPartVisibility(COVE));
    assertEquals(false, battle.supportsPartVisibility(COVE | 1));
  }

  @Test
  void theModAsksTheBodyAndNoLongerNamesUrobolusThere() throws Exception {
    final String mod = Files.readString(Path.of("src/main/java/legend/game/combat/hd/HdBattleMod.java")).replace("\r\n", "\n");
    assertTrue(mod.contains("entry.body.supportsPartVisibility(model.partInvisible_f4)"));
    assertTrue(mod.contains("model.partInvisible_f4 = ~entry.body.retainedNativeMask(entry.savedVisibility);"));
    assertEquals(false, mod.contains("instanceof UrobolusBattleHdModel"));
  }
}
