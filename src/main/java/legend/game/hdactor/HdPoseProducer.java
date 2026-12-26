package legend.game.hdactor;

import com.google.gson.*;
import legend.game.types.Model124;
import org.joml.Matrix3f;
import org.joml.Vector3f;
import static legend.game.hdactor.HdActorManifest.*;

/** Model-space affine rows followed by inverse-transpose rows, 21 floats per joint. */
public interface HdPoseProducer {
  int joints();
  int parentOf(int joint);
  int[] jointOrder();
  Vector3f pivotOf(int joint);
  void solve(Model124 model, float[] palette);

  static HdPoseProducer create(final String rig) {
    final JsonObject data = JsonParser.parseString(rig).getAsJsonObject();
    return switch(string(data, "mode")) {
      case "flat_parts_v1" -> new FlatPartPoseProducer(data);
      case "live_rig_v1" -> new LiveRigPoseProducer(data);
      default -> throw new IllegalArgumentException("Unknown rig mode");
    };
  }
}

abstract class ActorPose implements HdPoseProducer {
  final int parts;
  final int[] drivers, parents, order;
  final Matrix3f[] bases, rotations;
  final Vector3f[] pivots, positions;
  private final Matrix3f normal = new Matrix3f();

  ActorPose(final JsonObject rig, final int count) {
    this.parts = integer(rig.get("native_parts"), 1, 64);
    require(count >= 1 && count <= 96, "joints");
    this.drivers = new int[count];
    this.parents = new int[count];
    this.order = new int[count];
    this.bases = new Matrix3f[count];
    this.rotations = new Matrix3f[count];
    this.pivots = new Vector3f[count];
    this.positions = new Vector3f[count];
    for(int j = 0; j < count; j++) {
      this.order[j] = j;
      this.parents[j] = -1;
      this.bases[j] = new Matrix3f();
      this.rotations[j] = new Matrix3f();
      this.positions[j] = new Vector3f();
    }
  }

  public int joints() { return this.order.length; }
  public int[] jointOrder() { return this.order.clone(); }
  public int parentOf(final int j) { return this.parents[j]; }
  public Vector3f pivotOf(final int j) { return new Vector3f(this.pivots[j]); }

  static float number(final JsonElement value) {
    require(value.getAsJsonPrimitive().isNumber() && Float.isFinite(value.getAsFloat()), "finite number");
    return value.getAsFloat();
  }

  static Vector3f vector(final JsonElement value) {
    final var a = value.getAsJsonArray();
    require(a.size() == 3, "vector");
    return new Vector3f(number(a.get(0)), number(a.get(1)), number(a.get(2)));
  }

  final void check(final Model124 model, final float[] palette) {
    require(model.modelParts_00.length == this.parts && palette.length == this.joints() * 21, "pose layout");
  }

  final void write(final int joint, final Matrix3f linear, final Vector3f origin, final float[] out) {
    require(linear.isFinite() && linear.determinant() > 0 && origin.isFinite(), "pose");
    this.normal.set(linear).invert().transpose();
    require(this.normal.isFinite(), "normal");
    final int start = joint * 21;
    for(int r = 0; r < 3; r++) {
      for(int c = 0; c < 3; c++) {
        out[start + r * 4 + c] = linear.get(c, r);
        out[start + 12 + r * 3 + c] = this.normal.get(c, r);
      }
      out[start + r * 4 + 3] = origin.get(r);
    }
  }
}
