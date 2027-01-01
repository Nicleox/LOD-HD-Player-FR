package legend.game.tmd;

import org.joml.Vector3f;

/** Ties the vertices that {@link TmdSmoother} adds to the corners of the original face, for the effects that move those corners one by one. */
public final class CurvedVertices {
  private final int[] corners;
  private final float[] weights;
  /** How far each vertex is from the flat face */
  private final float[] offsets;
  private int count;

  CurvedVertices(final int vertexCount) {
    this.corners = new int[vertexCount * 3];
    this.weights = new float[vertexCount * 3];
    this.offsets = new float[vertexCount * 3];
  }

  void add(final int[] corners, final float u, final float v, final float w, final float x, final float y, final float z) {
    final int offset = this.count++ * 3;
    System.arraycopy(corners, 0, this.corners, offset, 3);
    this.weights[offset] = u;
    this.weights[offset + 1] = v;
    this.weights[offset + 2] = w;
    this.offsets[offset] = x;
    this.offsets[offset + 1] = y;
    this.offsets[offset + 2] = z;
  }

  /** @param mesh the vertices to rewrite, in the layout of {@link TmdCpuMesh} */
  public void follow(final Vector3f[] vertices, final float[] mesh) {
    for(int i = 0; i < this.count; i++) {
      final int offset = i * 3;
      final Vector3f a = vertices[this.corners[offset]];
      final Vector3f b = vertices[this.corners[offset + 1]];
      final Vector3f c = vertices[this.corners[offset + 2]];
      final float u = this.weights[offset];
      final float v = this.weights[offset + 1];
      final float w = this.weights[offset + 2];
      final int out = i * TmdCpuMesh.VERTEX_SIZE;
      mesh[out] = a.x * u + b.x * v + c.x * w + this.offsets[offset];
      mesh[out + 1] = a.y * u + b.y * v + c.y * w + this.offsets[offset + 1];
      mesh[out + 2] = a.z * u + b.z * v + c.z * w + this.offsets[offset + 2];
    }
  }
}
