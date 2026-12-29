package legend.game.fmv;

import legend.game.unpacker.FileData;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

/**
 * Writes the pictures of a video as the game decodes them, without loss, to make a larger version of it (see {@link ImprovedVideo}). The sound
 * isn't written, the game always plays the disc's.
 */
public final class VideoExport {
  private VideoExport() { }

  private static final int SECTOR_SIZE = 2352;
  private static final int VIDEO_BYTES_PER_SECTOR = 2016;
  private static final int SECTORS_PER_SECOND = 150;

  /** Takes a .IKI file and the file to write: every picture as RGBA, one after the other. The size is in a .json next to it, written last. */
  public static void main(final String[] args) throws IOException {
    if(args.length != 2) {
      System.err.println("VideoExport <file.IKI> <output>");
      System.exit(1);
    }

    final Path output = Path.of(args[1]);
    final Path description = output.resolveSibling(output.getFileName() + ".json");
    Files.deleteIfExists(description);
    final Result result = export(new FileData(Files.readAllBytes(Path.of(args[0]))), output);
    Files.writeString(description, "{\"width\":%d,\"height\":%d,\"frames\":%d,\"rate\":\"%s\"}\n".formatted(result.width, result.height, result.frames, result.rate));
  }

  static Result export(final FileData file, final Path output) throws IOException {
    final FmvTiming timing = FmvTiming.of(file, SECTORS_PER_SECOND);
    final int sectorCount = timing.sectorsPerFrame();
    final byte[] data = new byte[SECTOR_SIZE];
    final SectorHeader header = new SectorHeader(data);
    final VideoSector video = new VideoSector(data);
    final byte[] demuxedRaw = new byte[VIDEO_BYTES_PER_SECTOR * sectorCount];
    final FrameHeader frameHeader = new FrameHeader(demuxedRaw);
    int width = 0;
    int height = 0;
    int frames = 0;

    try(final OutputStream out = new BufferedOutputStream(Files.newOutputStream(output), 1 << 20)) {
      video:
      for(int sector = 0; (sector + sectorCount) * SECTOR_SIZE <= file.size(); ) {
        int demuxedSize = 0;
        Arrays.fill(demuxedRaw, (byte)0);

        for(int sectorIndex = 0, videoSectorIndex = 0; sectorIndex < sectorCount; sectorIndex++, sector++) {
          file.read(sector * SECTOR_SIZE, data, 0, SECTOR_SIZE);

          if(header.submode.isEof()) {
            break video;
          }

          if(header.submode.getType() == SectorHeader.TYPE.DATA) {
            if(sectorIndex == 0) {
              demuxedSize = video.getDemuxedSize();
            }

            video.readSector(demuxedRaw, videoSectorIndex++);
          }
        }

        final int[] pixels = Fmv.decodeFrame(demuxedRaw, demuxedSize, frameHeader);

        if(frames == 0) {
          width = frameHeader.getWidth();
          height = frameHeader.getHeight();
        } else if(width != frameHeader.getWidth() || height != frameHeader.getHeight()) {
          throw new IOException("Frame " + frames + " has another size");
        }

        final ByteBuffer bytes = ByteBuffer.allocate(pixels.length * 4).order(ByteOrder.LITTLE_ENDIAN);
        bytes.asIntBuffer().put(pixels);
        out.write(bytes.array());
        frames++;
      }
    }

    if(frames == 0) {
      throw new IOException("There are no pictures in this video");
    }

    return new Result(width, height, frames, timing.ticksPerFrame() == 1 ? String.valueOf(timing.ticksPerSecond()) : timing.ticksPerSecond() + "/" + timing.ticksPerFrame());
  }

  /** @param rate pictures per second, as ffmpeg takes it: 15 or 25/2 */
  record Result(int width, int height, int frames, String rate) { }
}
