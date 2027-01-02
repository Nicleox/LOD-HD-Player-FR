package legend.game.submap;

import legend.core.renderer.Texture;
import legend.game.tmd.HdRigidPictures;
import legend.game.unpacker.FileData;

import javax.annotation.Nullable;
import java.util.List;
import java.util.function.Supplier;
import java.util.stream.IntStream;

final class SobjTextures {
  private SobjTextures() { }

  /**
   * Whether this entry of a map's texture list names the texture its actor is drawn with. Two actors can share one: the
   * second entry is then a link, and the discs often give that link a size of zero.
   */
  static boolean namesTexture(final FileData texture) {
    return (texture.hasVirtualSize() || texture.realFileIndex() >= 0) && texture.size() >= 20 && texture.readInt(0) == 0x10;
  }

  /** This actor of the map and those whose model is a link to the same one */
  static IntStream sharing(final List<SubmapObject> objects, final int index) {
    if(index < 0 || index >= objects.size() || objects.get(index).model == null) {
      return IntStream.of(index);
    }
    return IntStream.range(0, objects.size()).filter(other -> objects.get(other).model == objects.get(index).model);
  }

  /**
   * Builds the replacement first and only then frees the previous texture, so a failure while creating the new one
   * leaves the actor holding its old, still valid texture. Pass {@code null} to just drop the previous texture.
   */
  @Nullable
  static Texture replace(@Nullable final Texture previous, @Nullable final Supplier<Texture> create) {
    final Texture next = create != null ? create.get() : null;

    free(previous);
    return next;
  }

  /** The picture of an HD shape is shared by the actors of a map that have the same model. Any other texture belongs to one actor. */
  static void free(@Nullable final Texture texture) {
    if(texture != null && !HdRigidPictures.release(texture)) {
      texture.delete();
    }
  }
}
