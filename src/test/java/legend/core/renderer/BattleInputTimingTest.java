package legend.core.renderer;

import legend.core.platform.NoopPlatformManager;
import legend.core.platform.NoopWindow;
import legend.core.platform.PlatformManager;
import legend.core.platform.SdlPlatformManager;
import legend.core.platform.Window;
import legend.core.platform.input.InputAction;
import legend.core.platform.input.InputActionState;
import legend.game.combat.Battle;
import org.junit.jupiter.api.Test;
import sun.misc.Unsafe;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Hermetic unit tests for battle input polling before stepping frames:
 * verifies battle-only / stepping-frame-only gating, separation of event draining from repeat/reset work,
 * and one-step visibility semantics with {@link Window#setKeepPressed(boolean)} and {@link PlatformManager#clearPressed()}.
 */
class BattleInputTimingTest {

  private static Battle dummyBattle() throws Exception {
    final Field f = Unsafe.class.getDeclaredField("theUnsafe");
    f.setAccessible(true);
    return (Battle)((Unsafe)f.get(null)).allocateInstance(Battle.class);
  }

  @Test
  void pollsOnlyOnActiveUnpausedSteppingBattleFrames() throws Exception {
    final Battle battle = dummyBattle();
    assertTrue(RenderEngine.shouldPollBattleEvents(false, false, false, battle), "active stepping battle frame must poll");
    assertFalse(RenderEngine.shouldPollBattleEvents(true, false, false, battle), "in-between frame must never poll");
    assertFalse(RenderEngine.shouldPollBattleEvents(false, true, false, battle), "paused frame must never poll");
    assertFalse(RenderEngine.shouldPollBattleEvents(false, false, true, battle), "pending pause frame must never poll");
    assertFalse(RenderEngine.shouldPollBattleEvents(false, false, false, null), "null engine state must never poll");
    assertFalse(RenderEngine.shouldPollBattleEvents(false, false, false, new Object()), "non-battle state (menu/field/world/movie) must never poll");
  }

  @Test
  @SuppressWarnings("unchecked")
  void pollEventsDoesNotRunActionStateResetOrRepeatTail() throws Exception {
    final SdlPlatformManager mgr = new SdlPlatformManager();
    final Field clearField = SdlPlatformManager.class.getDeclaredField("clearActionStates");
    clearField.setAccessible(true);
    final Field statesField = SdlPlatformManager.class.getDeclaredField("actionStates");
    statesField.setAccessible(true);

    final Map<InputAction, InputActionState> states = (Map<InputAction, InputActionState>)statesField.get(mgr);
    states.put(null, new InputActionState());
    mgr.resetActionStates();
    assertTrue((boolean)clearField.get(mgr));

    // Extra battle poll drains SDL events only; it must not clear action states or consume the reset flag
    mgr.pollEvents();
    assertTrue((boolean)clearField.get(mgr), "pollEvents must not consume clearActionStates");
    assertEquals(1, states.size(), "pollEvents must not clear actionStates");

    // Regular tickInput still performs the reset tail
    final Method tick = SdlPlatformManager.class.getDeclaredMethod("tickInput");
    tick.setAccessible(true);
    tick.invoke(mgr);
    assertFalse((boolean)clearField.get(mgr), "tickInput must still clear clearActionStates");
    assertTrue(states.isEmpty(), "tickInput must still clear actionStates");
  }

  @Test
  void keepPressedAndClearPressedDeliverEachPressToExactlyOneStep() throws Exception {
    final Set<String> pressed = new HashSet<>();
    final int[] pollCalls = {0};
    final int[] clearCalls = {0};

    final PlatformManager stub = new NoopPlatformManager() {
      @Override public void pollEvents() { pollCalls[0]++; }
      @Override public void clearPressed() { clearCalls[0]++; pressed.clear(); }
    };

    final Window win = new NoopWindow(stub, 640, 480);

    final Method drawFrame = Window.class.getDeclaredMethod("drawFrame", PlatformManager.class);
    drawFrame.setAccessible(true);

    final int[] stepsThatSawPress = {0};
    final boolean[] isBetween = {true};
    win.events().onDraw(() -> {
      win.setKeepPressed(isBetween[0]);
      if(!isBetween[0]) {
        stub.pollEvents();
        if(pressed.contains("CONFIRM")) {
          stepsThatSawPress[0]++;
        }
      }
    });

    // Press arrives before an in-between frame: survives in-between frames, seen on next stepping frame, cleared afterwards
    pressed.add("CONFIRM");
    isBetween[0] = true;
    drawFrame.invoke(win, stub);
    drawFrame.invoke(win, stub);
    assertEquals(0, pollCalls[0], "in-between frames must not poll");
    assertEquals(0, clearCalls[0], "in-between frames must keep pressed");
    assertTrue(pressed.contains("CONFIRM"), "press must survive in-between frames");

    isBetween[0] = false;
    drawFrame.invoke(win, stub);
    assertEquals(1, pollCalls[0], "stepping frame polls once");
    assertEquals(1, clearCalls[0], "stepping frame clears pressed once");
    assertEquals(1, stepsThatSawPress[0], "press must be seen on the stepping frame");
    assertFalse(pressed.contains("CONFIRM"), "press must be cleared after stepping frame");

    // Subsequent stepping frame does NOT see the same press a second time
    drawFrame.invoke(win, stub);
    assertEquals(1, stepsThatSawPress[0], "press must never be seen twice");
  }

  @Test
  void renderEnginePollsAfterDropLateFramesAndBeforeRenderFrame() throws Exception {
    final String src = Files.readString(Path.of("src/main/java/legend/core/renderer/RenderEngine.java"));
    final int drop = src.indexOf("this.dropLateFrames();");
    final int poll = src.indexOf("PLATFORM.pollEvents();");
    final int render = src.indexOf("this.renderFrame();", poll);
    assertTrue(drop > 0 && poll > drop && render > poll,
      "PLATFORM.pollEvents() must run after dropLateFrames() and before renderFrame()");
  }
}
