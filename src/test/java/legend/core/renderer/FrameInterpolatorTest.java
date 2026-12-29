package legend.core.renderer;

import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Smooth battles trial: blending, snapping, camera restore, exact last frame, late frames, and the setting being off. */
class FrameInterpolatorTest {
  private static final int FPS = 60;
  private static final float EPS = 1.0e-4f;

  private static final class Model extends QueuedModelTmd {
    Model() {
      super(null, null, null, null);
    }
  }

  private final List<Obj> objs = new ArrayList<>();
  private FrameInterpolator interpolator;
  private RenderBatch batch;
  private BasicCamera camera;

  @BeforeEach
  void setUp() {
    this.interpolator = new FrameInterpolator();
    this.batch = new RenderBatch(null, null);
    this.batch.modelPool.addType(Model.class, Model::new);
    this.batch.orthoPool.addType(Model.class, Model::new);
    this.camera = new BasicCamera(0.0f, 0.0f);
    this.camera.getView().identity();
  }

  @AfterEach
  void tearDown() {
    for(final Obj obj : this.objs) {
      obj.delete();
    }
  }

  private Obj obj(final String name) {
    final Obj obj = new MeshObj(name, new Mesh[0]);
    this.objs.add(obj);
    return obj;
  }

  /** What the game does at the start of a tick: the queue from the last tick is thrown away, then the tick requests interpolation */
  private void startTick(final int frames) {
    this.batch.reset();
    this.interpolator.request(frames, FPS);
  }

  private Model queue(final Obj obj, final float x, final float y, final float z) {
    final Model model = this.batch.modelPool.acquire(Model.class);
    model.obj = obj;
    model.interpolationMode = InterpolationMode.INDIVIDUAL;
    model.interpolationOwner = null;
    model.interpolationKey = null;
    model.transforms.identity().setTranslation(x, y, z);
    return model;
  }

  private void endTick() {
    this.interpolator.capture(this.batch, List.of(), this.camera, FPS);
  }

  /** Draws the frames of the tick that was just captured; returns the position of the model on each one */
  private List<Vector3f> draw(final Model model, final int frames) {
    final List<Vector3f> positions = new ArrayList<>();
    for(int frame = 0; frame < frames; frame++) {
      if(frame > 0) {
        assertTrue(this.interpolator.hasPendingFrame());
        this.interpolator.nextFrame();
      }

      this.interpolator.apply(this.batch, this.camera);
      positions.add(model.transforms.getTranslation(new Vector3f()));
      this.interpolator.restoreCamera(this.batch, this.camera);
    }

    assertFalse(this.interpolator.hasPendingFrame());
    return positions;
  }

  private Model tickAt(final Obj obj, final float x, final float y, final float z, final int frames) {
    this.startTick(frames);
    final Model model = this.queue(obj, x, y, z);
    this.endTick();
    return model;
  }

  @Test
  void blendsBetweenTheLastTwoTicksAndEndsExactlyOnTheQueuedTransform() {
    final Obj obj = this.obj("body");
    this.draw(this.tickAt(obj, 0.0f, 0.0f, 0.0f, 3), 3);

    final Model model = this.tickAt(obj, 90.0f, 30.0f, -60.0f, 3);
    final List<Vector3f> positions = this.draw(model, 3);

    assertEquals(30.0f, positions.get(0).x, EPS);
    assertEquals(10.0f, positions.get(0).y, EPS);
    assertEquals(-20.0f, positions.get(0).z, EPS);
    assertEquals(60.0f, positions.get(1).x, EPS);
    // The last frame of the tick is exactly what the tick queued
    assertEquals(90.0f, positions.get(2).x, 0.0f);
    assertEquals(30.0f, positions.get(2).y, 0.0f);
    assertEquals(-60.0f, positions.get(2).z, 0.0f);
  }

  @Test
  void blendsRotationAlongTheShortArcWithoutShrinking() {
    final Obj obj = this.obj("limb");
    this.draw(this.tickAt(obj, 0.0f, 0.0f, 0.0f, 3), 3);

    this.startTick(3);
    final Model model = this.queue(obj, 0.0f, 0.0f, 0.0f);
    model.transforms.rotationY((float)Math.toRadians(60.0));
    this.endTick();

    this.interpolator.apply(this.batch, this.camera);
    // A third of the way through the turn: 20 degrees, still a rotation (no shortened axes)
    final Quaternionf rotation = model.transforms.getNormalizedRotation(new Quaternionf());
    assertEquals(Math.toRadians(20.0), 2.0 * Math.asin(rotation.y), 1.0e-3);
    assertEquals(1.0f, model.transforms.getScale(new Vector3f()).x, EPS);
  }

  @Test
  void aJumpSnapsAndShowsTheTickOnEveryFrame() {
    final Obj obj = this.obj("body");
    this.draw(this.tickAt(obj, 0.0f, 0.0f, 0.0f, 3), 3);

    final Model model = this.tickAt(obj, 9000.0f, 0.0f, 0.0f, 3);
    for(final Vector3f position : this.draw(model, 3)) {
      assertEquals(9000.0f, position.x, 0.0f);
    }
  }

  @Test
  void aBodySnapsAsAWholeWhenOnePartJumps() {
    final Obj hand = this.obj("hand");
    final Obj foot = this.obj("foot");
    final Object body = new Object();

    this.startTick(3);
    final Model hand0 = this.queue(hand, 0.0f, 0.0f, 0.0f);
    final Model foot0 = this.queue(foot, 0.0f, 0.0f, 0.0f);
    hand0.interpolation(InterpolationMode.RIGID, body);
    foot0.interpolation(InterpolationMode.RIGID, body);
    this.endTick();
    this.draw(hand0, 3);

    // The foot stays where it is (so the body didn't move) but the hand swings 2000 units. The body is not jumping, so both blend.
    this.startTick(3);
    final Model hand1 = this.queue(hand, 2000.0f, 0.0f, 0.0f);
    final Model foot1 = this.queue(foot, 0.0f, 0.0f, 0.0f);
    hand1.interpolation(InterpolationMode.RIGID, body);
    foot1.interpolation(InterpolationMode.RIGID, body);
    this.endTick();
    this.interpolator.apply(this.batch, this.camera);
    assertEquals(2000.0f / 3.0f, hand1.transforms.m30(), 0.01f);

    // Now the whole body teleports: both parts have to show the tick's state, not just the one that went furthest
    this.interpolator.nextFrame();
    this.interpolator.nextFrame();
    this.startTick(3);
    final Model hand2 = this.queue(hand, 12000.0f, 0.0f, 0.0f);
    final Model foot2 = this.queue(foot, 10000.0f, 0.0f, 0.0f);
    hand2.interpolation(InterpolationMode.RIGID, body);
    foot2.interpolation(InterpolationMode.RIGID, body);
    this.endTick();
    this.interpolator.apply(this.batch, this.camera);
    assertEquals(12000.0f, hand2.transforms.m30(), 0.0f);
    assertEquals(10000.0f, foot2.transforms.m30(), 0.0f);
  }

  @Test
  void modelsThatBlendThemselvesAreLeftAlone() {
    final Obj obj = this.obj("hd body");
    this.draw(this.tickAt(obj, 0.0f, 0.0f, 0.0f, 3), 3);

    this.startTick(3);
    final Model model = this.queue(obj, 90.0f, 0.0f, 0.0f);
    model.interpolation(InterpolationMode.NONE, null);
    this.endTick();

    for(final Vector3f position : this.draw(model, 3)) {
      assertEquals(90.0f, position.x, 0.0f);
    }
  }

  @Test
  void poseBlendersAreCalledOncePerFrameWithTheRatioAndOnlyForTicksThatQueuedThem() {
    final List<Float> ratios = new ArrayList<>();
    final FrameInterpolator.PoseBlender blender = ratios::add;

    this.startTick(3);
    this.interpolator.addBlender(blender);
    this.endTick();
    for(int frame = 0; frame < 3; frame++) {
      if(frame > 0) {
        this.interpolator.nextFrame();
      }

      this.interpolator.apply(this.batch, this.camera);
    }

    assertEquals(3, ratios.size());
    assertEquals(1.0f / 3.0f, ratios.get(0), EPS);
    assertEquals(2.0f / 3.0f, ratios.get(1), EPS);
    assertEquals(1.0f, ratios.get(2), 0.0f);

    // The next tick didn't queue the body (e.g. it died): nothing calls it
    ratios.clear();
    this.startTick(3);
    this.endTick();
    this.interpolator.apply(this.batch, this.camera);
    assertTrue(ratios.isEmpty());
  }

  @Test
  void theCameraIsBlendedForTheGameToNeverSeeIt() {
    this.camera.getView().identity().setTranslation(0.0f, 0.0f, 0.0f);
    this.startTick(3);
    this.endTick();
    for(int frame = 0; frame < 3; frame++) {
      if(frame > 0) {
        this.interpolator.nextFrame();
      }

      this.interpolator.apply(this.batch, this.camera);
      this.interpolator.restoreCamera(this.batch, this.camera);
    }

    this.camera.getView().identity().setTranslation(0.0f, 0.0f, -90.0f);
    final Matrix4f queued = new Matrix4f(this.camera.getView());
    this.startTick(3);
    this.endTick();

    this.interpolator.apply(this.batch, this.camera);
    assertEquals(-30.0f, this.camera.getView().m32(), 0.01f);
    this.interpolator.restoreCamera(this.batch, this.camera);
    // Restored to exactly what the tick queued, so that the game reads the real camera
    assertEquals(queued, this.camera.getView());

    this.interpolator.nextFrame();
    this.interpolator.apply(this.batch, this.camera);
    assertEquals(-60.0f, this.camera.getView().m32(), 0.01f);
    this.interpolator.restoreCamera(this.batch, this.camera);
    assertEquals(queued, this.camera.getView());

    this.interpolator.nextFrame();
    this.interpolator.apply(this.batch, this.camera);
    assertEquals(queued, this.camera.getView());
    this.interpolator.restoreCamera(this.batch, this.camera);
    assertEquals(queued, this.camera.getView());
  }

  @Test
  void aCameraCutIsNeverBlended() {
    this.startTick(3);
    this.endTick();
    this.camera.getView().identity().setTranslation(0.0f, 0.0f, -9000.0f);
    final Matrix4f queued = new Matrix4f(this.camera.getView());
    this.startTick(3);
    this.endTick();

    this.interpolator.apply(this.batch, this.camera);
    assertEquals(queued, this.camera.getView());
  }

  @Test
  void theFirstTickAfterAResetHasNothingToBlendFrom() {
    final Obj obj = this.obj("body");
    this.draw(this.tickAt(obj, 0.0f, 0.0f, 0.0f, 3), 3);
    this.interpolator.reset();

    final Model model = this.tickAt(obj, 90.0f, 0.0f, 0.0f, 3);
    for(final Vector3f position : this.draw(model, 3)) {
      assertEquals(90.0f, position.x, 0.0f);
    }
  }

  @Test
  void aChangedNumberOfIdenticalModelsIsNotBlended() {
    final Obj obj = this.obj("particle");
    this.startTick(3);
    this.queue(obj, 0.0f, 0.0f, 0.0f);
    this.endTick();
    this.draw(this.batch.modelPool.size() > 0 ? (Model)this.batch.modelPool.get(0) : null, 3);

    this.startTick(3);
    final Model a = this.queue(obj, 30.0f, 0.0f, 0.0f);
    this.queue(obj, 60.0f, 0.0f, 0.0f);
    this.endTick();
    this.interpolator.apply(this.batch, this.camera);
    assertEquals(30.0f, a.transforms.m30(), 0.0f);
  }

  @Test
  void theUiIsNeverBlended() {
    final Obj obj = this.obj("ui");
    this.startTick(3);
    final Model ui0 = this.batch.orthoPool.acquire(Model.class);
    ui0.obj = obj;
    ui0.transforms.identity().setTranslation(0.0f, 0.0f, 0.0f);
    this.endTick();

    this.startTick(3);
    final Model ui1 = this.batch.orthoPool.acquire(Model.class);
    ui1.obj = obj;
    ui1.transforms.identity().setTranslation(60.0f, 0.0f, 0.0f);
    this.endTick();

    this.interpolator.apply(this.batch, this.camera);
    assertEquals(60.0f, ui1.transforms.m30(), 0.0f);
  }

  @Test
  void aTickThatDoesNotRequestInterpolationIsDrawnOnce() {
    final Obj obj = this.obj("body");
    this.startTick(1);
    final Model model = this.queue(obj, 90.0f, 0.0f, 0.0f);
    this.endTick();

    assertFalse(this.interpolator.isRequested());
    assertEquals(1, this.interpolator.frames());
    assertFalse(this.interpolator.hasPendingFrame());

    this.interpolator.apply(this.batch, this.camera);
    assertEquals(90.0f, model.transforms.m30(), 0.0f);
  }

  @Test
  void aFrameRateThatDoesNotMatchTheWindowResetsInterpolation() {
    final Obj obj = this.obj("body");
    this.draw(this.tickAt(obj, 0.0f, 0.0f, 0.0f, 3), 3);

    this.startTick(3);
    final Model model = this.queue(obj, 90.0f, 0.0f, 0.0f);
    // Something else (an FMV) changed the frame rate during the tick
    this.interpolator.capture(this.batch, List.of(), this.camera, 30);

    assertEquals(1, this.interpolator.frames());
    assertFalse(this.interpolator.hasPendingFrame());
    this.interpolator.apply(this.batch, this.camera);
    assertEquals(90.0f, model.transforms.m30(), 0.0f);
  }

  @Test
  void lateFramesAreDroppedButTheGameIsNeverToldToWait() {
    this.draw(this.tickAt(this.obj("body"), 0.0f, 0.0f, 0.0f, 3), 3);
    this.tickAt(this.obj("body"), 0.0f, 0.0f, 0.0f, 3);

    // One late frame: dropped, the tick still has a frame left that is drawn
    final java.util.concurrent.atomic.AtomicInteger late = new java.util.concurrent.atomic.AtomicInteger(1);
    assertFalse(this.interpolator.dropLateFrames(() -> late.getAndDecrement() > 0));
    assertTrue(this.interpolator.hasPendingFrame());
    assertEquals(1, this.interpolator.frameIndex());
  }

  @Test
  void lateFramesThatUseUpTheTickLetTheGameTickAtOnce() {
    this.tickAt(this.obj("body"), 0.0f, 0.0f, 0.0f, 3);

    // Everything is late: both remaining frames are dropped and the tick is over
    assertTrue(this.interpolator.dropLateFrames(() -> true));
    assertFalse(this.interpolator.hasPendingFrame());
  }

  @Test
  void framesAreNeverDroppedWhenNothingIsLate() {
    this.tickAt(this.obj("body"), 0.0f, 0.0f, 0.0f, 3);
    assertFalse(this.interpolator.dropLateFrames(() -> false));
    assertTrue(this.interpolator.hasPendingFrame());
    assertEquals(0, this.interpolator.frameIndex());
  }

  @Test
  void theSettingIsOffByDefaultAndOffMeansOneFramePerTick() {
    // The only switch is the launcher's -Dhdbattle.fps=60 or -Dhdbattle.fps=120. Missing, empty or anything else is the original rate.
    assertEquals(BattleFrameRate.FPS_20, BattleFrameRate.fromProperty(null));
    assertEquals(BattleFrameRate.FPS_20, BattleFrameRate.fromProperty(""));
    assertEquals(BattleFrameRate.FPS_20, BattleFrameRate.fromProperty("20"));
    assertEquals(BattleFrameRate.FPS_20, BattleFrameRate.fromProperty("90"));
    assertEquals(BattleFrameRate.FPS_20, BattleFrameRate.fromProperty("121"));
    assertEquals(BattleFrameRate.FPS_20, BattleFrameRate.fromProperty("240"));
    assertEquals(BattleFrameRate.FPS_20, BattleFrameRate.fromProperty("true"));
    assertEquals(BattleFrameRate.FPS_60, BattleFrameRate.fromProperty("60"));
    assertEquals(BattleFrameRate.FPS_60, BattleFrameRate.fromProperty(" 60 "));
    assertEquals(BattleFrameRate.FPS_120, BattleFrameRate.fromProperty("120"));
    assertEquals(BattleFrameRate.FPS_120, BattleFrameRate.fromProperty(" 120 "));

    // A battle that ticks 20 times a second and has the setting at 20 never asks for in-between frames, however many ticks go by
    final Obj obj = this.obj("body");
    for(int tick = 0; tick < 5; tick++) {
      this.startTick(BattleFrameRate.FPS_20.framesPerTick(20));
      final Model model = this.queue(obj, tick * 90.0f, 0.0f, 0.0f);
      this.endTick();
      assertFalse(this.interpolator.isRequested());
      assertFalse(this.interpolator.hasPendingFrame());
      this.interpolator.apply(this.batch, this.camera);
      assertEquals(tick * 90.0f, model.transforms.m30(), 0.0f);
    }
  }

  @Test
  void theSettingDecidesHowManyTimesATickIsDrawn() {
    assertEquals(1, BattleFrameRate.FPS_20.framesPerTick(20));
    assertEquals(3, BattleFrameRate.FPS_60.framesPerTick(20));
    assertEquals(2, BattleFrameRate.FPS_60.framesPerTick(30));
    assertEquals(1, BattleFrameRate.FPS_60.framesPerTick(60));
    assertEquals(1, BattleFrameRate.FPS_60.framesPerTick(0 + 120));
    assertEquals(20, BattleFrameRate.FPS_20.fps);
    assertEquals(6, BattleFrameRate.FPS_120.framesPerTick(20));
    assertEquals(4, BattleFrameRate.FPS_120.framesPerTick(30));
    assertEquals(2, BattleFrameRate.FPS_120.framesPerTick(60));
    assertEquals(1, BattleFrameRate.FPS_120.framesPerTick(120));
    assertEquals(1, BattleFrameRate.FPS_120.framesPerTick(240));
    assertEquals(60, BattleFrameRate.FPS_60.fps);
    assertEquals(120, BattleFrameRate.FPS_120.fps);
  }

  @Test
  void sixFramesPerTickBlendBetweenTicksAndEndExactlyOnTheQueuedTransform() {
    final Obj obj = this.obj("body");
    this.batch.reset();
    this.interpolator.request(6, 120);
    this.queue(obj, 0.0f, 0.0f, 0.0f);
    this.interpolator.capture(this.batch, List.of(), this.camera, 120);
    for(int frame = 0; frame < 6; frame++) {
      if(frame > 0) {
        assertTrue(this.interpolator.hasPendingFrame());
        this.interpolator.nextFrame();
      }
      this.interpolator.apply(this.batch, this.camera);
      this.interpolator.restoreCamera(this.batch, this.camera);
    }
    assertFalse(this.interpolator.hasPendingFrame());

    this.batch.reset();
    this.interpolator.request(6, 120);
    final Model model = this.queue(obj, 120.0f, 60.0f, -30.0f);
    this.interpolator.capture(this.batch, List.of(), this.camera, 120);
    final List<Vector3f> positions = this.draw(model, 6);
    for(int frame = 0; frame < 5; frame++) {
      final float ratio = (frame + 1.0f) / 6.0f;
      assertEquals(120.0f * ratio, positions.get(frame).x, EPS);
      assertEquals(60.0f * ratio, positions.get(frame).y, EPS);
      assertEquals(-30.0f * ratio, positions.get(frame).z, EPS);
    }
    assertEquals(120.0f, positions.get(5).x, 0.0f);
    assertEquals(60.0f, positions.get(5).y, 0.0f);
    assertEquals(-30.0f, positions.get(5).z, 0.0f);
  }

  private Model queueOrtho(final Obj obj, final float x, final float y, final float z) {
    final Model m = this.batch.orthoPool.acquire(Model.class);
    m.obj = obj;
    m.interpolationMode = InterpolationMode.INDIVIDUAL;
    m.interpolationOwner = null;
    m.interpolationKey = null;
    m.interpolateOrtho = false;
    m.transforms.identity().setTranslation(x, y, z);
    return m;
  }

  @Test
  void orthoPoolFreezesUiInterpolatesOptedInParticlesAndIgnoresDepthShift() {
    final Obj uiObj = this.obj("UI Box");
    final Obj particleObj = this.obj("2D Particle");
    final Object owner = new Object();

    // Tick 1
    this.startTick(2);
    this.queueOrtho(uiObj, 10.0f, 20.0f, 400.0f);
    this.queueOrtho(particleObj, 10.0f, 20.0f, 400.0f).interpolateOrtho(owner, "p1");
    this.interpolator.capture(this.batch, List.of(), this.camera, FPS);

    // Tick 2: large Z depth shift (500 > WORLD_JUMP=300) with small 2D screen move (20 px)
    this.startTick(2);
    final Model ui = this.queueOrtho(uiObj, 50.0f, 60.0f, 900.0f);
    final QueuedModelTmd p = this.queueOrtho(particleObj, 30.0f, 40.0f, 900.0f).interpolateOrtho(owner, "p1");
    this.interpolator.capture(this.batch, List.of(), this.camera, FPS);
    assertFalse(this.interpolator.isCameraCut());

    this.interpolator.apply(this.batch, this.camera);
    // Un-opted UI stays strictly frozen at tick-2 pose.
    assertEquals(50.0f, ui.transforms.m30(), EPS);
    assertEquals(60.0f, ui.transforms.m31(), EPS);
    // Opted-in 2D particle interpolates smoothly despite 500-unit Z shift.
    assertEquals(20.0f, p.transforms.m30(), EPS);
    assertEquals(30.0f, p.transforms.m31(), EPS);
  }

  @Test
  void orthoPoolSnapsOnCameraCutAndLargeScreenJump() {
    final Obj particleObj = this.obj("2D Particle Cut");
    final Object owner = new Object();

    // Tick 1
    this.startTick(2);
    this.queueOrtho(particleObj, 10.0f, 20.0f, 400.0f).interpolateOrtho(owner, "p1");
    this.interpolator.capture(this.batch, List.of(), this.camera, FPS);

    // Tick 2: large screen jump (> ORTHO_SCREEN_JUMP=100) without camera cut -> snaps.
    this.startTick(2);
    final QueuedModelTmd pJump = this.queueOrtho(particleObj, 150.0f, 20.0f, 400.0f).interpolateOrtho(owner, "p1");
    this.interpolator.capture(this.batch, List.of(), this.camera, FPS);
    this.interpolator.apply(this.batch, this.camera);
    assertEquals(150.0f, pJump.transforms.m30(), EPS);

    // Tick 3: huge camera cut -> suppresses even a small 10 px 2D move.
    this.camera.getView().translation(5000.0f, 0.0f, 0.0f);
    this.startTick(2);
    final QueuedModelTmd pCut = this.queueOrtho(particleObj, 160.0f, 20.0f, 400.0f).interpolateOrtho(owner, "p1");
    this.interpolator.capture(this.batch, List.of(), this.camera, FPS);
    assertTrue(this.interpolator.isCameraCut());
    this.interpolator.apply(this.batch, this.camera);
    assertEquals(160.0f, pCut.transforms.m30(), EPS);

    // reset() must clear cameraCut so a stale cut flag never lingers across pause/reset boundaries.
    this.interpolator.reset();
    assertFalse(this.interpolator.isCameraCut());
  }

  @Test
  void sixFramesPerTickCallPoseBlendersWithAllSixRatios() {
    final List<Float> ratios = new ArrayList<>();
    this.batch.reset();
    this.interpolator.request(6, 120);
    this.interpolator.addBlender(ratios::add);
    this.interpolator.capture(this.batch, List.of(), this.camera, 120);
    for(int frame = 0; frame < 6; frame++) {
      if(frame > 0) {
        this.interpolator.nextFrame();
      }
      this.interpolator.apply(this.batch, this.camera);
    }

    assertEquals(6, ratios.size());
    for(int frame = 0; frame < 5; frame++) {
      assertEquals((frame + 1.0f) / 6.0f, ratios.get(frame), EPS);
    }
    assertEquals(1.0f, ratios.get(5), 0.0f);
  }

  @Test
  void forwardRatioStartsAtZeroAndReachesFiveSixthsAt120Fps() {
    final List<Float> back = new ArrayList<>();
    final List<Float> fwd = new ArrayList<>();
    this.batch.reset();
    this.interpolator.request(6, 120);
    this.interpolator.addBlender(new FrameInterpolator.PoseBlender() {
      @Override public void blend(final float ratio) { throw new AssertionError("should call two-arg overload"); }
      @Override public void blend(final float ratio, final float forwardRatio) {
        back.add(ratio);
        fwd.add(forwardRatio);
      }
    });
    this.interpolator.capture(this.batch, List.of(), this.camera, 120);
    for(int frame = 0; frame < 6; frame++) {
      if(frame > 0) {
        this.interpolator.nextFrame();
      }
      this.interpolator.apply(this.batch, this.camera);
    }

    assertEquals(6, back.size());
    assertEquals(6, fwd.size());
    assertEquals(0.0f, fwd.get(0), 0.0f);
    for(int frame = 0; frame < 6; frame++) {
      assertEquals((frame + 1.0f) / 6.0f, back.get(frame), EPS);
      assertEquals(frame / 6.0f, fwd.get(frame), EPS);
    }

    // 20 FPS (frames == 1) reports 0.0f forwardRatio
    this.interpolator.reset();
    assertEquals(0.0f, this.interpolator.forwardRatio(), 0.0f);
  }
}
