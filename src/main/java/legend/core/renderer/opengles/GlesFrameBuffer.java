package legend.core.renderer.opengles;

import legend.core.renderer.FrameBuffer;
import legend.core.renderer.FrameBufferAttachment;

import static legend.core.GameEngine.RENDERER;
import static org.lwjgl.opengles.GLES20.GL_DEPTH_BUFFER_BIT;
import static org.lwjgl.opengles.GLES20.GL_NEAREST;
import static org.lwjgl.opengles.GLES20.GL_NONE;
import static org.lwjgl.opengles.GLES30.GL_DRAW_FRAMEBUFFER;
import static org.lwjgl.opengles.GLES30.glBlitFramebuffer;
import static org.lwjgl.opengles.GLES30.glDrawBuffers;
import static org.lwjgl.opengles.GLES30.glReadBuffer;
import static org.lwjgl.opengles.GLES20.GL_COLOR_ATTACHMENT0;
import static org.lwjgl.opengles.GLES20.GL_DEPTH_ATTACHMENT;
import static org.lwjgl.opengles.GLES20.GL_FRAMEBUFFER;
import static org.lwjgl.opengles.GLES20.GL_FRAMEBUFFER_BINDING;
import static org.lwjgl.opengles.GLES20.GL_FRAMEBUFFER_COMPLETE;
import static org.lwjgl.opengles.GLES20.GL_TEXTURE_2D;
import static org.lwjgl.opengles.GLES20.glBindFramebuffer;
import static org.lwjgl.opengles.GLES20.glCheckFramebufferStatus;
import static org.lwjgl.opengles.GLES20.glDeleteFramebuffers;
import static org.lwjgl.opengles.GLES20.glFramebufferTexture2D;
import static org.lwjgl.opengles.GLES20.glGenFramebuffers;
import static org.lwjgl.opengles.GLES20.glGetInteger;
import static org.lwjgl.opengles.GLES32.glObjectLabel;

public class GlesFrameBuffer implements FrameBuffer {
  public final String name;
  private final int id;

  GlesFrameBuffer(final String name, final FrameBufferAttachment[] attachments) {
    this.name = name;
    final int oldFramebuffer = glGetInteger(GL_FRAMEBUFFER_BINDING);

    this.id = glGenFramebuffers();
    this.bind();

    if(RENDERER.api().debugEnabled()) {
      glObjectLabel(GL_FRAMEBUFFER, this.id, name);
    }

    for(final FrameBufferAttachment attachment : attachments) {
      final int attachmentType = switch(attachment.type) {
        case COLOUR -> GL_COLOR_ATTACHMENT0;
        case DEPTH -> GL_DEPTH_ATTACHMENT;
      };

      glFramebufferTexture2D(GL_FRAMEBUFFER, attachmentType, GL_TEXTURE_2D, ((GlesTexture)attachment.texture).id, 0);
    }

    // GLES 3.0 requires colour draw/read selectors disabled for a depth-only target.
    if(attachments.length == 1 && attachments[0].type == legend.core.renderer.FrameBufferAttachmentType.DEPTH) {
      glDrawBuffers(new int[] { GL_NONE });
      glReadBuffer(GL_NONE);
    }

    if(glCheckFramebufferStatus(GL_FRAMEBUFFER) != GL_FRAMEBUFFER_COMPLETE) {
      throw new RuntimeException("Render buffer is not complete!");
    }

    glBindFramebuffer(GL_FRAMEBUFFER, oldFramebuffer);
  }

  @Override
  public void delete() {
    glDeleteFramebuffers(this.id);
  }

  @Override
  public void bind() {
    glBindFramebuffer(GL_FRAMEBUFFER, this.id);
  }

  @Override
  public void copyDepthTo(final FrameBuffer destination, final int width, final int height) {
    glBindFramebuffer(GL_DRAW_FRAMEBUFFER, ((GlesFrameBuffer)destination).id);
    try {
      glBlitFramebuffer(0, 0, width, height, 0, 0, width, height, GL_DEPTH_BUFFER_BIT, GL_NEAREST);
    } finally {
      glBindFramebuffer(GL_DRAW_FRAMEBUFFER, this.id);
    }
  }

}
