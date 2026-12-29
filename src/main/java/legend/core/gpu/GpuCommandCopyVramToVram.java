package legend.core.gpu;

public class GpuCommandCopyVramToVram extends GpuCommand {
  private final int sourceX;
  private final int sourceY;
  private final int destX;
  private final int destY;
  private final int width;
  private final int height;
  private final boolean isScroll;

  public GpuCommandCopyVramToVram(final int sourceX, final int sourceY, final int destX, final int destY, final int width, final int height) {
    this(sourceX, sourceY, destX, destY, width, height, false);
  }

  private final Runnable beforeCopy;

  public GpuCommandCopyVramToVram(final int sourceX, final int sourceY, final int destX, final int destY, final int width, final int height, final boolean isScroll) {
    this(sourceX, sourceY, destX, destY, width, height, isScroll, null);
  }

  public GpuCommandCopyVramToVram(final int sourceX, final int sourceY, final int destX, final int destY, final int width, final int height, final boolean isScroll, final Runnable beforeCopy) {
    this.beforeCopy = beforeCopy;
    if(sourceX < 0) {
      throw new IllegalArgumentException("Negative sourceX " + sourceX);
    }

    if(sourceY < 0) {
      throw new IllegalArgumentException("Negative sourceY " + sourceY);
    }

    if(destX < 0) {
      throw new IllegalArgumentException("Negative destX " + destX);
    }

    if(destY < 0) {
      throw new IllegalArgumentException("Negative destY " + destY);
    }

    this.sourceX = sourceX;
    this.sourceY = sourceY;
    this.destX = destX;
    this.destY = destY;
    this.width = width;
    this.height = height;
    this.isScroll = isScroll;
  }

  @Override
  public void render(final Gpu gpu) {
    if(this.beforeCopy == null) {
      this.copy(gpu);
    } else {
      // Queue the marker and the actual write under one reentrant VRAM lock.
      gpu.uploadWithVramMetadata(() -> {
        gpu.enqueueVramMetadata(this.beforeCopy);
        this.copy(gpu);
      }, null);
    }
  }

  private void copy(final Gpu gpu) {
    gpu.copyVramToVram(this.sourceX, this.sourceY, this.destX, this.destY, this.width, this.height, this.isScroll);
  }
}
