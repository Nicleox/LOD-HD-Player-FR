package legend.game.fmv;

import legend.game.unpacker.FileData;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Made-up videos: only the parts of the sector headers that matter */
class FrenchFmvTimingTest {
  private static final int SECTOR_SIZE = 2352;

  /** Every eighth sector is audio. The others have the frame, in numbered parts, and then nothing if it doesn't need all of them. */
  static FileData video(final int sectorsPerFrame, final int frames, final int parts) {
    final byte[] data = new byte[SECTOR_SIZE * sectorsPerFrame * frames];
    for(int sector = 0, chunk = 0; sector < sectorsPerFrame * frames; sector++) {
      final int offset = sector * SECTOR_SIZE;
      if(sector % sectorsPerFrame == 0) {
        chunk = 0;
      }

      if(sector % 8 == 7) {
        data[offset + 18] = 0x64;
      } else {
        data[offset + 18] = 0x48;
        if(chunk < parts) {
          data[offset + 24] = 0x60;
          data[offset + 25] = 0x01;
          data[offset + 28] = (byte)chunk++;
        }
      }
    }
    return new FileData(data);
  }

  @ParameterizedTest
  @CsvSource({"10,8,15,1", "12,10,25,2", "12,2,25,2", "20,17,15,2"})
  void readsTheFrameRateFromTheVideo(final int sectorsPerFrame, final int parts, final int ticksPerSecond, final int ticksPerFrame) {
    assertEquals(new FmvTiming(sectorsPerFrame, ticksPerSecond, ticksPerFrame), FmvTiming.of(video(sectorsPerFrame, 3, parts), 150));
  }

  @Test
  void theGameUsesTheFrameRateOfTheVideo() {
    assertEquals(new FmvTiming(12, 25, 2), FmvTiming.forGame(video(12, 3, 10), 150));
  }

  /** 15 pictures per second don't fit 25 ticks evenly, so there are twice as many ticks */
  @Test
  void picturesFromBeforeTheMixingAreShownThreeOrFourTimes() {
    final FmvTiming timing = new FmvTiming(12, 25, 2).unmixed();
    assertEquals(new FmvTiming(12, 50, 4), timing);

    int pictures = 0;
    int last = 0;
    for(int tick = 0; tick < 50 * 60; tick++) {
      if(timing.isPictureDue(tick)) {
        assertTrue(tick == 0 || tick - last == 3 || tick - last == 4, "tick " + tick);
        last = tick;
        pictures++;
      }
    }

    assertEquals(15 * 60, pictures);
  }

  @Test
  void onlyVideosWithTwelveAndAHalfFramesPerSecondWereMixed() {
    assertEquals(1382, new FmvTiming(12, 25, 2).unmixedPictures(1152));
    assertEquals(0, new FmvTiming(10, 15, 1).unmixedPictures(303));
    assertEquals(0, new FmvTiming(20, 15, 2).unmixedPictures(100));
  }

  @Test
  void aVideoWithOneFrameKeepsTheUsualRate() {
    assertEquals(new FmvTiming(10, 15, 1), FmvTiming.of(video(8, 1, 7), 150));
  }

  @Test
  void singleSpeedVideosKeepTheUsualRate() {
    assertEquals(new FmvTiming(5, 15, 1), FmvTiming.of(video(5, 4, 4), 75));
  }
}
