package legend.game.tmd;

import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static legend.game.tmd.TmdCpuMesh.COLOUR_SIZE;
import static legend.game.tmd.TmdCpuMesh.LIT_FLAG;
import static legend.game.tmd.TmdCpuMesh.NORM_SIZE;
import static legend.game.tmd.TmdCpuMesh.POS_SIZE;
import static legend.game.tmd.TmdCpuMesh.QUAD_FLAG;
import static legend.game.tmd.TmdCpuMesh.UV_SIZE;
import static legend.game.tmd.TmdCpuMesh.VERTEX_SIZE;

/**
 * Rounds a model of the original game while it is loaded: each flat triangle becomes a curved patch that goes through the same corners ("Curved PN Triangles",
 * Vlachos et al., 2001). The model on the disc, its animations and its textures are not changed, and nothing has to be downloaded.
 */
public final class TmdSmoother {
  private static final int NORM = POS_SIZE;
  private static final int UV = NORM + NORM_SIZE;
  private static final int COLOUR = VERTEX_SIZE - 1 - COLOUR_SIZE;
  private static final int FLAGS = VERTEX_SIZE - 1;

  private TmdSmoother() { }

  private static final class Triangle {
    private final float[][] corners = new float[3][];
    private final int[] points = new int[3];
    private final Vector3f normal = new Vector3f();
    /** Smooth normal at each corner */
    private final Vector3f[] smooth = {new Vector3f(), new Vector3f(), new Vector3f()};
    /** Whether the edge from this corner to the next one is curved */
    private final boolean[] curved = new boolean[3];
    private TmdObjLoaderMesh mesh;
    private boolean flat;
  }

  private record Edge(int a, int b) {
    private static Edge of(final int a, final int b) {
      return a < b ? new Edge(a, b) : new Edge(b, a);
    }
  }

  /**
   * @param segments how many pieces each side of a triangle is cut into
   * @param creaseDegrees faces that meet at a sharper angle keep their edge
   */
  public static TmdCpuMesh.Part smooth(final TmdCpuMesh.Part part, final int segments, final float creaseDegrees) {
    final TmdObjLoaderMeshes meshes = part.meshes();
    final List<Triangle> triangles = new ArrayList<>();
    final Map<Vector3f, Integer> points = new HashMap<>();
    collect(meshes.opaque, triangles, points);
    collect(meshes.untexturedTranslucent, triangles, points);
    for(final TmdObjLoaderMesh mesh : meshes.translucent) {
      collect(mesh, triangles, points);
    }

    final float crease = (float)Math.cos(Math.toRadians(creaseDegrees));
    final List<List<Triangle>> around = new ArrayList<>();
    for(int i = 0; i < points.size(); i++) {
      around.add(new ArrayList<>());
    }
    final Map<Edge, List<Triangle>> edges = new HashMap<>();
    for(final Triangle triangle : triangles) {
      if(!triangle.flat) {
        for(int i = 0; i < 3; i++) {
          around.get(triangle.points[i]).add(triangle);
          edges.computeIfAbsent(Edge.of(triangle.points[i], triangle.points[(i + 1) % 3]), key -> new ArrayList<>()).add(triangle);
        }
      }
    }

    for(final Triangle triangle : triangles) {
      for(int i = 0; i < 3 && !triangle.flat; i++) {
        for(final Triangle other : around.get(triangle.points[i])) {
          if(triangle.normal.dot(other.normal) >= crease) {
            triangle.smooth[i].fma(angle(other, triangle.points[i]), other.normal);
          }
        }
        triangle.smooth[i].normalize();
      }
    }

    // Both sides of an edge have to follow the same curve, or there would be a gap between them. The open edges are where two limbs meet: they stay in place.
    for(final List<Triangle> sides : edges.values()) {
      if(sides.size() == 2 && sameNormals(sides.get(0), sides.get(1))) {
        for(final Triangle side : sides) {
          final Triangle other = sides.get(0) == side ? sides.get(1) : sides.get(0);
          for(int i = 0; i < 3; i++) {
            if(has(other, side.points[i]) && has(other, side.points[(i + 1) % 3])) {
              side.curved[i] = true;
            }
          }
        }
      }
    }

    final TmdObjLoaderMeshes out = new TmdObjLoaderMeshes();
    out.opaque = build(meshes.opaque, triangles, segments);
    out.untexturedTranslucent = build(meshes.untexturedTranslucent, triangles, segments);
    out.translucent = new TmdObjLoaderMesh[meshes.translucent.length];
    for(int i = 0; i < out.translucent.length; i++) {
      out.translucent[i] = build(meshes.translucent[i], triangles, segments);
    }
    return new TmdCpuMesh.Part(out, part.backfaceCulling());
  }

  private static void collect(final TmdObjLoaderMesh mesh, final List<Triangle> triangles, final Map<Vector3f, Integer> points) {
    if(mesh == null) {
      return;
    }

    // Three corners, each followed by the fourth one of its quad
    for(int index = 0; index < mesh.indices.length; index += 6) {
      final Triangle triangle = new Triangle();
      triangle.mesh = mesh;
      final Vector3f[] corners = new Vector3f[3];
      for(int i = 0; i < 3; i++) {
        final int vertex = mesh.indices[index + i * 2] * VERTEX_SIZE;
        triangle.corners[i] = java.util.Arrays.copyOfRange(mesh.vertices, vertex, vertex + VERTEX_SIZE);
        corners[i] = new Vector3f(mesh.vertices[vertex] + 0.0f, mesh.vertices[vertex + 1] + 0.0f, mesh.vertices[vertex + 2] + 0.0f);
        triangle.points[i] = points.computeIfAbsent(corners[i], key -> points.size());
      }

      corners[1].sub(corners[0], triangle.normal).cross(new Vector3f(corners[2]).sub(corners[0]));
      triangle.flat = triangle.normal.lengthSquared() < 1.0e-6f;
      if(!triangle.flat) {
        triangle.normal.normalize();
      }
      triangles.add(triangle);
    }
  }

  private static boolean has(final Triangle triangle, final int point) {
    return triangle.points[0] == point || triangle.points[1] == point || triangle.points[2] == point;
  }

  private static Vector3f position(final Triangle triangle, final int corner) {
    return new Vector3f(triangle.corners[corner][0], triangle.corners[corner][1], triangle.corners[corner][2]);
  }

  private static int corner(final Triangle triangle, final int point) {
    return triangle.points[0] == point ? 0 : triangle.points[1] == point ? 1 : 2;
  }

  private static float angle(final Triangle triangle, final int point) {
    final int corner = corner(triangle, point);
    final Vector3f origin = position(triangle, corner);
    return position(triangle, (corner + 1) % 3).sub(origin).angle(position(triangle, (corner + 2) % 3).sub(origin));
  }

  private static boolean sameNormals(final Triangle a, final Triangle b) {
    for(int i = 0; i < 3; i++) {
      if(has(b, a.points[i]) && a.smooth[i].dot(b.smooth[corner(b, a.points[i])]) < 0.9999f) {
        return false;
      }
    }
    return true;
  }

  /** The control point next to corner a on the edge to corner b */
  private static Vector3f control(final Vector3f a, final Vector3f b, final Vector3f normal, final boolean curved) {
    final Vector3f point = new Vector3f(a).mul(2.0f).add(b).div(3.0f);
    if(curved) {
      point.fma(-new Vector3f(b).sub(a).dot(normal) / 3.0f, normal);
    }
    return point;
  }

  private static TmdObjLoaderMesh build(final TmdObjLoaderMesh source, final List<Triangle> all, final int segments) {
    if(source == null) {
      return null;
    }

    final List<Triangle> triangles = all.stream().filter(triangle -> triangle.mesh == source).toList();
    final int pointCount = (segments + 1) * (segments + 2) / 2;
    final TmdObjLoaderMesh mesh = new TmdObjLoaderMesh(triangles.size() * pointCount * VERTEX_SIZE, triangles.size() * segments * segments * 3, source.textured, source.translucent, source.translucency);

    for(final Triangle triangle : triangles) {
      patch(mesh, triangle, segments);
    }
    return mesh;
  }

  private static void patch(final TmdObjLoaderMesh mesh, final Triangle triangle, final int segments) {
    final Vector3f a = position(triangle, 0);
    final Vector3f b = position(triangle, 1);
    final Vector3f c = position(triangle, 2);
    final boolean[] curved = triangle.curved;
    final Vector3f ab = control(a, b, triangle.smooth[0], curved[0]);
    final Vector3f ba = control(b, a, triangle.smooth[1], curved[0]);
    final Vector3f bc = control(b, c, triangle.smooth[1], curved[1]);
    final Vector3f cb = control(c, b, triangle.smooth[2], curved[1]);
    final Vector3f ca = control(c, a, triangle.smooth[2], curved[2]);
    final Vector3f ac = control(a, c, triangle.smooth[0], curved[2]);
    final Vector3f edges = new Vector3f(ab).add(ba).add(bc).add(cb).add(ca).add(ac).div(6.0f);
    final Vector3f middle = new Vector3f(a).add(b).add(c).div(3.0f);
    final Vector3f centre = new Vector3f(edges).mul(1.5f).fma(-0.5f, middle);

    final float[][] corners = triangle.corners;
    // The normals on the disc may point the other way; faces with a single normal would still look flat
    final float side = triangle.normal.dot(corners[0][NORM], corners[0][NORM + 1], corners[0][NORM + 2]) < 0.0f ? -1.0f : 1.0f;
    final int first = mesh.vertexIndex;

    for(int row = 0; row <= segments; row++) {
      for(int column = 0; column <= segments - row; column++) {
        final float v = (float)column / segments;
        final float w = (float)row / segments;
        final float u = 1.0f - v - w;
        final int offset = mesh.vertexOffset;

        for(int i = 0; i < VERTEX_SIZE; i++) {
          mesh.vertices[offset + i] = corners[0][i];
        }

        final Vector3f position = new Vector3f(a).mul(u * u * u).fma(v * v * v, b).fma(w * w * w, c)
          .fma(3.0f * u * u * v, ab).fma(3.0f * u * v * v, ba).fma(3.0f * v * v * w, bc).fma(3.0f * v * w * w, cb)
          .fma(3.0f * w * w * u, ca).fma(3.0f * w * u * u, ac).fma(6.0f * u * v * w, centre);
        mesh.vertices[offset] = position.x;
        mesh.vertices[offset + 1] = position.y;
        mesh.vertices[offset + 2] = position.z;

        if(((int)corners[0][FLAGS] & LIT_FLAG) != 0 && !triangle.flat) {
          final Vector3f normal = new Vector3f(triangle.smooth[0]).mul(u).fma(v, triangle.smooth[1]).fma(w, triangle.smooth[2]).normalize().mul(side);
          mesh.vertices[offset + NORM] = normal.x;
          mesh.vertices[offset + NORM + 1] = normal.y;
          mesh.vertices[offset + NORM + 2] = normal.z;
        }

        for(int i = UV; i < UV + UV_SIZE; i++) {
          mesh.vertices[offset + i] = corners[0][i] * u + corners[1][i] * v + corners[2][i] * w;
        }
        for(int i = COLOUR; i < COLOUR + COLOUR_SIZE; i++) {
          mesh.vertices[offset + i] = corners[0][i] * u + corners[1][i] * v + corners[2][i] * w;
        }

        mesh.vertices[offset + FLAGS] = (int)corners[0][FLAGS] & ~QUAD_FLAG;
        mesh.vertexOffset += VERTEX_SIZE;
        mesh.vertexIndex++;
      }
    }

    int start = first;
    for(int row = 0; row < segments; row++) {
      final int length = segments - row + 1;
      for(int column = 0; column < length - 1; column++) {
        triangle(mesh, start + column, start + column + 1, start + length + column);
        if(column < length - 2) {
          triangle(mesh, start + column + 1, start + length + column + 1, start + length + column);
        }
      }
      start += length;
    }
  }

  private static void triangle(final TmdObjLoaderMesh mesh, final int a, final int b, final int c) {
    for(final int vertex : new int[] {a, b, c}) {
      mesh.indices[mesh.indexOffset++] = vertex;
      mesh.indices[mesh.indexOffset++] = a;
    }
  }
}
