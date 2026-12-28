package legend.game.combat.hd;

import legend.core.gpu.Rect4i;
import legend.core.gte.ModelPart10;
import legend.core.renderer.InterpolationMode;
import legend.core.tags.Tag;
import legend.game.EngineState;
import legend.game.combat.effects.EffectManagerData6c;
import legend.game.combat.effects.EffectManagerParams;
import legend.game.combat.effects.ModelEffect13c;
import legend.game.combat.meru.MeruMod;
import legend.game.combat.rose.RoseMod;
import legend.game.combat.shana.ShanaMod;
import legend.game.combat.trellis.TrellisDartMod;
import legend.game.modding.events.battle.BattleEndedEvent;
import legend.game.modding.events.engine.EngineStateChangeEvent;
import legend.game.scripting.ScriptLifecycleEvent;
import legend.game.types.GameState52c;
import legend.game.types.GsRVIEW2;
import legend.game.types.Model124;
import org.junit.jupiter.api.Test;
import org.legendofdragoon.modloader.events.EventListener;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import static legend.game.combat.bent.BattleEntity27c.FLAG_HIDE;
import static org.junit.jupiter.api.Assertions.*;

class HdBattleEndFadeTest {
  private static final class StubBody implements HdBattleBody {
    final long propBit;
    int queued, deleted;

    StubBody(final long propBit) {
      this.propBit = propBit;
    }

    @Override public boolean matches(final Model124 model) { return true; }
    @Override public long propMask() { return this.propBit; }
    @Override public boolean hasProp() { return this.propBit != 0; }
    @Override public boolean supportsPartVisibility(final long hidden) { return (hidden & ~this.propBit) == 0; }
    @Override public boolean supportsClonedDraw() { return true; }
    @Override public boolean blendsPose() { return true; }
    @Override public void queue(final Model124 model, final boolean useScissor, final Rect4i scissor, final boolean propVisible) {
      this.queued++;
    }
    @Override public void delete() { this.deleted++; }
  }

  private static final class StubQueue implements HdBattleMod.CloneQueue {
    @Override public int interpolationMark() { return 0; }
    @Override public void tagInterpolation(final int mark, final Object key, final InterpolationMode mode) { }
    @Override public void renderInterpolated(final Object key, final InterpolationMode mode, final Runnable action) {
      action.run();
    }
  }

  private static final class StubScript implements HdBattleMod.ScriptView {
    final Object inner;
    final int flags;

    StubScript(final Object inner, final int flags) {
      this.inner = inner;
      this.flags = flags;
    }

    @Override public Object innerStruct() { return this.inner; }
    @Override public boolean hasAnyFlag(final int mask) { return (this.flags & mask) != 0; }
  }

  private static final class StubState extends EngineState<StubState> {
    StubState() { super(null); }
    @Override public Tag writeSaveData(final GameState52c gameState) { return null; }
    @Override public void readSaveData(final GameState52c gameState, final Tag tag) { }
    @Override public GsRVIEW2 getCamera() { return null; }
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

  private static StubScript cloneState(final int scriptIndex, final long invis) {
    final var effect = new ModelEffect13c("clone-" + scriptIndex);
    effect.model_134 = effect.model_10;
    effect.model_134.modelParts_00 = new ModelPart10[26];
    effect.model_134.partInvisible_f4 = invis;
    final var params = new EffectManagerParams.AnimType();
    params.flags_00 = 0x1400_0040;
    final var manager = new EffectManagerData6c<>(null, "Cloned bent model 11", params);
    manager.effect_44 = effect;
    return new StubScript(manager, 0);
  }

  private static Model124 modelOf(final StubScript script) {
    return ((ModelEffect13c)((EffectManagerData6c<?>)script.inner).effect_44).model_134;
  }

  private static boolean listensFor(final Class<?> modClass, final Class<?> eventClass) {
    for(final Method method : modClass.getDeclaredMethods()) {
      if(method.isAnnotationPresent(EventListener.class)
        && method.getParameterCount() == 1
        && method.getParameterTypes()[0] == eventClass) {
        return true;
      }
    }
    return false;
  }

  @Test
  void battleModsReleaseOnDeallocateOrStateChangeNotBattleEndedEvent() {
    for(final Class<?> modClass : List.of(HdBattleMod.class, MeruMod.class, RoseMod.class, ShanaMod.class, TrellisDartMod.class)) {
      assertFalse(listensFor(modClass, BattleEndedEvent.class), modClass.getSimpleName() + " must not release on BattleEndedEvent");
      assertTrue(listensFor(modClass, ScriptLifecycleEvent.class), modClass.getSimpleName() + " must release on PRE_DEALLOCATE");
      assertTrue(listensFor(modClass, EngineStateChangeEvent.class), modClass.getSimpleName() + " must have state-change cleanup");
    }
  }

  @Test
  void cloneDeallocatingDuringFadeKeepsSourceBodyAliveUntilSourceDeallocates() {
    final var states = new HashMap<Integer, HdBattleMod.ScriptView>();
    states.put(11, new StubScript(null, FLAG_HIDE));
    final var clone = cloneState(16, 1L << 3);
    states.put(16, clone);

    final var mod = new HdBattleMod(states::get, new StubQueue());
    final var body = new StubBody(1L << 3);
    final String label = "TestEndFadeClone";
    final long releasedBefore = HdBattleMod.ENEMY_STATS.getOrDefault(label, new long[3])[1];
    mod.registerForTest(11, null, body, -1, label);

    // Clone draws during fade, then deallocates (e.g. with DEFF manager) while source stays alive
    mod.lifecycle(event(16, ScriptLifecycleEvent.Lifecycle.PRE_RENDER_CALLBACK));
    mod.lifecycle(event(16, ScriptLifecycleEvent.Lifecycle.POST_RENDER_CALLBACK));
    assertEquals(1, body.queued);

    mod.lifecycle(event(16, ScriptLifecycleEvent.Lifecycle.PRE_DEALLOCATE));
    assertEquals(0, body.deleted);
    assertEquals(1L << 3, modelOf(clone).partInvisible_f4);

    // Source deallocates at full black -> deleted exactly once
    mod.lifecycle(event(11, ScriptLifecycleEvent.Lifecycle.PRE_DEALLOCATE));
    assertEquals(1, body.deleted);
    assertEquals(releasedBefore + 1, HdBattleMod.ENEMY_STATS.get(label)[1]);

    // Repeat deallocate and later state change never double-release
    mod.lifecycle(event(11, ScriptLifecycleEvent.Lifecycle.PRE_DEALLOCATE));
    mod.stateChanged(new EngineStateChangeEvent(null, new StubState()));
    assertEquals(1, body.deleted);
    assertEquals(releasedBefore + 1, HdBattleMod.ENEMY_STATS.get(label)[1]);
  }

  @Test
  void sourceDeallocatingBeforeCloneCleansUpCloneWithoutReuseOrDoubleFree() {
    final var states = new HashMap<Integer, HdBattleMod.ScriptView>();
    states.put(11, new StubScript(null, FLAG_HIDE));
    final var clone = cloneState(16, 1L << 3);
    states.put(16, clone);

    final var mod = new HdBattleMod(states::get, new StubQueue());
    final var body = new StubBody(1L << 3);
    mod.registerForTest(11, null, body, -1, "TestEndFadeSourceFirst");

    mod.lifecycle(event(16, ScriptLifecycleEvent.Lifecycle.PRE_RENDER_CALLBACK));
    assertEquals(~0L, modelOf(clone).partInvisible_f4);

    // Source deallocates mid-clone-render -> restores clone visibility and deletes body once
    mod.lifecycle(event(11, ScriptLifecycleEvent.Lifecycle.PRE_DEALLOCATE));
    assertEquals(1L << 3, modelOf(clone).partInvisible_f4);
    assertEquals(1, body.deleted);

    // Late clone post-render and deallocate are safe no-ops
    mod.lifecycle(event(16, ScriptLifecycleEvent.Lifecycle.POST_RENDER_CALLBACK));
    mod.lifecycle(event(16, ScriptLifecycleEvent.Lifecycle.PRE_DEALLOCATE));
    assertEquals(0, body.queued);
    assertEquals(1, body.deleted);
  }

  @Test
  void earlyPlayerDeallocateReleasesOnceAndNextBattleStartsClean() {
    final var mod = new HdBattleMod(index -> null, new StubQueue());
    final var first = new StubBody(1L << 14);
    final long deletedBefore = HdBattleMod.DELETED[0];
    mod.registerForTest(6, null, first, 0, null);

    mod.lifecycle(event(6, ScriptLifecycleEvent.Lifecycle.PRE_DEALLOCATE));
    assertEquals(1, first.deleted);
    assertEquals(deletedBefore + 1, HdBattleMod.DELETED[0]);

    mod.lifecycle(event(6, ScriptLifecycleEvent.Lifecycle.PRE_DEALLOCATE));
    assertEquals(1, first.deleted);
    assertEquals(deletedBefore + 1, HdBattleMod.DELETED[0]);

    final var second = new StubBody(1L << 14);
    mod.registerForTest(6, null, second, 0, null);
    mod.lifecycle(event(6, ScriptLifecycleEvent.Lifecycle.PRE_DEALLOCATE));
    assertEquals(1, first.deleted);
    assertEquals(1, second.deleted);
    assertEquals(deletedBefore + 2, HdBattleMod.DELETED[0]);
  }

  @Test
  void engineStateChangeReleasesRemainingEntriesAndClonesOnce() {
    final var states = new HashMap<Integer, HdBattleMod.ScriptView>();
    states.put(11, new StubScript(null, FLAG_HIDE));
    final var clone = cloneState(16, 1L << 3);
    states.put(16, clone);

    final var mod = new HdBattleMod(states::get, new StubQueue());
    final var enemy = new StubBody(1L << 3);
    final var player = new StubBody(1L << 14);
    final long deletedBefore = HdBattleMod.DELETED[0];
    mod.registerForTest(11, null, enemy, -1, "TestEndFadeStateChange");
    mod.registerForTest(6, null, player, 0, null);

    mod.lifecycle(event(16, ScriptLifecycleEvent.Lifecycle.PRE_RENDER_CALLBACK));
    assertEquals(~0L, modelOf(clone).partInvisible_f4);

    // Forced exit without deallocateCombat(): state change restores clone and deletes both bodies once
    mod.stateChanged(new EngineStateChangeEvent(null, new StubState()));
    assertEquals(1L << 3, modelOf(clone).partInvisible_f4);
    assertEquals(1, enemy.deleted);
    assertEquals(1, player.deleted);
    assertEquals(deletedBefore + 1, HdBattleMod.DELETED[0]);

    mod.stateChanged(new EngineStateChangeEvent(null, new StubState()));
    assertEquals(1, enemy.deleted);
    assertEquals(1, player.deleted);
    assertEquals(deletedBefore + 1, HdBattleMod.DELETED[0]);
  }

  private static DragoonPreload preloadOf(final StubBody body) {
    final var preload = new DragoonPreload(CompletableFuture.completedFuture(new DragoonPreload.Decoded(null)));
    assertSame(body, preload.advance((actor, textures) -> body));
    return preload;
  }

  @Test
  void dragoonTransformationSceneClosesOnTickerDeallocateAndKeepsNormalBodyUntilSlotDeallocates() {
    final var mod = new HdBattleMod(index -> null, new StubQueue());
    final var normalBody = new StubBody(1L << 14);
    final var sceneBody = new StubBody(0);
    final var hidden = new Model124("dragoon-opening");
    hidden.partInvisible_f4 = ~0L;
    final long deletedBefore = HdBattleMod.DELETED[0];

    mod.registerForTest(6, null, normalBody, 0, null);
    mod.openSceneForTest(6, 20, preloadOf(sceneBody), hidden, 1L << 2, 21);
    assertTrue(mod.hasOpenSceneForTest());

    // Effect script deallocates first: restores hidden native model while scene stays open
    mod.lifecycle(event(21, ScriptLifecycleEvent.Lifecycle.PRE_DEALLOCATE));
    assertEquals(1L << 2, hidden.partInvisible_f4);
    assertTrue(mod.hasOpenSceneForTest());
    assertEquals(0, sceneBody.deleted);
    assertEquals(0, normalBody.deleted);

    // DEFF ticker deallocates at fade start: closes transformation preload once, keeps normal body through fade
    mod.lifecycle(event(20, ScriptLifecycleEvent.Lifecycle.PRE_DEALLOCATE));
    assertFalse(mod.hasOpenSceneForTest());
    assertEquals(1, sceneBody.deleted);
    assertEquals(0, normalBody.deleted);

    // Repeat ticker deallocate never double-frees
    mod.lifecycle(event(20, ScriptLifecycleEvent.Lifecycle.PRE_DEALLOCATE));
    assertEquals(1, sceneBody.deleted);

    // Normal body deallocates at full black -> deleted once
    mod.lifecycle(event(6, ScriptLifecycleEvent.Lifecycle.PRE_DEALLOCATE));
    assertEquals(1, normalBody.deleted);
    assertEquals(deletedBefore + 1, HdBattleMod.DELETED[0]);

    mod.stateChanged(new EngineStateChangeEvent(null, new StubState()));
    assertEquals(1, sceneBody.deleted);
    assertEquals(1, normalBody.deleted);
    assertEquals(deletedBefore + 1, HdBattleMod.DELETED[0]);
  }

  @Test
  void dragoonSpellSceneBorrowsPartyBodyAndClosesOnTickerOrStateChangeWithoutDoubleFree() {
    final var mod = new HdBattleMod(index -> null, new StubQueue());
    final var dragoonBody = new StubBody(0);
    final var hidden = new Model124("dragoon-spell");
    hidden.partInvisible_f4 = ~0L;
    final String label = "Dragoon lavitz";
    final long releasedBefore = HdBattleMod.DRAGOON_STATS.getOrDefault(label, new long[4])[1];

    mod.registerForTest(7, null, dragoonBody, 1, label, true);
    mod.openSceneForTest(7, 22, null, hidden, 1L << 4, 23);

    // DEFF ticker deallocates: restores native model and closes scene without deleting borrowed Dragoon body
    mod.lifecycle(event(22, ScriptLifecycleEvent.Lifecycle.PRE_DEALLOCATE));
    assertFalse(mod.hasOpenSceneForTest());
    assertEquals(1L << 4, hidden.partInvisible_f4);
    assertEquals(0, dragoonBody.deleted);

    // Dragoon body deallocates at full black -> deleted once
    mod.lifecycle(event(7, ScriptLifecycleEvent.Lifecycle.PRE_DEALLOCATE));
    assertEquals(1, dragoonBody.deleted);
    assertEquals(releasedBefore + 1, HdBattleMod.DRAGOON_STATS.get(label)[1]);

    // Repeat deallocate and state change never double-free
    mod.lifecycle(event(7, ScriptLifecycleEvent.Lifecycle.PRE_DEALLOCATE));
    mod.stateChanged(new EngineStateChangeEvent(null, new StubState()));
    assertEquals(1, dragoonBody.deleted);
    assertEquals(releasedBefore + 1, HdBattleMod.DRAGOON_STATS.get(label)[1]);
  }

  @Test
  void engineStateChangeClosesOpenDragoonScenePreloadAndRestoresHiddenModelOnce() {
    final var mod = new HdBattleMod(index -> null, new StubQueue());
    final var normalBody = new StubBody(1L << 14);
    final var sceneBody = new StubBody(0);
    final var hidden = new Model124("dragoon-state-change");
    hidden.partInvisible_f4 = ~0L;
    final long deletedBefore = HdBattleMod.DELETED[0];

    mod.registerForTest(6, null, normalBody, 0, null);
    mod.openSceneForTest(6, 24, preloadOf(sceneBody), hidden, 1L << 5, 25);

    // Forced exit without DEFF or combatant deallocate: releaseAll() closes scene, restores model and deletes both bodies once
    mod.stateChanged(new EngineStateChangeEvent(null, new StubState()));
    assertFalse(mod.hasOpenSceneForTest());
    assertEquals(1L << 5, hidden.partInvisible_f4);
    assertEquals(1, sceneBody.deleted);
    assertEquals(1, normalBody.deleted);
    assertEquals(deletedBefore + 1, HdBattleMod.DELETED[0]);

    mod.stateChanged(new EngineStateChangeEvent(null, new StubState()));
    assertEquals(1, sceneBody.deleted);
    assertEquals(1, normalBody.deleted);
    assertEquals(deletedBefore + 1, HdBattleMod.DELETED[0]);
  }
}
