package legend.game.submap;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The camera stops where a 4:3 screen would leave the background. A 16:9 screen shows 62 more units on each side: 492 in all, from -62 to 430. */
class FrenchWideScreenTest {
  private static final float LEFT = -62.0f;
  private static final float RIGHT = 430.0f;

  /** Where the background starts when nothing is corrected */
  private static float start(final int width, final float camera) {
    return 192 - width / 2 + camera;
  }

  private static float corrected(final int width, final float camera, final int limit) {
    final float start = start(width, camera);
    return start + WideScreen.shift(start, width, camera, -limit, limit, LEFT, RIGHT);
  }

  @Test
  void aBackgroundWiderThanTheScreenLeavesNoBlackBand() {
    // The forest where Rose watches Dart: the scripts take the camera from 60 to -75
    for(float camera = -75.0f; camera <= 64.0f; camera += 0.5f) {
      final float start = corrected(512, camera, 64);
      assertTrue(start <= LEFT && start + 512 >= RIGHT, "camera " + camera + " starts at " + start);
    }

    assertEquals(LEFT, corrected(512, 60.0f, 64));
    assertEquals(RIGHT - 512, corrected(512, -75.0f, 64));
  }

  @Test
  void nothingMovesWhileTheScreenIsFull() {
    assertEquals(0.0f, WideScreen.shift(start(512, -3.0f), 512, -3.0f, -64, 64, LEFT, RIGHT));
    assertEquals(0.0f, WideScreen.shift(start(1024, 200.0f), 1024, 200.0f, -320, 320, LEFT, RIGHT));
  }

  @Test
  void theBackgroundStaysStillWhileTheCameraGoesOnBehindTheEdge() {
    assertEquals(corrected(512, 40.0f, 64), corrected(512, 40.5f, 64));
  }

  @Test
  void aNarrowerBackgroundIsInTheMiddle() {
    final float start = corrected(384, 0.0f, 0);
    assertEquals(start - LEFT, RIGHT - (start + 384));
    // It all fits, so there is no reason to follow the camera
    assertEquals(corrected(448, -32.0f, 32), corrected(448, 32.0f, 32));
  }

  @Test
  void aCameraFarFromItsLimitsNeverCutsABackgroundThatFits() {
    // Scripts take the camera to -75 where it should stop at -64, and it's not an earthquake: a screen as wide as the background shows all of it
    final float start = start(512, -75.0f);
    assertEquals(-72.0f, start + WideScreen.shift(start, 512, -75.0f, -64, 64, -72.0f, 440.0f));
    // Two units of room on each side: it moves by two, not by eleven
    assertEquals(-74.0f, start + WideScreen.shift(start, 512, -75.0f, -64, 64, -74.0f, 442.0f));
  }

  @Test
  void everythingDrawnInAPlaceMovesTogether() throws IOException {
    // The chapter titles and "The End" cover the screen: they stay in the middle
    final Set<String> still = Set.of("WideScreen.java", "ChapterTitleCard.java", "TheEndEffectDatab0.java");
    final List<String> forgotten = new ArrayList<>();
    try(final Stream<Path> files = Stream.concat(Files.walk(Path.of("src/main/java/legend/game/submap")), Files.walk(Path.of("src/main/java/legend/game/npc")))) {
      for(final Path file : Stream.concat(files, Stream.of(Path.of("src/main/java/legend/game/combat/trellis/HdRenderContext.java"))).filter(Files::isRegularFile).toList()) {
        if(!still.contains(file.getFileName().toString()) && Files.readString(file).contains("GPU.getOffsetX()")) {
          forgotten.add(file.toString());
        }
      }
    }
    assertEquals(List.of(), forgotten, "use WideScreen.offsetX(), or a character would be next to its shadow");
  }

  @Test
  void anEarthquakeStillShakesANarrowBackground() {
    assertEquals(corrected(384, 0.0f, 0) + 4.0f, corrected(384, 4.0f, 0));
  }
}
