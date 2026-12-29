package legend.game.combat.hd;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class Phase2CEffectsTest {
  @Test
  void phase2CProceduralModesStayOffInOriginalAndSmooth() {
    for(final int mode : new int[] {HdEffects.PROC_LENS_FLARE, HdEffects.PROC_ELECTRIC_BOLT}) {
      assertEquals(0, HdEffects.resolveSpriteMode(HdEffects.Mode.ORIGINAL, mode, 0));
      assertEquals(0, HdEffects.resolveSpriteMode(HdEffects.Mode.SMOOTH, mode, 0));
      assertEquals(mode, HdEffects.resolveSpriteMode(HdEffects.Mode.MATH, mode, 0));
      final int finalStep = HdEffects.FOUR_WAY ? 3 : 2;
      for(int step = 0; step <= finalStep; step++) {
        assertEquals(step == finalStep ? mode : 0, HdEffects.resolveSpriteMode(HdEffects.Mode.COMPARE, mode, step));
      }
    }
  }

  @Test
  void phase2CShadersAndEffectHooksAreWiredCleanly() throws IOException {
    final String stdShader = Files.readString(Path.of("gfx/shaders/standard.fsh"));
    assertTrue(stdShader.contains("if(mode == -4)"));
    assertTrue(stdShader.contains("if(mode == -5)"));
    assertTrue(stdShader.contains("applyProceduralTint(procMode, vertUv, outColour.rgb, procMask)"));

    final String elec = Files.readString(Path.of("src/main/java/legend/game/combat/effects/ElectricityEffect38.java"));
    assertTrue(elec.contains("HdEffects.PROC_ELECTRIC_BOLT"));
    assertTrue(elec.contains("this.type0CapsuleBuffer.delete()"));
    assertTrue(elec.contains("this.type1CapsuleBuffer.delete()"));

    final String seffe = Files.readString(Path.of("src/main/java/legend/game/combat/SEffe.java"));
    assertTrue(seffe.contains("HdEffects.PROC_ELECTRIC_BOLT"));

    final String lens = Files.readString(Path.of("src/main/java/legend/game/combat/effects/LensFlareEffect50.java"));
    assertTrue(lens.contains("HdEffects.PROC_LENS_FLARE"));
    assertTrue(lens.contains("this.flareBuffer.delete()"));

    final String trail = Files.readString(Path.of("src/main/java/legend/game/combat/effects/SpriteWithTrailEffect30.java"));
    assertTrue(trail.contains("catmullRom("));
    assertTrue(trail.contains("HdEffects.proceduralPass()"));

    final String meteor = Files.readString(Path.of("src/main/java/legend/game/combat/effects/StarChildrenMeteorEffect10.java"));
    assertTrue(meteor.contains("HdEffects.normalizeSpriteRect"));
    assertTrue(meteor.contains("HdEffects.resolveSpriteShape"));

    final String impact = Files.readString(Path.of("src/main/java/legend/game/combat/effects/StarChildrenImpactEffect20.java"));
    assertTrue(impact.contains("HdEffects.applyTmdEffect"));

    final String lmb = Files.readString(Path.of("src/main/java/legend/game/combat/effects/LmbAnimationEffect5c.java"));
    assertTrue(lmb.contains("HdEffects.normalizeSpriteRect"));
    assertTrue(lmb.contains("spriteHints.clear()"));

    final String feathers = Files.readString(Path.of("src/main/java/legend/game/combat/effects/WsDragoonTransformationFeathersEffect14.java"));
    assertTrue(feathers.contains("this.cachedSprite.delete()"));

    final String moon = Files.readString(Path.of("src/main/java/legend/game/combat/effects/MoonlightStarsEffect18.java"));
    assertTrue(moon.contains("this.cachedSprite.delete()"));

    final String guard = Files.readString(Path.of("src/main/java/legend/game/combat/effects/GuardEffect06.java"));
    assertTrue(guard.contains("HdEffects.PROC_CAPSULE_STREAK"));
    assertTrue(guard.contains("HdEffects.PROC_RAY_SOFT"));
    assertTrue(guard.contains("this.shieldBuffer.delete()"));
    assertTrue(guard.contains("this.capsuleLine.delete()"));

    final String rain = Files.readString(Path.of("src/main/java/legend/game/combat/effects/RainEffect08.java"));
    assertTrue(rain.contains("HdEffects.PROC_CAPSULE_STREAK"));
    assertTrue(rain.contains("this.capsuleObj.delete()"));
  }
}
