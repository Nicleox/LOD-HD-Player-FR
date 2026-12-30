package legend.game.fmv;

import org.bytedeco.ffmpeg.global.avcodec;
import org.bytedeco.ffmpeg.global.avutil;
import org.bytedeco.javacv.FFmpegFrameRecorder;
import org.bytedeco.javacv.Frame;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FrenchImprovedVideoTest {
  private static final int WIDTH = 64;
  private static final int HEIGHT = 48;

  @TempDir
  private Path directory;

  /** Every frame has one colour, and gets redder */
  private void record(final String name, final int frames) throws IOException {
    try(final FFmpegFrameRecorder recorder = new FFmpegFrameRecorder(this.directory.resolve(name).toFile(), WIDTH, HEIGHT)) {
      recorder.setVideoCodec(avcodec.AV_CODEC_ID_MPEG4);
      recorder.setPixelFormat(avutil.AV_PIX_FMT_YUV420P);
      recorder.setFrameRate(12.5);
      recorder.setVideoQuality(1);
      recorder.start();

      for(int i = 0; i < frames; i++) {
        final Frame frame = new Frame(WIDTH, HEIGHT, Frame.DEPTH_UBYTE, 3);
        final ByteBuffer pixels = (ByteBuffer)frame.image[0];
        for(int y = 0; y < HEIGHT; y++) {
          for(int x = 0; x < WIDTH; x++) {
            pixels.put(y * frame.imageStride + x * 3, (byte)100);
            pixels.put(y * frame.imageStride + x * 3 + 1, (byte)60);
            pixels.put(y * frame.imageStride + x * 3 + 2, (byte)red(i));
          }
        }
        recorder.record(frame, avutil.AV_PIX_FMT_BGR24);
      }
    }
  }

  private static int red(final int frame) {
    return 40 + frame * 20;
  }

  @Test
  void hasEveryFrameInOrder() throws IOException {
    this.record("OPENH.mp4", 8);

    try(final ImprovedVideo video = ImprovedVideo.open(this.directory, "STR/OPENH.IKI", 8)) {
      assertNotNull(video);
      assertEquals(WIDTH, video.width());
      assertEquals(HEIGHT, video.height());

      for(int i = 0; i < 8; i++) {
        final ByteBuffer pixels = video.next();
        assertNotNull(pixels, "frame " + i);
        assertEquals(WIDTH * HEIGHT * 4, pixels.remaining());
        final int middle = (HEIGHT / 2 * WIDTH + WIDTH / 2) * 4;
        assertEquals(red(i), pixels.get(middle) & 0xff, 6, "red " + i);
        assertEquals(60, pixels.get(middle + 1) & 0xff, 6, "green " + i);
        assertEquals(100, pixels.get(middle + 2) & 0xff, 6, "blue " + i);
      }

      assertNull(video.next());
    }
  }

  @Test
  void videosWithoutAnImprovedVersionAreNotReplaced() {
    assertNull(ImprovedVideo.open(this.directory, "STR/OPENH.IKI", 8));
    assertNull(ImprovedVideo.open(this.directory.resolve("missing"), "STR/OPENH.IKI", 8));
  }

  @Test
  void aVersionWithThePicturesFromBeforeTheMixingIsUsedOnlyWhereTheyWereMixed() throws IOException {
    this.record("OPENH.mp4", 48);

    try(final ImprovedVideo video = ImprovedVideo.open(this.directory, "STR/OPENH.IKI", 40, 48)) {
      assertNotNull(video);
      assertTrue(video.isUnmixed());
    }

    try(final ImprovedVideo video = ImprovedVideo.open(this.directory, "STR/OPENH.IKI", 48, 57)) {
      assertNotNull(video);
      assertFalse(video.isUnmixed());
    }

    assertNull(ImprovedVideo.open(this.directory, "STR/OPENH.IKI", 40, 0));
  }

  @Test
  void aVersionOfAnotherLengthIsNotUsed() throws IOException {
    this.record("OPENH.mp4", 8);
    assertNull(ImprovedVideo.open(this.directory, "STR/OPENH.IKI", 30));
  }

  @Test
  void aDamagedVersionIsNotUsed() throws IOException {
    Files.write(this.directory.resolve("OPENH.mp4"), new byte[5000]);
    assertNull(ImprovedVideo.open(this.directory, "STR/OPENH.IKI", 8));
  }

  @Test
  void theyCanBeTurnedOff() throws IOException {
    this.record("OPENH.mp4", 8);
    System.setProperty("lod.videos", "false");

    try {
      assertNull(ImprovedVideo.open(this.directory, "STR/OPENH.IKI", 8));
      System.setProperty("lod.videos", "true");
      try(final ImprovedVideo video = ImprovedVideo.open(this.directory, "STR/OPENH.IKI", 8)) {
        assertNotNull(video);
      }
    } finally {
      System.clearProperty("lod.videos");
    }
  }
}
