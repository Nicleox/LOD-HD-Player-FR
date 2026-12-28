package legend.game.combat.hd;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import legend.core.gte.GsCOORDINATE2;
import legend.core.gte.MV;
import legend.core.gte.ModelPart10;
import legend.game.submap.fieldparty.FieldPartyRigSkin;
import legend.game.types.Model124;
import org.joml.Matrix3f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HdCapeSwayTest {
  private static final float DT = 0.05f;
  private static final float SEG = 100.0f;
  private static final int JOINTS = 5;

  private static HdCapeSway.Chain makeChain(
    final Vector3f restDir,
    final float gravity,
    final float damping,
    final float stiffness,
    final float nativeInfluence,
    final float bendDeg,
    final float turnDeg,
    final int substeps,
    final float jumpDistance,
    final int capsuleCount
  ) {
    final float[] lens = new float[JOINTS];
    final Vector3f[] dirs = new Vector3f[JOINTS];
    for(int i = 0; i < JOINTS; i++) {
      lens[i] = SEG;
      dirs[i] = new Vector3f(restDir).normalize();
    }
    return new HdCapeSway.Chain(
      lens,
      dirs,
      new Vector3f(0.0f, 0.0f, -1.0f),
      new Vector3f(1.0f, 0.0f, 0.0f),
      gravity,
      damping,
      stiffness,
      nativeInfluence,
      (float)Math.toRadians(bendDeg),
      (float)Math.toRadians(turnDeg),
      substeps,
      jumpDistance,
      capsuleCount
    );
  }

  private static float angleBetween(final Vector3f a, final Vector3f b) {
    final float dot = Math.max(-1.0f, Math.min(1.0f, a.dot(b)));
    return (float)Math.acos(dot);
  }

  @TempDir Path tempDir;

  private static Vector3f[] drawnPositions(final HdCapeSway.Chain chain) {
    final int n = chain.segmentCount();
    final Vector3f[] drawn = new Vector3f[n + 1];
    drawn[0] = chain.point(0);
    for(int i = 0; i < n; i++) {
      drawn[i + 1] = new Vector3f(drawn[i]).fma(chain.segmentLength(i), chain.direction(i));
    }
    return drawn;
  }

  private FieldPartyRigSkin makeSmallRig() throws Exception {
    final int joints = 40;
    final JsonObject rig = JsonParser.parseString("""
      {"version":3,"mode":"source_rig_preserve_lengths","source_sha256":"test","native_parts":4,"scale":1.0,
       "hips_part":0,"native_hips_reference":[0,0,0],"root_target":[0,0,0],
       "joint_names":[],"parents":[],"source_pivots":[],"native_drivers":[],"rotation_bases":[]}
      """).getAsJsonObject();
    final JsonArray names = rig.getAsJsonArray("joint_names");
    final JsonArray parents = rig.getAsJsonArray("parents");
    final JsonArray pivots = rig.getAsJsonArray("source_pivots");
    final JsonArray drivers = rig.getAsJsonArray("native_drivers");
    final JsonArray bases = rig.getAsJsonArray("rotation_bases");
    final JsonArray identity = JsonParser.parseString("[[1,0,0],[0,1,0],[0,0,1]]").getAsJsonArray();
    for(int j = 0; j < joints; j++) {
      final String name = switch(j) {
        case 0 -> "Hips";
        case 1 -> "Spine2";
        case 2 -> "Cape1";
        case 3 -> "Cape2";
        case 4 -> "Cape3";
        default -> "J" + j;
      };
      final int parent = switch(j) {
        case 0 -> -1;
        case 1 -> 0;
        case 2 -> 1;
        case 3 -> 2;
        case 4 -> 3;
        default -> 0;
      };
      final String pivot = switch(j) {
        case 0 -> "[0,0,0]";
        case 1 -> "[0,-1,0]";
        case 2 -> "[0,-1,-0.2]";
        case 3 -> "[0,-2,-0.2]";
        case 4 -> "[0,-3,-0.2]";
        default -> "[" + (j * 0.1f) + ",0,0]";
      };
      names.add(name);
      parents.add(parent);
      pivots.add(JsonParser.parseString(pivot));
      drivers.add(0);
      bases.add(identity);
    }
    Files.writeString(this.tempDir.resolve("bind.json"), rig.toString());
    Files.write(this.tempDir.resolve("native-weights.bin"), ByteBuffer.allocate(20).order(ByteOrder.LITTLE_ENDIAN)
      .putInt(0x52574754).putInt(1).putInt(0).putInt(4).putInt(joints).array());
    return new FieldPartyRigSkin(new float[0], this.tempDir, "test");
  }

  private static Model124 makeModel(final int parts) {
    final Model124 model = new Model124("test");
    model.modelParts_00 = new ModelPart10[parts];
    for(int j = 0; j < parts; j++) {
      final ModelPart10 part = model.modelParts_00[j] = new ModelPart10();
      part.coord2_04 = new GsCOORDINATE2();
      part.coord2_04.coord.identity();
      part.coord2_04.coord.transfer.zero();
    }
    return model;
  }

  private static float distanceToSegment(final Vector3f p, final Vector3f a, final Vector3f b) {
    final Vector3f ab = new Vector3f(b).sub(a);
    final float lenSq = ab.lengthSquared();
    final float t = lenSq > 1.0e-8f ? Math.max(0.0f, Math.min(1.0f, new Vector3f(p).sub(a).dot(ab) / lenSq)) : 0.0f;
    return new Vector3f(a).fma(t, ab).distance(p);
  }

  @Test
  void noMovementWhenStillAtHangingRest() {
    // PS1 +Y is down, so a chain hanging straight down stays still with zero drift.
    final HdCapeSway.Chain chain = makeChain(new Vector3f(0.0f, 1.0f, 0.0f), 981.0f, 4.0f, 18.0f, 0.0f, 35.0f, 30.0f, 4, 300.0f, 0);
    final Matrix3f id = new Matrix3f();
    final Vector3f anchor = new Vector3f(0.0f, 0.0f, 0.0f);
    assertFalse(chain.update(1, false, DT, anchor, id, null, null));
    final Vector3f[] initial = new Vector3f[JOINTS + 1];
    for(int i = 0; i <= JOINTS; i++) {
      initial[i] = chain.point(i);
    }
    for(int step = 2; step <= 40; step++) {
      assertTrue(chain.update(step, false, DT, anchor, id, null, null));
      for(int i = 0; i <= JOINTS; i++) {
        assertEquals(0.0f, initial[i].distance(chain.point(i)), 1.0e-3f);
      }
    }
  }

  @Test
  void angledRestSettlesAndStopsMoving() {
    final Vector3f rest = new Vector3f(0.0f, 0.94f, -0.34f).normalize();
    final HdCapeSway.Chain chain = makeChain(rest, 981.0f, 5.0f, 18.0f, 0.0f, 35.0f, 30.0f, 4, 300.0f, 0);
    final Matrix3f id = new Matrix3f();
    final Vector3f anchor = new Vector3f();
    chain.update(1, false, DT, anchor, id, null, null);
    for(int step = 2; step <= 80; step++) {
      chain.update(step, false, DT, anchor, id, null, null);
    }
    final Vector3f before = chain.point(JOINTS);
    chain.update(81, false, DT, anchor, id, null, null);
    final Vector3f after = chain.point(JOINTS);
    assertTrue(before.distance(after) < 0.05f, "cape should settle, delta=" + before.distance(after));
    assertTrue(chain.point(JOINTS).z <= 1.0e-3f, "cape must stay on the back side");
    assertTrue(chain.point(JOINTS).y > 0.0f, "gravity (+Y down) keeps cape hanging down");
  }

  @Test
  void trailsBehindWhenRootMovesForward() {
    final HdCapeSway.Chain chain = makeChain(new Vector3f(0.0f, 1.0f, 0.0f), 981.0f, 3.0f, 12.0f, 0.0f, 45.0f, 30.0f, 4, 300.0f, 0);
    final Matrix3f id = new Matrix3f();
    final Vector3f anchor = new Vector3f();
    chain.update(1, false, DT, anchor, id, null, null);
    for(int step = 2; step <= 8; step++) {
      anchor.z += 20.0f; // moving forward (+Z), back is -Z
      chain.update(step, false, DT, anchor, id, null, null);
    }
    assertTrue(chain.point(JOINTS).z < anchor.z - 5.0f, "tip should trail behind moving anchor");
    assertTrue(chain.point(JOINTS).y > anchor.y, "cape should still hang downward");
  }

  @Test
  void neverEntersCapsuleOrFrontOfBack() {
    final HdCapeSway.Chain chain = makeChain(new Vector3f(0.0f, 0.98f, -0.2f).normalize(), 981.0f, 4.0f, 18.0f, 0.0f, 45.0f, 45.0f, 4, 300.0f, 1);
    final Matrix3f id = new Matrix3f();
    final Vector3f anchor = new Vector3f(0.0f, 0.0f, -10.0f);
    final HdCapeSway.CapsuleWorld torso = new HdCapeSway.CapsuleWorld(
      new Vector3f(0.0f, 20.0f, 0.0f),
      new Vector3f(0.0f, 420.0f, 0.0f),
      80.0f,
      true
    );
    final HdCapeSway.CapsuleWorld[] capsules = {torso};
    chain.update(1, false, DT, anchor, id, null, capsules);
    for(int step = 2; step <= 20; step++) {
      // Pull aggressively backward across torso to force capsule & back-plane contact.
      anchor.z -= 15.0f;
      torso.a.z -= 15.0f;
      torso.b.z -= 15.0f;
      chain.update(step, false, DT, anchor, id, null, capsules);
      final Vector3f[] drawn = drawnPositions(chain);
      for(int i = 1; i <= JOINTS; i++) {
        final Vector3f pt = chain.point(i);
        final float d = distanceToSegment(pt, torso.a, torso.b);
        assertTrue(d >= torso.radius - 0.1f, "joint " + i + " entered capsule: " + d);
        assertTrue(pt.z <= anchor.z + 0.1f, "joint " + i + " crossed in front of back plane");
        assertEquals(0.0f, pt.distance(drawn[i]), 1.0e-3f, "joint " + i + " diverged from drawn chain");
        final float drawnDist = distanceToSegment(drawn[i], torso.a, torso.b);
        assertTrue(drawnDist >= torso.radius - 0.1f, "drawn joint " + i + " entered capsule: " + drawnDist);
        assertTrue(drawn[i].z <= anchor.z + 0.1f, "drawn joint " + i + " crossed in front of back plane");
      }
    }
  }

  @Test
  void bendAndTurnLimitsAndBoneLengthsHold() {
    final float bendDeg = 20.0f;
    final float turnDeg = 15.0f;
    final HdCapeSway.Chain chain = makeChain(new Vector3f(0.0f, 1.0f, 0.0f), 981.0f, 1.0f, 10.0f, 1.0f, bendDeg, turnDeg, 4, 500.0f, 0);
    final Matrix3f id = new Matrix3f();
    final Vector3f anchor = new Vector3f();
    // Request a violent 90-degree native flare immediately.
    final Vector3f[] flare = new Vector3f[JOINTS];
    for(int i = 0; i < JOINTS; i++) {
      flare[i] = new Vector3f(0.0f, 0.0f, -1.0f);
    }
    chain.update(1, false, DT, anchor, id, flare, null);
    final Vector3f[] prevDirs = new Vector3f[JOINTS];
    for(int i = 0; i < JOINTS; i++) {
      prevDirs[i] = chain.direction(i);
    }
    final float bendRad = (float)Math.toRadians(bendDeg) + 1.0e-3f;
    final float turnRad = (float)Math.toRadians(turnDeg) + 1.0e-3f;
    for(int step = 2; step <= 25; step++) {
      anchor.z += (step % 2 == 0) ? 40.0f : -40.0f;
      chain.update(step, false, DT, anchor, id, flare, null);
      for(int i = 0; i < JOINTS; i++) {
        final Vector3f curDir = chain.direction(i);
        assertTrue(angleBetween(prevDirs[i], curDir) <= turnRad, "turn limit exceeded at step " + step + " joint " + i);
        if(i > 0) {
          assertTrue(angleBetween(chain.direction(i - 1), curDir) <= bendRad, "bend limit exceeded at step " + step + " joint " + i);
        }
        assertEquals(SEG, chain.point(i).distance(chain.point(i + 1)), 0.01f, "segment length changed");
        prevDirs[i] = curDir;
      }
    }
  }

  @Test
  void bendAndTurnLimitsAndBoneLengthsHoldWithCapsuleContact() {
    final float bendDeg = 20.0f;
    final float turnDeg = 15.0f;
    final HdCapeSway.Chain chain = makeChain(new Vector3f(0.0f, 1.0f, 0.0f), 981.0f, 1.0f, 10.0f, 1.0f, bendDeg, turnDeg, 4, 500.0f, 1);
    final Matrix3f id = new Matrix3f();
    final Vector3f anchor = new Vector3f(0.0f, 0.0f, -10.0f);
    // Radius 40 cannot be cleared on step 2 (15 deg turn reaches z = -35.88), then clears at 20 deg (z = -44.20).
    final HdCapeSway.CapsuleWorld torso = new HdCapeSway.CapsuleWorld(
      new Vector3f(0.0f, 20.0f, 0.0f),
      new Vector3f(0.0f, 420.0f, 0.0f),
      40.0f,
      true
    );
    final HdCapeSway.CapsuleWorld[] capsules = {torso};
    final Vector3f[] flare = new Vector3f[JOINTS];
    for(int i = 0; i < JOINTS; i++) {
      flare[i] = new Vector3f(0.0f, 0.0f, -1.0f);
    }
    chain.update(1, false, DT, anchor, id, flare, capsules);
    final Vector3f[] prevDirs = new Vector3f[JOINTS];
    for(int i = 0; i < JOINTS; i++) {
      prevDirs[i] = chain.direction(i);
    }
    final float bendRad = (float)Math.toRadians(bendDeg) + 1.0e-3f;
    final float turnRad = (float)Math.toRadians(turnDeg) + 1.0e-3f;
    for(int step = 2; step <= 25; step++) {
      final float dz = (step % 2 == 0) ? 40.0f : -40.0f;
      anchor.z += dz;
      torso.a.z += dz;
      torso.b.z += dz;
      chain.update(step, false, DT, anchor, id, flare, capsules);
      final Vector3f[] drawn = drawnPositions(chain);
      for(int i = 0; i < JOINTS; i++) {
        final Vector3f curDir = chain.direction(i);
        assertTrue(angleBetween(prevDirs[i], curDir) <= turnRad, "turn limit exceeded at step " + step + " joint " + i);
        if(i > 0) {
          assertTrue(angleBetween(chain.direction(i - 1), curDir) <= bendRad, "bend limit exceeded at step " + step + " joint " + i);
        }
        assertEquals(SEG, chain.point(i).distance(chain.point(i + 1)), 0.01f, "segment length changed");
        assertEquals(0.0f, chain.point(i + 1).distance(drawn[i + 1]), 1.0e-3f, "joint diverged from drawn chain");
        assertTrue(drawn[i + 1].z <= anchor.z + 0.1f, "drawn joint crossed in front of back plane");
        prevDirs[i] = curDir;
      }
      if(step == 2) {
        assertTrue(distanceToSegment(drawn[1], torso.a, torso.b) < torso.radius, "turn limit must win on first conflicting step");
      } else {
        for(int i = 1; i <= JOINTS; i++) {
          final float drawnDist = distanceToSegment(drawn[i], torso.a, torso.b);
          assertTrue(drawnDist >= torso.radius - 0.1f, "drawn joint " + i + " stayed in capsule at step " + step + ": " + drawnDist);
        }
      }
    }
  }

  @Test
  void resetToSafeRestFollowedByValidStepDoesNotSweepCapsules() {
    final Matrix3f id = new Matrix3f();
    final HdCapeSway.CapsuleWorld stale = new HdCapeSway.CapsuleWorld(
      new Vector3f(-2000.0f, 20.0f, 0.0f),
      new Vector3f(-2000.0f, 520.0f, 0.0f),
      150.0f,
      false
    );
    final HdCapeSway.CapsuleWorld farRight = new HdCapeSway.CapsuleWorld(
      new Vector3f(2000.0f, 20.0f, 0.0f),
      new Vector3f(2000.0f, 520.0f, 0.0f),
      150.0f,
      false
    );
    // Origin -> farRight crosses x = 500 at alpha = 0.25 if prevCapsules stays at origin.
    final HdCapeSway.Chain fromOrigin = makeChain(new Vector3f(0.0f, 1.0f, 0.0f), 981.0f, 4.0f, 18.0f, 0.0f, 45.0f, 45.0f, 4, 5000.0f, 1);
    final Vector3f anchor1 = new Vector3f(500.0f, 0.0f, 0.0f);
    assertFalse(fromOrigin.update(1, false, Float.NaN, anchor1, id, null, null));
    assertTrue(fromOrigin.update(2, false, DT, anchor1, id, null, new HdCapeSway.CapsuleWorld[] {farRight}));
    assertEquals(anchor1.x, fromOrigin.point(JOINTS).x, 1.0e-3f, "origin capsule swept across cape");

    // stale (-2000) -> farRight (+2000) crosses x = 0 at alpha = 0.50 if prevCapsules stays stale.
    final HdCapeSway.Chain fromStale = makeChain(new Vector3f(0.0f, 1.0f, 0.0f), 981.0f, 4.0f, 18.0f, 0.0f, 45.0f, 45.0f, 4, 5000.0f, 1);
    final Vector3f anchor2 = new Vector3f(0.0f, 0.0f, 0.0f);
    assertFalse(fromStale.update(1, false, DT, anchor2, id, null, new HdCapeSway.CapsuleWorld[] {stale}));
    assertTrue(fromStale.update(2, false, DT, anchor2, id, null, new HdCapeSway.CapsuleWorld[] {stale}));
    assertEquals(anchor2.x, fromStale.point(JOINTS).x, 1.0e-3f);
    assertFalse(fromStale.update(3, false, Float.NaN, anchor2, id, null, null));
    assertTrue(fromStale.update(4, false, DT, anchor2, id, null, new HdCapeSway.CapsuleWorld[] {farRight}));
    assertEquals(anchor2.x, fromStale.point(JOINTS).x, 1.0e-3f, "stale capsule swept across cape");
  }

  @Test
  void appendFinalCorrectorRunsEarlierCorrectorFirst() throws Exception {
    final FieldPartyRigSkin rig = makeSmallRig();
    final Model124 model = makeModel(4);
    final List<String> order = new ArrayList<>();
    rig.setFinalCorrector((r, mappings, m) -> order.add("first"));
    rig.appendFinalCorrector(null);
    rig.appendFinalCorrector((r, mappings, m) -> order.add("second"));
    rig.solve(model);
    assertEquals(List.of("first", "second"), order);
  }

  @Test
  void createBuildsCorrectorForSmallRigAndRejectsInvalidRigs() throws Exception {
    final FieldPartyRigSkin rig = makeSmallRig();
    final Model124 model = makeModel(4);
    final MV root = new MV();
    final JsonObject valid = JsonParser.parseString(
      "{\"sway\": {\"joints\": [\"Cape1\", \"Cape2\", \"Cape3\"], \"capsules\": [{\"from\": \"Spine2\", \"to\": \"Hips\", \"radius\": 0.1, \"bias_back\": true}]}}"
    ).getAsJsonObject();
    final FieldPartyRigSkin.Corrector corrector = HdCapeSway.create(rig, valid, () -> root);
    assertNotNull(corrector);
    rig.appendFinalCorrector(corrector);
    rig.solve(model);
    for(int j = 2; j <= 4; j++) {
      final Matrix3f m = rig.jointMapping(j);
      assertTrue(m.isFinite());
      assertTrue(m.determinant() > 0.0f);
    }
    assertNull(HdCapeSway.create(rig, JsonParser.parseString("{\"sway\": {\"joints\": [\"Cape1\", \"Cape3\"]}}").getAsJsonObject(), () -> root));
    assertNull(HdCapeSway.create(rig, JsonParser.parseString("{\"sway\": {\"joints\": [\"Missing\"]}}").getAsJsonObject(), () -> root));
    assertNull(HdCapeSway.create(rig, JsonParser.parseString("{\"sway\": {\"root\": \"Missing\", \"joints\": [\"Cape1\"]}}").getAsJsonObject(), () -> root));
  }

  @Test
  void advancesOncePerStepAndNotWhilePaused() {
    final HdCapeSway.Chain chain = makeChain(new Vector3f(0.0f, 1.0f, 0.0f), 981.0f, 2.0f, 10.0f, 0.0f, 35.0f, 30.0f, 4, 300.0f, 0);
    final Matrix3f id = new Matrix3f();
    final Vector3f anchor = new Vector3f();
    assertFalse(chain.update(10, false, DT, anchor, id, null, null));
    anchor.z += 25.0f;
    assertTrue(chain.update(11, false, DT, anchor, id, null, null));
    final Vector3f afterStep11 = chain.point(JOINTS);
    // Duplicate solve in the same step must not advance.
    assertFalse(chain.update(11, false, DT, anchor, id, null, null));
    assertEquals(0.0f, afterStep11.distance(chain.point(JOINTS)), 1.0e-5f);
    // Paused solve on a new step must not advance either.
    assertFalse(chain.update(12, true, DT, anchor, id, null, null));
    assertEquals(0.0f, afterStep11.distance(chain.point(JOINTS)), 1.0e-5f);
  }

  @Test
  void resetsAfterStepGapAndLargeJump() {
    final HdCapeSway.Chain chain = makeChain(new Vector3f(0.0f, 1.0f, 0.0f), 981.0f, 2.0f, 10.0f, 0.0f, 35.0f, 30.0f, 4, 200.0f, 0);
    final Matrix3f id = new Matrix3f();
    final Vector3f anchor = new Vector3f();
    chain.update(1, false, DT, anchor, id, null, null);
    anchor.z += 25.0f;
    chain.update(2, false, DT, anchor, id, null, null);
    assertTrue(chain.point(JOINTS).z < anchor.z - 1.0f);
    final int beforeGap = chain.resetCount();
    // Gap from step 2 to step 5 resets to rest pose.
    assertFalse(chain.update(5, false, DT, anchor, id, null, null));
    assertEquals(beforeGap + 1, chain.resetCount());
    assertEquals(anchor.z, chain.point(JOINTS).z, 1.0e-3f);
    // Large jump resets to rest pose.
    anchor.z += 500.0f;
    assertFalse(chain.update(6, false, DT, anchor, id, null, null));
    assertEquals(beforeGap + 2, chain.resetCount());
    assertEquals(anchor.z, chain.point(JOINTS).z, 1.0e-3f);
    assertEquals(0.0f, chain.velocity(JOINTS).length(), 1.0e-5f);
  }

  @Test
  void remainsFiniteAfterExtremeAndNonFiniteInput() {
    final HdCapeSway.Chain chain = makeChain(new Vector3f(0.0f, 1.0f, 0.0f), 981.0f, 4.0f, 18.0f, 0.5f, 35.0f, 30.0f, 4, 300.0f, 1);
    final Matrix3f id = new Matrix3f();
    final Vector3f anchor = new Vector3f();
    final Vector3f[] nanNative = {new Vector3f(Float.NaN, 0.0f, 0.0f)};
    chain.update(1, false, DT, anchor, id, null, null);
    assertFalse(chain.update(2, false, Float.POSITIVE_INFINITY, anchor, id, null, null));
    assertFalse(chain.update(3, false, DT, new Vector3f(Float.NaN, Float.NEGATIVE_INFINITY, 0.0f), id, nanNative, null));
    assertFalse(chain.update(4, false, 1.0e9f, new Vector3f(1.0e8f, 0.0f, 0.0f), id, null, null));
    for(int i = 0; i <= JOINTS; i++) {
      assertTrue(chain.point(i).isFinite());
      assertTrue(chain.velocity(i).isFinite());
    }
    final Matrix3f[] out = new Matrix3f[JOINTS];
    for(int i = 0; i < JOINTS; i++) {
      out[i] = new Matrix3f();
    }
    chain.computeModelMappings(id, id, out);
    for(final Matrix3f m : out) {
      assertTrue(m.isFinite());
      assertTrue(m.determinant() > 0.0f);
    }
  }

  @Test
  void absentOrMalformedSettingsReturnNull() {
    assertNull(HdCapeSway.parse(JsonParser.parseString("{}").getAsJsonObject()));
    assertNull(HdCapeSway.parse(JsonParser.parseString("{\"sway\": null}").getAsJsonObject()));
    assertNull(HdCapeSway.parse(JsonParser.parseString("{\"sway\": 42}").getAsJsonObject()));
    assertNull(HdCapeSway.parse(JsonParser.parseString("{\"sway\": {\"joints\": []}}").getAsJsonObject()));
    assertNull(HdCapeSway.parse(JsonParser.parseString("{\"sway\": {\"joints\": [\"A\"], \"turn_limit_deg\": 150}}").getAsJsonObject()));
    assertNull(HdCapeSway.parse(JsonParser.parseString("{\"sway\": {\"joints\": [\"A\"], \"capsules\": [{\"from\": \"X\", \"to\": \"Y\", \"radius\": -1}]}}").getAsJsonObject()));

    final JsonObject valid = JsonParser.parseString(
      "{\"sway\": {\"joints\": [\"CapeBone1\", \"CapeBone2\"]}}"
    ).getAsJsonObject();
    final HdCapeSway.Settings parsed = HdCapeSway.parse(valid);
    assertNotNull(parsed);
    assertEquals(HdCapeSway.DEFAULT_ROOT, parsed.root());
    assertEquals(HdCapeSway.DEFAULT_GRAVITY, parsed.gravity());
    assertEquals(HdCapeSway.DEFAULT_DAMPING, parsed.damping());
    assertEquals(HdCapeSway.DEFAULT_STIFFNESS, parsed.stiffness());
    assertEquals(HdCapeSway.DEFAULT_NATIVE_INFLUENCE, parsed.nativeInfluence());
    assertEquals(HdCapeSway.DEFAULT_BEND_LIMIT_DEG, parsed.bendLimitDeg());
    assertEquals(HdCapeSway.DEFAULT_TURN_LIMIT_DEG, parsed.turnLimitDeg());
    assertEquals(HdCapeSway.DEFAULT_SUBSTEPS, parsed.substeps());
    assertEquals(HdCapeSway.DEFAULT_JUMP_DISTANCE, parsed.jumpDistance());
    assertTrue(parsed.defaultCapsules());
  }

  @Test
  void systemPropertyDisablesSway() {
    final String previous = System.getProperty(HdCapeSway.PROPERTY);
    try {
      System.setProperty(HdCapeSway.PROPERTY, "false");
      final JsonObject valid = JsonParser.parseString(
        "{\"sway\": {\"joints\": [\"CapeBone1\", \"CapeBone2\"]}}"
      ).getAsJsonObject();
      assertNull(HdCapeSway.create(null, valid, () -> null));
    } finally {
      if(previous == null) {
        System.clearProperty(HdCapeSway.PROPERTY);
      } else {
        System.setProperty(HdCapeSway.PROPERTY, previous);
      }
    }
  }
}
