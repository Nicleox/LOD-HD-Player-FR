package legend.core.renderer;

import java.util.function.Consumer;

import static legend.core.GameEngine.RENDERER;

public interface FrameBuffer {
  static FrameBuffer create(final String name, final Consumer<FrameBufferBuilder> callback) {
    final FrameBufferBuilder builder = new FrameBufferBuilder();
    callback.accept(builder);
    return RENDERER.api().makeFrameBuffer(name, builder.getAttachments());
  }

  void delete();
  void bind();

  /** Copy depth from this currently bound framebuffer, restoring it as the draw target. */
  void copyDepthTo(FrameBuffer destination, int width, int height);
}
