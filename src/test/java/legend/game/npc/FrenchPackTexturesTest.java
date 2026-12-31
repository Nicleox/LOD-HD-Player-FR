package legend.game.npc;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The 4K pack has textures for the original villagers. Those who have an HD model must keep it. */
class FrenchPackTexturesTest {
  private static final String MODEL = "a".repeat(64);
  private static final String TIM = "b".repeat(64);
  private static final String OTHER = "c".repeat(64);
  /** King Albert, from the list of the characters that have their own HD code */
  private static final String RESERVED = "0fc981d7da33af7e4953ca88ef937cc6c4e3c0dacf0e8303925140221dfe9317";

  @TempDir Path state;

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

    assertTrue(UserNpcReplacement.replacesAppearance(MODEL, TIM));
    assertFalse(UserNpcReplacement.replacesAppearance(MODEL, OTHER));
    assertFalse(UserNpcReplacement.replacesAppearance(OTHER, TIM));
    assertFalse(UserNpcReplacement.replacesAppearance(MODEL, null));
    assertTrue(UserNpcReplacement.replacesAppearance(RESERVED, OTHER));
  }

  @Test
  void withTheOriginalModelsEveryTextureIsKept() {
    UserNpcReplacement.activate(this.state, false);
    assertFalse(UserNpcReplacement.replacesAppearance(MODEL, TIM));
    assertFalse(UserNpcReplacement.replacesAppearance(RESERVED, TIM));
  }
}
