package legend.game.combat.hd;

import legend.core.gpu.Gpu;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.Map;

public final class HdEffects {
  public enum Mode {
    ORIGINAL,
    SMOOTH,
    MATH,
    COMPARE,
  }

  private record ShapeKey(int width, int height, long hash) { }

  private record SpriteCacheKey(int u, int v, int w, int h, int vramX, int vramY, int clutX, int clutY) { }

  public static final Mode MODE = parseMode(System.getProperty("hdbattle.effects"));
  public static final int SHAPE_STAR = 12;
  public static final int STAR_SIZE = 32;
  /** FNV-1a 64-bit hash of the decoded 32x32 ARGB pixels of the sparkle star sprite. */
  public static final long STAR_HASH = 0x37950e3e3b7f627cL;

  private static final Map<ShapeKey, Integer> SHAPE_TABLE = Map.ofEntries(
    Map.entry(new ShapeKey(32, 32, 0x188990c79fe8d103L), 4),
    Map.entry(new ShapeKey(64, 64, 0x1a84d1af755ee7b5L), 6),
    Map.entry(new ShapeKey(64, 64, 0x26381c382843ff46L), 9),
    Map.entry(new ShapeKey(64, 64, 0xc331c03269bf4300L), 10),
    Map.entry(new ShapeKey(32, 32, STAR_HASH), SHAPE_STAR),
    Map.entry(new ShapeKey(64, 64, 0x88332a1f29ec88d0L), 13),
    Map.entry(new ShapeKey(64, 64, 0xad43c4f7c1bf879cL), 14),
    Map.entry(new ShapeKey(24, 24, 0xbdf24708ddd23177L), 15),
    Map.entry(new ShapeKey(24, 24, 0x8cd134f65374c8bcL), 16),
    Map.entry(new ShapeKey(64, 64, 0xc6687374b6ac7720L), 17),
    Map.entry(new ShapeKey(8, 8, 0x93093e23ebd49402L), 18),
    Map.entry(new ShapeKey(64, 64, 0x20150245b1d23c9dL), 19),
    Map.entry(new ShapeKey(32, 32, 0x106fe2e1002ea001L), 21),
    Map.entry(new ShapeKey(32, 32, 0xbfe228172dcfdcd1L), 22),
    Map.entry(new ShapeKey(32, 64, 0xfe1be2efad97c411L), 25),
    Map.entry(new ShapeKey(32, 64, 0x7b7ddfbe819e9659L), 26)
  );

  private static final Map<SpriteCacheKey, Integer> SHAPE_CACHE = new HashMap<>();
  @Nullable
  private static Gpu cachedGpu;
  private static int cachedVramGeneration = -1;

  private static volatile int compareStep;

  private HdEffects() { }

  public static Mode parseMode(@Nullable final String value) {
    if(value == null) {
      return Mode.ORIGINAL;
    }

    final String normalized = value.trim();
    if(normalized.equalsIgnoreCase("smooth")) {
      return Mode.SMOOTH;
    }
    if(normalized.equalsIgnoreCase("math")) {
      return Mode.MATH;
    }
    if(normalized.equalsIgnoreCase("compare")) {
      return Mode.COMPARE;
    }

    return Mode.ORIGINAL;
  }

  public static boolean isSmooth() {
    return MODE != Mode.ORIGINAL;
  }

  public static boolean isMath() {
    return MODE == Mode.MATH || MODE == Mode.COMPARE;
  }

  /**
   * Current compare draw step (0 = original, 1 = smooth, 2 = math). Updated once per drawn frame from
   * {@code FrameInterpolator.frameIndex()} before batches render, so it stays constant throughout drawing
   * and matches the frame just rendered until the next frame begins.
   */
  public static int compareStep() {
    return MODE == Mode.COMPARE ? compareStep : 0;
  }

  public static void setCompareStep(final int frameIndex) {
    compareStep = Math.floorMod(frameIndex, 3);
  }

  /**
   * Resolves the shader mode ({@code 0} = original, {@code 1} = smooth, {@code >= 2} = math shape) for a
   * queued sprite with base {@code spriteMode} under the given {@link Mode} and compare step.
   */
  public static int resolveSpriteMode(final Mode mode, final int spriteMode, final int step) {
    if(spriteMode == 0 || mode == Mode.ORIGINAL) {
      return 0;
    }

    if(mode == Mode.COMPARE) {
      if(step == 0) {
        return 0;
      }

      return step == 2 && spriteMode >= 2 ? spriteMode : 1;
    }

    if(mode == Mode.SMOOTH) {
      return 1;
    }

    return spriteMode;
  }

  /** FNV-1a 64-bit hash over decoded ARGB pixels in row-major order. */
  public static long hashArgbPixels(final int[] pixels) {
    long hash = 0xcbf29ce484222325L;
    for(final int argb : pixels) {
      hash ^= (argb >>> 24) & 0xff;
      hash *= 0x100000001b3L;
      hash ^= (argb >>> 16) & 0xff;
      hash *= 0x100000001b3L;
      hash ^= (argb >>> 8) & 0xff;
      hash *= 0x100000001b3L;
      hash ^= argb & 0xff;
      hash *= 0x100000001b3L;
    }
    return hash;
  }

  /** Returns the procedural shape number for {@code (width, height, hash)}, or {@code 0} for no match. */
  public static int lookupShape(final int width, final int height, final long hash) {
    if(hash == 0L || width <= 0 || height <= 0) {
      return 0;
    }

    final Integer shape = SHAPE_TABLE.get(new ShapeKey(width, height, hash));
    return shape != null ? shape : 0;
  }

  public static boolean hasShapeSize(final int width, final int height) {
    return width == height && (width == 8 || width == 24 || width == 32 || width == 64)
      || (width == 32 && height == 64);
  }

  /** Returns {@code true} when {@code (u, v, w, h)} stays inside one 256x256 4-bit texture page. */
  public static boolean isSpriteWithinPage(final int u, final int v, final int w, final int h) {
    final int absW = Math.abs(w);
    final int absH = Math.abs(h);
    if(absW <= 0 || absH <= 0) {
      return false;
    }

    final int startU = w >= 0 ? u : u + w;
    final int startV = h >= 0 ? v : v + h;
    return startU >= 0 && startU + absW <= 256 && startV >= 0 && startV + absH <= 256;
  }

  public static boolean allowsMathTranslucency(final int shape, final int translucency) {
    if(shape == 0 || translucency < 0) {
      return false;
    }

    return shape != SHAPE_STAR || translucency == 1;
  }

  /**
   * Decodes and hashes a 4-bit sprite once per {@code (rect, clut)} until {@code gpu.vramGeneration()}
   * changes. Returns the shape number or {@code 0} to fall back to smooth filtering.
   */
  public static int resolveSpriteShape(
    @Nullable final Gpu gpu,
    final int u,
    final int v,
    final int w,
    final int h,
    final int vramX,
    final int vramY,
    final int clutX,
    final int clutY
  ) {
    if(gpu == null || !isMath()) {
      return 0;
    }

    final int absW = Math.abs(w);
    final int absH = Math.abs(h);
    if(!hasShapeSize(absW, absH) || !isSpriteWithinPage(u, v, w, h)) {
      return 0;
    }

    final SpriteCacheKey key = new SpriteCacheKey(u, v, w, h, vramX, vramY, clutX, clutY);
    synchronized(SHAPE_CACHE) {
      final int gen = gpu.vramGeneration();
      if(gpu != cachedGpu || gen != cachedVramGeneration) {
        SHAPE_CACHE.clear();
        cachedGpu = gpu;
        cachedVramGeneration = gen;
      }

      final Integer cached = SHAPE_CACHE.get(key);
      if(cached != null) {
        return cached;
      }

      final int[] pixels = HdEffectSpriteLogger.readSprite4BitArgb(gpu, u, v, w, h, vramX, vramY, clutX, clutY, true);
      final int shape = pixels != null ? lookupShape(absW, absH, hashArgbPixels(pixels)) : 0;
      SHAPE_CACHE.put(key, shape);
      return shape;
    }
  }

  public static void clearShapeCache() {
    synchronized(SHAPE_CACHE) {
      SHAPE_CACHE.clear();
      cachedGpu = null;
      cachedVramGeneration = -1;
    }
  }

  public static boolean isStarSprite(final int[] pixels) {
    return pixels.length == STAR_SIZE * STAR_SIZE && lookupShape(STAR_SIZE, STAR_SIZE, hashArgbPixels(pixels)) == SHAPE_STAR;
  }

  /**
   * Normalizes a sprite rectangle {@code (u, v, w, h)} in texels so width and height are non-negative.
   * Returns {@code {minU, minV, width, height}}.
   */
  public static float[] normalizeSpriteRect(final int u, final int v, final int w, final int h) {
    final float minU = w >= 0 ? u : u + w;
    final float minV = h >= 0 ? v : v + h;
    return new float[] { minU, minV, Math.abs(w), Math.abs(h) };
  }

  /** Clamps a texel index to {@code [min, min + max(size - 1, 0)]}. */
  public static int clampTexelCoord(final int coord, final int min, final int size) {
    final int max = min + Math.max(size - 1, 0);
    return Math.max(min, Math.min(max, coord));
  }

  /**
   * Blends four RGBA texels with bilinear weights {@code (fx, fy)} where {@code (0, 0, 0, 0)} counts
   * as zero coverage. Returns {@code {r, g, b, coverage, stpWeight}}.
   */
  public static float[] blendFourTexels(
    final float[] c00,
    final float[] c10,
    final float[] c01,
    final float[] c11,
    final float fx,
    final float fy,
    final boolean additive
  ) {
    final float cov00 = isEmpty(c00) ? 0.0f : 1.0f;
    final float cov10 = isEmpty(c10) ? 0.0f : 1.0f;
    final float cov01 = isEmpty(c01) ? 0.0f : 1.0f;
    final float cov11 = isEmpty(c11) ? 0.0f : 1.0f;

    final float stp00 = c00[3] != 0.0f ? 1.0f : 0.0f;
    final float stp10 = c10[3] != 0.0f ? 1.0f : 0.0f;
    final float stp01 = c01[3] != 0.0f ? 1.0f : 0.0f;
    final float stp11 = c11[3] != 0.0f ? 1.0f : 0.0f;

    final float w00 = (1.0f - fx) * (1.0f - fy);
    final float w10 = fx * (1.0f - fy);
    final float w01 = (1.0f - fx) * fy;
    final float w11 = fx * fy;

    final float coverage = w00 * cov00 + w10 * cov10 + w01 * cov01 + w11 * cov11;
    final float stpWeight = w00 * stp00 + w10 * stp10 + w01 * stp01 + w11 * stp11;

    if(coverage <= 0.0f) {
      return new float[] { 0.0f, 0.0f, 0.0f, 0.0f, 0.0f };
    }

    final float rSum = c00[0] * (w00 * cov00) + c10[0] * (w10 * cov10) + c01[0] * (w01 * cov01) + c11[0] * (w11 * cov11);
    final float gSum = c00[1] * (w00 * cov00) + c10[1] * (w10 * cov10) + c01[1] * (w01 * cov01) + c11[1] * (w11 * cov11);
    final float bSum = c00[2] * (w00 * cov00) + c10[2] * (w10 * cov10) + c01[2] * (w01 * cov01) + c11[2] * (w11 * cov11);

    if(additive) {
      return new float[] { rSum, gSum, bSum, coverage, stpWeight };
    }

    return new float[] { rSum / coverage, gSum / coverage, bSum / coverage, coverage, stpWeight };
  }

  private static boolean isEmpty(final float[] c) {
    return c[0] == 0.0f && c[1] == 0.0f && c[2] == 0.0f && c[3] == 0.0f;
  }
}
