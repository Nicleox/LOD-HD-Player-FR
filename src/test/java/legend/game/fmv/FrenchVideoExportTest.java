package legend.game.fmv;

import legend.game.unpacker.FileData;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Made-up videos: every frame is a flat grey, lighter than the one before */
class FrenchVideoExportTest {
  private static final int SECTOR_SIZE = 2352;
  private static final int WIDTH = 32;
  private static final int HEIGHT = 16;

  @TempDir
  private Path directory;

  private static byte[] frame(final int brightness) {
    final int blocks = WIDTH / 16 * (HEIGHT / 16) * 6;
    final byte[] codes = new byte[blocks * 2];
    for(int block = 0; block < blocks; block++) {
      // The first two of every six are the colours, which stay neutral
      final int code = 1 << 10 | (block % 6 < 2 ? 0 : brightness & 0x3ff);
      codes[block] = (byte)(code >> 8);
      codes[block + blocks] = (byte)code;
    }

    final ByteBuffer out = ByteBuffer.allocate(2016).order(ByteOrder.LITTLE_ENDIAN);
    out.putShort(4, (short)WIDTH).putShort(6, (short)HEIGHT).position(10);
    // A flag byte before every eight codes that aren't compressed
    for(int i = 0; i < codes.length; i++) {
      if(i % 8 == 0) {
        out.put((byte)0);
      }
      out.put(codes[i]);
    }
    if((out.position() & 1) != 0) {
      out.put((byte)0);
    }
    out.putShort(8, (short)(out.position() - 10));
    // Nothing but ends of blocks
    for(int i = 0; i < 4; i++) {
      out.putShort((short)0b1010101010101010);
    }
    return out.array();
  }

  private static byte[] video(final int sectorsPerFrame, final int frames) {
    final byte[] data = new byte[SECTOR_SIZE * sectorsPerFrame * frames];
    for(int sector = 0; sector < sectorsPerFrame * frames; sector++) {
      final ByteBuffer out = ByteBuffer.wrap(data, sector * SECTOR_SIZE, SECTOR_SIZE).slice().order(ByteOrder.LITTLE_ENDIAN);
      out.put(18, (byte)(sector % 8 == 7 ? 0x64 : 0x48));
      if(sector % sectorsPerFrame == 0) {
        out.put(18, (byte)0x48).putShort(24, (short)0x160).putInt(36, 2016).put(56, frame(sector / sectorsPerFrame * 40));
      }
    }
    return data;
  }

  @Test
  void writesEveryPictureAndItsSize() throws IOException {
    final Path input = this.directory.resolve("l'été.IKI");
    final Path output = this.directory.resolve("images é.rgba");
    Files.write(input, video(12, 3));

    VideoExport.main(new String[] {input.toString(), output.toString()});

    assertEquals("{\"width\":32,\"height\":16,\"frames\":3,\"rate\":\"25/2\"}\n", Files.readString(this.directory.resolve("images é.rgba.json")));
    final byte[] pixels = Files.readAllBytes(output);
    assertEquals(WIDTH * HEIGHT * 4 * 3, pixels.length);
    for(int frame = 0; frame < 3; frame++) {
      for(int pixel = 0; pixel < WIDTH * HEIGHT; pixel++) {
        final int offset = (frame * WIDTH * HEIGHT + pixel) * 4;
        for(int channel = 0; channel < 3; channel++) {
          assertEquals(128 + frame * 10, pixels[offset + channel] & 0xff, 1, "frame " + frame + " pixel " + pixel);
        }
        assertEquals(0xff, pixels[offset + 3] & 0xff);
      }
    }
  }

  @Test
  void videosAtTheUsualRateKeepIt() throws IOException {
    assertEquals(new VideoExport.Result(WIDTH, HEIGHT, 2, "15"), VideoExport.export(new FileData(video(10, 2)), this.directory.resolve("a")));
  }

  @Test
  void stopsAtTheEndMarkAndIgnoresAnIncompleteFrame() throws IOException {
    final byte[] data = video(10, 4);
    data[35 * SECTOR_SIZE + 18] |= (byte)0x80;
    assertEquals(3, VideoExport.export(new FileData(data), this.directory.resolve("a")).frames());
    assertEquals(3, VideoExport.export(new FileData(java.util.Arrays.copyOf(video(10, 4), 39 * SECTOR_SIZE)), this.directory.resolve("b")).frames());
  }

  @Test
  void aFailureLeavesNoDescription() throws IOException {
    final Path input = this.directory.resolve("a.IKI");
    final Path output = this.directory.resolve("a");
    Files.write(input, new byte[100]);
    Files.writeString(this.directory.resolve("a.json"), "old");
    assertThrows(IOException.class, () -> VideoExport.main(new String[] {input.toString(), output.toString()}));
    assertFalse(Files.exists(this.directory.resolve("a.json")));
  }
}
