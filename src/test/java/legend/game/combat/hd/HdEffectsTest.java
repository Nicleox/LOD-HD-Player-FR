package legend.game.combat.hd;

import legend.core.gpu.Gpu;
import legend.core.gpu.Rect4i;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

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

    // Compare maps step 0 -> original, 1 -> smooth, 2 -> math shape (non-math stays smooth on step 2)
    assertEquals(0, HdEffects.resolveSpriteMode(HdEffects.Mode.COMPARE, 12, 0));
    assertEquals(1, HdEffects.resolveSpriteMode(HdEffects.Mode.COMPARE, 12, 1));
    assertEquals(12, HdEffects.resolveSpriteMode(HdEffects.Mode.COMPARE, 12, 2));
    assertEquals(0, HdEffects.resolveSpriteMode(HdEffects.Mode.COMPARE, 21, 0));
    assertEquals(1, HdEffects.resolveSpriteMode(HdEffects.Mode.COMPARE, 21, 1));
    assertEquals(21, HdEffects.resolveSpriteMode(HdEffects.Mode.COMPARE, 21, 2));
    assertEquals(0, HdEffects.resolveSpriteMode(HdEffects.Mode.COMPARE, 1, 0));
    assertEquals(1, HdEffects.resolveSpriteMode(HdEffects.Mode.COMPARE, 1, 1));
    assertEquals(1, HdEffects.resolveSpriteMode(HdEffects.Mode.COMPARE, 1, 2));

    // Smooth mode forces math shape IDs back to smooth; math mode keeps shape IDs
    assertEquals(1, HdEffects.resolveSpriteMode(HdEffects.Mode.SMOOTH, 21, 0));
    assertEquals(21, HdEffects.resolveSpriteMode(HdEffects.Mode.MATH, 21, 0));
    assertEquals(0, HdEffects.resolveSpriteMode(HdEffects.Mode.ORIGINAL, 21, 2));
  }

  @Test
  void looksUpAllConfiguredShapesAndRejectsMismatches() {
    assertEquals(4, HdEffects.lookupShape(32, 32, 0x188990c79fe8d103L));
    assertEquals(6, HdEffects.lookupShape(64, 64, 0x1a84d1af755ee7b5L));
    assertEquals(9, HdEffects.lookupShape(64, 64, 0x26381c382843ff46L));
    assertEquals(10, HdEffects.lookupShape(64, 64, 0xc331c03269bf4300L));
    assertEquals(12, HdEffects.lookupShape(32, 32, HdEffects.STAR_HASH));
    assertEquals(13, HdEffects.lookupShape(64, 64, 0x88332a1f29ec88d0L));
    assertEquals(14, HdEffects.lookupShape(64, 64, 0xad43c4f7c1bf879cL));
    assertEquals(15, HdEffects.lookupShape(24, 24, 0xbdf24708ddd23177L));
    assertEquals(16, HdEffects.lookupShape(24, 24, 0x8cd134f65374c8bcL));
    assertEquals(17, HdEffects.lookupShape(64, 64, 0xc6687374b6ac7720L));
    assertEquals(18, HdEffects.lookupShape(8, 8, 0x93093e23ebd49402L));
    assertEquals(19, HdEffects.lookupShape(64, 64, 0x20150245b1d23c9dL));
    assertEquals(21, HdEffects.lookupShape(32, 32, 0x106fe2e1002ea001L));
    assertEquals(22, HdEffects.lookupShape(32, 32, 0xbfe228172dcfdcd1L));
    assertEquals(25, HdEffects.lookupShape(32, 64, 0xfe1be2efad97c411L));
    assertEquals(26, HdEffects.lookupShape(32, 64, 0x7b7ddfbe819e9659L));

    // Zero or unknown hash falls back to smooth (0)
    assertEquals(0, HdEffects.lookupShape(32, 32, 0L));
    assertEquals(0, HdEffects.lookupShape(32, 32, 0xdeadbeefcafebabeL));

    // Right hash with wrong dimensions must not match
    assertEquals(0, HdEffects.lookupShape(64, 64, HdEffects.STAR_HASH));
    assertEquals(0, HdEffects.lookupShape(64, 32, 0xfe1be2efad97c411L));
    assertEquals(0, HdEffects.lookupShape(32, 32, 0x1a84d1af755ee7b5L));

    // Star keeps translucency 1 restriction; other shapes allow translucency 1 and 2 (and >= 0)
    assertFalse(HdEffects.allowsMathTranslucency(12, 0));
    assertFalse(HdEffects.allowsMathTranslucency(12, 2));
    assertEquals(true, HdEffects.allowsMathTranslucency(12, 1));
    assertEquals(true, HdEffects.allowsMathTranslucency(21, 1));
    assertEquals(true, HdEffects.allowsMathTranslucency(21, 2));
    assertFalse(HdEffects.allowsMathTranslucency(21, -1));
    assertFalse(HdEffects.allowsMathTranslucency(0, 1));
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

  @Test
  void requiresStpBitOnAllNonEmptyTexels() {
    final Gpu gpu = new Gpu();
    // Sprite at (0, 0), 4x1 texels: texel 0 = index 0 (empty), texel 1 = index 1 (non-empty)
    gpu.uploadData15(new Rect4i(0, 0, 1, 1), new int[] { 0x0010 });
    // CLUT row at (0, 1): entry 1 is red without 0x8000
    gpu.uploadData15(new Rect4i(0, 1, 3, 1), new int[] { 0x0000, 0x001f, 0x0000 });

    assertNull(HdEffectSpriteLogger.readSprite4BitArgb(gpu, 0, 0, 4, 1, 0, 0, 0, 1, true));
    final int[] withoutStp = HdEffectSpriteLogger.readSprite4BitArgb(gpu, 0, 0, 4, 1, 0, 0, 0, 1, false);
    assertNotNull(withoutStp);
    assertEquals(0, withoutStp[0]);
    assertEquals(0xffff_0000, withoutStp[1]);

    // Same colour with 0x8000 set passes and preserves the hash
    gpu.uploadData15(new Rect4i(1, 1, 1, 1), new int[] { 0x801f });
    final int[] withStp = HdEffectSpriteLogger.readSprite4BitArgb(gpu, 0, 0, 4, 1, 0, 0, 0, 1, true);
    assertNotNull(withStp);
    assertEquals(HdEffects.hashArgbPixels(withoutStp), HdEffects.hashArgbPixels(withStp));

    // Mixed STP and non-STP non-empty texels must fall back
    gpu.uploadData15(new Rect4i(0, 0, 1, 1), new int[] { 0x0210 });
    gpu.uploadData15(new Rect4i(2, 1, 1, 1), new int[] { 0x001f });
    assertNull(HdEffectSpriteLogger.readSprite4BitArgb(gpu, 0, 0, 4, 1, 0, 0, 0, 1, true));

    // 0x8000 (STP with black RGB) is non-empty and allowed
    gpu.uploadData15(new Rect4i(2, 1, 1, 1), new int[] { 0x8000 });
    final int[] blackStp = HdEffectSpriteLogger.readSprite4BitArgb(gpu, 0, 0, 4, 1, 0, 0, 0, 1, true);
    assertNotNull(blackStp);
    assertEquals(0xff00_0000, blackStp[2]);
  }

  @Test
  void rejectsRectsLeavingPageAndHandlesFlippedRects() {
    assertTrue(HdEffects.isSpriteWithinPage(0, 0, 32, 32));
    assertTrue(HdEffects.isSpriteWithinPage(192, 192, 64, 64));
    assertTrue(HdEffects.isSpriteWithinPage(32, 32, -32, -32));
    assertTrue(HdEffects.isSpriteWithinPage(256, 256, -64, -64));
    assertTrue(HdEffects.isSpriteWithinPage(64, 0, -64, 32));

    assertFalse(HdEffects.isSpriteWithinPage(0, 16, 32, -32));
    assertFalse(HdEffects.isSpriteWithinPage(16, 0, -32, 32));
    assertFalse(HdEffects.isSpriteWithinPage(0, 240, 32, 32));
    assertFalse(HdEffects.isSpriteWithinPage(240, 0, 32, 32));
    assertFalse(HdEffects.isSpriteWithinPage(0, 0, 0, 32));
    assertFalse(HdEffects.isSpriteWithinPage(0, 0, 32, 0));

    final Gpu gpu = new Gpu();
    gpu.uploadData15(new Rect4i(0, 496, 1, 1), new int[] { 0x1111 });
    gpu.uploadData15(new Rect4i(0, 286, 1, 1), new int[] { 0x1111 });
    gpu.uploadData15(new Rect4i(1, 0, 1, 1), new int[] { 0x801f });

    // Flipped rect leaving page top (v=16, h=-32 on page Y=256) must not wrap to row 496
    final int[] crossed = HdEffectSpriteLogger.readSprite4BitArgb(gpu, 0, 16, 4, -32, 0, 256, 0, 0, false);
    assertNotNull(crossed);
    for(final int pixel : crossed) {
      assertEquals(0, pixel);
    }

    // Normal flipped rect inside page still reads the expected texels (row 286)
    final int[] flipped = HdEffectSpriteLogger.readSprite4BitArgb(gpu, 4, 32, -4, -2, 0, 256, 0, 0, true);
    assertNotNull(flipped);
    assertEquals(0xffff_0000, flipped[0]);
  }
}
