package legend.game.fmv;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.bytedeco.ffmpeg.global.avutil;
import org.bytedeco.javacv.FFmpegFrameGrabber;
import org.bytedeco.javacv.Frame;

import javax.annotation.Nullable;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * A larger version of a video's pictures. Only the pictures come from here, one for each of the original ones, or 6 for 5 if they're the ones from before
 * the disc's were mixed (see {@link FmvTiming#unmixedPictures}). The sound, the frame rate and
 * the shape of the picture are still those of the disc's video, which is also what is shown if anything is wrong with this one.
 * Works with any discs, and does nothing if there's no "videos" directory.
 */
final class ImprovedVideo implements AutoCloseable {
  private static final Logger LOGGER = LogManager.getFormatterLogger(ImprovedVideo.class);

  /** In the directory that has the saves. Has files like OPENH.mp4 for STR/OPENH.IKI. */
  static final Path DIRECTORY = Path.of("videos");
  /** The number of frames of both videos is worked out from their lengths */
  private static final int TOLERANCE = 3;

  private final FFmpegFrameGrabber grabber;
  private final boolean unmixed;
  private boolean ended;

  private ImprovedVideo(final FFmpegFrameGrabber grabber, final boolean unmixed) {
    this.grabber = grabber;
    this.unmixed = unmixed;
  }

  /** @return null if there isn't one that fits, or with -Dlod.videos=false */
  @Nullable
  static ImprovedVideo open(final Path directory, final String file, final int frames) {
    return open(directory, file, frames, 0);
  }

  /** @param unmixedFrames how many pictures there were before they were mixed, or 0 */
  @Nullable
  static ImprovedVideo open(final Path directory, final String file, final int frames, final int unmixedFrames) {
    if("false".equals(System.getProperty("lod.videos"))) {
      return null;
    }

    final String name = file.substring(file.lastIndexOf('/') + 1, file.lastIndexOf('.')) + ".mp4";
    final Path path = directory.resolve(name);

    if(!Files.isRegularFile(path)) {
      return null;
    }

    final FFmpegFrameGrabber grabber = new FFmpegFrameGrabber(path.toFile());

    try {
      grabber.setPixelFormat(avutil.AV_PIX_FMT_RGBA);
      grabber.start();

      final int found = grabber.getLengthInVideoFrames();
      final boolean unmixed = unmixedFrames != 0 && Math.abs(found - unmixedFrames) < Math.abs(found - frames);
      if(Math.abs(found - (unmixed ? unmixedFrames : frames)) <= TOLERANCE) {
        LOGGER.info("Showing %s, %dx%d", path, grabber.getImageWidth(), grabber.getImageHeight());
        return new ImprovedVideo(grabber, unmixed);
      }

      LOGGER.warn("%s has %d frames instead of %d, showing the original", path, found, frames);
    } catch(final FFmpegFrameGrabber.Exception e) {
      LOGGER.warn("Can't read " + path + ", showing the original", e);
    }

    release(grabber);
    return null;
  }

  boolean isUnmixed() {
    return this.unmixed;
  }

  boolean hasEnded() {
    return this.ended;
  }

  int width() {
    return this.grabber.getImageWidth();
  }

  int height() {
    return this.grabber.getImageHeight();
  }

  /** @return the next picture as RGBA, only valid until the next call. Null once there aren't any more. */
  @Nullable
  ByteBuffer next() {
    if(this.ended) {
      return null;
    }

    try {
      final Frame frame = this.grabber.grabImage();

      if(frame != null && frame.imageStride == this.width() * 4) {
        return ((ByteBuffer)frame.image[0]).position(0).limit(this.width() * this.height() * 4);
      }
    } catch(final FFmpegFrameGrabber.Exception e) {
      LOGGER.warn("Can't read the rest of the improved video", e);
    }

    this.ended = true;
    return null;
  }

  @Override
  public void close() {
    release(this.grabber);
  }

  private static void release(final FFmpegFrameGrabber grabber) {
    try {
      grabber.close();
    } catch(final org.bytedeco.javacv.FrameGrabber.Exception e) {
      LOGGER.warn("Failed to clean up ffmpeg", e);
    }
  }
}
