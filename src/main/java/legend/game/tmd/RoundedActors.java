package legend.game.tmd;

/** Which heroes, villagers and monsters get a rounder shape while they are loaded, see {@link TmdSmoother}: all of them, when the player asks for it. */
public final class RoundedActors {
  private static final boolean ALL = Boolean.getBoolean("lod.smooth");

  private RoundedActors() { }

  static boolean wanted() {
    return ALL;
  }
}
