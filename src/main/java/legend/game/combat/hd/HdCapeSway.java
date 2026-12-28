package legend.game.combat.hd;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import legend.core.gte.MV;
import legend.game.Graphics;
import legend.game.Menus;
import legend.game.Scus94491BpeSegment_800b;
import legend.game.inventory.WhichMenu;
import legend.game.submap.fieldparty.FieldPartyRigSkin;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.joml.Matrix3f;
import org.joml.Matrix3fc;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector3fc;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Secondary-motion chain solver for hanging capes and similar soft chains on HD battle rigs.
 * <p>
 * {@link Chain} holds only plain maths and per-instance simulation state (no rendering, no static game state).
 * {@link #create} reads the optional {@code "sway"} object from {@code bind.json} and adapts it as a
 * {@link FieldPartyRigSkin.Corrector} chained after any existing final corrector.
 */
final class HdCapeSway {
  static final String PROPERTY = "hdbattle.sway";
  static final String DEFAULT_ROOT = "Spine2";
  static final float DEFAULT_GRAVITY = 9.81f;
  static final float DEFAULT_DAMPING = 4.0f;
  static final float DEFAULT_STIFFNESS = 18.0f;
  static final float DEFAULT_NATIVE_INFLUENCE = 0.15f;
  static final float DEFAULT_BEND_LIMIT_DEG = 35.0f;
  static final float DEFAULT_TURN_LIMIT_DEG = 30.0f;
  static final int DEFAULT_SUBSTEPS = 4;
  static final float DEFAULT_JUMP_DISTANCE = 0.5f;

  private static final int CONSTRAINT_ITERATIONS = 6;
  private static final int FINAL_PROJECTION_ITERATIONS = 16;
  private static final float MAX_TURN_LIMIT_DEG = 90.0f;
  private static final float MAX_BEND_LIMIT_DEG = 90.0f;
  private static final int MAX_SUBSTEPS = 16;
  private static final float EPS = 1.0e-5f;
  private static final Logger LOGGER = LogManager.getLogger(HdCapeSway.class);

  private static final List<CapsuleSpec> DEFAULT_CAPSULES = List.of(
    new CapsuleSpec("Spine2", "Spine", 0.14f, true),
    new CapsuleSpec("Spine", "Hips", 0.15f, true),
    new CapsuleSpec("LeftUpLeg", "LeftLeg", 0.10f, false),
    new CapsuleSpec("RightUpLeg", "RightLeg", 0.10f, false),
    new CapsuleSpec("LeftLeg", "LeftFoot", 0.08f, false),
    new CapsuleSpec("RightLeg", "RightFoot", 0.08f, false)
  );

  private HdCapeSway() { }

  /** Capsule definition in source-rig space (radius is multiplied by the rig scale). */
  record CapsuleSpec(String from, String to, float radius, boolean biasBack) { }

  /** Parsed {@code "sway"} settings from {@code bind.json}. */
  record Settings(
    String root,
    List<String> joints,
    float gravity,
    float damping,
    float stiffness,
    float nativeInfluence,
    float bendLimitDeg,
    float turnLimitDeg,
    int substeps,
    float jumpDistance,
    List<CapsuleSpec> capsules,
    boolean defaultCapsules
  ) { }

  /** World-space capsule segment updated before each {@link Chain#update} call. */
  static final class CapsuleWorld {
    final Vector3f a = new Vector3f();
    final Vector3f b = new Vector3f();
    float radius;
    boolean biasBack;

    CapsuleWorld() { }

    CapsuleWorld(final Vector3fc a, final Vector3fc b, final float radius, final boolean biasBack) {
      this.a.set(a);
      this.b.set(b);
      this.radius = radius;
      this.biasBack = biasBack;
    }

    void set(final CapsuleWorld other) {
      this.a.set(other.a);
      this.b.set(other.b);
      this.radius = other.radius;
      this.biasBack = other.biasBack;
    }

    boolean isFinite() {
      return this.a.isFinite() && this.b.isFinite() && Float.isFinite(this.radius) && this.radius >= 0.0f;
    }
  }

  /**
   * Parses the optional {@code "sway"} block from {@code bind}. Returns {@code null} when absent/null (no warning)
   * or when malformed (logs one warning).
   */
  static Settings parse(final JsonObject bind) {
    if(bind == null || !bind.has("sway") || bind.get("sway").isJsonNull()) {
      return null;
    }
    try {
      final JsonElement element = bind.get("sway");
      if(!element.isJsonObject()) {
        throw new IllegalArgumentException("sway must be a JSON object");
      }
      final JsonObject o = element.getAsJsonObject();
      final String root = optString(o, "root", DEFAULT_ROOT);
      if(root.isBlank()) {
        throw new IllegalArgumentException("sway.root must not be blank");
      }
      if(!o.has("joints") || !o.get("joints").isJsonArray()) {
        throw new IllegalArgumentException("sway.joints must be a non-empty array");
      }
      final JsonArray jointsJson = o.getAsJsonArray("joints");
      if(jointsJson.isEmpty()) {
        throw new IllegalArgumentException("sway.joints must not be empty");
      }
      final List<String> joints = new ArrayList<>(jointsJson.size());
      for(final JsonElement entry : jointsJson) {
        if(!entry.isJsonPrimitive() || !entry.getAsJsonPrimitive().isString()) {
          throw new IllegalArgumentException("sway.joints entries must be strings");
        }
        final String name = entry.getAsString();
        if(name.isBlank() || joints.contains(name)) {
          throw new IllegalArgumentException("Invalid or duplicate sway joint: " + name);
        }
        joints.add(name);
      }
      final float gravity = optFinite(o, "gravity", DEFAULT_GRAVITY, 0.0f, Float.MAX_VALUE);
      final float damping = optFinite(o, "damping", DEFAULT_DAMPING, 0.0f, 100.0f);
      final float stiffness = optFinite(o, "stiffness", DEFAULT_STIFFNESS, 0.0f, 500.0f);
      final float nativeInfluence = optFinite(o, "native_influence", DEFAULT_NATIVE_INFLUENCE, 0.0f, 1.0f);
      final float bendLimitDeg = optFinite(o, "bend_limit_deg", DEFAULT_BEND_LIMIT_DEG, 1.0f, MAX_BEND_LIMIT_DEG);
      final float turnLimitDeg = optFinite(o, "turn_limit_deg", DEFAULT_TURN_LIMIT_DEG, 1.0f, MAX_TURN_LIMIT_DEG);
      final int substeps = optInt(o, "substeps", DEFAULT_SUBSTEPS, 1, MAX_SUBSTEPS);
      final float jumpDistance = optFinite(o, "jump_distance", DEFAULT_JUMP_DISTANCE, 0.0f, Float.MAX_VALUE);
      final boolean defaultCapsules = !o.has("capsules") || o.get("capsules").isJsonNull();
      final List<CapsuleSpec> capsules;
      if(defaultCapsules) {
        capsules = DEFAULT_CAPSULES;
      } else {
        if(!o.get("capsules").isJsonArray()) {
          throw new IllegalArgumentException("sway.capsules must be an array");
        }
        final JsonArray capsJson = o.getAsJsonArray("capsules");
        capsules = new ArrayList<>(capsJson.size());
        for(final JsonElement entry : capsJson) {
          if(!entry.isJsonObject()) {
            throw new IllegalArgumentException("sway.capsules entries must be objects");
          }
          final JsonObject c = entry.getAsJsonObject();
          final String from = reqString(c, "from");
          final String to = reqString(c, "to");
          final float radius = reqFinite(c, "radius", 0.0f, Float.MAX_VALUE);
          if(radius <= 0.0f) {
            throw new IllegalArgumentException("sway.capsules radius must be positive");
          }
          final boolean biasBack;
          if(!c.has("bias_back") || c.get("bias_back").isJsonNull()) {
            biasBack = false;
          } else {
            final JsonElement bb = c.get("bias_back");
            if(!bb.isJsonPrimitive() || !bb.getAsJsonPrimitive().isBoolean()) {
              throw new IllegalArgumentException("sway.capsules bias_back must be a boolean");
            }
            biasBack = bb.getAsBoolean();
          }
          capsules.add(new CapsuleSpec(from, to, radius, biasBack));
        }
      }
      return new Settings(root, List.copyOf(joints), gravity, damping, stiffness, nativeInfluence, bendLimitDeg, turnLimitDeg, substeps, jumpDistance, List.copyOf(capsules), defaultCapsules);
    } catch(final RuntimeException e) {
      LOGGER.warn("Ignoring malformed sway settings in bind.json: {}", e.getMessage());
      return null;
    }
  }

  /**
   * Builds a {@link FieldPartyRigSkin.Corrector} for the rig's optional {@code "sway"} settings, or returns {@code null}
   * when disabled via {@code -Dhdbattle.sway=false}, absent, or malformed (logging one warning on malformed settings).
   */
  static FieldPartyRigSkin.Corrector create(final FieldPartyRigSkin rig, final JsonObject bind, final Supplier<MV> rootSupplier) {
    if("false".equalsIgnoreCase(System.getProperty(PROPERTY))) {
      return null;
    }
    final Settings settings = parse(bind);
    if(settings == null) {
      return null;
    }
    try {
      return buildCorrector(rig, settings, rootSupplier);
    } catch(final RuntimeException e) {
      LOGGER.warn("Ignoring malformed sway settings in bind.json: {}", e.getMessage());
      return null;
    }
  }

  private static FieldPartyRigSkin.Corrector buildCorrector(final FieldPartyRigSkin rig, final Settings settings, final Supplier<MV> rootSupplier) {
    final int rootJoint = rig.jointIndex(settings.root());
    if(rootJoint < 0) {
      throw new IllegalArgumentException("Unknown sway root joint: " + settings.root());
    }
    final int count = settings.joints().size();
    final int[] chainJoints = new int[count];
    final Vector3f[] pivots = new Vector3f[count];
    for(int i = 0; i < count; i++) {
      final String name = settings.joints().get(i);
      final int idx = rig.jointIndex(name);
      if(idx < 0) {
        throw new IllegalArgumentException("Unknown sway joint: " + name);
      }
      if(i > 0 && rig.parentOf(idx) != chainJoints[i - 1]) {
        throw new IllegalArgumentException("Sway joint " + name + " is not a child of " + settings.joints().get(i - 1));
      }
      chainJoints[i] = idx;
      pivots[i] = rig.pivotOf(idx);
    }
    final float scale = rig.scale();
    if(!Float.isFinite(scale) || scale <= 0.0f) {
      throw new IllegalArgumentException("Invalid rig scale for sway: " + scale);
    }
    final float[] segLengths = new float[count];
    final Vector3f[] restDirsLocal = new Vector3f[count];
    for(int i = 0; i < count; i++) {
      if(i < count - 1) {
        final Vector3f delta = new Vector3f(pivots[i + 1]).sub(pivots[i]);
        final float len = delta.length();
        if(!Float.isFinite(len) || len <= EPS) {
          throw new IllegalArgumentException("Zero-length sway segment at joint " + settings.joints().get(i));
        }
        segLengths[i] = len * scale;
        restDirsLocal[i] = delta.mul(1.0f / len);
      } else if(count >= 2) {
        segLengths[i] = segLengths[i - 1];
        restDirsLocal[i] = new Vector3f(restDirsLocal[i - 1]);
      } else {
        segLengths[i] = 0.25f * scale;
        restDirsLocal[i] = new Vector3f(0.0f, -1.0f, 0.0f);
      }
    }

    final Vector3f bodyRest = rig.pivotOf(rootJoint);
    final Vector3f upLocal = deriveUpLocal(rig, rootJoint, bodyRest);
    final Vector3f backLocal = deriveBackLocal(pivots, bodyRest, upLocal);
    final Vector3f sideLocal = deriveSideLocal(backLocal, restDirsLocal[0]);

    final List<int[]> capPairs = new ArrayList<>();
    final List<CapsuleSpec> activeSpecs = new ArrayList<>();
    for(final CapsuleSpec spec : settings.capsules()) {
      final int from = rig.jointIndex(spec.from());
      final int to = rig.jointIndex(spec.to());
      if(from < 0 || to < 0) {
        if(settings.defaultCapsules()) {
          continue;
        }
        throw new IllegalArgumentException("Unknown sway capsule joint: " + spec.from() + " -> " + spec.to());
      }
      capPairs.add(new int[] {from, to});
      activeSpecs.add(spec);
    }

    final Chain chain = new Chain(
      segLengths,
      restDirsLocal,
      backLocal,
      sideLocal,
      settings.gravity() * scale,
      settings.damping(),
      settings.stiffness(),
      settings.nativeInfluence(),
      (float)Math.toRadians(settings.bendLimitDeg()),
      (float)Math.toRadians(settings.turnLimitDeg()),
      settings.substeps(),
      settings.jumpDistance() * scale,
      activeSpecs.size()
    );

    final int[][] capsuleJoints = capPairs.toArray(new int[0][]);
    final CapsuleWorld[] capsules = new CapsuleWorld[activeSpecs.size()];
    for(int i = 0; i < activeSpecs.size(); i++) {
      final CapsuleSpec spec = activeSpecs.get(i);
      capsules[i] = new CapsuleWorld(new Vector3f(), new Vector3f(), spec.radius() * scale, spec.biasBack());
    }
    final Vector3f[] nativeDirsWorld = new Vector3f[count];
    final Matrix3f[] solvedMappings = new Matrix3f[count];
    for(int i = 0; i < count; i++) {
      nativeDirsWorld[i] = new Vector3f();
      solvedMappings[i] = new Matrix3f();
    }
    final Matrix3f rootRot = new Matrix3f();
    final Matrix3f bodyModelRot = new Matrix3f();
    final Matrix3f bodyWorldRot = new Matrix3f();
    final Vector3f rootPos = new Vector3f();
    final Vector3f anchorWorld = new Vector3f();

    return (r, mappings, model) -> {
      final MV root = rootSupplier.get();
      if(root == null) {
        return;
      }
      rootRot.set(root);
      bodyModelRot.set(mappings[rootJoint]);
      bodyWorldRot.set(rootRot).mul(bodyModelRot);
      if(model != null) {
        rootPos.set(r.rootPosition(model));
      } else {
        rootPos.zero();
      }
      final Vector3f[] modelPositions = r.chainPositions(mappings);
      transformWorld(rootRot, root.transfer, rootPos, modelPositions[chainJoints[0]], anchorWorld);
      for(int i = 0; i < count; i++) {
        mappings[chainJoints[i]].transform(restDirsLocal[i], nativeDirsWorld[i]);
        rootRot.transform(nativeDirsWorld[i]);
        if(nativeDirsWorld[i].isFinite() && nativeDirsWorld[i].lengthSquared() > EPS * EPS) {
          nativeDirsWorld[i].normalize();
        } else {
          bodyWorldRot.transform(restDirsLocal[i], nativeDirsWorld[i]);
        }
      }
      for(int i = 0; i < capsuleJoints.length; i++) {
        transformWorld(rootRot, root.transfer, rootPos, modelPositions[capsuleJoints[i][0]], capsules[i].a);
        transformWorld(rootRot, root.transfer, rootPos, modelPositions[capsuleJoints[i][1]], capsules[i].b);
      }
      final long step = Integer.toUnsignedLong(Scus94491BpeSegment_800b.tickCount_800bb0fc);
      final boolean paused = Menus.whichMenu_800bdc38 != WhichMenu.NONE_0;
      final float dt = Math.max(1, Graphics.vsyncMode_8007a3b8) / 60.0f;
      chain.update(step, paused, dt, anchorWorld, bodyWorldRot, nativeDirsWorld, capsules);
      chain.computeModelMappings(rootRot, bodyModelRot, solvedMappings);
      for(int i = 0; i < count; i++) {
        mappings[chainJoints[i]].set(solvedMappings[i]);
      }
    };
  }

  private static void transformWorld(final Matrix3fc rootRot, final Vector3fc rootTrans, final Vector3fc modelRootPos, final Vector3fc chainPos, final Vector3f out) {
    out.set(chainPos).add(modelRootPos);
    rootRot.transform(out).add(rootTrans);
  }

  private static Vector3f deriveUpLocal(final FieldPartyRigSkin rig, final int rootJoint, final Vector3f bodyRest) {
    final int hips = rig.jointIndex("Hips");
    if(hips >= 0 && hips != rootJoint) {
      final Vector3f up = new Vector3f(bodyRest).sub(rig.pivotOf(hips));
      if(up.isFinite() && up.lengthSquared() > EPS * EPS) {
        return up.normalize();
      }
    }
    return new Vector3f(0.0f, 1.0f, 0.0f);
  }

  private static Vector3f deriveBackLocal(final Vector3f[] pivots, final Vector3f bodyRest, final Vector3f upLocal) {
    final Vector3f mean = new Vector3f();
    for(final Vector3f p : pivots) {
      mean.add(p.x - bodyRest.x, p.y - bodyRest.y, p.z - bodyRest.z);
    }
    mean.mul(1.0f / pivots.length);
    mean.fma(-mean.dot(upLocal), upLocal);
    if(mean.isFinite() && mean.lengthSquared() > EPS * EPS) {
      return mean.normalize();
    }
    final Vector3f first = new Vector3f(pivots[0]).sub(bodyRest);
    first.fma(-first.dot(upLocal), upLocal);
    if(first.isFinite() && first.lengthSquared() > EPS * EPS) {
      return first.normalize();
    }
    return new Vector3f(0.0f, 0.0f, -1.0f);
  }

  private static Vector3f deriveSideLocal(final Vector3f backLocal, final Vector3f restDir0) {
    final Vector3f side = new Vector3f(backLocal).cross(restDir0);
    if(side.isFinite() && side.lengthSquared() > EPS * EPS) {
      return side.normalize();
    }
    side.set(1.0f, 0.0f, 0.0f).cross(restDir0);
    if(side.isFinite() && side.lengthSquared() > EPS * EPS) {
      return side.normalize();
    }
    return new Vector3f(0.0f, 0.0f, 1.0f).cross(restDir0).normalize();
  }

  private static String optString(final JsonObject o, final String key, final String fallback) {
    if(!o.has(key) || o.get(key).isJsonNull()) {
      return fallback;
    }
    final JsonElement e = o.get(key);
    if(!e.isJsonPrimitive() || !e.getAsJsonPrimitive().isString()) {
      throw new IllegalArgumentException("sway." + key + " must be a string");
    }
    return e.getAsString();
  }

  private static String reqString(final JsonObject o, final String key) {
    if(!o.has(key) || o.get(key).isJsonNull()) {
      throw new IllegalArgumentException("Missing sway field: " + key);
    }
    final JsonElement e = o.get(key);
    if(!e.isJsonPrimitive() || !e.getAsJsonPrimitive().isString()) {
      throw new IllegalArgumentException("sway." + key + " must be a string");
    }
    final String value = e.getAsString();
    if(value.isBlank()) {
      throw new IllegalArgumentException("sway." + key + " must not be blank");
    }
    return value;
  }

  private static float optFinite(final JsonObject o, final String key, final float fallback, final float min, final float max) {
    if(!o.has(key) || o.get(key).isJsonNull()) {
      return fallback;
    }
    return reqFinite(o, key, min, max);
  }

  private static float reqFinite(final JsonObject o, final String key, final float min, final float max) {
    if(!o.has(key) || o.get(key).isJsonNull()) {
      throw new IllegalArgumentException("Missing sway numeric field: " + key);
    }
    final JsonElement e = o.get(key);
    if(!e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber()) {
      throw new IllegalArgumentException("sway." + key + " must be a number");
    }
    final float v = e.getAsFloat();
    if(!Float.isFinite(v) || v < min || v > max) {
      throw new IllegalArgumentException("sway." + key + " out of range: " + v);
    }
    return v;
  }

  private static int optInt(final JsonObject o, final String key, final int fallback, final int min, final int max) {
    if(!o.has(key) || o.get(key).isJsonNull()) {
      return fallback;
    }
    final JsonElement e = o.get(key);
    if(!e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber()) {
      throw new IllegalArgumentException("sway." + key + " must be an integer");
    }
    final double d = e.getAsDouble();
    if(!Double.isFinite(d) || d != Math.rint(d) || d < min || d > max) {
      throw new IllegalArgumentException("sway." + key + " out of range: " + d);
    }
    return (int)d;
  }

  private static float clamp(final float v, final float lo, final float hi) {
    return Math.max(lo, Math.min(hi, v));
  }

  /**
   * Pure-maths fixed-length chain simulator in world space (PS1 convention: +Y is down).
   * Contains no rendering references and no static mutable state.
   */
  static final class Chain {
    private final int count;
    private final float[] segLen;
    private final float totalLen;
    private final Vector3f[] restDirsLocal;
    private final Vector3f backLocal;
    private final Vector3f sideLocal;
    private final float gravity;
    private final float damping;
    private final float stiffness;
    private final float nativeInfluence;
    private final float bendLimitRad;
    private final float turnLimitRad;
    private final int substeps;
    private final float jumpDistance;

    private final Vector3f[] p;
    private final Vector3f[] v;
    private final Vector3f[] pBefore;
    private final Vector3f[] dir;
    private final Vector3f[] lastDir;
    private final Vector3f[] targetPos;
    private final Vector3f[] subRestDirs;
    private final Vector3f[] prevNativeDirs;
    private final Vector3f prevAnchor = new Vector3f();
    private final Matrix3f prevBodyRot = new Matrix3f();
    private final Quaternionf prevBodyQuat = new Quaternionf();
    private final Quaternionf curBodyQuat = new Quaternionf();
    private final Quaternionf subBodyQuat = new Quaternionf();
    private final Matrix3f subBodyRot = new Matrix3f();
    private final CapsuleWorld[] prevCapsules;
    private final CapsuleWorld[] subCapsules;

    private final Vector3f tmpA = new Vector3f();
    private final Vector3f tmpB = new Vector3f();
    private final Vector3f tmpC = new Vector3f();
    private final Vector3f tmpD = new Vector3f();
    private final Vector3f tmpSide = new Vector3f();
    private final Vector3f tmpBendDir = new Vector3f();
    private final Vector3f tmpAxis = new Vector3f();
    private final Quaternionf tmpQuat = new Quaternionf();
    private final Matrix3f tmpInvRoot = new Matrix3f();

    private boolean initialized;
    private long lastStep = Long.MIN_VALUE;
    private int prevCapsuleCount;
    private int resetCount;

    Chain(
      final float[] segLen,
      final Vector3f[] restDirsLocal,
      final Vector3f backLocal,
      final Vector3f sideLocal,
      final float gravity,
      final float damping,
      final float stiffness,
      final float nativeInfluence,
      final float bendLimitRad,
      final float turnLimitRad,
      final int substeps,
      final float jumpDistance,
      final int capsuleCount
    ) {
      if(segLen.length == 0 || segLen.length != restDirsLocal.length) {
        throw new IllegalArgumentException("Invalid sway chain length");
      }
      this.count = segLen.length;
      this.segLen = segLen.clone();
      float sum = 0.0f;
      this.restDirsLocal = new Vector3f[this.count];
      for(int i = 0; i < this.count; i++) {
        if(!Float.isFinite(this.segLen[i]) || this.segLen[i] <= EPS) {
          throw new IllegalArgumentException("Invalid sway segment length: " + this.segLen[i]);
        }
        sum += this.segLen[i];
        this.restDirsLocal[i] = new Vector3f(restDirsLocal[i]).normalize();
      }
      this.totalLen = sum;
      this.backLocal = new Vector3f(backLocal).normalize();
      this.sideLocal = new Vector3f(sideLocal).normalize();
      this.gravity = gravity;
      this.damping = damping;
      this.stiffness = stiffness;
      this.nativeInfluence = clamp(nativeInfluence, 0.0f, 1.0f);
      this.bendLimitRad = clamp(bendLimitRad, 0.0f, (float)Math.toRadians(MAX_BEND_LIMIT_DEG));
      this.turnLimitRad = clamp(turnLimitRad, 0.0f, (float)Math.toRadians(MAX_TURN_LIMIT_DEG));
      this.substeps = Math.max(1, Math.min(MAX_SUBSTEPS, substeps));
      this.jumpDistance = jumpDistance;

      this.p = new Vector3f[this.count + 1];
      this.v = new Vector3f[this.count + 1];
      this.pBefore = new Vector3f[this.count + 1];
      this.targetPos = new Vector3f[this.count + 1];
      for(int i = 0; i <= this.count; i++) {
        this.p[i] = new Vector3f();
        this.v[i] = new Vector3f();
        this.pBefore[i] = new Vector3f();
        this.targetPos[i] = new Vector3f();
      }
      this.dir = new Vector3f[this.count];
      this.lastDir = new Vector3f[this.count];
      this.subRestDirs = new Vector3f[this.count];
      this.prevNativeDirs = new Vector3f[this.count];
      for(int i = 0; i < this.count; i++) {
        this.dir[i] = new Vector3f(0.0f, 1.0f, 0.0f);
        this.lastDir[i] = new Vector3f(0.0f, 1.0f, 0.0f);
        this.subRestDirs[i] = new Vector3f(0.0f, 1.0f, 0.0f);
        this.prevNativeDirs[i] = new Vector3f(0.0f, 1.0f, 0.0f);
      }
      this.prevCapsules = new CapsuleWorld[Math.max(0, capsuleCount)];
      this.subCapsules = new CapsuleWorld[Math.max(0, capsuleCount)];
      for(int i = 0; i < this.prevCapsules.length; i++) {
        this.prevCapsules[i] = new CapsuleWorld();
        this.subCapsules[i] = new CapsuleWorld();
      }
    }

    int segmentCount() {
      return this.count;
    }

    float segmentLength(final int i) {
      return this.segLen[i];
    }

    boolean initialized() {
      return this.initialized;
    }

    long lastStep() {
      return this.lastStep;
    }

    int resetCount() {
      return this.resetCount;
    }

    Vector3f point(final int i) {
      return new Vector3f(this.p[i]);
    }

    Vector3f velocity(final int i) {
      return new Vector3f(this.v[i]);
    }

    Vector3f direction(final int i) {
      return new Vector3f(this.dir[i]);
    }

    void reset() {
      this.initialized = false;
      this.lastStep = Long.MIN_VALUE;
      this.prevCapsuleCount = 0;
    }

    /**
     * Advances the chain at most once per step. Returns {@code true} when physics advanced,
     * {@code false} when held (paused or duplicate step) or reset (first call, gap, jump, or non-finite input).
     */
    boolean update(
      final long step,
      final boolean paused,
      final float dt,
      final Vector3fc anchorWorld,
      final Matrix3fc bodyWorldRot,
      final Vector3fc[] nativeDirsWorld,
      final CapsuleWorld[] capsules
    ) {
      if(!inputsFinite(dt, anchorWorld, bodyWorldRot, nativeDirsWorld, capsules)) {
        this.resetToSafeRest(step, anchorWorld, bodyWorldRot);
        return false;
      }
      if(paused && this.initialized) {
        return false;
      }
      if(this.initialized && step == this.lastStep) {
        return false;
      }
      if(!this.initialized || step < this.lastStep || step - this.lastStep > 1L) {
        this.resetToRest(step, anchorWorld, bodyWorldRot, nativeDirsWorld, capsules);
        return false;
      }
      final float moveDist = anchorWorld.distance(this.prevAnchor);
      if(!Float.isFinite(moveDist) || (this.jumpDistance > 0.0f && moveDist > this.jumpDistance)) {
        this.resetToRest(step, anchorWorld, bodyWorldRot, nativeDirsWorld, capsules);
        return false;
      }

      if(dt <= 0.0f) {
        return false;
      }

      final float clampedDt = Math.min(dt, 0.2f);
      final float h = clampedDt / this.substeps;
      final float dampFactor = (float)Math.exp(-this.damping * h);
      final float maxSpeed = this.totalLen * 40.0f;
      final int capCount = Math.min(this.prevCapsules.length, capsules == null ? 0 : capsules.length);

      this.prevBodyQuat.setFromNormalized(this.prevBodyRot);
      this.curBodyQuat.setFromNormalized(bodyWorldRot);
      if(this.prevBodyQuat.dot(this.curBodyQuat) < 0.0f) {
        this.curBodyQuat.set(-this.curBodyQuat.x, -this.curBodyQuat.y, -this.curBodyQuat.z, -this.curBodyQuat.w);
      }

      for(int s = 0; s < this.substeps; s++) {
        final float alpha = (s + 1) / (float)this.substeps;
        final Vector3f subAnchor = this.prevAnchor.lerp(anchorWorld, alpha, this.tmpA);
        this.prevBodyQuat.slerp(this.curBodyQuat, alpha, this.subBodyQuat).normalize();
        this.subBodyRot.set(this.subBodyQuat);
        final Vector3f subBack = this.subBodyRot.transform(this.backLocal, this.tmpB);
        final Vector3f subBackNormal = backNormal(subBack, this.tmpC);
        this.subBodyRot.transform(this.sideLocal, this.tmpSide).normalize();

        for(int i = 0; i < this.count; i++) {
          this.subBodyRot.transform(this.restDirsLocal[i], this.subRestDirs[i]).normalize();
          final Vector3f targetDir = this.tmpD.set(this.subRestDirs[i]);
          if(this.nativeInfluence > 0.0f && nativeDirsWorld != null && i < nativeDirsWorld.length && nativeDirsWorld[i] != null) {
            final Vector3f nat = new Vector3f(this.prevNativeDirs[i]).lerp(nativeDirsWorld[i], alpha);
            if(nat.isFinite() && nat.lengthSquared() > EPS * EPS) {
              nat.normalize();
              targetDir.lerp(nat, this.nativeInfluence);
              if(targetDir.isFinite() && targetDir.lengthSquared() > EPS * EPS) {
                targetDir.normalize();
              } else {
                targetDir.set(this.subRestDirs[i]);
              }
            }
          }
          if(i == 0) {
            this.targetPos[0].set(subAnchor);
          }
          this.targetPos[i + 1].set(this.targetPos[i]).fma(this.segLen[i], targetDir);
        }

        for(int c = 0; c < capCount; c++) {
          if(c < this.prevCapsuleCount) {
            this.prevCapsules[c].a.lerp(capsules[c].a, alpha, this.subCapsules[c].a);
            this.prevCapsules[c].b.lerp(capsules[c].b, alpha, this.subCapsules[c].b);
          } else {
            this.subCapsules[c].a.set(capsules[c].a);
            this.subCapsules[c].b.set(capsules[c].b);
          }
          this.subCapsules[c].radius = capsules[c].radius;
          this.subCapsules[c].biasBack = capsules[c].biasBack;
        }

        this.p[0].set(subAnchor);
        this.v[0].zero();
        for(int i = 1; i <= this.count; i++) {
          this.pBefore[i].set(this.p[i]);
          final float layerWeight = 1.0f - 0.45f * (i - 1) / Math.max(1, this.count - 1);
          final float k = this.stiffness * layerWeight;
          final float ax = (this.targetPos[i].x - this.p[i].x) * k;
          final float ay = this.gravity + (this.targetPos[i].y - this.p[i].y) * k;
          final float az = (this.targetPos[i].z - this.p[i].z) * k;
          this.v[i].mul(dampFactor).add(ax * h, ay * h, az * h);
          clampLength(this.v[i], maxSpeed);
          this.p[i].fma(h, this.v[i]);
        }

        for(int iter = 0; iter < CONSTRAINT_ITERATIONS; iter++) {
          for(int i = 1; i <= this.count; i++) {
            final float len = this.segLen[i - 1];
            projectDistance(this.p[i - 1], this.p[i], len, this.subRestDirs[i - 1]);
            final Vector3f ref;
            if(i == 1) {
              ref = this.subRestDirs[0];
            } else {
              ref = this.tmpD.set(this.p[i - 1]).sub(this.p[i - 2]);
              if(ref.isFinite() && ref.lengthSquared() > EPS * EPS) {
                ref.normalize();
              } else {
                ref.set(this.subRestDirs[i - 2]);
              }
            }
            this.applyBendLimit(this.p[i - 1], this.p[i], ref, len, this.bendLimitRad, this.tmpSide);
            applyBackPlane(subAnchor, subBackNormal, this.p[i]);
            projectDistance(this.p[i - 1], this.p[i], len, this.subRestDirs[i - 1]);
            for(int c = 0; c < capCount; c++) {
              pushOutOfCapsule(this.p[i], this.subCapsules[c], subBackNormal, len * 1.0e-3f);
            }
          }
        }

        for(int i = 1; i <= this.count; i++) {
          final float len = this.segLen[i - 1];
          final Vector3f cand = this.tmpD.set(this.p[i]);
          projectDistance(this.p[i - 1], cand, len, this.subRestDirs[i - 1]);
          if(outsideAllCapsules(cand, this.subCapsules, capCount)) {
            this.p[i].set(cand);
          }
          this.v[i].set(this.p[i]).sub(this.pBefore[i]).mul(1.0f / h);
          clampLength(this.v[i], maxSpeed);
        }
      }

      // Enforce per-step turn limit and bend limit on the resulting chain directions.
      final Vector3f endBack = bodyWorldRot.transform(this.backLocal, this.tmpB);
      final Vector3f endBackNormal = backNormal(endBack, this.tmpC);
      bodyWorldRot.transform(this.sideLocal, this.tmpSide).normalize();
      for(int i = 0; i < this.count; i++) {
        bodyWorldRot.transform(this.restDirsLocal[i], this.subRestDirs[i]).normalize();
        final Vector3f d = this.dir[i].set(this.p[i + 1]).sub(this.p[i]);
        if(d.isFinite() && d.lengthSquared() > EPS * EPS) {
          d.normalize();
        } else {
          d.set(this.lastDir[i]);
        }
        this.clampAngle(this.lastDir[i], d, this.turnLimitRad, this.tmpSide);
      }
      for(int pass = 0; pass < 2; pass++) {
        for(int i = 0; i < this.count; i++) {
          final Vector3f ref = i == 0 ? this.subRestDirs[0] : this.dir[i - 1];
          this.clampAngle(ref, this.dir[i], this.bendLimitRad, this.tmpSide);
          this.clampAngle(this.lastDir[i], this.dir[i], this.turnLimitRad, this.tmpSide);
        }
      }
      // Walk from anchor down on the fixed-length chain, correcting dir for back-plane and capsule contact.
      // Turn limit remains the hard limit when limits and capsules conflict.
      this.p[0].set(anchorWorld);
      for(int i = 0; i < this.count; i++) {
        final Vector3f ref = i == 0 ? this.subRestDirs[0] : this.dir[i - 1];
        this.clampAngle(ref, this.dir[i], this.bendLimitRad, this.tmpSide);
        this.clampAngle(this.lastDir[i], this.dir[i], this.turnLimitRad, this.tmpSide);
        final float tol = Math.max(EPS, this.segLen[i] * 1.0e-5f);
        final float tolSq = tol * tol;
        for(int iter = 0; iter < FINAL_PROJECTION_ITERATIONS; iter++) {
          this.p[i + 1].set(this.p[i]).fma(this.segLen[i], this.dir[i]);
          this.tmpA.set(this.p[i + 1]);
          applyBackPlane(anchorWorld, endBackNormal, this.p[i + 1]);
          for(int c = 0; c < capCount; c++) {
            pushOutOfCapsule(this.p[i + 1], capsules[c], endBackNormal, 0.0f);
          }
          if(this.tmpA.distanceSquared(this.p[i + 1]) <= tolSq) {
            break;
          }
          final Vector3f d = this.tmpA.set(this.p[i + 1]).sub(this.p[i]);
          if(d.isFinite() && d.lengthSquared() > EPS * EPS) {
            d.normalize();
          } else {
            d.set(this.lastDir[i]);
          }
          this.clampAngle(ref, d, this.bendLimitRad, this.tmpSide);
          this.clampAngle(this.lastDir[i], d, this.turnLimitRad, this.tmpSide);
          if(d.distanceSquared(this.dir[i]) <= 1.0e-10f) {
            break;
          }
          this.dir[i].set(d);
        }
        this.p[i + 1].set(this.p[i]).fma(this.segLen[i], this.dir[i]);
      }

      if(!this.stateFinite()) {
        this.resetToSafeRest(step, anchorWorld, bodyWorldRot);
        return false;
      }

      for(int i = 0; i < this.count; i++) {
        this.lastDir[i].set(this.dir[i]);
        if(nativeDirsWorld != null && i < nativeDirsWorld.length && nativeDirsWorld[i] != null && nativeDirsWorld[i].isFinite()) {
          this.prevNativeDirs[i].set(nativeDirsWorld[i]);
        } else {
          this.prevNativeDirs[i].set(this.subRestDirs[i]);
        }
      }
      for(int c = 0; c < capCount; c++) {
        this.prevCapsules[c].set(capsules[c]);
      }
      this.prevCapsuleCount = capCount;
      this.prevAnchor.set(anchorWorld);
      this.prevBodyRot.set(bodyWorldRot);
      this.lastStep = step;
      return true;
    }

    /**
     * Converts the solved world-space segment directions back into model-space joint rotations.
     * Each joint receives its axial roll from {@code bodyModelRot} via a pure swing quaternion, preventing twist or pinching.
     */
    void computeModelMappings(final Matrix3fc rootWorldRot, final Matrix3fc bodyModelRot, final Matrix3f[] out) {
      if(!rootWorldRot.isFinite() || !bodyModelRot.isFinite() || Math.abs(rootWorldRot.determinant()) < EPS) {
        for(int i = 0; i < this.count; i++) {
          out[i].set(bodyModelRot.isFinite() ? bodyModelRot : new Matrix3f());
        }
        return;
      }
      this.tmpInvRoot.set(rootWorldRot).invert();
      for(int i = 0; i < this.count; i++) {
        final Vector3f dirModel = this.tmpA.set(this.dir[i]);
        this.tmpInvRoot.transform(dirModel);
        if(!dirModel.isFinite() || dirModel.lengthSquared() <= EPS * EPS) {
          out[i].set(bodyModelRot);
          continue;
        }
        dirModel.normalize();
        final Vector3f restModel = this.tmpB.set(this.restDirsLocal[i]);
        bodyModelRot.transform(restModel);
        if(!restModel.isFinite() || restModel.lengthSquared() <= EPS * EPS) {
          out[i].set(bodyModelRot);
          continue;
        }
        restModel.normalize();
        final float dot = clamp(restModel.dot(dirModel), -1.0f, 1.0f);
        if(dot < -0.999f) {
          final Vector3f axis = bodyModelRot.transform(this.sideLocal, this.tmpC).normalize();
          this.tmpQuat.rotationAxis((float)Math.PI, axis.x, axis.y, axis.z);
        } else {
          this.tmpQuat.rotationTo(restModel, dirModel);
        }
        out[i].set(this.tmpQuat).mul(bodyModelRot);
        if(!out[i].isFinite() || out[i].determinant() <= 0.0f) {
          out[i].set(bodyModelRot);
        }
      }
    }

    private void resetToRest(
      final long step,
      final Vector3fc anchorWorld,
      final Matrix3fc bodyWorldRot,
      final Vector3fc[] nativeDirsWorld,
      final CapsuleWorld[] capsules
    ) {
      this.p[0].set(anchorWorld);
      this.v[0].zero();
      for(int i = 0; i < this.count; i++) {
        bodyWorldRot.transform(this.restDirsLocal[i], this.dir[i]).normalize();
        this.lastDir[i].set(this.dir[i]);
        this.subRestDirs[i].set(this.dir[i]);
        this.p[i + 1].set(this.p[i]).fma(this.segLen[i], this.dir[i]);
        this.v[i + 1].zero();
        if(nativeDirsWorld != null && i < nativeDirsWorld.length && nativeDirsWorld[i] != null && nativeDirsWorld[i].isFinite()) {
          this.prevNativeDirs[i].set(nativeDirsWorld[i]);
        } else {
          this.prevNativeDirs[i].set(this.dir[i]);
        }
      }
      final int capCount = Math.min(this.prevCapsules.length, capsules == null ? 0 : capsules.length);
      for(int c = 0; c < capCount; c++) {
        this.prevCapsules[c].set(capsules[c]);
      }
      this.prevCapsuleCount = capCount;
      this.prevAnchor.set(anchorWorld);
      this.prevBodyRot.set(bodyWorldRot);
      this.lastStep = step;
      this.initialized = true;
      this.resetCount++;
    }

    private void resetToSafeRest(final long step, final Vector3fc anchorWorld, final Matrix3fc bodyWorldRot) {
      final Vector3f safeAnchor = anchorWorld != null && anchorWorld.isFinite() ? new Vector3f(anchorWorld) : new Vector3f();
      final Matrix3f safeRot = bodyWorldRot != null && bodyWorldRot.isFinite() && Math.abs(bodyWorldRot.determinant()) > EPS
        ? new Matrix3f(bodyWorldRot)
        : new Matrix3f();
      this.resetToRest(step, safeAnchor, safeRot, null, null);
    }

    private boolean inputsFinite(
      final float dt,
      final Vector3fc anchorWorld,
      final Matrix3fc bodyWorldRot,
      final Vector3fc[] nativeDirsWorld,
      final CapsuleWorld[] capsules
    ) {
      if(!Float.isFinite(dt) || anchorWorld == null || !anchorWorld.isFinite() || bodyWorldRot == null || !bodyWorldRot.isFinite()) {
        return false;
      }
      if(Math.abs(bodyWorldRot.determinant()) < EPS) {
        return false;
      }
      if(nativeDirsWorld != null) {
        for(final Vector3fc d : nativeDirsWorld) {
          if(d != null && !d.isFinite()) {
            return false;
          }
        }
      }
      if(capsules != null) {
        for(final CapsuleWorld c : capsules) {
          if(c == null || !c.isFinite()) {
            return false;
          }
        }
      }
      return true;
    }

    private boolean stateFinite() {
      for(int i = 0; i <= this.count; i++) {
        if(!this.p[i].isFinite() || !this.v[i].isFinite()) {
          return false;
        }
      }
      for(int i = 0; i < this.count; i++) {
        if(!this.dir[i].isFinite() || !this.lastDir[i].isFinite()) {
          return false;
        }
      }
      return true;
    }

    private static Vector3f backNormal(final Vector3fc backWorld, final Vector3f out) {
      final float hx = backWorld.x();
      final float hz = backWorld.z();
      final float hLenSq = hx * hx + hz * hz;
      if(hLenSq > 0.04f) {
        final float inv = 1.0f / (float)Math.sqrt(hLenSq);
        return out.set(hx * inv, 0.0f, hz * inv);
      }
      return out.set(backWorld).normalize();
    }

    private static void clampLength(final Vector3f v, final float maxLen) {
      final float lenSq = v.lengthSquared();
      if(lenSq > maxLen * maxLen) {
        v.mul(maxLen / (float)Math.sqrt(lenSq));
      }
    }

    private static void projectDistance(final Vector3fc anchor, final Vector3f p, final float len, final Vector3fc fallbackDir) {
      final float dx = p.x - anchor.x();
      final float dy = p.y - anchor.y();
      final float dz = p.z - anchor.z();
      final float distSq = dx * dx + dy * dy + dz * dz;
      if(distSq > EPS * EPS) {
        final float scale = len / (float)Math.sqrt(distSq);
        p.set(anchor.x() + dx * scale, anchor.y() + dy * scale, anchor.z() + dz * scale);
      } else {
        p.set(anchor).fma(len, fallbackDir);
      }
    }

    private void applyBendLimit(final Vector3fc parent, final Vector3f child, final Vector3fc refDir, final float len, final float maxRad, final Vector3fc fallbackAxis) {
      final Vector3f d = this.tmpBendDir.set(child).sub(parent);
      if(d.lengthSquared() <= EPS * EPS) {
        child.set(parent).fma(len, refDir);
        return;
      }
      d.normalize();
      this.clampAngle(refDir, d, maxRad, fallbackAxis);
      child.set(parent).fma(len, d);
    }

    private void clampAngle(final Vector3fc refDir, final Vector3f dir, final float maxRad, final Vector3fc fallbackAxis) {
      final float dot = clamp(refDir.dot(dir), -1.0f, 1.0f);
      final float cosMax = (float)Math.cos(maxRad);
      if(dot >= cosMax) {
        return;
      }
      final Vector3f axis = this.tmpAxis.set(refDir).cross(dir);
      if(axis.lengthSquared() <= EPS * EPS) {
        axis.set(fallbackAxis);
        if(axis.lengthSquared() <= EPS * EPS) {
          axis.set(1.0f, 0.0f, 0.0f);
        }
      }
      axis.normalize();
      this.tmpQuat.rotationAxis(maxRad, axis.x, axis.y, axis.z).transform(refDir, dir).normalize();
    }

    private static void applyBackPlane(final Vector3fc anchor, final Vector3fc backNormal, final Vector3f p) {
      final float signed = (p.x - anchor.x()) * backNormal.x() + (p.y - anchor.y()) * backNormal.y() + (p.z - anchor.z()) * backNormal.z();
      if(signed < 0.0f) {
        p.fma(-signed, backNormal);
      }
    }

    private static void pushOutOfCapsule(final Vector3f p, final CapsuleWorld cap, final Vector3fc backNormal, final float margin) {
      final float r = cap.radius + margin;
      final float abx = cap.b.x - cap.a.x;
      final float aby = cap.b.y - cap.a.y;
      final float abz = cap.b.z - cap.a.z;
      final float lenSq = abx * abx + aby * aby + abz * abz;
      final float t = lenSq > EPS * EPS
        ? clamp(((p.x - cap.a.x) * abx + (p.y - cap.a.y) * aby + (p.z - cap.a.z) * abz) / lenSq, 0.0f, 1.0f)
        : 0.0f;
      final float cx = cap.a.x + t * abx;
      final float cy = cap.a.y + t * aby;
      final float cz = cap.a.z + t * abz;
      final float dx = p.x - cx;
      final float dy = p.y - cy;
      final float dz = p.z - cz;
      final float distSq = dx * dx + dy * dy + dz * dz;
      if(distSq >= r * r) {
        return;
      }
      final float dotBack = dx * backNormal.x() + dy * backNormal.y() + dz * backNormal.z();
      if(cap.biasBack && dotBack < 0.0f) {
        final float px = dx - dotBack * backNormal.x();
        final float py = dy - dotBack * backNormal.y();
        final float pz = dz - dotBack * backNormal.z();
        final float perpSq = px * px + py * py + pz * pz;
        if(perpSq >= r * r) {
          final float s = r / (float)Math.sqrt(perpSq);
          p.set(cx + px * s, cy + py * s, cz + pz * s);
        } else {
          final float backDist = (float)Math.sqrt(r * r - perpSq);
          p.set(cx + px + backNormal.x() * backDist, cy + py + backNormal.y() * backDist, cz + pz + backNormal.z() * backDist);
        }
      } else if(distSq <= EPS * EPS) {
        p.set(cx + backNormal.x() * r, cy + backNormal.y() * r, cz + backNormal.z() * r);
      } else {
        final float s = r / (float)Math.sqrt(distSq);
        p.set(cx + dx * s, cy + dy * s, cz + dz * s);
      }
    }

    private static boolean outsideAllCapsules(final Vector3fc p, final CapsuleWorld[] capsules, final int capCount) {
      for(int c = 0; c < capCount; c++) {
        final CapsuleWorld cap = capsules[c];
        final float abx = cap.b.x - cap.a.x;
        final float aby = cap.b.y - cap.a.y;
        final float abz = cap.b.z - cap.a.z;
        final float lenSq = abx * abx + aby * aby + abz * abz;
        final float t = lenSq > EPS * EPS
          ? clamp(((p.x() - cap.a.x) * abx + (p.y() - cap.a.y) * aby + (p.z() - cap.a.z) * abz) / lenSq, 0.0f, 1.0f)
          : 0.0f;
        final float dx = p.x() - (cap.a.x + t * abx);
        final float dy = p.y() - (cap.a.y + t * aby);
        final float dz = p.z() - (cap.a.z + t * abz);
        if(dx * dx + dy * dy + dz * dz < cap.radius * cap.radius) {
          return false;
        }
      }
      return true;
    }
  }
}
