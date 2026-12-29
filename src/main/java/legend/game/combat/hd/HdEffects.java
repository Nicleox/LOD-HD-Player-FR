package legend.game.combat.hd;

import legend.core.MathHelper;
import legend.core.gpu.Bpp;
import legend.core.gpu.Gpu;
import legend.core.gpu.Rect4i;
import legend.core.renderer.Obj;
import legend.core.renderer.QueuedModelBattleTmd;
import legend.game.combat.deff.DeffPart;
import legend.game.tim.Tim;
import legend.game.tmd.TmdObjTable1c;
import legend.game.tmd.TmdPart;
import legend.game.tmd.TmdRingSubdivider;
import legend.game.unpacker.FileData;

import javax.annotation.Nullable;
import java.nio.FloatBuffer;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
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

  public record ClutCoord(int x, int y) { }

  /** STP classification bitmasks for a 16-entry palette row, computed once from uploaded package TIM data. */
  public record ClutStpInfo(int stpMask, int nonStpMask, int packageId) {
    public ClutStpInfo(final int stpMask, final int nonStpMask) {
      this(stpMask, nonStpMask, -1);
    }
  }

  /** Uploaded 4-bit texture block clipped to a single 64x256 texture page (coordinates in 4-bit texels inside page). */
  public record TextureBlock(
    int packageId,
    int pageX,
    int pageY,
    int x,
    int y,
    int width,
    int height,
    int vramX,
    int vramY,
    int vramW,
    int vramH,
    int usedIndexMask,
    boolean wrapU,
    boolean wrapV
  ) {
    public int maxU() {
      return this.x + this.width - 1;
    }

    public int maxV() {
      return this.y + this.height - 1;
    }

    public boolean containsUv(final int minU, final int minV, final int maxU, final int maxV) {
      return minU >= this.x && maxU <= this.maxU() && minV >= this.y && maxV <= this.maxV();
    }

    public String label() {
      final String base = this.pageX + "," + this.pageY + ":" + this.x + "," + this.y + "," + this.width + "," + this.height;
      if(this.wrapV && this.wrapU) {
        return base + "(wrapUV)";
      }
      if(this.wrapV) {
        return base + "(wrapV)";
      }
      if(this.wrapU) {
        return base + "(wrapU)";
      }
      return base;
    }
  }

  public record TmdBlockBinding(
    int pageX,
    int pageY,
    int clutX,
    int clutY,
    int minU,
    int minV,
    int maxU,
    int maxV,
    int treatment,
    boolean wrapU,
    boolean wrapV,
    int scrollMinU,
    int scrollMinV,
    int scrollMaxU,
    int scrollMaxV,
    String reason
  ) {
    public TmdBlockBinding(
      final int pageX,
      final int pageY,
      final int clutX,
      final int clutY,
      final int minU,
      final int minV,
      final int maxU,
      final int maxV,
      final int treatment,
      final boolean wrapU,
      final boolean wrapV,
      final String reason
    ) {
      this(
        pageX, pageY, clutX, clutY, minU, minV, maxU, maxV, treatment, wrapU, wrapV,
        wrapV ? minU : 0, wrapV ? minV : 0, wrapV ? maxU : -1, wrapV ? maxV : -1,
        reason
      );
    }
  }

  public record TmdEffectPlan(
    @Nullable EffectPartSource source,
    List<TmdBlockBinding> boundBlocks,
    boolean hasAnyEligible,
    List<ClutCoord> allCluts,
    String primaryReason,
    String blocksSummary
  ) { }

  private record TmdBlockKey(int pageX, int pageY, int clutX, int clutY, int minU, int minV, int maxU, int maxV) { }

  public static final Mode MODE = parseMode(System.getProperty("hdbattle.effects"));
  public static final int SHAPE_STAR = 12;
  public static final int STAR_SIZE = 32;
  /** Analytic untextured procedural modes encoded as negative {@code smoothSprite} values in {@code standard.fsh}. */
  public static final int PROC_NONE = 0;
  public static final int PROC_BOKEH_DOT = -1;
  public static final int PROC_CAPSULE_STREAK = -2;
  public static final int PROC_RAY_SOFT = -3;
  public static final int PROC_LENS_FLARE = -4;
  public static final int PROC_ELECTRIC_BOLT = -5;
  /** Dedicated {@code effectTmdMode} in {@code battle_tmd_effect.fsh} for analytic ground shadows. */
  public static final int PROC_SHADOW_ELLIPSE = 8;
  /** FNV-1a 64-bit hash of the decoded 32x32 ARGB pixels of the sparkle star sprite. */
  public static final long STAR_HASH = 0x37950e3e3b7f627cL;

  public static final int MAX_TMD_BLOCKS = 16;
  public static final int FLOATS_PER_TMD_BLOCK = 16;
  public static final int TMD_BLOCK_BUFFER_FLOATS = MAX_TMD_BLOCKS * FLOATS_PER_TMD_BLOCK;
  public static final int TREATMENT_ORIGINAL = 0;
  public static final int TREATMENT_SMOOTH = 1;
  private static final int VRAM_WIDTH = 1024;
  private static final int VRAM_HEIGHT = 512;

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
  private static final Set<TmdPart> VERTEX_ANIMATED_PARTS = Collections.newSetFromMap(new WeakHashMap<>());
  private static final List<TextureBlock> TEXTURE_BLOCKS = new ArrayList<>();
  private static final List<Rect4i> SCROLL_RECTS_V = new ArrayList<>();
  private static final Map<ClutCoord, ClutStpInfo> PACKAGE_CLUTS = new HashMap<>();
  private static final Map<Integer, Long> ACTIVE_PACKAGE_TOKENS = new HashMap<>();
  private static long nextPackageLoadToken = 1L;
  private static final Map<TmdPart, TmdEffectPlan> TMD_PLAN_CACHE = new WeakHashMap<>();
  private static final Map<TmdPart, TmdEffectPlan> TMD_PLAN_CACHE_TRANSLUCENT = new WeakHashMap<>();
  private static final TmdEffectPlan NO_TMD_PLAN = new TmdEffectPlan(null, List.of(), false, List.of(), "no_translucent_faces", "none");
  private static int blockRegistryGeneration;
  private static int cachedBlockGeneration = -1;

  @Nullable
  private static Gpu cachedGpu;
  private static int cachedVramGeneration = -1;

  private static volatile int compareStep;
  // Diagnostic only. Four draws of the same simulation pose, enabled by the comparison harness.
  public static final boolean FOUR_WAY = MODE == Mode.COMPARE && Boolean.getBoolean("hdbattle.effects.fourWay");

  public static boolean geometryPass() {
    return FOUR_WAY ? compareStep >= 2 : isMath();
  }

  /** True when analytic untextured/shadow upgrades should render ({@code MATH} mode, or final step in {@code COMPARE}). */
  public static boolean proceduralPass() {
    return MODE == Mode.COMPARE ? compareStep == (FOUR_WAY ? 3 : 2) : MODE == Mode.MATH;
  }

  /**
   * Normalizes an 8.8 fixed-point bolt colour channel to {@code [0, 1]}, clamping negative fade values
   * to {@code 0} before shifting so they cannot wrap via {@code >>> 8} into bright white / HDR spikes.
   */
  public static float clampedBoltChannel(final int value) {
    if(value <= 0) {
      return 0.0f;
    }
    return Math.min(1.0f, (value >>> 8) / 255.0f);
  }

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
    compareStep = Math.floorMod(frameIndex, FOUR_WAY ? 4 : 3);
  }

  /**
   * Resolves the shader mode ({@code 0} = original, {@code 1} = smooth, {@code >= 2} = math shape) for a
   * queued sprite with base {@code spriteMode} under the given {@link Mode} and compare step.
   */
  public static int resolveSpriteMode(final Mode mode, final int spriteMode, final int step) {
    if(spriteMode == 0 || mode == Mode.ORIGINAL) {
      return 0;
    }

    if(spriteMode < 0) {
      if(mode == Mode.COMPARE) {
        return step == (FOUR_WAY ? 3 : 2) ? spriteMode : 0;
      }
      return mode == Mode.MATH ? spriteMode : 0;
    }

    if(mode == Mode.COMPARE) {
      if(step == 0) {
        return 0;
      }

      if(FOUR_WAY) {
        return step == 2 ? 0 : step == 3 ? spriteMode : 1;
      }
      return step == 2 && spriteMode >= 2 ? spriteMode : 1;
    }

    if(mode == Mode.SMOOTH) {
      return 1;
    }

    return spriteMode;
  }

  /**
   * Resolves the 3D battle TMD effect mode ({@code 0} = original, {@code 1} = block smooth) under the
   * given {@link Mode} and compare step. Both {@code smooth} and {@code math} use block smoothing for 3D parts.
   */
  public static int resolveBattleTmdMode(final Mode mode, final boolean effectTmd, final int step) {
    if(!effectTmd || mode == Mode.ORIGINAL) {
      return 0;
    }

    if(mode == Mode.COMPARE) {
      return FOUR_WAY ? (step == 0 ? 0 : 1) : (Math.floorMod(step, 3) == 0 ? 0 : 1);
    }

    return 1;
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
    if(!isSmooth()) {
      return;
    }
    registerEffectPackagePartForMode(part, packageId, partIndex, objIndex, MODE);
  }

  static void registerEffectPackagePartForMode(@Nullable final TmdPart part, final int packageId, final int partIndex, final int objIndex, final Mode mode) {
    if(mode == Mode.ORIGINAL || part == null || packageId < 0 || partIndex < 0 || objIndex < 0) {
      return;
    }
    synchronized(EFFECT_PART_SOURCES) {
      EFFECT_PART_SOURCES.put(part, new EffectPartSource(packageId, partIndex, objIndex));
    }
  }

  /** Registers every {@link TmdObjTable1c} owned by a DEFF package's {@link DeffPart.TmdType}. */
  public static void registerDeffPart(@Nullable final DeffPart deffPart, final int packageId, final int partIndex) {
    if(!isSmooth() || packageId < 0 || partIndex < 0) {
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

  /** Marks a TMD part whose vertices are morphed/animated per tick so rounding leaves it original. */
  public static void markVerticesAnimated(@Nullable final TmdPart part) {
    if(!isSmooth() || part == null) {
      return;
    }
    synchronized(TMD_PLAN_CACHE) {
      VERTEX_ANIMATED_PARTS.add(part);
      blockRegistryGeneration++;
    }
    if(part instanceof final TmdObjTable1c table) {
      table.clearRoundedObj();
    }
  }

  public static boolean isVerticesAnimated(@Nullable final TmdPart part) {
    if(part == null) {
      return false;
    }
    synchronized(TMD_PLAN_CACHE) {
      return VERTEX_ANIMATED_PARTS.contains(part);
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

  /** Starts a load generation token for {@code packageId} so late callbacks from unloaded loads register nothing. */
  public static long beginPackageLoad(final int packageId) {
    if(!isSmooth()) {
      return 0L;
    }
    return beginPackageLoadForMode(packageId, MODE);
  }

  static long beginPackageLoadForMode(final int packageId, final Mode mode) {
    if(mode == Mode.ORIGINAL || packageId < 0) {
      return 0L;
    }
    synchronized(TMD_PLAN_CACHE) {
      // Retire the previous generation before reusing its ID across deferred clears.
      if(ACTIVE_PACKAGE_TOKENS.containsKey(packageId)) {
        unloadPackageForMode(packageId, 0L, mode);
      }
      final long token = nextPackageLoadToken++;
      ACTIVE_PACKAGE_TOKENS.put(packageId, token);
      return token;
    }
  }

  /**
   * Registers one TIM's CLUT row and 4-bit image blocks only if its package load token is still active
   * (or {@code packageId < 0}). Short/out-of-VRAM payloads are rejected and invalidate overlapping metadata.
   */
  public static void registerTim(final Tim tim, final int packageId, final long loadToken) {
    if(!isSmooth()) {
      return;
    }
    registerTimForMode(tim, packageId, loadToken, MODE);
  }

  static boolean registerTimForMode(final Tim tim, final int packageId, final long loadToken, final Mode mode) {
    if(mode == Mode.ORIGINAL || tim == null) {
      return false;
    }
    synchronized(TMD_PLAN_CACHE) {
      if(packageId >= 0 && (loadToken <= 0L || !Long.valueOf(loadToken).equals(ACTIVE_PACKAGE_TOKENS.get(packageId)))) {
        return false;
      }
      registerTimClutLocked(tim, packageId);
      registerTimImageLocked(tim, packageId);
      blockRegistryGeneration++;
      return true;
    }
  }

  /**
   * Registers all CLUT rows and 4-bit image blocks from an uploaded DEFF/LMB/HUD TIM batch.
   * STP classification masks are computed ONCE from the package's original TIM bytes (never read from live VRAM).
   * Short/incomplete or out-of-VRAM payloads are rejected and invalidate any overlapping tracked metadata.
   */
  public static void registerTimBatch(final List<Tim> tims, final int packageId) {
    if(!isSmooth()) {
      return;
    }
    registerTimBatchForMode(tims, packageId, MODE);
  }

  static void registerTimBatchForMode(final List<Tim> tims, final int packageId, final Mode mode) {
    if(mode == Mode.ORIGINAL || tims.isEmpty()) {
      return;
    }
    synchronized(TMD_PLAN_CACHE) {
      for(final Tim tim : tims) {
        registerTimClutLocked(tim, packageId);
      }
      for(final Tim tim : tims) {
        registerTimImageLocked(tim, packageId);
      }
      blockRegistryGeneration++;
    }
  }

  private static void registerTimClutLocked(final Tim tim, final int packageId) {
    if(!tim.hasClut()) {
      return;
    }
    final Rect4i clutRect = tim.getClutRect();
    if(!isValidVramRect(clutRect)) {
      return;
    }
    invalidateClutsLocked(clutRect.x, clutRect.y, clutRect.w, clutRect.h);
    final FileData clutData = tim.getClutData();
    final long requiredBytes = (long)clutRect.w * clutRect.h * 2L;
    if(clutData == null || clutData.size() < requiredBytes) {
      return;
    }
    for(int ry = 0; ry < clutRect.h; ry++) {
      final int rowWordOffset = ry * clutRect.w;
      for(int rx = 0; rx < clutRect.w; rx += 16) {
        final int count = Math.min(16, clutRect.w - rx);
        int stpMask = 0;
        int nonStpMask = 0;
        for(int i = 0; i < count; i++) {
          final int px = clutData.readUShort((rowWordOffset + rx + i) * 2);
          if(px == 0) {
            continue;
          }
          if((px & 0x8000) != 0) {
            stpMask |= 1 << i;
          } else {
            nonStpMask |= 1 << i;
          }
        }
        PACKAGE_CLUTS.put(new ClutCoord(clutRect.x + rx, clutRect.y + ry), new ClutStpInfo(stpMask, nonStpMask, packageId));
      }
    }
  }

  private static void registerTimImageLocked(final Tim tim, final int packageId) {
    final Rect4i imgRect = tim.getImageRect();
    if(!isValidVramRect(imgRect)) {
      return;
    }
    invalidateBlocksLocked(imgRect.x, imgRect.y, imgRect.w, imgRect.h);
    invalidateScrollRectsLocked(imgRect.x, imgRect.y, imgRect.w, imgRect.h);
    if(tim.getBpp() != Bpp.BITS_4) {
      return;
    }
    final FileData imgData = tim.getImageData();
    final long requiredBytes = (long)imgRect.w * imgRect.h * 2L;
    if(imgData == null || imgData.size() < requiredBytes) {
      return;
    }
    registerImageRectLocked(packageId, imgRect, imgData);
  }

  private static boolean isValidVramRect(@Nullable final Rect4i rect) {
    return rect != null
      && rect.w > 0 && rect.h > 0
      && rect.x >= 0 && rect.y >= 0
      && rect.x + rect.w <= VRAM_WIDTH
      && rect.y + rect.h <= VRAM_HEIGHT;
  }

  private static boolean rectsIntersect(
    final int ax, final int ay, final int aw, final int ah,
    final int bx, final int by, final int bw, final int bh
  ) {
    return ax < bx + bw && ax + aw > bx && ay < by + bh && ay + ah > by;
  }

  private static boolean rectCovers(
    final int outerX, final int outerY, final int outerW, final int outerH,
    final int innerX, final int innerY, final int innerW, final int innerH
  ) {
    return outerX <= innerX && outerY <= innerY
      && outerX + outerW >= innerX + innerW
      && outerY + outerH >= innerY + innerH;
  }

  private static boolean invalidateBlocksLocked(final int x, final int y, final int w, final int h) {
    return TEXTURE_BLOCKS.removeIf(b -> rectsIntersect(x, y, w, h, b.vramX, b.vramY, b.vramW, b.vramH));
  }

  private static boolean invalidateClutsLocked(final int x, final int y, final int w, final int h) {
    return PACKAGE_CLUTS.entrySet().removeIf(e -> rectsIntersect(x, y, w, h, e.getKey().x, e.getKey().y, 16, 1));
  }

  private static boolean invalidateScrollRectsLocked(final int x, final int y, final int w, final int h) {
    return SCROLL_RECTS_V.removeIf(sr -> rectsIntersect(x, y, w, h, sr.x, sr.y, sr.w, sr.h));
  }

  /** Called from {@code Gpu.updateVramTexture()} when any VRAM write commits to the GPU texture. */
  public static void onVramWrite(final int x, final int y, final int w, final int h, final boolean isScroll) {
    if(!isSmooth()) {
      return;
    }
    onVramWriteForMode(x, y, w, h, isScroll, MODE);
  }

  static void onVramWriteForMode(final int x, final int y, final int w, final int h, final boolean isScroll, final Mode mode) {
    if(mode == Mode.ORIGINAL || w <= 0 || h <= 0) {
      return;
    }
    synchronized(TMD_PLAN_CACHE) {
      if(isScroll) {
        for(final Rect4i sr : SCROLL_RECTS_V) {
          if(rectCovers(sr.x, sr.y, sr.w, sr.h, x, y, w, h)) {
            return;
          }
        }
      }
      boolean changed = invalidateBlocksLocked(x, y, w, h);
      changed |= invalidateClutsLocked(x, y, w, h);
      changed |= invalidateScrollRectsLocked(x, y, w, h);
      if(changed) {
        blockRegistryGeneration++;
      }
    }
  }

  static void invalidateVramRectForMode(final int x, final int y, final int w, final int h, final Mode mode) {
    onVramWriteForMode(x, y, w, h, false, mode);
  }

  /** Removes all blocks, CLUT snapshots, scroll rects inside them, and part sources owned by {@code packageId}. */
  public static void unloadPackage(final int packageId) {
    if(!isSmooth() || packageId < 0) {
      return;
    }
    unloadPackageForMode(packageId, 0L, MODE);
  }

  public static void unloadPackage(final int packageId, final long upToToken) {
    if(!isSmooth() || packageId < 0) {
      return;
    }
    unloadPackageForMode(packageId, upToToken, MODE);
  }

  static void unloadPackageForMode(final int packageId, final Mode mode) {
    unloadPackageForMode(packageId, 0L, mode);
  }

  static void unloadPackageForMode(final int packageId, final long upToToken, final Mode mode) {
    if(mode == Mode.ORIGINAL || packageId < 0) {
      return;
    }
    synchronized(TMD_PLAN_CACHE) {
      if(upToToken > 0L) {
        final Long active = ACTIVE_PACKAGE_TOKENS.get(packageId);
        if(active != null && active > upToToken) {
          return;
        }
      }
      ACTIVE_PACKAGE_TOKENS.remove(packageId);
      final List<TmdPart> removedParts = new ArrayList<>();
      synchronized(EFFECT_PART_SOURCES) {
        final var it = EFFECT_PART_SOURCES.entrySet().iterator();
        while(it.hasNext()) {
          final var entry = it.next();
          if(entry.getValue().packageId() == packageId) {
            removedParts.add(entry.getKey());
            it.remove();
          }
        }
      }
      final List<Rect4i> removedBlockRects = new ArrayList<>();
      TEXTURE_BLOCKS.removeIf(b -> {
        if(b.packageId == packageId) {
          removedBlockRects.add(new Rect4i(b.vramX, b.vramY, b.vramW, b.vramH));
          return true;
        }
        return false;
      });
      PACKAGE_CLUTS.entrySet().removeIf(e -> e.getValue().packageId() == packageId);
      for(final Rect4i r : removedBlockRects) {
        invalidateScrollRectsLocked(r.x, r.y, r.w, r.h);
      }
      for(final TmdPart part : removedParts) {
        VERTEX_ANIMATED_PARTS.remove(part);
        TMD_PLAN_CACHE.remove(part);
        TMD_PLAN_CACHE_TRANSLUCENT.remove(part);
      }
      blockRegistryGeneration++;
    }
  }

  private static void registerImageRectLocked(final int packageId, final Rect4i imgRect, final FileData imgData) {
    final int firstPageY = imgRect.y >= 256 ? 256 : 0;
    final int lastPageY = (imgRect.y + imgRect.h - 1) >= 256 ? 256 : 0;
    final int firstPageX = imgRect.x & ~63;
    final int lastPageX = (imgRect.x + imgRect.w - 1) & ~63;

    for(int py = firstPageY; py <= lastPageY; py += 256) {
      final int wy0 = Math.max(imgRect.y, py);
      final int wy1 = Math.min(imgRect.y + imgRect.h, py + 256);
      if(wy1 <= wy0) {
        continue;
      }
      for(int px = firstPageX; px <= lastPageX; px += 64) {
        final int wx0 = Math.max(imgRect.x, px);
        final int wx1 = Math.min(imgRect.x + imgRect.w, px + 64);
        if(wx1 <= wx0) {
          continue;
        }
        int usedIndexMask = 0;
        for(int wy = wy0; wy < wy1; wy++) {
          final int rowOff = (wy - imgRect.y) * imgRect.w;
          for(int wx = wx0; wx < wx1; wx++) {
            final int word = imgData.readUShort((rowOff + (wx - imgRect.x)) * 2);
            usedIndexMask |= 1 << (word & 0xf);
            usedIndexMask |= 1 << ((word >>> 4) & 0xf);
            usedIndexMask |= 1 << ((word >>> 8) & 0xf);
            usedIndexMask |= 1 << ((word >>> 12) & 0xf);
          }
        }
        addTextureBlockLocked(new TextureBlock(
          packageId,
          px, py,
          (wx0 - px) * 4, wy0 - py,
          (wx1 - wx0) * 4, wy1 - wy0,
          wx0, wy0,
          wx1 - wx0, wy1 - wy0,
          usedIndexMask,
          false,
          false
        ));
      }
    }
  }

  /** Registers a package CLUT snapshot directly (used by unit tests). */
  static void registerPackageClut(final int clutX, final int clutY, final int[] palette15) {
    registerPackageClut(clutX, clutY, palette15, -1);
  }

  static void registerPackageClut(final int clutX, final int clutY, final int[] palette15, final int packageId) {
    int stpMask = 0;
    int nonStpMask = 0;
    final int count = Math.min(16, palette15.length);
    for(int i = 0; i < count; i++) {
      final int px = palette15[i] & 0xffff;
      if(px == 0) {
        continue;
      }
      if((px & 0x8000) != 0) {
        stpMask |= 1 << i;
      } else {
        nonStpMask |= 1 << i;
      }
    }
    synchronized(TMD_PLAN_CACHE) {
      PACKAGE_CLUTS.put(new ClutCoord(clutX, clutY), new ClutStpInfo(stpMask, nonStpMask, packageId));
      blockRegistryGeneration++;
    }
  }

  /** Registers a single texture block directly (invalidating any intersecting block, matching upload behavior). */
  static void registerTextureBlock(final TextureBlock block) {
    synchronized(TMD_PLAN_CACHE) {
      invalidateBlocksLocked(block.vramX, block.vramY, block.vramW, block.vramH);
      addTextureBlockLocked(block);
      blockRegistryGeneration++;
    }
  }

  /** Registers a block without removing overlaps (used ONLY to unit-test ambiguous-overlap fallback). */
  static void registerTextureBlockRawForTests(final TextureBlock block) {
    synchronized(TMD_PLAN_CACHE) {
      TEXTURE_BLOCKS.add(0, block);
      blockRegistryGeneration++;
    }
  }

  private static void addTextureBlockLocked(final TextureBlock block) {
    // Callers invalidate overlapping VRAM rects before inserting sibling page splits.
    TEXTURE_BLOCKS.add(0, block);
  }

  /**
   * Records an exact vertical VRAM scroll rectangle ({@code Battle.applyTextureAnimation},
   * {@code Battle.addCContainerTextureAnimationAttachments}, {@code Battle.addOrUpdateTextureAnimationAttachment},
   * {@code Models.animateTexture}) so vertical sampling wraps only inside the exact scrolled region.
   * Only blocks completely covered by {@code rect} have {@link TextureBlock#wrapV()} set.
   */
  @Nullable
  public static Runnable scrollMarker(final int x, final int y, final int w, final int h) {
    if(!isSmooth()) {
      return null;
    }
    final Rect4i rect = new Rect4i(x, y, w, h);
    return () -> markTextureBlockScrollingV(rect);
  }

  public static void markTextureBlockScrollingV(@Nullable final Rect4i rect) {
    if(!isSmooth()) {
      return;
    }
    markTextureBlockScrollingVForMode(rect, MODE);
  }

  static void markTextureBlockScrollingVForMode(@Nullable final Rect4i rect, final Mode mode) {
    if(mode == Mode.ORIGINAL || rect == null || rect.w <= 0 || rect.h <= 0) {
      return;
    }
    synchronized(TMD_PLAN_CACHE) {
      boolean exists = false;
      for(final Rect4i sr : SCROLL_RECTS_V) {
        if(sr.x == rect.x && sr.y == rect.y && sr.w == rect.w && sr.h == rect.h) {
          exists = true;
          break;
        }
      }
      boolean changed = false;
      if(!exists) {
        SCROLL_RECTS_V.add(new Rect4i(rect.x, rect.y, rect.w, rect.h));
        changed = true;
      }
      for(int i = 0; i < TEXTURE_BLOCKS.size(); i++) {
        final TextureBlock b = TEXTURE_BLOCKS.get(i);
        if(b.wrapV) {
          continue;
        }
        if(rectCovers(rect.x, rect.y, rect.w, rect.h, b.vramX, b.vramY, b.vramW, b.vramH)) {
          TEXTURE_BLOCKS.set(i, new TextureBlock(
            b.packageId, b.pageX, b.pageY, b.x, b.y, b.width, b.height,
            b.vramX, b.vramY, b.vramW, b.vramH, b.usedIndexMask, b.wrapU, true
          ));
          changed = true;
        }
      }
      if(changed) {
        blockRegistryGeneration++;
      }
    }
  }

  /** Computes the exact clipped scroll region in page-local 4-bit texels for {@code block}, or {@code null}. */
  @Nullable
  static int[] resolveScrollBoundsLocked(final TextureBlock block, final List<Rect4i> intersecting) {
    intersecting.clear();
    for(final Rect4i sr : SCROLL_RECTS_V) {
      if(rectsIntersect(sr.x, sr.y, sr.w, sr.h, block.vramX, block.vramY, block.vramW, block.vramH)) {
        intersecting.add(sr);
      }
    }
    if(intersecting.isEmpty()) {
      return block.wrapV ? new int[] { block.x, block.y, block.maxU(), block.maxV() } : null;
    }
    if(intersecting.size() > 1) {
      return new int[] { -1 }; // ambiguous_scroll sentinel
    }
    final Rect4i sr = intersecting.get(0);
    final int wx0 = Math.max(sr.x, block.vramX);
    final int wx1 = Math.min(sr.x + sr.w, block.vramX + block.vramW);
    final int wy0 = Math.max(sr.y, block.vramY);
    final int wy1 = Math.min(sr.y + sr.h, block.vramY + block.vramH);
    return new int[] {
      (wx0 - block.pageX) * 4,
      wy0 - block.pageY,
      (wx1 - block.pageX) * 4 - 1,
      wy1 - block.pageY - 1
    };
  }

  /**
   * Returns the unique block on {@code (pageX, pageY)} containing all UVs in {@code [minU..maxU, minV..maxV]},
   * or {@code null} when no block matches or multiple blocks overlap ambiguously.
   */
  @Nullable
  public static TextureBlock findContainingBlock(final int pageX, final int pageY, final int minU, final int minV, final int maxU, final int maxV) {
    if(minU < 0 || minV < 0 || maxU > 255 || maxV > 255) {
      return null;
    }
    synchronized(TMD_PLAN_CACHE) {
      TextureBlock match = null;
      for(final TextureBlock block : TEXTURE_BLOCKS) {
        if(block.pageX == pageX && block.pageY == pageY && block.containsUv(minU, minV, maxU, maxV)) {
          if(match != null) {
            return null; // ambiguous overlap
          }
          match = block;
        }
      }
      return match;
    }
  }

  private static List<TextureBlock> findContainingBlocksLocked(final int pageX, final int pageY, final int minU, final int minV, final int maxU, final int maxV) {
    final List<TextureBlock> matches = new ArrayList<>(2);
    if(minU < 0 || minV < 0 || maxU > 255 || maxV > 255) {
      return matches;
    }
    for(final TextureBlock block : TEXTURE_BLOCKS) {
      if(block.pageX == pageX && block.pageY == pageY && block.containsUv(minU, minV, maxU, maxV)) {
        matches.add(block);
      }
    }
    return matches;
  }

  /** Classifies a {@link TextureBlock} against a package CLUT snapshot (pure_stp, mixed_stp, opaque_only, or unknown_clut). */
  static String classifyBlock(final TextureBlock block, final int clutX, final int clutY) {
    final ClutStpInfo clut;
    synchronized(TMD_PLAN_CACHE) {
      clut = PACKAGE_CLUTS.get(new ClutCoord(clutX, clutY));
    }
    if(clut == null) {
      return "unknown_clut";
    }
    final boolean hasStp = (block.usedIndexMask & clut.stpMask) != 0;
    final boolean hasNonStp = (block.usedIndexMask & clut.nonStpMask) != 0;
    if(hasStp && hasNonStp) {
      return "mixed_stp";
    }
    if(!hasStp) {
      return "opaque_only";
    }
    return "pure_stp";
  }

  /**
   * Captures the highest package load token issued so far so a deferred teardown can clear old state
   * without erasing newer packages or tokens created before the teardown runs.
   */
  public static long captureClearEpoch() {
    synchronized(TMD_PLAN_CACHE) {
      return nextPackageLoadToken - 1L;
    }
  }

  public static void clearEffectPackageParts() {
    clearEffectPackageParts(Long.MAX_VALUE);
  }

  public static void clearEffectPackageParts(final long upToToken) {
    final Set<Integer> keepPackages = new HashSet<>();
    synchronized(TMD_PLAN_CACHE) {
      final var tokenIt = ACTIVE_PACKAGE_TOKENS.entrySet().iterator();
      while(tokenIt.hasNext()) {
        final var entry = tokenIt.next();
        if(entry.getValue() > upToToken) {
          keepPackages.add(entry.getKey());
        } else {
          tokenIt.remove();
        }
      }
      synchronized(EFFECT_PART_SOURCES) {
        if(keepPackages.isEmpty()) {
          EFFECT_PART_SOURCES.clear();
        } else {
          EFFECT_PART_SOURCES.entrySet().removeIf(e -> !keepPackages.contains(e.getValue().packageId()));
        }
      }
      if(keepPackages.isEmpty()) {
        VERTEX_ANIMATED_PARTS.clear();
        TEXTURE_BLOCKS.clear();
        SCROLL_RECTS_V.clear();
        PACKAGE_CLUTS.clear();
      } else {
        TEXTURE_BLOCKS.removeIf(b -> !keepPackages.contains(b.packageId));
        PACKAGE_CLUTS.entrySet().removeIf(e -> !keepPackages.contains(e.getValue().packageId()));
        SCROLL_RECTS_V.removeIf(sr -> {
          for(final TextureBlock b : TEXTURE_BLOCKS) {
            if(rectsIntersect(sr.x, sr.y, sr.w, sr.h, b.vramX, b.vramY, b.vramW, b.vramH)) {
              return false;
            }
          }
          return true;
        });
        VERTEX_ANIMATED_PARTS.removeIf(p -> {
          final EffectPartSource src = effectSourceOf(p);
          return src == null || !keepPackages.contains(src.packageId());
        });
      }
      TMD_PLAN_CACHE.clear();
      TMD_PLAN_CACHE_TRANSLUCENT.clear();
      blockRegistryGeneration++;
      cachedBlockGeneration = -1;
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
   * Attaches the cached texture-block plan (and rounded mesh when eligible) to {@code model} only
   * when {@code objTable} positively originated from a non-excluded DEFF/HUD package and has at least
   * one eligible translucent pure-STP block. With {@link Mode#ORIGINAL}, does nothing.
   */
  public static void applyTmdEffect(final QueuedModelBattleTmd model, @Nullable final Gpu gpu, @Nullable final TmdPart objTable) {
    if(!isSmooth() || gpu == null || objTable == null) {
      return;
    }
    final EffectPartSource source = effectSourceOf(objTable);
    if(source == null) {
      return;
    }
    final boolean drawTranslucent = model.isTranslucent();
    final TmdEffectPlan plan = resolveTmdEffectPlan(objTable, EffectShapeCatalog.defaultCatalog(), MODE, drawTranslucent);
    if(plan == null) {
      return;
    }
    if(plan.hasAnyEligible()) {
      Obj roundedObj = null;
      TmdRingSubdivider.Stats stats = null;
      if(isVerticesAnimated(objTable)) {
        stats = new TmdRingSubdivider.Stats(0, 0, 0, "vertex_animated");
      } else if(objTable instanceof final TmdObjTable1c table) {
        roundedObj = table.getOrBuildRoundedObj(drawTranslucent, faceBlockMatcherForPlan(plan, drawTranslucent), plan.boundBlocks(),
          model.effectSegments(table.effectRadius()));
        stats = table.getRoundedStats();
      }
      model.effectTmdPlan(plan, roundedObj, stats);
    } else if(HdEffectSpriteLogger.ENABLED) {
      logTmdPartDraw(plan, MODE, 0, false, false, false, false, null, null);
    }
  }

  /**
   * Builds a per-original-face matcher that encodes Java's block decision into vertex {@code inFlags}
   * so subdivided sub-quads inherit their original face's decision (keeping straddling faces original).
   */
  public static TmdRingSubdivider.FaceBlockMatcher faceBlockMatcherForPlan(final TmdEffectPlan plan, final boolean drawTranslucent) {
    final List<TmdBlockBinding> blocks = plan.boundBlocks();
    return (pageX, pageY, clutX, clutY, bpp, textured, translucent, minU, minV, maxU, maxV) -> {
      if(!textured || bpp != 0 || (!translucent && !drawTranslucent)) {
        return 0;
      }
      int matchCount = 0;
      int matchedIndex = -1;
      for(int i = 0; i < blocks.size(); i++) {
        final TmdBlockBinding b = blocks.get(i);
        if(b.pageX() == pageX && b.pageY() == pageY && b.clutX() == clutX && b.clutY() == clutY
          && minU >= b.minU() && maxU <= b.maxU() && minV >= b.minV() && maxV <= b.maxV()) {
          matchCount++;
          matchedIndex = i;
        }
      }
      if(matchCount == 1 && matchedIndex < MAX_TMD_BLOCKS && blocks.get(matchedIndex).treatment() == TREATMENT_SMOOTH) {
        return (matchedIndex + 1) << TmdRingSubdivider.EFFECT_BLOCK_INDEX_SHIFT;
      }
      return TmdRingSubdivider.EFFECT_FORCE_ORIGINAL_FLAG;
    };
  }

  /** Computes and caches the texture-block smoothing plan for an eligible 3D effect part. */
  @Nullable
  public static TmdEffectPlan resolveTmdEffectPlan(@Nullable final TmdPart objTable) {
    if(!isSmooth()) {
      return null;
    }
    return resolveTmdEffectPlan(objTable, EffectShapeCatalog.defaultCatalog(), MODE, false);
  }

  static TmdEffectPlan resolveTmdEffectPlan(
    @Nullable final TmdPart objTable,
    final EffectShapeCatalog.Catalog catalog,
    final Mode mode,
    final boolean drawTranslucent
  ) {
    if(mode == Mode.ORIGINAL || objTable == null) {
      return null;
    }
    final EffectPartSource source = effectSourceOf(objTable);
    if(source == null) {
      return null;
    }

    synchronized(TMD_PLAN_CACHE) {
      if(cachedBlockGeneration != blockRegistryGeneration) {
        TMD_PLAN_CACHE.clear();
        TMD_PLAN_CACHE_TRANSLUCENT.clear();
        cachedBlockGeneration = blockRegistryGeneration;
      }

      final Map<TmdPart, TmdEffectPlan> cache = drawTranslucent ? TMD_PLAN_CACHE_TRANSLUCENT : TMD_PLAN_CACHE;
      final TmdEffectPlan cached = cache.get(objTable);
      if(cached != null) {
        return cached;
      }

      final TmdEffectPlan resolved = computeTmdEffectPlan(objTable, source, catalog, mode, drawTranslucent);
      final TmdEffectPlan stored = resolved != null ? resolved : NO_TMD_PLAN;
      cache.put(objTable, stored);
      return stored;
    }
  }

  static TmdEffectPlan computeTmdEffectPlan(
    final TmdPart objTable,
    final EffectPartSource source,
    final EffectShapeCatalog.Catalog catalog,
    final Mode mode,
    final boolean drawTranslucent
  ) {
    final boolean excluded = catalog.isPartExcluded(source.packageId(), source.partIndex(), source.objIndex());
    final Map<TmdBlockKey, TmdBlockBinding> bindings = new LinkedHashMap<>();
    final Set<ClutCoord> allCluts = new LinkedHashSet<>();
    final Set<String> blockLabels = new LinkedHashSet<>();
    final Set<String> skipReasons = new LinkedHashSet<>();
    final List<Rect4i> scrollScratch = new ArrayList<>(2);
    boolean anyTranslucentFace = false;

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
        anyTranslucentFace = true;
        final int clut = (int)MathHelper.get(data, 2, Short.BYTES);
        final int tpage = (int)MathHelper.get(data, 6, Short.BYTES);
        final int bpp = (tpage >>> 7) & 0b11;
        final int pageX = (tpage & 0xf) * 64;
        final int pageY = (tpage & 0x10) != 0 ? 256 : 0;
        final int clutX = (clut & 0x3f) * 16;
        final int clutY = clut >>> 6;
        allCluts.add(new ClutCoord(clutX, clutY));

        if(bpp != 0) {
          skipReasons.add("non_4bit");
          continue;
        }

        int minU = Integer.MAX_VALUE;
        int maxU = Integer.MIN_VALUE;
        int minV = Integer.MAX_VALUE;
        int maxV = Integer.MIN_VALUE;
        for(int k = 0; k < vertexCount; k++) {
          final int u = data[k * 4] & 0xff;
          final int v = data[k * 4 + 1] & 0xff;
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

        final List<TextureBlock> matches;
        synchronized(TMD_PLAN_CACHE) {
          matches = findContainingBlocksLocked(pageX, pageY, minU, minV, maxU, maxV);
        }
        if(matches.isEmpty()) {
          skipReasons.add("no_matching_block");
          continue;
        }
        if(matches.size() > 1) {
          skipReasons.add("ambiguous_overlap");
          for(final TextureBlock m : matches) {
            blockLabels.add(m.label());
            final TmdBlockKey mk = new TmdBlockKey(pageX, pageY, clutX, clutY, m.x, m.y, m.maxU(), m.maxV());
            bindings.put(mk, new TmdBlockBinding(
              pageX, pageY, clutX, clutY, m.x, m.y, m.maxU(), m.maxV(),
              TREATMENT_ORIGINAL, m.wrapU, m.wrapV, "ambiguous_overlap"
            ));
          }
          continue;
        }

        final TextureBlock block = matches.get(0);
        blockLabels.add(block.label());
        final TmdBlockKey key = new TmdBlockKey(pageX, pageY, clutX, clutY, block.x, block.y, block.maxU(), block.maxV());
        if(bindings.containsKey(key)) {
          continue;
        }

        final int[] scrollBounds;
        synchronized(TMD_PLAN_CACHE) {
          scrollBounds = resolveScrollBoundsLocked(block, scrollScratch);
        }
        final boolean ambiguousScroll = scrollBounds != null && scrollBounds.length == 1;
        final int sMinU = (scrollBounds != null && scrollBounds.length == 4) ? scrollBounds[0] : 0;
        final int sMinV = (scrollBounds != null && scrollBounds.length == 4) ? scrollBounds[1] : 0;
        final int sMaxU = (scrollBounds != null && scrollBounds.length == 4) ? scrollBounds[2] : -1;
        final int sMaxV = (scrollBounds != null && scrollBounds.length == 4) ? scrollBounds[3] : -1;

        final int treatment;
        final String reason;
        if(excluded) {
          treatment = TREATMENT_ORIGINAL;
          reason = "excluded_part";
        } else if(ambiguousScroll) {
          treatment = TREATMENT_ORIGINAL;
          reason = "ambiguous_scroll";
        } else {
          final String stpStatus = classifyBlock(block, clutX, clutY);
          if(!"pure_stp".equals(stpStatus)) {
            treatment = TREATMENT_ORIGINAL;
            reason = stpStatus;
          } else if(mode == Mode.ORIGINAL) {
            treatment = TREATMENT_ORIGINAL;
            reason = "mode_original";
          } else {
            treatment = TREATMENT_SMOOTH;
            reason = "block_smooth";
          }
        }

        if(treatment == TREATMENT_ORIGINAL) {
          skipReasons.add(reason);
        }
        bindings.put(key, new TmdBlockBinding(
          pageX, pageY, clutX, clutY,
          block.x, block.y, block.maxU(), block.maxV(),
          treatment, block.wrapU, block.wrapV,
          sMinU, sMinV, sMaxU, sMaxV,
          reason
        ));
      }
    }

    final String summary = blockLabels.isEmpty() ? "none" : String.join(";", blockLabels);
    if(!anyTranslucentFace) {
      return new TmdEffectPlan(source, List.of(), false, List.of(), "no_translucent_faces", "none");
    }
    if(excluded) {
      return new TmdEffectPlan(source, List.of(), false, List.copyOf(allCluts), "excluded_part", summary);
    }

    final List<TmdBlockBinding> originals = new ArrayList<>();
    final List<TmdBlockBinding> smooths = new ArrayList<>();
    for(final TmdBlockBinding b : bindings.values()) {
      if(b.treatment == TREATMENT_SMOOTH) {
        smooths.add(b);
      } else {
        originals.add(b);
      }
    }

    if(mode == Mode.ORIGINAL) {
      return new TmdEffectPlan(source, List.of(), false, List.copyOf(allCluts), "mode_original", summary);
    }
    if(smooths.isEmpty()) {
      final String reason = skipReasons.isEmpty() ? "no_matching_block" : String.join(";", skipReasons);
      return new TmdEffectPlan(source, List.copyOf(originals), false, List.copyOf(allCluts), reason, summary);
    }

    // Order original/mixed-STP blocks FIRST so a nested mixed-STP sub-block is never overridden by a larger block
    final List<TmdBlockBinding> ordered = new ArrayList<>(originals.size() + smooths.size());
    ordered.addAll(originals);
    ordered.addAll(smooths);
    if(ordered.size() > MAX_TMD_BLOCKS) {
      return new TmdEffectPlan(source, List.of(), false, List.copyOf(allCluts), "block_limit_overflow", summary);
    }

    return new TmdEffectPlan(source, List.copyOf(ordered), true, List.copyOf(allCluts), "block_smooth", summary);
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

  /** Logs one row per 3D effect part using the actual treatment chosen for the draw. */
  public static void logTmdPartDraw(
    final TmdEffectPlan plan,
    final Mode configuredMode,
    final int resolvedMode,
    final boolean useEffect,
    final boolean hasOverrides,
    final boolean hasAnimatedClut,
    final boolean shaderUsable,
    @Nullable final TmdRingSubdivider.Stats roundStats
  ) {
    logTmdPartDraw(plan, configuredMode, resolvedMode, useEffect, hasOverrides, hasAnimatedClut, shaderUsable, roundStats, null);
  }

  public static void logTmdPartDraw(
    final TmdEffectPlan plan,
    final Mode configuredMode,
    final int resolvedMode,
    final boolean useEffect,
    final boolean hasOverrides,
    final boolean hasAnimatedClut,
    final boolean shaderUsable,
    @Nullable final TmdRingSubdivider.Stats roundStats,
    @Nullable final String roundOverrideReason
  ) {
    if(!HdEffectSpriteLogger.ENABLED || plan.source() == null) {
      return;
    }

    final String treatment;
    String reason;
    if(!plan.hasAnyEligible()) {
      treatment = "original";
      reason = plan.primaryReason();
    } else if(!useEffect || resolvedMode == 0) {
      treatment = "original";
      if(hasOverrides) {
        reason = "draw_override";
      } else if(hasAnimatedClut) {
        reason = "animated_clut";
      } else if(configuredMode == Mode.ORIGINAL) {
        reason = "mode_original";
      } else if(configuredMode == Mode.COMPARE && resolvedMode == 0) {
        reason = "compare_original";
      } else if(!shaderUsable) {
        reason = "shader_unavailable";
      } else {
        reason = "mode_original";
      }
    } else {
      treatment = "smooth";
      reason = configuredMode == Mode.COMPARE ? "compare_smooth" : "block_smooth";
    }

    final int ringCount = roundStats != null ? roundStats.ringCount() : 0;
    if(useEffect && ringCount == 0) {
      final String roundReason = roundOverrideReason != null
        ? roundOverrideReason
        : (roundStats != null && roundStats.reason() != null && !roundStats.reason().isEmpty() ? roundStats.reason() : "no_grid");
      reason = reason + ";" + roundReason;
    }
    final int trisBefore = roundStats != null ? roundStats.trianglesBefore() : 0;
    final int trisAfter = roundStats != null ? roundStats.trianglesAfter() : trisBefore;
    final EffectPartSource src = plan.source();
    HdEffectSpriteLogger.logTmdPart(
      src.packageId(), src.partIndex(), src.objIndex(),
      plan.blocksSummary(), treatment, reason,
      ringCount, trisBefore, trisAfter
    );
  }

  /**
   * Packs up to {@value #MAX_TMD_BLOCKS} block entries from {@code plan} into {@code dst} (4 {@code vec4}s
   * per block). If any CLUT used by the part is currently animated, zeroes {@code dst} and returns {@code 0}
   * so the whole part stays original for that draw.
   */
  public static int packTmdBlockBuffer(
    final TmdEffectPlan plan,
    final int resolvedMode,
    final FloatBuffer dst,
    @Nullable final BiPredicate<Integer, Integer> isClutAnimated
  ) {
    if(resolvedMode == 0 || hasAnimatedClut(plan, isClutAnimated)) {
      for(int i = 0; i < TMD_BLOCK_BUFFER_FLOATS; i++) {
        dst.put(i, 0.0f);
      }
      return 0;
    }
    final List<TmdBlockBinding> blocks = plan.boundBlocks();
    if(blocks.size() > MAX_TMD_BLOCKS) {
      for(int i = 0; i < TMD_BLOCK_BUFFER_FLOATS; i++) {
        dst.put(i, 0.0f);
      }
      return 0;
    }
    final int count = blocks.size();
    for(int i = 0; i < count; i++) {
      final TmdBlockBinding b = blocks.get(i);
      final int base = i * FLOATS_PER_TMD_BLOCK;
      dst.put(base, b.pageX());
      dst.put(base + 1, b.pageY());
      dst.put(base + 2, b.clutX());
      dst.put(base + 3, b.clutY());
      dst.put(base + 4, b.minU());
      dst.put(base + 5, b.minV());
      dst.put(base + 6, b.maxU());
      dst.put(base + 7, b.maxV());
      dst.put(base + 8, b.treatment());
      dst.put(base + 9, b.wrapU() ? 1.0f : 0.0f);
      dst.put(base + 10, b.wrapV() ? 1.0f : 0.0f);
      dst.put(base + 11, 0.0f);
      if(b.scrollMaxU() >= b.scrollMinU() && b.scrollMaxV() >= b.scrollMinV()) {
        dst.put(base + 12, b.scrollMinU());
        dst.put(base + 13, b.scrollMinV());
        dst.put(base + 14, b.scrollMaxU());
        dst.put(base + 15, b.scrollMaxV());
      } else if(b.wrapV()) {
        dst.put(base + 12, b.minU());
        dst.put(base + 13, b.minV());
        dst.put(base + 14, b.maxU());
        dst.put(base + 15, b.maxV());
      } else {
        dst.put(base + 12, 0.0f);
        dst.put(base + 13, 0.0f);
        dst.put(base + 14, -1.0f);
        dst.put(base + 15, -1.0f);
      }
    }
    for(int i = count * FLOATS_PER_TMD_BLOCK; i < TMD_BLOCK_BUFFER_FLOATS; i++) {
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
      blockRegistryGeneration++;
      cachedBlockGeneration = -1;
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
