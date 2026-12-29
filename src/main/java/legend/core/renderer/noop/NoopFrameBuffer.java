package legend.core.renderer.noop;

import legend.core.renderer.FrameBuffer;

public class NoopFrameBuffer implements FrameBuffer {
  NoopFrameBuffer() {

  }

  @Override
  public void delete() {

  }

  @Override
  public void bind() {

  }

  @Override
  public void copyDepthTo(final FrameBuffer destination, final int width, final int height) {
  }
}
