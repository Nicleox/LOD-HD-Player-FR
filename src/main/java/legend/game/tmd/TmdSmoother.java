package legend.game.tmd;

import org.joml.Matrix4fc;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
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
 * <p>
 * The normals on the disc tell what the artists meant to be round: two faces that share them are one surface, two faces that don't meet at an edge. They were
 * only used for the light, so they can ask for more than the shape allows, like the tip of a spear making its whole shaft swell. {@link #limit} takes care of it.
 */
public final class TmdSmoother {
  /** How many pieces each side of a triangle is cut into */
  public static final int SEGMENTS = 4;

  private static final int NORM = POS_SIZE;
  private static final int UV = NORM + NORM_SIZE;
  private static final int COLOUR = VERTEX_SIZE - 1 - COLOUR_SIZE;
  private static final int FLAGS = VERTEX_SIZE - 1;

  /** How far an edge may bend, compared to the size of the faces around it and to the thickness of the model there. A square bar needs 0.28 to become round. */
  private static final float BEND = 0.45f;
  /** The share of it that is left when the edge bends into the model, which can show what is behind */
  private static final float HOLLOW = 0.35f;
  /** How far it may bend compared to the distance of what lies on the face, like a belt on a coat. The middle of a face rises as much as its edges. */
  private static final float COVER = 0.75f;
  /** Two faces that turn back on each other have a sharp edge between them, whatever the normals say: 135 degrees. Three-sided arms have 120 degrees between theirs. */
  private static final float FOLD = -0.7f;

  private TmdSmoother() { }

  private static final class Triangle {
    private final float[][] corners = new float[3][];
    private final Vector3f[] positions = new Vector3f[3];
    private final Vector3f[] normals = new Vector3f[3];
    private final int[] points = new int[3];
    /** The direction the face looks at, zero when it has no surface */
    private final Vector3f face = new Vector3f();
    /** The smallest height of the triangle */
    private float height;
    /** The corners and the direction once the pieces of the model are put together */
    private final Vector3f[] placed = new Vector3f[3];
    private final Vector3f[] placedNormals = new Vector3f[3];
    private final Vector3f placedFace = new Vector3f();
    private final Vector3f centre = new Vector3f();
    private float radius;
    /** The two control points of each edge (from this corner to the next one). The faces around an edge share them. */
    private final Vector3f[][] controls = new Vector3f[3][];
    private TmdObjLoaderMesh mesh;

    private boolean flat() {
      return this.height == 0.0f;
    }

    private int corner(final int point) {
      return this.points[0] == point ? 0 : this.points[1] == point ? 1 : this.points[2] == point ? 2 : -1;
    }

    private boolean sameCorners(final Triangle other) {
      return other.corner(this.points[0]) >= 0 && other.corner(this.points[1]) >= 0 && other.corner(this.points[2]) >= 0;
    }
  }

  private record Edge(int a, int b) {
    private static Edge of(final int a, final int b) {
      return a < b ? new Edge(a, b) : new Edge(b, a);
    }
  }

  /** An edge with the faces around it */
  private static final class Seam {
    private final Edge edge;
    private final List<Triangle> sides;
    /** Both ends and their normals once the pieces of the model are put together */
    private final Vector3f[] ends = new Vector3f[2];
    private final Vector3f[] normals = new Vector3f[2];
    private final float length;
    /** How far the control points may leave the edge, zero when it is straight */
    private float room;

    private Seam(final Edge edge, final List<Triangle> sides) {
      this.edge = edge;
      this.sides = sides;
      final Triangle first = sides.getFirst();
      this.ends[0] = first.placed[first.corner(edge.a)];
      this.ends[1] = first.placed[first.corner(edge.b)];
      this.normals[0] = first.placedNormals[first.corner(edge.a)];
      this.normals[1] = first.placedNormals[first.corner(edge.b)];
      this.length = this.ends[0].distance(this.ends[1]);
    }

    /** The artists gave the same normals to the faces of one surface. The back of a cape may have the opposite ones, the curve is the same. */
    private boolean isOneSurface() {
      final Triangle first = this.sides.getFirst();
      for(final Triangle side : this.sides) {
        // The edge of a blade or of a helmet, whatever the normals say
        if(side.face.dot(first.face) < FOLD && !side.sameCorners(first)) {
          return false;
        }
        if(!sameDirection(first.normals[first.corner(this.edge.a)], side.normals[side.corner(this.edge.a)], 0.999f)
          || !sameDirection(first.normals[first.corner(this.edge.b)], side.normals[side.corner(this.edge.b)], 0.999f)) {
          return false;
        }
      }
      return true;
    }

    /** Whether the surface ends here. A cape has a second face behind the first one, that is not a neighbour. */
    private boolean isOpen() {
      for(final Triangle side : this.sides) {
        if(!side.sameCorners(this.sides.getFirst())) {
          return false;
        }
      }
      return true;
    }

    /** How far this edge may curve without leaving another one that touches it */
    private float roomBeside(final Seam other) {
      final float near = this.length * 0.03f;
      final boolean aligned = this.ends[0].distance(other.ends[0]) < near && this.ends[1].distance(other.ends[1]) < near;
      if(aligned || this.ends[0].distance(other.ends[1]) < near && this.ends[1].distance(other.ends[0]) < near) {
        final int first = aligned ? 0 : 1;
        return sameDirection(this.normals[0], other.normals[first], 0.98f) && sameDirection(this.normals[1], other.normals[1 - first], 0.98f) ? other.room : 0.0f;
      }

      // A long edge against several short ones
      final boolean divided = this.holds(other.ends[0], near, false) || this.holds(other.ends[1], near, false);
      final boolean piece = other.holds(this.ends[0], near, true) && other.holds(this.ends[1], near, true);
      return divided || piece ? 0.0f : Float.MAX_VALUE;
    }

    /** Whether a point is on this edge */
    private boolean holds(final Vector3f point, final float near, final boolean withEnds) {
      final Vector3f along = this.ends[1].sub(this.ends[0], new Vector3f()).div(this.length);
      final Vector3f from = point.sub(this.ends[0], new Vector3f());
      final float position = from.dot(along);
      final float margin = withEnds ? -near : near;
      return position > margin && position < this.length - margin && from.fma(-position, along).length() < near;
    }

    private void apply(final float room) {
      final Triangle first = this.sides.getFirst();
      final Vector3f[] curve = curve(first, first.corner(this.edge.a), first.corner(this.edge.b), room);
      for(final Triangle side : this.sides) {
        for(int i = 0; i < 3; i++) {
          if(Edge.of(side.points[i], side.points[(i + 1) % 3]).equals(this.edge)) {
            side.controls[i] = side.points[i] == this.edge.a ? curve : new Vector3f[] {curve[1], curve[0]};
          }
        }
      }
    }
  }

  private static boolean sameDirection(final Vector3f a, final Vector3f b, final float cosine) {
    return Math.abs(a.dot(b)) > cosine;
  }

  /**
   * @param parts the pieces of one model, which move apart from each other
   * @param poses where each piece is when the model stands still
   * @param segments how many pieces each side of a triangle is cut into
   */
  public static TmdCpuMesh.Part[] smooth(final TmdCpuMesh.Part[] parts, final Matrix4fc[] poses, final int segments) {
    final List<List<Triangle>> pieces = new ArrayList<>();
    for(int i = 0; i < parts.length; i++) {
      final List<Triangle> triangles = new ArrayList<>();
      final Map<Vector3f, Integer> points = new HashMap<>();
      for(final TmdObjLoaderMesh mesh : parts[i].meshes().all()) {
        collect(mesh, triangles, points, poses[i]);
      }
      pieces.add(triangles);
    }

    findSeams(pieces);

    final TmdCpuMesh.Part[] out = new TmdCpuMesh.Part[parts.length];
    for(int i = 0; i < parts.length; i++) {
      final List<Triangle> triangles = pieces.get(i);
      final TmdObjLoaderMeshes source = parts[i].meshes();
      final TmdObjLoaderMeshes meshes = new TmdObjLoaderMeshes();
      meshes.opaque = build(source.opaque, triangles, segments);
      meshes.untexturedTranslucent = build(source.untexturedTranslucent, triangles, segments);
      meshes.translucent = new TmdObjLoaderMesh[source.translucent.length];
      for(int j = 0; j < meshes.translucent.length; j++) {
        meshes.translucent[j] = build(source.translucent[j], triangles, segments);
      }
      out[i] = new TmdCpuMesh.Part(meshes, parts[i].backfaceCulling());
    }
    return out;
  }

  /** Decides how far each edge may curve. All the faces around an edge have to follow the same curve, or there would be a gap between them. */
  private static void findSeams(final List<List<Triangle>> pieces) {
    final List<Triangle> model = pieces.stream().flatMap(List::stream).filter(triangle -> !triangle.flat()).toList();
    final Map<Triangle, Float> covers = new HashMap<>();
    final List<Seam> seams = new ArrayList<>();

    for(final List<Triangle> triangles : pieces) {
      final Map<Edge, List<Triangle>> edges = new LinkedHashMap<>();
      for(final Triangle triangle : triangles) {
        if(!triangle.flat()) {
          for(int i = 0; i < 3; i++) {
            edges.computeIfAbsent(Edge.of(triangle.points[i], triangle.points[(i + 1) % 3]), key -> new ArrayList<>()).add(triangle);
          }
        }
      }

      edges.forEach((edge, sides) -> {
        final Seam seam = new Seam(edge, sides);
        if(seam.isOneSurface()) {
          seam.room = BEND * thickness(edge, sides, triangles);
          for(final Triangle side : sides) {
            seam.room = Math.min(seam.room, Math.min(BEND * side.height, COVER * covers.computeIfAbsent(side, key -> cover(key, model))));
          }
        }
        seams.add(seam);
      });
    }

    // Where two limbs meet, each one has its own edge. When it touches nothing it is the end of a sleeve, and a curve there would show what it hides.
    final float[] rooms = new float[seams.size()];
    for(int i = 0; i < rooms.length; i++) {
      final Seam seam = seams.get(i);
      rooms[i] = seam.room;
      if(seam.room > 0.0f && seam.isOpen()) {
        float beside = Float.MAX_VALUE;
        for(int j = 0; j < rooms.length && beside > 0.0f; j++) {
          if(i != j) {
            beside = Math.min(beside, seam.roomBeside(seams.get(j)));
          }
        }
        rooms[i] = beside == Float.MAX_VALUE ? 0.0f : Math.min(rooms[i], beside);
      }
    }

    for(int i = 0; i < rooms.length; i++) {
      seams.get(i).apply(rooms[i]);
    }
  }

  private static void collect(final TmdObjLoaderMesh mesh, final List<Triangle> triangles, final Map<Vector3f, Integer> points, final Matrix4fc pose) {
    // Three corners, each followed by the fourth one of its quad
    for(int index = 0; index < mesh.indices.length; index += 6) {
      final Triangle triangle = new Triangle();
      triangle.mesh = mesh;
      for(int i = 0; i < 3; i++) {
        final int vertex = mesh.indices[index + i * 2] * VERTEX_SIZE;
        final float[] corner = Arrays.copyOfRange(mesh.vertices, vertex, vertex + VERTEX_SIZE);
        triangle.corners[i] = corner;
        // Adding zero turns -0 into 0, they are not the same key
        triangle.positions[i] = new Vector3f(corner[0] + 0.0f, corner[1] + 0.0f, corner[2] + 0.0f);
        triangle.normals[i] = new Vector3f(corner[NORM], corner[NORM + 1], corner[NORM + 2]);
        if(((int)corner[FLAGS] & LIT_FLAG) == 0 || triangle.normals[i].lengthSquared() < 0.01f) {
          triangle.normals[i].zero();
        } else {
          triangle.normals[i].normalize();
        }
        triangle.points[i] = points.computeIfAbsent(triangle.positions[i], key -> points.size());
        triangle.placed[i] = pose.transformPosition(triangle.positions[i], new Vector3f());
        triangle.placedNormals[i] = pose.transformDirection(triangle.normals[i], new Vector3f());
      }

      final Vector3f[] p = triangle.positions;
      p[1].sub(p[0], triangle.face).cross(p[2].sub(p[0], new Vector3f()));
      final float area = triangle.face.length();
      if(area < 0.001f) {
        triangle.face.zero();
      } else {
        triangle.face.div(area);
        triangle.height = area / Math.max(p[0].distance(p[1]), Math.max(p[1].distance(p[2]), p[2].distance(p[0])));
        pose.transformDirection(triangle.face, triangle.placedFace);
        triangle.centre.set(triangle.placed[0]).add(triangle.placed[1]).add(triangle.placed[2]).div(3.0f);
        triangle.radius = Math.max(triangle.centre.distance(triangle.placed[0]), Math.max(triangle.centre.distance(triangle.placed[1]), triangle.centre.distance(triangle.placed[2])));
      }
      for(int i = 0; i < 3; i++) {
        triangle.controls[i] = curve(triangle, i, (i + 1) % 3, 0.0f);
      }
      triangles.add(triangle);
    }
  }

  /** How far in front of a face there is another one looking the same way, like a belt on a coat. A rounder coat would hide it. */
  private static float cover(final Triangle face, final List<Triangle> model) {
    final Vector3f inside = face.placedFace.negate(new Vector3f());
    // Further away than this, the size of the face is the smaller limit
    final float reach = face.radius + face.height * BEND / COVER;
    float cover = Float.MAX_VALUE;
    for(final Triangle other : model) {
      if(other != face && other.centre.distanceSquared(face.centre) < (reach + other.radius) * (reach + other.radius) && other.placedFace.dot(face.placedFace) > 0.5f) {
        for(int i = 0; i < SAMPLES.length; i++) {
          cover = Math.min(cover, distance(sample(other, i), inside, face.placed, face.placedFace));
          cover = Math.min(cover, distance(sample(face, i), face.placedFace, other.placed, other.placedFace));
        }
      }
    }
    return cover;
  }

  /** Points inside of a triangle. Not on its sides, which touch the neighbours. */
  private static final float[][] SAMPLES = {{0.9f, 0.05f, 0.05f}, {0.05f, 0.9f, 0.05f}, {0.05f, 0.05f, 0.9f}, {0.45f, 0.45f, 0.1f}, {0.1f, 0.45f, 0.45f}, {0.45f, 0.1f, 0.45f}, {0.34f, 0.33f, 0.33f}};

  private static Vector3f sample(final Triangle triangle, final int index) {
    final float[] weights = SAMPLES[index];
    return new Vector3f(triangle.placed[0]).mul(weights[0]).fma(weights[1], triangle.placed[1]).fma(weights[2], triangle.placed[2]);
  }

  /** How much of the model there is behind the middle of an edge */
  private static float thickness(final Edge edge, final List<Triangle> sides, final List<Triangle> triangles) {
    final Triangle first = sides.getFirst();
    final Vector3f origin = new Vector3f(first.positions[first.corner(edge.a)]).add(first.positions[first.corner(edge.b)]).div(2.0f);
    float thickness = Float.MAX_VALUE;
    for(final Triangle side : sides) {
      final Vector3f inside = side.face.negate(new Vector3f());
      for(final Triangle triangle : triangles) {
        // Only what looks the other way is the other side of the model
        if(!triangle.flat() && triangle.face.dot(inside) > 0.1f && !sides.contains(triangle)) {
          thickness = Math.min(thickness, distance(origin, inside, triangle.positions, triangle.face));
        }
      }
    }
    return thickness;
  }

  /** From a point to a triangle in a direction, or the largest value if it is not on the way */
  private static float distance(final Vector3f origin, final Vector3f direction, final Vector3f[] corners, final Vector3f face) {
    final float distance = corners[0].sub(origin, new Vector3f()).dot(face) / direction.dot(face);
    if(!(distance >= 0.0f)) {
      return Float.MAX_VALUE;
    }

    final Vector3f hit = new Vector3f(origin).fma(distance, direction);
    for(int i = 0; i < 3; i++) {
      final Vector3f side = corners[(i + 1) % 3].sub(corners[i], new Vector3f());
      if(side.cross(hit.sub(corners[i], new Vector3f())).dot(face) < 0.0f) {
        return Float.MAX_VALUE;
      }
    }
    return distance;
  }

  /** An edge that asks for a bit too much stops at the limit. When it asks for much more, it isn't a curve, and the edge becomes straight again. */
  private static float limit(final float height, final float room) {
    final float size = Math.abs(height);
    final float most = height < 0.0f ? room * HOLLOW : room;
    return size <= most || size == 0.0f ? height : Math.signum(height) * most * most / size;
  }

  /**
   * The control points of the edge between two corners, the one next to the first corner coming first
   * @param room how far they may leave the edge, zero when it is straight
   */
  private static Vector3f[] curve(final Triangle triangle, final int from, final int to, final float room) {
    final Vector3f a = triangle.positions[from];
    final Vector3f b = triangle.positions[to];
    final Vector3f along = b.sub(a, new Vector3f());
    final Vector3f nextToA = new Vector3f(a).fma(1.0f / 3.0f, along).fma(limit(-along.dot(triangle.normals[from]) / 3.0f, room), triangle.normals[from]);
    final Vector3f nextToB = new Vector3f(b).fma(-1.0f / 3.0f, along).fma(limit(along.dot(triangle.normals[to]) / 3.0f, room), triangle.normals[to]);
    return new Vector3f[] {nextToA, nextToB};
  }

  /**
   * A point of the edge that starts at a corner. The faces on both sides have to find exactly the same numbers, or what is behind shows through in dotted lines.
   * So they all go along the edge in the same direction.
   */
  private static Vector3f onEdge(final Triangle triangle, final int from, final int step, final int segments) {
    final int to = (from + 1) % 3;
    final Vector3f[] controls = triangle.controls[from];
    return triangle.points[from] < triangle.points[to]
      ? cubic(triangle.positions[from], controls[0], controls[1], triangle.positions[to], step, segments)
      : cubic(triangle.positions[to], controls[1], controls[0], triangle.positions[from], segments - step, segments);
  }

  private static Vector3f cubic(final Vector3f a, final Vector3f ab, final Vector3f ba, final Vector3f b, final int step, final int segments) {
    final float t = (float)step / segments;
    final float s = (float)(segments - step) / segments;
    return new Vector3f(a).mul(s * s * s).fma(3.0f * s * s * t, ab).fma(3.0f * s * t * t, ba).fma(t * t * t, b);
  }

  private static TmdObjLoaderMesh build(final TmdObjLoaderMesh source, final List<Triangle> all, final int segments) {
    if(source == null) {
      return null;
    }

    final List<Triangle> triangles = all.stream().filter(triangle -> triangle.mesh == source).toList();
    final int pointCount = (segments + 1) * (segments + 2) / 2;
    final TmdObjLoaderMesh mesh = new TmdObjLoaderMesh(triangles.size() * pointCount * VERTEX_SIZE, triangles.size() * segments * segments * 3, source.textured, source.translucent, source.translucency);
    mesh.curved = new CurvedVertices(triangles.size() * pointCount);

    for(final Triangle triangle : triangles) {
      patch(mesh, triangle, segments);
    }
    return mesh;
  }

  private static void patch(final TmdObjLoaderMesh mesh, final Triangle triangle, final int segments) {
    final Vector3f a = triangle.positions[0];
    final Vector3f b = triangle.positions[1];
    final Vector3f c = triangle.positions[2];
    final Vector3f[] normals = triangle.normals;
    final Vector3f[][] controls = triangle.controls;
    final Vector3f ab = controls[0][0];
    final Vector3f ba = controls[0][1];
    final Vector3f bc = controls[1][0];
    final Vector3f cb = controls[1][1];
    final Vector3f ca = controls[2][0];
    final Vector3f ac = controls[2][1];
    final Vector3f edges = new Vector3f(ab).add(ba).add(bc).add(cb).add(ca).add(ac).div(6.0f);
    final Vector3f middle = new Vector3f(a).add(b).add(c).div(3.0f);
    final Vector3f centre = new Vector3f(edges).mul(1.5f).fma(-0.5f, middle);

    final float[][] corners = triangle.corners;
    final boolean lit = ((int)corners[0][FLAGS] & LIT_FLAG) != 0;
    final int[] indices = {(int)corners[0][POS_SIZE - 1], (int)corners[1][POS_SIZE - 1], (int)corners[2][POS_SIZE - 1]};
    final int first = mesh.vertexIndex;

    for(int row = 0; row <= segments; row++) {
      for(int column = 0; column <= segments - row; column++) {
        final int rest = segments - row - column;
        final float v = (float)column / segments;
        final float w = (float)row / segments;
        final float u = (float)rest / segments;
        final int offset = mesh.vertexOffset;

        for(int i = 0; i < VERTEX_SIZE; i++) {
          mesh.vertices[offset + i] = corners[0][i];
        }

        final Vector3f position;
        if(row == 0) {
          position = onEdge(triangle, 0, column, segments);
        } else if(rest == 0) {
          position = onEdge(triangle, 1, row, segments);
        } else if(column == 0) {
          position = onEdge(triangle, 2, rest, segments);
        } else {
          position = new Vector3f(a).mul(u * u * u).fma(v * v * v, b).fma(w * w * w, c)
            .fma(3.0f * u * u * v, ab).fma(3.0f * u * v * v, ba).fma(3.0f * v * v * w, bc).fma(3.0f * v * w * w, cb)
            .fma(3.0f * w * w * u, ca).fma(3.0f * w * u * u, ac).fma(6.0f * u * v * w, centre);
        }
        mesh.vertices[offset] = position.x;
        mesh.vertices[offset + 1] = position.y;
        mesh.vertices[offset + 2] = position.z;
        // On an edge one of the three is zero, and the sum of the two others doesn't depend on their order
        position.sub(new Vector3f(a).mul(u).fma(v, b).fma(w, c));
        mesh.curved.add(indices, a, b, c, u, v, w, position.x, position.y, position.z);

        if(lit) {
          final Vector3f normal = new Vector3f(normals[0]).mul(u).fma(v, normals[1]).fma(w, normals[2]);
          if(normal.lengthSquared() > 1.0e-6f) {
            normal.normalize();
            mesh.vertices[offset + NORM] = normal.x;
            mesh.vertices[offset + NORM + 1] = normal.y;
            mesh.vertices[offset + NORM + 2] = normal.z;
          }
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
