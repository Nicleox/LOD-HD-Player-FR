package legend.game.combat.hd;

import legend.core.renderer.InterpolationMode;
import legend.game.hdactor.HdActorManifest;
import legend.game.hdactor.HdActorRegistry;
import legend.game.combat.Battle;
import legend.game.combat.bent.BattleEntity27c;
import legend.game.combat.bent.PlayerBattleEntity;
import legend.game.combat.effects.EffectManagerData6c;
import legend.game.combat.effects.ModelEffect13c;
import legend.game.modding.events.battle.CombatantModelLoadedEvent;
import legend.game.modding.events.battle.LoadDeffEvent;
import legend.game.modding.events.engine.EngineStateChangeEvent;
import legend.game.scripting.ScriptLifecycleEvent;
import legend.game.scripting.ScriptState;
import legend.game.types.Model124;
import legend.game.unpacker.DevelopmentAssetSource;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.legendofdragoon.modloader.Mod;
import org.legendofdragoon.modloader.events.EventListener;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import legend.core.gte.ModelPart10;
import java.util.function.Function;
import java.util.function.IntFunction;
import java.util.function.Predicate;

import static legend.core.GameEngine.EVENTS;
import static legend.core.GameEngine.RENDERER;
import static legend.core.GameEngine.SCRIPTS;
import static legend.game.Scus94491BpeSegment_8006.battleState_8006e398;
import static legend.game.combat.bent.BattleEntity27c.FLAG_1;
import static legend.game.combat.bent.BattleEntity27c.FLAG_HIDE;
import static legend.game.combat.bent.BattleEntity27c.FLAG_MONSTER_SUB_PART;
import static legend.game.scripting.ScriptState.FLAG_CHILD_SCRIPT;
import static legend.game.scripting.ScriptState.FLAG_RENDERER_NOT_SET;

/**
 * Opt-in battle replacement of Dart (char 0), Lavitz (1), Shana (2), Haschel (4, fists), Albert (5) and Kongol (7, axe), Rose (3, rapier), Meru (6, hammer), Miranda (8, bow) with the ACCEPTED field models and their HD weapons (Claude, 2026-11-23).
 * <p>Enable per character with {@code -Ddart.battle.hdAssets=<payload dir>} (+ optional {@code -Ddart.battle.hdSword=<dir>}) and/or
 * {@code -Dshana.battle.hdAssets=<payload dir>} (+ optional {@code -Dshana.battle.hdBow=<dir>}), {@code -Dlavitz.battle.hdAssets} / {@code -Dalbert.battle.hdAssets} (+ {@code hdSpear}), {@code -Dhaschel.battle.hdAssets}, {@code -Dkongol.battle.hdAssets} (+ {@code hdAxe}), {@code -Dmiranda.battle.hdAssets} (+ {@code hdBow}), {@code -Dmeru.battle.hdAssets} (+ {@code hdHammer}), {@code -Drose.battle.hdAssets} (+ {@code hdRapier}). Any load, identity or draw failure leaves (or restores) the native model.
 * Same lifecycle pattern as the older per-character probes: native parts are hidden only during the render callback; native animation, root motion, timing and
 * effects are untouched. The bodies above are normal forms only; a Dragoon form stays native unless a data-driven actor targets that form (see {@link HdActorRegistry}).
 * Scripted part-visibility effects and hidden/sub-part states stay native.</p>
 */
@Mod(id = "hd_battle", version = "^3.0.0")
public final class HdBattleMod {
  private static final Logger LOGGER = LogManager.getLogger(HdBattleMod.class);
  /** Creates an enemy body from its configured payload, or returns null when the payload is not configured or incomplete (native model kept). */
  @FunctionalInterface
  interface EnemyBodyFactory {
    HdBattleBody create() throws Exception;
  }

  /**
   * One built-in HD enemy: the monster id from the encounter, the canonical archive member of its native battle model with its
   * SHA-256, the catalog property that activates it, and its body. Each enemy is activated, verified and falls back on its own.
   */
  record EnemyHd(int monsterId, String label, String archive, String nativeSha, String activation, EnemyBodyFactory factory) {
    boolean configured() {
      final String value = System.getProperty(this.activation);
      return value != null && !value.isBlank() && !"false".equalsIgnoreCase(value);
    }
  }

  static final List<EnemyHd> ENEMIES = List.of(
    new EnemyHd(265, "Hoax Kongol", "3402", "5d026bac697d122e648fff6ce6c234ef686696dcabf324c1830661adb3e4a8e9", "kongol.hoax.hd", () -> {
      final var assets = dirOrNull("kongol.battle.hdAssets");
      final var axe = dirOrNull("kongol.battle.hdAxe");
      return assets == null || axe == null ? null : new RigBattleHdModel(assets, axe, "Hoax Kongol", RigBattleHdModel.KONGOL_SHA, 18, -1, 9, 6, 5, false);
    }),
    new EnemyHd(267, "Emperor Doel", "3404", "ed54b14298fbaf8481265383aaa9e59bd3e02adcbe6f8b54304e4a7963871cf0", "doel.battle.hdAssets", () -> {
      final var assets = dirOrNull("doel.battle.hdAssets");
      return assets == null ? null : new DoelBattleHdModel(assets);
    }),
    new EnemyHd(332, "Urobolus", "3469", UrobolusBattleHdModel.NATIVE_SHA, "urobolus.battle.hdAssets", () -> {
      final var assets = dirOrNull("urobolus.battle.hdAssets");
      return assets == null ? null : new UrobolusBattleHdModel(assets);
    })
  );

  static EnemyHd enemy(final int monsterId) {
    for(final EnemyHd enemy : ENEMIES) {
      if(enemy.monsterId() == monsterId) {
        return enemy;
      }
    }
    return null;
  }

  // Remember one observable difference from the verified owner's integer-coordinate fingerprint.
  // As long as that difference still exists, no change elsewhere can make the effect match.
  static final class CloneMisses {
    private final Map<ModelPart10[], Predicate<ModelPart10[]>> rejected = new WeakHashMap<>();
    private int[][] reference;

    boolean matches(final HdBattleBody body, final Model124 model) throws Exception {
      final ModelPart10[] parts = model.modelParts_00;
      final var difference = this.rejected.get(parts);
      if(difference != null && difference.test(parts)) return false;
      if(body.matches(model)) {
        if(this.reference == null) this.reference = snapshot(parts);
        this.rejected.remove(parts);
        return true;
      }
      if(this.reference != null) this.rejected.put(parts, this.findDifference(parts));
      return false;
    }

    private static int[][] snapshot(final ModelPart10[] parts) {
      final int[][] result = new int[parts.length][];
      for(int p = 0; p < parts.length; p++) {
        final var vertices = parts[p].tmd_08.vert_top_00;
        result[p] = new int[vertices.length * 3];
        for(int i = 0; i < result[p].length; i++) result[p][i] = (int)vertices[i / 3].get(i % 3);
      }
      return result;
    }

    private Predicate<ModelPart10[]> findDifference(final ModelPart10[] parts) {
      if(parts.length != this.reference.length) return candidate -> candidate.length != this.reference.length;
      for(int p = 0; p < parts.length; p++) {
        final int part = p;
        final int[] expected = this.reference[p];
        final var vertices = parts[p].tmd_08.vert_top_00;
        final int count = expected.length / 3;
        if(vertices.length != count) return candidate -> candidate[part].tmd_08.vert_top_00.length != count;
        for(int i = 0; i < expected.length; i++) {
          final int vertex = i / 3, axis = i % 3, value = expected[i];
          if((int)vertices[vertex].get(axis) != value) {
            return candidate -> {
              final var current = candidate[part].tmd_08.vert_top_00;
              return current.length != count || (int)current[vertex].get(axis) != value;
            };
          }
        }
      }
      return null;
    }
  }

  private static final class Entry {
    final BattleEntity27c owner;
    final HdBattleBody body;
    final CloneMisses misses;
    final int charId;
    final String label;
    /** The body stands in for the Dragoon model, and only while the owner is a Dragoon */
    final boolean dragoon;
    long savedVisibility;
    long enemyBodyDraws, enemyPropDraws;
    boolean replacing, propVisible, checked, valid;
    /** Smooth battles trial: where the native parts of this model start in the render queue */
    int nativeMark;

    Entry(final BattleEntity27c owner, final HdBattleBody body, final int charId, final String label) {
      this(owner, body, charId, label, false);
    }

    Entry(final BattleEntity27c owner, final HdBattleBody body, final int charId, final String label, final boolean dragoon) {
      this.dragoon = dragoon;
      this.owner = owner;
      this.body = body;
      this.misses = body instanceof GenericHdBattleBody ? new CloneMisses() : null;
      this.charId = charId;
      this.label = label;
    }

    String enemyName() {
      return this.label;
    }
  }

  /** Per enemy label: HD bodies created and released, and frames drawn (diagnostics and tests). */
  public static final Map<String, long[]> ENEMY_STATS = new java.util.concurrent.ConcurrentHashMap<>();
  /** Per enemy label: HD frames drawn via cloned ModelEffect13c scripts (diagnostics and tests). */
  public static final Map<String, Long> CLONE_DRAWS = new java.util.concurrent.ConcurrentHashMap<>();

  /** Per Dragoon label: HD bodies created and released, frames drawn, and frames the original was kept (diagnostics and tests). */
  public static final Map<String, long[]> DRAGOON_STATS = new java.util.concurrent.ConcurrentHashMap<>();

  interface ScriptView {
    Object innerStruct();
    boolean hasAnyFlag(int mask);
  }

  interface CloneQueue {
    int interpolationMark();
    void tagInterpolation(int mark, Object key, InterpolationMode mode);
    void renderInterpolated(Object key, InterpolationMode mode, Runnable action);
  }

  private static ScriptView liveScript(final int index) {
    final var state = SCRIPTS.getState(index);
    if(state == null) {
      return null;
    }
    return new ScriptView() {
      @Override public Object innerStruct() { return state.innerStruct_00; }
      @Override public boolean hasAnyFlag(final int mask) { return state.hasAnyFlag(mask); }
    };
  }

  private static final CloneQueue LIVE_CLONE_QUEUE = new CloneQueue() {
    @Override public int interpolationMark() { return RENDERER.interpolationMark(); }
    @Override public void tagInterpolation(final int mark, final Object key, final InterpolationMode mode) {
      RENDERER.tagInterpolation(mark, key, mode);
    }
    @Override public void renderInterpolated(final Object key, final InterpolationMode mode, final Runnable action) {
      RENDERER.renderInterpolated(key, mode, action);
    }
  };

  private static final class CloneEntry {
    final int sourceIndex;
    final Entry source;
    final Model124 model;
    final java.lang.ref.WeakReference<ModelPart10[]> matchedParts;
    long savedVisibility;
    boolean replacing, propVisible, failed;
    int nativeMark;

    CloneEntry(final int sourceIndex, final Entry source, final Model124 model) {
      this.sourceIndex = sourceIndex;
      this.source = source;
      this.model = model;
      this.matchedParts = source.misses == null ? null : new java.lang.ref.WeakReference<>(model.modelParts_00);
    }
  }

  private static long[] enemyStats(final String label) {
    return ENEMY_STATS.computeIfAbsent(label, k -> new long[3]);
  }

  private static long[] dragoonStats(final String label) {
    return DRAGOON_STATS.computeIfAbsent(label, k -> new long[4]);
  }

  private final IntFunction<ScriptView> scriptLookup;
  private final CloneQueue cloneQueue;
  private final Map<Integer, Entry> entries = new HashMap<>();
  private final Map<Integer, CloneEntry> clones = new HashMap<>();
  private Battle activeBattle;

  HdBattleMod(final IntFunction<ScriptView> scriptLookup, final CloneQueue cloneQueue) {
    this(scriptLookup, cloneQueue, HdActorRegistry.forLaunch());
  }

  HdBattleMod(final IntFunction<ScriptView> scriptLookup, final CloneQueue cloneQueue, final HdActorRegistry actors) {
    this.actors = actors;
    this.scriptLookup = scriptLookup;
    this.cloneQueue = cloneQueue;
  }

  void registerForTest(final int scriptIndex, final BattleEntity27c owner, final HdBattleBody body, final int charId, final String label) {
    this.registerForTest(scriptIndex, owner, body, charId, label, false);
  }

  void registerForTest(final int scriptIndex, final BattleEntity27c owner, final HdBattleBody body, final int charId, final String label, final boolean dragoon) {
    final Entry entry = new Entry(owner, body, charId, label, dragoon);
    entry.checked = true;
    entry.valid = true;
    this.entries.put(scriptIndex, entry);
  }
  /** Per character id (0 Dart, 2 Shana): frames the HD body was drawn, and frames the native model was kept. */
  public static final long[] QUEUED = new long[9], NATIVE_FALLBACK = new long[9];
  /** Why the native model was kept (diagnostics): hidden part bits other than the prop's, and counts [state mismatch, sub-part, hide, flag 1, dragoon] per character id. */
  public static final long[] FALLBACK_PART_BITS = new long[9];
  public static final long[][] FALLBACK_STATE = new long[9][5];
  /** Per character id: HD bodies created and released (must be equal after a battle ends). */
  public static final long[] CREATED = new long[9], DELETED = new long[9];
  /** CPU time of skinning + upload + queueing per frame (ns): ring of the latest 4096 samples per character id, for performance tests. */
  public static final long[][] QUEUE_NANOS = new long[9][4096];
  public static final long[] QUEUE_SAMPLES = new long[9];

  /** Bowstring telemetry (Shana): current and maximum string displacement in native units, and the current gate weight (1 = hand on the string). */
  public static float stringPull() {
    return HdBattleProp.lastPull;
  }

  public static float stringMaxPull() {
    return HdBattleProp.maxPull;
  }

  public static float stringDistance() {
    return HdBattleProp.lastDist;
  }

  public static String stringDisplacement() {
    return HdBattleProp.lastDx + "," + HdBattleProp.lastDy + "," + HdBattleProp.lastDz + "," + HdBattleProp.lastHx + "," + HdBattleProp.lastHy + "," + HdBattleProp.lastHz;
  }

  /** Latest Shana bow frame (columns belly, axis, third; translation = grip), or null. */
  public static org.joml.Matrix4f bowFrame() {
    return HdBattleProp.lastFrame;
  }

  public static float stringGate() {
    return HdBattleProp.lastGate;
  }

  /** Spear carry telemetry (test aid): [frames, mean shift, max shift, min fist position along the shaft, max, frames outside the shaft, frames the LEFT hand held, frames the prop was slid along its axis to keep the fist on the shaft] since the last reset. */
  public static double[] carryStats() {
    synchronized(HdBattleProp.CARRY) {
      final double[] c = HdBattleProp.CARRY;
      return new double[] {c[0], c[0] == 0 ? 0 : c[1] / c[0], c[2], c[3], c[4], c[5], c[6], c[8]};
    }
  }

  /** HD mesh telemetry (needs -Dhdbattle.telemetry=true): [frames, max edge stretch, frames beyond 3x, frames with a non-finite vertex] for a character id. */
  public static double[] meshStats(final int charId) {
    return RigBattleHdModel.MESH[charId].clone();
  }

  public static void resetTelemetry() {
    synchronized(HdBattleProp.CARRY) {
      HdBattleProp.resetCarry();
    }
    RigBattleHdModel.resetMesh();
  }

  private final java.util.Map<Integer, ImportedBattlePackage> imported = ImportedBattlePackage.forLaunch();
  private final HdActorRegistry actors;
  private DragoonScene scene;

  void openSceneForTest(final int slot, final int ticker, final DragoonPreload preload, final Model124 hidden, final long mask, final int rendering) {
    this.closeScene();
    this.scene = new DragoonScene(null, null, slot, ticker, preload, hidden, mask, rendering);
  }

  boolean hasOpenSceneForTest() {
    return this.scene != null;
  }

  // Battle owns one current DEFF package. A spell borrows the party body, a transformation owns a preload.
  private final class DragoonScene {
    final HdActorRegistry.Scene identity;
    final PlayerBattleEntity owner;
    final int slot, ticker;
    final DragoonPreload preload;
    HdActorRegistry.Opening opening;
    boolean loggedOpening;
    GenericHdBattleBody body;
    Model124 hidden;
    long mask;
    int rendering;
    boolean logged;
    ModelPart10[] verified;
    int[] actorToScene;
    Model124 projected;
    ModelPart10[] projectedParts;

    private Model124 actorView(final Model124 model) {
      if(this.identity.extraParts().isEmpty()) return model;
      if(this.actorToScene == null) {
        this.actorToScene = this.identity.actorPartIndices();
        this.projected = new Model124(model.name);
        this.projectedParts = new ModelPart10[this.actorToScene.length];
        this.projected.modelParts_00 = this.projectedParts;
      }
      final ModelPart10[] parts = this.projectedParts;
      this.projected.set(model);
      this.projected.modelParts_00 = parts;
      this.projected.usePs1Depth = model.usePs1Depth;
      this.projected.partCount_98 = parts.length;
      for(int i = 0; i < this.actorToScene.length; i++) {
        parts[i] = model.modelParts_00[this.actorToScene[i]];
      }
      this.projected.partInvisible_f4 = this.identity.actorMask(model.partInvisible_f4);
      return this.projected;
    }

    DragoonScene(final HdActorRegistry.Scene identity, final PlayerBattleEntity owner, final int slot, final int ticker) {
      this.identity = identity;
      this.owner = owner;
      this.slot = slot;
      this.ticker = ticker;
      final Entry current = HdBattleMod.this.entries.get(slot);
      if(current != null && current.owner == owner && current.dragoon) {
        this.preload = null;
        if(current.valid && current.label.equals("Dragoon " + identity.form()) && current.body instanceof GenericHdBattleBody body) {
          this.body = body;
        }
      } else {
        this.preload = DragoonPreload.start(HdBattleMod.this.actors, identity.form(), RENDERER.enablePbrSkinning());
      }
    }

    DragoonScene(final HdActorRegistry.Scene identity, final PlayerBattleEntity owner, final int slot, final int ticker, final DragoonPreload preload, final Model124 hidden, final long mask, final int rendering) {
      this.identity = identity;
      this.owner = owner;
      this.slot = slot;
      this.ticker = ticker;
      this.preload = preload;
      this.hidden = hidden;
      this.mask = mask;
      this.rendering = rendering;
    }

    void restore() {
      if(this.hidden != null) this.hidden.partInvisible_f4 = this.mask;
      this.hidden = null;
    }

    void lifecycle(final ScriptLifecycleEvent event) throws Exception {
      final int index = event.scriptIndex;
      switch(event.getLifecycle()) {
        case PRE_DEALLOCATE -> {
          if(index == this.rendering) this.restore();
          // Successful swaps have already taken the preload before the ticker is freed.
          if(index == this.slot || index == this.ticker) HdBattleMod.this.closeScene();
        }
        case PRE_TICK_CALLBACK -> {
          if(index != this.ticker) return;
          final var state = HdBattleMod.this.scriptLookup.apply(this.slot);
          if(state == null || state.innerStruct() != this.owner || state.hasAnyFlag(BattleEntity27c.FLAG_DEAD)) {
            HdBattleMod.this.closeScene();
            return;
          }
          if(this.preload == null || this.body != null) return;
          this.body = (GenericHdBattleBody)this.preload.advance(GenericHdBattleBody::new);
          if(this.body != null) LOGGER.info("Battle HD: prepared Dragoon scene {}", this.identity.pack());
        }
        case POST_RENDER_CALLBACK -> {
          if(index == this.rendering) this.restore();
        }
        case PRE_RENDER_CALLBACK -> {
          if(this.body == null && this.opening == null) return;
          final var state = HdBattleMod.this.scriptLookup.apply(index);
          if(state == null || !(state.innerStruct() instanceof EffectManagerData6c<?> manager)
            || !(manager.effect_44 instanceof ModelEffect13c effect) || effect.tmdType_04 == null
            || state.hasAnyFlag(FLAG_CHILD_SCRIPT | FLAG_RENDERER_NOT_SET) || manager.params_10 == null
            || manager.params_10.flags_00 < 0) return;
          final var deffManager = legend.game.combat.Battle.deffManager_800c693c;
          if(deffManager == null || deffManager.deffPackage_5a8 == null) return;
          final var parts = deffManager.deffPackage_5a8;
          final boolean normal = this.opening != null && this.opening.file() < parts.length && parts[this.opening.file()] == effect.tmdType_04;
          if(!normal && (this.identity.file() >= parts.length || parts[this.identity.file()] != effect.tmdType_04)) return;
          final Model124 model = effect.model_134;
          if(model == null || model.modelParts_00 == null) return;
          // Look up the current slot on every opening draw. Only the slot owns and releases its normal body.
          final HdBattleBody.SceneBody draw = normal
            ? HdBattleMod.this.openingBody(this.slot, this.owner, this.identity, model) : this.body;
          final long savedMask = model.partInvisible_f4;
          final long actorSaved = normal ? savedMask : this.identity.actorMask(savedMask);
          if(draw == null || !draw.supportsPartVisibility(actorSaved)) return;
          if(!normal && this.verified != model.modelParts_00) {
            if(!matchesScene(this.identity, model)) return;
            this.verified = model.modelParts_00;
          }
          final var ownerState = HdBattleMod.this.scriptLookup.apply(this.slot);
          if(ownerState == null || ownerState.innerStruct() != this.owner || ownerState.hasAnyFlag(BattleEntity27c.FLAG_DEAD)) return;
          final Model124 drawModel = normal ? model : this.actorView(model);
          try {
            HdBattleMod.this.cloneQueue.renderInterpolated(effect, InterpolationMode.NONE,
              () -> draw.queueScene(drawModel, manager.params_10.flags_00, manager.params_10.colour_1c));
          } catch(final RuntimeException failure) {
            if(!normal) throw failure;
            this.opening = null;
            LOGGER.warn("Battle HD: keeping native transformation opening", failure);
            return;
          }
          this.mask = savedMask;
          this.hidden = model;
          this.rendering = index;
          model.partInvisible_f4 = normal
            ? ~draw.retainedNativeMask(savedMask)
            : ~(this.identity.sceneMask(draw.retainedNativeMask(actorSaved)) | (this.identity.extraMask() & ~savedMask));
          if(normal && !this.loggedOpening) {
            LOGGER.info("Battle HD: drawing normal scene {} package {} script {}", this.identity.form(), this.identity.pack(), index);
            this.loggedOpening = true;
          } else if(!normal && !this.logged) {
            LOGGER.info("Battle HD: drawing Dragoon scene {} package {} script {}", this.identity.form(), this.identity.pack(), index);
            this.logged = true;
          }
        }
      }
    }
  }

  static boolean matchesScene(final HdActorRegistry.Scene scene, final Model124 model) throws Exception {
    return model.modelParts_00 != null && model.modelParts_00.length == scene.parts()
      && scene.fingerprint().equals(HdBattleFiles.fingerprint(model));
  }

  static HdActorRegistry.Opening verifiedOpening(final HdActorRegistry.Scene scene, final Path directory) {
    final var opening = scene.normal();
    if(opening == null) return null;
    try {
      final Path file = directory.resolve("0").resolve(Integer.toString(opening.file()));
      return opening.sha256().equals(HdBattleFiles.hash(file)) ? opening : null;
    } catch(final java.io.IOException failure) {
      LOGGER.warn("Battle HD: unavailable transformation opening", failure);
      return null;
    }
  }

  HdBattleBody.SceneBody openingBody(final int slot, final PlayerBattleEntity owner, final HdActorRegistry.Scene scene, final Model124 model) throws Exception {
    final Entry entry = this.entries.get(slot);
    final var opening = scene.normal();
    if(opening == null || entry == null || entry.owner != owner || entry.dragoon || !entry.valid || entry.replacing
      || !(entry.body instanceof HdBattleBody.SceneBody body)) return null;
    final var character = BattleCharacters.byCharId(entry.charId);
    final String form = scene.form().equals("divine") ? "dart" : scene.form();
    if(character == null || !character.id().equals(form) || character.nativeParts() != opening.parts()
      || model.modelParts_00.length != opening.parts()) return null;
    // Alternate geometry is allowed only by the explicit ordered fingerprint, never by part count alone.
    return opening.fingerprint().equals(HdBattleFiles.fingerprint(model)) ? body : null;
  }

  private void closeScene() {
    final var old = this.scene;
    this.scene = null;
    if(old == null) return;
    old.restore();
    if(old.preload != null) old.preload.close();
  }

  @EventListener public void deff(final LoadDeffEvent event) {
    this.closeScene();
    if(!this.actors.hasDragoonActors()) return;
    try {
      final var loaded = event.battle.loadedDeff_800c6938;
      if(loaded == null || loaded.managerState_18 == null) return;
      final var state = this.scriptLookup.apply(loaded.scriptIndex_0c);
      if(state == null || !(state.innerStruct() instanceof PlayerBattleEntity player)) return;
      final Path model = player.character.getBattleModelPath(player);
      final var id = this.actors.scene(event.deff, model);
      if(id == null || !id.sha256().equals(HdBattleFiles.hash(event.deff.resolve("0").resolve(Integer.toString(id.file()))))) return;
      final Path original = model.getParent().getParent().resolveSibling(id.form()).resolve("models/dragoon/32");
      if(!id.archive().equals(HdBattleFiles.hash(original))) return;
      this.scene = new DragoonScene(id, player, loaded.scriptIndex_0c, loaded.managerState_18.index);
      if(this.scene.preload != null) this.scene.opening = verifiedOpening(id, event.deff);
    } catch(final Exception failure) {
      LOGGER.warn("Battle HD: keeping native effect model", failure);
    }
  }

  public HdBattleMod() {
    this(HdBattleMod::liveScript, LIVE_CLONE_QUEUE);
    legend.game.devbridge.DevBridge.startIfEnabled();   // Phase 11A: opt-in read-only development bridge (no-op unless -Ddevbridge.enable=true)
    this.imported.forEach((charId, pkg) -> LOGGER.info("Battle HD: imported character package {} for character {} loaded and verified", pkg.packageId, charId));
    if(!this.imported.isEmpty() || BattleCharacters.ALL.stream().anyMatch(c -> System.getProperty(c.bodyProperty()) != null)
      || this.actors.hasBattleActors() || this.actors.hasDragoonActors() || enemyHdConfigured()) {
      EVENTS.register(this);
    }
  }

  private static Path dirOrNull(final String property) {
    final String value = System.getProperty(property);
    return value == null || !Files.isDirectory(Path.of(value)) ? null : Path.of(value);
  }

  /** The user's imported model when one is active and loads; otherwise the built-in HD body; null leaves the original game model. */
  private HdBattleBody bodyFor(final int charId) throws Exception {
    final BattleCharacters.Entry character = BattleCharacters.byCharId(charId);
    if(character == null) {
      return null;
    }
    final ImportedBattlePackage pkg = this.imported.get(charId);
    if(pkg != null) {
      try {
        final HdBattleBody body = pkg.body(character.weaponProperty() == null ? null : dirOrNull(character.weaponProperty()));
        LOGGER.info("Battle HD: character {} replaced by imported package {}", charId, pkg.packageId);
        return body;
      } catch(final Exception e) {
        LOGGER.error("Battle HD: imported {} package load failed; using the built-in HD body", character.displayName(), e);
      }
    }
    return productionBody(charId);
  }

  private static HdBattleBody productionBody(final int charId) throws Exception {
    final BattleCharacters.Entry character = BattleCharacters.byCharId(charId);
    final String assets = System.getProperty(character.bodyProperty());
    if(assets == null) {
      return null;
    }
    final Path body = Path.of(assets);
    final Path weapon = character.weaponProperty() == null ? null : dirOrNull(character.weaponProperty());
    if(charId == 0) {
      // The built-in V3 Dart is a source-rig bind (version 3). A version 2 bind is the earlier V2 role skin, still honoured for development launches.
      if(!isSourceRigBind(body)) {
        return new DartBattleHdModel(body, weapon);
      }
      return new RigBattleHdModel(body, weapon, character.displayName(), legend.game.submap.dartfield.DartV3Field.SOURCE_SHA, character.nativeParts(), charId, character.propPart(),
        character.rightHandPart(), character.leftHandPart(), false);
    }
    if(character.isBow()) {
      return new RigBowBattleHdModel(body, weapon, character.displayName(), charId == 2 ? RigBowBattleHdModel.SHANA_SHA : RigBowBattleHdModel.MIRANDA_SHA, character.nativeParts(), charId);
    }
    final String source = switch(charId) {
      case 1 -> RigBattleHdModel.LAVITZ_SHA;
      case 3 -> RigBattleHdModel.ROSE_SHA;
      case 4 -> RigBattleHdModel.HASCHEL_SHA;
      case 5 -> RigBattleHdModel.ALBERT_SHA;
      case 6 -> RigBattleHdModel.MERU_SHA;
      case 7 -> RigBattleHdModel.KONGOL_SHA;
      default -> throw new IllegalStateException("No built-in battle body for character " + charId);
    };
    // Haschel fights bare-handed: no prop, both HD hands curled into fists.
    return new RigBattleHdModel(body, weapon, character.displayName(), source, character.nativeParts(), charId, character.propPart(),
      character.rightHandPart(), character.leftHandPart(), character.weapon() == BattleCharacters.Weapon.FISTS);
  }

  /** A source-rig bind (version 3) is drawn by {@link RigBattleHdModel}. An unreadable bind throws, leaving the native model. */
  static boolean isSourceRigBind(final Path body) throws java.io.IOException {
    final var bind = com.google.gson.JsonParser.parseString(Files.readString(body.resolve("bind.json"))).getAsJsonObject();
    return bind.has("version") && bind.get("version").getAsInt() == 3;
  }

  private static boolean enemyHdConfigured() {
    return ENEMIES.stream().anyMatch(EnemyHd::configured);
  }

  @EventListener public void loaded(final CombatantModelLoadedEvent event) {
    if(this.activeBattle != null && event.battle != this.activeBattle) {
      this.releaseAll();
    }
    this.activeBattle = event.battle;
    if(event.combatant.charSlot_19c < 0) {
      if(this.actors.hasBattleActors() || enemyHdConfigured()) {
        this.loadEnemy(event);
      }
      return;
    }
    final int index = 6 + event.combatant.charSlot_19c;
    this.remove(index);
    final var player = SCRIPTS.getObject(index, PlayerBattleEntity.class);
    // CombatantStruct1a8.isDragoon tests the low bit of the legacy character index, which is set for every odd character id (Lavitz 1, Albert 5): ask the script state instead.
    if(this.scene != null && this.scene.slot == index && (this.scene.owner != player || !player.isDragoon())) this.closeScene();
    if(player == null) {
      return;
    }
    if(player.isDragoon()) {
      // Without a Dragoon actor nothing is looked up, so the original Dragoon behaves as it always has
      if(this.actors.hasDragoonActors()) {
        try {
          // The path the game loads tells the form apart: Dart's Divine Dragoon is loaded from the divine folder
          final Path path = player.character.getBattleModelPath(player);
          this.loadDragoon(index, player, player.charId_272, path, actor -> {
            if(this.scene != null && this.scene.owner == player && this.scene.preload != null
              && this.scene.identity.form().equals(dragoonForm(path))) {
              final var prepared = this.scene.preload.take();
              if(prepared != null) return prepared;
            }
            return new GenericHdBattleBody(actor);
          });
        } catch(final Throwable e) {
          LOGGER.error("Battle HD Dragoon lookup failed for character {}; retaining the native model", player.charId_272, e);
        } finally {
          if(this.scene != null && this.scene.slot == index) this.closeScene();
        }
      }
      return;
    }
    final int charId = player.charId_272;
    LOGGER.info("Battle HD: model loaded for character {} ({} parts)", charId, event.model.modelParts_00 == null ? -1 : event.model.modelParts_00.length);
    try {
      final HdBattleBody body = this.bodyFor(charId);
      if(body == null) {
        return;
      }
      this.entries.put(index, new Entry(player, body, charId, null));
      CREATED[charId]++;
    } catch(final Throwable e) {
      LOGGER.error("Battle HD load failed for character {}; retaining the native model", charId, e);
    }
  }

  /** The Dragoon form a model directory belongs to ({@code characters/<form>/models/dragoon}), or null if it is not one of the ten */
  static String dragoonForm(final Path modelDirectory) {
    final int n = modelDirectory.getNameCount();
    if(n < 4 || !"dragoon".equals(modelDirectory.getName(n - 1).toString()) || !"models".equals(modelDirectory.getName(n - 2).toString())
      || !"characters".equals(modelDirectory.getName(n - 4).toString())) {
      return null;
    }
    final String form = modelDirectory.getName(n - 3).toString();
    return HdActorManifest.DRAGOON_FORMS.contains(form) ? form : null;
  }

  /** Puts the HD Dragoon in place for one party member. Any missing, wrong or failing input leaves the original Dragoon. */
  void loadDragoon(final int index, final BattleEntity27c owner, final int charId, final Path modelDirectory, final Function<HdActorRegistry.Actor, HdBattleBody> factory) {
    this.remove(index);
    final String form = dragoonForm(modelDirectory);
    if(form == null) {
      return;
    }
    try {
      final var actor = this.actors.dragoon(form);
      if(actor == null) {
        return;
      }
      if(!actor.manifest().archiveSha().equals(HdBattleFiles.hash(modelDirectory.resolve("32")))) {
        LOGGER.warn("Battle HD: the {} Dragoon model differs from the one the actor was made for; native model kept", form);
        return;
      }
      final HdBattleBody body = factory.apply(actor);
      final String label = "Dragoon " + form;
      this.entries.put(index, new Entry(owner, body, charId, label, true));
      dragoonStats(label)[0]++;
      LOGGER.info("Battle HD: created {} actor {}, script {}", label, actor.manifest().id(), index);
    } catch(final Throwable e) {
      // Throwable, so that running out of memory also keeps the original
      LOGGER.error("Battle HD load failed for the {} Dragoon; retaining the native model", form, e);
    }
  }

  private void loadEnemy(final CombatantModelLoadedEvent event) {
    for(int slot = 0; slot < battleState_8006e398.getMonsterCount(); slot++) {
      final var state = battleState_8006e398.monsterBents_e50[slot];
      final var owner = state.innerStruct_00;
      if(owner.model_148 != event.model || owner.combatant_144 != event.combatant) {
        continue;
      }
      this.remove(state.index);
      if(event.combatant._1a4 >= 0 || event.combatant.mrg_00 == null) {
        return;
      }
      final EnemyHd enemy;
      try {
        final var actor = this.actors.battle(owner.charId_272);
        if(actor != null) {
          final var m = actor.manifest();
          enemy = new EnemyHd(m.monsterId(), m.label(), m.archive(), m.archiveSha(), "", () -> new GenericHdBattleBody(actor));
        } else {
          enemy = enemy(owner.charId_272);
          if(enemy == null || !enemy.configured()) return;
        }
      } catch(final Exception error) {
        LOGGER.warn("Invalid battle actor, keeping native", error);
        return;
      }
      final String label = enemy.label();
      try {
        final var nativeModel = DevelopmentAssetSource.fieldPath("SECT", "DRGN0.BIN", enemy.archive(), "32");
        // The native loader can rewrite packet metadata in memory. Verify the canonical archive bytes here
        // and verify the currently drawn vertex layout via the body's matches() check.
        if(!enemy.nativeSha().equals(HdBattleFiles.hash(nativeModel))) {
          LOGGER.warn("Battle HD: the {} archive model differs from the retail identity; native model kept", label);
          return;
        }
        final HdBattleBody body = enemy.factory().create();
        if(body == null) {
          LOGGER.warn("Battle HD: the {} payload is not configured completely; native model kept", label);
          return;
        }
        this.entries.put(state.index, new Entry(owner, body, -1, label));
        enemyStats(label)[0]++;
        LOGGER.info("Battle HD: matched {} native archive model, script {}", label, state.index);
      } catch(final Throwable error) {
        LOGGER.error("Battle HD load failed for {}; retaining the native model", label, error);
      }
      return;
    }
  }

  @EventListener public void lifecycle(final ScriptLifecycleEvent event) {
    if(this.scene != null) {
      try {
        final var active = this.scene;
        active.lifecycle(event);
        // Never queue the same model a second time through the addition clone hook.
        if(active.hidden != null && active.rendering == event.scriptIndex) return;
      } catch(final Exception | OutOfMemoryError failure) {
        this.closeScene();
        LOGGER.warn("Battle HD: keeping native scene", failure);
      }
    }
    final Entry entry = this.entries.get(event.scriptIndex);
    if(entry == null) {
      this.cloneLifecycle(event);
      return;
    }
    switch(event.getLifecycle()) {
      case PRE_RENDER_CALLBACK -> {
        final var model = entry.owner.model_148;
        final var state = SCRIPTS.getState(event.scriptIndex);
        if(!entry.checked && model.modelParts_00 != null) {
          entry.checked = true;
          try {
            entry.valid = entry.misses == null ? entry.body.matches(model) : entry.misses.matches(entry.body, model);
          } catch(final Exception e) {
            LOGGER.error("Battle HD identity check failed", e);
          }
          if(!entry.valid) {
            LOGGER.warn("Battle HD: the native model of {} does not match the payload fingerprint; native model kept", entry.owner);
          }
        }
        final long propBits = entry.body.propMask();
        final boolean dragoon = entry.owner instanceof PlayerBattleEntity player && player.isDragoon();
        final int unavailable = FLAG_MONSTER_SUB_PART | FLAG_HIDE | FLAG_1 | (entry.charId < 0 ? FLAG_CHILD_SCRIPT | FLAG_RENDERER_NOT_SET : 0);
        entry.replacing = entry.valid && state != null && state.innerStruct_00 == entry.owner && !state.hasAnyFlag(unavailable)
          && dragoon == entry.dragoon && entry.body.supportsPartVisibility(model.partInvisible_f4);
        if(entry.dragoon && entry.valid && !entry.replacing && dragoonStats(entry.label)[3]++ == 0) {
          LOGGER.info("Battle HD: {} kept native, hidden parts {}", entry.label, Long.toHexString(model.partInvisible_f4));
        }
        if(!entry.dragoon && entry.charId >= 0 && entry.valid && !entry.replacing) {
          NATIVE_FALLBACK[entry.charId]++;
          FALLBACK_PART_BITS[entry.charId] |= model.partInvisible_f4 & ~propBits;
          if(state == null || state.innerStruct_00 != entry.owner) {
            FALLBACK_STATE[entry.charId][0]++;
          } else {
            if(state.hasAnyFlag(FLAG_MONSTER_SUB_PART)) {
              FALLBACK_STATE[entry.charId][1]++;
            }
            if(state.hasAnyFlag(FLAG_HIDE)) {
              FALLBACK_STATE[entry.charId][2]++;
            }
            if(state.hasAnyFlag(FLAG_1)) {
              FALLBACK_STATE[entry.charId][3]++;
            }
            if(dragoon) {
              FALLBACK_STATE[entry.charId][4]++;
            }
          }
        }
        if(entry.replacing) {
          try {
            entry.body.prepareNativeParts(entry.owner);
          } catch(final RuntimeException error) {
            entry.body.clearNativeParts(entry.owner);
            entry.valid = false;
            entry.replacing = false;
            LOGGER.error("Battle HD parts could not be prepared for {}; native model kept", entry.owner, error);
            return;
          }
          entry.savedVisibility = model.partInvisible_f4;
          entry.propVisible = (entry.savedVisibility & propBits) == 0;
          // Hide every native part. Without an HD prop the native weapon stays drawn wherever the native scripts show it.
          model.partInvisible_f4 = ~entry.body.retainedNativeMask(entry.savedVisibility);
          entry.nativeMark = RENDERER.interpolationMark();
        }
      }
      case POST_RENDER_CALLBACK -> {
        if(entry.replacing) {
          final var model = entry.owner.model_148;
          model.partInvisible_f4 = entry.savedVisibility;
          entry.replacing = false;
          entry.body.clearNativeParts(entry.owner);
          // Smooth battles trial: native parts still drawn next to an HD body (a native weapon) step with it unless the body blends its pose
          RENDERER.tagInterpolation(entry.nativeMark, entry, entry.body.blendsPose() ? InterpolationMode.INDIVIDUAL : InterpolationMode.NONE);
          try {
            final long t0 = System.nanoTime();
            // The HD body and its weapon are drawn exactly as queued unless the body blends itself (HdPoseBlend); a body that cannot blend steps as a whole, weapon included
            final long profileEnemy = entry.charId < 0 ? legend.core.renderer.BattleProfile.start() : 0L;
            RENDERER.renderInterpolated(entry, InterpolationMode.NONE, () -> entry.body.queue(model, entry.owner.useScissor, entry.owner.scissor, entry.propVisible));
            if(entry.charId < 0) {
              legend.core.renderer.BattleProfile.add(legend.core.renderer.BattleProfile.ENEMY_QUEUE, profileEnemy);
            }
            if(entry.dragoon) {
              if(dragoonStats(entry.label)[2]++ == 0) {
                LOGGER.info("Battle HD: drawing {}", entry.label);
              }
            } else if(entry.charId >= 0) {
              QUEUE_NANOS[entry.charId][(int)(QUEUE_SAMPLES[entry.charId]++ & 4095)] = System.nanoTime() - t0;
              QUEUED[entry.charId]++;
            } else {
              entry.enemyBodyDraws++;
              enemyStats(entry.label)[2]++;
              entry.enemyPropDraws += entry.body.hasProp() ? (entry.propVisible ? 1 : 0)
                : Long.bitCount(entry.body.propMask() & ~entry.savedVisibility);
            }
          } catch(final Throwable e) {
            // Fail safe: never take the battle down; the native model is drawn from the next frame.
            entry.valid = false;
            LOGGER.error("Battle HD draw failed for {}; native model restored", entry.owner, e);
          }
        }
      }
      case PRE_DEALLOCATE -> this.remove(event.scriptIndex);
      default -> { }
    }
  }

  private boolean isSourceHidden(final int sourceIndex) {
    final var sourceState = this.scriptLookup.apply(sourceIndex);
    return sourceState != null && sourceState.hasAnyFlag(FLAG_HIDE | FLAG_MONSTER_SUB_PART | FLAG_1);
  }

  private boolean isSourceOwnedByOtherClone(final Entry source, final CloneEntry self) {
    for(final var other : this.clones.values()) {
      if(other != self && !other.failed && other.source == source) {
        return true;
      }
    }
    return false;
  }

  private void cloneLifecycle(final ScriptLifecycleEvent event) {
    switch(event.getLifecycle()) {
      case PRE_RENDER_CALLBACK -> {
        final var state = this.scriptLookup.apply(event.scriptIndex);
        if(state == null || !(state.innerStruct() instanceof EffectManagerData6c<?> manager)) {
          return;
        }
        if(!(manager.effect_44 instanceof ModelEffect13c effect)) {
          return;
        }
        final Model124 model = effect.model_134;
        if(model == null || model.modelParts_00 == null) {
          return;
        }
        if(state.hasAnyFlag(FLAG_CHILD_SCRIPT | FLAG_RENDERER_NOT_SET)) {
          return;
        }
        if(manager.params_10 == null || manager.params_10.flags_00 < 0 || (manager.params_10.flags_00 & 0x4000_0000) != 0) {
          return;
        }
        CloneEntry clone = this.clones.get(event.scriptIndex);
        if(clone != null) {
          if(clone.failed && (clone.matchedParts == null || clone.matchedParts.refersTo(model.modelParts_00) && clone.model == model)) {
            return;
          }
          if(clone.model != model || clone.matchedParts != null && !clone.matchedParts.refersTo(model.modelParts_00)
            || !clone.source.valid || !clone.source.body.supportsClonedDraw()
            || this.entries.get(clone.sourceIndex) != clone.source) {
            this.removeClone(event.scriptIndex);
            clone = null;
          }
        }
        if(clone == null) {
          for(final var candidate : this.entries.entrySet()) {
            final int sourceIndex = candidate.getKey();
            final Entry source = candidate.getValue();
            if(source.charId >= 0 && !source.dragoon || !source.valid || !source.body.supportsClonedDraw()
              || source.replacing || !this.isSourceHidden(sourceIndex)
              || this.isSourceOwnedByOtherClone(source, null)) {
              continue;
            }
            try {
              if(source.misses == null ? source.body.matches(model) : source.misses.matches(source.body, model)) {
                clone = new CloneEntry(sourceIndex, source, model);
                this.clones.put(event.scriptIndex, clone);
                break;
              }
            } catch(final Exception e) {
              LOGGER.error("Battle HD cloned-effect identity check failed for {}", source.enemyName(), e);
            }
          }
          if(clone == null) {
            return;
          }
        }
        final Entry source = clone.source;
        if(source.replacing || !this.isSourceHidden(clone.sourceIndex) || this.isSourceOwnedByOtherClone(source, clone)) {
          return;
        }
        if(!source.body.supportsPartVisibility(model.partInvisible_f4)) {
          return;
        }
        clone.savedVisibility = model.partInvisible_f4;
        clone.propVisible = (clone.savedVisibility & source.body.propMask()) == 0;
        model.partInvisible_f4 = ~source.body.retainedNativeMask(clone.savedVisibility);
        clone.nativeMark = this.cloneQueue.interpolationMark();
        clone.replacing = true;
      }
      case POST_RENDER_CALLBACK -> {
        final CloneEntry clone = this.clones.get(event.scriptIndex);
        if(clone == null || !clone.replacing) {
          return;
        }
        clone.model.partInvisible_f4 = clone.savedVisibility;
        clone.replacing = false;
        final Entry source = clone.source;
        this.cloneQueue.tagInterpolation(clone.nativeMark, source, source.body.blendsPose() ? InterpolationMode.INDIVIDUAL : InterpolationMode.NONE);
        try {
          final long profileEnemy = legend.core.renderer.BattleProfile.start();
          this.cloneQueue.renderInterpolated(source, InterpolationMode.NONE,
            () -> source.body.queue(clone.model, false, null, clone.propVisible));
          legend.core.renderer.BattleProfile.add(legend.core.renderer.BattleProfile.ENEMY_QUEUE, profileEnemy);
          if(source.dragoon) {
            if(dragoonStats(source.label)[2]++ == 0) {
              LOGGER.info("Battle HD: drawing {}", source.label);
            }
            CLONE_DRAWS.merge(source.label, 1L, Long::sum);
          } else {
            source.enemyBodyDraws++;
            enemyStats(source.label)[2]++;
            CLONE_DRAWS.merge(source.label, 1L, Long::sum);
            source.enemyPropDraws += source.body.hasProp() ? (clone.propVisible ? 1 : 0)
              : Long.bitCount(source.body.propMask() & ~clone.savedVisibility);
          }
        } catch(final Throwable e) {
          clone.failed = true;
          LOGGER.error("Battle HD cloned-effect draw failed for {}; native model restored", source.enemyName(), e);
        }
      }
      case PRE_DEALLOCATE -> this.removeClone(event.scriptIndex);
      default -> { }
    }
  }

  private void removeClone(final int index) {
    final CloneEntry old = this.clones.remove(index);
    if(old != null && old.replacing) {
      old.model.partInvisible_f4 = old.savedVisibility;
      old.replacing = false;
    }
  }

  private void remove(final int index) {
    if(this.scene != null && this.scene.slot == index && this.scene.preload == null) this.closeScene();
    for(final int cloneIndex : this.clones.keySet().toArray(Integer[]::new)) {
      final CloneEntry clone = this.clones.get(cloneIndex);
      if(clone != null && clone.sourceIndex == index) {
        this.removeClone(cloneIndex);
      }
    }
    final Entry old = this.entries.remove(index);
    if(old != null) {
      if(old.replacing) {
        old.owner.model_148.partInvisible_f4 = old.savedVisibility;
        old.body.clearNativeParts(old.owner);
      }
      old.body.delete();
      if(old.dragoon) {
        final long[] stats = dragoonStats(old.label);
        stats[1]++;
        LOGGER.info("Battle HD: released {}, script {}, created {}, released {}, drawn {}, kept native {}", old.label, index, stats[0], stats[1], stats[2], stats[3]);
      } else if(old.charId >= 0) {
        DELETED[old.charId]++;
      } else {
        enemyStats(old.label)[1]++;
        LOGGER.info("Battle HD: released {}, script {}, body draws {}, weapon draws {}", old.enemyName(), index, old.enemyBodyDraws, old.enemyPropDraws);
      }
    }
  }

  private void releaseAll() {
    this.closeScene();
    for(final int cloneIndex : this.clones.keySet().toArray(Integer[]::new)) {
      this.removeClone(cloneIndex);
    }
    for(final int index : this.entries.keySet().toArray(Integer[]::new)) {
      this.remove(index);
    }
    this.activeBattle = null;
  }

  /** Keep HD models alive through Battle.fadeOutBattle() until PRE_DEALLOCATE in Battle.deallocateCombat(); release here only if the state changes without deallocating them. */
  @EventListener public void stateChanged(final EngineStateChangeEvent event) {
    if(event.engineState != this.activeBattle) {
      this.releaseAll();
    }
  }
}
