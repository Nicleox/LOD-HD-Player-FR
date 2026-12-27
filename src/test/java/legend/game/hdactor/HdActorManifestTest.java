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

  public static Path writeActor(final Path folder, final String label, final int monsterId) throws Exception {
    final Path dir = Files.createDirectories(folder);
    final byte[] glb = HdActorGlbTest.fixture();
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
