package legend.game.tmd;

import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FrenchTmdSmootherTest {
  private static final int SIZE = TmdCpuMesh.VERTEX_SIZE;

  /** Triangles are given by their corners; every one is written like TmdCpuMesh does, last corner first */
  private static TmdCpuMesh.Part model(final float[][] points, final int[][] faces) {
    final TmdObjLoaderMesh mesh = new TmdObjLoaderMesh(faces.length * 3 * SIZE, faces.length * 3, true, false, null);
    for(final int[] face : faces) {
      for(int i = 2; i >= 0; i--) {
        mesh.indices[mesh.indexOffset++] = mesh.vertexIndex + i;
        mesh.indices[mesh.indexOffset++] = mesh.vertexIndex;
      }
      for(final int corner : face) {
        System.arraycopy(points[corner], 0, mesh.vertices, mesh.vertexOffset, 3);
        mesh.vertices[mesh.vertexOffset + 7] = corner * 10.0f;
        mesh.vertices[mesh.vertexOffset + SIZE - 1] = TmdCpuMesh.LIT_FLAG | TmdCpuMesh.TEXTURED_FLAG | TmdCpuMesh.QUAD_FLAG;
        mesh.vertexOffset += SIZE;
        mesh.vertexIndex++;
      }
    }
    final TmdObjLoaderMeshes meshes = new TmdObjLoaderMeshes();
    meshes.opaque = mesh;
    meshes.translucent = new TmdObjLoaderMesh[0];
    return new TmdCpuMesh.Part(meshes, true);
  }

  private static final float[][] OCTAHEDRON = {{100, 0, 0}, {-100, 0, 0}, {0, 100, 0}, {0, -100, 0}, {0, 0, 100}, {0, 0, -100}};
  private static final int[][] CLOSED = {{0, 2, 4}, {2, 1, 4}, {1, 3, 4}, {3, 0, 4}, {2, 0, 5}, {1, 2, 5}, {3, 1, 5}, {0, 3, 5}};
  private static final int[][] OPEN = {{0, 2, 4}, {2, 1, 4}, {1, 3, 4}, {3, 0, 4}};

  private static Vector3f point(final TmdObjLoaderMesh mesh, final int index) {
    return new Vector3f(mesh.vertices[index * SIZE], mesh.vertices[index * SIZE + 1], mesh.vertices[index * SIZE + 2]);
  }

  private static String key(final Vector3f point) {
    return Math.round(point.x * 50) + "," + Math.round(point.y * 50) + ',' + Math.round(point.z * 50);
  }

  @Test
  void aClosedModelIsRounderAndHasNoHole() {
    final TmdObjLoaderMesh mesh = TmdSmoother.smooth(model(OCTAHEDRON, CLOSED), 4, 120.0f).meshes().opaque;
    assertEquals(8 * 16 * 6, mesh.indexOffset);
    final Set<String> sides = new HashSet<>();
    final Set<String> all = new HashSet<>();
    float nearest = 1000.0f;

    for(int i = 0; i < mesh.indices.length; i += 6) {
      final Vector3f[] corners = {point(mesh, mesh.indices[i]), point(mesh, mesh.indices[i + 2]), point(mesh, mesh.indices[i + 4])};
      for(int j = 0; j < 3; j++) {
        nearest = Math.min(nearest, corners[j].length());
        all.add(key(corners[j]));
        assertTrue(sides.add(key(corners[j]) + '>' + key(corners[(j + 1) % 3])), "the same side twice");
      }
    }

    for(final String side : sides) {
      final String[] ends = side.split(">");
      assertTrue(sides.contains(ends[1] + '>' + ends[0]), "nothing on the other side of " + side);
    }
    for(final float[] corner : OCTAHEDRON) {
      assertTrue(all.contains(key(new Vector3f(corner[0], corner[1], corner[2]))), "the original corners stay");
    }
    // The flat faces come as close as 58 to the middle
    assertTrue(nearest > 80.0f, "nearest " + nearest);
  }

  @Test
  void whereTwoLimbsMeetNothingMoves() {
    final TmdObjLoaderMesh mesh = TmdSmoother.smooth(model(OCTAHEDRON, OPEN), 4, 120.0f).meshes().opaque;
    int open = 0;
    for(int i = 0; i < mesh.vertexIndex; i++) {
      final Vector3f point = point(mesh, i);
      if(Math.abs(point.z) < 0.01f) {
        assertEquals(100.0f, Math.abs(point.x) + Math.abs(point.y), 0.01f);
        open++;
      }
    }
    assertEquals(4 * 5, open);
  }

  @Test
  void aSharpEdgeStaysSharp() {
    final TmdObjLoaderMesh mesh = TmdSmoother.smooth(model(OCTAHEDRON, CLOSED), 3, 30.0f).meshes().opaque;
    for(int i = 0; i < mesh.vertexIndex; i++) {
      final Vector3f point = point(mesh, i);
      assertEquals(100.0f, Math.abs(point.x) + Math.abs(point.y) + Math.abs(point.z), 0.01f);
    }
  }

  @Test
  void texturesFollowAndAFaceWithoutSurfaceIsKept() {
    final TmdObjLoaderMesh mesh = TmdSmoother.smooth(model(new float[][] {{0, 0, 0}, {30, 0, 0}, {0, 30, 0}}, new int[][] {{0, 1, 2}, {0, 1, 1}}), 3, 70.0f).meshes().opaque;
    for(int i = 0; i < 10; i++) {
      final Vector3f point = point(mesh, i);
      assertEquals(point.x / 3.0f + point.y / 1.5f, mesh.vertices[i * SIZE + 7], 0.01f);
      assertEquals(TmdCpuMesh.LIT_FLAG | TmdCpuMesh.TEXTURED_FLAG, (int)mesh.vertices[i * SIZE + SIZE - 1]);
    }
    for(final float value : mesh.vertices) {
      assertTrue(Float.isFinite(value));
    }
  }
}
