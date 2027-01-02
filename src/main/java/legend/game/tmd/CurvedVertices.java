package legend.game.tmd;

import org.joml.Vector3f;

/** Ties the vertices that {@link TmdSmoother} adds to the corners of the original face, for the effects that move those corners one by one. */
public final class CurvedVertices {
  private final int[] corners;
  private final float[] weights;
  /** How far each vertex is from the flat face */
  private final float[] offsets;
  /** The size of what each vertex lies on: an edge, or the whole face. The relief shrinks with it. */
  private final float[] sizes;
  private int count;

  CurvedVertices(final int vertexCount) {
    this.corners = new int[vertexCount * 3];
    this.weights = new float[vertexCount * 3];
    this.offsets = new float[vertexCount * 3];
    this.sizes = new float[vertexCount];
  }

  void add(final int[] corners, final Vector3f a, final Vector3f b, final Vector3f c, final float u, final float v, final float w, final float x, final float y, final float z) {
    this.sizes[this.count] = size(a, b, c, u, v, w);
    final int offset = this.count++ * 3;
    System.arraycopy(corners, 0, this.corners, offset, 3);
    this.weights[offset] = u;
    this.weights[offset + 1] = v;
    this.weights[offset + 2] = w;
    this.offsets[offset] = x;
    this.offsets[offset + 1] = y;
    this.offsets[offset + 2] = z;
  }

  /** On an edge only its two ends count, so that the faces on both sides of it agree */
  private static float size(final Vector3f a, final Vector3f b, final Vector3f c, final float u, final float v, final float w) {
    float size = 0.0f;
    if(u != 0.0f && v != 0.0f) size += a.distanceSquared(b);
    if(v != 0.0f && w != 0.0f) size += b.distanceSquared(c);
    if(w != 0.0f && u != 0.0f) size += c.distanceSquared(a);
    return size;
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
      final float size = size(a, b, c, u, v, w);
      final float relief = size < this.sizes[i] ? (float)Math.sqrt(size / this.sizes[i]) : 1.0f;
      final int out = i * TmdCpuMesh.VERTEX_SIZE;
      mesh[out] = a.x * u + b.x * v + c.x * w + this.offsets[offset] * relief;
      mesh[out + 1] = a.y * u + b.y * v + c.y * w + this.offsets[offset + 1] * relief;
      mesh[out + 2] = a.z * u + b.z * v + c.z * w + this.offsets[offset + 2] * relief;
    }
  }
}
