package legend.game.hdactor;

import com.google.gson.JsonObject;
import legend.core.MathHelper;
import legend.game.types.Model124;
import org.joml.Matrix3f;
import org.joml.Vector3f;
import static legend.game.hdactor.HdActorManifest.*;

public final class FlatPartPoseProducer extends ActorPose {
  private final Matrix3f registration;
  private final Vector3f[] offsets;

  FlatPartPoseProducer(final JsonObject rig) {
    super(rig, rig.has("joint_to_part") ? rig.getAsJsonArray("joint_to_part").size() : integer(rig.get("native_parts"), 1, 64));
    keys(rig, "mode native_parts source_scale source_axis_diagonal source_offset reference_raw_xyz_translation joint_to_part");
    final float scale = number(rig.get("source_scale"));
    final var axis = vector(rig.get("source_axis_diagonal"));
    require(scale > 0 && Math.abs(axis.x) == 1 && Math.abs(axis.y) == 1 && Math.abs(axis.z) == 1 &&
      axis.x * axis.y * axis.z > 0, "registration");
    this.registration = new Matrix3f().scaling(axis.mul(scale));
    final var inverse = new Matrix3f(this.registration).invert();
    final var offset = vector(rig.get("source_offset"));
    final var refs = rig.getAsJsonArray("reference_raw_xyz_translation");
    require(refs.size() == this.parts, "references");
    this.offsets = new Vector3f[this.joints()];
    for(int j = 0; j < this.joints(); j++) {
      this.drivers[j] = rig.has("joint_to_part") ? integer(rig.getAsJsonArray("joint_to_part").get(j), 0, this.parts - 1) : j;
      final var ref = refs.get(this.drivers[j]).getAsJsonArray();
      require(ref.size() == 6, "reference");
      this.bases[j].rotationZYX(MathHelper.psxDegToRad(integer(ref.get(2), -32768, 65535)),
        MathHelper.psxDegToRad(integer(ref.get(1), -32768, 65535)),
        MathHelper.psxDegToRad(integer(ref.get(0), -32768, 65535))).transpose();
      this.offsets[j] = new Vector3f(offset).sub(number(ref.get(3)), number(ref.get(4)), number(ref.get(5)));
      this.pivots[j] = inverse.transform(new Vector3f(this.offsets[j]).negate());
    }
  }

  public void solve(final Model124 model, final float[] out) {
    this.check(model, out);
    for(int j = 0; j < this.joints(); j++) {
      final var coord = model.modelParts_00[this.drivers[j]].coord2_04.coord;
      final var delta = this.rotations[j].set(coord).mul(this.bases[j]);
      delta.transform(this.offsets[j], this.positions[j]).add(coord.transfer);
      this.write(j, delta.mul(this.registration), this.positions[j], out);
    }
  }
}
