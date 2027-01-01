package legend.game.submap;

import legend.game.devbridge.NativeAssetIdentity;
import legend.game.types.TmdAnimationFile;
import legend.game.unpacker.FileData;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

class NpcFieldRendererTest {
  /** Object 6 of map 725, with its own two clips and then a filler link to another object. */
  private static SubmapObject seated() {
    final SubmapObject source = new SubmapObject();
    source.nativeActorModel = new NativeAssetIdentity.Source("SECT/DRGN21.BIN/725/198", "0".repeat(64));
    source.nativeActorAnimations = new String[] {"SECT/DRGN21.BIN/725/199", "SECT/DRGN21.BIN/725/200", "SECT/DRGN21.BIN/725/32"};
    for(int i = 0; i < source.nativeActorAnimations.length; i++) {
      source.animations.add(new TmdAnimationFile(new FileData(new byte[0x10])));
    }
    return source;
  }

  /**
   * In Seles, Plos stands up to a wall in animation 5, then a script gives him the seated model. That starts its first clip
   * but leaves the animation number of the standing one, which the scripts can read and so must not be changed.
   */
  @Test
  void theClipBeingPlayedIsFoundWhenTheAnimationNumberIsStale() {
    final SubmapObject source = seated();
    final var first = source.animations.get(0);

    assertSame(first, NpcFieldRenderer.playing(source, 6, 5, first.partTransforms_10), "no such slot");
    assertSame(first, NpcFieldRenderer.playing(source, 6, 1, first.partTransforms_10), "another clip's slot");
    assertSame(first, NpcFieldRenderer.playing(source, 6, 0, first.partTransforms_10));
  }

  @Test
  void clipsOfOtherObjectsAreStillRefused() {
    final SubmapObject source = seated();

    assertNull(NpcFieldRenderer.playing(source, 6, 2, source.animations.get(2).partTransforms_10), "filler link");
    assertNull(NpcFieldRenderer.playing(source, 6, 0, seated().animations.get(0).partTransforms_10), "unknown clip");
    assertNull(NpcFieldRenderer.playing(source, 6, 0, null), "nothing loaded");
  }
}
