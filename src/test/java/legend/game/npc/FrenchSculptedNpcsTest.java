package legend.game.npc;

import com.google.gson.JsonParser;
import legend.game.release.ReleaseRuntime;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The characters sculpted for this version lie in the engine. Nothing has to be installed to see them. */
class FrenchSculptedNpcsTest {
  private static final Set<String> SCULPTED = Set.of("petit-garcon-sculpte", "plos-blesse-sculpte", "plos-sculpte", "seles-blesse-sculpte", "seles-garcon-sculpte",
    "soldat-sculpte", "tasman-sculpte", "villageois-seles-sculpte");

  @TempDir Path state;

  @AfterEach
  void stop() {
    UserNpcReplacement.activate(this.state, false);
  }

  private BuiltInNpcs shipped() throws IOException {
    try(final var in = ReleaseRuntime.class.getResourceAsStream("release-catalog-v1.json")) {
      return BuiltInNpcs.read(this.state, JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject());
    }
  }

  private static List<NpcRule> sculpted(final BuiltInNpcs npcs) {
    return npcs.rules().stream().filter(rule -> SCULPTED.contains(rule.packageId())).toList();
  }

  private static Map<String, byte[]> files(final NpcRule rule) throws IOException {
    final var files = new HashMap<String, byte[]>();
    for(final String name : List.of("manifest.json", "profile.json", "source.glb")) {
      try(final var in = BuiltInNpcs.class.getResourceAsStream("sculptures/" + rule.packageId() + '/' + name)) {
        files.put(name, in.readAllBytes());
      }
    }
    return files;
  }

  @Test
  void everySculptureJoinsTheReleaseAndPassesItsChecks() throws IOException, URISyntaxException {
    final BuiltInNpcs original = this.shipped();
    assertTrue(sculpted(original).isEmpty());
    final BuiltInNpcs all = original.withSculptures();
    assertEquals(original.rules().size() + SCULPTED.size(), all.rules().size(), "No character may take the place of one from the original project");
    assertTrue(all.rules().containsAll(original.rules()));

    final var packages = new HashSet<String>();
    for(final NpcRule rule : sculpted(all)) {
      assertEquals(NpcRule.Scope.GLOBAL_APPEARANCE, rule.scope());
      final var payload = all.load(rule);
      assertEquals(rule.modelSha(), payload.profile().modelSha());
      assertEquals("glTF", new String(payload.sourceGlb(), 0, 4, StandardCharsets.US_ASCII));
      assertArrayEquals(files(rule).get("source.glb"), payload.sourceGlb());
      packages.add(rule.packageId());
    }
    assertEquals(SCULPTED, packages);

    // A folder without a rule would only make the download larger
    try(final var folders = Files.list(Path.of(BuiltInNpcs.class.getResource("sculptures/rules.json").toURI()).getParent())) {
      assertEquals(SCULPTED, new HashSet<>(folders.filter(Files::isDirectory).map(folder -> folder.getFileName().toString()).toList()));
    }
  }

  @Test
  void aDamagedSculptureIsRefused() throws IOException {
    final NpcRule rule = sculpted(this.shipped().withSculptures()).getFirst();
    assertEquals(rule.modelSha(), NpcRegistry.loadPackage(rule, files(rule)::get).profile().modelSha());
    for(final String name : List.of("manifest.json", "profile.json", "source.glb")) {
      final var damaged = files(rule);
      damaged.get(name)[damaged.get(name).length / 2] ^= 1;
      assertThrows(IOException.class, () -> NpcRegistry.loadPackage(rule, damaged::get), name);
    }
    final var other = new NpcRule(rule.id(), rule.scope(), "a".repeat(64), rule.timSha(), rule.qualifiers(), rule.packageId(), rule.packageSha());
    assertThrows(IOException.class, () -> NpcRegistry.loadPackage(other, files(rule)::get), "a model made for another character");
  }

  @Test
  void aSculptureKeepsItsPictureWithTheTexturePackOnlyInHd() throws IOException {
    final BuiltInNpcs all = this.shipped().withSculptures();
    UserNpcReplacement.activate(this.state, true, all);
    for(final NpcRule rule : sculpted(all)) {
      final var clips = all.load(rule).profile().references().stream().map(NpcAnalysisProfile.ReferenceClip::clipSha).toList();
      assertTrue(UserNpcReplacement.replacesAppearance(rule.modelSha(), rule.timSha(), clips::contains), rule.id());
    }
    UserNpcReplacement.activate(this.state, false, all);
    assertFalse(UserNpcReplacement.hasActiveRules());
  }
}
