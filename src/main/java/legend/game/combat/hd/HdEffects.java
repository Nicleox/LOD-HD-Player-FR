package legend.game.combat.hd;

import legend.core.MathHelper;
import legend.core.gpu.Gpu;
import legend.core.renderer.QueuedModelBattleTmd;
import legend.game.combat.deff.DeffPart;
import legend.game.tmd.TmdObjTable1c;
import legend.game.tmd.TmdPart;

import javax.annotation.Nullable;
import java.nio.FloatBuffer;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.BiPredicate;

public final class HdEffects {
  public enum Mode {
    ORIGINAL,
    SMOOTH,
    MATH,
    COMPARE,
  }

  private record ShapeKey(int width, int height, long hash) { }

  private record SpriteCacheKey(int u, int v, int w, int h, int vramX, int vramY, int clutX, int clutY) { }

  private record CachedSpriteShape(int shape, int usedClutMask) { }

  public record EffectPartSource(int packageId, int partIndex, int objIndex) { }

  public record TmdRectEntry(
    int tpageX,
    int tpageY,
    int clutX,
    int clutY,
    int minU,
    int minV,
    int maxU,
    int maxV,
    int treatment,
    int shapeId,
    int usedClutMask,
    String blendMode,
    String reason
  ) { }

  public record ClutCoord(int x, int y) { }

  public record TmdRectLogInfo(
    int packageId,
    int partIndex,
    int objIndex,
    int tpageX,
    int tpageY,
    int clutX,
    int clutY,
    int minU,
    int minV,
    int w,
    int h,
    long argbHash,
    long indexHash,
    long paletteHash,
    String blendMode,
    int plannedTreatment,
    int shapeId,
    String plannedReason,
    boolean inBound,
    boolean eligibleForOverflow
  ) { }

  public record TmdEffectPlan(
    List<TmdRectEntry> boundRects,
    int overflowMode,
    boolean hasAnyEligible,
    List<ClutCoord> allCluts,
    List<TmdRectLogInfo> logEntries
  ) { }

  private record TmdRectKey(int tpageX, int tpageY, int clutX, int clutY, int minU, int minV, int maxU, int maxV) { }

  private static final class TmdRectAccum {
    final TmdRectKey key;
    boolean anyNon4Bit;
    boolean anyAxisAligned;
    boolean anyRotated;
    boolean anyTranslucent;
    int blendMask;

    TmdRectAccum(final TmdRectKey key) {
      this.key = key;
    }

    String blendLabel() {
      if(!this.anyTranslucent || this.blendMask == 0) {
        return "opaque";
      }
      final StringBuilder sb = new StringBuilder();
      for(int m = 0; m < 4; m++) {
        if((this.blendMask & (1 << m)) != 0) {
          if(sb.length() > 0) {
            sb.append('|');
          }
          sb.append(switch(m) {
            case 0 -> "half";
            case 1 -> "add";
            case 2 -> "sub";
            default -> "quarter";
          });
        }
      }
      return sb.toString();
    }
  }

  public static final Mode MODE = parseMode(System.getProperty("hdbattle.effects"));
  public static final int SHAPE_STAR = 12;
  public static final int STAR_SIZE = 32;
  /** FNV-1a 64-bit hash of the decoded 32x32 ARGB pixels of the sparkle star sprite. */
  public static final long STAR_HASH = 0x37950e3e3b7f627cL;

  public static final int MAX_TMD_RECTS = 8;
  public static final int FLOATS_PER_TMD_RECT = 12;
  public static final int TMD_RECT_BUFFER_FLOATS = MAX_TMD_RECTS * FLOATS_PER_TMD_RECT;
  public static final int TREATMENT_ORIGINAL = 0;
  public static final int TREATMENT_SMOOTH = 1;
  public static final int TREATMENT_MATH = 2;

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

  private static final Map<SpriteCacheKey, CachedSpriteShape> SHAPE_CACHE = new HashMap<>();
  private static final Map<TmdPart, EffectPartSource> EFFECT_PART_SOURCES = new WeakHashMap<>();
  private static final Map<TmdPart, TmdEffectPlan> TMD_PLAN_CACHE = new WeakHashMap<>();
  private static final Map<TmdPart, TmdEffectPlan> TMD_PLAN_CACHE_TRANSLUCENT = new WeakHashMap<>();
  private static final TmdEffectPlan NO_TMD_PLAN = new TmdEffectPlan(List.of(), TREATMENT_ORIGINAL, false, List.of(), List.of());
  @Nullable
  private static Gpu cachedGpu;
  private static int cachedVramGeneration = -1;
  @Nullable
  private static Gpu cachedTmdGpu;
  private static int cachedTmdVramGeneration = -1;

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

  /**
   * Resolves the shader mode ({@code 0} = original, {@code 1} = smooth, {@code 2} = math+smooth)
   * for a queued 3D battle TMD effect under the given {@link Mode} and compare step.
   */
  public static int resolveBattleTmdMode(final Mode mode, final boolean effectTmd, final int step) {
    if(!effectTmd || mode == Mode.ORIGINAL) {
      return 0;
    }

    if(mode == Mode.COMPARE) {
      return Math.floorMod(step, 3);
    }

    if(mode == Mode.SMOOTH) {
      return 1;
    }

    return 2;
  }

  /** Extracts a trailing numeric DEFF package ID (e.g. {@code SECT/DRGN0.BIN/4274 -> 4274}), or {@code -1}. */
  public static int parsePackageId(@Nullable final Path deffPath) {
    if(deffPath == null) {
      return -1;
    }
    final Path fileName = deffPath.getFileName();
    if(fileName == null) {
      return -1;
    }
    final String name = fileName.toString().trim();
    if(name.isEmpty()) {
      return -1;
    }
    try {
      final int id = Integer.parseInt(name);
      return id >= 0 ? id : -1;
    } catch(final NumberFormatException ignored) {
      return -1;
    }
  }

  /** Positively classifies a TMD part created by a loaded DEFF/HUD package as originating from that package. */
  public static void registerEffectPackagePart(@Nullable final TmdPart part, final int packageId, final int partIndex, final int objIndex) {
    if(part == null || packageId < 0 || partIndex < 0 || objIndex < 0) {
      return;
    }
    synchronized(EFFECT_PART_SOURCES) {
      EFFECT_PART_SOURCES.put(part, new EffectPartSource(packageId, partIndex, objIndex));
    }
  }

  /** Registers every {@link TmdObjTable1c} owned by a DEFF package's {@link DeffPart.TmdType}. */
  public static void registerDeffPart(@Nullable final DeffPart deffPart, final int packageId, final int partIndex) {
    if(packageId < 0 || partIndex < 0) {
      return;
    }
    if(deffPart instanceof final DeffPart.TmdType tmdType
      && tmdType.tmd_0c != null
      && tmdType.tmd_0c.tmdPtr_00 != null
      && tmdType.tmd_0c.tmdPtr_00.tmd != null
      && tmdType.tmd_0c.tmdPtr_00.tmd.objTable != null) {
      final TmdObjTable1c[] tables = tmdType.tmd_0c.tmdPtr_00.tmd.objTable;
      for(int objIndex = 0; objIndex < tables.length; objIndex++) {
        registerEffectPackagePart(tables[objIndex], packageId, partIndex, objIndex);
      }
    }
  }

  @Nullable
  public static EffectPartSource effectSourceOf(@Nullable final TmdPart part) {
    if(part == null) {
      return null;
    }
    synchronized(EFFECT_PART_SOURCES) {
      return EFFECT_PART_SOURCES.get(part);
    }
  }

  /** Default is NOT eligible. Only parts registered from a known DEFF/HUD package and not excluded qualify. */
  public static boolean isEligibleEffectPart(@Nullable final TmdPart part) {
    return isEligibleEffectPart(part, EffectShapeCatalog.defaultCatalog());
  }

  static boolean isEligibleEffectPart(@Nullable final TmdPart part, final EffectShapeCatalog.Catalog catalog) {
    final EffectPartSource source = effectSourceOf(part);
    return source != null && !catalog.isPartExcluded(source.packageId(), source.partIndex(), source.objIndex());
  }

  public static void clearEffectPackageParts() {
    synchronized(EFFECT_PART_SOURCES) {
      EFFECT_PART_SOURCES.clear();
    }
    synchronized(TMD_PLAN_CACHE) {
      TMD_PLAN_CACHE.clear();
      TMD_PLAN_CACHE_TRANSLUCENT.clear();
      cachedTmdGpu = null;
      cachedTmdVramGeneration = -1;
    }
  }

  /** FNV-1a 64-bit hash over 4-bit palette indices in row-major order. */
  public static long hashIndexPixels(final byte[] indices) {
    long hash = 0xcbf29ce484222325L;
    for(final byte index : indices) {
      hash ^= index & 0xff;
      hash *= 0x100000001b3L;
    }
    return hash;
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

  /**
   * Returns the procedural shape number for {@code (width, height, hash)}, or {@code 0} for no match.
   * Checks the 16 built-in formulas first so they (including shape 12) can never be overridden by data.
   */
  public static int lookupShape(final int width, final int height, final long hash) {
    return lookupShape(width, height, hash, 0L);
  }

  /**
   * Returns the procedural shape number for {@code (width, height, argbHash)} or, if no ARGB hash
   * matches, {@code (width, height, indexHash)} in {@link EffectShapeCatalog} so recoloured copies
   * sharing the same 4-bit index pattern reuse the same curve automatically.
   */
  public static int lookupShape(final int width, final int height, final long hash, final long indexHash) {
    if(width <= 0 || height <= 0) {
      return 0;
    }

    if(hash != 0L) {
      final Integer builtIn = SHAPE_TABLE.get(new ShapeKey(width, height, hash));
      if(builtIn != null) {
        return builtIn;
      }

      final int dataArgb = EffectShapeCatalog.defaultCatalog().lookupArgb(width, height, hash);
      if(dataArgb != 0) {
        return dataArgb;
      }
    }

    if(indexHash != 0L) {
      return EffectShapeCatalog.defaultCatalog().lookupIndex(width, height, indexHash);
    }

    return 0;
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

  private static CachedSpriteShape resolveSpriteEntry(
    final Gpu gpu,
    final int u,
    final int v,
    final int w,
    final int h,
    final int vramX,
    final int vramY,
    final int clutX,
    final int clutY
  ) {
    final int absW = Math.abs(w);
    final int absH = Math.abs(h);
    if(absW <= 0 || absH <= 0 || !isSpriteWithinPage(u, v, w, h)) {
      return new CachedSpriteShape(0, 0);
    }

    final SpriteCacheKey key = new SpriteCacheKey(u, v, w, h, vramX, vramY, clutX, clutY);
    synchronized(SHAPE_CACHE) {
      final int gen = gpu.vramGeneration();
      if(gpu != cachedGpu || gen != cachedVramGeneration) {
        SHAPE_CACHE.clear();
        cachedGpu = gpu;
        cachedVramGeneration = gen;
      }

      final CachedSpriteShape cached = SHAPE_CACHE.get(key);
      if(cached != null) {
        return cached;
      }

      final HdEffectSpriteLogger.Decoded4Bit decoded = HdEffectSpriteLogger.readSprite4BitDecoded(gpu, u, v, w, h, vramX, vramY, clutX, clutY);
      int shape = 0;
      if(decoded.isPureStp()) {
        shape = lookupShape(absW, absH, hashArgbPixels(decoded.argb()));
        if(shape == 0 && !EffectShapeCatalog.defaultCatalog().boundEntries().isEmpty()) {
          shape = lookupShape(absW, absH, 0L, hashIndexPixels(decoded.indices()));
        }
      }
      final CachedSpriteShape result = new CachedSpriteShape(shape, decoded.usedClutMask());
      SHAPE_CACHE.put(key, result);
      return result;
    }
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

    return resolveSpriteEntry(gpu, u, v, w, h, vramX, vramY, clutX, clutY).shape();
  }

  /**
   * Returns the cached 16-bit mask of palette indices actually referenced by visible pixels in the
   * sprite rectangle, used by data-driven formulas so unused CLUT slots never alter the ramp.
   */
  public static int resolveSpriteUsedClutMask(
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

    return resolveSpriteEntry(gpu, u, v, w, h, vramX, vramY, clutX, clutY).usedClutMask();
  }

  /**
   * Attaches the cached per-face effect plan to {@code model} only when {@code objTable} positively
   * originated from a non-excluded DEFF/HUD package and has at least one eligible pure-STP face.
   * With {@link Mode#ORIGINAL}, leaves {@code model} untouched (and logs eligible rects when
   * {@code -Dhdbattle.effects.log} is enabled).
   */
  public static void applyTmdEffect(final QueuedModelBattleTmd model, @Nullable final Gpu gpu, @Nullable final TmdPart objTable) {
    if(gpu == null || objTable == null) {
      return;
    }
    final EffectPartSource source = effectSourceOf(objTable);
    if(source == null) {
      return;
    }
    final TmdEffectPlan plan = resolveTmdEffectPlan(gpu, objTable, EffectShapeCatalog.defaultCatalog(), MODE, model.isTranslucent());
    if(plan == null) {
      return;
    }
    if(MODE == Mode.ORIGINAL) {
      if(HdEffectSpriteLogger.ENABLED) {
        logTmdDraw(gpu, plan, MODE, 0, false, false, false, false);
      }
      return;
    }
    if(plan.hasAnyEligible()) {
      model.effectTmdPlan(plan);
    } else if(HdEffectSpriteLogger.ENABLED && !plan.logEntries().isEmpty()) {
      logTmdDraw(gpu, plan, MODE, 0, false, false, false, false);
    }
  }

  /**
   * Computes and caches the per-face rectangle treatment plan for an eligible 3D effect part.
   * Refreshes automatically whenever {@code gpu.vramGeneration()} changes.
   */
  @Nullable
  public static TmdEffectPlan resolveTmdEffectPlan(@Nullable final Gpu gpu, @Nullable final TmdPart objTable) {
    return resolveTmdEffectPlan(gpu, objTable, EffectShapeCatalog.defaultCatalog(), MODE, false);
  }

  static TmdEffectPlan resolveTmdEffectPlan(
    @Nullable final Gpu gpu,
    @Nullable final TmdPart objTable,
    final EffectShapeCatalog.Catalog catalog,
    final Mode mode
  ) {
    return resolveTmdEffectPlan(gpu, objTable, catalog, mode, false);
  }

  static TmdEffectPlan resolveTmdEffectPlan(
    @Nullable final Gpu gpu,
    @Nullable final TmdPart objTable,
    final EffectShapeCatalog.Catalog catalog,
    final Mode mode,
    final boolean drawTranslucent
  ) {
    if(gpu == null || objTable == null) {
      return null;
    }
    final EffectPartSource source = effectSourceOf(objTable);
    if(source == null) {
      return null;
    }

    synchronized(TMD_PLAN_CACHE) {
      final int gen = gpu.vramGeneration();
      if(gpu != cachedTmdGpu || gen != cachedTmdVramGeneration) {
        TMD_PLAN_CACHE.clear();
        TMD_PLAN_CACHE_TRANSLUCENT.clear();
        cachedTmdGpu = gpu;
        cachedTmdVramGeneration = gen;
      }

      final Map<TmdPart, TmdEffectPlan> cache = drawTranslucent ? TMD_PLAN_CACHE_TRANSLUCENT : TMD_PLAN_CACHE;
      final TmdEffectPlan cached = cache.get(objTable);
      if(cached != null) {
        return cached;
      }

      final TmdEffectPlan resolved = computeTmdEffectPlan(gpu, objTable, source, catalog, mode, drawTranslucent);
      final TmdEffectPlan stored = resolved != null ? resolved : NO_TMD_PLAN;
      cache.put(objTable, stored);
      return stored;
    }
  }

  /**
   * Returns {@code true} when a face's UVs form an axis-aligned rectangle (for quads; flips and
   * 90-degree turns allowed) or exact half of such a rectangle (for triangles), inside {@code [0, 255]}.
   */
  static boolean isAxisAlignedFace(final int[] u, final int[] v, final int vertexCount) {
    if(vertexCount != 3 && vertexCount != 4) {
      return false;
    }
    int minU = u[0];
    int maxU = u[0];
    int minV = v[0];
    int maxV = v[0];
    for(int i = 1; i < vertexCount; i++) {
      if(u[i] < minU) {
        minU = u[i];
      }
      if(u[i] > maxU) {
        maxU = u[i];
      }
      if(v[i] < minV) {
        minV = v[i];
      }
      if(v[i] > maxV) {
        maxV = v[i];
      }
    }
    if(minU < 0 || minV < 0 || maxU > 255 || maxV > 255) {
      return false;
    }

    int mask = 0;
    for(int i = 0; i < vertexCount; i++) {
      final boolean onU = u[i] == minU || u[i] == maxU;
      final boolean onV = v[i] == minV || v[i] == maxV;
      if(!onU || !onV) {
        return false;
      }
      final int ux = maxU > minU && u[i] == maxU ? 1 : 0;
      final int vy = maxV > minV && v[i] == maxV ? 2 : 0;
      mask |= 1 << (ux | vy);
    }

    final boolean spanU = maxU > minU;
    final boolean spanV = maxV > minV;
    if(spanU && spanV) {
      if(vertexCount == 4) {
        return mask == 15;
      }
      return mask == 7 || mask == 11 || mask == 13 || mask == 14;
    }
    if(spanU) {
      return mask == 3;
    }
    if(spanV) {
      return mask == 5;
    }
    return mask == 1;
  }

  static TmdEffectPlan computeTmdEffectPlan(
    final Gpu gpu,
    final TmdPart objTable,
    final EffectPartSource source,
    final EffectShapeCatalog.Catalog catalog,
    final Mode mode
  ) {
    return computeTmdEffectPlan(gpu, objTable, source, catalog, mode, false);
  }

  static TmdEffectPlan computeTmdEffectPlan(
    final Gpu gpu,
    final TmdPart objTable,
    final EffectPartSource source,
    final EffectShapeCatalog.Catalog catalog,
    final Mode mode,
    final boolean drawTranslucent
  ) {
    final Map<TmdRectKey, TmdRectAccum> groups = new LinkedHashMap<>();
    final Set<ClutCoord> allCluts = new LinkedHashSet<>();
    final int[] us = new int[4];
    final int[] vs = new int[4];

    for(final TmdObjTable1c.Primitive primitive : objTable.primitives_10) {
      final int primitiveId = (primitive.header() & 0xff04_0000) >>> 24;
      final boolean quad = (primitiveId & 0b1000) != 0;
      final boolean textured = (primitiveId & 0b100) != 0;
      final boolean translucent = (primitiveId & 0b10) != 0;
      if(!textured || (!translucent && !drawTranslucent)) {
        continue;
      }

      final int vertexCount = quad ? 4 : 3;
      for(final byte[] data : primitive.data()) {
        final int clut = (int)MathHelper.get(data, 2, Short.BYTES);
        final int tpage = (int)MathHelper.get(data, 6, Short.BYTES);
        final int bpp = (tpage >>> 7) & 0b11;
        final int blend = (tpage >>> 5) & 0b11;
        final int tpageX = (tpage & 0xf) * 64;
        final int tpageY = (tpage & 0x10) != 0 ? 256 : 0;
        final int clutX = (clut & 0x3f) * 16;
        final int clutY = clut >>> 6;
        allCluts.add(new ClutCoord(clutX, clutY));

        int minU = Integer.MAX_VALUE;
        int maxU = Integer.MIN_VALUE;
        int minV = Integer.MAX_VALUE;
        int maxV = Integer.MIN_VALUE;
        for(int k = 0; k < vertexCount; k++) {
          final int u = data[k * 4] & 0xff;
          final int v = data[k * 4 + 1] & 0xff;
          us[k] = u;
          vs[k] = v;
          if(u < minU) {
            minU = u;
          }
          if(u > maxU) {
            maxU = u;
          }
          if(v < minV) {
            minV = v;
          }
          if(v > maxV) {
            maxV = v;
          }
        }

        final TmdRectKey key = new TmdRectKey(tpageX, tpageY, clutX, clutY, minU, minV, maxU, maxV);
        final TmdRectAccum accum = groups.computeIfAbsent(key, TmdRectAccum::new);
        if(bpp != 0) {
          accum.anyNon4Bit = true;
        }
        if(translucent || drawTranslucent) {
          accum.anyTranslucent = true;
          accum.blendMask |= 1 << blend;
        }
        if(isAxisAlignedFace(us, vs, vertexCount)) {
          accum.anyAxisAligned = true;
        } else {
          accum.anyRotated = true;
        }
      }
    }

    if(groups.isEmpty()) {
      return NO_TMD_PLAN;
    }

    final boolean excluded = catalog.isPartExcluded(source.packageId(), source.partIndex(), source.objIndex());
    final List<TmdRectEntry> originals = new ArrayList<>();
    final List<TmdRectEntry> maths = new ArrayList<>();
    final List<TmdRectEntry> smooths = new ArrayList<>();
    final List<TmdRectLogInfo> pendingLogs = HdEffectSpriteLogger.ENABLED ? new ArrayList<>(groups.size()) : List.of();

    for(final TmdRectAccum accum : groups.values()) {
      final TmdRectKey k = accum.key;
      final int w = k.maxU() - k.minU() + 1;
      final int h = k.maxV() - k.minV() + 1;
      final String blendLabel = accum.blendLabel();

      int treatment = TREATMENT_ORIGINAL;
      int shapeId = 0;
      int usedClutMask = 0;
      long argbHash = 0L;
      long indexHash = 0L;
      long paletteHash = 0L;
      boolean eligibleForOverflow = false;
      final String reason;

      if(accum.anyNon4Bit) {
        reason = "non_4bit";
      } else if(!isSpriteWithinPage(k.minU(), k.minV(), w, h)) {
        reason = "out_of_page";
      } else {
        final HdEffectSpriteLogger.Decoded4Bit decoded = HdEffectSpriteLogger.readSprite4BitDecoded(
          gpu, k.minU(), k.minV(), w, h, k.tpageX(), k.tpageY(), k.clutX(), k.clutY()
        );
        usedClutMask = decoded.usedClutMask();
        argbHash = hashArgbPixels(decoded.argb());
        indexHash = hashIndexPixels(decoded.indices());
        if(HdEffectSpriteLogger.ENABLED) {
          paletteHash = HdEffectSpriteLogger.hashPalette15(gpu, k.clutX(), k.clutY());
        }

        if(excluded) {
          reason = "excluded_part";
        } else if(!accum.anyAxisAligned || accum.anyRotated) {
          reason = "rotated_uv";
        } else if(decoded.isMixedStp()) {
          reason = "mixed_stp";
        } else if(!decoded.hasStp()) {
          reason = "opaque_only";
        } else if(mode == Mode.ORIGINAL) {
          reason = "mode_original";
        } else if(mode == Mode.SMOOTH) {
          treatment = TREATMENT_SMOOTH;
          eligibleForOverflow = true;
          reason = "mode_smooth";
        } else {
          eligibleForOverflow = true;
          final int argbShape = catalog.lookupArgb(w, h, argbHash);
          if(argbShape >= EffectShapeCatalog.BASE_SHAPE_ID) {
            treatment = TREATMENT_MATH;
            shapeId = argbShape;
            reason = "catalog_argb_match";
          } else {
            final int indexShape = catalog.lookupIndex(w, h, indexHash);
            if(indexShape >= EffectShapeCatalog.BASE_SHAPE_ID) {
              treatment = TREATMENT_MATH;
              shapeId = indexShape;
              reason = "catalog_index_match";
            } else {
              treatment = TREATMENT_SMOOTH;
              reason = "no_formula_match";
            }
          }
        }
      }

      if(HdEffectSpriteLogger.ENABLED) {
        pendingLogs.add(new TmdRectLogInfo(
          source.packageId(), source.partIndex(), source.objIndex(),
          k.tpageX(), k.tpageY(), k.clutX(), k.clutY(),
          k.minU(), k.minV(), w, h,
          argbHash, indexHash, paletteHash,
          blendLabel, treatment, shapeId, reason,
          false, eligibleForOverflow
        ));
      }

      final TmdRectEntry entry = new TmdRectEntry(
        k.tpageX(), k.tpageY(), k.clutX(), k.clutY(),
        k.minU(), k.minV(), k.maxU(), k.maxV(),
        treatment, shapeId, usedClutMask, blendLabel, reason
      );
      switch(treatment) {
        case TREATMENT_MATH -> maths.add(entry);
        case TREATMENT_SMOOTH -> smooths.add(entry);
        default -> originals.add(entry);
      }
    }

    if(mode == Mode.ORIGINAL || excluded || (maths.isEmpty() && smooths.isEmpty())) {
      if(HdEffectSpriteLogger.ENABLED && !pendingLogs.isEmpty()) {
        return new TmdEffectPlan(List.of(), TREATMENT_ORIGINAL, false, List.copyOf(allCluts), List.copyOf(pendingLogs));
      }
      return NO_TMD_PLAN;
    }

    // Reserve slots for original (mixed-STP / opaque / rotated) rects first so they are never accidentally smoothed.
    final boolean allOriginalsFit = originals.size() <= MAX_TMD_RECTS;
    final int overflowMode = allOriginalsFit ? TREATMENT_SMOOTH : TREATMENT_ORIGINAL;
    final List<TmdRectEntry> bound = new ArrayList<>(MAX_TMD_RECTS);
    for(final TmdRectEntry e : originals) {
      if(bound.size() >= MAX_TMD_RECTS) {
        break;
      }
      bound.add(e);
    }
    for(final TmdRectEntry e : maths) {
      if(bound.size() >= MAX_TMD_RECTS) {
        break;
      }
      bound.add(e);
    }
    for(final TmdRectEntry e : smooths) {
      if(bound.size() >= MAX_TMD_RECTS) {
        break;
      }
      bound.add(e);
    }

    final List<TmdRectLogInfo> finalLogs;
    if(HdEffectSpriteLogger.ENABLED && !pendingLogs.isEmpty()) {
      final Set<TmdRectKey> boundKeys = new LinkedHashSet<>(bound.size());
      for(final TmdRectEntry e : bound) {
        boundKeys.add(new TmdRectKey(e.tpageX(), e.tpageY(), e.clutX(), e.clutY(), e.minU(), e.minV(), e.maxU(), e.maxV()));
      }
      final List<TmdRectLogInfo> resolvedLogs = new ArrayList<>(pendingLogs.size());
      for(final TmdRectLogInfo info : pendingLogs) {
        final TmdRectKey key = new TmdRectKey(
          info.tpageX(), info.tpageY(), info.clutX(), info.clutY(),
          info.minU(), info.minV(), info.minU() + info.w() - 1, info.minV() + info.h() - 1
        );
        resolvedLogs.add(new TmdRectLogInfo(
          info.packageId(), info.partIndex(), info.objIndex(),
          info.tpageX(), info.tpageY(), info.clutX(), info.clutY(),
          info.minU(), info.minV(), info.w(), info.h(),
          info.argbHash(), info.indexHash(), info.paletteHash(),
          info.blendMode(), info.plannedTreatment(), info.shapeId(), info.plannedReason(),
          boundKeys.contains(key), info.eligibleForOverflow()
        ));
      }
      finalLogs = List.copyOf(resolvedLogs);
    } else {
      finalLogs = List.of();
    }

    return new TmdEffectPlan(List.copyOf(bound), overflowMode, true, List.copyOf(allCluts), finalLogs);
  }

  /** Returns {@code true} if any CLUT referenced by {@code plan}'s translucent faces is currently animated. */
  public static boolean hasAnimatedClut(final TmdEffectPlan plan, @Nullable final BiPredicate<Integer, Integer> isClutAnimated) {
    if(isClutAnimated == null) {
      return false;
    }
    for(final ClutCoord clut : plan.allCluts()) {
      if(isClutAnimated.test(clut.x(), clut.y())) {
        return true;
      }
    }
    return false;
  }

  /** Logs every face rectangle in {@code plan} using the actual treatment chosen for this draw. */
  public static void logTmdDraw(
    final Gpu gpu,
    final TmdEffectPlan plan,
    final Mode configuredMode,
    final int resolvedMode,
    final boolean useEffect,
    final boolean hasOverrides,
    final boolean hasAnimatedClut,
    final boolean shaderUsable
  ) {
    if(!HdEffectSpriteLogger.ENABLED || plan.logEntries().isEmpty()) {
      return;
    }

    final String fallbackReason;
    if(hasOverrides) {
      fallbackReason = "draw_override";
    } else if(hasAnimatedClut) {
      fallbackReason = "animated_clut";
    } else if(configuredMode == Mode.ORIGINAL) {
      fallbackReason = "mode_original";
    } else if(configuredMode == Mode.COMPARE && resolvedMode == 0) {
      fallbackReason = "compare_original";
    } else if(!shaderUsable) {
      fallbackReason = "shader_unavailable";
    } else {
      fallbackReason = "mode_original";
    }

    for(final TmdRectLogInfo info : plan.logEntries()) {
      final String treatment;
      final String reason;
      if(info.plannedTreatment() == TREATMENT_ORIGINAL) {
        treatment = "original";
        reason = info.plannedReason();
      } else if(!useEffect || resolvedMode == 0) {
        treatment = "original";
        reason = fallbackReason;
      } else if(!info.inBound()) {
        if(plan.overflowMode() == TREATMENT_ORIGINAL) {
          treatment = "original";
          reason = "overflow_original";
        } else if(info.eligibleForOverflow()) {
          treatment = "smooth";
          reason = "overflow_smooth";
        } else {
          treatment = "original";
          reason = info.plannedReason();
        }
      } else if(info.plannedTreatment() == TREATMENT_MATH) {
        if(resolvedMode == 2) {
          treatment = Integer.toString(info.shapeId());
          reason = info.plannedReason();
        } else {
          treatment = "smooth";
          reason = configuredMode == Mode.COMPARE ? "compare_smooth" : "mode_smooth";
        }
      } else {
        treatment = "smooth";
        reason = info.plannedReason();
      }

      HdEffectSpriteLogger.logTmdRect(
        gpu, info.packageId(), info.partIndex(), info.objIndex(),
        info.tpageX(), info.tpageY(), info.clutX(), info.clutY(),
        info.minU(), info.minV(), info.w(), info.h(),
        info.argbHash(), info.indexHash(), info.paletteHash(),
        info.blendMode(), treatment, reason, null
      );
    }
  }

  /**
   * Packs up to {@value #MAX_TMD_RECTS} rectangle entries from {@code plan} into {@code dst} (3 {@code vec4}s
   * per entry). If any CLUT used by the part is currently animated, zeroes {@code dst} and returns {@code 0}
   * so the whole part stays original for that draw.
   */
  public static int packTmdRectBuffer(
    final TmdEffectPlan plan,
    final int resolvedMode,
    final FloatBuffer dst,
    @Nullable final BiPredicate<Integer, Integer> isClutAnimated
  ) {
    if(resolvedMode == 0 || hasAnimatedClut(plan, isClutAnimated)) {
      for(int i = 0; i < TMD_RECT_BUFFER_FLOATS; i++) {
        dst.put(i, 0.0f);
      }
      return 0;
    }
    final List<TmdRectEntry> rects = plan.boundRects();
    final int count = Math.min(rects.size(), MAX_TMD_RECTS);
    for(int i = 0; i < count; i++) {
      final TmdRectEntry e = rects.get(i);
      int treatment = e.treatment();
      int shapeId = e.shapeId();
      if(treatment == TREATMENT_MATH && resolvedMode != 2) {
        treatment = TREATMENT_SMOOTH;
        shapeId = 0;
      }
      final int base = i * FLOATS_PER_TMD_RECT;
      dst.put(base, e.tpageX());
      dst.put(base + 1, e.tpageY());
      dst.put(base + 2, e.clutX());
      dst.put(base + 3, e.clutY());
      dst.put(base + 4, e.minU());
      dst.put(base + 5, e.minV());
      dst.put(base + 6, e.maxU());
      dst.put(base + 7, e.maxV());
      dst.put(base + 8, treatment);
      dst.put(base + 9, shapeId);
      dst.put(base + 10, e.usedClutMask());
      dst.put(base + 11, 0.0f);
    }
    for(int i = count * FLOATS_PER_TMD_RECT; i < TMD_RECT_BUFFER_FLOATS; i++) {
      dst.put(i, 0.0f);
    }
    return count;
  }

  public static void clearShapeCache() {
    synchronized(SHAPE_CACHE) {
      SHAPE_CACHE.clear();
      cachedGpu = null;
      cachedVramGeneration = -1;
    }
    synchronized(TMD_PLAN_CACHE) {
      TMD_PLAN_CACHE.clear();
      TMD_PLAN_CACHE_TRANSLUCENT.clear();
      cachedTmdGpu = null;
      cachedTmdVramGeneration = -1;
    }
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
}
