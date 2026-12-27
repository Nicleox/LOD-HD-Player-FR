package legend.game.hdactor;

/**
 * Tangents for meshes that do not carry them. The result follows the glTF convention: {@code tangent.xyz} points along increasing u, and
 * {@code bitangent = cross(normal, tangent) * w} points up in the normal map, which is decreasing v because glTF puts v = 0 at the top of the image.
 * Every output is finite and unit length, whatever the triangles look like.
 */
public final class TangentGenerator {
  private TangentGenerator() { }

  /** Four floats per vertex. The indices must already be in range. */
  public static float[] generate(final float[] positions, final float[] normals, final float[] uvs, final int[] indices) {
    final int count = positions.length / 3;
    final double[] along = new double[count * 3];
    final double[] up = new double[count * 3];

    for(int i = 0; i + 2 < indices.length; i += 3) {
      final int a = indices[i];
      final int b = indices[i + 1];
      final int c = indices[i + 2];

      final double e1x = positions[b * 3] - (double)positions[a * 3];
      final double e1y = positions[b * 3 + 1] - (double)positions[a * 3 + 1];
      final double e1z = positions[b * 3 + 2] - (double)positions[a * 3 + 2];
      final double e2x = positions[c * 3] - (double)positions[a * 3];
      final double e2y = positions[c * 3 + 1] - (double)positions[a * 3 + 1];
      final double e2z = positions[c * 3 + 2] - (double)positions[a * 3 + 2];
      final double du1 = uvs[b * 2] - (double)uvs[a * 2];
      final double dv1 = uvs[b * 2 + 1] - (double)uvs[a * 2 + 1];
      final double du2 = uvs[c * 2] - (double)uvs[a * 2];
      final double dv2 = uvs[c * 2 + 1] - (double)uvs[a * 2 + 1];

      final double det = du1 * dv2 - du2 * dv1;

      // A triangle with no area in UV space says nothing about the direction
      if(!(Math.abs(det) > 1.0e-12)) {
        continue;
      }

      final double r = 1.0 / det;
      final double tx = (e1x * dv2 - e2x * dv1) * r;
      final double ty = (e1y * dv2 - e2y * dv1) * r;
      final double tz = (e1z * dv2 - e2z * dv1) * r;
      // -dP/dv
      final double bx = -(e2x * du1 - e1x * du2) * r;
      final double by = -(e2y * du1 - e1y * du2) * r;
      final double bz = -(e2z * du1 - e1z * du2) * r;

      for(final int v : new int[] {a, b, c}) {
        along[v * 3] += tx;
        along[v * 3 + 1] += ty;
        along[v * 3 + 2] += tz;
        up[v * 3] += bx;
        up[v * 3 + 1] += by;
        up[v * 3 + 2] += bz;
      }
    }

    final float[] out = new float[count * 4];

    for(int v = 0; v < count; v++) {
      double nx = normals[v * 3];
      double ny = normals[v * 3 + 1];
      double nz = normals[v * 3 + 2];
      final double nl = Math.sqrt(nx * nx + ny * ny + nz * nz);

      if(nl > 1.0e-9) {
        nx /= nl;
        ny /= nl;
        nz /= nl;
      } else {
        nx = 0;
        ny = 0;
        nz = 1;
      }

      double tx = along[v * 3];
      double ty = along[v * 3 + 1];
      double tz = along[v * 3 + 2];
      final double d = tx * nx + ty * ny + tz * nz;
      tx -= nx * d;
      ty -= ny * d;
      tz -= nz * d;
      double tl = Math.sqrt(tx * tx + ty * ty + tz * tz);

      if(!(tl > 1.0e-9) || !Double.isFinite(tl)) {
        // Any direction at right angles to the normal
        final boolean useX = Math.abs(nx) < 0.9;
        final double ax = useX ? 1 : 0;
        final double ay = useX ? 0 : 1;
        final double dot = ax * nx + ay * ny;
        tx = ax - nx * dot;
        ty = ay - ny * dot;
        tz = -nz * dot;
        tl = Math.sqrt(tx * tx + ty * ty + tz * tz);
      }

      tx /= tl;
      ty /= tl;
      tz /= tl;

      final double cx = ny * tz - nz * ty;
      final double cy = nz * tx - nx * tz;
      final double cz = nx * ty - ny * tx;
      final double side = cx * up[v * 3] + cy * up[v * 3 + 1] + cz * up[v * 3 + 2];

      out[v * 4] = (float)tx;
      out[v * 4 + 1] = (float)ty;
      out[v * 4 + 2] = (float)tz;
      out[v * 4 + 3] = side < 0 ? -1.0f : 1.0f;
    }

    return out;
  }
}
