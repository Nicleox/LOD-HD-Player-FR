package legend.game.combat.hd;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.joml.Matrix3d;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** Pins the runtime Urobolus chain driver to the offline-qualified retarget.py calculation (53 native keys of clips 0, 1, 8, 9). */
class UrobolusChainDriverTest {
  @Test
  void coveOnlyHidesTailAndFullDrawRetainsAllFaces() throws IOException {
    assertTrue(UrobolusChainDriver.isCove(0x3f80000L));
    assertFalse(UrobolusChainDriver.isCove(0));
    assertFalse(UrobolusChainDriver.isCove(0x3f80001L));
    assertFalse(UrobolusChainDriver.isCove(-1L));
    final var driver = UrobolusChainDriver.load(resource("urobolus-rig-v1.json"));
    final int[] bones = new int[24];
    final float[] weights = new float[24];
    final String[] names = {"seg00_tail", "seg04", "seg05", "seg06", "seg07", "head"};
    for(int i = 0; i < names.length; i++) {
      bones[i * 4] = driver.bones.indexOf(names[i]);
      weights[i * 4] = 1;
    }
    // Blend across the boundary as on the skinned body.
    bones[9] = bones[12];
    weights[8] = 0.75f;
    weights[9] = 0.25f;
    final int[] faces = {0,1,2, 3,4,5, 1,2,3, 2,3,4};
    assertEquals(6, driver.partitionCove(faces, bones, weights));
    assertArrayEquals(new int[] {3,4,5, 2,3,4, 0,1,2, 1,2,3}, faces);
    assertEquals(0, driver.partitionCove(new int[] {0,1,2}, bones, weights));
    assertEquals(0, driver.partitionCove(new int[] {3,4,5, 2,3,4}, bones, weights));
  }

  private static final String RIG_SHA = "39ebde23b2f1f76bce9aa47d438abd5a88cd8ca62a9ac498445b4faff9413b27";

  private static byte[] resource(final String name) throws IOException {
    try(InputStream in = UrobolusChainDriverTest.class.getResourceAsStream(name)) {
      assertNotNull(in, name);
      return in.readAllBytes();
    }
  }

  private static Matrix3d rows(final JsonArray rows) {
    final Matrix3d m = new Matrix3d();
    for(int r = 0; r < 3; r++) {
      for(int c = 0; c < 3; c++) {
        m.set(c, r, rows.get(r).getAsJsonArray().get(c).getAsDouble());
      }
    }
    return m;
  }

  private static Vector3d vec(final JsonArray a) {
    return new Vector3d(a.get(0).getAsDouble(), a.get(1).getAsDouble(), a.get(2).getAsDouble());
  }

  private static void feed(final UrobolusChainDriver driver, final JsonObject key) {
    final JsonArray r = key.getAsJsonArray("R"), t = key.getAsJsonArray("t");
    for(int p = 0; p < UrobolusChainDriver.PARTS; p++) {
      driver.part(p, rows(r.get(p).getAsJsonArray()), vec(t.get(p).getAsJsonArray()));
    }
  }

  private static JsonObject golden() throws IOException {
    return JsonParser.parseString(new String(resource("urobolus-golden-v1.json"), StandardCharsets.UTF_8)).getAsJsonObject();
  }

  private static UrobolusChainDriver driver() throws Exception {
    final byte[] rig = resource("urobolus-rig-v1.json");
    assertEquals(RIG_SHA, HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(rig)), "test rig is the payload's rig.json");
    return UrobolusChainDriver.load(rig);
  }

  @Test
  void identityMatchesThePayloadAndTheRetailModel() throws Exception {
    final var driver = driver();
    assertEquals(UrobolusBattleHdModel.SOURCE_SHA, driver.sourceSha);
    assertEquals(UrobolusBattleHdModel.NATIVE_SHA, driver.nativeSha);
    assertEquals(22, driver.bones.size());
    final var golden = golden();
    assertEquals(driver.sourceSha, golden.get("source_sha256").getAsString());
    assertEquals(driver.nativeSha, golden.get("native_sha256").getAsString());
  }

  /** Every bone of every native key reproduces retarget.py in native model space (the space the game draws in). */
  @Test
  void everyNativeKeyMatchesTheOfflineRetarget() throws Exception {
    final var driver = driver();
    final JsonObject rig = JsonParser.parseString(new String(resource("urobolus-rig-v1.json"), StandardCharsets.UTF_8)).getAsJsonObject();
    final Matrix3d ct = rows(rig.getAsJsonArray("native_to_hd")).transpose();
    final double scale = rig.get("scale").getAsDouble();
    final Vector3d chain0 = vec(rig.getAsJsonArray("chain").get(0).getAsJsonArray());
    final JsonArray keys = golden().getAsJsonArray("keys");
    assertEquals(53, keys.size());
    // retarget.py anchors each clip's HD tail on that clip's key 0 tail tip (clips 8 and 9 sit ~13,000 units from 0 and 1);
    // the runtime anchors on the current tail tip. Both map to the same native space.
    final Vector3d reference = new Vector3d();
    double worstRotation = 0, worstPosition = 0;
    final float[] affine = new float[12];
    final Set<String> clips = new HashSet<>();
    for(final var element : keys) {
      final JsonObject key = element.getAsJsonObject();
      if(clips.add(key.get("clip").getAsString())) {
        assertEquals(0, key.get("key").getAsInt());
        driver.reset();
        feed(driver, key);
        driver.solve();
        reference.set(driver.nativeTailTip());
      }
      driver.reset();
      feed(driver, key);
      driver.solve();
      final JsonObject bones = key.getAsJsonObject("bones");
      assertEquals(21, bones.size());
      for(final String bone : bones.keySet()) {
        final JsonArray m = bones.getAsJsonArray(bone);
        final Matrix3d rot = new Matrix3d();
        final Vector3d trans = new Vector3d();
        for(int r = 0; r < 3; r++) {
          for(int c = 0; c < 3; c++) {
            rot.set(c, r, m.get(r).getAsJsonArray().get(c).getAsDouble());
          }
          trans.setComponent(r, m.get(r).getAsJsonArray().get(3).getAsDouble());
        }
        final Matrix3d expectedLinear = new Matrix3d(ct).mul(rot).scale(1 / scale);
        final Vector3d expectedOrigin = ct.transform(new Vector3d(trans).sub(chain0)).mul(1 / scale).add(reference);
        driver.nativeAffine(driver.bones.indexOf(bone), affine, 0);
        for(int r = 0; r < 3; r++) {
          for(int c = 0; c < 3; c++) {
            worstRotation = Math.max(worstRotation, Math.abs(affine[r * 4 + c] - expectedLinear.get(c, r)) * scale);
          }
          worstPosition = Math.max(worstPosition, Math.abs(affine[r * 4 + 3] - expectedOrigin.get(r)));
        }
      }
    }
    assertEquals(Set.of("0", "1", "8", "9"), clips);
    // Rotation entries are unit-scale; positions are native units (the model is about 17,000 units long; float output).
    assertTrue(worstRotation < 1e-4, "worst rotation entry error " + worstRotation);
    assertTrue(worstPosition < 2.0, "worst position error (native units) " + worstPosition);
  }

  /** Retail's last key of clip 8 mirrors spines 8-10 by 180 degrees; played in order, the runtime holds the previous key for them (REPORT.md item 7). */
  @Test
  void mirroredSpineKeyIsHeldWhenPlayedInOrder() throws Exception {
    final var driver = driver();
    final List<JsonObject> clip8 = new java.util.ArrayList<>();
    for(final var e : golden().getAsJsonArray("keys")) {
      if("8".equals(e.getAsJsonObject().get("clip").getAsString())) {
        clip8.add(e.getAsJsonObject());
      }
    }
    assertEquals(13, clip8.size());
    driver.reset();
    final String[] held = {"spine_r1", "spine_r2", "spine_r3"};
    final Matrix3d[] previous = new Matrix3d[3];
    for(int k = 0; k < clip8.size(); k++) {
      feed(driver, clip8.get(k));
      driver.solve();
      final Matrix3d headT = driver.rot[driver.bones.indexOf("head")].transpose(new Matrix3d());
      for(int s = 0; s < 3; s++) {
        final Matrix3d local = new Matrix3d(headT).mul(driver.rot[driver.bones.indexOf(held[s])]);
        if(k == clip8.size() - 1) {
          final double moved = UrobolusChainDriver.angle(previous[s], local);
          // acos near 1 resolves only to ~1e-4 rad; a missed hold moves ~180 degrees.
          assertTrue(moved < Math.toRadians(0.1), held[s] + " was not held on the mirrored key: moved " + Math.toDegrees(moved) + " degrees");
        }
        previous[s] = local;
      }
    }
    // Without the history the same key is followed (the offline golden was produced that way).
    driver.reset();
    feed(driver, clip8.get(clip8.size() - 1));
    driver.solve();
    final Matrix3d headT = driver.rot[driver.bones.indexOf("head")].transpose(new Matrix3d());
    final Matrix3d free = new Matrix3d(headT).mul(driver.rot[driver.bones.indexOf("spine_r1")]);
    assertTrue(UrobolusChainDriver.angle(previous[0], free) > Math.toRadians(90));
  }

  /**
   * The 22-part field model is the battle layout without the tongue (parts 2 and 4) at other native units. Fed a battle key
   * scaled into field units through {@link UrobolusBattleHdModel#FIELD_TO_BATTLE}, the field layout must give the battle
   * solution scaled by the same factor, for every bone of every golden key.
   */
  @Test
  void fieldLayoutIsTheBattleSolutionAtFieldUnits() throws Exception {
    final double k = UrobolusBattleHdModel.FIELD_NATIVE_PER_BATTLE;
    final JsonObject rig = JsonParser.parseString(new String(resource("urobolus-rig-v1.json"), StandardCharsets.UTF_8)).getAsJsonObject();
    final var battle = driver();
    final var field = driver().nativeLayout(rig.get("tip_behind").getAsDouble() * k, k);
    assertEquals(22, UrobolusBattleHdModel.FIELD_TO_BATTLE.length);
    assertThrows(IllegalArgumentException.class, () -> driver().nativeLayout(0, k));
    assertThrows(IllegalArgumentException.class, () -> driver().nativeLayout(14, Double.NaN));
    final float[] a = new float[12], b = new float[12];
    int checked = 0;
    for(final var element : golden().getAsJsonArray("keys")) {
      final JsonObject key = element.getAsJsonObject();
      feed(battle, key);
      final JsonArray r = key.getAsJsonArray("R"), t = key.getAsJsonArray("t");
      field.part(2, new Matrix3d(), new Vector3d());
      field.part(4, new Matrix3d(), new Vector3d());
      for(final int p : UrobolusBattleHdModel.FIELD_TO_BATTLE) {
        field.part(p, rows(r.get(p).getAsJsonArray()), vec(t.get(p).getAsJsonArray()).mul(k));
      }
      battle.solve();
      field.solve();
      for(int bone = 0; bone < battle.bones.size(); bone++) {
        battle.nativeAffine(bone, a, 0);
        field.nativeAffine(bone, b, 0);
        for(int i = 0; i < 12; i++) {
          final double tolerance = i % 4 == 3 ? 1e-3 : 1e-5;
          assertEquals(a[i] * k, b[i], tolerance + Math.abs(a[i] * k) * 1e-5, "bone " + battle.bones.get(bone) + " element " + i);
        }
        checked++;
      }
    }
    assertEquals(53 * 22, checked);
  }

  @Test
  void aTamperedRigIsRefused() throws Exception {
    final String rig = new String(resource("urobolus-rig-v1.json"), StandardCharsets.UTF_8);
    assertThrows(IOException.class, () -> UrobolusChainDriver.load(rig.replace("\"native_parts\": 24", "\"native_parts\": 23").getBytes(StandardCharsets.UTF_8)));
    assertThrows(IOException.class, () -> UrobolusChainDriver.load(rig.replace("\"mode\": \"urobolus_chain_v1\"", "\"mode\": \"source_rig_preserve_lengths\"").getBytes(StandardCharsets.UTF_8)));
    assertThrows(IOException.class, () -> UrobolusChainDriver.load(rig.replace("\"head\"", "\"skull\"").getBytes(StandardCharsets.UTF_8)));
    assertThrows(IOException.class, () -> UrobolusChainDriver.load("{}".getBytes(StandardCharsets.UTF_8)));
  }

  /** Every built-in enemy is activated by its own catalog property and identified by its own retail archive model. */
  @Test
  void enemiesAreIndependentlyActivated() {
    final var ids = new HashSet<Integer>();
    final var properties = new HashSet<String>();
    final var archives = new HashSet<String>();
    for(final var enemy : HdBattleMod.ENEMIES) {
      assertTrue(ids.add(enemy.monsterId()));
      assertTrue(properties.add(enemy.activation()));
      assertTrue(archives.add(enemy.archive()));
      assertTrue(enemy.nativeSha().matches("[0-9a-f]{64}"));
      assertFalse(enemy.configured(), enemy.label() + " is active without its catalog property");
    }
    assertEquals(Set.of(265, 267, 332), ids);
    final var urobolus = HdBattleMod.enemy(332);
    assertEquals("Urobolus", urobolus.label());
    assertEquals("3469", urobolus.archive());
    assertEquals("urobolus.battle.hdAssets", urobolus.activation());
    assertEquals(UrobolusBattleHdModel.NATIVE_SHA, urobolus.nativeSha());
    assertNull(HdBattleMod.enemy(268), "Dragoon Doel is not replaced");
  }
}
