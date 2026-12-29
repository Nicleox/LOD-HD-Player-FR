package legend.game.combat.hd;

import legend.core.GameEngine;
import legend.core.gpu.Gpu;
import legend.game.Scus94491BpeSegment_800b;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import javax.annotation.Nullable;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

public final class HdEffectSpriteLogger {
  private static final Logger LOGGER = LogManager.getFormatterLogger(HdEffectSpriteLogger.class);
  private static final Path LOG_DIR = parseLogDir(System.getProperty("hdbattle.effects.log"));
  public static final boolean ENABLED = LOG_DIR != null;

  private record SpriteKey(
    String className,
    int u,
    int v,
    int w,
    int h,
    int vramX,
    int vramY,
    int clutX,
    int clutY,
    int translucency
  ) { }

  private record TmdPartLogKey(int packageId, int partIndex, int objIndex) { }

  record Decoded4Bit(int[] argb, byte[] indices, int usedClutMask, boolean hasStp, boolean hasNonStp) {
    boolean isPureStp() {
      return this.hasStp && !this.hasNonStp;
    }

    boolean isMixedStp() {
      return this.hasStp && this.hasNonStp;
    }
  }

  private static final Map<SpriteKey, Integer> SEEN = new HashMap<>();
  private static final Map<TmdPartLogKey, Boolean> SEEN_TMD_PARTS = new HashMap<>();
  private static final Map<Integer, Integer> TICK_COUNTS = new HashMap<>();
  private static int nextId = 1;
  private static int currentTick = Integer.MIN_VALUE;
  private static boolean initialized;
  private static boolean failed;
  @Nullable
  private static BufferedWriter spritesWriter;
  @Nullable
  private static BufferedWriter drawsWriter;
  @Nullable
  private static BufferedWriter tmdPartsWriter;
  @Nullable
  private static String sourceOverride;

  private HdEffectSpriteLogger() { }

  @Nullable
  private static Path parseLogDir(@Nullable final String value) {
    if(value == null || value.isBlank()) {
      return null;
    }

    return Path.of(value.trim());
  }

  public static void setSource(@Nullable final String source) {
    sourceOverride = source;
  }

  public static String currentSource(final String fallback) {
    return sourceOverride != null ? sourceOverride : fallback;
  }

  public static void log(
    final String className,
    final int u,
    final int v,
    final int w,
    final int h,
    final int vramX,
    final int vramY,
    final int clutX,
    final int clutY,
    final int translucency,
    final float drawW,
    final float drawH,
    final float r,
    final float g,
    final float b
  ) {
    if(!ENABLED || failed) {
      return;
    }

    synchronized(SEEN) {
      if(!ensureInitialized()) {
        return;
      }

      final int tick = Scus94491BpeSegment_800b.tickCount_800bb0fc;
      if(currentTick != Integer.MIN_VALUE && tick != currentTick) {
        flushDraws();
      }
      currentTick = tick;

      final SpriteKey key = new SpriteKey(className, u, v, w, h, vramX, vramY, clutX, clutY, translucency);
      Integer id = SEEN.get(key);
      if(id == null) {
        id = nextId++;
        SEEN.put(key, id);
        writeSprite(id, key, drawW, drawH, r, g, b, tick);
        writePng(id, key);
      }

      TICK_COUNTS.merge(id, 1, Integer::sum);
    }
  }

  private static boolean ensureInitialized() {
    if(initialized) {
      return !failed;
    }

    initialized = true;
    try {
      Files.createDirectories(LOG_DIR);
      final Path spritesPath = LOG_DIR.resolve("sprites.csv");
      final Path drawsPath = LOG_DIR.resolve("draws.csv");
      final Path tmdPartsPath = LOG_DIR.resolve("tmd_parts.csv");
      final boolean writeSpritesHeader = !Files.exists(spritesPath) || Files.size(spritesPath) == 0;
      final boolean writeDrawsHeader = !Files.exists(drawsPath) || Files.size(drawsPath) == 0;
      final boolean writeTmdHeader = !Files.exists(tmdPartsPath) || Files.size(tmdPartsPath) == 0;

      spritesWriter = Files.newBufferedWriter(spritesPath, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
      drawsWriter = Files.newBufferedWriter(drawsPath, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
      tmdPartsWriter = Files.newBufferedWriter(tmdPartsPath, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);

      if(writeSpritesHeader) {
        spritesWriter.write("id,class,u,v,w,h,vramX,vramY,clutX,clutY,translucency,drawW,drawH,r,g,b,tick\n");
        spritesWriter.flush();
      }
      if(writeDrawsHeader) {
        drawsWriter.write("tick,id,count\n");
        drawsWriter.flush();
      }
      if(writeTmdHeader) {
        tmdPartsWriter.write("package,part,block,treatment,reason,ringCount,trianglesBefore,trianglesAfter\n");
        tmdPartsWriter.flush();
      }

      Runtime.getRuntime().addShutdownHook(new Thread(HdEffectSpriteLogger::close, "hdbattle-effects-log-flush"));
      return true;
    } catch(final IOException e) {
      failed = true;
      LOGGER.warn("Failed to initialize effect sprite logger at %s", LOG_DIR, e);
      return false;
    }
  }

  private static void writeSprite(
    final int id,
    final SpriteKey key,
    final float drawW,
    final float drawH,
    final float r,
    final float g,
    final float b,
    final int tick
  ) {
    if(spritesWriter == null) {
      return;
    }

    try {
      spritesWriter.write(String.format(
        Locale.ROOT,
        "%d,%s,%d,%d,%d,%d,%d,%d,%d,%d,%d,%.3f,%.3f,%.3f,%.3f,%.3f,%d%n",
        id,
        key.className,
        key.u,
        key.v,
        key.w,
        key.h,
        key.vramX,
        key.vramY,
        key.clutX,
        key.clutY,
        key.translucency,
        drawW,
        drawH,
        r,
        g,
        b,
        tick
      ));
      spritesWriter.flush();
    } catch(final IOException e) {
      failed = true;
      LOGGER.warn("Failed to write sprites.csv", e);
    }
  }

  /** Records whether {@code (packageId, partIndex, objIndex)} has not been logged yet (deduplicates to one row per part). */
  static boolean markTmdPartSeen(final Map<TmdPartLogKey, Boolean> map, final int packageId, final int partIndex, final int objIndex) {
    return map.putIfAbsent(new TmdPartLogKey(packageId, partIndex, objIndex), Boolean.TRUE) == null;
  }

  /** Formats one {@code tmd_parts.csv} line for a 3D effect part. */
  public static String formatTmdPartCsvRow(
    final int packageId,
    final int partIndex,
    final int objIndex,
    final String block,
    final String treatment,
    final String reason,
    final int ringCount,
    final int trianglesBefore,
    final int trianglesAfter
  ) {
    final String partLabel = objIndex == 0 ? Integer.toString(partIndex) : (partIndex + ":" + objIndex);
    return String.format(
      Locale.ROOT,
      "%d,%s,%s,%s,%s,%d,%d,%d%n",
      packageId,
      partLabel,
      sanitizeCsv(block),
      sanitizeCsv(treatment),
      sanitizeCsv(reason),
      ringCount,
      trianglesBefore,
      trianglesAfter
    );
  }

  private static String sanitizeCsv(@Nullable final String value) {
    if(value == null || value.isEmpty()) {
      return "none";
    }
    return value.replace(',', ';').replace('\n', ' ').replace('\r', ' ');
  }

  /** Logs a single row per 3D effect part (not per tick) to {@code tmd_parts.csv}. */
  public static void logTmdPart(
    final int packageId,
    final int partIndex,
    final int objIndex,
    final String block,
    final String treatment,
    final String reason,
    final int ringCount,
    final int trianglesBefore,
    final int trianglesAfter
  ) {
    if(!ENABLED || failed) {
      return;
    }

    synchronized(SEEN) {
      if(!ensureInitialized() || tmdPartsWriter == null) {
        return;
      }

      writeTmdPartLocked(tmdPartsWriter, packageId, partIndex, objIndex, block, treatment, reason, ringCount, trianglesBefore, trianglesAfter);
    }
  }

  private static void writeTmdPartLocked(
    final BufferedWriter writer,
    final int packageId,
    final int partIndex,
    final int objIndex,
    final String block,
    final String treatment,
    final String reason,
    final int ringCount,
    final int trianglesBefore,
    final int trianglesAfter
  ) {
    if(!markTmdPartSeen(SEEN_TMD_PARTS, packageId, partIndex, objIndex)) {
      return;
    }

    try {
      writer.write(formatTmdPartCsvRow(
        packageId, partIndex, objIndex, block, treatment, reason, ringCount, trianglesBefore, trianglesAfter
      ));
      writer.flush();
    } catch(final IOException e) {
      failed = true;
      LOGGER.warn("Failed to write tmd_parts.csv", e);
    }
  }

  static void logTmdPartToWriterForTests(
    final BufferedWriter writer,
    final int packageId,
    final int partIndex,
    final int objIndex,
    final String block,
    final String treatment,
    final String reason,
    final int ringCount,
    final int trianglesBefore,
    final int trianglesAfter
  ) {
    synchronized(SEEN) {
      writeTmdPartLocked(writer, packageId, partIndex, objIndex, block, treatment, reason, ringCount, trianglesBefore, trianglesAfter);
    }
  }

  static void resetTmdPartLogForTests() {
    synchronized(SEEN) {
      SEEN_TMD_PARTS.clear();
      failed = false;
    }
  }

  /**
   * Decodes a 4-bit rectangle in a single VRAM pass, collecting ARGB pixels, raw palette indices,
   * the 16-bit mask of referenced visible CLUT indices, and whether visible STP / non-STP pixels appear.
   */
  static Decoded4Bit readSprite4BitDecoded(
    final Gpu gpu,
    final int u,
    final int v,
    final int w,
    final int h,
    final int vramX,
    final int vramY,
    final int clutX,
    final int clutY
  ) {
    final int absW = Math.abs(w);
    final int absH = Math.abs(h);
    if(absW <= 0 || absH <= 0) {
      return new Decoded4Bit(new int[0], new byte[0], 0, false, false);
    }

    final int startU = w >= 0 ? u : u + w;
    final int startV = h >= 0 ? v : v + h;
    final int[] pixels = new int[absW * absH];
    final byte[] indices = new byte[absW * absH];
    int usedMask = 0;
    boolean hasStp = false;
    boolean hasNonStp = false;

    for(int y = 0; y < absH; y++) {
      final int py = vramY + startV + y;
      for(int x = 0; x < absW; x++) {
        final int tx = startU + x;
        final int px = vramX + (tx >> 2);
        if(px < 0 || px >= gpu.vramWidth || py < 0 || py >= gpu.vramHeight) {
          continue;
        }

        final int indexWord = gpu.getPixel15(px, py);
        final int p = (indexWord >>> ((tx & 3) << 2)) & 0xf;
        final int cx = clutX + p;
        final int cy = clutY;
        if(cx < 0 || cx >= gpu.vramWidth || cy < 0 || cy >= gpu.vramHeight) {
          continue;
        }

        final int pixel15 = gpu.getPixel15(cx, cy);
        if(pixel15 == 0) {
          continue;
        }
        if((pixel15 & 0x8000) != 0) {
          hasStp = true;
        } else {
          hasNonStp = true;
        }
        usedMask |= 1 << p;

        final int r = (pixel15 & 0x1f) * 255 / 31;
        final int g = ((pixel15 >>> 5) & 0x1f) * 255 / 31;
        final int b = ((pixel15 >>> 10) & 0x1f) * 255 / 31;
        final int idx = y * absW + x;
        pixels[idx] = 0xff00_0000 | (r << 16) | (g << 8) | b;
        indices[idx] = (byte)p;
      }
    }

    return new Decoded4Bit(pixels, indices, usedMask, hasStp, hasNonStp);
  }

  public static int[] readSprite4BitArgb(
    final Gpu gpu,
    final int u,
    final int v,
    final int w,
    final int h,
    final int vramX,
    final int vramY,
    final int clutX,
    final int clutY
  ) {
    return readSprite4BitArgb(gpu, u, v, w, h, vramX, vramY, clutX, clutY, false);
  }

  /**
   * Decodes a 4-bit sprite into ARGB pixels. When {@code requireAllStp} is {@code true}, returns
   * {@code null} if any non-empty texel lacks the PS1 semi-transparency ({@code 0x8000}) bit.
   */
  @Nullable
  static int[] readSprite4BitArgb(
    final Gpu gpu,
    final int u,
    final int v,
    final int w,
    final int h,
    final int vramX,
    final int vramY,
    final int clutX,
    final int clutY,
    final boolean requireAllStp
  ) {
    final int absW = Math.abs(w);
    final int absH = Math.abs(h);
    if(absW <= 0 || absH <= 0) {
      return new int[0];
    }

    final int startU = w >= 0 ? u : u + w;
    final int startV = h >= 0 ? v : v + h;
    final int[] pixels = new int[absW * absH];

    for(int y = 0; y < absH; y++) {
      final int py = vramY + startV + y;
      for(int x = 0; x < absW; x++) {
        final int tx = startU + x;
        final int px = vramX + (tx >> 2);
        if(px < 0 || px >= gpu.vramWidth || py < 0 || py >= gpu.vramHeight) {
          continue;
        }

        final int indexWord = gpu.getPixel15(px, py);
        final int p = (indexWord >>> ((tx & 3) << 2)) & 0xf;
        final int cx = clutX + p;
        final int cy = clutY;
        if(cx < 0 || cx >= gpu.vramWidth || cy < 0 || cy >= gpu.vramHeight) {
          continue;
        }

        final int pixel15 = gpu.getPixel15(cx, cy);
        if(pixel15 == 0) {
          continue;
        }
        if(requireAllStp && (pixel15 & 0x8000) == 0) {
          return null;
        }

        final int r = (pixel15 & 0x1f) * 255 / 31;
        final int g = ((pixel15 >>> 5) & 0x1f) * 255 / 31;
        final int b = ((pixel15 >>> 10) & 0x1f) * 255 / 31;
        pixels[y * absW + x] = 0xff00_0000 | (r << 16) | (g << 8) | b;
      }
    }

    return pixels;
  }

  /**
   * Decodes a 4-bit sprite into raw palette index bytes ({@code 0..15}), storing {@code 0} for
   * empty texels ({@code pixel15 == 0}). When {@code requireAllStp} is {@code true}, returns
   * {@code null} if any non-empty texel lacks the PS1 semi-transparency ({@code 0x8000}) bit.
   */
  @Nullable
  static byte[] readSprite4BitIndices(
    final Gpu gpu,
    final int u,
    final int v,
    final int w,
    final int h,
    final int vramX,
    final int vramY,
    final int clutX,
    final int clutY,
    final boolean requireAllStp
  ) {
    final int absW = Math.abs(w);
    final int absH = Math.abs(h);
    if(absW <= 0 || absH <= 0) {
      return new byte[0];
    }

    final int startU = w >= 0 ? u : u + w;
    final int startV = h >= 0 ? v : v + h;
    final byte[] indices = new byte[absW * absH];

    for(int y = 0; y < absH; y++) {
      final int py = vramY + startV + y;
      for(int x = 0; x < absW; x++) {
        final int tx = startU + x;
        final int px = vramX + (tx >> 2);
        if(px < 0 || px >= gpu.vramWidth || py < 0 || py >= gpu.vramHeight) {
          continue;
        }

        final int indexWord = gpu.getPixel15(px, py);
        final int p = (indexWord >>> ((tx & 3) << 2)) & 0xf;
        final int cx = clutX + p;
        final int cy = clutY;
        if(cx < 0 || cx >= gpu.vramWidth || cy < 0 || cy >= gpu.vramHeight) {
          continue;
        }

        final int pixel15 = gpu.getPixel15(cx, cy);
        if(pixel15 == 0) {
          continue;
        }
        if(requireAllStp && (pixel15 & 0x8000) == 0) {
          return null;
        }

        indices[y * absW + x] = (byte)p;
      }
    }

    return indices;
  }

  private static void writePng(final int id, final SpriteKey key) {
    final Gpu gpu = GameEngine.GPU;
    final int absW = Math.abs(key.w);
    final int absH = Math.abs(key.h);
    if(gpu == null || absW <= 0 || absH <= 0) {
      return;
    }

    final int[] pixels = readSprite4BitArgb(gpu, key.u, key.v, key.w, key.h, key.vramX, key.vramY, key.clutX, key.clutY);
    final BufferedImage image = new BufferedImage(absW, absH, BufferedImage.TYPE_INT_ARGB);
    image.setRGB(0, 0, absW, absH, pixels, 0, absW);

    try {
      ImageIO.write(image, "png", LOG_DIR.resolve(id + ".png").toFile());
    } catch(final IOException e) {
      LOGGER.warn("Failed to write sprite PNG %d.png", id, e);
    }
  }

  private static void flushDraws() {
    if(drawsWriter == null || TICK_COUNTS.isEmpty()) {
      return;
    }

    try {
      for(final Map.Entry<Integer, Integer> entry : TICK_COUNTS.entrySet()) {
        drawsWriter.write(currentTick + "," + entry.getKey() + "," + entry.getValue() + "\n");
      }
      drawsWriter.flush();
    } catch(final IOException e) {
      failed = true;
      LOGGER.warn("Failed to write draws.csv", e);
    } finally {
      TICK_COUNTS.clear();
    }
  }

  private static void close() {
    synchronized(SEEN) {
      flushDraws();
      try {
        if(spritesWriter != null) {
          spritesWriter.close();
          spritesWriter = null;
        }
      } catch(final IOException e) {
        LOGGER.warn("Failed to close sprites.csv", e);
      }
      try {
        if(drawsWriter != null) {
          drawsWriter.close();
          drawsWriter = null;
        }
      } catch(final IOException e) {
        LOGGER.warn("Failed to close draws.csv", e);
      }
      try {
        if(tmdPartsWriter != null) {
          tmdPartsWriter.close();
          tmdPartsWriter = null;
        }
      } catch(final IOException e) {
        LOGGER.warn("Failed to close tmd_parts.csv", e);
      }
    }
  }
}
