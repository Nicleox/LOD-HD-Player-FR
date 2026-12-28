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

  private static final Map<SpriteKey, Integer> SEEN = new HashMap<>();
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
      final boolean writeSpritesHeader = !Files.exists(spritesPath) || Files.size(spritesPath) == 0;
      final boolean writeDrawsHeader = !Files.exists(drawsPath) || Files.size(drawsPath) == 0;

      spritesWriter = Files.newBufferedWriter(spritesPath, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
      drawsWriter = Files.newBufferedWriter(drawsPath, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);

      if(writeSpritesHeader) {
        spritesWriter.write("id,class,u,v,w,h,vramX,vramY,clutX,clutY,translucency,drawW,drawH,r,g,b,tick\n");
        spritesWriter.flush();
      }
      if(writeDrawsHeader) {
        drawsWriter.write("tick,id,count\n");
        drawsWriter.flush();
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
    }
  }
}
