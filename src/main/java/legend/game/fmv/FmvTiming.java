package legend.game.fmv;

import legend.core.MathHelper;
import legend.game.unpacker.FileData;
import legend.game.unpacker.FrenchDiscs;

/**
 * How fast to play a video. US videos have a frame every 10 sectors (15 per second), but most of those on the PAL discs have one every 12
 * (12.5 per second). The window only takes whole rates, so for those every frame is shown twice at 25 per second.
 *
 * @param ticksPerFrame how many times each frame is shown
 */
record FmvTiming(int sectorsPerFrame, int ticksPerSecond, int ticksPerFrame) {
  private static final int SECTOR_SIZE = 2352;
  /** Frames that don't need all of their sectors are padded with empty ones, which don't have this */
  private static final int VIDEO_MAGIC = 0x160;
  private static final int USUAL_FRAMES_PER_SECOND = 15;
  /** A frame can't take longer than this, so there's no point in searching the whole file */
  private static final int MAX_SECTORS = 75;

  /** Only the French discs need this. Videos of the others keep the fixed rate that they've always had here. */
  static FmvTiming forGame(final FileData file, final int sectorsPerSecond) {
    return FrenchDiscs.enabled() ? of(file, sectorsPerSecond) : new FmvTiming(sectorsPerSecond / USUAL_FRAMES_PER_SECOND, USUAL_FRAMES_PER_SECOND, 1);
  }

  static FmvTiming of(final FileData file, final int sectorsPerSecond) {
    final int sectorsPerFrame = sectorsPerFrame(file, sectorsPerSecond / USUAL_FRAMES_PER_SECOND);

    int ticksPerFrame = 1;
    while(sectorsPerSecond * ticksPerFrame % sectorsPerFrame != 0) {
      ticksPerFrame++;
    }

    return new FmvTiming(sectorsPerFrame, sectorsPerSecond * ticksPerFrame / sectorsPerFrame, ticksPerFrame);
  }

  private static int sectorsPerFrame(final FileData file, final int fallback) {
    final byte[] data = new byte[SECTOR_SIZE];
    final SectorHeader header = new SectorHeader(data);
    final VideoSector video = new VideoSector(data);

    for(int sector = 1; sector < MAX_SECTORS && (sector + 1) * SECTOR_SIZE <= file.size(); sector++) {
      file.read(sector * SECTOR_SIZE, data, 0, SECTOR_SIZE);

      if(header.submode.getType() == SectorHeader.TYPE.DATA && MathHelper.get(data, SectorHeader.HEADER_SIZE, 2) == VIDEO_MAGIC && video.getChunkNumber() == 0) {
        return sector;
      }
    }

    return fallback;
  }
}
