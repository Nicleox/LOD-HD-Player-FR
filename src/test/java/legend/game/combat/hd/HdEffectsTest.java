package legend.game.combat.hd;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

class HdEffectsTest {
  @Test
  void parsesModeProperty() {
    assertEquals(HdEffects.Mode.ORIGINAL, HdEffects.parseMode(null));
    assertEquals(HdEffects.Mode.ORIGINAL, HdEffects.parseMode(""));
    assertEquals(HdEffects.Mode.ORIGINAL, HdEffects.parseMode("original"));
    assertEquals(HdEffects.Mode.ORIGINAL, HdEffects.parseMode("unknown"));
    assertEquals(HdEffects.Mode.SMOOTH, HdEffects.parseMode("smooth"));
    assertEquals(HdEffects.Mode.SMOOTH, HdEffects.parseMode(" SMOOTH "));
  }

  @Test
  void normalizesAndClampsSpriteRect() {
    assertArrayEquals(new float[] { 8.0f, 12.0f, 15.0f, 9.0f }, HdEffects.normalizeSpriteRect(8, 12, 15, 9));
    assertArrayEquals(new float[] { 8.0f, 12.0f, 16.0f, 8.0f }, HdEffects.normalizeSpriteRect(24, 20, -16, -8));

    assertEquals(8, HdEffects.clampTexelCoord(7, 8, 15));
    assertEquals(22, HdEffects.clampTexelCoord(23, 8, 15));
    assertEquals(15, HdEffects.clampTexelCoord(15, 8, 15));
    assertEquals(8, HdEffects.clampTexelCoord(0, 8, 1));
    assertEquals(8, HdEffects.clampTexelCoord(10, 8, 1));
  }

  @Test
  void blendsFourTexelsWithEmptyTexel() {
    final float[] red = { 1.0f, 0.0f, 0.0f, 1.0f / 31.0f };
    final float[] empty = { 0.0f, 0.0f, 0.0f, 0.0f };

    // Halfway between red and empty along X, full weight on top row
    final float[] additive = HdEffects.blendFourTexels(red, empty, empty, empty, 0.5f, 0.0f, true);
    assertEquals(0.5f, additive[0], 1e-6f);
    assertEquals(0.0f, additive[1], 1e-6f);
    assertEquals(0.0f, additive[2], 1e-6f);
    assertEquals(0.5f, additive[3], 1e-6f);
    assertEquals(0.5f, additive[4], 1e-6f);

    // Non-additive weights RGB by coverage so edge stays pure red instead of darkening
    final float[] nonAdditive = HdEffects.blendFourTexels(red, empty, empty, empty, 0.5f, 0.0f, false);
    assertEquals(1.0f, nonAdditive[0], 1e-6f);
    assertEquals(0.0f, nonAdditive[1], 1e-6f);
    assertEquals(0.0f, nonAdditive[2], 1e-6f);
    assertEquals(0.5f, nonAdditive[3], 1e-6f);
    assertEquals(0.5f, nonAdditive[4], 1e-6f);

    // All empty texels produce zero coverage
    final float[] allEmpty = HdEffects.blendFourTexels(empty, empty, empty, empty, 0.5f, 0.5f, false);
    assertArrayEquals(new float[] { 0.0f, 0.0f, 0.0f, 0.0f, 0.0f }, allEmpty, 1e-6f);
  }
}
