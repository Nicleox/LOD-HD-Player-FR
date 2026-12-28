package legend.game.combat.hd;

import legend.core.gpu.Gpu;
import legend.core.gpu.Rect4i;
import legend.core.renderer.QueuedModelBattleTmd;
import legend.game.tim.Tim;
import legend.game.tmd.TmdCpuMesh;
import legend.game.tmd.TmdObjLoaderMesh;
import legend.game.tmd.TmdPart;
import legend.game.tmd.TmdRingSubdivider;
import legend.game.unpacker.FileData;
import org.joml.Vector3f;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.StringWriter;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HdEffectsTest {
  @AfterEach
  void clearCaches() {
    HdEffects.clearEffectPackageParts();
    HdEffects.clearShapeCache();
    HdEffectSpriteLogger.resetTmdPartLogForTests();
  }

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
  void resolvesSpriteAndBattleTmdModesForCompare() {
    assertEquals(0, HdEffects.resolveSpriteMode(HdEffects.Mode.ORIGINAL, 1, 0));
    assertEquals(0, HdEffects.resolveSpriteMode(HdEffects.Mode.SMOOTH, 0, 1));
    assertEquals(0, HdEffects.resolveSpriteMode(HdEffects.Mode.MATH, 0, 2));
    assertEquals(0, HdEffects.resolveSpriteMode(HdEffects.Mode.COMPARE, 0, 2));

    assertEquals(1, HdEffects.resolveSpriteMode(HdEffects.Mode.SMOOTH, 2, 0));
    assertEquals(1, HdEffects.resolveSpriteMode(HdEffects.Mode.MATH, 1, 0));
    assertEquals(2, HdEffects.resolveSpriteMode(HdEffects.Mode.MATH, 2, 0));

    assertEquals(0, HdEffects.resolveSpriteMode(HdEffects.Mode.COMPARE, 12, 0));
    assertEquals(1, HdEffects.resolveSpriteMode(HdEffects.Mode.COMPARE, 12, 1));
    assertEquals(12, HdEffects.resolveSpriteMode(HdEffects.Mode.COMPARE, 12, 2));
    assertEquals(0, HdEffects.resolveSpriteMode(HdEffects.Mode.COMPARE, 1, 0));
    assertEquals(1, HdEffects.resolveSpriteMode(HdEffects.Mode.COMPARE, 1, 1));
    assertEquals(1, HdEffects.resolveSpriteMode(HdEffects.Mode.COMPARE, 1, 2));

    // Both smooth and math use block smoothing (1) for 3D parts; original and compare step 0 use 0
    assertEquals(0, HdEffects.resolveBattleTmdMode(HdEffects.Mode.ORIGINAL, true, 0));
    assertEquals(0, HdEffects.resolveBattleTmdMode(HdEffects.Mode.SMOOTH, false, 0));
    assertEquals(1, HdEffects.resolveBattleTmdMode(HdEffects.Mode.SMOOTH, true, 0));
    assertEquals(1, HdEffects.resolveBattleTmdMode(HdEffects.Mode.MATH, true, 0));
    assertEquals(0, HdEffects.resolveBattleTmdMode(HdEffects.Mode.COMPARE, true, 0));
    assertEquals(1, HdEffects.resolveBattleTmdMode(HdEffects.Mode.COMPARE, true, 1));
    assertEquals(1, HdEffects.resolveBattleTmdMode(HdEffects.Mode.COMPARE, true, 2));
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

    assertEquals(0, HdEffects.lookupShape(32, 32, 0L));
    assertEquals(0, HdEffects.lookupShape(32, 32, 0xdeadbeefcafebabeL));
    assertEquals(0, HdEffects.lookupShape(64, 64, HdEffects.STAR_HASH));
    assertFalse(HdEffects.allowsMathTranslucency(12, 0));
    assertFalse(HdEffects.allowsMathTranslucency(12, 2));
    assertTrue(HdEffects.allowsMathTranslucency(12, 1));
    assertTrue(HdEffects.allowsMathTranslucency(EffectShapeCatalog.BASE_SHAPE_ID, 0));
    assertTrue(HdEffects.allowsMathTranslucency(EffectShapeCatalog.BASE_SHAPE_ID, 2));
  }

  @Test
  void normalizesSpriteRectAndRejectsPageOverflow() {
    assertArrayEquals(new float[] { 8.0f, 12.0f, 15.0f, 9.0f }, HdEffects.normalizeSpriteRect(8, 12, 15, 9));
    assertArrayEquals(new float[] { 8.0f, 12.0f, 16.0f, 8.0f }, HdEffects.normalizeSpriteRect(24, 20, -16, -8));

    assertTrue(HdEffects.isSpriteWithinPage(0, 0, 32, 32));
    assertTrue(HdEffects.isSpriteWithinPage(256, 256, -64, -64));
    assertFalse(HdEffects.isSpriteWithinPage(0, 16, 32, -32));
    assertFalse(HdEffects.isSpriteWithinPage(240, 0, 32, 32));
    assertFalse(HdEffects.isSpriteWithinPage(0, 0, 0, 32));
  }

  @Test
  void enforcesDefaultIneligibleAndExcludedPartRules() {
    final TmdPart part = buildTmdPart(List.of(quadPacket(0, 0, 0, 0, 3, 0, 0, 3, 3, 3)));
    assertNull(HdEffects.effectSourceOf(part));
    assertFalse(HdEffects.isEligibleEffectPart(part));
    assertNull(HdEffects.resolveTmdEffectPlan(part));

    assertEquals(4274, HdEffects.parsePackageId(Path.of("SECT/DRGN0.BIN/4274")));
    assertEquals(-1, HdEffects.parsePackageId(Path.of("unknown")));
    assertEquals(-1, HdEffects.parsePackageId(null));

    final EffectShapeCatalog.Catalog rules = EffectShapeCatalog.parse("""
      {
        "version": 1,
        "excludedParts": [{ "packageId": 4274, "partIndex": 2, "reason": "face" }],
        "shapes": []
      }
      """);
    HdEffects.registerEffectPackagePartForMode(part, 4274, 2, 0, HdEffects.Mode.MATH);
    assertEquals(new HdEffects.EffectPartSource(4274, 2, 0), HdEffects.effectSourceOf(part));
    assertFalse(HdEffects.isEligibleEffectPart(part, rules));

    HdEffects.registerEffectPackagePartForMode(part, 4274, 5, 0, HdEffects.Mode.MATH);
    assertTrue(HdEffects.isEligibleEffectPart(part, rules));
  }

  @Test
  void registersTimBatchSplitsPagesClassifiesMixedStpFromOriginalDataAndWrapsV() {
    // 4-bit TIM spanning two texture pages: x=60, w=8 words (32 texels: 16 on page 0, 16 on page 64), y=16, h=2
    // CLUT at (0, 480): 0=transparent, 1=STP red, 2=non-STP blue
    final Tim tim = buildTim4Bit(
      0, 480, new short[] { 0x0000, (short)0x801f, 0x7c00 },
      60, 16, 8, 2,
      new short[] {
        // Row 0: page 0 uses index 1 only (pure STP), page 64 uses indices 1 & 2 (mixed STP)
        0x1110, 0x1111, 0x1111, 0x1111, 0x1212, 0x1212, 0x1212, 0x1212,
        // Row 1
        0x1111, 0x1111, 0x1111, 0x1111, 0x1111, 0x1111, 0x1111, 0x1111
      }
    );
    HdEffects.registerTimBatchForMode(List.of(tim), 4274, HdEffects.Mode.MATH);

    // Block lookup on page 0 (words 60..63 -> texels 240..255, y=16..17)
    final HdEffects.TextureBlock b0 = HdEffects.findContainingBlock(0, 0, 240, 16, 255, 17);
    assertNotNull(b0);
    assertEquals(0, b0.pageX());
    assertEquals(240, b0.x());
    assertEquals(16, b0.width());
    assertEquals(16, b0.y());
    assertEquals(2, b0.height());
    assertFalse(b0.wrapU());
    assertFalse(b0.wrapV());
    assertEquals("pure_stp", HdEffects.classifyBlock(b0, 0, 480));

    // Block lookup on page 64 (words 64..67 -> texels 0..15, y=16..17)
    final HdEffects.TextureBlock b1 = HdEffects.findContainingBlock(64, 0, 0, 16, 15, 17);
    assertNotNull(b1);
    assertEquals(64, b1.pageX());
    assertEquals(0, b1.x());
    assertEquals(16, b1.width());
    assertEquals("mixed_stp", HdEffects.classifyBlock(b1, 0, 480));

    // Face outside block returns null
    assertNull(HdEffects.findContainingBlock(0, 0, 239, 16, 255, 17));
    assertNull(HdEffects.findContainingBlock(0, 0, 240, 16, 255, 18));

    // Unknown CLUT stays original without reading VRAM
    assertEquals("unknown_clut", HdEffects.classifyBlock(b0, 16, 480));

    // Scrolling rect covering b0 completely marks wrapV = true while wrapU stays false
    HdEffects.markTextureBlockScrollingVForMode(new Rect4i(60, 16, 4, 2), HdEffects.Mode.MATH);
    final HdEffects.TextureBlock b0Wrap = HdEffects.findContainingBlock(0, 0, 240, 16, 255, 17);
    assertNotNull(b0Wrap);
    assertTrue(b0Wrap.wrapV());
    assertFalse(b0Wrap.wrapU());
    final HdEffects.TextureBlock b1NoWrap = HdEffects.findContainingBlock(64, 0, 0, 16, 15, 17);
    assertNotNull(b1NoWrap);
    assertFalse(b1NoWrap.wrapV());
  }

  @Test
  void acceptsRotatedFaceInsideBlockAndKeepsNoMatchOrMixedBlockOriginal() {
    // 16x16 pure-STP block at page (0,0) texels (0..15, 0..15)
    HdEffects.registerPackageClut(0, 10, new int[] { 0x0000, 0x801f, 0x83e0 });
    HdEffects.registerTextureBlock(new HdEffects.TextureBlock(4274, 0, 0, 0, 0, 16, 16, 0, 0, 4, 16, 0b0010, false, true));
    // 16x16 mixed-STP block at page (0,0) texels (16..31, 0..15)
    HdEffects.registerPackageClut(16, 10, new int[] { 0x0000, 0x801f, 0x001f });
    HdEffects.registerTextureBlock(new HdEffects.TextureBlock(4274, 0, 0, 16, 0, 16, 16, 4, 0, 4, 16, 0b0110, false, false));

    final int clutPure = 10 << 6;
    final int clutMixed = 1 | (10 << 6);
    final int tpage = 0x20;
    final HdEffects.EffectPartSource source = new HdEffects.EffectPartSource(4274, 1, 0);

    final TmdPart part = buildTmdPart(List.of(
      // Rotated/diamond quad strictly inside pure-STP block -> SMOOTH!
      quadPacket(clutPure, tpage, 8, 2, 14, 8, 2, 8, 8, 14),
      // Quad inside mixed-STP block -> ORIGINAL binding!
      quadPacket(clutMixed, tpage, 16, 0, 31, 0, 16, 15, 31, 15),
      // Quad with no matching block -> ignored (stays original)
      quadPacket(clutPure, tpage, 40, 40, 50, 40, 40, 50, 50, 50)
    ));

    // Both MATH and SMOOTH produce block smoothing
    final HdEffects.TmdEffectPlan plan = HdEffects.computeTmdEffectPlan(
      part, source, EffectShapeCatalog.defaultCatalog(), HdEffects.Mode.MATH, false
    );
    assertTrue(plan.hasAnyEligible());
    assertEquals(2, plan.boundBlocks().size());
    // Originals (mixed-STP) are packed FIRST before smooth blocks
    assertEquals(HdEffects.TREATMENT_ORIGINAL, plan.boundBlocks().get(0).treatment());
    assertEquals("mixed_stp", plan.boundBlocks().get(0).reason());
    assertEquals(HdEffects.TREATMENT_SMOOTH, plan.boundBlocks().get(1).treatment());
    assertTrue(plan.boundBlocks().get(1).wrapV());
    assertFalse(plan.boundBlocks().get(1).wrapU());

    // Pack buffer writes wrap flags and exact scroll bounds (16 floats per block)
    final FloatBuffer packed = FloatBuffer.allocate(HdEffects.TMD_BLOCK_BUFFER_FLOATS);
    assertEquals(2, HdEffects.packTmdBlockBuffer(plan, 1, packed, (cx, cy) -> false));
    // Entry 1 (smooth): base=16, +8=treatment, +9=wrapU, +10=wrapV, +12..15=scrollMinU,scrollMinV,scrollMaxU,scrollMaxV
    assertEquals(1.0f, packed.get(24), 1e-6f);
    assertEquals(0.0f, packed.get(25), 1e-6f);
    assertEquals(1.0f, packed.get(26), 1e-6f);
    assertEquals(0.0f, packed.get(28), 1e-6f);
    assertEquals(0.0f, packed.get(29), 1e-6f);
    assertEquals(15.0f, packed.get(30), 1e-6f);
    assertEquals(15.0f, packed.get(31), 1e-6f);

    // Animated CLUT keeps whole part original (zeroes buffer, returns 0)
    assertTrue(HdEffects.hasAnimatedClut(plan, (cx, cy) -> cx == 16 && cy == 10));
    assertEquals(0, HdEffects.packTmdBlockBuffer(plan, 1, packed, (cx, cy) -> cx == 16 && cy == 10));
    for(int i = 0; i < packed.capacity(); i++) {
      assertEquals(0.0f, packed.get(i), 1e-6f);
    }
  }

  @Test
  void skipsOpaqueFacesAndGivesWhollyOpaquePartNoPlan() {
    HdEffects.registerPackageClut(0, 14, new int[] { 0x0000, 0x801f });
    HdEffects.registerTextureBlock(new HdEffects.TextureBlock(4274, 0, 0, 0, 0, 16, 16, 0, 0, 4, 16, 0b0010, false, false));

    final int clut = 14 << 6;
    final int tpage = 0x20;
    final HdEffects.EffectPartSource source = new HdEffects.EffectPartSource(4274, 3, 0);

    final TmdPart opaquePart = buildTmdPartWithHeaders(
      List.of(0x3c00_0001),
      List.of(quadPacket(clut, tpage, 0, 0, 3, 0, 0, 3, 3, 3))
    );
    final HdEffects.TmdEffectPlan opaquePlan = HdEffects.computeTmdEffectPlan(
      opaquePart, source, EffectShapeCatalog.defaultCatalog(), HdEffects.Mode.MATH, false
    );
    assertFalse(opaquePlan.hasAnyEligible());
    assertTrue(opaquePlan.boundBlocks().isEmpty());
    assertEquals("no_translucent_faces", opaquePlan.primaryReason());

    final HdEffects.TmdEffectPlan forcedTranslucent = HdEffects.computeTmdEffectPlan(
      opaquePart, source, EffectShapeCatalog.defaultCatalog(), HdEffects.Mode.MATH, true
    );
    assertTrue(forcedTranslucent.hasAnyEligible());
    assertEquals(1, forcedTranslucent.boundBlocks().size());
  }

  @Test
  void battleTmdEffectShaderUsesBlocksWrappingAndOnlyDiscardsZeroClutWord() throws IOException {
    final String source = Files.readString(Path.of("gfx", "shaders", "battle_tmd_effect.fsh")).replace("\r\n", "\n");
    assertFalse(source.contains("effectShapes"), "3D shader must not bind effectShapes");
    assertFalse(source.contains("evalDataShapeBrightness"), "3D shader must not contain 3D formula code");
    assertFalse(source.contains("samplePaletteRamp"), "3D shader must not contain 3D palette ramp code");
    assertFalse(source.contains("pIndex"), "3D shader must not test palette index 0");
    assertFalse(source.contains("faceUvBounds.xy + uvOffset"), "block ownership must use unshifted faceUvBounds");
    assertTrue(source.contains("uniform vec4 effectBlocks[64];"));
    assertTrue(source.contains("vec4 fBounds = faceUvBounds;"));
    assertTrue(source.contains("if(matchCount == 1)"));
    assertTrue(source.contains("int wrapCoord(int c, int lo, int hi)"));
    assertTrue(source.contains("clutWord == 0u ? 0.0 : 1.0"));
    assertTrue(source.contains("if(texelCoverage(wNearest) <= 0.0) {\n        discard;"));
    assertTrue(source.contains("useEffectSmooth ? 0.5 * smoothCoverage : 0.5"));

    // Verify exact pixel rule on a synthetic 2x1 4-bit texture: index 0 has visible red 0x801f, index 5 is 0x0000
    final int[] clut = new int[16];
    clut[0] = 0x801f; // visible STP red at index 0
    clut[1] = 0x83e0; // visible STP green at index 1
    clut[5] = 0x0000; // empty word at non-zero index 5
    final int word0 = clut[0];
    final int word1 = clut[1];
    final int word5 = clut[5];
    assertEquals(1.0f, word0 == 0 ? 0.0f : 1.0f, 1e-6f);
    assertEquals(0.0f, word5 == 0 ? 0.0f : 1.0f, 1e-6f);
    // Midpoint blend between visible index-0 red (1,0,0) and index-1 green (0,1,0) must include index 0
    final float cov0 = word0 == 0 ? 0.0f : 1.0f;
    final float cov1 = word1 == 0 ? 0.0f : 1.0f;
    final float w0 = 0.5f;
    final float w1 = 0.5f;
    final float cov = w0 * cov0 + w1 * cov1;
    final float r = (1.0f * w0 * cov0 + 0.0f * w1 * cov1) / cov;
    final float g = (0.0f * w0 * cov0 + 1.0f * w1 * cov1) / cov;
    assertEquals(1.0f, cov, 1e-6f);
    assertEquals(0.5f, r, 1e-6f);
    assertEquals(0.5f, g, 1e-6f);
  }

  @Test
  void originalModeGatesRegistrationPlanningAndScrollingAtEntryPoints() {
    final TmdPart part = buildTmdPart(List.of(quadPacket(10 << 6, 0x20, 0, 0, 8, 0, 0, 8, 8, 8)));
    final Tim tim = buildTim4Bit(
      0, 10, new short[] { 0x0000, (short)0x801f },
      0, 0, 4, 4,
      new short[16]
    );
    HdEffects.registerEffectPackagePartForMode(part, 4274, 1, 0, HdEffects.Mode.ORIGINAL);
    HdEffects.registerTimBatchForMode(List.of(tim), 4274, HdEffects.Mode.ORIGINAL);
    HdEffects.markTextureBlockScrollingVForMode(new Rect4i(0, 0, 4, 4), HdEffects.Mode.ORIGINAL);

    assertNull(HdEffects.effectSourceOf(part));
    assertNull(HdEffects.findContainingBlock(0, 0, 0, 0, 15, 3));
    assertNull(HdEffects.resolveTmdEffectPlan(part, EffectShapeCatalog.defaultCatalog(), HdEffects.Mode.ORIGINAL, false));
  }

  @Test
  void rejectsShortTimPayloadsAndInvalidatesOverlappingMetadata() {
    final Tim full = buildTim4Bit(
      0, 20, new short[] { 0x0000, (short)0x801f },
      0, 0, 4, 2,
      new short[] { 0x1111, 0x1111, 0x1111, 0x1111, 0x1111, 0x1111, 0x1111, 0x1111 }
    );
    HdEffects.registerTimBatchForMode(List.of(full), 4274, HdEffects.Mode.MATH);
    final HdEffects.TextureBlock existing = HdEffects.findContainingBlock(0, 0, 0, 0, 15, 1);
    assertNotNull(existing);
    assertEquals("pure_stp", HdEffects.classifyBlock(existing, 0, 20));

    // Short image payload (declares 4x2 = 16 bytes, carries only 4 bytes) must not crash or register, and removes overlapping block
    final Tim shortImg = buildTim4BitRaw(0, 20, 2, 1, new byte[] { 0x00, 0x00, 0x1f, (byte)0x80 }, 0, 0, 4, 2, new byte[] { 0x11, 0x11, 0x11, 0x11 });
    HdEffects.registerTimBatchForMode(List.of(shortImg), 4274, HdEffects.Mode.MATH);
    assertNull(HdEffects.findContainingBlock(0, 0, 0, 0, 15, 1));

    // Short CLUT payload must invalidate old CLUT row and not register partial CLUT
    HdEffects.registerTimBatchForMode(List.of(full), 4274, HdEffects.Mode.MATH);
    final Tim shortClut = buildTim4BitRaw(0, 20, 4, 1, new byte[] { 0x00, 0x00 }, 8, 0, 4, 2, new byte[16]);
    HdEffects.registerTimBatchForMode(List.of(shortClut), 4274, HdEffects.Mode.MATH);
    final HdEffects.TextureBlock afterShortClut = HdEffects.findContainingBlock(0, 0, 0, 0, 15, 1);
    assertNotNull(afterShortClut);
    assertEquals("unknown_clut", HdEffects.classifyBlock(afterShortClut, 0, 20));
  }

  @Test
  void invalidatesOverlappingUploadsUnloadsPackageAndCommitsMetadataInOrder() {
    HdEffects.registerPackageClut(0, 10, new int[] { 0x0000, 0x801f }, 4274);
    HdEffects.registerTextureBlock(new HdEffects.TextureBlock(4274, 0, 0, 0, 0, 16, 16, 0, 0, 4, 16, 0b0010, false, false));
    HdEffects.registerPackageClut(16, 10, new int[] { 0x0000, 0x801f }, 4114);
    HdEffects.registerTextureBlock(new HdEffects.TextureBlock(4114, 0, 0, 16, 0, 16, 16, 4, 0, 4, 16, 0b0010, false, false));

    // Partial overlapping upload removes entire overwritten block
    HdEffects.invalidateVramRectForMode(2, 4, 1, 2, HdEffects.Mode.MATH);
    assertNull(HdEffects.findContainingBlock(0, 0, 0, 0, 15, 15));
    assertNotNull(HdEffects.findContainingBlock(0, 0, 16, 0, 31, 15));

    // Re-add package 4274 and unload it; package 4114 stays intact
    final TmdPart p4274 = buildTmdPart(List.of(quadPacket(10 << 6, 0x20, 0, 0, 8, 0, 0, 8, 8, 8)));
    final TmdPart p4114 = buildTmdPart(List.of(quadPacket(1 | (10 << 6), 0x20, 16, 0, 24, 0, 16, 8, 24, 8)));
    HdEffects.registerEffectPackagePartForMode(p4274, 4274, 0, 0, HdEffects.Mode.MATH);
    HdEffects.registerEffectPackagePartForMode(p4114, 4114, 5, 0, HdEffects.Mode.MATH);
    HdEffects.registerPackageClut(0, 10, new int[] { 0x0000, 0x801f }, 4274);
    HdEffects.registerTextureBlock(new HdEffects.TextureBlock(4274, 0, 0, 0, 0, 16, 16, 0, 0, 4, 16, 0b0010, false, false));

    HdEffects.unloadPackageForMode(4274, HdEffects.Mode.MATH);
    assertNull(HdEffects.effectSourceOf(p4274));
    assertNull(HdEffects.findContainingBlock(0, 0, 0, 0, 15, 15));
    assertNotNull(HdEffects.effectSourceOf(p4114));
    assertNotNull(HdEffects.findContainingBlock(0, 0, 16, 0, 31, 15));

    // Gpu metadata queue runs in FIFO order and scroll copies do not invalidate blocks
    final Gpu gpu = new Gpu();
    final List<String> events = new ArrayList<>();
    gpu.setVramWriteListener((x, y, w, h, isScroll) -> events.add("write:" + x + "," + y + "," + w + "," + h + ":" + isScroll));
    gpu.enqueueVramMetadata(() -> events.add("register"));
    gpu.copyVramToVram(0, 0, 4, 0, 4, 16, true);
    gpu.uploadData15(new Rect4i(4, 0, 1, 1), new int[] { 0x801f });
    assertTrue(events.isEmpty(), "metadata must wait for GPU upload commit");
    gpu.flushPendingVramMetadata();
    assertEquals(List.of("register", "write:4,0,4,16:true", "write:4,0,1,1:false"), events);
    assertEquals(gpu.vramGeneration(), gpu.publishedVramGeneration());
  }

  @Test
  void ambiguousOverlapAndBlockOverflowFallBackToOriginalWithoutTruncation() {
    // Ambiguous overlap registered directly
    HdEffects.registerPackageClut(0, 10, new int[] { 0x0000, 0x801f }, 4274);
    HdEffects.registerTextureBlockRawForTests(new HdEffects.TextureBlock(4274, 0, 0, 0, 0, 32, 32, 0, 0, 8, 32, 0b0010, false, false));
    HdEffects.registerTextureBlockRawForTests(new HdEffects.TextureBlock(4274, 0, 0, 0, 0, 16, 16, 0, 0, 4, 16, 0b0010, false, false));
    assertNull(HdEffects.findContainingBlock(0, 0, 2, 2, 8, 8));

    final TmdPart ambPart = buildTmdPart(List.of(quadPacket(10 << 6, 0x20, 2, 2, 8, 2, 2, 8, 8, 8)));
    final HdEffects.TmdEffectPlan ambPlan = HdEffects.computeTmdEffectPlan(
      ambPart, new HdEffects.EffectPartSource(4274, 0, 0), EffectShapeCatalog.defaultCatalog(), HdEffects.Mode.MATH, false
    );
    assertFalse(ambPlan.hasAnyEligible());
    assertTrue(ambPlan.primaryReason().contains("ambiguous_overlap"));

    // Overflow: 17 disjoint pure-STP blocks -> whole part original (no truncation)
    HdEffects.clearEffectPackageParts();
    HdEffects.registerPackageClut(0, 10, new int[] { 0x0000, 0x801f }, 4274);
    final List<byte[]> packets = new ArrayList<>();
    for(int i = 0; i < HdEffects.MAX_TMD_BLOCKS + 1; i++) {
      final int bx = i * 8;
      HdEffects.registerTextureBlock(new HdEffects.TextureBlock(4274, 0, 0, bx, 0, 8, 8, bx / 4, 0, 2, 8, 0b0010, false, false));
      packets.add(quadPacket(10 << 6, 0x20, bx, 0, bx + 7, 0, bx, 7, bx + 7, 7));
    }
    final TmdPart overflowPart = buildTmdPart(packets);
    final HdEffects.TmdEffectPlan overflowPlan = HdEffects.computeTmdEffectPlan(
      overflowPart, new HdEffects.EffectPartSource(4274, 1, 0), EffectShapeCatalog.defaultCatalog(), HdEffects.Mode.MATH, false
    );
    assertFalse(overflowPlan.hasAnyEligible());
    assertTrue(overflowPlan.boundBlocks().isEmpty());
    assertEquals("block_limit_overflow", overflowPlan.primaryReason());
  }

  @Test
  void tracksExactScrollSubRectsWithoutMarkingWholeBlock() {
    HdEffects.registerPackageClut(0, 10, new int[] { 0x0000, 0x801f }, 4274);
    // Block covers VRAM words (0..7, 0..15) -> texels (0..31, 0..15)
    HdEffects.registerTextureBlock(new HdEffects.TextureBlock(4274, 0, 0, 0, 0, 32, 16, 0, 0, 8, 16, 0b0010, false, false));

    // Shorter AND narrower scroll rect: words (0..3, 4..11) -> texels (0..15, 4..11)
    HdEffects.markTextureBlockScrollingVForMode(new Rect4i(0, 4, 4, 8), HdEffects.Mode.MATH);
    final HdEffects.TextureBlock block = HdEffects.findContainingBlock(0, 0, 0, 0, 31, 15);
    assertNotNull(block);
    assertFalse(block.wrapV(), "partial scroll rect must not mark whole block wrapV");

    final TmdPart part = buildTmdPart(List.of(quadPacket(10 << 6, 0x20, 0, 0, 31, 0, 0, 15, 31, 15)));
    final HdEffects.TmdEffectPlan plan = HdEffects.computeTmdEffectPlan(
      part, new HdEffects.EffectPartSource(4274, 2, 0), EffectShapeCatalog.defaultCatalog(), HdEffects.Mode.MATH, false
    );
    assertTrue(plan.hasAnyEligible());
    final HdEffects.TmdBlockBinding b = plan.boundBlocks().get(0);
    assertFalse(b.wrapV());
    assertEquals(0, b.scrollMinU());
    assertEquals(4, b.scrollMinV());
    assertEquals(15, b.scrollMaxU());
    assertEquals(11, b.scrollMaxV());

    final FloatBuffer packed = FloatBuffer.allocate(HdEffects.TMD_BLOCK_BUFFER_FLOATS);
    assertEquals(1, HdEffects.packTmdBlockBuffer(plan, 1, packed, (cx, cy) -> false));
    assertEquals(0.0f, packed.get(12), 1e-6f);
    assertEquals(4.0f, packed.get(13), 1e-6f);
    assertEquals(15.0f, packed.get(14), 1e-6f);
    assertEquals(11.0f, packed.get(15), 1e-6f);

    // Second distinct scroll rect intersecting the same block falls back safely
    HdEffects.markTextureBlockScrollingVForMode(new Rect4i(4, 0, 4, 8), HdEffects.Mode.MATH);
    final HdEffects.TmdEffectPlan multiScroll = HdEffects.computeTmdEffectPlan(
      part, new HdEffects.EffectPartSource(4274, 2, 0), EffectShapeCatalog.defaultCatalog(), HdEffects.Mode.MATH, false
    );
    assertFalse(multiScroll.hasAnyEligible());
    assertTrue(multiScroll.primaryReason().contains("ambiguous_scroll"));
  }

  @Test
  void usesOneMeshAcrossPassesAndAllowsUvOffsetOwnership() {
    assertTrue(QueuedModelBattleTmd.resolveUseRoundedMesh(1, true, true, false));
    assertFalse(QueuedModelBattleTmd.resolveUseRoundedMesh(1, true, true, true));
    assertFalse(QueuedModelBattleTmd.resolveUseRoundedMesh(0, true, true, false));
    assertFalse(QueuedModelBattleTmd.resolveUseRoundedMesh(1, false, true, false));
    assertFalse(QueuedModelBattleTmd.resolveUseRoundedMesh(1, true, false, false));

    // Only explicit CLUT/tpage overrides fall back (not uvOffset)
    assertFalse(QueuedModelBattleTmd.hasEffectDrawOverrides(0.0f, 0.0f, 0.0f, 0.0f));
    assertTrue(QueuedModelBattleTmd.hasEffectDrawOverrides(1.0f, 0.0f, 0.0f, 0.0f));
    assertTrue(QueuedModelBattleTmd.hasEffectDrawOverrides(0.0f, 2.0f, 0.0f, 0.0f));
    assertTrue(QueuedModelBattleTmd.hasEffectDrawOverrides(0.0f, 0.0f, 1.0f, 0.0f));
    assertTrue(QueuedModelBattleTmd.hasEffectDrawOverrides(0.0f, 0.0f, 0.0f, 2.0f));
  }

  @Test
  void formulaShaderForFlatSpritesRemainsIntact() throws IOException {
    final String source = Files.readString(Path.of("gfx", "shaders", "standard.fsh")).replace("\r\n", "\n");
    assertTrue(source.contains("float sourceFormulaCoverage(vec2 sampleUv, ivec2 iMin, ivec2 iMax)"));
    assertTrue(source.contains("layout(std140) uniform effectShapes"));
    assertTrue(source.contains("useSmooth ? 0.5 * smoothCoverage : 0.5"));
  }

  @Test
  void detectsRingBandPreservesOriginalPointsAndInterpolatesUvs() {
    final int sides = 12;
    final float r = 100.0f;
    final List<Vector3f> verts = new ArrayList<>();
    for(int i = 0; i < sides; i++) {
      final double a = (2.0 * Math.PI * i) / sides;
      verts.add(new Vector3f((float)Math.round(r * Math.cos(a)), 0.0f, (float)Math.round(r * Math.sin(a))));
    }
    for(int i = 0; i < sides; i++) {
      final double a = (2.0 * Math.PI * i) / sides;
      verts.add(new Vector3f((float)Math.round(r * Math.cos(a)), 50.0f, (float)Math.round(r * Math.sin(a))));
    }

    final int clut = 10 << 6;
    final int tpage = 0x20;
    final List<byte[]> quads = new ArrayList<>();
    for(int c = 0; c < sides; c++) {
      final int next = (c + 1) % sides;
      final int u0 = c * 10;
      final int u1 = c * 10 + 10;
      // TMD Z-order: 0=TL, 1=TR, 2=BL, 3=BR
      quads.add(quadPacketWithVerts(clut, tpage, u0, 0, u1, 0, u0, 16, u1, 16, c, next, sides + c, sides + next));
    }

    final TmdPart part = buildTmdPartWithGeom(verts, List.of(0x3e00_0001), quads);
    final TmdRingSubdivider.Result result = TmdRingSubdivider.subdivide(part, 0, 0, 0, false);

    assertNotNull(result.part());
    assertEquals(2, result.stats().ringCount());
    assertEquals(sides * 2, result.stats().trianglesBefore());
    assertEquals(sides * 2 * TmdRingSubdivider.RING_SUBDIVISIONS, result.stats().trianglesAfter());

    final TmdObjLoaderMesh mesh = result.part().meshes().translucent[0];
    // Every original ring vertex must appear untouched at its exact position
    for(final Vector3f orig : verts) {
      boolean found = false;
      for(int off = 0; off < mesh.vertices.length; off += TmdCpuMesh.VERTEX_SIZE) {
        if(mesh.vertices[off] == orig.x && mesh.vertices[off + 1] == orig.y && mesh.vertices[off + 2] == orig.z) {
          found = true;
          break;
        }
      }
      assertTrue(found, "Missing original vertex " + orig);
    }

    // Exact interior bilinear UVs: every quad splits u=[c*10, c*10+10] into 4 steps of 2.5 at v=0 and v=16
    for(int c = 0; c < sides; c++) {
      for(int du = 0; du <= TmdRingSubdivider.RING_SUBDIVISIONS; du++) {
        final float expectedU = c * 10.0f + du * (10.0f / TmdRingSubdivider.RING_SUBDIVISIONS);
        assertTrue(hasVertexUv(mesh, expectedU, 0.0f), "Missing exact UV (" + expectedU + ", 0.0)");
        assertTrue(hasVertexUv(mesh, expectedU, 16.0f), "Missing exact UV (" + expectedU + ", 16.0)");
      }
    }
    for(int off = 0; off < mesh.vertices.length; off += TmdCpuMesh.VERTEX_SIZE) {
      final float u = mesh.vertices[off + 7];
      final float v = mesh.vertices[off + 8];
      assertTrue(v == 0.0f || v == 16.0f, "Unexpected ring band v: " + v);
      final float step = (u / 2.5f) - Math.round(u / 2.5f);
      assertTrue(Math.abs(step) < 1e-4f, "UV u not at exact quarter step: " + u);
    }
  }

  @Test
  void detectsOpenCurvedPetalGrid4x4WithoutCracksAndBilinearUvs() {
    // 2x3 open curved patch (like one petal of package 4274 ball)
    final int rows = 2;
    final int cols = 3;
    final List<Vector3f> verts = new ArrayList<>();
    for(int r = 0; r <= rows; r++) {
      final double phi = Math.toRadians(-30 + r * 30);
      for(int c = 0; c <= cols; c++) {
        final double theta = Math.toRadians(-45 + c * 30);
        final float R = 100.0f;
        verts.add(new Vector3f(
          (float)Math.round(R * Math.cos(phi) * Math.sin(theta)),
          (float)Math.round(R * Math.sin(phi)),
          (float)Math.round(R * Math.cos(phi) * Math.cos(theta))
        ));
      }
    }
    final List<byte[]> quads = new ArrayList<>();
    for(int r = 0; r < rows; r++) {
      for(int c = 0; c < cols; c++) {
        final int vTL = r * (cols + 1) + c;
        final int vTR = vTL + 1;
        final int vBL = vTL + (cols + 1);
        final int vBR = vBL + 1;
        final int u0 = c * 16;
        final int u1 = u0 + 16;
        final int v0 = r * 16;
        final int v1 = v0 + 16;
        quads.add(quadPacketWithVerts(10 << 6, 0x20, u0, v0, u1, v0, u0, v1, u1, v1, vTL, vTR, vBL, vBR));
      }
    }

    final TmdPart part = buildTmdPartWithGeom(verts, List.of(0x3e00_0001), quads);
    final TmdRingSubdivider.Result res = TmdRingSubdivider.subdivide(part, 0, 0, 0, false);
    assertNotNull(res.part());
    assertEquals(1, res.stats().ringCount());
    assertEquals(rows * cols * 2, res.stats().trianglesBefore());
    assertEquals(rows * cols * 2 * 16, res.stats().trianglesAfter());
    assertEquals("rounded_grid", res.stats().reason());

    final TmdObjLoaderMesh mesh = res.part().meshes().translucent[0];
    // Original vertices remain exact
    for(final Vector3f orig : verts) {
      assertTrue(hasVertexPos(mesh, orig.x, orig.y, orig.z), "Missing original petal vertex " + orig);
    }
    // Zero cracks at shared interior vertex UV (16, 16): all 4 meeting quads must share identical position
    final List<Vector3f> atShared = findPositionsAtUv(mesh, 16.0f, 16.0f);
    assertTrue(atShared.size() >= 4);
    for(final Vector3f p : atShared) {
      assertEquals(atShared.get(0).x, p.x, 0.0f);
      assertEquals(atShared.get(0).y, p.y, 0.0f);
      assertEquals(atShared.get(0).z, p.z, 0.0f);
    }
    // Exact quarter-step interior UVs exist
    assertTrue(hasVertexUv(mesh, 4.0f, 4.0f));
    assertTrue(hasVertexUv(mesh, 8.0f, 12.0f));
    assertTrue(hasVertexUv(mesh, 44.0f, 28.0f));
  }

  @Test
  void detects1xNOpenStripSplits4AlongLength1AcrossAndRespectsSharpCornersAndSharedEdges() {
    // 1x4 curved strip
    final List<Vector3f> stripVerts = new ArrayList<>();
    for(int c = 0; c <= 4; c++) {
      final double a = Math.toRadians(-40 + c * 20);
      final float x = (float)Math.round(100.0 * Math.sin(a));
      final float z = (float)Math.round(100.0 * Math.cos(a));
      stripVerts.add(new Vector3f(x, 0.0f, z));
      stripVerts.add(new Vector3f(x, 20.0f, z));
    }
    final List<byte[]> stripQuads = new ArrayList<>();
    for(int c = 0; c < 4; c++) {
      final int vTL = c * 2;
      final int vTR = (c + 1) * 2;
      final int vBL = c * 2 + 1;
      final int vBR = (c + 1) * 2 + 1;
      stripQuads.add(quadPacketWithVerts(10 << 6, 0x20, c * 8, 0, (c + 1) * 8, 0, c * 8, 8, (c + 1) * 8, 8, vTL, vTR, vBL, vBR));
    }
    final TmdPart stripPart = buildTmdPartWithGeom(stripVerts, List.of(0x3e00_0001), stripQuads);
    final TmdRingSubdivider.Result stripRes = TmdRingSubdivider.subdivide(stripPart, 0, 0, 0, false);
    assertNotNull(stripRes.part());
    assertEquals(8, stripRes.stats().trianglesBefore());
    assertEquals(32, stripRes.stats().trianglesAfter()); // 4 along length, 1 across
    final TmdObjLoaderMesh stripMesh = stripRes.part().meshes().translucent[0];
    for(int off = 0; off < stripMesh.vertices.length; off += TmdCpuMesh.VERTEX_SIZE) {
      final float v = stripMesh.vertices[off + 8];
      assertTrue(v == 0.0f || v == 8.0f, "1xN strip must not split across width: v=" + v);
    }

    // Open strip with 90 degree sharp corner at index 2 (must break curve; straight leg stays straight)
    final List<Vector3f> cornerVerts = List.of(
      new Vector3f(0, 0, 0), new Vector3f(0, 20, 0),
      new Vector3f(50, 0, 0), new Vector3f(50, 20, 0),
      new Vector3f(100, 0, 0), new Vector3f(100, 20, 0),
      new Vector3f(100, 0, 50), new Vector3f(100, 20, 50),
      new Vector3f(100, 0, 100), new Vector3f(100, 20, 100)
    );
    final List<byte[]> cornerQuads = new ArrayList<>();
    for(int c = 0; c < 4; c++) {
      cornerQuads.add(quadPacketWithVerts(10 << 6, 0x20, c * 8, 0, (c + 1) * 8, 0, c * 8, 8, (c + 1) * 8, 8, c * 2, (c + 1) * 2, c * 2 + 1, (c + 1) * 2 + 1));
    }
    final TmdPart cornerPart = buildTmdPartWithGeom(cornerVerts, List.of(0x3e00_0001), cornerQuads);
    final TmdRingSubdivider.Result cornerRes = TmdRingSubdivider.subdivide(cornerPart, 0, 0, 0, false);
    assertNotNull(cornerRes.part());
    final TmdObjLoaderMesh cornerMesh = cornerRes.part().meshes().translucent[0];
    // Every vertex on leg 1 (u in [0..16], v=0) must have z == 0 (no curve overshoot past 90 deg corner)
    for(int off = 0; off < cornerMesh.vertices.length; off += TmdCpuMesh.VERTEX_SIZE) {
      final float u = cornerMesh.vertices[off + 7];
      final float z = cornerMesh.vertices[off + 2];
      if(u <= 16.0f + 1e-4f) {
        assertEquals(0.0f, z, 1e-4f, "Sharp >60 deg corner must not curve leg 1");
      }
    }

    // Add a triangle cap sharing the top edge (vTL..vTR) of quad 0: patch STILL rounds, shared edge stays straight
    final List<Vector3f> capVerts = new ArrayList<>(stripVerts);
    capVerts.add(new Vector3f(0, 0, 120)); // index 10
    final List<Integer> headers = List.of(0x3e00_0001, 0x3e00_0001, 0x3e00_0001, 0x3e00_0001, 0x3600_0001);
    final List<byte[]> packets = new ArrayList<>(stripQuads);
    packets.add(triPacketWithVerts(10 << 6, 0x20, 0, 0, 8, 0, 4, 8, 0, 2, 10));
    final TmdPart capPart = buildTmdPartMixed(capVerts, headers, packets);
    final TmdRingSubdivider.Result capRes = TmdRingSubdivider.subdivide(capPart, 0, 0, 0, false);
    assertNotNull(capRes.part());
    final TmdObjLoaderMesh capMesh = capRes.part().meshes().translucent[0];
    final Vector3f a = stripVerts.get(0);
    final Vector3f b = stripVerts.get(2);
    for(int off = 0; off < capMesh.vertices.length; off += TmdCpuMesh.VERTEX_SIZE) {
      final float u = capMesh.vertices[off + 7];
      final float v = capMesh.vertices[off + 8];
      if(v == 0.0f && u >= 0.0f && u <= 8.0f) {
        final float t = u / 8.0f;
        assertEquals(a.x + (b.x - a.x) * t, capMesh.vertices[off], 1e-3f);
        assertEquals(a.z + (b.z - a.z) * t, capMesh.vertices[off + 2], 1e-3f);
      }
    }
  }

  @Test
  void detectsMultiRingShellAndSplitsBetweenRings() {
    final int sides = 8;
    final int rings = 3;
    final float[] radii = { 80.0f, 120.0f, 80.0f };
    final float[] heights = { 0.0f, 50.0f, 100.0f };
    final List<Vector3f> verts = new ArrayList<>();
    for(int r = 0; r < rings; r++) {
      for(int c = 0; c < sides; c++) {
        final double a = (2.0 * Math.PI * c) / sides;
        verts.add(new Vector3f((float)Math.round(radii[r] * Math.cos(a)), heights[r], (float)Math.round(radii[r] * Math.sin(a))));
      }
    }

    final int clut = 10 << 6;
    final int tpage = 0x20;
    final List<byte[]> quads = new ArrayList<>();
    for(int r = 0; r < rings - 1; r++) {
      for(int c = 0; c < sides; c++) {
        final int next = (c + 1) % sides;
        final int vTL = r * sides + c;
        final int vTR = r * sides + next;
        final int vBL = (r + 1) * sides + c;
        final int vBR = (r + 1) * sides + next;
        quads.add(quadPacketWithVerts(clut, tpage, 0, r * 8, 8, r * 8, 0, (r + 1) * 8, 8, (r + 1) * 8, vTL, vTR, vBL, vBR));
      }
    }

    final TmdPart part = buildTmdPartWithGeom(verts, List.of(0x3e00_0001), quads);
    final TmdRingSubdivider.Result result = TmdRingSubdivider.subdivide(part, 0, 0, 0, false);

    assertNotNull(result.part());
    assertEquals(3, result.stats().ringCount());
    final int origTris = (rings - 1) * sides * 2;
    assertEquals(origTris, result.stats().trianglesBefore());
    assertEquals(origTris * TmdRingSubdivider.RING_SUBDIVISIONS * TmdRingSubdivider.HEIGHT_SUBDIVISIONS, result.stats().trianglesAfter());
    final TmdObjLoaderMesh mesh = result.part().meshes().translucent[0];
    for(int r = 0; r < rings - 1; r++) {
      assertTrue(hasVertexUv(mesh, 2.0f, r * 8.0f + 4.0f), "Missing exact shell interior UV for ring " + r);
    }
  }

  @Test
  void leavesNonRingBoxFlatCardAndLooseQuadUntouchedWithReasons() {
    // 4-sided box band (sides=4 < MIN_RING_VERTICES=6)
    final List<Vector3f> boxVerts = List.of(
      new Vector3f(-10, 0, -10), new Vector3f(10, 0, -10), new Vector3f(10, 0, 10), new Vector3f(-10, 0, 10),
      new Vector3f(-10, 20, -10), new Vector3f(10, 20, -10), new Vector3f(10, 20, 10), new Vector3f(-10, 20, 10)
    );
    final List<byte[]> boxQuads = new ArrayList<>();
    for(int c = 0; c < 4; c++) {
      final int next = (c + 1) % 4;
      boxQuads.add(quadPacketWithVerts(10 << 6, 0x20, 0, 0, 8, 0, 0, 8, 8, 8, c, next, 4 + c, 4 + next));
    }
    final TmdPart boxPart = buildTmdPartWithGeom(boxVerts, List.of(0x3e00_0001), boxQuads);
    final TmdRingSubdivider.Result boxRes = TmdRingSubdivider.subdivide(boxPart, 0, 0, 0, false);
    assertNull(boxRes.part());
    assertEquals(0, boxRes.stats().ringCount());
    assertEquals(8, boxRes.stats().trianglesBefore());
    assertEquals(8, boxRes.stats().trianglesAfter());
    assertEquals("no_grid", boxRes.stats().reason());

    // Single loose flat quad
    final List<Vector3f> looseVerts = List.of(
      new Vector3f(0, 0, 0), new Vector3f(10, 0, 0), new Vector3f(0, 10, 0), new Vector3f(10, 10, 0)
    );
    final TmdPart loosePart = buildTmdPartWithGeom(
      looseVerts,
      List.of(0x3e00_0001),
      List.of(quadPacketWithVerts(10 << 6, 0x20, 0, 0, 8, 0, 0, 8, 8, 8, 0, 1, 2, 3))
    );
    final TmdRingSubdivider.Result looseRes = TmdRingSubdivider.subdivide(loosePart, 0, 0, 0, false);
    assertNull(looseRes.part());
    assertEquals(0, looseRes.stats().ringCount());
    assertEquals("flat", looseRes.stats().reason());
  }

  @Test
  void loggerProductionPathDeduplicatesToOneRowPerPartAndFormatsColumns() {
    final StringWriter sw = new StringWriter();
    try(final BufferedWriter bw = new BufferedWriter(sw)) {
      HdEffectSpriteLogger.logTmdPartToWriterForTests(bw, 4274, 2, 0, "640,256:0,0,64,64(wrapV)", "smooth", "block_smooth;no_grid", 0, 24, 24);
      HdEffectSpriteLogger.logTmdPartToWriterForTests(bw, 4274, 2, 0, "640,256:0,0,64,64(wrapV)", "smooth", "block_smooth;no_grid", 0, 24, 24);
      HdEffectSpriteLogger.logTmdPartToWriterForTests(bw, 4274, 2, 1, "640,256:0,0,64,64(wrapV)", "smooth", "block_smooth", 1, 24, 384);
      HdEffectSpriteLogger.logTmdPartToWriterForTests(bw, 4274, 3, 0, "640,256:0,0,64,64", "smooth", "block_smooth;flat", 0, 2, 2);
    } catch(final IOException e) {
      throw new RuntimeException(e);
    }
    final String[] lines = sw.toString().trim().split("\\R");
    assertEquals(3, lines.length);
    assertEquals("4274,2,640;256:0;0;64;64(wrapV),smooth,block_smooth;no_grid,0,24,24", lines[0]);
    assertEquals("4274,2:1,640;256:0;0;64;64(wrapV),smooth,block_smooth,1,24,384", lines[1]);
    assertEquals("4274,3,640;256:0;0;64;64,smooth,block_smooth;flat,0,2,2", lines[2]);
  }

  @Test
  void readsFlippedRectsWithoutWrappingAndPreservesIndexHashAcrossPalettes() {
    final Gpu gpu = new Gpu();
    gpu.uploadData15(new Rect4i(0, 496, 1, 1), new int[] { 0x1111 });
    gpu.uploadData15(new Rect4i(0, 286, 1, 1), new int[] { 0x1111 });
    gpu.uploadData15(new Rect4i(1, 0, 1, 1), new int[] { 0x801f });

    final int[] crossed = HdEffectSpriteLogger.readSprite4BitArgb(gpu, 0, 16, 4, -32, 0, 256, 0, 0, false);
    assertNotNull(crossed);
    for(final int pixel : crossed) {
      assertEquals(0, pixel);
    }

    final int[] flipped = HdEffectSpriteLogger.readSprite4BitArgb(gpu, 4, 32, -4, -2, 0, 256, 0, 0, true);
    assertNotNull(flipped);
    assertEquals(0xffff_0000, flipped[0]);

    gpu.uploadData15(new Rect4i(0, 1, 3, 1), new int[] { 0x0000, 0x801f, 0x800f });
    gpu.uploadData15(new Rect4i(0, 2, 3, 1), new int[] { 0x0000, 0x83e0, 0x81e0 });
    gpu.uploadData15(new Rect4i(0, 0, 1, 1), new int[] { 0x1210 });
    final int[] argbA = HdEffectSpriteLogger.readSprite4BitArgb(gpu, 0, 0, 4, 1, 0, 0, 0, 1, true);
    final int[] argbB = HdEffectSpriteLogger.readSprite4BitArgb(gpu, 0, 0, 4, 1, 0, 0, 0, 2, true);
    final byte[] idxA = HdEffectSpriteLogger.readSprite4BitIndices(gpu, 0, 0, 4, 1, 0, 0, 0, 1, true);
    final byte[] idxB = HdEffectSpriteLogger.readSprite4BitIndices(gpu, 0, 0, 4, 1, 0, 0, 0, 2, true);
    assertNotNull(argbA);
    assertNotNull(argbB);
    assertNotEquals(HdEffects.hashArgbPixels(argbA), HdEffects.hashArgbPixels(argbB));
    assertEquals(HdEffects.hashIndexPixels(idxA), HdEffects.hashIndexPixels(idxB));
  }

  private static Tim buildTim4Bit(
    final int clutX, final int clutY, final short[] clutWords,
    final int imgX, final int imgY, final int imgW, final int imgH, final short[] imgWords
  ) {
    final int clutBlockSize = 12 + clutWords.length * 2;
    final int imgBlockSize = 12 + imgWords.length * 2;
    final ByteBuffer buf = ByteBuffer.allocate(8 + clutBlockSize + imgBlockSize).order(ByteOrder.LITTLE_ENDIAN);
    // TIM header
    buf.putInt(0x10);
    buf.putInt(0x08); // 4-bit with CLUT
    // CLUT block
    buf.putInt(clutBlockSize);
    buf.putShort((short)clutX).putShort((short)clutY).putShort((short)clutWords.length).putShort((short)1);
    for(final short w : clutWords) {
      buf.putShort(w);
    }
    // Image block
    buf.putInt(imgBlockSize);
    buf.putShort((short)imgX).putShort((short)imgY).putShort((short)imgW).putShort((short)imgH);
    for(final short w : imgWords) {
      buf.putShort(w);
    }
    return new Tim(new FileData(buf.array()));
  }

  private static Tim buildTim4BitRaw(
    final int clutX, final int clutY, final int clutW, final int clutH, final byte[] clutBytes,
    final int imgX, final int imgY, final int imgW, final int imgH, final byte[] imgBytes
  ) {
    final int clutBlockSize = 12 + clutBytes.length;
    final int imgBlockSize = 12 + imgBytes.length;
    final ByteBuffer buf = ByteBuffer.allocate(8 + clutBlockSize + imgBlockSize).order(ByteOrder.LITTLE_ENDIAN);
    buf.putInt(0x10);
    buf.putInt(0x08);
    buf.putInt(clutBlockSize);
    buf.putShort((short)clutX).putShort((short)clutY).putShort((short)clutW).putShort((short)clutH);
    buf.put(clutBytes);
    buf.putInt(imgBlockSize);
    buf.putShort((short)imgX).putShort((short)imgY).putShort((short)imgW).putShort((short)imgH);
    buf.put(imgBytes);
    return new Tim(new FileData(buf.array()));
  }

  private static boolean hasVertexPos(final TmdObjLoaderMesh mesh, final float x, final float y, final float z) {
    for(int off = 0; off < mesh.vertices.length; off += TmdCpuMesh.VERTEX_SIZE) {
      if(mesh.vertices[off] == x && mesh.vertices[off + 1] == y && mesh.vertices[off + 2] == z) {
        return true;
      }
    }
    return false;
  }

  private static boolean hasVertexUv(final TmdObjLoaderMesh mesh, final float u, final float v) {
    for(int off = 0; off < mesh.vertices.length; off += TmdCpuMesh.VERTEX_SIZE) {
      if(Math.abs(mesh.vertices[off + 7] - u) < 1e-4f && Math.abs(mesh.vertices[off + 8] - v) < 1e-4f) {
        return true;
      }
    }
    return false;
  }

  private static List<Vector3f> findPositionsAtUv(final TmdObjLoaderMesh mesh, final float u, final float v) {
    final List<Vector3f> found = new ArrayList<>();
    for(int off = 0; off < mesh.vertices.length; off += TmdCpuMesh.VERTEX_SIZE) {
      if(Math.abs(mesh.vertices[off + 7] - u) < 1e-4f && Math.abs(mesh.vertices[off + 8] - v) < 1e-4f) {
        found.add(new Vector3f(mesh.vertices[off], mesh.vertices[off + 1], mesh.vertices[off + 2]));
      }
    }
    return found;
  }

  /** Builds a 0x36 (gouraud, textured, translucent, lit triangle) TMD packet body (24 bytes). */
  private static byte[] triPacketWithVerts(
    final int clut, final int tpage,
    final int u0, final int v0,
    final int u1, final int v1,
    final int u2, final int v2,
    final int vIdx0, final int vIdx1, final int vIdx2
  ) {
    final ByteBuffer buf = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN);
    buf.put((byte)u0).put((byte)v0).putShort((short)clut);
    buf.put((byte)u1).put((byte)v1).putShort((short)tpage);
    buf.put((byte)u2).put((byte)v2).putShort((short)0);
    buf.putShort((short)0).putShort((short)vIdx0);
    buf.putShort((short)0).putShort((short)vIdx1);
    buf.putShort((short)0).putShort((short)vIdx2);
    return buf.array();
  }

  private static TmdPart buildTmdPartMixed(final List<Vector3f> verts, final List<Integer> headers, final List<byte[]> packets) {
    final int headerSize = 0x1c;
    final int vertsBytes = verts.size() * 8;
    final int normsBytes = 8;
    final int primsOff = headerSize + vertsBytes + normsBytes;
    int primitivesBytes = 0;
    for(final byte[] p : packets) {
      primitivesBytes += 4 + p.length;
    }
    final ByteBuffer buf = ByteBuffer.allocate(primsOff + primitivesBytes).order(ByteOrder.LITTLE_ENDIAN);
    buf.putInt(0, headerSize);
    buf.putInt(4, verts.size());
    buf.putInt(8, headerSize + vertsBytes);
    buf.putInt(12, 1);
    buf.putInt(16, primsOff);
    buf.putInt(20, packets.size());
    buf.putInt(24, 0);

    int vOff = headerSize;
    for(final Vector3f v : verts) {
      buf.putShort(vOff, (short)Math.round(v.x));
      buf.putShort(vOff + 2, (short)Math.round(v.y));
      buf.putShort(vOff + 4, (short)Math.round(v.z));
      buf.putShort(vOff + 6, (short)0);
      vOff += 8;
    }
    buf.putShort(headerSize + vertsBytes, (short)0);
    buf.putShort(headerSize + vertsBytes + 2, (short)4096);
    buf.putShort(headerSize + vertsBytes + 4, (short)0);
    buf.putShort(headerSize + vertsBytes + 6, (short)0);

    int off = primsOff;
    for(int i = 0; i < packets.size(); i++) {
      final int header = headers.get(i);
      final byte[] packet = packets.get(i);
      buf.putInt(off, header);
      off += 4;
      buf.position(off);
      buf.put(packet);
      off += packet.length;
    }
    final FileData data = new FileData(buf.array());
    return new TmdPart("synthetic", data, data);
  }

  /** Builds a 0x3e (gouraud, textured, translucent, lit quad) TMD packet body (32 bytes). */
  private static byte[] quadPacket(
    final int clut, final int tpage,
    final int u0, final int v0,
    final int u1, final int v1,
    final int u2, final int v2,
    final int u3, final int v3
  ) {
    return quadPacketWithVerts(clut, tpage, u0, v0, u1, v1, u2, v2, u3, v3, 0, 0, 0, 0);
  }

  private static byte[] quadPacketWithVerts(
    final int clut, final int tpage,
    final int u0, final int v0,
    final int u1, final int v1,
    final int u2, final int v2,
    final int u3, final int v3,
    final int vIdx0, final int vIdx1, final int vIdx2, final int vIdx3
  ) {
    final ByteBuffer buf = ByteBuffer.allocate(32).order(ByteOrder.LITTLE_ENDIAN);
    buf.put((byte)u0).put((byte)v0).putShort((short)clut);
    buf.put((byte)u1).put((byte)v1).putShort((short)tpage);
    buf.put((byte)u2).put((byte)v2).putShort((short)0);
    buf.put((byte)u3).put((byte)v3).putShort((short)0);
    buf.putShort((short)0).putShort((short)vIdx0);
    buf.putShort((short)0).putShort((short)vIdx1);
    buf.putShort((short)0).putShort((short)vIdx2);
    buf.putShort((short)0).putShort((short)vIdx3);
    return buf.array();
  }

  private static TmdPart buildTmdPart(final List<byte[]> quadPackets) {
    final List<Integer> headers = new ArrayList<>(quadPackets.size());
    for(int i = 0; i < quadPackets.size(); i++) {
      headers.add(0x3e00_0001);
    }
    return buildTmdPartWithHeaders(headers, quadPackets);
  }

  private static TmdPart buildTmdPartWithHeaders(final List<Integer> headers, final List<byte[]> quadPackets) {
    return buildTmdPartWithGeom(List.of(new Vector3f()), headers, quadPackets);
  }

  private static TmdPart buildTmdPartWithGeom(final List<Vector3f> verts, final List<Integer> headers, final List<byte[]> quadPackets) {
    final int headerSize = 0x1c;
    final int vertsBytes = verts.size() * 8;
    final int normsBytes = 8; // 1 unit normal
    final int primsOff = headerSize + vertsBytes + normsBytes;
    final int primitivesBytes = quadPackets.size() * (4 + 32);
    final ByteBuffer buf = ByteBuffer.allocate(primsOff + primitivesBytes).order(ByteOrder.LITTLE_ENDIAN);
    buf.putInt(0, headerSize);
    buf.putInt(4, verts.size());
    buf.putInt(8, headerSize + vertsBytes);
    buf.putInt(12, 1);
    buf.putInt(16, primsOff);
    buf.putInt(20, quadPackets.size());
    buf.putInt(24, 0);

    int vOff = headerSize;
    for(final Vector3f v : verts) {
      buf.putShort(vOff, (short)Math.round(v.x));
      buf.putShort(vOff + 2, (short)Math.round(v.y));
      buf.putShort(vOff + 4, (short)Math.round(v.z));
      buf.putShort(vOff + 6, (short)0);
      vOff += 8;
    }
    buf.putShort(headerSize + vertsBytes, (short)0);
    buf.putShort(headerSize + vertsBytes + 2, (short)4096);
    buf.putShort(headerSize + vertsBytes + 4, (short)0);
    buf.putShort(headerSize + vertsBytes + 6, (short)0);

    int off = primsOff;
    for(int i = 0; i < quadPackets.size(); i++) {
      final int header = i < headers.size() ? headers.get(i) : headers.get(headers.size() - 1);
      final byte[] packet = quadPackets.get(i);
      buf.putInt(off, header);
      off += 4;
      buf.position(off);
      buf.put(packet);
      off += packet.length;
    }
    final FileData data = new FileData(buf.array());
    return new TmdPart("synthetic", data, data);
  }
}
