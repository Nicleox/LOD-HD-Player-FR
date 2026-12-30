package legend.game.fmv;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** Runs without -Dlod.discs, where videos play like in Severed Chains: 15 frames per second, whatever the file looks like */
class OtherDiscsFmvTest {
  @ParameterizedTest
  @ValueSource(ints = {8, 10, 12, 20})
  void theFrameRateIsFixed(final int sectorsPerFrame) {
    assertEquals(new FmvTiming(10, 15, 1), FmvTiming.forGame(FrenchFmvTimingTest.video(sectorsPerFrame, 3, 6), 150));
    assertEquals(new FmvTiming(5, 15, 1), FmvTiming.forGame(FrenchFmvTimingTest.video(sectorsPerFrame, 3, 6), 75));
  }

  @Test
  void withoutAVideosFolderTheOriginalIsShown(@TempDir final Path directory) {
    assertNull(ImprovedVideo.open(directory.resolve("videos"), "STR/OPENH.IKI", 100));
  }
}
