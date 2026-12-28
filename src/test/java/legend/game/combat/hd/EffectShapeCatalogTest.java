package legend.game.combat.hd;

import org.junit.jupiter.api.Test;

import java.nio.FloatBuffer;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EffectShapeCatalogTest {
  @Test
  void loadsBundledGatesOfHeavenProofEntries() {
    final EffectShapeCatalog.Catalog catalog = EffectShapeCatalog.defaultCatalog();
    assertTrue(catalog.entries().size() >= 4);

    final Set<EffectShapeCatalog.Kind> kinds = catalog.entries().stream()
      .map(EffectShapeCatalog.Entry::kind)
      .collect(Collectors.toSet());
    assertTrue(kinds.contains(EffectShapeCatalog.Kind.RADIAL));
    assertTrue(kinds.contains(EffectShapeCatalog.Kind.STRIPE_V));
    assertTrue(kinds.contains(EffectShapeCatalog.Kind.STRIPE_U));
    assertTrue(kinds.contains(EffectShapeCatalog.Kind.RADIAL_SPIKES));

    for(final EffectShapeCatalog.Entry entry : catalog.entries()) {
      assertEquals(EffectShapeCatalog.CURVE_STOPS, entry.curve().length);
      if(entry.hash() == null && entry.indexHash() == null) {
        assertFalse(entry.isBound());
        assertEquals(0, entry.shapeId());
      }
    }
  }

  @Test
  void looksUpByArgbAndIndexHashAndPacksGpuBuffer() {
    final String json = """
      {
        "version": 1,
        "shapes": [
          {
            "name": "syn-radial",
            "width": 32,
            "height": 32,
            "hash": "0x1122334455667788",
            "indexHash": "0xaabbccddeeff0011",
            "kind": "radial",
            "center": [0.4, 0.6],
            "maxRadius": 0.45,
            "curve": [1.0, 0.0]
          },
          {
            "name": "syn-stripe",
            "width": 32,
            "height": 64,
            "hash": "0x9988776655443322",
            "kind": "stripe_u",
            "crossFade": 0.1,
            "curve": [0.0, 0.5, 1.0, 1.0, 0.5, 0.0]
          },
          {
            "name": "syn-unbound",
            "width": 64,
            "height": 64,
            "hash": null,
            "kind": "stripe_v",
            "curve": [0.0, 1.0, 0.0]
          }
        ]
      }
      """;

    final EffectShapeCatalog.Catalog catalog = EffectShapeCatalog.parse(json);
    assertEquals(3, catalog.entries().size());
    assertEquals(2, catalog.boundEntries().size());

    final int radialId = EffectShapeCatalog.BASE_SHAPE_ID;
    final int stripeId = EffectShapeCatalog.BASE_SHAPE_ID + 1;
    assertEquals(radialId, catalog.lookupArgb(32, 32, 0x1122334455667788L));
    assertEquals(radialId, catalog.lookupIndex(32, 32, 0xaabbccddeeff0011L));
    assertEquals(stripeId, catalog.lookupArgb(32, 64, 0x9988776655443322L));

    // Wrong dimensions or zero/unknown hashes do not match
    assertEquals(0, catalog.lookupArgb(64, 64, 0x1122334455667788L));
    assertEquals(0, catalog.lookupIndex(32, 64, 0xaabbccddeeff0011L));
    assertEquals(0, catalog.lookupArgb(32, 32, 0L));
    assertEquals(0, catalog.lookupArgb(32, 32, 0xdeadbeefL));
    assertNotNull(catalog.entryForShapeId(radialId));
    assertNull(catalog.entryForShapeId(EffectShapeCatalog.BASE_SHAPE_ID + 2));

    // GPU packing preserves header, params, and resampled 8-stop curve
    final FloatBuffer gpu = FloatBuffer.allocate(EffectShapeCatalog.BUFFER_FLOATS);
    catalog.packGpuBuffer(gpu);
    assertEquals(1.0f, gpu.get(0), 1e-6f);
    assertEquals(0.4f, gpu.get(1), 1e-6f);
    assertEquals(0.6f, gpu.get(2), 1e-6f);
    assertEquals(0.45f, gpu.get(3), 1e-6f);
    assertEquals(1.0f, gpu.get(8), 1e-6f);
    assertEquals(0.0f, gpu.get(15), 1e-6f);

    final int stripeBase = EffectShapeCatalog.FLOATS_PER_ENTRY;
    assertEquals(2.0f, gpu.get(stripeBase), 1e-6f);
    assertEquals(0.1f, gpu.get(stripeBase + 4), 1e-6f);
  }

  @Test
  void rejectsInvalidCurveAndDuplicateHashes() {
    final String shortCurve = """
      {
        "version": 1,
        "shapes": [
          { "name": "bad", "width": 16, "height": 16, "hash": null, "kind": "radial", "curve": [1.0] }
        ]
      }
      """;
    assertThrows(IllegalStateException.class, () -> EffectShapeCatalog.parse(shortCurve));

    final String duplicateHash = """
      {
        "version": 1,
        "shapes": [
          { "name": "a", "width": 16, "height": 16, "hash": "0x1234", "kind": "radial", "curve": [1.0, 0.0] },
          { "name": "b", "width": 16, "height": 16, "hash": "0x1234", "kind": "radial", "curve": [0.0, 1.0] }
        ]
      }
      """;
    assertThrows(IllegalStateException.class, () -> EffectShapeCatalog.parse(duplicateHash));
  }

  @Test
  void evaluatesCurvesAndAllFourKinds() {
    final float[] ramp = { 1.0f, 0.8f, 0.6f, 0.4f, 0.2f, 0.0f, 0.0f, 0.0f };
    assertEquals(1.0f, EffectShapeCatalog.sampleCurve(ramp, 0.0f), 1e-6f);
    assertEquals(0.9f, EffectShapeCatalog.sampleCurve(ramp, 0.5f / 7.0f), 1e-6f);
    assertEquals(0.0f, EffectShapeCatalog.sampleCurve(ramp, 1.0f), 1e-6f);

    final String json = """
      {
        "version": 1,
        "shapes": [
          { "name": "r", "width": 64, "height": 64, "hash": null, "kind": "radial", "center": [0.5, 0.5], "maxRadius": 0.5, "curve": [1.0, 0.8, 0.6, 0.4, 0.2, 0.0, 0.0, 0.0] },
          { "name": "su", "width": 32, "height": 64, "hash": null, "kind": "stripe_u", "crossFade": 0.1, "curve": [0.0, 0.2, 0.6, 1.0, 1.0, 0.6, 0.2, 0.0] },
          { "name": "sv", "width": 64, "height": 64, "hash": null, "kind": "stripe_v", "crossFade": 0.0, "curve": [0.0, 0.2, 0.6, 1.0, 1.0, 0.6, 0.2, 0.0] },
          { "name": "sp", "width": 64, "height": 32, "hash": null, "kind": "radial_spikes", "center": [0.5, 0.5], "maxRadius": 0.5, "curve": [1.0, 0.5, 0.2, 0.0, 0.0, 0.0, 0.0, 0.0], "spikes": { "count": 4, "amplitude": 0.5, "sharpness": 4.0, "phaseDeg": 0.0 } }
        ]
      }
      """;
    final EffectShapeCatalog.Catalog catalog = EffectShapeCatalog.parse(json);
    final EffectShapeCatalog.Entry radial = catalog.entries().get(0);
    final EffectShapeCatalog.Entry stripeU = catalog.entries().get(1);
    final EffectShapeCatalog.Entry stripeV = catalog.entries().get(2);
    final EffectShapeCatalog.Entry spiky = catalog.entries().get(3);

    // Radial: bright center, zero at edge
    assertEquals(1.0f, EffectShapeCatalog.evaluateBrightness(radial, 0.5f, 0.5f), 1e-5f);
    assertTrue(EffectShapeCatalog.evaluateBrightness(radial, 0.5f, 0.5f) > EffectShapeCatalog.evaluateBrightness(radial, 0.7f, 0.5f));
    assertEquals(0.0f, EffectShapeCatalog.evaluateBrightness(radial, 0.0f, 0.0f), 1e-5f);

    // Stripe across U: bright center column, fades at V edges when crossFade > 0
    assertEquals(1.0f, EffectShapeCatalog.evaluateBrightness(stripeU, 0.5f, 0.5f), 1e-5f);
    assertEquals(0.0f, EffectShapeCatalog.evaluateBrightness(stripeU, 0.5f, 0.0f), 1e-5f);
    assertEquals(0.0f, EffectShapeCatalog.evaluateBrightness(stripeU, 0.0f, 0.5f), 1e-5f);

    // Stripe down V: constant across U when crossFade == 0
    assertEquals(EffectShapeCatalog.evaluateBrightness(stripeV, 0.1f, 0.5f), EffectShapeCatalog.evaluateBrightness(stripeV, 0.9f, 0.5f), 1e-6f);
    assertEquals(1.0f, EffectShapeCatalog.evaluateBrightness(stripeV, 0.5f, 0.5f), 1e-5f);
    assertEquals(0.0f, EffectShapeCatalog.evaluateBrightness(stripeV, 0.5f, 1.0f), 1e-5f);

    // Spikes: peak along +X (angle 0) is brighter than trough at 45 degrees at the same radius
    final float peak = EffectShapeCatalog.evaluateBrightness(spiky, 0.7f, 0.5f);
    final float trough = EffectShapeCatalog.evaluateBrightness(spiky, 0.5f + 0.2f * 0.70710678f, 0.5f + 0.2f * 0.70710678f);
    assertTrue(peak > trough + 0.1f);
  }

  @Test
  void blendsSpritePaletteStepsForRecolouredCopies() {
    // Blue palette: empty(0), bright blue(0x8000 | 31<<10), white(0xffff)
    final int[] blueClut = new int[16];
    blueClut[1] = 0x8000 | (31 << 10);
    blueClut[2] = 0xffff;

    // Recoloured green palette: empty(0), bright green(0x8000 | 31<<5), white(0xffff)
    final int[] greenClut = new int[16];
    greenClut[1] = 0x8000 | (31 << 5);
    greenClut[2] = 0xffff;

    assertArrayEquals(new float[] { 0.0f, 0.0f, 0.0f }, EffectShapeCatalog.samplePalette(blueClut, 0b110, 0.0f), 1e-6f);
    assertArrayEquals(new float[] { 1.0f, 1.0f, 1.0f }, EffectShapeCatalog.samplePalette(blueClut, 0b110, 1.0f), 1e-6f);

    // Midpoint between blue (lum=0.114) and white (lum=1.0) is (0.5, 0.5, 1.0)
    final float[] blueMid = EffectShapeCatalog.samplePalette(blueClut, 0b110, 0.557f);
    assertEquals(0.5f, blueMid[0], 1e-3f);
    assertEquals(0.5f, blueMid[1], 1e-3f);
    assertEquals(1.0f, blueMid[2], 1e-3f);

    // Recoloured green palette returns green tint from the same curve brightness
    final float[] greenMid = EffectShapeCatalog.samplePalette(greenClut, 0b110, 0.5f);
    assertTrue(greenMid[1] > greenMid[0] && greenMid[1] > greenMid[2]);

    // Pure-red palette normalizes maxLum so full red maps to brightness 1.0
    final int[] redClut = new int[16];
    redClut[1] = 0x8000 | 15;
    redClut[2] = 0x8000 | 31;
    // Unused bright white in slot 3 must not alter hue or brightness when only slots 1 & 2 are referenced
    redClut[3] = 0x7fff;
    final float[] redTop = EffectShapeCatalog.samplePalette(redClut, 0b0110, 1.0f);
    assertEquals(1.0f, redTop[0], 1e-5f);
    assertEquals(0.0f, redTop[1], 1e-5f);
    assertEquals(0.0f, redTop[2], 1e-5f);

    // Empty mask returns black
    assertArrayEquals(new float[] { 0.0f, 0.0f, 0.0f }, EffectShapeCatalog.samplePalette(redClut, 0, 1.0f), 1e-6f);

    // Visible black STP (0x8000) referenced in slot 1 anchors the bottom of the ramp while slot 0 (0) stays ignored
    final int[] blackAndRed = new int[16];
    blackAndRed[1] = 0x8000;
    blackAndRed[2] = 0x801f;
    final float[] half = EffectShapeCatalog.samplePalette(blackAndRed, 0b0110, 0.5f);
    assertEquals(0.5f, half[0], 1e-5f);
    assertEquals(0.0f, half[1], 1e-5f);
    assertEquals(0.0f, half[2], 1e-5f);
  }

  @Test
  void parsesExcludedPartRules() {
    final String json = """
      {
        "version": 1,
        "excludedParts": [
          { "packageId": 4236, "partIndex": 1, "reason": "face" },
          { "packageId": 4274, "partIndex": 2, "objIndex": 3, "reason": "armour" }
        ],
        "shapes": []
      }
      """;
    final EffectShapeCatalog.Catalog catalog = EffectShapeCatalog.parse(json);
    assertTrue(catalog.isPartExcluded(4236, 1, 0));
    assertTrue(catalog.isPartExcluded(4236, 1, 5));
    assertFalse(catalog.isPartExcluded(4236, 2, 0));
    assertTrue(catalog.isPartExcluded(4274, 2, 3));
    assertFalse(catalog.isPartExcluded(4274, 2, 0));
  }
}
