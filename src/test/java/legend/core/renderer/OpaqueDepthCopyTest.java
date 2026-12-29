package legend.core.renderer;

import legend.core.renderer.noop.NoopApi;
import legend.game.combat.hd.HdEffects;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OpaqueDepthCopyTest {
  private static final class Buffer implements FrameBuffer {
    boolean deleted;
    int copies;
    FrameBuffer destination;
    int width;
    int height;

    @Override public void bind() { }
    @Override public void delete() { this.deleted = true; }
    @Override public void copyDepthTo(final FrameBuffer destination, final int width, final int height) {
      this.copies++;
      this.destination = destination;
      this.width = width;
      this.height = height;
    }
  }

  @Test
  void separateDepthOnlyTargetIsReusedThenReleasedAtEachResolution() {
    final var api = new NoopApi() {
      Texture attached;

      @Override public FrameBuffer makeFrameBuffer(final String name, final FrameBufferAttachment[] attachments) {
        assertEquals(1, attachments.length);
        assertEquals(FrameBufferAttachmentType.DEPTH, attachments[0].type);
        this.attached = attachments[0].texture;
        return new Buffer();
      }
    };
    for(final int width : new int[] {640, 1920}) {
      final int height = width * 9 / 16;
      final Texture live = api.makeTexture(null, "live", width, height, TextureInternalFormat.DEPTH_COMPONENT,
        TextureDataFormat.DEPTH_COMPONENT, TextureDataType.FLOAT, false, false, true, true);
      final var source = new Buffer();
      final var copy = RenderEngine.OpaqueDepthCopy.create(api, live);
      assertNotSame(live, copy.texture());
      assertSame(copy.texture(), api.attached);
      assertEquals(live.internalFormat(), api.attached.internalFormat());
      assertTrue(api.attached.persistent);
      assertFalse(api.attached.minFilter());
      assertFalse(api.attached.magFilter());
      copy.capture(source);
      copy.capture(source);
      assertEquals(2, source.copies);
      assertSame(copy.target(), source.destination);
      assertEquals(width, source.width);
      assertEquals(height, source.height);
      copy.delete();
      assertTrue(((Buffer)copy.target()).deleted);
      assertTrue(copy.texture().deleted);
      assertFalse(live.deleted);
      assertFalse(source.deleted);
      live.delete();
    }
  }

  @Test
  void onlyKnownSurfacesGetDepthAndOnlyBeamsOrTubesGetSilhouetteFade() {
    assertEquals(2, QueuedModelBattleTmd.surfaceMode(null));
    assertEquals(2, QueuedModelBattleTmd.surfaceMode(new HdEffects.EffectPartSource(4274, 8, 1)));
    assertEquals(2, QueuedModelBattleTmd.surfaceMode(new HdEffects.EffectPartSource(4274, 7, 0)));
    assertEquals(3, QueuedModelBattleTmd.surfaceMode(new HdEffects.EffectPartSource(4176, 10, 0)));
    assertEquals(4, QueuedModelBattleTmd.surfaceMode(new HdEffects.EffectPartSource(4178, 13, 0)));
    assertEquals(4, QueuedModelBattleTmd.surfaceMode(new HdEffects.EffectPartSource(4328, 2, 0)));
    assertEquals(2, QueuedModelBattleTmd.surfaceMode(new HdEffects.EffectPartSource(4328, 1, 0)));
    assertEquals(5, QueuedModelBattleTmd.surfaceMode(new HdEffects.EffectPartSource(4274, 6, 0)));
    assertEquals(6, QueuedModelBattleTmd.surfaceMode(new HdEffects.EffectPartSource(4274, 8, 0)));
    assertEquals(6, QueuedModelBattleTmd.surfaceMode(new HdEffects.EffectPartSource(4170, 14, 0)));
    assertEquals(6, QueuedModelBattleTmd.surfaceMode(new HdEffects.EffectPartSource(4170, 15, 0)));
    assertEquals(2, QueuedModelBattleTmd.surfaceMode(new HdEffects.EffectPartSource(4170, 12, 0)));
    assertEquals(7, QueuedModelBattleTmd.surfaceMode(new HdEffects.EffectPartSource(4172, 15, 0)));
    assertEquals(6, QueuedModelBattleTmd.surfaceMode(new HdEffects.EffectPartSource(4166, 16, 0)));
  }
}
