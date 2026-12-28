package legend.game.combat.hd;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import legend.core.renderer.QueuedModelSkinnedPbr;
import legend.core.renderer.QueuedModelStandard;
import legend.core.renderer.Translucency;
import legend.game.hdactor.HdActorGlb;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.BufferUtils;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class GenericHdBattleBodyTest {
  /** Records every change that {@code blend} may make to a queued surface */
  private static final class Recorded extends QueuedModelSkinnedPbr {
    private final List<String> calls = new ArrayList<>();

    Recorded() {
      super(null, null, null, BufferUtils.createFloatBuffer(32));
    }

    @Override public QueuedModelStandard translucency(final Translucency translucency) {
      this.calls.add("translucency " + translucency);
      return super.translucency(translucency);
    }

    @Override public QueuedModelStandard useTextureAlpha() {
      this.calls.add("useTextureAlpha");
      return super.useTextureAlpha();
    }

    @Override public QueuedModelStandard lightColour(final Matrix3f colour) {
      this.calls.add("lightColour " + colour.equals(new Matrix3f().zero()));
      return super.lightColour(colour);
    }

    @Override public QueuedModelStandard backgroundColour(final Vector3f colour) {
      this.calls.add("backgroundColour " + colour.equals(new Vector3f()));
      return super.backgroundColour(colour);
    }
  }

  private static HdActorGlb.Material material(final String name) {
    return new HdActorGlb.Material(new byte[0], new float[] {1, 1, 1, 1}, null, 1, null, 0, 1, null, new float[3], HdActorGlb.AlphaMode.OPAQUE, 0.5f, false, name);
  }

  @Test void onlyNamedBodyMaterialsGlow() {
    final var list = List.of("membrane");
    assertTrue(GenericHdBattleBody.glows(list, material("membrane"), false));
    assertFalse(GenericHdBattleBody.glows(list, material("membrane"), true));
    assertFalse(GenericHdBattleBody.glows(list, material("rib"), false));
    assertFalse(GenericHdBattleBody.glows(list, material("Membrane"), false));
    assertFalse(GenericHdBattleBody.glows(list, material(null), false));
    assertFalse(GenericHdBattleBody.glows(List.of(), material("membrane"), false));
  }

  @Test void glowIsAdditiveAndAnythingElseIsLeftAsQueued() {
    final var solid = new Recorded();
    GenericHdBattleBody.blend(solid, false);
    assertEquals(List.of(), solid.calls);

    final var glow = new Recorded();
    GenericHdBattleBody.blend(glow, true);
    assertEquals(List.of("translucency B_PLUS_F", "useTextureAlpha", "lightColour true", "backgroundColour true"), glow.calls);
    assertTrue(glow.shouldRender(Translucency.B_PLUS_F));
    assertTrue(glow.shouldRender(Translucency.B_PLUS_F, 0));
    assertFalse(glow.shouldRender(null));
    assertFalse(glow.shouldRender(null, 0));
    assertFalse(glow.shouldRender(Translucency.HALF_B_PLUS_HALF_F));
  }

  @Test void glowIsRefusedWithoutTheSurfaceShader() {
    assertThrows(IllegalStateException.class, () -> GenericHdBattleBody.requireGlowShader(List.of("membrane"), false));
    GenericHdBattleBody.requireGlowShader(List.of("membrane"), true);
    GenericHdBattleBody.requireGlowShader(List.of(), false);
    GenericHdBattleBody.requireGlowShader(List.of(), true);
  }

  @Test void allBitsRequiredIncludingBit63() {
    final long mask = Long.MIN_VALUE | 4L;
    assertTrue(GenericHdBattleBody.visible(-1, 0));
    assertTrue(GenericHdBattleBody.visible(4, mask));
    assertTrue(GenericHdBattleBody.visible(Long.MIN_VALUE, mask));
    assertFalse(GenericHdBattleBody.visible(mask, mask));
  }

  @Test void constructionFailureReleasesEachAcquiredHandleOnce() {
    for(int failure = 0; failure < 6; failure++) {
      final int step = failure;
      final var live = new AtomicInteger();
      final var scope = new ConstructionScope();
      assertThrows(IllegalStateException.class, () -> GenericHdBattleBody.construct(scope, () -> {
        for(int i = 0; i < 6; i++) {
          if(i == step) throw new IllegalStateException();
          scope.add(live.incrementAndGet(), handle -> live.decrementAndGet());
        }
      }));
      assertEquals(0, live.get());
      scope.rollback();
      assertEquals(0, live.get());
    }
  }

  @Test void mirroredAndSingularPropTransformsThrowAndRollbackCleanly() {
    final var live = new AtomicInteger();
    final var scope = new ConstructionScope();
    final var mirrored = new Matrix4f().scaling(-1f, 1f, 1f);
    assertThrows(IllegalArgumentException.class, () -> GenericHdBattleBody.construct(scope, () -> {
      scope.add(live.incrementAndGet(), handle -> live.decrementAndGet());
      scope.add(live.incrementAndGet(), handle -> live.decrementAndGet());
      GenericHdBattleBody.validatePropTransform(mirrored);
    }));
    assertEquals(0, live.get());
    assertThrows(IllegalArgumentException.class, () -> GenericHdBattleBody.validatePropTransform(new Matrix4f().scaling(-1f, -1f, -1f)));
    assertThrows(IllegalArgumentException.class, () -> GenericHdBattleBody.validatePropTransform(new Matrix4f().scaling(1f, 0f, 1f)));
    assertTrue(GenericHdBattleBody.validatePropTransform(new Matrix4f().scaling(2f, 2f, 2f)).isFinite());
    assertTrue(GenericHdBattleBody.validatePropTransform(new Matrix4f().scaling(-1f, -1f, 1f)).isFinite());
  }
}
