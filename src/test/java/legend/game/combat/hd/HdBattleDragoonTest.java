package legend.game.combat.hd;

import legend.core.gpu.Rect4i;
import legend.core.renderer.InterpolationMode;
import legend.core.renderer.QueuedModelStandard;
import legend.core.renderer.Translucency;
import legend.core.tags.Tag;
import legend.game.EngineState;
import legend.game.hdactor.HdActorManifest;
import legend.game.hdactor.HdActorManifestTest;
import legend.game.hdactor.HdActorRegistry;
import legend.game.modding.events.engine.EngineStateChangeEvent;
import legend.game.types.GameState52c;
import legend.game.types.GsRVIEW2;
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

  @Test void openingHasItsOwnFileAndGeometryAndOnlyBorrowsTheNormalSlot() throws Exception {
    final var normal = this.modelDirectory("lavitz");
    final var folder = this.actor("lavitz", normal);
    final var pack = Files.createDirectories(this.root.resolve("SECT/DRGN0.BIN/123"));
    final var file = Files.createDirectories(pack.resolve("0")).resolve("1");
    Files.writeString(file, "opening");
    final var model = HdBattleCloneHookTest.singleVertexModel((short)5);
    final var parts = new legend.core.gte.ModelPart10[16];
    java.util.Arrays.fill(parts, model.modelParts_00[0]);
    model.modelParts_00 = parts;
    final String config = """
      {"scenes":[{"package":123,"file":2,"sha256":"%s","fingerprint":"%s",
        "normal":{"file":1,"parts":16,"sha256":"%s","fingerprint":"%s"}}]}
      """.formatted("a".repeat(64), "b".repeat(64), HdBattleFiles.hash(file), HdBattleFiles.fingerprint(model));
    Files.writeString(folder.resolve("dragoon-scenes.json"), config);
    final var registry = HdActorRegistry.forLaunch(List.of(folder));
    final var scene = registry.scene(pack, normal.resolveSibling("combat"));
    assertEquals(2, scene.file());
    assertEquals(1, HdBattleMod.verifiedOpening(scene, pack).file());
    assertFalse(HdBattleMod.matchesScene(scene, model));
    final var mod = this.mod(folder);
    assertNull(mod.openingBody(6, null, scene, model));
    final var body = new Body();
    mod.registerForTest(6, null, body, 1, "Lavitz");
    assertSame(body, mod.openingBody(6, null, scene, model));
    assertSame(body, mod.openingBody(6, null, scene, model));
    assertEquals(0, body.deleted);
    model.modelParts_00[0].tmd_08.vert_top_00[0].x++;
    assertNull(mod.openingBody(6, null, scene, model));
    model.modelParts_00[0].tmd_08.vert_top_00[0].x--;
    mod.loadDragoon(6, null, 1, normal, this.factory);
    assertEquals(1, body.deleted);
    assertNull(mod.openingBody(6, null, scene, model));
    end(mod);
    assertEquals(1, body.deleted);
    assertEquals(1, this.bodies.getFirst().deleted);
    Files.writeString(file, "changed");
    assertNull(HdBattleMod.verifiedOpening(scene, pack));
    Files.writeString(folder.resolve("dragoon-scenes.json"), config.replace("\"file\":1", "\"file\":2"));
    assertNull(HdActorRegistry.forLaunch(List.of(folder)).scene(pack, normal));
  }

  @Test void sceneColourHonoursNeutralFlagAndTranslucency() {
    class Draw extends QueuedModelStandard {
      final org.joml.Vector3f rgb = new org.joml.Vector3f(1);
      Translucency mode;
      Draw() { super(null, null, null, null); }
      @Override public QueuedModelStandard colour(float r, float g, float b) { this.rgb.set(r,g,b); return this; }
      @Override public QueuedModelStandard translucency(Translucency value) { this.mode = value; return this; }
    }
    final var tint = new org.joml.Vector3i(128, 64, 0);
    final var draw = new Draw();
    HdBattleBody.sceneColour(draw, 0x40, tint, false);
    assertEquals(new org.joml.Vector3f(1), draw.rgb);
    assertNull(draw.mode);
    HdBattleBody.sceneColour(draw, 0x6000_0000, tint, false);
    assertEquals(new org.joml.Vector3f(1, .5f, 0), draw.rgb);
    assertEquals(Translucency.B_MINUS_F, draw.mode);
  }

  @Test void extraPartsAreValidatedMatchedAndTranslated() throws Exception {
    final var dir = this.modelDirectory("miranda");
    final var folder = this.actor("miranda", dir);
    final var file = folder.resolve("dragoon-scenes.json");
    final var pack = Path.of("files/SECT/DRGN0.BIN/4272");
    final String hash = "a".repeat(64);
    final var onePart = HdBattleCloneHookTest.singleVertexModel((short)5);
    final var twoPart = HdBattleCloneHookTest.singleVertexModel((short)5);
    final var extra = HdBattleCloneHookTest.singleVertexModel((short)9);
    twoPart.modelParts_00 = new legend.core.gte.ModelPart10[] {extra.modelParts_00[0], onePart.modelParts_00[0]};
    final var threePart = HdBattleCloneHookTest.singleVertexModel((short)5);
    threePart.modelParts_00 = new legend.core.gte.ModelPart10[] {extra.modelParts_00[0], onePart.modelParts_00[0], onePart.modelParts_00[0]};
    final String fp = HdBattleFiles.fingerprint(twoPart);
    final String config = """
      {"scenes":[{"package":4272,"file":2,"extra_parts":[0],"sha256":"%s","fingerprint":"%s"}]}
      """.formatted(hash, fp);
    Files.writeString(file, config);
    final var parsed = HdActorRegistry.forLaunch(List.of(folder)).scene(pack, dir);
    assertNotNull(parsed);
    assertEquals(2, parsed.parts());
    assertEquals(1, parsed.actorParts());
    assertEquals(List.of(0), parsed.extraParts());
    assertEquals(1L, parsed.extraMask());
    assertArrayEquals(new int[] {1}, parsed.actorPartIndices());
    assertTrue(HdBattleMod.matchesScene(parsed, twoPart));
    assertFalse(HdBattleMod.matchesScene(parsed, onePart));
    assertFalse(HdBattleMod.matchesScene(parsed, threePart));

    final var tooMany = new ArrayList<String>();
    for(int i = 0; i < 64; i++) tooMany.add(Integer.toString(i));
    for(final String bad : List.of("[-1]", "[2]", "[0,0]", "[1,1]", "0", "[" + String.join(",", tooMany) + "]")) {
      Files.writeString(file, config.replace("[0]", bad));
      assertNull(HdActorRegistry.forLaunch(List.of(folder)).scene(pack, dir), bad);
    }

    Files.writeString(file, config.replace("[0]", "[]"));
    final var none = HdActorRegistry.forLaunch(List.of(folder)).scene(pack, dir);
    assertEquals(1, none.parts());
    assertEquals(List.of(), none.extraParts());
    assertEquals(0L, none.extraMask());

    final var moonLight = new HdActorRegistry.Scene("miranda", 4272, 2, hash, hash, 32, parsed.archive(), null, List.of(12));
    assertEquals(32, moonLight.parts());
    assertEquals(31, moonLight.actorParts());
    assertEquals(1L << 12, moonLight.extraMask());
    final int[] map = moonLight.actorPartIndices();
    assertEquals(31, map.length);
    for(int i = 0; i < 12; i++) assertEquals(i, map[i]);
    for(int i = 12; i < 31; i++) assertEquals(i + 1, map[i]);
    assertEquals(0L, moonLight.actorMask(1L << 12));
    assertEquals(1L << 11, moonLight.actorMask(1L << 11));
    assertEquals(1L << 12, moonLight.actorMask(1L << 13));
    assertEquals(1L << 30, moonLight.actorMask(1L << 31));
    assertEquals((1L << 8) | (1L << 14), moonLight.actorMask((1L << 12) | (1L << 8) | (1L << 15)));
    assertEquals(1L << 31, moonLight.actorMask(1L << 32));
    assertEquals(1L << 11, moonLight.sceneMask(1L << 11));
    assertEquals(1L << 13, moonLight.sceneMask(1L << 12));
    assertEquals(1L << 31, moonLight.sceneMask(1L << 30));
    assertEquals((1L << 2) | (1L << 3) | (1L << 4) | (1L << 13),
      moonLight.sceneMask((1L << 2) | (1L << 3) | (1L << 4) | (1L << 12)));
    final var unsorted = new HdActorRegistry.Scene("miranda", 4272, 2, hash, hash, 32, parsed.archive(), null, List.of(20, 5));
    assertEquals(List.of(5, 20), unsorted.extraParts());
    assertThrows(IllegalArgumentException.class, () -> new HdActorRegistry.Scene("miranda", 4272, 2, hash, hash, 32, parsed.archive(), null, List.of(12, 12)));
    assertThrows(IllegalArgumentException.class, () -> new HdActorRegistry.Scene("miranda", 4272, 2, hash, hash, 32, parsed.archive(), null, List.of(-1)));
    assertThrows(IllegalArgumentException.class, () -> new HdActorRegistry.Scene("miranda", 4272, 2, hash, hash, 32, parsed.archive(), null, List.of(32)));
    assertTrue(HdBattleBody.SceneBody.class.isAssignableFrom(RigBowBattleHdModel.class));
  }

  @Test void sceneBowMaskKeepsVisibleNativeBowUnlessQueuedThisDraw() throws Exception {
    final var theUnsafe = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
    theUnsafe.setAccessible(true);
    final var bow = (RigBowBattleHdModel)((sun.misc.Unsafe)theUnsafe.get(null)).allocateInstance(RigBowBattleHdModel.class);
    final var queued = RigBowBattleHdModel.class.getDeclaredField("sceneBowQueued");
    queued.setAccessible(true);

    queued.setBoolean(bow, true);
    assertEquals(0L, bow.retainedSceneMask(0L));
    assertEquals(~0L, ~bow.retainedSceneMask(0L));

    queued.setBoolean(bow, false);
    assertEquals((1L << 3) | (1L << 4), bow.retainedSceneMask(1L << 2));
    assertEquals(~((1L << 3) | (1L << 4)), ~bow.retainedSceneMask(1L << 2));

    assertEquals(RigBowBattleHdModel.BOW_MASK, bow.retainedSceneMask(0L));
    assertEquals(~RigBowBattleHdModel.BOW_MASK, ~bow.retainedSceneMask(0L));

    final HdBattleBody.SceneBody other = new HdBattleBody.SceneBody() {
      @Override public void queueScene(final Model124 model, final int flags, final org.joml.Vector3i tint) { }
      @Override public boolean matches(final Model124 model) { return true; }
      @Override public long propMask() { return RigBowBattleHdModel.BOW_MASK; }
      @Override public boolean hasProp() { return true; }
      @Override public void queue(final Model124 model, final boolean useScissor, final Rect4i scissor, final boolean propVisible) { }
      @Override public void delete() { }
    };
    assertEquals(0L, other.retainedSceneMask(0L));
    assertEquals(0L, other.retainedSceneMask(1L << 2));
  }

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

  private static final class Body implements HdBattleBody.SceneBody {
    int deleted;
    @Override public void queueScene(final Model124 model, final int flags, final org.joml.Vector3i tint) { fail("unexpected draw"); }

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

  private static final class EndState extends EngineState<EndState> {
    EndState() { super(null); }
    @Override public Tag writeSaveData(final GameState52c gameState) { return null; }
    @Override public void readSaveData(final GameState52c gameState, final Tag tag) { }
    @Override public GsRVIEW2 getCamera() { return null; }
  }

  private static void end(final HdBattleMod mod) {
    mod.stateChanged(new EngineStateChangeEvent(null, new EndState()));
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

  @Test void sevenShippedDragoonsLoadWhileKongolHaschelAndDivineFallBackSilently() throws Exception {
    final List<String> shipped = List.of("dart", "lavitz", "albert", "rose", "miranda", "shana", "meru");
    final int[] shippedCharIds = {0, 1, 5, 3, 8, 2, 6};
    final List<String> excluded = List.of("kongol", "haschel", "divine");
    final int[] excludedCharIds = {7, 4, 0};

    final List<Path> actorFolders = new ArrayList<>();
    final List<Path> shippedDirs = new ArrayList<>();
    final long[][] shippedBefore = new long[shipped.size()][];
    for(int i = 0; i < shipped.size(); i++) {
      final String form = shipped.get(i);
      shippedBefore[i] = stats(form);
      final Path dir = this.modelDirectory(form);
      shippedDirs.add(dir);
      actorFolders.add(this.actor(form, dir));
    }
    final long[][] excludedBefore = new long[excluded.size()][];
    final List<Path> excludedDirs = new ArrayList<>();
    for(int i = 0; i < excluded.size(); i++) {
      final String form = excluded.get(i);
      excludedBefore[i] = stats(form);
      excludedDirs.add(this.modelDirectory(form));
    }
    final var mod = this.mod(actorFolders.toArray(Path[]::new));

    for(int i = 0; i < shipped.size(); i++) {
      mod.loadDragoon(6 + i, null, shippedCharIds[i], shippedDirs.get(i), this.factory);
    }
    assertEquals(7, this.bodies.size());
    for(final Body body : this.bodies) {
      assertEquals(0, body.deleted);
    }
    for(int i = 0; i < shipped.size(); i++) {
      final long[] after = stats(shipped.get(i));
      assertEquals(shippedBefore[i][0] + 1, after[0], "created count for " + shipped.get(i));
      assertEquals(shippedBefore[i][1], after[1], "released count before end for " + shipped.get(i));
    }

    final List<String> warningsAndErrors = new ArrayList<>();
    final var modLogger = (org.apache.logging.log4j.core.Logger)org.apache.logging.log4j.LogManager.getLogger(HdBattleMod.class);
    final var registryLogger = (org.apache.logging.log4j.core.Logger)org.apache.logging.log4j.LogManager.getLogger(HdActorRegistry.class);
    final var appender = new org.apache.logging.log4j.core.appender.AbstractAppender(
        "dragoon-excluded-check", null, null, false, org.apache.logging.log4j.core.config.Property.EMPTY_ARRAY) {
      @Override public void append(final org.apache.logging.log4j.core.LogEvent event) {
        if(event.getLevel().isMoreSpecificThan(org.apache.logging.log4j.Level.WARN)) {
          warningsAndErrors.add(event.getLevel() + ": " + event.getMessage().getFormattedMessage());
        }
      }
    };
    appender.start();
    modLogger.addAppender(appender);
    registryLogger.addAppender(appender);
    try {
      for(int i = 0; i < excluded.size(); i++) {
        final int scriptIndex = 13 + i;
        final int charId = excludedCharIds[i];
        final Path dir = excludedDirs.get(i);
        assertDoesNotThrow(() -> mod.loadDragoon(scriptIndex, null, charId, dir, this.factory));
      }
    } finally {
      modLogger.removeAppender(appender);
      registryLogger.removeAppender(appender);
      appender.stop();
    }

    assertEquals(7, this.bodies.size());
    assertTrue(warningsAndErrors.isEmpty(), "Expected no warnings or errors for excluded Dragoons, got: " + warningsAndErrors);
    for(int i = 0; i < excluded.size(); i++) {
      final long[] after = stats(excluded.get(i));
      assertEquals(excludedBefore[i][0], after[0], "Excluded Dragoon must keep native model: " + excluded.get(i));
      assertEquals(excludedBefore[i][1], after[1], "Excluded Dragoon must not release HD body: " + excluded.get(i));
    }
    for(final Body body : this.bodies) {
      assertEquals(0, body.deleted);
    }

    end(mod);
    for(final Body body : this.bodies) {
      assertEquals(1, body.deleted);
    }
    for(int i = 0; i < shipped.size(); i++) {
      assertEquals(shippedBefore[i][1] + 1, stats(shipped.get(i))[1], "released count after end for " + shipped.get(i));
    }
  }
}
