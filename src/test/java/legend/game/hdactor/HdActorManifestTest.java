package legend.game.hdactor;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

public class HdActorManifestTest {
  @TempDir Path root;

  private static String hash(final byte[] data) throws Exception {
    return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
  }

  private Path actor(final String label) throws Exception {
    return writeActor(this.root.resolve(label), label, 11);
  }

  private Path actor(final String label, final byte[] glb) throws Exception {
    return writeActor(this.root.resolve(label), label, 11, glb);
  }

  public static Path writeActor(final Path folder, final String label, final int monsterId) throws Exception {
    return writeActor(folder, label, monsterId, HdActorGlbTest.fixture());
  }

  private static Path writeActor(final Path folder, final String label, final int monsterId, final byte[] glb) throws Exception {
    final Path dir = Files.createDirectories(folder);
    final byte[] rig = """
      {"mode":"flat_parts_v1","native_parts":1,"source_scale":1,"source_axis_diagonal":[1,1,1],
       "source_offset":[0,0,0],"reference_raw_xyz_translation":[[0,0,0,0,0,0]]}
      """.getBytes();
    Files.write(dir.resolve("body.glb"), glb);
    Files.write(dir.resolve("rig.json"), rig);
    Files.writeString(dir.resolve("actor.json"), """
      {"schema":"lod-hd-actor-v1","domain":"battle","id":"test","label":"%s",
       "target":{"archive":"123","monster_id":%d,"native_parts":1,"native_fingerprint":"%s","native_archive_sha256":"%s"},
       "mesh":{"glb":"body.glb","glb_sha256":"%s","pbr":true,"backface_culling":false},
       "driver":{"tier":"flat_parts","rig_file":"rig.json","rig_sha256":"%s"}}
      """.formatted(label, monsterId, hash(glb), hash(glb), hash(glb), hash(rig)));
    return dir;
  }

  @Test void strictIdentityAndPaths() throws Exception {
    final String source = Files.readString(this.actor("valid").resolve("actor.json"));
    for(final String bad : List.of("../body", "C:/body", "a/b", "..", "file:body")) {
      assertThrows(IllegalArgumentException.class, () -> HdActorManifest.parse(source.replace("body.glb", bad).getBytes()));
    }
    for(final String key : List.of("schema", "archive", "native_archive_sha256", "native_fingerprint", "monster_id", "native_parts")) {
      assertThrows(IllegalArgumentException.class, () -> HdActorManifest.parse(source.replace(key, "unknown").getBytes()));
    }
    assertThrows(IllegalArgumentException.class, () -> HdActorManifest.parse(source.replace("flat_parts", "chain").getBytes()));
    assertThrows(IllegalArgumentException.class, () -> HdActorManifest.parse(source.replace("11,", "11, \"monster_id\":12,").getBytes()));
  }

  @Test void userOverridesCatalogAndVerifiedAssetIsCached() throws Exception {
    final var registry = new HdActorRegistry();
    registry.scan(List.of(this.actor("builtin")));
    assertEquals("builtin", registry.battle(11).manifest().label());
    registry.scan(List.of(this.actor("user")));
    assertEquals("user", registry.battle(11).manifest().label());
    assertSame(registry.battle(11), registry.battle(11));
    assertNull(registry.battle(12));
  }

  private static String glowing(final String source, final String value) {
    return source.replace("\"domain\"", "\"additive_materials\":" + value + ",\"domain\"");
  }

  @Test void additiveMaterialsAreOptionalAndStrict() throws Exception {
    final String source = Files.readString(this.actor("parse").resolve("actor.json"));
    assertEquals(List.of(), HdActorManifest.parse(source.getBytes()).additiveMaterials());
    assertEquals(List.of(), HdActorManifest.parse(glowing(source, "[]").getBytes()).additiveMaterials());
    assertEquals(List.of("wing_a", "wing b"), HdActorManifest.parse(glowing(source, "[\"wing_a\",\"wing b\"]").getBytes()).additiveMaterials());
    for(final String bad : List.of("[\"a\",\"a\"]", "[\"\"]", "[\" \"]", "[1]", "[[\"a\"]]", "\"a\"", "{}", "[\"a\\n\"]", "[\"" + "a".repeat(129) + "\"]")) {
      assertThrows(IllegalArgumentException.class, () -> HdActorManifest.parse(glowing(source, bad).getBytes()), bad);
    }
  }

  @Test void additiveNamesMustPickOneDrawnMaterial() throws Exception {
    // Materials membrane, rib, twin, twin and spare: the first four are drawn, spare is not
    final byte[] glb = HdActorGlbTest.materialFixture(4, "membrane", "rib", "twin", "twin", "spare");
    int id = 0;
    for(final var entry : Map.of("missing", false, "twin", false, "spare", false, "Membrane", false, "membrane", true, "rib", true).entrySet()) {
      final Path folder = this.actor("named" + id++, glb);
      final Path settings = folder.resolve("actor.json");
      Files.writeString(settings, glowing(Files.readString(settings), "[\"" + entry.getKey() + "\"]"));
      final var registry = new HdActorRegistry();
      registry.scan(List.of(folder));
      if(entry.getValue()) {
        assertEquals(List.of(entry.getKey()), registry.battle(11).manifest().additiveMaterials());
      } else {
        assertThrows(IllegalArgumentException.class, () -> registry.battle(11), entry.getKey());
      }
    }
  }

  /** Turns a written enemy actor into a Dragoon actor for one form */
  public static void makeDragoon(final Path folder, final String form, final String modelSha) throws Exception {
    final Path settings = folder.resolve("actor.json");
    Files.writeString(settings, Files.readString(settings)
      .replace("lod-hd-actor-v1", "lod-hd-actor-v2")
      .replaceFirst("\"archive\":\"123\",\"monster_id\":\\d+", "\"dragoon\":\"" + form + "\"")
      .replaceFirst("\"native_archive_sha256\":\"[0-9a-f]{64}\"", "\"native_model_sha256\":\"" + modelSha + "\""));
  }

  @Test void dragoonTargetsAreVersionTwoOnly() throws Exception {
    final String enemy = Files.readString(this.actor("enemy").resolve("actor.json"));
    assertNull(HdActorManifest.parse(enemy.getBytes()).dragoon());
    final Path folder = this.actor("dragoon");
    makeDragoon(folder, "divine", "a".repeat(64));
    final String source = Files.readString(folder.resolve("actor.json"));
    final var parsed = HdActorManifest.parse(source.getBytes());
    assertEquals("divine", parsed.dragoon());
    assertEquals(-1, parsed.monsterId());
    assertEquals("a".repeat(64), parsed.archiveSha());
    for(final String bad : List.of(source.replace("lod-hd-actor-v2", "lod-hd-actor-v1"), source.replace("lod-hd-actor-v2", "lod-hd-actor-v3"),
        source.replace("divine\",", "teo\","), source.replace("\"dragoon\":", "\"monster_id\":1,\"dragoon\":"),
        source.replace("native_model_sha256", "native_archive_sha256"), enemy.replace("lod-hd-actor-v1", "lod-hd-actor-v2"))) {
      assertThrows(IllegalArgumentException.class, () -> HdActorManifest.parse(bad.getBytes()), bad);
    }
  }

  @Test void dragoonAndEnemyActorsAreKeptApartAndDuplicatesKeepTheOriginal() throws Exception {
    final Path enemy = this.actor("enemy");
    final Path lavitz = this.actor("lavitz");
    makeDragoon(lavitz, "lavitz", "a".repeat(64));
    final var registry = new HdActorRegistry();
    assertFalse(registry.hasDragoonActors());
    registry.scan(List.of(enemy, lavitz));
    assertTrue(registry.hasBattleActors());
    assertTrue(registry.hasDragoonActors());
    assertEquals("enemy", registry.battle(11).manifest().label());
    assertEquals("lavitz", registry.dragoon("lavitz").manifest().label());
    assertNull(registry.dragoon("albert"));

    final Path second = this.actor("second");
    makeDragoon(second, "lavitz", "a".repeat(64));
    registry.scan(List.of(lavitz, second));
    assertThrows(java.io.IOException.class, () -> registry.dragoon("lavitz"));
  }

  @Test void tamperingEitherInputFailsClosed() throws Exception {
    for(final String file : List.of("body.glb", "rig.json")) {
      final var registry = new HdActorRegistry();
      final Path folder = this.actor(file);
      registry.scan(List.of(folder));
      Files.writeString(folder.resolve(file), "bad");
      assertThrows(IllegalArgumentException.class, () -> registry.battle(11));
    }
  }
}
