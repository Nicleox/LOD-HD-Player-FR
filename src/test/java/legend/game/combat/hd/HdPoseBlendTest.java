package legend.game.combat.hd;

import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Smooth battles trial: HD bodies are blended joint by joint and re-skinned, and the weapon follows the blended hand, so hand and weapon agree on
 * every drawn frame. A tiny three-joint arm stands in for the rig.
 */
class HdPoseBlendTest {
  private static final float ARM = 150.0f;

  /** Joint 0 is the body, joint 1 the shoulder (pivot at the origin), joint 2 the hand (pivot 100 units along the arm) */
  private static final Vector3f[] PIVOTS = {new Vector3f(), new Vector3f(), new Vector3f(100.0f, 0.0f, 0.0f)};
  /** Vertices in the rig's source space: the elbow-ish middle of the arm (shoulder), and the fingertip (hand) */
  private static final float[][] SOURCE = {{50.0f, 0.0f, 0.0f}, {ARM, 0.0f, 0.0f}};
  private static final int[] SKIN_JOINT = {1, 2};

  private final List<float[]> palettesSkinned = new ArrayList<>();
  private final float[] mesh = new float[SOURCE.length * 16];
  private int uploads;
  private Matrix4f body;
  private Matrix4f weapon;
  private boolean failSkin;
  private HdPoseBlend blend;

  @BeforeEach
  void setUp() {
    this.uploads = 0;
    this.failSkin = false;
    this.body = null;
    this.weapon = null;
    this.palettesSkinned.clear();
    Arrays.fill(this.mesh, 0.0f);
    this.blend = new HdPoseBlend(new HdPoseBlend.Rig() {
      @Override
      public int joints() {
        return PIVOTS.length;
      }

      @Override
      public Vector3f pivot(final int joint) {
        return new Vector3f(PIVOTS[joint]);
      }

      @Override
      public int parent(final int joint) {
        return joint - 1;
      }

      @Override
      public int[] order() {
        return new int[] {0, 1, 2};
      }

      @Override
      public void skin(final float[] palette, final float[] vertices) {
        if(HdPoseBlendTest.this.failSkin) {
          throw new IllegalArgumentException("Invalid blended palette");
        }

        HdPoseBlendTest.this.palettesSkinned.add(palette.clone());
        HdPoseBlendTest.skinInto(palette, vertices);
      }
    }, this.mesh, new HdPoseBlend.Output() {
      @Override
      public void upload() {
        HdPoseBlendTest.this.uploads++;
      }

      @Override
      public void body(final Matrix4f world) {
        HdPoseBlendTest.this.body = new Matrix4f(world);
      }

      @Override
      public void weapon(final Matrix4f world) {
        HdPoseBlendTest.this.weapon = new Matrix4f(world);
      }
    });
  }

  /** Linear blend skinning, same maths as the real rig: each vertex follows one joint */
  private static void skinInto(final float[] palette, final float[] vertices) {
    for(int i = 0; i < SOURCE.length; i++) {
      final int a = SKIN_JOINT[i] * 21;
      final float x = SOURCE[i][0];
      final float y = SOURCE[i][1];
      final float z = SOURCE[i][2];
      vertices[i * 16] = palette[a] * x + palette[a + 1] * y + palette[a + 2] * z + palette[a + 3];
      vertices[i * 16 + 1] = palette[a + 4] * x + palette[a + 5] * y + palette[a + 6] * z + palette[a + 7];
      vertices[i * 16 + 2] = palette[a + 8] * x + palette[a + 9] * y + palette[a + 10] * z + palette[a + 11];
      // The vertex normal is the source +X axis
      vertices[i * 16 + 4] = palette[a + 12];
      vertices[i * 16 + 5] = palette[a + 15];
      vertices[i * 16 + 6] = palette[a + 18];
    }
  }

  /** Both arm joints turned about Z by {@code degrees}; the hand joint follows the arm */
  private static float[] pose(final float degrees) {
    final float[] palette = new float[PIVOTS.length * 21];
    final Matrix3f rotation = new Matrix3f().rotationZ((float)Math.toRadians(degrees));
    for(int joint = 0; joint < PIVOTS.length; joint++) {
      final Matrix3f lin = joint == 0 ? new Matrix3f() : rotation;
      final Vector3f position = joint == 2 ? rotation.transform(new Vector3f(100.0f, 0.0f, 0.0f)) : new Vector3f();
      final Vector3f origin = lin.transform(new Vector3f(PIVOTS[joint])).negate().add(position);
      final int a = joint * 21;
      for(int r = 0; r < 3; r++) {
        for(int c = 0; c < 3; c++) {
          palette[a + r * 4 + c] = lin.get(c, r);
          palette[a + 12 + r * 3 + c] = lin.get(c, r);
        }

        palette[a + r * 4 + 3] = origin.get(r);
      }
    }

    return palette;
  }

  /** A weapon whose origin is 20 units beyond the hand along the arm, in a body that has been moved by {@code root} */
  private static Matrix4f weaponOf(final float[] palette, final Matrix4f root) {
    final int a = 2 * 21;
    final Matrix4f hand = new Matrix4f(
      palette[a], palette[a + 4], palette[a + 8], 0.0f,
      palette[a + 1], palette[a + 5], palette[a + 9], 0.0f,
      palette[a + 2], palette[a + 6], palette[a + 10], 0.0f,
      palette[a + 3], palette[a + 7], palette[a + 11], 1.0f
    );
    // 100 along the arm is the hand pivot, the weapon sits 20 units further on
    return new Matrix4f(root).mul(hand).translate(120.0f, 0.0f, 0.0f);
  }

  /** What a tick does: poses and skins, then hands the result over */
  private float[] tick(final long number, final float degrees, final float rootX, final boolean withWeapon, final int holder) {
    final float[] palette = pose(degrees);
    skinInto(palette, this.mesh);
    final Matrix4f root = new Matrix4f().translation(rootX, 0.0f, 0.0f);
    this.blend.record(number, palette, root, withWeapon ? weaponOf(palette, root) : null, withWeapon ? holder : -1);
    return this.mesh.clone();
  }

  private static float length(final float[] vertices, final int vertex) {
    return new Vector3f(vertices[vertex * 16], vertices[vertex * 16 + 1], vertices[vertex * 16 + 2]).length();
  }

  @Test
  void aSwingingLimbKeepsItsLengthWhereBlendedVerticesWouldShrinkIt() {
    final float[] first = this.tick(1, 0.0f, 0.0f, false, -1);
    final float[] second = this.tick(2, 90.0f, 0.0f, false, -1);
    assertNull(this.blend.snapReason());

    this.blend.blend(0.5f);

    assertEquals(ARM, length(this.mesh, 1), 0.01f);
    // The alternative that was rejected: lerping the two vertex arrays cuts the corner
    final float lerped = (float)Math.hypot((first[16] + second[16]) / 2.0, (first[17] + second[17]) / 2.0);
    assertTrue(lerped < ARM * 0.75f, "vertex blending shortens the limb to " + lerped);
    assertEquals(1.0f, this.blend.blendedFrames, 0.0f);
  }

  @Test
  void blendedNormalsStayCorrectAndUnitLength() {
    this.tick(1, 0.0f, 0.0f, false, -1);
    this.tick(2, 90.0f, 0.0f, false, -1);
    this.blend.blend(1.0f / 3.0f);

    // The tip's normal is the source X axis turned along with the limb: 30 degrees
    final float nx = this.mesh[16 + 4];
    final float ny = this.mesh[16 + 5];
    assertEquals(Math.cos(Math.toRadians(30.0)), nx, 1.0e-3);
    assertEquals(Math.sin(Math.toRadians(30.0)), ny, 1.0e-3);
    assertEquals(1.0f, (float)Math.sqrt(nx * nx + ny * ny + this.mesh[16 + 6] * this.mesh[16 + 6]), 1.0e-4f);

    // And the palette's normal matrix is the inverse transpose of its linear part for every joint
    final float[] palette = this.palettesSkinned.get(0);
    for(int joint = 0; joint < PIVOTS.length; joint++) {
      final Matrix3f lin = new Matrix3f();
      final Matrix3f normal = new Matrix3f();
      for(int r = 0; r < 3; r++) {
        for(int c = 0; c < 3; c++) {
          lin.set(c, r, palette[joint * 21 + r * 4 + c]);
          normal.set(c, r, palette[joint * 21 + 12 + r * 3 + c]);
        }
      }

      final Matrix3f expected = new Matrix3f(lin).invert().transpose();
      for(int r = 0; r < 3; r++) {
        for(int c = 0; c < 3; c++) {
          assertEquals(expected.get(c, r), normal.get(c, r), 1.0e-4f);
        }
      }
    }
  }

  @Test
  void theWeaponFollowsTheBlendedHandOnEveryFrameWhileAnIndependentlyBlendedWeaponDrifts() {
    this.tick(1, 0.0f, 0.0f, true, 2);
    final Matrix4f weapon0 = new Matrix4f(weaponOf(pose(0.0f), new Matrix4f()));
    final Matrix4f weapon1;
    this.tick(2, 90.0f, 0.0f, true, 2);
    weapon1 = new Matrix4f(weaponOf(pose(90.0f), new Matrix4f()));
    assertNull(this.blend.snapReason());

    for(final float ratio : new float[] {1.0f / 3.0f, 0.5f, 2.0f / 3.0f}) {
      this.blend.blend(ratio);

      // The hand is where the skeleton says; the weapon is exactly 20 units beyond it on every frame
      final Vector3f hand = this.handPosition(ratio);
      final Vector3f grip = this.weapon.getTranslation(new Vector3f());
      assertEquals(20.0f, hand.distance(grip), 0.01f, "hand to weapon at " + ratio);

      // A weapon that was blended on its own (the fork's rule for separate models) leaves the hand
      final Matrix4f naive = new Matrix4f();
      naive.set(weapon0).lerp(weapon1, ratio);
      final Vector3f naiveGrip = weapon0.getTranslation(new Vector3f()).lerp(weapon1.getTranslation(new Vector3f()), ratio);
      if(ratio == 0.5f) {
        assertTrue(Math.abs(hand.distance(naiveGrip) - 20.0f) > 1.0f, "an independently blended weapon drifts from the hand by " + Math.abs(hand.distance(naiveGrip) - 20.0f));
      }
    }

    assertTrue(this.blend.maxGripError < 0.01f, "grip error " + this.blend.maxGripError);
  }

  /** The hand pivot at {@code ratio} of the swing, as the skeleton places it */
  private Vector3f handPosition(final float ratio) {
    final Matrix3f rotation = new Matrix3f().rotationZ((float)Math.toRadians(90.0 * ratio));
    return rotation.transform(new Vector3f(100.0f, 0.0f, 0.0f));
  }

  @Test
  void theLastFrameIsExactlyWhatTheTickProduced() {
    this.tick(1, 0.0f, 0.0f, true, 2);
    final float[] exact = this.tick(2, 90.0f, 60.0f, true, 2);
    final Matrix4f exactWeapon = weaponOf(pose(90.0f), new Matrix4f().translation(60.0f, 0.0f, 0.0f));

    this.blend.blend(1.0f / 3.0f);
    assertFalse(Arrays.equals(exact, this.mesh), "a blended frame differs from the tick");
    this.blend.blend(2.0f / 3.0f);
    this.blend.blend(1.0f);

    assertArrayEquals(exact, this.mesh, 0.0f);
    assertEquals(new Matrix4f().translation(60.0f, 0.0f, 0.0f), this.body);
    assertEquals(exactWeapon, this.weapon);
    assertTrue(this.uploads >= 3);
  }

  @Test
  void theBodyRootIsBlendedWithThePose() {
    this.tick(1, 0.0f, 0.0f, false, -1);
    this.tick(2, 0.0f, 90.0f, false, -1);
    this.blend.blend(0.5f);
    assertEquals(45.0f, this.body.m30(), 0.01f);
  }

  @Test
  void aBodyThatJumpedSnapsPoseRootAndWeaponTogether() {
    this.tick(1, 0.0f, 0.0f, true, 2);
    final float[] exact = this.tick(2, 40.0f, 9000.0f, true, 2);
    assertEquals("body jumped", this.blend.snapReason());

    for(final float ratio : new float[] {1.0f / 3.0f, 2.0f / 3.0f, 1.0f}) {
      this.blend.blend(ratio);
      assertArrayEquals(exact, this.mesh, 0.0f);
      assertEquals(9000.0f, this.body.m30(), 0.0f);
      assertEquals(weaponOf(pose(40.0f), new Matrix4f().translation(9000.0f, 0.0f, 0.0f)), this.weapon);
    }

    assertEquals(0.0f, this.blend.blendedFrames, 0.0f);
  }

  @Test
  void aJointThatTurnedTooFarSnapsTheWholeBody() {
    this.tick(1, 0.0f, 0.0f, true, 2);
    final float[] exact = this.tick(2, 170.0f, 0.0f, true, 2);
    assertEquals("pose jumped", this.blend.snapReason());

    this.blend.blend(0.5f);
    assertArrayEquals(exact, this.mesh, 0.0f);
    assertEquals(weaponOf(pose(170.0f), new Matrix4f()), this.weapon);
  }

  @Test
  void aFirstTickAndATickThatIsNotTheNextOneAreNotBlended() {
    this.tick(1, 0.0f, 0.0f, true, 2);
    assertEquals("no previous tick", this.blend.snapReason());

    this.tick(5, 10.0f, 0.0f, true, 2);
    assertEquals("not the tick after the previous one", this.blend.snapReason());

    this.tick(6, 20.0f, 0.0f, true, 2);
    assertNull(this.blend.snapReason());
  }

  @Test
  void aWeaponThatChangesHandsOrIsNotHeldSnapsTheBody() {
    this.tick(1, 0.0f, 0.0f, true, 2);
    this.tick(2, 10.0f, 0.0f, true, 1);
    assertEquals("weapon or holding hand changed", this.blend.snapReason());

    this.tick(3, 20.0f, 0.0f, true, 1);
    assertNull(this.blend.snapReason());

    // Drawn but no hand holds it: its placement says nothing about the joints
    final float[] palette = pose(30.0f);
    skinInto(palette, this.mesh);
    this.blend.record(4, palette, new Matrix4f(), weaponOf(palette, new Matrix4f()), -1);
    assertEquals("weapon not held by a hand", this.blend.snapReason());
  }

  @Test
  void aBodyThatCannotBeSkinnedFromTheBlendShowsTheTickAndKeepsGoing() {
    this.tick(1, 0.0f, 0.0f, true, 2);
    final float[] exact = this.tick(2, 40.0f, 0.0f, true, 2);
    this.failSkin = true;

    this.blend.blend(0.5f);

    assertArrayEquals(exact, this.mesh, 0.0f);
    assertNotNull(this.blend.snapReason());
    assertTrue(this.blend.snapReason().startsWith("blend failed"));
  }

  @Test
  void blendedFramesDoNotLeaveTheMeshBlendedWhenTheNextTickSnaps() {
    this.tick(1, 0.0f, 0.0f, false, -1);
    this.tick(2, 40.0f, 0.0f, false, -1);
    this.blend.blend(0.5f);
    // Then the game ticks again and the body jumps; the tick skinned the mesh itself, the blender must not undo that
    final float[] exact = this.tick(3, 40.0f, 9000.0f, false, -1);
    final int before = this.uploads;
    this.blend.blend(0.5f);
    assertArrayEquals(exact, this.mesh, 0.0f);
    assertEquals(before, this.uploads, "a snapped tick has nothing to restore");
  }

  /** Graphics card skinning: no vertices are skinned, copied or uploaded; every drawn frame gets the palette instead, the last one exactly the tick's own. */
  @Test
  void cardSkinnedBodyGetsAPalettePerFrameAndNeverUploads() {
    final List<float[]> palettes = new ArrayList<>();
    final int[] uploadCalls = {0};
    final HdPoseBlend onCard = new HdPoseBlend(new HdPoseBlend.Rig() {
      @Override
      public int joints() {
        return PIVOTS.length;
      }

      @Override
      public Vector3f pivot(final int joint) {
        return new Vector3f(PIVOTS[joint]);
      }

      @Override
      public int parent(final int joint) {
        return joint - 1;
      }

      @Override
      public int[] order() {
        return new int[] {0, 1, 2};
      }

      @Override
      public void skin(final float[] palette, final float[] vertices) {
        throw new AssertionError("the card skins, not the CPU");
      }
    }, this.mesh, new HdPoseBlend.Output() {
      @Override
      public void upload() {
        uploadCalls[0]++;
      }

      @Override
      public boolean skinsOnCard() {
        return true;
      }

      @Override
      public void palette(final float[] palette) {
        palettes.add(palette.clone());
      }

      @Override
      public void body(final Matrix4f world) {
      }

      @Override
      public void weapon(final Matrix4f world) {
      }
    });

    final float[] first = pose(0.0f);
    final float[] second = pose(60.0f);
    onCard.record(1, first, new Matrix4f(), null, -1);
    onCard.blend(1.0f);
    onCard.record(2, second, new Matrix4f(), null, -1);
    palettes.clear();
    onCard.blend(1.0f / 3.0f);
    onCard.blend(2.0f / 3.0f);
    onCard.blend(1.0f);

    assertEquals(3, palettes.size());
    assertEquals(0, uploadCalls[0]);
    assertArrayEquals(second, palettes.get(2));
    // The hand joint's linear part is half way at half the turn: the blended frames really differ from both ticks
    final float[] middle = pose(30.0f);
    onCard.blend(0.5f);
    assertArrayEquals(middle, palettes.get(palettes.size() - 1), 1.0e-3f);
  }

  /** The step frame skips its own upload when the first drawn frame uploads anyway: exactly one upload either way, and a flush after it adds none. */
  @Test
  void deferredUploadHappensOnceWhetherTheFirstFrameBlendsOrNot() {
    // First tick cannot blend (no previous tick): the exact frame must still upload what the tick skinned
    this.blend.record(1, pose(0.0f), new Matrix4f(), null, -1);
    this.blend.deferUpload();
    this.blend.blend(1.0f / 3.0f);
    assertEquals(1, this.uploads);
    this.blend.flushUpload();
    assertEquals(1, this.uploads);

    // Second tick blends: the blended frame is the upload
    this.blend.record(2, pose(30.0f), new Matrix4f(), null, -1);
    this.blend.deferUpload();
    final int before = this.uploads;
    this.blend.blend(1.0f / 3.0f);
    assertEquals(before + 1, this.uploads);
    this.blend.flushUpload();
    assertEquals(before + 1, this.uploads);

    // A tick whose frames never ran still gets its mesh uploaded by the flush
    this.blend.record(3, pose(60.0f), new Matrix4f(), null, -1);
    this.blend.deferUpload();
    final int skipped = this.uploads;
    this.blend.flushUpload();
    assertEquals(skipped + 1, this.uploads);
  }

  private HdPoseBlend.Rig rig() {
    return new HdPoseBlend.Rig() {
      @Override
      public int joints() {
        return PIVOTS.length;
      }

      @Override
      public Vector3f pivot(final int joint) {
        return new Vector3f(PIVOTS[joint]);
      }

      @Override
      public int parent(final int joint) {
        return joint - 1;
      }

      @Override
      public int[] order() {
        return new int[] {0, 1, 2};
      }

      @Override
      public void skin(final float[] palette, final float[] vertices) {
        skinInto(palette, vertices);
      }
    };
  }

  /** A bow follows the holding hand and its string follows the drawing hand: the frame hook sees every drawn frame's own root and palette, the last one the tick's. */
  @Test
  void frameHookSeesEveryDrawnFramesRootAndPalette() {
    final List<float[]> palettes = new ArrayList<>();
    final List<Matrix4f> roots = new ArrayList<>();
    final List<Matrix4f> weapons = new ArrayList<>();
    final HdPoseBlend hook = new HdPoseBlend(this.rig(), this.mesh, new HdPoseBlend.Output() {
      @Override
      public void upload() {
      }

      @Override
      public void body(final Matrix4f world) {
        roots.add(new Matrix4f(world));
      }

      @Override
      public void weapon(final Matrix4f world) {
        weapons.add(new Matrix4f(world));
      }

      @Override
      public void frame(final Matrix4f root, final float[] palette) {
        // Called after the body and the weapon of the same frame
        assertEquals(roots.size(), weapons.size());
        assertEquals(roots.get(roots.size() - 1), root);
        palettes.add(palette.clone());
      }
    });
    final Matrix4f world = new Matrix4f();
    final float[] first = pose(0.0f);
    final float[] second = pose(40.0f);
    hook.record(1, first, world, weaponOf(first, world), 2);
    hook.blend(1.0f);
    hook.record(2, second, world, weaponOf(second, world), 2);
    palettes.clear();
    roots.clear();
    weapons.clear();
    hook.blend(1.0f / 3.0f);
    hook.blend(2.0f / 3.0f);
    hook.blend(1.0f);

    assertEquals(3, palettes.size());
    assertArrayEquals(second, palettes.get(2));
    assertFalse(java.util.Arrays.equals(first, palettes.get(0)));
    assertFalse(java.util.Arrays.equals(second, palettes.get(0)));
  }

  /** The drawing-hand point from a palette is the root applied to the mean of each finger joint's own position (palette times rest pivot). */
  @Test
  void drawPointFromAPaletteIsTheRootAppliedToTheMeanJointPosition() {
    final float[] palette = new float[2 * 21];
    // joint 0: identity, moved by (10, 20, 30); joint 1: scaled by 2, moved by (1, 2, 3)
    palette[0] = palette[5] = palette[10] = 1.0f;
    palette[3] = 10.0f;
    palette[7] = 20.0f;
    palette[11] = 30.0f;
    palette[21] = palette[26] = palette[31] = 2.0f;
    palette[24] = 1.0f;
    palette[28] = 2.0f;
    palette[32] = 3.0f;
    final Matrix4f root = new Matrix4f().translation(100.0f, 0.0f, 0.0f);
    final var point = RigBowBattleHdModel.drawPointOf(root, palette, new int[] {0, 1}, new Vector3f[] {new Vector3f(1.0f, 1.0f, 1.0f), new Vector3f(1.0f, 2.0f, 3.0f)});
    // joint 0 -> (11, 21, 31); joint 1 -> (3, 6, 9); mean (7, 13.5, 20); root adds 100 to x
    assertEquals(107.0f, point.x, 1.0e-4f);
    assertEquals(13.5f, point.y, 1.0e-4f);
    assertEquals(20.0f, point.z, 1.0e-4f);
  }

  @Test
  void forwardModeGpuDrawsExactTickAtFrameZeroAndGlidesForwardWithZeroGripError() {
    final List<float[]> palettes = new ArrayList<>();
    final List<Matrix4f> weapons = new ArrayList<>();
    final HdPoseBlend onCard = new HdPoseBlend(new HdPoseBlend.Rig() {
      @Override public int joints() { return PIVOTS.length; }
      @Override public Vector3f pivot(final int j) { return new Vector3f(PIVOTS[j]); }
      @Override public int parent(final int j) { return j - 1; }
      @Override public int[] order() { return new int[] {0, 1, 2}; }
      @Override public void skin(final float[] p, final float[] v) { throw new AssertionError("GPU path"); }
    }, this.mesh, new HdPoseBlend.Output() {
      @Override public void upload() { throw new AssertionError("GPU path never uploads"); }
      @Override public boolean skinsOnCard() { return true; }
      @Override public void palette(final float[] p) { palettes.add(p.clone()); }
      @Override public void body(final Matrix4f w) { }
      @Override public void weapon(final Matrix4f w) { weapons.add(new Matrix4f(w)); }
    });

    final Object clipA = new Object();
    final Matrix4f root = new Matrix4f();
    final float[] p0 = pose(0.0f);
    final float[] p1 = pose(60.0f);
    onCard.recordForward(1, p0, p1, root, weaponOf(p0, root), 2, clipA, true);
    assertEquals(HdPoseBlend.Mode.FORWARD, onCard.mode());

    // 120 FPS: forward ratios 0/6, 1/6, 2/6, 3/6, 4/6, 5/6
    for(int f = 0; f < 6; f++) {
      onCard.blend((f + 1.0f) / 6.0f, f / 6.0f);
    }

    assertEquals(6, palettes.size());
    assertEquals(6, weapons.size());
    assertArrayEquals(p0, palettes.get(0), "frame 0 draws exact tick T (0 ms lag)");
    assertFalse(Arrays.equals(p0, palettes.get(3)), "mid-tick frame blends forward toward T+1");
    assertFalse(Arrays.equals(p1, palettes.get(3)));
    assertTrue(onCard.maxGripError < 1.0e-3f, "weapon stays rigidly locked to forward-blended hand");
    assertEquals(1, onCard.forwardTicks);
    assertEquals(5, onCard.forwardFrames);
  }

  @Test
  void forwardModeCpuWithDeferUploadFlushesFrameZeroAndSkinsForwardFrames() {
    final Object clipA = new Object();
    final Matrix4f root = new Matrix4f();
    final float[] p0 = pose(0.0f);
    final float[] p1 = pose(60.0f);
    skinInto(p0, this.mesh);
    final float[] exactP0 = this.mesh.clone();

    final int uploadsBefore = this.uploads;
    this.blend.recordForward(1, p0, p1, root, weaponOf(p0, root), 2, clipA, true);
    this.blend.deferUpload();
    assertEquals(HdPoseBlend.Mode.FORWARD, this.blend.mode());

    // Frame 0: flushes deferred exact tick T upload
    this.blend.blend(1.0f / 3.0f, 0.0f);
    assertArrayEquals(exactP0, this.mesh, 0.0f, "CPU frame 0 keeps exact tick T vertices");
    assertEquals(uploadsBefore + 1, this.uploads, "frame 0 flushes deferred upload once");

    // Frame 1 & 2: skin and upload forward-blended poses
    this.blend.blend(2.0f / 3.0f, 1.0f / 3.0f);
    assertFalse(Arrays.equals(exactP0, this.mesh), "CPU frame 1 skins forward pose");
    this.blend.blend(1.0f, 2.0f / 3.0f);
    assertEquals(uploadsBefore + 3, this.uploads);
    assertTrue(this.blend.maxGripError < 1.0e-3f);
  }

  @Test
  void forwardShaftUsesItsOwnRotationAndTracksTheBlendedPalm() {
    final Matrix4f root = new Matrix4f().translation(42, -13, 2);
    final Vector3f palm = new Vector3f(110, 5, 0);
    final Object clip = new Object();
    final float[] p0 = pose(0);
    final float[] p1 = pose(60);
    final Matrix4f now = new Matrix4f(root).translate(palm).translate(20, 0, 0);
    final Matrix4f next = new Matrix4f(root).translate(new Vector3f(palm).rotateZ((float)Math.toRadians(60)))
      .rotateZ((float)Math.toRadians(-12)).translate(20, 0, 0);
    skinInto(p0, this.mesh);
    this.blend.recordForward(1, p0, p1, root, now, 2, clip, true, next, palm);
    assertEquals(HdPoseBlend.Mode.FORWARD, this.blend.mode());
    for(int i = 0; i < 6; i++) {
      this.blend.blend((i + 1) / 6f, i / 6f);
      final Vector3f contact = this.weapon.transformPosition(new Vector3f(-20, 0, 0));
      final Vector3f expected = root.transformPosition(new Vector3f(palm).rotateZ((float)Math.toRadians(i * 10)));
      assertEquals(0f, contact.distance(expected), 0.001f);
      assertEquals(-2 * i, Math.toDegrees(Math.atan2(this.weapon.m01(), this.weapon.m00())), 0.001);
    }
    skinInto(p1, this.mesh);
    this.blend.recordForward(2, p1, null, root, next, 2, clip, true);
    this.blend.blend(1 / 6f, 0);
    assertTrue(this.weapon.equals(next, 0.001f));
  }

  @Test
  void clipSwitchOnlyEntryAndRootBlendedHoldExitPreventPopsAndBackwardReversals() {
    final Object dashClip = new Object();
    final Object swingClip = new Object();
    final float[] p0 = pose(0.0f);
    final float[] p1 = pose(30.0f);
    final float[] p2 = pose(60.0f);
    final float[] p3 = pose(90.0f);

    // Tick 1 (first tick) -> Tick 2 (starts moving -> HOLD_EXIT) -> Tick 3 (moving -> BACKWARD)
    skinInto(p0, this.mesh);
    this.blend.recordForward(1, p0, p1, new Matrix4f().translation(0.0f, 0.0f, 0.0f), null, -1, dashClip, true);
    skinInto(p1, this.mesh);
    this.blend.recordForward(2, p1, p2, new Matrix4f().translation(40.0f, 0.0f, 0.0f), null, -1, dashClip, true);
    assertEquals(HdPoseBlend.Mode.HOLD_EXIT, this.blend.mode(), "moving out of initial FORWARD uses HOLD_EXIT");
    skinInto(p2, this.mesh);
    this.blend.recordForward(3, p2, p3, new Matrix4f().translation(80.0f, 0.0f, 0.0f), null, -1, dashClip, true);
    assertEquals(HdPoseBlend.Mode.BACKWARD, this.blend.mode(), "moving root stays BACKWARD");

    // Tick 4: root stops on SAME clip -> stays BACKWARD (clip-switch-only entry prevents mid-clip catchup jump)
    skinInto(p3, this.mesh);
    this.blend.recordForward(4, p3, p0, new Matrix4f().translation(80.0f, 0.0f, 0.0f), null, -1, dashClip, true);
    assertEquals(HdPoseBlend.Mode.BACKWARD, this.blend.mode(), "same-clip stop stays BACKWARD");

    // Tick 5: clip switches to swingClip while stationary -> enters FORWARD cleanly
    skinInto(p0, this.mesh);
    this.blend.recordForward(5, p0, p1, new Matrix4f().translation(80.0f, 0.0f, 0.0f), weaponOf(p0, new Matrix4f().translation(80.0f, 0.0f, 0.0f)), 2, swingClip, true);
    assertEquals(HdPoseBlend.Mode.FORWARD, this.blend.mode(), "clip switch while stationary enters FORWARD");
    this.blend.blend(1.0f / 3.0f, 0.0f);
    this.blend.blend(2.0f / 3.0f, 1.0f / 3.0f);
    this.blend.blend(1.0f, 2.0f / 3.0f);

    // Tick 6: starts moving on SAME swingClip -> enters HOLD_EXIT (limbs hold p1, root blends 80 -> 110)
    skinInto(p1, this.mesh);
    final float[] exactP1 = this.mesh.clone();
    this.blend.recordForward(6, p1, p2, new Matrix4f().translation(110.0f, 0.0f, 0.0f), weaponOf(p1, new Matrix4f().translation(110.0f, 0.0f, 0.0f)), 2, swingClip, true);
    assertEquals(HdPoseBlend.Mode.HOLD_EXIT, this.blend.mode(), "mid-clip movement out of FORWARD uses HOLD_EXIT");
    assertEquals(2, this.blend.holdExitTicks);

    this.blend.blend(1.0f / 3.0f, 0.0f);
    assertArrayEquals(exactP1, this.mesh, 0.0f, "HOLD_EXIT holds limbs at current tick T (no backward reversal)");
    assertEquals(90.0f, this.body.m30(), 0.05f, "HOLD_EXIT smoothly backward-blends root instead of snapping");

    this.blend.blend(2.0f / 3.0f, 1.0f / 3.0f);
    assertEquals(100.0f, this.body.m30(), 0.05f);

    // Tick 7: next tick returns monotonically to BACKWARD
    skinInto(p2, this.mesh);
    this.blend.recordForward(7, p2, p3, new Matrix4f().translation(140.0f, 0.0f, 0.0f), weaponOf(p2, new Matrix4f().translation(140.0f, 0.0f, 0.0f)), 2, swingClip, true);
    assertEquals(HdPoseBlend.Mode.BACKWARD, this.blend.mode());
  }

  @Test
  void inPlaceRootRotationExitsForwardViaHoldExitAndBlocksForwardEntry() {
    final Object clipA = new Object();
    final Object clipB = new Object();
    final Object clipC = new Object();
    final float[] p0 = pose(0.0f);
    final float[] p1 = pose(30.0f);
    final float[] p2 = pose(60.0f);

    final Matrix4f rot0 = new Matrix4f().translation(50.0f, 0.0f, 0.0f).rotateY(0.0f);
    final Matrix4f rot20 = new Matrix4f().translation(50.0f, 0.0f, 0.0f).rotateY((float)Math.toRadians(20.0));
    final Matrix4f rot40 = new Matrix4f().translation(50.0f, 0.0f, 0.0f).rotateY((float)Math.toRadians(40.0));

    // Tick 1: stationary initial tick enters FORWARD
    skinInto(p0, this.mesh);
    this.blend.recordForward(1, p0, p1, rot0, null, -1, clipA, true);
    assertEquals(HdPoseBlend.Mode.FORWARD, this.blend.mode());

    // Tick 2: in-place 20 deg root rotation (zero translation) exits FORWARD via HOLD_EXIT
    skinInto(p1, this.mesh);
    this.blend.recordForward(2, p1, p2, rot20, null, -1, clipA, true);
    assertEquals(HdPoseBlend.Mode.HOLD_EXIT, this.blend.mode(), "in-place root rotation must exit FORWARD via HOLD_EXIT");

    // Tick 3: continuing in-place rotation on clip switch must stay BACKWARD (cannot re-enter FORWARD while rotating)
    skinInto(p2, this.mesh);
    this.blend.recordForward(3, p2, p0, rot40, null, -1, clipB, true);
    assertEquals(HdPoseBlend.Mode.BACKWARD, this.blend.mode(), "in-place root rotation must block FORWARD entry");

    // Tick 4: rotation stops (stays at 40 deg) on clip switch -> re-enters FORWARD cleanly
    skinInto(p0, this.mesh);
    this.blend.recordForward(4, p0, p1, rot40, null, -1, clipC, true);
    assertEquals(HdPoseBlend.Mode.FORWARD, this.blend.mode(), "stationary clip switch after rotation stops re-enters FORWARD");
  }
}
