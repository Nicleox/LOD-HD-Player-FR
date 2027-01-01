package legend.game.tmd;

import legend.game.submap.feyrbrand.FeyrbrandSkin;

import javax.annotation.Nullable;
import java.util.Set;

/**
 * Which heroes, villagers and monsters get a rounder shape while they are loaded, see {@link TmdSmoother}. The player can ask for all of
 * them. Some are always rounded in HD, because their own shape and paint are better than the HD model that was made for them.
 */
public final class RoundedActors {
  private static final boolean ALL = Boolean.getBoolean("lod.smooth");

  /**
   * The green dragon that chases Dart through the first forest. Its HD model was a draft that its author never accepted: almost one shade of
   * yellow, short legs, no readable head, and only in two of the three maps where the dragon appears.
   */
  private static final Set<String> IN_HD = Set.of(FeyrbrandSkin.NATIVE_SHA);

  private RoundedActors() { }

  /** Whether HD always rounds the original of this model, so that no other HD version of it has to be drawn */
  public static boolean replaces(@Nullable final String modelSha) {
    return modelSha != null && IN_HD.contains(modelSha);
  }

  static boolean wanted(@Nullable final String modelSha) {
    return ALL || HdRigidParts.active() && replaces(modelSha);
  }
}
