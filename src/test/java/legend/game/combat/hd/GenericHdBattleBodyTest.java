package legend.game.combat.hd;

import java.util.concurrent.atomic.AtomicInteger;
import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class GenericHdBattleBodyTest {
  @Test void allBitsRequiredIncludingBit63() {
    final long mask = Long.MIN_VALUE | 4L;
    assertTrue(GenericHdBattleBody.visible(-1, 0));
    assertTrue(GenericHdBattleBody.visible(4, mask));
    assertTrue(GenericHdBattleBody.visible(Long.MIN_VALUE, mask));
    assertFalse(GenericHdBattleBody.visible(mask, mask));
  }

  @Test void constructionFailureReleasesEachAcquiredHandleOnce() {
    for(int failure = 0; failure < 6; failure++) {
      final int step = failure;
      final var live = new AtomicInteger();
      final var scope = new ConstructionScope();
      assertThrows(IllegalStateException.class, () -> GenericHdBattleBody.construct(scope, () -> {
        for(int i = 0; i < 6; i++) {
          if(i == step) throw new IllegalStateException();
          scope.add(live.incrementAndGet(), handle -> live.decrementAndGet());
        }
      }));
      assertEquals(0, live.get());
      scope.rollback();
      assertEquals(0, live.get());
    }
  }

  @Test void mirroredAndSingularPropTransformsThrowAndRollbackCleanly() {
    final var live = new AtomicInteger();
    final var scope = new ConstructionScope();
    final var mirrored = new Matrix4f().scaling(-1f, 1f, 1f);
    assertThrows(IllegalArgumentException.class, () -> GenericHdBattleBody.construct(scope, () -> {
      scope.add(live.incrementAndGet(), handle -> live.decrementAndGet());
      scope.add(live.incrementAndGet(), handle -> live.decrementAndGet());
      GenericHdBattleBody.validatePropTransform(mirrored);
    }));
    assertEquals(0, live.get());
    assertThrows(IllegalArgumentException.class, () -> GenericHdBattleBody.validatePropTransform(new Matrix4f().scaling(-1f, -1f, -1f)));
    assertThrows(IllegalArgumentException.class, () -> GenericHdBattleBody.validatePropTransform(new Matrix4f().scaling(1f, 0f, 1f)));
    assertTrue(GenericHdBattleBody.validatePropTransform(new Matrix4f().scaling(2f, 2f, 2f)).isFinite());
    assertTrue(GenericHdBattleBody.validatePropTransform(new Matrix4f().scaling(-1f, -1f, 1f)).isFinite());
  }
}
