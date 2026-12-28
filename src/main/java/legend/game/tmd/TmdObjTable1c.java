package legend.game.tmd;

import legend.core.renderer.Obj;
import legend.game.unpacker.FileData;

import javax.annotation.Nullable;

/** Native TMD part with the game's lazily allocated draw object. */
public class TmdObjTable1c extends TmdPart {
  Obj obj;
  @Nullable
  private Obj roundedObj;
  @Nullable
  private TmdRingSubdivider.Stats roundedStats;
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
    if(this.roundedChecked && this.roundedForTranslucent == drawTranslucent) {
      return this.roundedObj;
    }

    this.clearRoundedObj();
    final TmdRingSubdivider.Result result = TmdRingSubdivider.subdivide(this, 0, 0, 0, drawTranslucent);
    this.roundedStats = result.stats();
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
