package legend.game.tmd;

import legend.core.renderer.BufferUsage;
import legend.core.renderer.Mesh;
import legend.core.renderer.VertexOrder;
import legend.core.renderer.noop.NoopApi;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FrenchTmdSmootherTest {
  private static final int SIZE = TmdCpuMesh.VERTEX_SIZE;
  private static final Matrix4fc HERE = new Matrix4f();

  private static final float[][] OCTAHEDRON = {{100, 0, 0}, {-100, 0, 0}, {0, 100, 0}, {0, -100, 0}, {0, 0, 100}, {0, 0, -100}};
  private static final int[][] CLOSED = {{0, 2, 4}, {2, 1, 4}, {1, 3, 4}, {3, 0, 4}, {2, 0, 5}, {1, 2, 5}, {3, 1, 5}, {0, 3, 5}};
  private static final int[][] TOP = {{0, 2, 4}, {2, 1, 4}, {1, 3, 4}, {3, 0, 4}};
  private static final int[][] BOTTOM = {{2, 0, 5}, {1, 2, 5}, {3, 1, 5}, {0, 3, 5}};

  /**
   * Written like TmdCpuMesh does: the corners turn the other way, and the indices start with the last one.
   * @param round whether the artists gave one normal to each point, or one to each face
   */
  private static TmdCpuMesh.Part model(final float[][] points, final int[][] faces, final boolean round) {
    final TmdObjLoaderMesh mesh = new TmdObjLoaderMesh(faces.length * 3 * SIZE, faces.length * 3, true, false, null);
    for(final int[] face : faces) {
      final Vector3f a = new Vector3f(points[face[0]]);
      final Vector3f normal = new Vector3f(points[face[1]]).sub(a).cross(new Vector3f(points[face[2]]).sub(a)).normalize();
      for(int i = 2; i >= 0; i--) {
        mesh.indices[mesh.indexOffset++] = mesh.vertexIndex + i;
        mesh.indices[mesh.indexOffset++] = mesh.vertexIndex;
      }
      for(int i = 2; i >= 0; i--) {
        final int corner = face[i];
        if(round) {
          normal.set(points[corner]).normalize();
        }
        System.arraycopy(points[corner], 0, mesh.vertices, mesh.vertexOffset, 3);
        mesh.vertices[mesh.vertexOffset + 3] = corner;
        mesh.vertices[mesh.vertexOffset + 4] = normal.x;
        mesh.vertices[mesh.vertexOffset + 5] = normal.y;
        mesh.vertices[mesh.vertexOffset + 6] = normal.z;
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

  private static TmdObjLoaderMesh smooth(final TmdCpuMesh.Part part) {
    return TmdSmoother.smooth(new TmdCpuMesh.Part[] {part}, new Matrix4fc[] {HERE}, 4)[0].meshes().opaque;
  }

  private static Vector3f point(final float[] vertices, final int index) {
    return new Vector3f(vertices[index * SIZE], vertices[index * SIZE + 1], vertices[index * SIZE + 2]);
  }

  private static String key(final Vector3f point) {
    return Math.round(point.x * 50) + "," + Math.round(point.y * 50) + ',' + Math.round(point.z * 50);
  }

  /** From the middle of an octahedron: 58 on a flat face, 100 on a sphere */
  private static float nearest(final TmdObjLoaderMesh mesh) {
    float nearest = Float.MAX_VALUE;
    for(int i = 0; i < mesh.vertexIndex; i++) {
      nearest = Math.min(nearest, point(mesh.vertices, i).length());
    }
    return nearest;
  }

  private static void assertClosed(final TmdObjLoaderMesh mesh, final float[] vertices) {
    final Set<String> sides = new HashSet<>();
    for(int i = 0; i < mesh.indices.length; i += 6) {
      for(int j = 0; j < 3; j++) {
        final String from = key(point(vertices, mesh.indices[i + j * 2]));
        final String to = key(point(vertices, mesh.indices[i + (j + 1) % 3 * 2]));
        assertTrue(sides.add(from + '>' + to), "the same side twice");
      }
    }
    for(final String side : sides) {
      final String[] ends = side.split(">");
      assertTrue(sides.contains(ends[1] + '>' + ends[0]), "nothing on the other side of " + side);
    }
  }

  @Test
  void aRoundModelIsRounderAndHasNoHole() {
    final TmdObjLoaderMesh mesh = smooth(model(OCTAHEDRON, CLOSED, true));
    assertEquals(8 * 16 * 6, mesh.indexOffset);
    assertClosed(mesh, mesh.vertices);
    assertTrue(nearest(mesh) > 80.0f, "nearest " + nearest(mesh));

    final Set<String> all = new HashSet<>();
    for(int i = 0; i < mesh.vertexIndex; i++) {
      all.add(key(point(mesh.vertices, i)));
    }
    for(final float[] corner : OCTAHEDRON) {
      assertTrue(all.contains(key(new Vector3f(corner))), "the original corners stay");
    }
  }

  private static int exactPoints(final TmdObjLoaderMesh mesh, final float[] vertices) {
    final Set<Vector3f> points = new HashSet<>();
    for(int i = 0; i < mesh.vertexIndex; i++) {
      // Adding zero turns -0 into 0
      points.add(point(vertices, i).add(0.0f, 0.0f, 0.0f));
    }
    return points.size();
  }

  private static final float[][] UNEVEN = {{103.7f, 11.3f, -7.9f}, {-91.1f, -13.7f, 5.3f}, {17.9f, 97.3f, 12.1f}, {-7.3f, -101.9f, 3.7f}, {9.1f, -6.7f, 89.3f}, {-11.9f, 4.3f, -107.1f}};

  /** Seen in the game: dotted lines across the crystals of a golem, where the ground showed between two faces */
  @Test
  void facesThatTouchHaveExactlyTheSamePoints() {
    for(final boolean round : new boolean[] {true, false}) {
      final TmdObjLoaderMesh mesh = smooth(model(UNEVEN, CLOSED, round));
      assertEquals(4 * 4 * 4 + 2, exactPoints(mesh, mesh.vertices), "round " + round);

      final Vector3f[] points = new Vector3f[UNEVEN.length];
      for(int i = 0; i < points.length; i++) {
        points[i] = new Vector3f(UNEVEN[i]).mul(1.13f, 0.91f, 1.07f);
      }
      final Mesh target = new NoopApi().makeMesh("effect", VertexOrder.TRIANGLES_ADJACENCY, mesh.vertices, mesh.indices, true, false, null, BufferUsage.STATIC);
      new TmdMeshObj("effect", new Mesh[] {target}, new CurvedVertices[] {mesh.curved}, true).followVertices(points);
      assertEquals(4 * 4 * 4 + 2, exactPoints(mesh, target.vertices()), "moved, round " + round);
    }
  }

  @Test
  void almostTheSameNormalsGiveTheSameCurve() {
    final TmdCpuMesh.Part part = model(UNEVEN, CLOSED, true);
    final float[] vertices = part.meshes().opaque.vertices;
    for(int i = 4 * 3; i < 8 * 3; i++) {
      final Vector3f normal = new Vector3f(vertices[i * SIZE + 4] + 0.02f, vertices[i * SIZE + 5], vertices[i * SIZE + 6]).normalize();
      vertices[i * SIZE + 4] = normal.x;
      vertices[i * SIZE + 5] = normal.y;
      vertices[i * SIZE + 6] = normal.z;
    }
    final TmdObjLoaderMesh mesh = smooth(part);
    assertEquals(4 * 4 * 4 + 2, exactPoints(mesh, mesh.vertices));
    assertTrue(nearest(mesh) > 60.0f, "still round, nearest " + nearest(mesh));
  }

  @Test
  void whatTheArtistsMadeWithFacesKeepsItsEdges() {
    final TmdObjLoaderMesh mesh = smooth(model(OCTAHEDRON, CLOSED, false));
    for(int i = 0; i < mesh.vertexIndex; i++) {
      final Vector3f point = point(mesh.vertices, i);
      assertEquals(100.0f, Math.abs(point.x) + Math.abs(point.y) + Math.abs(point.z), 0.01f);
    }
  }

  @Test
  void anEdgeBetweenTwoSurfacesHasNoHole() {
    final TmdCpuMesh.Part part = model(OCTAHEDRON, CLOSED, true);
    final float[] vertices = part.meshes().opaque.vertices;
    for(int i = 4 * 3; i < 8 * 3; i++) {
      final Vector3f normal = new Vector3f(vertices[i * SIZE + 4], vertices[i * SIZE + 5], vertices[i * SIZE + 6] - 0.8f).normalize();
      vertices[i * SIZE + 4] = normal.x;
      vertices[i * SIZE + 5] = normal.y;
      vertices[i * SIZE + 6] = normal.z;
    }
    final TmdObjLoaderMesh mesh = smooth(part);
    assertClosed(mesh, mesh.vertices);
  }

  /** Seen in the game: the tip of a spear made its whole shaft swell, and the sides of a ladder too */
  @Test
  void theShaftOfASpearDoesNotSwell() {
    final float[][] points = {{5, 10, 5}, {-5, 10, 5}, {-5, 10, -5}, {5, 10, -5}, {0, 400, 0}, {0, -40, 0}};
    final TmdObjLoaderMesh mesh = smooth(model(points, new int[][] {{1, 0, 4}, {2, 1, 4}, {3, 2, 4}, {0, 3, 4}, {0, 1, 5}, {1, 2, 5}, {2, 3, 5}, {3, 0, 5}}, true));
    for(int i = 0; i < mesh.vertexIndex; i++) {
      final Vector3f point = point(mesh.vertices, i);
      assertTrue(Math.abs(point.x) < 7.5f && Math.abs(point.z) < 7.5f, "swollen at " + point);
    }
  }

  @Test
  void theEdgeOfABladeStaysStraight() {
    final float[][] points = {{20, -50, 0}, {20, 50, 0}, {-20, 0, 2}, {-20, 0, -2}};
    final TmdObjLoaderMesh mesh = smooth(model(points, new int[][] {{0, 1, 2}, {1, 0, 3}, {1, 3, 2}, {0, 2, 3}}, true));
    for(int i = 0; i < mesh.vertexIndex; i++) {
      assertTrue(point(mesh.vertices, i).x < 20.01f, "curved at " + point(mesh.vertices, i));
    }
  }

  @Test
  void theEndOfASleeveStaysInPlace() {
    final TmdObjLoaderMesh mesh = smooth(model(OCTAHEDRON, TOP, true));
    int end = 0;
    for(int i = 0; i < mesh.vertexIndex; i++) {
      final Vector3f point = point(mesh.vertices, i);
      if(Math.abs(point.z) < 0.01f) {
        assertEquals(100.0f, Math.abs(point.x) + Math.abs(point.y), 0.01f);
        end++;
      }
    }
    assertEquals(4 * 5, end);
  }

  @Test
  void twoLimbsThatMeetCurveTogether() {
    final TmdCpuMesh.Part bottom = model(OCTAHEDRON, BOTTOM, true);
    // The second piece has its own origin, and the animation puts it back
    for(int i = 0; i < bottom.meshes().opaque.vertexIndex; i++) {
      bottom.meshes().opaque.vertices[i * SIZE + 2] += 300.0f;
    }

    final TmdCpuMesh.Part[] parts = TmdSmoother.smooth(new TmdCpuMesh.Part[] {model(OCTAHEDRON, TOP, true), bottom}, new Matrix4fc[] {HERE, new Matrix4f().translation(0.0f, 0.0f, -300.0f)}, 4);
    final Set<String> first = new HashSet<>();
    final Set<String> second = new HashSet<>();
    for(int i = 0; i < parts[0].meshes().opaque.vertexIndex; i++) {
      final Vector3f point = point(parts[0].meshes().opaque.vertices, i);
      if(Math.abs(point.z) < 0.01f) {
        first.add(key(point));
        assertTrue(point.length() > 80.0f, "straight at " + point);
      }
    }
    for(int i = 0; i < parts[1].meshes().opaque.vertexIndex; i++) {
      final Vector3f point = point(parts[1].meshes().opaque.vertices, i).sub(0.0f, 0.0f, 300.0f);
      if(Math.abs(point.z) < 0.01f) {
        second.add(key(point));
      }
    }
    assertEquals(16, first.size());
    assertEquals(first, second);
  }

  /** Seen in the game: a belt disappeared into the coat below it */
  @Test
  void whatLiesOnAFaceIsNotSwallowed() {
    final Vector3f outside = new Vector3f(1.0f, 1.0f, 1.0f).normalize();
    final float[][] belt = new float[3][];
    for(int i = 0; i < 3; i++) {
      final Vector3f corner = new Vector3f(OCTAHEDRON[CLOSED[0][i]]).sub(33.3f, 33.3f, 33.3f).mul(0.3f).add(33.3f, 33.3f, 33.3f).fma(4.0f, outside);
      belt[i] = new float[] {corner.x, corner.y, corner.z};
    }

    final TmdCpuMesh.Part[] parts = TmdSmoother.smooth(new TmdCpuMesh.Part[] {model(OCTAHEDRON, CLOSED, true), model(belt, new int[][] {{0, 1, 2}}, false)}, new Matrix4fc[] {HERE, HERE}, 4);
    final float height = new Vector3f(belt[0]).dot(outside);
    final TmdObjLoaderMesh coat = parts[0].meshes().opaque;
    for(int i = 0; i < 15; i++) {
      assertTrue(point(coat.vertices, i).dot(outside) < height, "over the belt at " + point(coat.vertices, i));
    }
  }

  @Test
  void texturesFollowAndAFaceWithoutSurfaceIsKept() {
    final TmdObjLoaderMesh mesh = smooth(model(new float[][] {{0, 0, 0}, {30, 0, 0}, {0, 30, 0}}, new int[][] {{0, 1, 2}, {0, 1, 1}}, false));
    for(int i = 0; i < 15; i++) {
      final Vector3f point = point(mesh.vertices, i);
      assertEquals(point.x / 3.0f + point.y / 1.5f, mesh.vertices[i * SIZE + 7], 0.01f);
      assertEquals(TmdCpuMesh.LIT_FLAG | TmdCpuMesh.TEXTURED_FLAG, (int)mesh.vertices[i * SIZE + SIZE - 1]);
    }
    assertEquals(2 * 15, mesh.vertexIndex);
  }

  /** Some effects of the fights take a piece of a monster and move its points one by one */
  @Test
  void anEffectThatMovesThePointsMovesTheWholeSurface() {
    final TmdObjLoaderMesh mesh = smooth(model(OCTAHEDRON, CLOSED, true));
    final float[] before = mesh.vertices.clone();
    final Vector3f[] points = new Vector3f[OCTAHEDRON.length];
    for(int i = 0; i < points.length; i++) {
      points[i] = new Vector3f(OCTAHEDRON[i]);
    }

    final Mesh target = new NoopApi().makeMesh("effect", VertexOrder.TRIANGLES_ADJACENCY, mesh.vertices, mesh.indices, true, false, null, BufferUsage.STATIC);
    final TmdMeshObj obj = new TmdMeshObj("effect", new Mesh[] {target}, new CurvedVertices[] {mesh.curved}, true);
    obj.followVertices(points);
    for(int i = 0; i < before.length; i++) {
      assertEquals(before[i], target.vertices()[i], 0.001f);
    }

    points[4].add(40.0f, 0.0f, 90.0f);
    obj.followVertices(points);
    assertClosed(mesh, target.vertices());
    final Set<String> all = new HashSet<>();
    for(int i = 0; i < mesh.vertexIndex; i++) {
      all.add(key(point(target.vertices(), i)));
    }
    assertTrue(all.contains(key(points[4])) && all.contains(key(points[5])));
    assertEquals(4 * 4 * 4 + 2, all.size(), "every point of the surface is there");
  }

  /** A monster that melts ends as a single point, not as a small ball */
  @Test
  void theReliefShrinksWithThePiece() {
    final TmdObjLoaderMesh mesh = smooth(model(OCTAHEDRON, CLOSED, true));
    final float[] before = mesh.vertices.clone();
    final Mesh target = new NoopApi().makeMesh("effect", VertexOrder.TRIANGLES_ADJACENCY, mesh.vertices, mesh.indices, true, false, null, BufferUsage.STATIC);
    final TmdMeshObj obj = new TmdMeshObj("effect", new Mesh[] {target}, new CurvedVertices[] {mesh.curved}, true);
    final Vector3f[] points = new Vector3f[OCTAHEDRON.length];

    for(int i = 0; i < points.length; i++) {
      points[i] = new Vector3f(OCTAHEDRON[i]).mul(0.5f);
    }
    obj.followVertices(points);
    for(int i = 0; i < mesh.vertexIndex; i++) {
      assertEquals(0.0f, point(target.vertices(), i).distance(point(before, i).mul(0.5f)), 0.01f);
    }

    // Only one corner goes in: the faces around each edge still agree
    points[4].mul(0.1f);
    obj.followVertices(points);
    assertClosed(mesh, target.vertices());

    for(final Vector3f point : points) {
      point.set(3.0f, 2.0f, 1.0f);
    }
    obj.followVertices(points);
    for(int i = 0; i < mesh.vertexIndex; i++) {
      assertEquals(0.0f, point(target.vertices(), i).distance(new Vector3f(3.0f, 2.0f, 1.0f)), 0.001f);
    }
  }
}
