package legend.game.combat.hd;

import legend.core.gpu.Rect4i;
import legend.core.gte.ModelPart10;
import legend.core.renderer.InterpolationMode;
import legend.game.combat.effects.EffectManagerData6c;
import legend.game.combat.effects.EffectManagerParams;
import legend.game.combat.effects.ModelEffect13c;
import legend.game.scripting.ScriptLifecycleEvent;
import legend.game.types.Model124;
import legend.game.tmd.TmdObjTable1c;
import legend.game.unpacker.FileData;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.HashMap;

import static legend.game.combat.bent.BattleEntity27c.FLAG_HIDE;
import static legend.game.scripting.ScriptState.FLAG_CHILD_SCRIPT;
import static org.junit.jupiter.api.Assertions.*;

class HdBattleCloneHookTest {
  private static class StubBody implements HdBattleBody {
    final long propBit;
    final boolean matches;
    int queued, deleted, checks;
    boolean lastPropVisible;

    StubBody(final long propBit, final boolean matches) {
      this.propBit = propBit;
      this.matches = matches;
    }

    @Override public boolean matches(final Model124 model) throws Exception { this.checks++; return this.matches; }
    @Override public long propMask() { return this.propBit; }
    @Override public boolean hasProp() { return this.propBit != 0; }
    @Override public boolean supportsPartVisibility(final long hidden) { return (hidden & ~this.propBit) == 0; }
    @Override public boolean supportsClonedDraw() { return true; }
    @Override public boolean blendsPose() { return true; }
    @Override public void queue(final Model124 model, final boolean useScissor, final Rect4i scissor, final boolean propVisible) {
      this.queued++;
      this.lastPropVisible = propVisible;
    }
    @Override public void delete() { this.deleted++; }
  }

  static Model124 singleVertexModel(final short x) {
    final var bytes = java.nio.ByteBuffer.allocate(36).order(java.nio.ByteOrder.LITTLE_ENDIAN);
    bytes.putInt(0, 28).putInt(4, 1).putShort(28, x);
    final var data = new FileData(bytes.array());
    final var part = new ModelPart10();
    part.tmd_08 = new TmdObjTable1c("single vertex", data, data);
    final var model = new Model124("effect");
    model.modelParts_00 = new ModelPart10[]{part};
    return model;
  }

  @Test void repeatedMissIsCheckedAgainWhenTheEffectReloadsItsParts() throws Exception {
    final var misses = new HdBattleMod.CloneMisses();
    final var owner = singleVertexModel((short)7);
    final String target = HdBattleFiles.fingerprint(owner);
    final var body = new StubBody(0, false) {
      @Override public boolean matches(final Model124 model) throws Exception {
        this.checks++;
        return target.equals(HdBattleFiles.fingerprint(model));
      }
    };
    assertTrue(misses.matches(body, owner));
    final var model = singleVertexModel((short)4);
    assertFalse(misses.matches(body, model));
    assertFalse(misses.matches(body, model));
    assertEquals(2, body.checks);
    model.modelParts_00 = model.modelParts_00.clone();
    assertFalse(misses.matches(body, model));
    assertEquals(3, body.checks);
    model.modelParts_00[0].tmd_08.vert_top_00[0].x = 7;
    assertTrue(misses.matches(body, model), "same parts and vertex objects now have the owner's geometry");
    assertEquals(4, body.checks);
  }

  private static final class StubQueue implements HdBattleMod.CloneQueue {
    int renders, tags;
    Object lastKey;
    InterpolationMode lastTagMode;

    @Override public int interpolationMark() { return 7; }
    @Override public void tagInterpolation(final int mark, final Object key, final InterpolationMode mode) {
      this.tags++;
      this.lastKey = key;
      this.lastTagMode = mode;
    }
    @Override public void renderInterpolated(final Object key, final InterpolationMode mode, final Runnable action) {
      this.renders++;
      this.lastKey = key;
      action.run();
    }
  }

  private static final class StubScript implements HdBattleMod.ScriptView {
    final Object inner;
    int flags;

    StubScript(final Object inner, final int flags) {
      this.inner = inner;
      this.flags = flags;
    }

    @Override public Object innerStruct() { return this.inner; }
    @Override public boolean hasAnyFlag(final int mask) { return (this.flags & mask) != 0; }
  }

  private static ScriptLifecycleEvent event(final int scriptIndex, final ScriptLifecycleEvent.Lifecycle lifecycle) {
    try {
      final var ev = new ScriptLifecycleEvent(scriptIndex);
      final Field f = ScriptLifecycleEvent.class.getDeclaredField("lifecycle");
      f.setAccessible(true);
      f.set(ev, lifecycle);
      return ev;
    } catch(final ReflectiveOperationException e) {
      throw new AssertionError(e);
    }
  }

  private static StubScript cloneState(final int scriptIndex, final int flags00, final long invis) {
    final var effect = new ModelEffect13c("clone-" + scriptIndex);
    effect.model_134 = effect.model_10;
    effect.model_134.modelParts_00 = new ModelPart10[26];
    effect.model_134.partInvisible_f4 = invis;
    final var params = new EffectManagerParams.AnimType();
    params.flags_00 = flags00;
    final var manager = new EffectManagerData6c<>(null, "Cloned bent model 11", params);
    manager.effect_44 = effect;
    return new StubScript(manager, 0);
  }

  private static StubScript dummySourceState(final int flags) {
    return new StubScript(null, flags);
  }

  private static Model124 modelOf(final StubScript script) {
    return ((ModelEffect13c)((EffectManagerData6c<?>)script.inner).effect_44).model_134;
  }

  @Test
  void enemyCloneReplacesSuppressesRestoresVisibilityAndRespectsPropHide() {
    final var states = new HashMap<Integer, HdBattleMod.ScriptView>();
    states.put(11, dummySourceState(FLAG_HIDE));
    final var clone = cloneState(16, 0x1400_0040, 0L);
    states.put(16, clone);

    final var queue = new StubQueue();
    final var mod = new HdBattleMod(states::get, queue);
    final var body = new StubBody(1L << 3, true);
    mod.registerForTest(11, null, body, -1, "TestFruegel262");

    final var model = modelOf(clone);
    mod.lifecycle(event(16, ScriptLifecycleEvent.Lifecycle.PRE_RENDER_CALLBACK));
    assertEquals(~0L, model.partInvisible_f4, "all native parts suppressed during ModelEffect13c render");

    mod.lifecycle(event(16, ScriptLifecycleEvent.Lifecycle.POST_RENDER_CALLBACK));
    assertEquals(0L, model.partInvisible_f4, "native visibility restored after render");
    assertEquals(1, body.queued);
    assertTrue(body.lastPropVisible);
    assertEquals(1, queue.renders);
    assertEquals(InterpolationMode.INDIVIDUAL, queue.lastTagMode);

    // Prop bit hidden -> HD club hidden while body still draws
    model.partInvisible_f4 = 1L << 3;
    mod.lifecycle(event(16, ScriptLifecycleEvent.Lifecycle.PRE_RENDER_CALLBACK));
    assertEquals(~0L, model.partInvisible_f4);
    mod.lifecycle(event(16, ScriptLifecycleEvent.Lifecycle.POST_RENDER_CALLBACK));
    assertEquals(1L << 3, model.partInvisible_f4);
    assertEquals(2, body.queued);
    assertFalse(body.lastPropVisible);
    assertEquals(0, body.deleted);
  }

  @Test
  void aCopiedDragoonModelShowsTheHdBodyWhileThePartyMemberIsHidden() {
    // The Dragoon addition hides the party member and draws a copy of its model from an effect script
    final var states = new HashMap<Integer, HdBattleMod.ScriptView>();
    states.put(7, dummySourceState(FLAG_HIDE));
    final var clone = cloneState(16, 0x1400_0040, 0L);
    states.put(16, clone);

    final var mod = new HdBattleMod(states::get, new StubQueue());
    final var body = new StubBody(0, true);
    final long[] before = HdBattleMod.DRAGOON_STATS.computeIfAbsent("Dragoon lavitz", k -> new long[4]).clone();
    mod.registerForTest(7, null, body, 1, "Dragoon lavitz", true);

    final var model = modelOf(clone);
    mod.lifecycle(event(16, ScriptLifecycleEvent.Lifecycle.PRE_RENDER_CALLBACK));
    assertEquals(~0L, model.partInvisible_f4, "original parts hidden on the copy");
    mod.lifecycle(event(16, ScriptLifecycleEvent.Lifecycle.POST_RENDER_CALLBACK));
    assertEquals(0L, model.partInvisible_f4);
    assertEquals(1, body.queued);
    assertEquals(before[2] + 1, HdBattleMod.DRAGOON_STATS.get("Dragoon lavitz")[2]);
  }

  @Test
  void refusesTranslucentNegativeFlagsAndChildScriptFlag() {
    final var states = new HashMap<Integer, HdBattleMod.ScriptView>();
    states.put(11, dummySourceState(FLAG_HIDE));
    final var translucent = cloneState(16, 0x5400_0040, 0L);
    final var negative = cloneState(17, -1, 0L);
    final var child = cloneState(18, 0x1400_0040, 0L);
    child.flags |= FLAG_CHILD_SCRIPT;
    states.put(16, translucent);
    states.put(17, negative);
    states.put(18, child);

    final var queue = new StubQueue();
    final var mod = new HdBattleMod(states::get, queue);
    final var body = new StubBody(1L << 3, true);
    mod.registerForTest(11, null, body, -1, "TestFlags");

    for(final int idx : new int[]{16, 17, 18}) {
      mod.lifecycle(event(idx, ScriptLifecycleEvent.Lifecycle.PRE_RENDER_CALLBACK));
      mod.lifecycle(event(idx, ScriptLifecycleEvent.Lifecycle.POST_RENDER_CALLBACK));
    }
    assertEquals(0, body.queued);
    assertEquals(0, queue.renders);
  }

  @Test
  void refusesWhenSourceVisibleOrSecondCloneActiveSequentially() {
    final var states = new HashMap<Integer, HdBattleMod.ScriptView>();
    final var source = dummySourceState(0); // NOT hidden!
    states.put(11, source);
    final var cloneA = cloneState(16, 0x1400_0040, 0L);
    final var cloneB = cloneState(17, 0x1400_0040, 0L);
    states.put(16, cloneA);
    states.put(17, cloneB);

    final var queue = new StubQueue();
    final var mod = new HdBattleMod(states::get, queue);
    final var body = new StubBody(1L << 3, true);
    mod.registerForTest(11, null, body, -1, "TestGuard");

    // Source visible -> refused
    mod.lifecycle(event(16, ScriptLifecycleEvent.Lifecycle.PRE_RENDER_CALLBACK));
    mod.lifecycle(event(16, ScriptLifecycleEvent.Lifecycle.POST_RENDER_CALLBACK));
    assertEquals(0, body.queued);

    // Hide source -> sequential PRE -> POST for cloneA, then PRE -> POST for cloneB (real ScriptState.render order)
    source.flags |= FLAG_HIDE;
    mod.lifecycle(event(16, ScriptLifecycleEvent.Lifecycle.PRE_RENDER_CALLBACK));
    assertEquals(~0L, modelOf(cloneA).partInvisible_f4);
    mod.lifecycle(event(16, ScriptLifecycleEvent.Lifecycle.POST_RENDER_CALLBACK));
    assertEquals(0L, modelOf(cloneA).partInvisible_f4);
    assertEquals(1, body.queued);

    // While cloneA is live (not yet deallocated), cloneB must stay native
    mod.lifecycle(event(17, ScriptLifecycleEvent.Lifecycle.PRE_RENDER_CALLBACK));
    assertEquals(0L, modelOf(cloneB).partInvisible_f4, "second clone left native");
    mod.lifecycle(event(17, ScriptLifecycleEvent.Lifecycle.POST_RENDER_CALLBACK));
    assertEquals(1, body.queued);

    // After cloneA deallocates, ownership is released and cloneB can draw HD
    mod.lifecycle(event(16, ScriptLifecycleEvent.Lifecycle.PRE_DEALLOCATE));
    mod.lifecycle(event(17, ScriptLifecycleEvent.Lifecycle.PRE_RENDER_CALLBACK));
    assertEquals(~0L, modelOf(cloneB).partInvisible_f4);
    mod.lifecycle(event(17, ScriptLifecycleEvent.Lifecycle.POST_RENDER_CALLBACK));
    assertEquals(2, body.queued);
  }

  @Test
  void legacyBodyWithoutClonedDrawOptInStaysNative() {
    final var states = new HashMap<Integer, HdBattleMod.ScriptView>();
    states.put(11, dummySourceState(FLAG_HIDE));
    final var clone = cloneState(16, 0x1400_0040, 0L);
    states.put(16, clone);

    final var queue = new StubQueue();
    final var mod = new HdBattleMod(states::get, queue);
    final int[] queued = {0};
    final HdBattleBody legacyBody = new HdBattleBody() {
      @Override public boolean matches(final Model124 model) { return true; }
      @Override public long propMask() { return 0L; }
      @Override public boolean hasProp() { return false; }
      @Override public void queue(final Model124 model, final boolean useScissor, final Rect4i scissor, final boolean propVisible) {
        queued[0]++;
      }
      @Override public void delete() { }
    };
    assertFalse(legacyBody.supportsClonedDraw(), "default HdBattleBody must opt out of cloned draws");
    mod.registerForTest(11, null, legacyBody, -1, "LegacyDoel");

    mod.lifecycle(event(16, ScriptLifecycleEvent.Lifecycle.PRE_RENDER_CALLBACK));
    assertEquals(0L, modelOf(clone).partInvisible_f4, "legacy enemy clone left native");
    mod.lifecycle(event(16, ScriptLifecycleEvent.Lifecycle.POST_RENDER_CALLBACK));
    assertEquals(0, queued[0]);
    assertEquals(0, queue.renders);
  }

  @Test
  void duplicateSpeciesEnemiesBindCloneToHiddenSource() {
    final var states = new HashMap<Integer, HdBattleMod.ScriptView>();
    states.put(11, dummySourceState(0)); // entry 1 visible
    states.put(12, dummySourceState(FLAG_HIDE)); // entry 2 hidden
    final var clone = cloneState(16, 0x1400_0040, 0L);
    states.put(16, clone);

    final var queue = new StubQueue();
    final var mod = new HdBattleMod(states::get, queue);
    final var body1 = new StubBody(1L << 3, true);
    final var body2 = new StubBody(1L << 3, true);
    mod.registerForTest(11, null, body1, -1, "TwinEnemy");
    mod.registerForTest(12, null, body2, -1, "TwinEnemy");

    mod.lifecycle(event(16, ScriptLifecycleEvent.Lifecycle.PRE_RENDER_CALLBACK));
    assertEquals(~0L, modelOf(clone).partInvisible_f4, "clone binds to hidden entry 2 and suppresses native parts");
    mod.lifecycle(event(16, ScriptLifecycleEvent.Lifecycle.POST_RENDER_CALLBACK));
    assertEquals(0L, modelOf(clone).partInvisible_f4);
    assertEquals(0, body1.queued, "visible entry 1 must not be drawn for clone");
    assertEquals(1, body2.queued, "hidden entry 2 must draw HD for clone");
    assertEquals(1, queue.renders);
  }

  @Test
  void playerEntriesExcludedFromCloneHook() {
    final var states = new HashMap<Integer, HdBattleMod.ScriptView>();
    states.put(3, dummySourceState(FLAG_HIDE));
    states.put(16, cloneState(16, 0x1400_0040, 0L));

    final var queue = new StubQueue();
    final var mod = new HdBattleMod(states::get, queue);
    final var playerBody = new StubBody(1L << 3, true);
    mod.registerForTest(3, null, playerBody, 0, "Dart");

    mod.lifecycle(event(16, ScriptLifecycleEvent.Lifecycle.PRE_RENDER_CALLBACK));
    mod.lifecycle(event(16, ScriptLifecycleEvent.Lifecycle.POST_RENDER_CALLBACK));
    assertEquals(0, playerBody.queued);
    assertEquals(0, queue.renders);
  }

  @Test
  void deallocateAndBattleEndCleanUpWithoutDoubleFreeingBody() {
    final var states = new HashMap<Integer, HdBattleMod.ScriptView>();
    states.put(11, dummySourceState(FLAG_HIDE));
    final var clone = cloneState(16, 0x1400_0040, 1L << 3);
    states.put(16, clone);

    final var queue = new StubQueue();
    final var mod = new HdBattleMod(states::get, queue);
    final var body = new StubBody(1L << 3, true);
    mod.registerForTest(11, null, body, -1, "TestCleanup");

    final var model = modelOf(clone);
    mod.lifecycle(event(16, ScriptLifecycleEvent.Lifecycle.PRE_RENDER_CALLBACK));
    assertEquals(~0L, model.partInvisible_f4);

    // Clone deallocates mid-render -> restores visibility, NEVER deletes borrowed body
    mod.lifecycle(event(16, ScriptLifecycleEvent.Lifecycle.PRE_DEALLOCATE));
    assertEquals(1L << 3, model.partInvisible_f4);
    assertEquals(0, body.deleted);

    // Source script deallocates when battle ends -> deletes main body exactly once
    mod.lifecycle(event(11, ScriptLifecycleEvent.Lifecycle.PRE_DEALLOCATE));
    assertEquals(1, body.deleted);
    mod.lifecycle(event(11, ScriptLifecycleEvent.Lifecycle.PRE_DEALLOCATE));
    assertEquals(1, body.deleted);
  }
}
