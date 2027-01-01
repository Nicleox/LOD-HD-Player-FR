package legend.game.npc;

import com.google.gson.JsonParser;
import legend.game.submap.feyrbrand.FeyrbrandSkin;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The 4K pack has textures for the original villagers. Those who have an HD model must keep it. */
class FrenchPackTexturesTest {
  private static final String MODEL = "a".repeat(64);
  private static final String TIM = "b".repeat(64);
  private static final String OTHER = "c".repeat(64);
  /** King Albert, from the list of the characters that have their own HD code */
  private static final String RESERVED = "0fc981d7da33af7e4953ca88ef937cc6c4e3c0dacf0e8303925140221dfe9317";

  private static final String CLIP = "d".repeat(64);

  @TempDir Path state;

  /** A character whose only animation is this one. The HD model is fitted with CLIP. */
  private static boolean replaced(final String modelSha, final String timSha, final String animation) {
    return UserNpcReplacement.replacesAppearance(modelSha, timSha, animation::equals, rule -> List.of(OTHER, CLIP));
  }

  @AfterEach
  void stop() {
    UserNpcReplacement.activate(this.state, false);
  }

  @Test
  void onlyTheAppearancesWithAnHdModelRefuseATexture() throws Exception {
    final String folder = "assets/npc/batch/miller/";
    final var catalog = JsonParser.parseString("""
      {"npc_batches": {"batch": [{"id": "miller", "scope": "GLOBAL_APPEARANCE", "modelSha": "%s", "timSha": "%s", "qualifiers": {}, "packageId": "miller", "packageSha": "%s"}]},
       "assets": {"%smanifest.json": "%s", "%sprofile.json": "%s", "%ssource.glb": "%s"}}""".formatted(MODEL, TIM, OTHER, folder, OTHER, folder, OTHER, folder, OTHER)).getAsJsonObject();
    UserNpcReplacement.activate(this.state, true, BuiltInNpcs.read(this.state, catalog));

    assertTrue(replaced(MODEL, TIM, CLIP));
    assertFalse(replaced(MODEL, TIM, TIM), "The HD model cannot be fitted: the original keeps its texture");
    assertFalse(replaced(MODEL, OTHER, CLIP));
    assertFalse(replaced(OTHER, TIM, CLIP));
    assertFalse(replaced(MODEL, null, CLIP));
    assertTrue(replaced(RESERVED, OTHER, CLIP));

    // The dragon of the first forest has the shape of the discs, only rounder: the pack's texture is the one to see
    assertTrue(NpcTargetSnapshot.reservedModel(FeyrbrandSkin.NATIVE_SHA), "no NPC rule may take it over");
    assertFalse(replaced(FeyrbrandSkin.NATIVE_SHA, OTHER, CLIP));
  }

  @Test
  void withTheOriginalModelsEveryTextureIsKept() {
    UserNpcReplacement.activate(this.state, false);
    assertFalse(replaced(MODEL, TIM, CLIP));
    assertFalse(replaced(RESERVED, TIM, CLIP));
  }
}
