package legend.game.combat.hd;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import javax.annotation.Nullable;
import java.io.IOException;
import java.io.InputStream;
import java.nio.FloatBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Data-driven general effect shape formulas loaded from {@value #RESOURCE}.
 *
 * <p>Each bound entry maps {@code (width, height, hash)} (and optionally {@code indexHash} so
 * recoloured CLUT copies match automatically) to a compact 4-{@code vec4} GPU record indexed as
 * {@code shapeId = BASE_SHAPE_ID + gpuIndex}. Entries with {@code hash == null} are retained in
 * {@link Catalog#entries()} for documentation and validation until a hash is supplied.
 */
public final class EffectShapeCatalog {
  public static final String RESOURCE = "/legend/game/combat/hd/effect-shapes-v1.json";
  public static final int FORMAT_VERSION = 1;
  public static final int MAX_ENTRIES = 256;
  public static final int CURVE_STOPS = 8;
  public static final int FLOATS_PER_ENTRY = 16;
  public static final int BUFFER_FLOATS = MAX_ENTRIES * FLOATS_PER_ENTRY;
  public static final int BASE_SHAPE_ID = 100;

  public enum Kind {
    RADIAL(1, "radial"),
    STRIPE_U(2, "stripe_u"),
    STRIPE_V(3, "stripe_v"),
    RADIAL_SPIKES(4, "radial_spikes");

    public final int gpuCode;
    public final String jsonName;

    Kind(final int gpuCode, final String jsonName) {
      this.gpuCode = gpuCode;
      this.jsonName = jsonName;
    }

    public static Kind fromJson(final String name) {
      for(final Kind kind : values()) {
        if(kind.jsonName.equals(name)) {
          return kind;
        }
      }
      throw new IllegalArgumentException("Unknown effect shape kind: " + name);
    }
  }

  public record ShapeKey(int width, int height, long hash) { }

  public record PartRule(int packageId, int partIndex, @Nullable Integer objIndex, @Nullable String reason) {
    public boolean matches(final int pkgId, final int partIdx, final int objIdx) {
      return this.packageId == pkgId
        && this.partIndex == partIdx
        && (this.objIndex == null || this.objIndex == objIdx);
    }
  }

  public record Entry(
    String name,
    @Nullable String ref,
    int width,
    int height,
    @Nullable Long hash,
    @Nullable Long indexHash,
    Kind kind,
    float centerX,
    float centerY,
    float maxRadius,
    float[] curve,
    float crossFade,
    float spikeCount,
    float spikeAmp,
    float spikeSharpness,
    float spikePhaseRad,
    int gpuIndex
  ) {
    public boolean isBound() {
      return this.gpuIndex >= 0;
    }

    public int shapeId() {
      return this.isBound() ? BASE_SHAPE_ID + this.gpuIndex : 0;
    }
  }

  public static final class Catalog {
    private final List<Entry> entries;
    private final List<Entry> boundEntries;
    private final List<PartRule> excludedParts;
    private final Map<ShapeKey, Entry> byArgbHash;
    private final Map<ShapeKey, Entry> byIndexHash;

    Catalog(final List<Entry> entries, final List<Entry> boundEntries, final List<PartRule> excludedParts, final Map<ShapeKey, Entry> byArgbHash, final Map<ShapeKey, Entry> byIndexHash) {
      this.entries = entries;
      this.boundEntries = boundEntries;
      this.excludedParts = excludedParts;
      this.byArgbHash = byArgbHash;
      this.byIndexHash = byIndexHash;
    }

    public List<Entry> entries() {
      return this.entries;
    }

    public List<Entry> boundEntries() {
      return this.boundEntries;
    }

    public List<PartRule> excludedParts() {
      return this.excludedParts;
    }

    public boolean isPartExcluded(final int packageId, final int partIndex, final int objIndex) {
      for(final PartRule rule : this.excludedParts) {
        if(rule.matches(packageId, partIndex, objIndex)) {
          return true;
        }
      }
      return false;
    }

    public int lookupArgb(final int width, final int height, final long hash) {
      if(hash == 0L || width <= 0 || height <= 0) {
        return 0;
      }
      final Entry entry = this.byArgbHash.get(new ShapeKey(width, height, hash));
      return entry != null ? entry.shapeId() : 0;
    }

    public int lookupIndex(final int width, final int height, final long indexHash) {
      if(indexHash == 0L || width <= 0 || height <= 0) {
        return 0;
      }
      final Entry entry = this.byIndexHash.get(new ShapeKey(width, height, indexHash));
      return entry != null ? entry.shapeId() : 0;
    }

    @Nullable
    public Entry entryForShapeId(final int shapeId) {
      final int index = shapeId - BASE_SHAPE_ID;
      if(index < 0 || index >= this.boundEntries.size()) {
        return null;
      }
      return this.boundEntries.get(index);
    }

    /** Packs all bound entries into {@code dst} (4 {@code vec4}s per entry, zero-filled beyond count). */
    public void packGpuBuffer(final FloatBuffer dst) {
      final int required = BUFFER_FLOATS;
      if(dst.capacity() < required) {
        throw new IllegalArgumentException("Effect shape buffer too small: " + dst.capacity() + " < " + required);
      }
      for(int i = 0; i < required; i++) {
        dst.put(i, 0.0f);
      }
      for(final Entry entry : this.boundEntries) {
        final int base = entry.gpuIndex() * FLOATS_PER_ENTRY;
        // vec4 header: (kind, cx, cy, maxRadius)
        dst.put(base, entry.kind().gpuCode);
        dst.put(base + 1, entry.centerX());
        dst.put(base + 2, entry.centerY());
        dst.put(base + 3, entry.maxRadius());
        // vec4 params: stripes use (crossFade, 0, 0, 0); radial_spikes uses (count, amp, sharpness, phaseRad)
        if(entry.kind() == Kind.STRIPE_U || entry.kind() == Kind.STRIPE_V) {
          dst.put(base + 4, entry.crossFade());
          dst.put(base + 5, 0.0f);
          dst.put(base + 6, 0.0f);
          dst.put(base + 7, 0.0f);
        } else {
          dst.put(base + 4, entry.spikeCount());
          dst.put(base + 5, entry.spikeAmp());
          dst.put(base + 6, entry.spikeSharpness());
          dst.put(base + 7, entry.spikePhaseRad());
        }
        // vec4 curve0, curve1: 8 evenly spaced stops across [0, 1]
        for(int s = 0; s < CURVE_STOPS; s++) {
          dst.put(base + 8 + s, entry.curve()[s]);
        }
      }
    }
  }

  private static Catalog loaded;

  private EffectShapeCatalog() { }

  public static synchronized Catalog defaultCatalog() {
    if(loaded == null) {
      try(final InputStream input = EffectShapeCatalog.class.getResourceAsStream(RESOURCE)) {
        if(input == null) {
          throw new IllegalStateException("Missing bundled effect shape catalog " + RESOURCE);
        }
        loaded = parse(new String(input.readAllBytes(), StandardCharsets.UTF_8));
      } catch(final IOException e) {
        throw new IllegalStateException("Unable to read effect shape catalog " + RESOURCE, e);
      }
    }
    return loaded;
  }

  public static Catalog parse(final String json) {
    final JsonObject root = JsonParser.parseString(json).getAsJsonObject();
    require(root.has("version") && root.get("version").getAsInt() == FORMAT_VERSION, "unsupported version");
    final JsonArray shapes = root.getAsJsonArray("shapes");
    require(shapes != null, "missing shapes array");

    final List<Entry> all = new ArrayList<>();
    final List<Entry> bound = new ArrayList<>();
    final List<PartRule> excludedParts = new ArrayList<>();
    final Map<ShapeKey, Entry> byArgb = new HashMap<>();
    final Map<ShapeKey, Entry> byIndex = new HashMap<>();

    if(root.has("excludedParts") && !root.get("excludedParts").isJsonNull()) {
      for(final JsonElement elem : root.getAsJsonArray("excludedParts")) {
        final JsonObject rule = elem.getAsJsonObject();
        final int packageId = rule.get("packageId").getAsInt();
        final int partIndex = rule.get("partIndex").getAsInt();
        final Integer objIndex = rule.has("objIndex") && !rule.get("objIndex").isJsonNull() ? rule.get("objIndex").getAsInt() : null;
        final String reason = rule.has("reason") && !rule.get("reason").isJsonNull() ? rule.get("reason").getAsString() : null;
        require(packageId >= 0 && partIndex >= 0 && (objIndex == null || objIndex >= 0), "invalid excludedParts rule");
        excludedParts.add(new PartRule(packageId, partIndex, objIndex, reason));
      }
    }

    for(final JsonElement elem : shapes) {
      final JsonObject obj = elem.getAsJsonObject();
      final String name = obj.get("name").getAsString();
      final String ref = obj.has("ref") && !obj.get("ref").isJsonNull() ? obj.get("ref").getAsString() : null;
      final int width = obj.get("width").getAsInt();
      final int height = obj.get("height").getAsInt();
      require(width > 0 && height > 0, "invalid dimensions for " + name);

      final Long hash = readOptionalHexLong(obj, "hash");
      final Long indexHash = readOptionalHexLong(obj, "indexHash");
      final Kind kind = Kind.fromJson(obj.get("kind").getAsString());

      float cx = 0.5f;
      float cy = 0.5f;
      if(obj.has("center") && !obj.get("center").isJsonNull()) {
        final JsonArray center = obj.getAsJsonArray("center");
        require(center.size() == 2, "center must have 2 elements for " + name);
        cx = center.get(0).getAsFloat();
        cy = center.get(1).getAsFloat();
      }
      final float maxRadius = obj.has("maxRadius") && !obj.get("maxRadius").isJsonNull()
        ? obj.get("maxRadius").getAsFloat()
        : 0.5f;
      require(maxRadius > 0.0f, "maxRadius must be positive for " + name);

      final float[] curve = readCurve(obj.getAsJsonArray("curve"), name);
      final float crossFade = obj.has("crossFade") && !obj.get("crossFade").isJsonNull()
        ? clamp01(obj.get("crossFade").getAsFloat())
        : 0.0f;

      float spikeCount = 0.0f;
      float spikeAmp = 0.0f;
      float spikeSharpness = 1.0f;
      float spikePhaseRad = 0.0f;
      if(obj.has("spikes") && !obj.get("spikes").isJsonNull()) {
        final JsonObject spikes = obj.getAsJsonObject("spikes");
        spikeCount = spikes.has("count") ? spikes.get("count").getAsFloat() : 0.0f;
        spikeAmp = spikes.has("amplitude") ? spikes.get("amplitude").getAsFloat() : 0.0f;
        spikeSharpness = spikes.has("sharpness") ? spikes.get("sharpness").getAsFloat() : 1.0f;
        final float phaseDeg = spikes.has("phaseDeg") ? spikes.get("phaseDeg").getAsFloat() : 0.0f;
        spikePhaseRad = (float)Math.toRadians(phaseDeg);
        require(spikeCount >= 0.0f, "negative spike count for " + name);
        require(spikeSharpness > 0.0f, "spike sharpness must be positive for " + name);
      }

      final boolean isBound = (hash != null && hash != 0L) || (indexHash != null && indexHash != 0L);
      final int gpuIndex;
      if(isBound) {
        require(bound.size() < MAX_ENTRIES, "exceeded max entries (" + MAX_ENTRIES + ")");
        gpuIndex = bound.size();
      } else {
        gpuIndex = -1;
      }

      final Entry entry = new Entry(
        name, ref, width, height, hash, indexHash, kind,
        cx, cy, maxRadius, curve, crossFade,
        spikeCount, spikeAmp, spikeSharpness, spikePhaseRad, gpuIndex
      );
      all.add(entry);

      if(isBound) {
        bound.add(entry);
        if(hash != null && hash != 0L) {
          require(byArgb.put(new ShapeKey(width, height, hash), entry) == null, "duplicate hash for " + name);
        }
        if(indexHash != null && indexHash != 0L) {
          require(byIndex.put(new ShapeKey(width, height, indexHash), entry) == null, "duplicate indexHash for " + name);
        }
      }
    }

    return new Catalog(List.copyOf(all), List.copyOf(bound), List.copyOf(excludedParts), Map.copyOf(byArgb), Map.copyOf(byIndex));
  }

  /** Evaluates a 1D brightness curve at normalized {@code x} in {@code [0, 1]} (matches GLSL). */
  public static float sampleCurve(final float[] curve, final float x) {
    final float t = clamp01(x) * (CURVE_STOPS - 1);
    final int i0 = Math.min((int)Math.floor(t), CURVE_STOPS - 2);
    final float f = t - i0;
    return curve[i0] + (curve[i0 + 1] - curve[i0]) * f;
  }

  /** Evaluates brightness in {@code [0, 1]} at normalized sprite UV {@code (u, v)} (matches GLSL). */
  public static float evaluateBrightness(final Entry entry, final float u, final float v) {
    final float edge = Math.max(Math.abs(u - 0.5f), Math.abs(v - 0.5f));
    return switch(entry.kind()) {
      case RADIAL -> {
        final float dx = u - entry.centerX();
        final float dy = v - entry.centerY();
        final float rn = clamp01((float)Math.hypot(dx, dy) / Math.max(entry.maxRadius(), 1e-4f));
        final float edgeMask = 1.0f - smoothstep(0.46f, 0.495f, edge);
        yield clamp01(sampleCurve(entry.curve(), rn) * edgeMask);
      }
      case STRIPE_U -> {
        float b = sampleCurve(entry.curve(), u);
        if(entry.crossFade() > 0.0f) {
          final float cf = entry.crossFade();
          b *= smoothstep(0.0f, cf, v) * (1.0f - smoothstep(1.0f - cf, 1.0f, v));
        }
        yield clamp01(b);
      }
      case STRIPE_V -> {
        float b = sampleCurve(entry.curve(), v);
        if(entry.crossFade() > 0.0f) {
          final float cf = entry.crossFade();
          b *= smoothstep(0.0f, cf, u) * (1.0f - smoothstep(1.0f - cf, 1.0f, u));
        }
        yield clamp01(b);
      }
      case RADIAL_SPIKES -> {
        final float dx = u - entry.centerX();
        final float dy = v - entry.centerY();
        final float r = (float)Math.hypot(dx, dy);
        final float rn = clamp01(r / Math.max(entry.maxRadius(), 1e-4f));
        float b = sampleCurve(entry.curve(), rn);
        if(entry.spikeCount() > 0.0f && entry.spikeAmp() != 0.0f) {
          final float angle = (float)Math.atan2(dy, dx);
          final float cosTerm = (float)Math.cos(entry.spikeCount() * (angle - entry.spikePhaseRad()));
          final float lobe = (float)Math.pow(Math.max(0.5f + 0.5f * cosTerm, 0.0f), Math.max(entry.spikeSharpness(), 0.01f));
          final float env = smoothstep(0.02f, 0.15f, rn) * (1.0f - smoothstep(0.4f, 1.0f, rn));
          b += entry.spikeAmp() * lobe * env;
        }
        final float edgeMask = 1.0f - smoothstep(0.46f, 0.495f, edge);
        yield clamp01(b * edgeMask);
      }
    };
  }

  /**
   * Maps a brightness value {@code b} in {@code [0, 1]} to an RGB colour by blending between the
   * referenced steps of a 16-entry PS1 CLUT palette (matches GLSL {@code samplePaletteRamp}).
   * Only palette entries whose bit is set in {@code usedMask} participate; empty ({@code 0}) entries
   * are ignored while visible black STP ({@code 0x8000}) stays in the ramp at luminance {@code 0}.
   */
  public static float[] samplePalette(final int[] palette15, final int usedMask, final float brightness) {
    final float b = clamp01(brightness);
    if(b <= 0.0f || usedMask == 0) {
      return new float[] { 0.0f, 0.0f, 0.0f };
    }

    float maxLum = 0.0f;
    for(int i = 0; i < Math.min(16, palette15.length); i++) {
      if(((usedMask >>> i) & 1) == 0) {
        continue;
      }
      final int px = palette15[i] & 0xffff;
      if(px == 0) {
        continue;
      }
      final float r = (px & 0x1f) / 31.0f;
      final float g = ((px >>> 5) & 0x1f) / 31.0f;
      final float bl = ((px >>> 10) & 0x1f) / 31.0f;
      final float lum = 0.299f * r + 0.587f * g + 0.114f * bl;
      if(lum > maxLum) {
        maxLum = lum;
      }
    }
    if(maxLum <= 0.0f) {
      return new float[] { 0.0f, 0.0f, 0.0f };
    }

    float lowL = 0.0f;
    float lowR = 0.0f;
    float lowG = 0.0f;
    float lowB = 0.0f;
    float highL = 2.0f;
    float highR = 0.0f;
    float highG = 0.0f;
    float highB = 0.0f;

    for(int i = 0; i < Math.min(16, palette15.length); i++) {
      if(((usedMask >>> i) & 1) == 0) {
        continue;
      }
      final int px = palette15[i] & 0xffff;
      if(px == 0) {
        continue;
      }
      final float r = (px & 0x1f) / 31.0f;
      final float g = ((px >>> 5) & 0x1f) / 31.0f;
      final float bl = ((px >>> 10) & 0x1f) / 31.0f;
      final float l = (0.299f * r + 0.587f * g + 0.114f * bl) / maxLum;
      if(l <= b && l >= lowL) {
        lowL = l;
        lowR = r;
        lowG = g;
        lowB = bl;
      }
      if(l >= b && l <= highL) {
        highL = l;
        highR = r;
        highG = g;
        highB = bl;
      }
    }

    if(highL > 1.5f || highL - lowL <= 1e-5f) {
      return new float[] { lowR, lowG, lowB };
    }

    final float f = clamp01((b - lowL) / (highL - lowL));
    return new float[] {
      lowR + (highR - lowR) * f,
      lowG + (highG - lowG) * f,
      lowB + (highB - lowB) * f
    };
  }

  /** Resamples a JSON curve array (2..16 stops) into exactly {@value #CURVE_STOPS} stops. */
  static float[] readCurve(final JsonArray array, final String name) {
    require(array != null && array.size() >= 2 && array.size() <= 16, "curve must have 2..16 stops for " + name);
    final float[] raw = new float[array.size()];
    for(int i = 0; i < raw.length; i++) {
      raw[i] = clamp01(array.get(i).getAsFloat());
    }
    if(raw.length == CURVE_STOPS) {
      return raw;
    }
    final float[] out = new float[CURVE_STOPS];
    for(int i = 0; i < CURVE_STOPS; i++) {
      final float t = (float)i / (CURVE_STOPS - 1) * (raw.length - 1);
      final int i0 = Math.min((int)Math.floor(t), raw.length - 2);
      final float f = t - i0;
      out[i] = raw[i0] + (raw[i0 + 1] - raw[i0]) * f;
    }
    return Arrays.copyOf(out, CURVE_STOPS);
  }

  @Nullable
  private static Long readOptionalHexLong(final JsonObject obj, final String key) {
    if(!obj.has(key) || obj.get(key).isJsonNull()) {
      return null;
    }
    String text = obj.get(key).getAsString().trim();
    if(text.isEmpty()) {
      return null;
    }
    if(text.startsWith("0x") || text.startsWith("0X")) {
      text = text.substring(2);
    }
    return Long.parseUnsignedLong(text, 16);
  }

  private static float clamp01(final float x) {
    return Math.max(0.0f, Math.min(1.0f, x));
  }

  private static float smoothstep(final float e0, final float e1, final float x) {
    final float t = clamp01((x - e0) / (e1 - e0));
    return t * t * (3.0f - 2.0f * t);
  }

  private static void require(final boolean condition, final String message) {
    if(!condition) {
      throw new IllegalStateException("Invalid effect shape catalog: " + message);
    }
  }
}
