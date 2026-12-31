package legend.game.submap;

import legend.core.renderer.SubmapWidescreenMode;
import legend.game.unpacker.FrenchDiscs;

import static legend.core.GameEngine.CONFIG;
import static legend.core.GameEngine.GPU;
import static legend.core.GameEngine.RENDERER;
import static legend.game.modding.coremod.CoreMod.LEGACY_WIDESCREEN_MODE_CONFIG;

/**
 * Places were framed for a 4:3 screen: the camera stops where that screen would leave the background, and scripts move it as far. A wider screen shows more
 * on each side, so it had a black band on one side while there was still background to show on the other. Everything drawn in the place is moved together,
 * after the game has worked out its own positions: scripts and collisions keep the original camera.
 */
public final class WideScreen {
  private static float shift;

  private WideScreen() { }

  /** Where the middle of the original screen is drawn. Outside of a place, nothing is moved. */
  public static float offsetX() {
    return GPU.getOffsetX() + shift;
  }

  static float shift() {
    return shift;
  }

  static void reset() {
    shift = 0.0f;
  }

  /**
   * Once per frame, before anything is drawn.
   *
   * @param start where the background starts, from the middle of the original screen
   */
  static void update(final float start, final float width, final float camera, final float minCamera, final float maxCamera) {
    if(!FrenchDiscs.enabled() || CONFIG.getConfig(LEGACY_WIDESCREEN_MODE_CONFIG.get()) != SubmapWidescreenMode.EXPANDED || RENDERER.getWidescreenOrthoOffsetX() <= 0.0f) {
      shift = 0.0f;
      return;
    }

    final float side = RENDERER.getWidescreenOrthoOffsetX();
    shift = shift(GPU.getOffsetX() + start, width, camera, minCamera, maxCamera, -side, RENDERER.getNativeWidth() + side);
  }

  /**
   * @param start where the background starts on the screen, camera included
   * @param minCamera the original limits of the camera
   * @return how far to move everything to fill the screen, or to put a background that is too small in the middle
   */
  static float shift(final float start, final float width, final float camera, final float minCamera, final float maxCamera, final float screenLeft, final float screenRight) {
    if(width <= screenRight - screenLeft) {
      // What goes past the limits may be an earthquake: keep it, as long as the whole background is on the screen
      final float room = (screenRight - screenLeft - width) / 2.0f;
      final float past = camera - Math.clamp(camera, Math.min(minCamera, maxCamera), Math.max(minCamera, maxCamera));
      return screenLeft + room + Math.clamp(past, -room, room) - start;
    }

    if(start > screenLeft) {
      return screenLeft - start;
    }

    return Math.max(0.0f, screenRight - start - width);
  }
}
