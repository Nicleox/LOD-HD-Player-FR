package legend.game.combat.hd;

import legend.core.gpu.Rect4i;
import legend.core.renderer.InterpolationMode;
import legend.game.hdactor.HdActorManifest;
import legend.game.hdactor.HdActorManifestTest;
import legend.game.hdactor.HdActorRegistry;
import legend.game.modding.events.battle.BattleEndedEvent;
import legend.game.types.Model124;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.*;

/** Which form is picked, how often an HD Dragoon body is created and released, and that every bad input keeps the original. */
class HdBattleDragoonTest {
  @TempDir Path root;

  @Test void sceneNeedsConfiguredPackageOwnerAndOrderedGeometry() throws Exception {
    final var dir = this.modelDirectory("lavitz");
    final var folder = this.actor("lavitz", dir);
    final var file = folder.resolve("dragoon-scenes.json");
    final var pack = Path.of("files/SECT/DRGN0.BIN/123");
    final String hash = "a".repeat(64);
    final String config = """
      {"scenes":[{"package":123,"file":2,"sha256":"%s","fingerprint":"%s"}]}
      """.formatted(hash, hash);
    Files.writeString(file, config);
    final var registry = HdActorRegistry.forLaunch(List.of(folder));
    assertNull(registry.scene(pack.resolveSibling("124"), dir));
    assertNull(registry.scene(pack, this.modelDirectory("albert")));
    final var scene = registry.scene(pack, dir.resolveSibling("combat"));
    assertEquals(scene, registry.scene(pack, dir));
    assertEquals(2, scene.file());
    final var model = HdBattleCloneHookTest.singleVertexModel((short)5);
    assertFalse(HdBattleMod.matchesScene(scene, model));
    final var alternate = new HdActorRegistry.Scene("lavitz", 123, 2, hash, HdBattleFiles.fingerprint(model), 1, scene.archive());
    assertTrue(HdBattleMod.matchesScene(alternate, model));
    model.modelParts_00[0].tmd_08.vert_top_00[0].x++;
    assertFalse(HdBattleMod.matchesScene(alternate, model));
    Files.writeString(file, config.replace(hash, "bad"));
    final var invalid = HdActorRegistry.forLaunch(List.of(folder));
    assertNull(invalid.scene(pack, dir));
    assertNotNull(invalid.dragoon("lavitz"));
  }

  @Test void preloadNeverWaitsAndCancellationBeforeDecodeCannotConstruct() {
    final var future = new java.util.concurrent.CompletableFuture<DragoonPreload.Decoded>();
    final var load = new DragoonPreload(future);
    assertNull(load.advance((actor, textures) -> fail()));
    load.close();
    future.complete(new DragoonPreload.Decoded(null));
    assertNull(load.advance((actor, textures) -> fail()));
  }

  @Test void cancellationAndTransferHaveExactlyOneOwner() {
    for(final boolean transfer : List.of(true, false)) {
      final var body = new Body();
      final var load = new DragoonPreload(java.util.concurrent.CompletableFuture.completedFuture(new DragoonPreload.Decoded(null)));
      assertSame(body, load.advance((actor, textures) -> body));
      assertSame(body, load.advance((actor, textures) -> fail()));
      if(transfer) {
        assertSame(body, load.take());
        assertEquals(0, body.deleted);
        body.delete();
      }
      load.close();
      assertNull(load.take());
      assertEquals(1, body.deleted);
    }
  }

  private static final class Body implements HdBattleBody {
    int deleted;

    @Override public boolean matches(final Model124 model) { return true; }
    @Override public long propMask() { return 0; }
    @Override public boolean hasProp() { return false; }
    @Override public void queue(final Model124 model, final boolean useScissor, final Rect4i scissor, final boolean propVisible) { }
    @Override public void delete() { this.deleted++; }
  }

  private final List<Body> bodies = new ArrayList<>();
  private final Function<HdActorRegistry.Actor, HdBattleBody> factory = actor -> {
    final var body = new Body();
    this.bodies.add(body);
    return body;
  };

  private static final HdBattleMod.CloneQueue QUEUE = new HdBattleMod.CloneQueue() {
    @Override public int interpolationMark() { return 0; }
    @Override public void tagInterpolation(final int mark, final Object key, final InterpolationMode mode) { }
    @Override public void renderInterpolated(final Object key, final InterpolationMode mode, final Runnable action) { action.run(); }
  };

  private Path modelDirectory(final String form) throws IOException {
    final Path dir = Files.createDirectories(this.root.resolve("files/characters/" + form + "/models/dragoon"));
    Files.writeString(dir.resolve("32"), "original " + form);
    return dir;
  }

  private Path actor(final String form, final Path modelDirectory) throws Exception {
    final Path folder = HdActorManifestTest.writeActor(this.root.resolve("actor-" + form), form, 11);
    final String sha = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(modelDirectory.resolve("32"))));
    HdActorManifestTest.makeDragoon(folder, form, sha);
    return folder;
  }

  private HdBattleMod mod(final Path... actorFolders) {
    return new HdBattleMod(index -> null, QUEUE, HdActorRegistry.forLaunch(List.of(actorFolders)));
  }

  private static long[] stats(final String form) {
    return HdBattleMod.DRAGOON_STATS.computeIfAbsent("Dragoon " + form, k -> new long[4]).clone();
  }

  private static void end(final HdBattleMod mod) {
    mod.ended(new BattleEndedEvent(null, null));
  }

  @Test void formComesFromTheDirectoryTheGameLoads() {
    for(final String form : HdActorManifest.DRAGOON_FORMS) {
      assertEquals(form, HdBattleMod.dragoonForm(Path.of("some", "files", "characters", form, "models", "dragoon")));
    }
    assertEquals("divine", HdBattleMod.dragoonForm(Path.of("characters/divine/models/dragoon")));
    for(final String other : List.of("characters/lavitz/models/combat", "characters/lavitz/textures/dragoon", "characters/teo/models/dragoon", "lavitz/models/dragoon", "dragoon", "mods/lavitz/models/dragoon")) {
      assertNull(HdBattleMod.dragoonForm(Path.of(other)), other);
    }
  }

  @Test void eachBodyIsCreatedAndReleasedExactlyOnce() throws Exception {
    final Path dir = this.modelDirectory("lavitz");
    final var mod = this.mod(this.actor("lavitz", dir));
    final long[] before = stats("lavitz");

    mod.loadDragoon(7, null, 1, dir, this.factory);
    assertEquals(1, this.bodies.size());
    assertEquals(0, this.bodies.get(0).deleted);

    // The same slot loading again (a second transformation) releases the old body first
    mod.loadDragoon(7, null, 1, dir, this.factory);
    assertEquals(2, this.bodies.size());
    assertEquals(1, this.bodies.get(0).deleted);
    assertEquals(0, this.bodies.get(1).deleted);

    end(mod);
    end(mod);
    assertEquals(1, this.bodies.get(0).deleted);
    assertEquals(1, this.bodies.get(1).deleted);
    assertEquals(before[0] + 2, stats("lavitz")[0]);
    assertEquals(before[1] + 2, stats("lavitz")[1]);
  }

  @Test void aFormWithoutAnActorStaysNativeAndReleasesWhatWasThere() throws Exception {
    final Path lavitz = this.modelDirectory("lavitz");
    final var mod = this.mod(this.actor("lavitz", lavitz));
    mod.loadDragoon(6, null, 0, this.modelDirectory("dart"), this.factory);
    mod.loadDragoon(6, null, 0, this.modelDirectory("divine"), this.factory);
    mod.loadDragoon(6, null, 5, this.root.resolve("files/characters/albert/models/combat"), this.factory);
    assertEquals(0, this.bodies.size());

    mod.loadDragoon(6, null, 1, lavitz, this.factory);
    mod.loadDragoon(6, null, 5, this.modelDirectory("albert"), this.factory);
    assertEquals(1, this.bodies.size());
    assertEquals(1, this.bodies.get(0).deleted);
  }

  @Test void aDifferentOrMissingOriginalModelKeepsTheOriginal() throws Exception {
    final Path dir = this.modelDirectory("lavitz");
    final var mod = this.mod(this.actor("lavitz", dir));
    Files.writeString(dir.resolve("32"), "changed");
    mod.loadDragoon(7, null, 1, dir, this.factory);
    Files.delete(dir.resolve("32"));
    mod.loadDragoon(7, null, 1, dir, this.factory);
    assertEquals(0, this.bodies.size());
  }

  @Test void aFailingBodyKeepsTheOriginalIncludingOutOfMemory() throws Exception {
    final Path dir = this.modelDirectory("lavitz");
    final var mod = this.mod(this.actor("lavitz", dir));
    final long[] before = stats("lavitz");
    assertDoesNotThrow(() -> mod.loadDragoon(7, null, 1, dir, actor -> { throw new IllegalStateException("no shader"); }));
    assertDoesNotThrow(() -> mod.loadDragoon(7, null, 1, dir, actor -> { throw new OutOfMemoryError("test"); }));
    end(mod);
    assertEquals(before[0], stats("lavitz")[0]);
    assertEquals(before[1], stats("lavitz")[1]);
  }

  @Test void aDamagedActorFileKeepsTheOriginal() throws Exception {
    final Path dir = this.modelDirectory("lavitz");
    final Path actor = this.actor("lavitz", dir);
    final var mod = this.mod(actor);
    Files.writeString(actor.resolve("body.glb"), "bad");
    assertDoesNotThrow(() -> mod.loadDragoon(7, null, 1, dir, this.factory));
    assertEquals(0, this.bodies.size());
  }
}
