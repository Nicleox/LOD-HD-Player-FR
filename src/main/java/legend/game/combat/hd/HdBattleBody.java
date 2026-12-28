package legend.game.combat.hd;

import legend.core.gpu.Rect4i;
import legend.game.combat.bent.BattleEntity27c;
import legend.game.types.Model124;

/** One HD replacement body for a native battle model (Claude, 2026-11-23). */
interface HdBattleBody {
  /** Bodies that can draw an animated effect directly without blending it with the party pose. */
  interface SceneBody extends HdBattleBody {
    void queueScene(Model124 model, int flags, org.joml.Vector3i tint);

    /** Native part bits to keep drawing after the latest {@link #queueScene} call. */
    default long retainedSceneMask(final long savedVisibility) {
      return this.retainedNativeMask(savedVisibility);
    }
  }

  static void sceneColour(final legend.core.renderer.QueuedModelStandard draw, final int flags, final org.joml.Vector3i tint, final boolean glow) {
    if((flags & 0x40) == 0) draw.colour(tint.x / 128f, tint.y / 128f, tint.z / 128f);
    if((flags & 0x4000_0000) != 0 && !glow) draw.translucency(legend.core.renderer.Translucency.of(flags >>> 28 & 3));
  }

  /** The native model in the scene must be the exact part set the payload was fitted to. */
  boolean matches(Model124 model) throws Exception;

  /** Native part bits of the weapon this body replaces with an HD prop (Dart sword, Shana bow limbs and grip). */
  long propMask();

  /** True when an HD prop is loaded; without one the native weapon parts stay drawn while the native weapon is visible. */
  boolean hasProp();

  /** True if this body can stand in while the native scripts hide {@code invisibleMask}: by default only weapon parts may be hidden. */
  default boolean supportsPartVisibility(final long invisibleMask) {
    return (invisibleMask & ~this.propMask()) == 0;
  }

  /** Native part bits to keep drawing next to the HD body, given the parts the scripts had hidden: a weapon this body has no HD prop for. */
  default long retainedNativeMask(final long savedVisibility) {
    return this.hasProp() ? 0L : this.propMask() & ~savedVisibility;
  }

  /** Configures temporary render offsets for native props carried by HD hands. */
  default void prepareNativeParts(final BattleEntity27c owner) { }

  default void clearNativeParts(final BattleEntity27c owner) { }

  /** Skins and queues the HD body, and the prop when {@code propVisible} (the native weapon was visible this frame), from the native part transforms of this frame. */
  void queue(Model124 model, boolean useScissor, Rect4i scissor, boolean propVisible);

  /** True if this body may stand in for cloned {@code ModelEffect13c} scripts when the source enemy is hidden. */
  default boolean supportsClonedDraw() {
    return false;
  }

  /** Smooth battles trial: true if this body blends its own pose between ticks (and then registers a blender each tick). Otherwise it steps as a whole at the tick rate, weapon included. */
  default boolean blendsPose() {
    return false;
  }

  void delete();
}
