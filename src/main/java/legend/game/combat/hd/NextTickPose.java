package legend.game.combat.hd;

import legend.core.gte.GsCOORDINATE2;
import legend.core.gte.ModelPart10;
import legend.game.types.Keyframe0c;
import legend.game.types.Model124;
import org.joml.Quaternionf;

/**
 * Read-only predictor of the next 20 Hz battle tick's native part transforms for {@link Model124}.
 * <p>
 * Mirrors {@link legend.game.Models#animateModel(Model124, int)} into a reusable scratch {@link Model124}
 * without mutating the live game model, preserving {@link GsCOORDINATE2#super_} hierarchy and clearing
 * {@link GsCOORDINATE2#flg} so downstream {@code GsGetLw} / weapon reach solvers compute exact next-tick
 * world-space axes.
 */
final class NextTickPose {
  /** Default-ON flag for Stage 1 gated-split forward battle animation; pass {@code -Dhdbattle.forwardAnim=false} to opt out. */
  static final boolean ENABLED = isEnabled(System.getProperty("hdbattle.forwardAnim", "true"));

  static boolean isEnabled(final String propertyValue) {
    return !"false".equalsIgnoreCase(propertyValue == null ? "true" : propertyValue);
  }

  private Model124 scratch;
  private ModelPart10[] lastSourceParts;
  private GsCOORDINATE2 lastSourceRoot;
  private final Quaternionf tempQuat = new Quaternionf();

  /**
   * Populates {@link #scratch()} with the exact part transforms and animation counters that
   * {@code Models.animateModel(src)} will produce on the next 20 Hz battle tick, without mutating {@code src}.
   *
   * @return {@code true} if the next tick is deterministically predictable; {@code false} when the clip is
   *         paused, at its final frame, uses repeat-frame guarding, or has invalid keyframe bounds.
   */
  boolean predict(final Model124 src) {
    if(src == null || src.modelParts_00 == null || src.modelParts_00.length == 0
      || src.keyframes_90 == null || src.keyframes_90.length == 0) {
      return false;
    }
    if(src.animationState_9c != 1 || src.remainingFrames_9e <= 0 || src.ub_a3 != 0) {
      return false;
    }
    final int baseFpk = Math.round(2 * src.interpolationScale);
    final int effectiveFpk = src.disableInterpolation_a2 ? baseFpk / 2 : baseFpk;
    if(effectiveFpk <= 0 || src.subFrameIndex < 0 || src.subFrameIndex >= effectiveFpk) {
      return false;
    }
    final int k = src.currentKeyframe_94;
    if(k < 0 || k >= src.keyframes_90.length) {
      return false;
    }
    final Keyframe0c[] targetKey = src.keyframes_90[k];
    final int partCount = src.modelParts_00.length;
    if(targetKey == null || targetKey.length < partCount) {
      return false;
    }

    this.ensureScratch(src, partCount);

    this.scratch.coord2_14.coord.set(src.coord2_14.coord);
    this.scratch.coord2_14.transforms.set(src.coord2_14.transforms);
    this.scratch.coord2_14.super_ = null;
    this.scratch.coord2_14.flg = 0;

    final boolean isKeyframeStep = src.subFrameIndex == effectiveFpk - 1;
    final float interpScale = (src.subFrameIndex + 1.0f) / effectiveFpk;

    for(int i = 0; i < partCount; i++) {
      final GsCOORDINATE2 srcC = src.modelParts_00[i].coord2_04;
      final GsCOORDINATE2 dstC = this.scratch.modelParts_00[i].coord2_04;
      final Keyframe0c kf = targetKey[i];
      if(srcC == null || kf == null) {
        return false;
      }

      dstC.flg = 0;
      if(isKeyframeStep) {
        dstC.transforms.quat.set(kf.quat);
        dstC.transforms.trans.set(kf.translate_06);
        dstC.coord.rotation(dstC.transforms.quat);
        dstC.coord.transfer.set(dstC.transforms.trans);
      } else {
        srcC.transforms.trans.lerp(kf.translate_06, interpScale, dstC.coord.transfer);
        this.tempQuat.set(srcC.transforms.quat).nlerp(kf.quat, interpScale);
        dstC.transforms.quat.set(this.tempQuat);
        dstC.transforms.trans.set(srcC.transforms.trans);
        dstC.coord.rotation(this.tempQuat);
      }
    }

    this.scratch.keyframes_90 = src.keyframes_90;
    this.scratch.partCount_98 = src.partCount_98;
    this.scratch.totalFrames_9a = src.totalFrames_9a;
    this.scratch.animationState_9c = src.animationState_9c;
    this.scratch.disableInterpolation_a2 = src.disableInterpolation_a2;
    this.scratch.interpolationScale = src.interpolationScale;
    this.scratch.partInvisible_f4 = src.partInvisible_f4;
    if(isKeyframeStep) {
      this.scratch.currentKeyframe_94 = k + 1;
      this.scratch.remainingFrames_9e = src.remainingFrames_9e - 1;
      this.scratch.subFrameIndex = 0;
    } else {
      this.scratch.currentKeyframe_94 = k;
      this.scratch.remainingFrames_9e = src.remainingFrames_9e;
      this.scratch.subFrameIndex = src.subFrameIndex + 1;
    }
    return true;
  }

  /** Reusable scratch model populated by the last successful {@link #predict(Model124)} call. */
  Model124 scratch() {
    return this.scratch;
  }

  private void ensureScratch(final Model124 src, final int partCount) {
    if(this.scratch == null || this.scratch.modelParts_00 == null || this.scratch.modelParts_00.length != partCount) {
      final Model124 copy = new Model124("next-tick-scratch");
      copy.modelParts_00 = new ModelPart10[partCount];
      for(int i = 0; i < partCount; i++) {
        final ModelPart10 part = new ModelPart10();
        part.coord2_04 = new GsCOORDINATE2();
        copy.modelParts_00[i] = part;
      }
      this.scratch = copy;
      this.lastSourceParts = null;
      this.lastSourceRoot = null;
    }

    if(this.lastSourceParts != src.modelParts_00 || this.lastSourceRoot != src.coord2_14) {
      for(int i = 0; i < partCount; i++) {
        final GsCOORDINATE2 srcC = src.modelParts_00[i].coord2_04;
        final GsCOORDINATE2 parent = srcC == null ? null : srcC.super_;
        int mapped = -1;
        if(parent == src.coord2_14) {
          mapped = -2;
        } else if(parent != null) {
          for(int p = 0; p < partCount; p++) {
            if(src.modelParts_00[p].coord2_04 == parent) {
              mapped = p;
              break;
            }
          }
        }
        final GsCOORDINATE2 dstC = this.scratch.modelParts_00[i].coord2_04;
        dstC.super_ = mapped == -2 ? this.scratch.coord2_14 : mapped >= 0 ? this.scratch.modelParts_00[mapped].coord2_04 : null;
      }
      this.lastSourceParts = src.modelParts_00;
      this.lastSourceRoot = src.coord2_14;
    }
  }
}
