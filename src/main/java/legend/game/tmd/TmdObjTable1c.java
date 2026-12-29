package legend.game.tmd;

import legend.core.renderer.Obj;
import legend.game.unpacker.FileData;

import javax.annotation.Nullable;
import java.util.Objects;

/** Native TMD part with the game's lazily allocated draw object. */
public class TmdObjTable1c extends TmdPart {
  Obj obj;
  @Nullable
  private Obj roundedObj;
  @Nullable
  private TmdRingSubdivider.Stats roundedStats;
  @Nullable
  private Object roundedPlanKey;
  private boolean roundedChecked;
  private boolean roundedForTranslucent;

  public TmdObjTable1c(final String name, final FileData data, final FileData baseOffset) {
    super(name, data, baseOffset);
  }

  public Obj getObj() {
    if(this.obj == null) {
      this.obj = TmdObjLoader.fromObjTable(this.name, this);
    }

    return this.obj;
  }

  @Nullable
  public Obj getOrBuildRoundedObj(final boolean drawTranslucent) {
    return this.getOrBuildRoundedObj(drawTranslucent, null, null);
  }

  @Nullable
  public Obj getOrBuildRoundedObj(
    final boolean drawTranslucent,
    @Nullable final TmdRingSubdivider.FaceBlockMatcher faceBlockMatcher,
    @Nullable final Object planKey
  ) {
    return this.getOrBuildRoundedObj(drawTranslucent, faceBlockMatcher, planKey, 0);
  }

  private int detail;
  private float radius = -1;

  public float effectRadius() {
    if(this.radius < 0) {
      this.radius = 0;
      for(final var vertex : this.vert_top_00) {
        this.radius = Math.max(this.radius, vertex.length());
      }
    }
    return this.radius;
  }

  @Nullable
  public Obj getOrBuildRoundedObj(final boolean drawTranslucent, @Nullable final TmdRingSubdivider.FaceBlockMatcher faceBlockMatcher,
                                  @Nullable final Object planKey, final int target) {
    // Retain the highest requested tier for this plan, including when several instances share a mesh.
    if(this.roundedChecked && target <= this.detail && this.roundedForTranslucent == drawTranslucent && Objects.equals(this.roundedPlanKey, planKey)) {
      return this.roundedObj;
    }

    this.clearRoundedObj();
    this.detail = target;
    final TmdRingSubdivider.Result result = TmdRingSubdivider.subdivide(this, 0, 0, 0, drawTranslucent, faceBlockMatcher, target);
    this.roundedStats = result.stats();
    this.roundedPlanKey = planKey;
    this.roundedForTranslucent = drawTranslucent;
    this.roundedChecked = true;
    if(result.part() != null) {
      this.roundedObj = TmdObjLoader.fromCpuMesh(this.name + " (rounded)", result.part());
    }
    return this.roundedObj;
  }

  @Nullable
  public TmdRingSubdivider.Stats getRoundedStats() {
    return this.roundedStats;
  }

  public void clearRoundedObj() {
    if(this.roundedObj != null) {
      this.roundedObj.delete();
      this.roundedObj = null;
    }
    this.roundedStats = null;
    this.roundedPlanKey = null;
    this.roundedChecked = false;
  }

  public void delete() {
    if(this.obj != null) {
      this.obj.delete();
    }

    this.obj = null;
    this.clearRoundedObj();
  }

  @Override
  public String toString() {
    return this.name + ' ' + super.toString();
  }

  /** Kept on TmdObjTable1c, where upstream Severed Chains declares it, so existing compiled mods keep linking. */
  public record Primitive(int offset, int width, int header, byte[][] data) { }
}
