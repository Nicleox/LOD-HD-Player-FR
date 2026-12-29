package legend.game.submap;

import legend.core.gpu.Rect4i;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Runs with -Dlod.discs=french. Some places have a foreground that is wider than their background, which only a widescreen window shows. */
class FrenchSubmapEdgesTest {
  private static void assertArea(final int x, final int y, final int w, final int h, final Rect4i area) {
    assertEquals(x + "," + y + " " + w + "x" + h, area.x + "," + area.y + " " + area.w + "x" + area.h);
  }

  @Test
  void aWiderForegroundStopsWhereTheBackgroundStops() {
    // Like the hill above Seles: two pieces of background, then grass that goes 128 pixels further
    assertArea(-10, 0, 384, 356, RetailSubmap.drawnArea(new Rect4i[] {new Rect4i(-10, 0, 256, 256), new Rect4i(246, 0, 128, 256), new Rect4i(246, 100, 256, 256)}, 2));
    assertArea(0, 0, 384, 256, RetailSubmap.drawnArea(new Rect4i[] {new Rect4i(0, 0, 384, 256), new Rect4i(-40, 0, 100, 100)}, 1));
  }

  @Test
  void aPlaceWithoutOverhangKeepsItsSize() {
    assertArea(0, 0, 640, 256, RetailSubmap.drawnArea(new Rect4i[] {new Rect4i(0, 0, 640, 256), new Rect4i(20, 30, 50, 60)}, 1));
  }

  @Test
  void missingPicturesAreIgnored() {
    assertArea(5, 0, 384, 256, RetailSubmap.drawnArea(new Rect4i[] {null, new Rect4i(5, 0, 384, 256), null}, 2));
    assertArea(20, 30, 50, 60, RetailSubmap.drawnArea(new Rect4i[] {null, new Rect4i(20, 30, 50, 60)}, 1));
  }
}
