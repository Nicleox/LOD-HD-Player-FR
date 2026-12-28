package legend.game.release;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import legend.game.hdactor.HdActorManifest;
import legend.game.hdactor.HdActorManifestTest;
import legend.game.hdactor.HdActorRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Release-catalog, hash-integrity, and fallback checks for shipped 0.3 HD Dragoons. */
final class DragoonReleaseTest {
  private static final String CATALOG = "/legend/game/release/release-catalog-v1.json";
  private static final String ACTOR_PREFIX = "assets/actors/";
  private static final Pattern SHA256 = Pattern.compile("[0-9a-f]{64}");
  private static final List<String> FIVE_FINAL_FORMS = List.of("albert", "dart", "lavitz", "miranda", "rose");
  private static final List<String> SEVEN_SHIPPED_FORMS = List.of("albert", "dart", "lavitz", "meru", "miranda", "rose", "shana");
  private static final List<String> THREE_EXCLUDED_FORMS = List.of("kongol", "haschel", "divine");

  private static JsonObject loadCatalog() throws IOException {
    try(InputStream in = DragoonReleaseTest.class.getResourceAsStream(CATALOG)) {
      assertNotNull(in, "Missing " + CATALOG);
      return JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
    }
  }

  private static String sha256(final Path file) throws Exception {
    final MessageDigest digest = MessageDigest.getInstance("SHA-256");
    digest.update(Files.readAllBytes(file));
    return HexFormat.of().formatHex(digest.digest());
  }

  private static Path writeSyntheticDragoon(final Path root, final String form, final int packId) throws Exception {
    final Path folder = HdActorManifestTest.writeActor(root.resolve(ACTOR_PREFIX + form + "-dragoon"), form + " Dragoon", 11);
    HdActorManifestTest.makeDragoon(folder, form, "a".repeat(64));
    Files.writeString(folder.resolve("dragoon-scenes.json"), """
      {"scenes":[{"package":%d,"file":0,"sha256":"%s","fingerprint":"%s"}]}
      """.formatted(packId, "b".repeat(64), "c".repeat(64)), StandardCharsets.UTF_8);
    return folder;
  }

  private static JsonObject buildSyntheticSevenCatalog(final Path root) throws Exception {
    final JsonObject catalog = new JsonObject();
    final JsonObject assets = new JsonObject();
    final JsonArray hdActors = new JsonArray();
    int packId = 4100;
    for(final String form : SEVEN_SHIPPED_FORMS) {
      final Path folder = writeSyntheticDragoon(root, form, packId++);
      final String rel = ACTOR_PREFIX + form + "-dragoon";
      hdActors.add(rel);
      for(final String file : List.of("actor.json", "body.glb", "rig.json", "dragoon-scenes.json")) {
        assets.addProperty(rel + "/" + file, sha256(folder.resolve(file)));
      }
    }
    catalog.add("assets", assets);
    catalog.add("hd_actors", hdActors);
    return catalog;
  }

  @Test
  void syntheticSevenDragoonsLoadWhileThreeExcludedAndPlayNativeStayPs1(@TempDir final Path root) throws Exception {
    final JsonObject catalog = buildSyntheticSevenCatalog(root);
    final List<Path> folders = ReleaseRuntime.verifyAssetsAndSelectActorFolders(root, catalog);
    assertEquals(7, folders.size());

    final HdActorRegistry hdRegistry = HdActorRegistry.forLaunch(folders);
    assertTrue(hdRegistry.hasDragoonActors());
    assertFalse(hdRegistry.hasBattleActors());

    int packId = 4100;
    for(final String form : SEVEN_SHIPPED_FORMS) {
      final HdActorRegistry.Actor actor = hdRegistry.dragoon(form);
      assertNotNull(actor, "Expected HD Dragoon for " + form);
      assertEquals(form, actor.manifest().dragoon());
      assertNotNull(hdRegistry.scene(Path.of("SECT/DRGN0.BIN/" + packId), Path.of("characters/" + form + "/models/dragoon")),
        "Expected Dragoon scene for " + form);
      packId++;
    }

    // Kongol, Haschel, and Divine are not shipped in 0.3 and must return null with no error.
    for(final String excluded : THREE_EXCLUDED_FORMS) {
      assertNull(hdRegistry.dragoon(excluded), "Excluded Dragoon must stay native: " + excluded);
    }

    // Play Native goes through ReleaseRuntime with HD off and must stay fully PS1 even with actors prepared.
    final Field activeField = ReleaseRuntime.class.getDeclaredField("active");
    final Field hdLaunchField = ReleaseRuntime.class.getDeclaredField("hdLaunch");
    activeField.setAccessible(true);
    hdLaunchField.setAccessible(true);
    final Object previousActive = activeField.get(null);
    final boolean previousHdLaunch = hdLaunchField.getBoolean(null);
    final ReleaseRuntime.Prepared prepared = new ReleaseRuntime.Prepared(
      root, root, Map.of(), Map.of(), null, null, null, false, null, false,
      Map.of(), Map.of(), legend.game.npc.BuiltInNpcs.NONE, folders);
    try {
      ReleaseRuntime.activate(prepared, true);
      assertEquals(7, ReleaseRuntime.actorFolders().size());
      assertTrue(HdActorRegistry.forLaunch().hasDragoonActors());

      ReleaseRuntime.activate(prepared, false);
      assertEquals(List.of(), ReleaseRuntime.actorFolders());
      final HdActorRegistry nativeRegistry = HdActorRegistry.forLaunch();
      assertFalse(nativeRegistry.hasDragoonActors());
      assertFalse(nativeRegistry.hasBattleActors());
      for(final String form : HdActorManifest.DRAGOON_FORMS) {
        assertNull(nativeRegistry.dragoon(form), "Play Native must not load Dragoon: " + form);
      }
    } finally {
      activeField.set(null, previousActive);
      hdLaunchField.setBoolean(null, previousHdLaunch);
      legend.game.npc.UserNpcReplacement.activate(root, false, legend.game.npc.BuiltInNpcs.NONE);
    }
  }

  @Test
  void wrongHashInCatalogOrTamperedActorFileIsRefused(@TempDir final Path root) throws Exception {
    final JsonObject catalog = buildSyntheticSevenCatalog(root);
    final JsonObject assets = catalog.getAsJsonObject("assets");
    final String dartPrefix = ACTOR_PREFIX + "dart-dragoon/";

    for(final String file : List.of("actor.json", "body.glb", "rig.json", "dragoon-scenes.json")) {
      final String key = dartPrefix + file;
      final String original = assets.get(key).getAsString();
      assets.addProperty(key, original.startsWith("0") ? "1" + original.substring(1) : "0" + original.substring(1));
      assertThrows(IOException.class, () -> ReleaseRuntime.verifyAssetsAndSelectActorFolders(root, catalog),
        "Wrong catalog hash must be refused for " + file);
      assets.addProperty(key, original);
    }

    // Unlisted dragoon-scenes.json on disk must also be refused.
    final String scenesKey = dartPrefix + "dragoon-scenes.json";
    final String scenesSha = assets.remove(scenesKey).getAsString();
    assertThrows(IOException.class, () -> ReleaseRuntime.verifyAssetsAndSelectActorFolders(root, catalog),
      "Unlisted dragoon-scenes.json must be refused");
    assets.addProperty(scenesKey, scenesSha);

    // Tampering body.glb on disk fails both release verification and registry hash verification.
    final Path body = root.resolve(dartPrefix + "body.glb");
    final byte[] originalBody = Files.readAllBytes(body);
    Files.writeString(body, "tampered", StandardCharsets.UTF_8);
    assertThrows(IOException.class, () -> ReleaseRuntime.verifyAssetsAndSelectActorFolders(root, catalog));
    final HdActorRegistry registry = HdActorRegistry.forLaunch(List.of(root.resolve(ACTOR_PREFIX + "dart-dragoon")));
    assertThrows(IllegalArgumentException.class, () -> registry.dragoon("dart"));
    Files.write(body, originalBody);
    assertEquals(7, ReleaseRuntime.verifyAssetsAndSelectActorFolders(root, catalog).size());
  }

  @Test
  void shippedCatalogListsExpectedDragoonsAndExcludesKongolHaschelDivine() throws Exception {
    final JsonObject catalog = loadCatalog();
    assertTrue(catalog.has("hd_actors"), "Catalog must declare hd_actors");
    final JsonArray rawActors = catalog.getAsJsonArray("hd_actors");
    final List<String> hdActors = new ArrayList<>(rawActors.size());
    final Set<String> seen = new HashSet<>();
    for(final var item : rawActors) {
      final String path = item.getAsString();
      assertTrue(seen.add(path), "Duplicate hd_actors entry: " + path);
      assertTrue(path.startsWith(ACTOR_PREFIX), "Unexpected hd_actors prefix: " + path);
      hdActors.add(path);
    }

    for(final String excluded : THREE_EXCLUDED_FORMS) {
      final String entry = ACTOR_PREFIX + excluded + "-dragoon";
      assertFalse(seen.contains(entry), "Excluded Dragoon must not be in hd_actors: " + entry);
    }
    for(final String finalForm : FIVE_FINAL_FORMS) {
      final String entry = ACTOR_PREFIX + finalForm + "-dragoon";
      assertTrue(seen.contains(entry), "Final 0.3 Dragoon missing from hd_actors: " + entry);
    }

    final JsonObject assets = catalog.getAsJsonObject("assets");
    for(final String folder : hdActors) {
      for(final String required : List.of("actor.json", "body.glb", "rig.json")) {
        final String key = folder + "/" + required;
        assertTrue(assets.has(key), "Missing catalog asset: " + key);
        assertTrue(SHA256.matcher(assets.get(key).getAsString()).matches(), "Invalid SHA-256 for " + key);
      }
      final String scenesKey = folder + "/dragoon-scenes.json";
      if(assets.has(scenesKey)) {
        assertTrue(SHA256.matcher(assets.get(scenesKey).getAsString()).matches(), "Invalid SHA-256 for " + scenesKey);
      }
    }

    for(final String key : assets.keySet()) {
      if(key.startsWith(ACTOR_PREFIX)) {
        final String[] parts = key.split("/");
        assertTrue(parts.length == 4, "Unexpected actor asset depth: " + key);
        assertTrue(seen.contains(parts[0] + "/" + parts[1] + "/" + parts[2]),
          "Actor asset not listed in hd_actors: " + key);
      }
    }

    final Path runtime = StagedPackageInput.decode(System.getProperty("m32b.package"));
    if(Boolean.getBoolean("release.expectAllSevenDragoons") || runtime != null) {
      final List<String> expectedSeven = SEVEN_SHIPPED_FORMS.stream().map(f -> ACTOR_PREFIX + f + "-dragoon").toList();
      assertEquals(expectedSeven, hdActors.stream().sorted().toList(),
        "Release catalog must list all seven 0.3 Dragoons");
    }
    if(runtime != null) {
      final Set<String> catalogActorFiles = new HashSet<>();
      for(final String key : assets.keySet()) {
        if(key.startsWith(ACTOR_PREFIX)) {
          catalogActorFiles.add(key);
          final Path file = runtime.resolve(key);
          assertTrue(Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS), "Missing staged Dragoon asset: " + key);
          assertEquals(assets.get(key).getAsString(), sha256(file), "Staged Dragoon hash mismatch: " + key);
        }
      }

      final Path actorsRoot = runtime.resolve("assets/actors");
      assertTrue(Files.isDirectory(actorsRoot, LinkOption.NOFOLLOW_LINKS), "Missing staged actors folder");
      final Set<String> diskActorFiles = new HashSet<>();
      try(Stream<Path> walk = Files.walk(actorsRoot)) {
        for(final Path entry : walk.toList()) {
          if(entry.equals(actorsRoot)) continue;
          assertFalse(Files.isSymbolicLink(entry), "Linked entry under staged actors: " + entry);
          if(Files.isDirectory(entry, LinkOption.NOFOLLOW_LINKS)) continue;
          assertTrue(Files.isRegularFile(entry, LinkOption.NOFOLLOW_LINKS), "Unexpected entry under staged actors: " + entry);
          diskActorFiles.add(runtime.relativize(entry).toString().replace('\\', '/'));
        }
      }
      assertEquals(catalogActorFiles, diskActorFiles,
        "Files on disk under assets/actors/ must match catalog entries exactly");

      final Set<String> targetForms = new HashSet<>();
      for(final String folder : hdActors) {
        final Path actorJson = runtime.resolve(folder).resolve("actor.json");
        final JsonObject manifest = JsonParser.parseString(Files.readString(actorJson, StandardCharsets.UTF_8)).getAsJsonObject();
        assertTrue(manifest.has("target") && manifest.get("target").isJsonObject(), "Missing target in " + actorJson);
        final JsonObject target = manifest.getAsJsonObject("target");
        assertTrue(target.has("dragoon") && target.get("dragoon").isJsonPrimitive(), "Missing target.dragoon in " + actorJson);
        final String form = target.get("dragoon").getAsString();
        assertFalse(THREE_EXCLUDED_FORMS.contains(form), "Excluded Dragoon target in " + actorJson + ": " + form);
        assertTrue(SEVEN_SHIPPED_FORMS.contains(form), "Unexpected Dragoon target in " + actorJson + ": " + form);
        assertEquals(ACTOR_PREFIX + form + "-dragoon", folder, "Folder name must match actor.json target in " + actorJson);
        assertTrue(targetForms.add(form), "Duplicate Dragoon target in staged actors: " + form);
      }
      assertEquals(Set.copyOf(SEVEN_SHIPPED_FORMS), targetForms, "Staged actor.json targets must match all seven shipped Dragoons");
    }
  }
}
