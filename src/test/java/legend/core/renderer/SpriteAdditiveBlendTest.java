package legend.core.renderer;

import legend.game.combat.hd.HdEffects;
import org.junit.jupiter.api.Test;

import static legend.core.renderer.RenderApi.AdditiveBlend.ADD;
import static legend.core.renderer.RenderApi.AdditiveBlend.SCREEN;
import static org.junit.jupiter.api.Assertions.assertEquals;

class SpriteAdditiveBlendTest {
  @Test
  void onlySelectedProceduralSpritesScreenInCombinedMode() {
    for(final int shape : new int[] {4, 6, HdEffects.SHAPE_STAR}) {
      assertEquals(SCREEN, QueuedModelStandard.additiveBlend(HdEffects.resolveSpriteMode(HdEffects.Mode.MATH, shape, 0)));
      assertEquals(ADD, QueuedModelStandard.additiveBlend(HdEffects.resolveSpriteMode(HdEffects.Mode.ORIGINAL, shape, 0)));
      assertEquals(ADD, QueuedModelStandard.additiveBlend(HdEffects.resolveSpriteMode(HdEffects.Mode.SMOOTH, shape, 0)));
      final int combined = HdEffects.FOUR_WAY ? 3 : 2;
      for(int step = 0; step <= combined; step++) {
        final int resolved = HdEffects.resolveSpriteMode(HdEffects.Mode.COMPARE, shape, step);
        assertEquals(step == combined ? SCREEN : ADD, QueuedModelStandard.additiveBlend(resolved));
      }
    }
  }

  @Test
  void unmarkedSpritesAnimatedPaletteFallbackAndOtherShapesStayAdditive() {
    for(int mode = 0; mode <= 100; mode++) {
      if(mode != 4 && mode != 6 && mode != HdEffects.SHAPE_STAR) {
        assertEquals(ADD, QueuedModelStandard.additiveBlend(mode));
      }
    }
  }
}
