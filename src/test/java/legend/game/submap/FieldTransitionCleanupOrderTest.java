package legend.game.submap;

import legend.game.EngineStates;
import legend.game.modding.events.RenderEvent;
import legend.game.modding.events.engine.EngineStateChangeEvent;
import legend.game.submap.albertfield.AlbertFieldMod;
import legend.game.submap.dartfield.DartFieldMod;
import legend.game.submap.feyrbrand.FeyrbrandFieldMod;
import legend.game.submap.fieldparty.FieldPartyMod;
import legend.game.submap.fieldparty.FruegelMod;
import legend.game.submap.plos.PlosFieldMod;
import legend.game.submap.rosefield.RoseFieldMod;
import legend.game.submap.urobolus.UrobolusFieldMod;
import org.junit.jupiter.api.Test;
import sun.misc.Unsafe;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies that field HD mods keep their active submap & HD bodies alive when {@link RenderEvent} fires during
 * transition stages ({@link SubmapState#TRANSITION_TO_COMBAT_19}, {@link SubmapState#TRANSITION_TO_ENGINE_STATE_18},
 * {@link SubmapState#TRANSITION_TO_TITLE_20}, {@link SubmapState#TRANSITION_TO_FMV_21}) so the final field frame
 * drawn by {@code SCRIPTS.tick()} (and captured for the battle dissolve effect) still shows HD characters,
 * and still clean up cleanly once the engine state leaves the submap.
 * Fails on the old code (35bc8303) where {@code RenderEvent} dropped the submap before the last draw.
 */
class FieldTransitionCleanupOrderTest {

  private static <T> T allocate(final Class<T> cls) throws Exception {
    final Field f = Unsafe.class.getDeclaredField("theUnsafe");
    f.setAccessible(true);
    final T inst = cls.cast(((Unsafe)f.get(null)).allocateInstance(cls));
    for(final Field fld : cls.getDeclaredFields()) {
      if(java.lang.reflect.Modifier.isStatic(fld.getModifiers())) continue;
      fld.setAccessible(true);
      if(fld.get(inst) != null) continue;
      if(fld.getType().isAssignableFrom(java.util.HashMap.class)) fld.set(inst, new java.util.HashMap<>());
      else if(fld.getType() == java.util.IdentityHashMap.class) fld.set(inst, new java.util.IdentityHashMap<>());
      else if(fld.getType() == java.util.LinkedHashMap.class) fld.set(inst, new java.util.LinkedHashMap<>());
      else if(fld.getType().isAssignableFrom(java.util.ArrayList.class)) fld.set(inst, new java.util.ArrayList<>());
      else if(fld.getType().isAssignableFrom(java.util.HashSet.class)) fld.set(inst, new java.util.HashSet<>());
    }
    return inst;
  }

  private static void setField(final Object target, final String name, final Object value) throws Exception {
    final Field f = target.getClass().getDeclaredField(name);
    f.setAccessible(true);
    f.set(target, value);
  }

  private static Object getField(final Object target, final String name) throws Exception {
    final Field f = target.getClass().getDeclaredField(name);
    f.setAccessible(true);
    return f.get(target);
  }

  private static void assertSurvivesTransitionThenCleansOnStateChange(
      final Object mod, final String smapField, final String renderMethod, final String stateMethod) throws Exception {
    final SMap smap = allocate(SMap.class);
    final var prevState = EngineStates.currentEngineState_8004dd04;
    try {
      EngineStates.currentEngineState_8004dd04 = smap;
      final Method render = mod.getClass().getDeclaredMethod(renderMethod, RenderEvent.class);
      render.setAccessible(true);
      final Method state = mod.getClass().getDeclaredMethod(stateMethod, EngineStateChangeEvent.class);
      state.setAccessible(true);

      for(final SubmapState stage : new SubmapState[] {
        SubmapState.TRANSITION_TO_COMBAT_19,
        SubmapState.TRANSITION_TO_ENGINE_STATE_18,
        SubmapState.TRANSITION_TO_TITLE_20,
        SubmapState.TRANSITION_TO_FMV_21
      }) {
        setField(mod, smapField, smap);
        smap.smapLoadingStage_800cb430 = stage;
        render.invoke(mod, new RenderEvent());
        assertSame(smap, getField(mod, smapField),
          mod.getClass().getSimpleName() + " must keep HD submap active through final draw in " + stage);
      }

      // Once engine state actually changes away from SMap, stateChanged must release it
      EngineStates.currentEngineState_8004dd04 = null;
      state.invoke(mod, new EngineStateChangeEvent(null, null));
      assertNull(getField(mod, smapField),
        mod.getClass().getSimpleName() + " must clear submap on EngineStateChangeEvent");

      // And if RenderEvent ever fires after engine state changed, it also cleans up
      setField(mod, smapField, smap);
      render.invoke(mod, new RenderEvent());
      assertNull(getField(mod, smapField),
        mod.getClass().getSimpleName() + " must clear submap in RenderEvent once currentEngineState != smap");
    } finally {
      EngineStates.currentEngineState_8004dd04 = prevState;
    }
  }

  @Test
  void allFieldModsKeepHdBodiesThroughBattleTransitionLastDrawAndCleanUpOnStateChange() throws Exception {
    assertSurvivesTransitionThenCleansOnStateChange(allocate(FieldPartyMod.class), "smap", "render", "state");
    assertSurvivesTransitionThenCleansOnStateChange(allocate(AlbertFieldMod.class), "map", "rendering", "stateChanged");
    assertSurvivesTransitionThenCleansOnStateChange(allocate(RoseFieldMod.class), "map", "rendering", "stateChanged");
    assertSurvivesTransitionThenCleansOnStateChange(allocate(FruegelMod.class), "fieldMap", "render", "stateChanged");
    assertSurvivesTransitionThenCleansOnStateChange(allocate(FeyrbrandFieldMod.class), "smap", "rendering", "stateChanged");
    assertSurvivesTransitionThenCleansOnStateChange(allocate(PlosFieldMod.class), "smap", "rendering", "stateChanged");
    assertSurvivesTransitionThenCleansOnStateChange(allocate(UrobolusFieldMod.class), "smap", "rendering", "stateChanged");

    // DartFieldMod (including its owned ImportedPartyFieldDraw)
    final DartFieldMod dart = allocate(DartFieldMod.class);
    final Class<?> ipfdCls = Class.forName("legend.game.submap.dartfield.ImportedPartyFieldDraw");
    final Object ipfd = allocate(ipfdCls);
    setField(dart, "party", ipfd);
    final SMap smap = allocate(SMap.class);
    final var prevState = EngineStates.currentEngineState_8004dd04;
    try {
      EngineStates.currentEngineState_8004dd04 = smap;
      for(final SubmapState stage : new SubmapState[] {
        SubmapState.TRANSITION_TO_COMBAT_19,
        SubmapState.TRANSITION_TO_ENGINE_STATE_18,
        SubmapState.TRANSITION_TO_TITLE_20,
        SubmapState.TRANSITION_TO_FMV_21
      }) {
        setField(dart, "smap", smap);
        setField(ipfd, "smap", smap);
        smap.smapLoadingStage_800cb430 = stage;
        dart.rendering(new RenderEvent());
        assertSame(smap, getField(dart, "smap"), "DartFieldMod must stay active in " + stage);
        assertSame(smap, getField(ipfd, "smap"), "ImportedPartyFieldDraw must stay active in " + stage);
      }
      EngineStates.currentEngineState_8004dd04 = null;
      dart.stateChanged(new EngineStateChangeEvent(null, null));
      assertNull(getField(dart, "smap"), "DartFieldMod must clear on EngineStateChangeEvent");
      assertNull(getField(ipfd, "smap"), "ImportedPartyFieldDraw must clear on EngineStateChangeEvent");
    } finally {
      EngineStates.currentEngineState_8004dd04 = prevState;
    }
  }
}
