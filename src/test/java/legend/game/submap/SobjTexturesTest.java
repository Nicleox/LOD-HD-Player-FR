package legend.game.submap;

import legend.core.renderer.Texture;
import legend.core.renderer.TextureDataFormat;
import legend.core.renderer.TextureDataType;
import legend.core.renderer.TextureInternalFormat;
import legend.game.devbridge.NativeAssetIdentity;
import legend.game.types.CContainer;
import legend.game.unpacker.FileData;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SobjTexturesTest {
  @Test
  void newTextureReplacesAndPreviousIsDeleted() {
    final Fake old = new Fake();
    final Fake next = new Fake();

    assertSame(next, SobjTextures.replace(old, () -> next));
    assertEquals(1, old.deletes);
    assertEquals(0, next.deletes);
  }

  @Test
  void modelWithoutOverrideDropsTheEarlierOne() {
    final Fake old = new Fake();

    assertNull(SobjTextures.replace(old, null));
    assertEquals(1, old.deletes);
    assertNull(SobjTextures.replace(null, null));
  }

  @Test
  void failureCreatingTheNewTextureLeavesThePreviousValid() {
    final Fake old = new Fake();

    assertThrows(IllegalStateException.class, () -> SobjTextures.replace(old, () -> {
      throw new IllegalStateException("mod failed");
    }));
    assertEquals(0, old.deletes);
  }

  /** In Seles two wounded men share one model and one texture. Only the first used to be recognised, and drawn in HD. */
  @Test
  void aLinkOfSizeZeroStillNamesTheSharedTexture() {
    final byte[] tim = new byte[32];
    tim[0] = 0x10;
    final FileData real = new FileData(tim);

    assertTrue(SobjTextures.namesTexture(real));
    assertTrue(SobjTextures.namesTexture(FileData.virtual(real, tim.length, 7)));
    assertTrue(SobjTextures.namesTexture(FileData.virtual(real, 0, 7)));
  }

  @Test
  void emptyShortAndOtherFilesNameNoTexture() {
    assertFalse(SobjTextures.namesTexture(new FileData(new byte[0])));
    assertFalse(SobjTextures.namesTexture(FileData.virtual(new FileData(new byte[0]), 0, 7)));
    assertFalse(SobjTextures.namesTexture(new FileData(new byte[]{0x10, 0, 0, 0})));
    assertFalse(SobjTextures.namesTexture(new FileData(new byte[32])));
  }

  /** The second wounded man of Seles is actor 12, but his files 396 to 398 are links to actor 7: 231, 232 and 233. */
  @Test
  void aLinkedActorOwnsTheAnimationsOfTheActorItLinksTo() {
    final SubmapObject linked = new SubmapObject();
    linked.nativeActorModel = new NativeAssetIdentity.Source("SECT/DRGN21.BIN/41/231", "0".repeat(64));

    assertTrue(NpcFieldRenderer.owns(linked, 12, 232));
    assertTrue(NpcFieldRenderer.owns(linked, 12, 398));
    assertFalse(NpcFieldRenderer.owns(linked, 12, 32), "filler link");
    assertFalse(NpcFieldRenderer.owns(linked, 12, 231), "a model is not an animation");
    assertFalse(NpcFieldRenderer.owns(linked, 12, 264), "next actor");
    assertFalse(NpcFieldRenderer.owns(new SubmapObject(), 12, 232), "unknown model");
  }

  /** The faces of a linked model exist once: all its actors must be drawn with the same kind of texture */
  @Test
  void actorsWithTheSameModelAreTreatedTogether() {
    final SubmapObject first = new SubmapObject();
    final SubmapObject other = new SubmapObject();
    final SubmapObject linked = new SubmapObject();
    first.model = new CContainer("model", new FileData(new byte[0x100]));
    other.model = new CContainer("other", new FileData(new byte[0x100]));
    linked.model = first.model;
    final List<SubmapObject> objects = List.of(first, other, linked, new SubmapObject());

    assertArrayEquals(new int[] {0, 2}, SobjTextures.sharing(objects, 0).toArray());
    assertArrayEquals(new int[] {0, 2}, SobjTextures.sharing(objects, 2).toArray());
    assertArrayEquals(new int[] {1}, SobjTextures.sharing(objects, 1).toArray());
    assertArrayEquals(new int[] {3}, SobjTextures.sharing(objects, 3).toArray(), "an actor without a model");
    assertArrayEquals(new int[] {20}, SobjTextures.sharing(objects, 20).toArray(), "a texture without an actor");
  }

  private static final class Fake extends Texture {
    int deletes;

    Fake() {
      super("fake", 1, 1);
    }

    @Override public void delete() { this.deletes++; super.delete(); }
    @Override protected void performDelete() { }
    @Override public void data(final int x, final int y, final int w, final int h, final TextureDataType dataType, final ByteBuffer data) { }
    @Override public void data(final int x, final int y, final int w, final int h, final TextureDataType dataType, final int[] data) { }
    @Override public void use(final int activeTexture) { }
    @Override public void use() { }
    @Override public TextureInternalFormat internalFormat() { return null; }
    @Override public TextureDataFormat dataFormat() { return null; }
    @Override public TextureDataType dataType() { return null; }
    @Override public boolean minFilter() { return false; }
    @Override public boolean magFilter() { return false; }
    @Override public boolean wrapS() { return false; }
    @Override public boolean wrapT() { return false; }
  }
}
