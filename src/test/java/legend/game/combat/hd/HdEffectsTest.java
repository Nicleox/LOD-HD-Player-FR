package legend.game.combat.hd;

import legend.core.gpu.Gpu;
import legend.core.gpu.Rect4i;
import legend.game.tmd.TmdPart;
import legend.game.unpacker.FileData;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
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
  void resolvesSpriteModesForCompare() {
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
    final TmdPart part = buildTmdPart(List.of(quadPacket(0, 0, 0, 0, 3, 0, 3, 3, 0, 3)));
    assertNull(HdEffects.effectSourceOf(part));
    assertFalse(HdEffects.isEligibleEffectPart(part));
    assertNull(HdEffects.resolveTmdEffectPlan(new Gpu(), part));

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
    HdEffects.registerEffectPackagePart(part, 4274, 2, 0);
    assertEquals(new HdEffects.EffectPartSource(4274, 2, 0), HdEffects.effectSourceOf(part));
    assertFalse(HdEffects.isEligibleEffectPart(part, rules));

    HdEffects.registerEffectPackagePart(part, 4274, 5, 0);
    assertTrue(HdEffects.isEligibleEffectPart(part, rules));
  }

  @Test
  void detectsAxisAlignedAndRejectsRotatedOrNonHalfRectFaces() {
    // Axis-aligned quad, flipped quad, 90-degree rotated quad
    assertTrue(HdEffects.isAxisAlignedFace(new int[] { 0, 3, 3, 0 }, new int[] { 0, 0, 3, 3 }, 4));
    assertTrue(HdEffects.isAxisAlignedFace(new int[] { 3, 0, 0, 3 }, new int[] { 3, 3, 0, 0 }, 4));
    assertTrue(HdEffects.isAxisAlignedFace(new int[] { 3, 3, 0, 0 }, new int[] { 0, 3, 3, 0 }, 4));
    // Diamond / obliquely rotated quad
    assertFalse(HdEffects.isAxisAlignedFace(new int[] { 2, 4, 2, 0 }, new int[] { 0, 2, 4, 2 }, 4));
    // Trapezoid quad
    assertFalse(HdEffects.isAxisAlignedFace(new int[] { 1, 3, 4, 0 }, new int[] { 0, 0, 4, 4 }, 4));

    // Exact half-rectangle triangle vs arbitrary triangle
    assertTrue(HdEffects.isAxisAlignedFace(new int[] { 0, 4, 0 }, new int[] { 0, 0, 4 }, 3));
    assertFalse(HdEffects.isAxisAlignedFace(new int[] { 0, 4, 2 }, new int[] { 0, 0, 4 }, 3));
    // Single-texel & 1-texel-wide strip
    assertTrue(HdEffects.isAxisAlignedFace(new int[] { 5, 5, 5, 5 }, new int[] { 7, 7, 7, 7 }, 4));
    assertTrue(HdEffects.isAxisAlignedFace(new int[] { 5, 5, 5, 5 }, new int[] { 0, 7, 7, 0 }, 4));
  }

  @Test
  void classifiesPerFaceRectsMixedStpRotatedAndUsedClutMask() {
    final Gpu gpu = new Gpu();
    // CLUT 0 at (0, 10): 0=transparent, 1=STP red, 2=non-STP blue, 3=visible black STP, 4=unused bright white
    gpu.uploadData15(new Rect4i(0, 10, 5, 1), new int[] { 0x0000, 0x801f, 0x7c00, 0x8000, 0x7fff });
    // Rect A (0..3, 0..1) 4x2: pure STP using indices 1 and 3 (visible black STP) and 0 (transparent)
    gpu.uploadData15(new Rect4i(0, 0, 1, 1), new int[] { 0x3100 });
    gpu.uploadData15(new Rect4i(0, 1, 1, 1), new int[] { 0x1310 });
    // Rect B (4..7, 0..1) 4x2: mixed STP (index 1) + non-STP (index 2)
    gpu.uploadData15(new Rect4i(1, 0, 1, 1), new int[] { 0x2100 });
    gpu.uploadData15(new Rect4i(1, 1, 1, 1), new int[] { 0x0012 });

    final HdEffectSpriteLogger.Decoded4Bit decodedA = HdEffectSpriteLogger.readSprite4BitDecoded(gpu, 0, 0, 4, 2, 0, 0, 0, 10);
    assertTrue(decodedA.isPureStp());
    assertFalse(decodedA.isMixedStp());
    // Used mask contains indices 1 and 3 ONLY (not transparent 0, not unused 2 or 4)
    assertEquals(0b1010, decodedA.usedClutMask());

    final String catalogJson = """
      {
        "version": 1,
        "shapes": [
          {
            "name": "syn-rect-a",
            "width": 4,
            "height": 2,
            "hash": "%s",
            "kind": "radial",
            "curve": [1.0, 0.0]
          }
        ]
      }
      """.formatted(String.format("0x%016x", HdEffects.hashArgbPixels(decodedA.argb())));
    final EffectShapeCatalog.Catalog catalog = EffectShapeCatalog.parse(catalogJson);

    final int clut0 = 10 << 6;
    final int tpage0 = 0x20; // 4-bit, half blend
    final TmdPart part = buildTmdPart(List.of(
      // Rect A: valid axis-aligned pure-STP -> MATH (100)
      quadPacket(clut0, tpage0, 0, 0, 3, 0, 3, 1, 0, 1),
      // Rect B: valid axis-aligned mixed-STP -> ORIGINAL
      quadPacket(clut0, tpage0, 4, 0, 7, 0, 7, 1, 4, 1),
      // Rect C: obliquely rotated quad -> ORIGINAL
      quadPacket(clut0, tpage0, 2, 2, 4, 4, 2, 6, 0, 4)
    ));
    final HdEffects.EffectPartSource source = new HdEffects.EffectPartSource(4274, 0, 0);
    final HdEffects.TmdEffectPlan plan = HdEffects.computeTmdEffectPlan(gpu, part, source, catalog, HdEffects.Mode.MATH);

    assertTrue(plan.hasAnyEligible());
    assertEquals(3, plan.boundRects().size());
    final HdEffects.TmdRectEntry rectB = findRect(plan, 4, 0, 7, 1);
    final HdEffects.TmdRectEntry rectC = findRect(plan, 0, 2, 4, 6);
    final HdEffects.TmdRectEntry rectA = findRect(plan, 0, 0, 3, 1);
    assertNotNull(rectA);
    assertNotNull(rectB);
    assertNotNull(rectC);

    assertEquals(HdEffects.TREATMENT_MATH, rectA.treatment());
    assertEquals(EffectShapeCatalog.BASE_SHAPE_ID, rectA.shapeId());
    assertEquals(0b1010, rectA.usedClutMask());
    assertEquals("catalog_argb_match", rectA.reason());

    assertEquals(HdEffects.TREATMENT_ORIGINAL, rectB.treatment());
    assertEquals("mixed_stp", rectB.reason());

    assertEquals(HdEffects.TREATMENT_ORIGINAL, rectC.treatment());
    assertEquals("rotated_uv", rectC.reason());

    // Animated CLUT keeps the whole part original (no partial treatment)
    assertTrue(HdEffects.hasAnimatedClut(plan, (cx, cy) -> cx == 0 && cy == 10));
    final FloatBuffer packed = FloatBuffer.allocate(HdEffects.TMD_RECT_BUFFER_FLOATS);
    for(int i = 0; i < packed.capacity(); i++) {
      packed.put(i, 99.0f);
    }
    final int count = HdEffects.packTmdRectBuffer(plan, 2, packed, (cx, cy) -> cx == 0 && cy == 10);
    assertEquals(0, count);
    for(int i = 0; i < packed.capacity(); i++) {
      assertEquals(0.0f, packed.get(i), 1e-6f);
    }
  }

  @Test
  void animatedClutKeepsWholePartOriginalEvenWithStaticRectsAndOverflow() {
    final Gpu gpu = new Gpu();
    gpu.uploadData15(new Rect4i(0, 10, 2, 1), new int[] { 0x0000, 0x801f });
    gpu.uploadData15(new Rect4i(0, 11, 2, 1), new int[] { 0x0000, 0x83e0 });
    gpu.uploadData15(new Rect4i(0, 12, 2, 1), new int[] { 0x0000, 0xfc00 });
    for(int y = 0; y < 10; y++) {
      gpu.uploadData15(new Rect4i(0, y, 1, 1), new int[] { 0x1111 });
    }

    final int clutStatic = 10 << 6;
    final int clutAnimBound = 11 << 6;
    final int clutAnimOverflow = 12 << 6;
    final int tpage = 0x20;
    final HdEffects.EffectPartSource source = new HdEffects.EffectPartSource(4274, 0, 0);

    // One static-CLUT rect + one animated-CLUT rect -> whole part stays original
    final TmdPart twoClutPart = buildTmdPart(List.of(
      quadPacket(clutStatic, tpage, 0, 0, 3, 0, 3, 0, 0, 0),
      quadPacket(clutAnimBound, tpage, 0, 1, 3, 1, 3, 1, 0, 1)
    ));
    final HdEffects.TmdEffectPlan twoClutPlan = HdEffects.computeTmdEffectPlan(
      gpu, twoClutPart, source, EffectShapeCatalog.defaultCatalog(), HdEffects.Mode.MATH
    );
    assertTrue(twoClutPlan.hasAnyEligible());
    assertFalse(HdEffects.hasAnimatedClut(twoClutPlan, (cx, cy) -> cx == 0 && cy == 99));
    assertTrue(HdEffects.hasAnimatedClut(twoClutPlan, (cx, cy) -> cx == 0 && cy == 11));
    final FloatBuffer packed = FloatBuffer.allocate(HdEffects.TMD_RECT_BUFFER_FLOATS);
    assertEquals(0, HdEffects.packTmdRectBuffer(twoClutPlan, 2, packed, (cx, cy) -> cx == 0 && cy == 11));

    // Overflowed 10th rect on animated CLUT 12 still forces whole part original
    final List<byte[]> overflowPackets = new ArrayList<>();
    for(int y = 0; y < 9; y++) {
      overflowPackets.add(quadPacket(clutStatic, tpage, 0, y, 3, y, 3, y, 0, y));
    }
    overflowPackets.add(quadPacket(clutAnimOverflow, tpage, 0, 9, 3, 9, 3, 9, 0, 9));
    final TmdPart overflowPart = buildTmdPart(overflowPackets);
    final HdEffects.TmdEffectPlan overflowPlan = HdEffects.computeTmdEffectPlan(
      gpu, overflowPart, source, EffectShapeCatalog.defaultCatalog(), HdEffects.Mode.MATH
    );
    assertEquals(HdEffects.MAX_TMD_RECTS, overflowPlan.boundRects().size());
    assertTrue(HdEffects.hasAnimatedClut(overflowPlan, (cx, cy) -> cx == 0 && cy == 12));
    assertEquals(0, HdEffects.packTmdRectBuffer(overflowPlan, 2, packed, (cx, cy) -> cx == 0 && cy == 12));
    assertEquals(HdEffects.MAX_TMD_RECTS, HdEffects.packTmdRectBuffer(overflowPlan, 2, packed, (cx, cy) -> cx == 0 && cy == 99));
  }

  @Test
  void skipsOpaqueFacesAndGivesWhollyOpaquePartNoPlan() {
    final Gpu gpu = new Gpu();
    gpu.uploadData15(new Rect4i(0, 14, 2, 1), new int[] { 0x0000, 0x801f });
    gpu.uploadData15(new Rect4i(0, 0, 1, 1), new int[] { 0x1111 });
    gpu.uploadData15(new Rect4i(0, 1, 1, 1), new int[] { 0x1111 });

    final int clut = 14 << 6;
    final int tpage = 0x20;
    final HdEffects.EffectPartSource source = new HdEffects.EffectPartSource(4274, 3, 0);

    // Wholly opaque part (0x3c = textured lit quad without translucent bit) even with STP palette
    final TmdPart opaquePart = buildTmdPartWithHeaders(
      List.of(0x3c00_0001),
      List.of(quadPacket(clut, tpage, 0, 0, 3, 0, 3, 0, 0, 0))
    );
    final HdEffects.TmdEffectPlan opaquePlan = HdEffects.computeTmdEffectPlan(
      gpu, opaquePart, source, EffectShapeCatalog.defaultCatalog(), HdEffects.Mode.MATH, false
    );
    assertFalse(opaquePlan.hasAnyEligible());
    assertTrue(opaquePlan.boundRects().isEmpty());
    assertTrue(opaquePlan.allCluts().isEmpty());

    // Same part drawn with ctmdFlags translucent bit (drawTranslucent = true) qualifies
    final HdEffects.TmdEffectPlan forcedTranslucentPlan = HdEffects.computeTmdEffectPlan(
      gpu, opaquePart, source, EffectShapeCatalog.defaultCatalog(), HdEffects.Mode.MATH, true
    );
    assertTrue(forcedTranslucentPlan.hasAnyEligible());
    assertEquals(1, forcedTranslucentPlan.boundRects().size());

    // Mixed part: only the translucent face (row 1) enters the plan; opaque face (row 0) is excluded
    final TmdPart mixedPart = buildTmdPartWithHeaders(
      List.of(0x3c00_0001, 0x3e00_0001),
      List.of(
        quadPacket(clut, tpage, 0, 0, 3, 0, 3, 0, 0, 0),
        quadPacket(clut, tpage, 0, 1, 3, 1, 3, 1, 0, 1)
      )
    );
    final HdEffects.TmdEffectPlan mixedPlan = HdEffects.computeTmdEffectPlan(
      gpu, mixedPart, source, EffectShapeCatalog.defaultCatalog(), HdEffects.Mode.MATH, false
    );
    assertTrue(mixedPlan.hasAnyEligible());
    assertEquals(1, mixedPlan.boundRects().size());
    assertNull(findRect(mixedPlan, 0, 0, 3, 0));
    assertNotNull(findRect(mixedPlan, 0, 1, 3, 1));
  }

  @Test
  void formulaShadersRespectSourceTransparencyAndFadeOnlyInsideShape() throws IOException {
    final List<String[]> shaders = List.of(
      new String[] { "standard.fsh", "useSmooth = true;", "useSmooth ? 0.5 * smoothCoverage : 0.5" },
      new String[] { "battle_tmd_effect.fsh", "useEffectSmooth = true;", "useEffectSmooth ? 0.5 * smoothCoverage : 0.5" }
    );
    for(final String[] entry : shaders) {
      final String name = entry[0];
      final String smoothFlag = entry[1];
      final String halfBlendAlpha = entry[2];
      final String source = Files.readString(Path.of("gfx", "shaders", name)).replace("\r\n", "\n");

      final int helperStart = source.indexOf("float sourceFormulaCoverage(vec2 sampleUv, ivec2 iMin, ivec2 iMax)");
      assertTrue(helperStart >= 0, name + " missing sourceFormulaCoverage");
      final String helper = source.substring(helperStart, source.indexOf("\n}", helperStart) + 2);
      assertTrue(helper.contains("clamp(ivec2(floor(sampleUv)), iMin, iMax)"), name + " must check nearest source texel");
      assertTrue(helper.contains("if(texelCoverage(fetch4bit(iNearest)) <= 0.0)"), name + " must return 0 for transparent source texels");
      assertTrue(helper.contains("return w00 * c00 + w10 * c10 + w01 * c01 + w11 * c11;"), name + " must fade soft edges inside shape");

      final int formulaStart = source.indexOf(">= 100 &&");
      assertTrue(formulaStart >= 0, name + " missing data-driven formula branch");
      final int formulaEnd = source.indexOf("} else", formulaStart);
      assertTrue(formulaEnd > formulaStart, name + " missing end of data-driven formula branch");
      final String formulaBranch = source.substring(formulaStart, formulaEnd);
      assertTrue(formulaBranch.contains("float sourceCoverage = sourceFormulaCoverage(sampleUv, iMin, iMax);"), name + " formula must sample sourceFormulaCoverage");
      assertTrue(formulaBranch.contains("if(sourceCoverage <= 0.0) {\n"), name + " formula must discard transparent texels");
      assertTrue(formulaBranch.contains("isAdditive ? shapeRgb * sourceCoverage : shapeRgb"), name + " formula must fade additive soft edges");
      assertTrue(formulaBranch.contains("smoothCoverage = sourceCoverage;"), name + " formula must pass coverage to half-blend alpha");
      assertTrue(formulaBranch.contains(smoothFlag), name + " formula must enable smoothCoverage for half-blend alpha");
      assertTrue(source.contains(halfBlendAlpha), name + " half-blend alpha must multiply by smoothCoverage");
    }
  }

  @Test
  void prioritizesOriginalsAndSmoothesOverflowBeyondEightRects() {
    final Gpu gpu = new Gpu();
    gpu.uploadData15(new Rect4i(0, 20, 3, 1), new int[] { 0x0000, 0x801f, 0x001f });
    // Pure STP rows 0..9, mixed STP at row 10
    for(int y = 0; y < 10; y++) {
      gpu.uploadData15(new Rect4i(0, y, 1, 1), new int[] { 0x1111 });
    }
    gpu.uploadData15(new Rect4i(0, 10, 1, 1), new int[] { 0x2121 });

    final int clut = 20 << 6;
    final int tpage = 0x20;
    final List<byte[]> packets = List.of(
      quadPacket(clut, tpage, 0, 0, 3, 0, 3, 0, 0, 0),
      quadPacket(clut, tpage, 0, 1, 3, 1, 3, 1, 0, 1),
      quadPacket(clut, tpage, 0, 2, 3, 2, 3, 2, 0, 2),
      quadPacket(clut, tpage, 0, 3, 3, 3, 3, 3, 0, 3),
      quadPacket(clut, tpage, 0, 4, 3, 4, 3, 4, 0, 4),
      quadPacket(clut, tpage, 0, 5, 3, 5, 3, 5, 0, 5),
      quadPacket(clut, tpage, 0, 6, 3, 6, 3, 6, 0, 6),
      quadPacket(clut, tpage, 0, 7, 3, 7, 3, 7, 0, 7),
      quadPacket(clut, tpage, 0, 8, 3, 8, 3, 8, 0, 8),
      quadPacket(clut, tpage, 0, 9, 3, 9, 3, 9, 0, 9),
      quadPacket(clut, tpage, 0, 10, 3, 10, 3, 10, 0, 10)
    );
    final TmdPart part = buildTmdPart(packets);
    final HdEffects.TmdEffectPlan plan = HdEffects.computeTmdEffectPlan(
      gpu, part, new HdEffects.EffectPartSource(4274, 0, 0), EffectShapeCatalog.defaultCatalog(), HdEffects.Mode.MATH
    );

    assertEquals(HdEffects.MAX_TMD_RECTS, plan.boundRects().size());
    assertEquals(HdEffects.TREATMENT_SMOOTH, plan.overflowMode());
    final HdEffects.TmdRectEntry mixed = findRect(plan, 0, 10, 3, 10);
    assertNotNull(mixed);
    assertEquals(HdEffects.TREATMENT_ORIGINAL, mixed.treatment());
  }

  @Test
  void refreshesCachedTmdPlanWhenVramChanges() {
    final Gpu gpu = new Gpu();
    gpu.uploadData15(new Rect4i(0, 12, 3, 1), new int[] { 0x0000, 0x801f, 0x001f });
    gpu.uploadData15(new Rect4i(0, 0, 1, 1), new int[] { 0x1111 });

    final TmdPart part = buildTmdPart(List.of(quadPacket(12 << 6, 0x20, 0, 0, 3, 0, 3, 0, 0, 0)));
    HdEffects.registerEffectPackagePart(part, 4274, 1, 0);

    final HdEffects.TmdEffectPlan first = HdEffects.resolveTmdEffectPlan(gpu, part, EffectShapeCatalog.defaultCatalog(), HdEffects.Mode.MATH);
    assertNotNull(first);
    assertTrue(first.hasAnyEligible());
    assertEquals(HdEffects.TREATMENT_SMOOTH, first.boundRects().get(0).treatment());

    // Changing palette slot 1 from STP to non-STP invalidates the cache via vramGeneration()
    gpu.uploadData15(new Rect4i(1, 12, 1, 1), new int[] { 0x001f });
    final HdEffects.TmdEffectPlan second = HdEffects.resolveTmdEffectPlan(gpu, part, EffectShapeCatalog.defaultCatalog(), HdEffects.Mode.MATH);
    assertNotNull(second);
    assertFalse(second.hasAnyEligible());
  }

  @Test
  void readsFlippedRectsWithoutWrappingAndRefreshesDecodedState() {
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

    // Changing palette invalidates vramGeneration and produces distinct ARGB hash while keeping index hash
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

  private static HdEffects.TmdRectEntry findRect(final HdEffects.TmdEffectPlan plan, final int minU, final int minV, final int maxU, final int maxV) {
    for(final HdEffects.TmdRectEntry entry : plan.boundRects()) {
      if(entry.minU() == minU && entry.minV() == minV && entry.maxU() == maxU && entry.maxV() == maxV) {
        return entry;
      }
    }
    return null;
  }

  /** Builds a 0x3e (gouraud, textured, translucent, lit quad) TMD packet body (32 bytes). */
  private static byte[] quadPacket(
    final int clut, final int tpage,
    final int u0, final int v0,
    final int u1, final int v1,
    final int u2, final int v2,
    final int u3, final int v3
  ) {
    final ByteBuffer buf = ByteBuffer.allocate(32).order(ByteOrder.LITTLE_ENDIAN);
    buf.put((byte)u0).put((byte)v0).putShort((short)clut);
    buf.put((byte)u1).put((byte)v1).putShort((short)tpage);
    buf.put((byte)u2).put((byte)v2).putShort((short)0);
    buf.put((byte)u3).put((byte)v3).putShort((short)0);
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
    final int headerSize = 0x1c;
    final int primitivesBytes = quadPackets.size() * (4 + 32);
    final ByteBuffer buf = ByteBuffer.allocate(headerSize + primitivesBytes).order(ByteOrder.LITTLE_ENDIAN);
    // TmdPart header: vertsOff, nVert, normsOff, nNorm, primsOff, nPrim, scale
    buf.putInt(0, headerSize);
    buf.putInt(4, 0);
    buf.putInt(8, headerSize);
    buf.putInt(12, 0);
    buf.putInt(16, headerSize);
    buf.putInt(20, quadPackets.size());
    buf.putInt(24, 0);

    int off = headerSize;
    for(int i = 0; i < quadPackets.size(); i++) {
      final byte[] packet = quadPackets.get(i);
      buf.putInt(off, headers.get(i));
      off += 4;
      buf.position(off);
      buf.put(packet);
      off += packet.length;
    }
    final FileData data = new FileData(buf.array());
    return new TmdPart("synthetic", data, data);
  }
}
