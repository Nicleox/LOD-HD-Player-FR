package legend.game.combat.hd;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

class HdEffectsTest {
  @Test
  void parsesModeProperty() {
    assertEquals(HdEffects.Mode.ORIGINAL, HdEffects.parseMode(null));
    assertEquals(HdEffects.Mode.ORIGINAL, HdEffects.parseMode(""));
    assertEquals(HdEffects.Mode.ORIGINAL, HdEffects.parseMode("original"));
    assertEquals(HdEffects.Mode.ORIGINAL, HdEffects.parseMode("unknown"));
    assertEquals(HdEffects.Mode.SMOOTH, HdEffects.parseMode("smooth"));
    assertEquals(HdEffects.Mode.SMOOTH, HdEffects.parseMode(" SMOOTH "));
    assertEquals(HdEffects.Mode.MATH, HdEffects.parseMode("math"));
    assertEquals(HdEffects.Mode.MATH, HdEffects.parseMode(" MATH "));
    assertEquals(HdEffects.Mode.COMPARE, HdEffects.parseMode("compare"));
    assertEquals(HdEffects.Mode.COMPARE, HdEffects.parseMode(" Compare "));
  }

  @Test
  void resolvesSpriteModesForCompare() {
    // Untouched models stay original in every mode and step
    assertEquals(0, HdEffects.resolveSpriteMode(HdEffects.Mode.ORIGINAL, 1, 0));
    assertEquals(0, HdEffects.resolveSpriteMode(HdEffects.Mode.SMOOTH, 0, 1));
    assertEquals(0, HdEffects.resolveSpriteMode(HdEffects.Mode.MATH, 0, 2));
    assertEquals(0, HdEffects.resolveSpriteMode(HdEffects.Mode.COMPARE, 0, 2));

    // Smooth forces math sprites back to smooth; math keeps both
    assertEquals(1, HdEffects.resolveSpriteMode(HdEffects.Mode.SMOOTH, 2, 0));
    assertEquals(1, HdEffects.resolveSpriteMode(HdEffects.Mode.MATH, 1, 0));
    assertEquals(2, HdEffects.resolveSpriteMode(HdEffects.Mode.MATH, 2, 0));

    // Compare maps step 0 -> original, 1 -> smooth, 2 -> math (non-star stays smooth on step 2)
    assertEquals(0, HdEffects.resolveSpriteMode(HdEffects.Mode.COMPARE, 2, 0));
    assertEquals(1, HdEffects.resolveSpriteMode(HdEffects.Mode.COMPARE, 2, 1));
    assertEquals(2, HdEffects.resolveSpriteMode(HdEffects.Mode.COMPARE, 2, 2));
    assertEquals(0, HdEffects.resolveSpriteMode(HdEffects.Mode.COMPARE, 1, 0));
    assertEquals(1, HdEffects.resolveSpriteMode(HdEffects.Mode.COMPARE, 1, 1));
    assertEquals(1, HdEffects.resolveSpriteMode(HdEffects.Mode.COMPARE, 1, 2));
  }

  @Test
  void recognizesStarByPixelHash() {
    final int[] blank = new int[HdEffects.STAR_SIZE * HdEffects.STAR_SIZE];
    assertEquals(0xb93a0c83ce3b6325L, HdEffects.hashArgbPixels(blank));
    assertFalse(HdEffects.isStarSprite(blank));

    final int[] modified = blank.clone();
    modified[512] = 0xffff_ffff;
    assertEquals(0xc5a0f0c133aad0c1L, HdEffects.hashArgbPixels(modified));
    assertNotEquals(HdEffects.hashArgbPixels(blank), HdEffects.hashArgbPixels(modified));
    assertFalse(HdEffects.isStarSprite(modified));

    final int[] wrongSize = new int[16 * 16];
    assertFalse(HdEffects.isStarSprite(wrongSize));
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
