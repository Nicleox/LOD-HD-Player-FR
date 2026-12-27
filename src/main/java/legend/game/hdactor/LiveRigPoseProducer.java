package legend.game.hdactor;

import com.google.gson.JsonObject;
import legend.game.types.Model124;
import org.joml.Quaternionf;
import org.joml.Matrix3f;
import org.joml.Vector3f;
import java.util.ArrayList;
import java.util.List;
import static legend.game.hdactor.HdActorManifest.*;

public final class LiveRigPoseProducer extends ActorPose {
  private record Limit(int joint, int reference, float radians) { }
  private record Blend(int joint, int second, float weight) { }
  private final List<Blend> blends = new ArrayList<>();
  private final Quaternionf secondRotation = new Quaternionf();
  private final List<Limit> limits = new ArrayList<>();
  private final float scale;
  private final int root;
  private final Vector3f reference, target;
  private final Matrix3f linear = new Matrix3f();
  private final Quaternionf relativeRotation = new Quaternionf();
  private final Vector3f origin = new Vector3f();

  LiveRigPoseProducer(final JsonObject rig) {
    super(rig, rig.getAsJsonArray("parents").size());
    keys(rig, "mode native_parts scale root_part root_reference root_target parents pivots native_drivers rotation_bases joint_limits detached_parts rotation_blends");
    this.scale = number(rig.get("scale"));
    require(this.scale > 0, "scale");
    this.root = integer(rig.get("root_part"), 0, this.parts - 1);
    this.reference = vector(rig.get("root_reference"));
    this.target = vector(rig.get("root_target"));
    final int n = this.joints();
    final boolean[] detached = new boolean[this.parts];
    for(final var part : optional(rig, "detached_parts")) detached[integer(part, 0, this.parts - 1)] = true;
    for(final String field : List.of("native_drivers", "pivots", "rotation_bases")) {
      require(rig.getAsJsonArray(field).size() == n, field);
    }
    int roots = 0;
    for(int j = 0; j < n; j++) {
      this.drivers[j] = integer(rig.getAsJsonArray("native_drivers").get(j), 0, this.parts - 1);
      this.parents[j] = integer(rig.getAsJsonArray("parents").get(j), -1, n - 1);
      if(this.parents[j] < 0) roots++;
      this.pivots[j] = vector(rig.getAsJsonArray("pivots").get(j));
      final var rows = rig.getAsJsonArray("rotation_bases").get(j).getAsJsonArray();
      require(rows.size() == 3, "basis");
      for(int r = 0; r < 3; r++) this.bases[j].setRow(r, vector(rows.get(r)));
      require(Math.abs(this.bases[j].determinant() - 1) < 1e-4, "rotation");
    }
    require(roots == 1, "root");
    // native_drivers supplies the first part and still owns detached translation.
    final boolean[] blended = new boolean[n];
    for(final var item : optional(rig, "rotation_blends")) {
      final var b = item.getAsJsonObject();
      keys(b, "joint second weight");
      final int joint = integer(b.get("joint"), 0, n - 1);
      final float weight = number(b.get("weight"));
      require(!blended[joint] && weight >= 0 && weight <= 1, "rotation blend");
      blended[joint] = true;
      this.blends.add(new Blend(joint, integer(b.get("second"), 0, this.parts - 1), weight));
    }
    final boolean[] visited = new boolean[n];
    for(int at = 0; at < n;) {
      final int before = at;
      for(int j = 0; j < n; j++) {
        if(!visited[j] && (this.parents[j] < 0 || visited[this.parents[j]])) {
          visited[j] = true;
          this.order[at++] = j;
          // An independently translating part also interpolates as an independent root.
          if(detached[this.drivers[j]] && this.parents[j] >= 0) this.parents[j] = -2;
        }
      }
      require(at > before, "cycle");
    }
    for(final var item : optional(rig, "joint_limits")) {
      final var l = item.getAsJsonObject();
      keys(l, "joint reference max_degrees");
      final float cap = number(l.get("max_degrees"));
      require(cap >= 0 && cap <= 180, "joint limit");
      this.limits.add(new Limit(integer(l.get("joint"), 0, n - 1), integer(l.get("reference"), 0, n - 1),
        (float)Math.toRadians(cap)));
    }
  }

  @Override public int parentOf(final int j) { return Math.max(-1, this.parents[j]); }

  public void solve(final Model124 model, final float[] out) {
    this.check(model, out);
    for(int j = 0; j < this.joints(); j++) {
      this.rotations[j].set(model.modelParts_00[this.drivers[j]].coord2_04.coord).mul(this.bases[j]);
    }
    // Slerp selects the shorter arc. Apply the calibrated basis only after mixing.
    for(final var b : this.blends) {
      final int j = b.joint();
      final var first = this.relativeRotation.setFromUnnormalized(this.linear.set(model.modelParts_00[this.drivers[j]].coord2_04.coord));
      final var second = this.secondRotation.setFromUnnormalized(this.linear.set(model.modelParts_00[b.second()].coord2_04.coord));
      this.rotations[j].rotation(first.slerp(second, b.weight()).normalize()).mul(this.bases[j]);
    }
    for(final var l : this.limits) {
      final var ref = this.rotations[l.reference()];
      final var relative = this.linear.set(ref).transpose().mul(this.rotations[l.joint()]);
      final float angle = (float)Math.acos(Math.clamp((relative.m00() + relative.m11() + relative.m22() - 1) / 2, -1f, 1f));
      if(angle > l.radians()) {
        // Extract the axis from the quaternion's vector part. The skew part of
        // the matrix approaches zero at a half turn even for a unit rotation.
        final var q = this.relativeRotation.setFromNormalized(relative);
        final float sign = q.w < 0 ? -1f : 1f;
        q.rotationAxis(l.radians(), sign * q.x, sign * q.y, sign * q.z);
        this.rotations[l.joint()].set(ref).mul(this.linear.rotation(q));
      }
    }
    for(final int j : this.order) {
      final int parent = this.parents[j];
      final var position = this.positions[j];
      if(parent < 0) {
        final int part = parent == -1 ? this.root : this.drivers[j];
        position.set(model.modelParts_00[part].coord2_04.coord.transfer).sub(this.reference).add(this.target);
      } else {
        this.rotations[parent].transform(position.set(this.pivots[j]).sub(this.pivots[parent])).mul(this.scale);
        position.add(this.positions[parent]);
      }
      this.linear.set(this.rotations[j]).scale(this.scale);
      this.linear.transform(this.pivots[j], this.origin).negate().add(position);
      this.write(j, this.linear, this.origin, out);
    }
  }
}
