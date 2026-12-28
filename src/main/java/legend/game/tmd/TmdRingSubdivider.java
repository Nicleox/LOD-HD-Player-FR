package legend.game.tmd;

import legend.core.MathHelper;
import legend.core.gpu.Bpp;
import legend.core.renderer.Translucency;
import org.joml.Vector3f;

import javax.annotation.Nullable;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Detects closed quad rings/shells and regular open quad grids/strips in eligible translucent TMD
 * parts and subdivides them smoothly.
 *
 * <p>Closed rings are split into {@value #RING_SUBDIVISIONS} along a periodic centripetal
 * Catmull-Rom curve (or a circle fit when planar/circular), and shells with 3+ rings are split
 * into {@value #HEIGHT_SUBDIVISIONS} between rings.
 *
 * <p>Regular open grids (at least 2x3 or 3x2) are split {@value #OPEN_GRID_SUBDIVISIONS}x{@value #OPEN_GRID_SUBDIVISIONS}
 * and 1xN/Nx1 strips (N >= 3) are split {@value #OPEN_GRID_SUBDIVISIONS} along the length and 1 across,
 * using open-ended centripetal Catmull-Rom curves along rows and columns. Sharp corners turning more
 * than 60 degrees break the curve. Boundary edges shared with or lying on any other face of the part
 * stay strictly straight. Original vertices stay exact, and UVs and colours stay bilinear.
 */
public final class TmdRingSubdivider {
  public static final int RING_SUBDIVISIONS = 4;
  public static final int HEIGHT_SUBDIVISIONS = 2;
  public static final int OPEN_GRID_SUBDIVISIONS = 4;
  public static final int MIN_RING_VERTICES = 6;
  public static final int MIN_STRIP_QUADS = 3;
  public static final double CIRCLE_FIT_TOLERANCE = 0.02;
  public static final double SHARP_CORNER_DEGREES = 60.0;
  public static final int MAX_ADDED_TRIANGLES_PER_PART = 20_000;
  /** Flag bit on vertex {@code inFlags} telling {@code battle_tmd_effect.fsh} to keep the original face untouched. */
  public static final int EFFECT_FORCE_ORIGINAL_FLAG = 0x20;
  /** Bit shift on vertex {@code inFlags} carrying Java's 1-based bound block index ({@code 1..16}) per original face. */
  public static final int EFFECT_BLOCK_INDEX_SHIFT = 6;
  private static final double SHARP_CORNER_COS = Math.cos(Math.toRadians(SHARP_CORNER_DEGREES)) - 1e-6;

  @FunctionalInterface
  public interface FaceBlockMatcher {
    int matchFaceFlags(int pageX, int pageY, int clutX, int clutY, int bpp, boolean textured, boolean translucent, int minU, int minV, int maxU, int maxV);
  }

  public record Stats(int ringCount, int trianglesBefore, int trianglesAfter, String reason) {
    public Stats(final int ringCount, final int trianglesBefore, final int trianglesAfter) {
      this(ringCount, trianglesBefore, trianglesAfter, ringCount > 0 ? "rounded" : "no_grid");
    }
  }

  public record Result(@Nullable TmdCpuMesh.Part part, Stats stats) { }

  private record PosKey(int x, int y, int z) {
    static PosKey of(final Vector3f v) {
      return new PosKey(
        Float.floatToIntBits(v.x == 0.0f ? 0.0f : v.x),
        Float.floatToIntBits(v.y == 0.0f ? 0.0f : v.y),
        Float.floatToIntBits(v.z == 0.0f ? 0.0f : v.z)
      );
    }
  }

  private record EdgeKey(int a, int b) {
    static EdgeKey of(final int u, final int v) {
      return u <= v ? new EdgeKey(u, v) : new EdgeKey(v, u);
    }
  }

  private static final class DecodedCorner {
    int vertexIndex;
    int posId;
    int normalIndex;
    float u;
    float v;
    float r;
    float g;
    float b;
    float a;
  }

  private static final class DecodedFace {
    final int id;
    final boolean quad;
    final boolean lit;
    final boolean textured;
    final boolean coloured;
    final boolean translucent;
    final boolean eligibleQuad;
    final int tpage;
    final int clut;
    final int flags;
    @Nullable
    final Translucency translucency;
    final DecodedCorner[] corners; // TMD order: 0=TL, 1=TR, 2=BL, 3=BR (perimeter: 0 -> 1 -> 3 -> 2)
    /** Canonical posIds in perimeter order (0, 1, 3, 2) for quads, or (0, 1, 2) for triangles. */
    final int[] perimeter;

    DecodedFace(
      final int id,
      final boolean quad,
      final boolean lit,
      final boolean textured,
      final boolean coloured,
      final boolean translucent,
      final boolean eligibleQuad,
      final int tpage,
      final int clut,
      final int flags,
      @Nullable final Translucency translucency,
      final DecodedCorner[] corners
    ) {
      this.id = id;
      this.quad = quad;
      this.lit = lit;
      this.textured = textured;
      this.coloured = coloured;
      this.translucent = translucent;
      this.eligibleQuad = eligibleQuad;
      this.tpage = tpage;
      this.clut = clut;
      this.flags = flags;
      this.translucency = translucency;
      this.corners = corners;
      if(quad) {
        this.perimeter = new int[] { corners[0].posId, corners[1].posId, corners[3].posId, corners[2].posId };
      } else {
        this.perimeter = new int[] { corners[0].posId, corners[1].posId, corners[2].posId };
      }
    }
  }

  private static final class ShellGrid {
    final boolean closed;
    final int rowCount; // number of quad rows
    final int colCount; // number of quad columns
    int uSub;
    int vSub;
    boolean torus;
    final int[][] gridPosIds; // closed: [rows+1][cols]; open: [rows+1][cols+1]
    final DecodedFace[][] quads; // [rows][cols]
    final int[][] tlCorner;
    final int[][] trCorner;
    final int[][] blCorner;
    final int[][] brCorner;
    final boolean[][] reversedWinding;
    final boolean[] constrainedTop; // length cols
    final boolean[] constrainedBottom; // length cols
    final boolean[] constrainedLeft; // length rows (open only)
    final boolean[] constrainedRight; // length rows (open only)

    ShellGrid(final boolean closed, final int rows, final int cols, final int uSub, final int vSub) {
      this.closed = closed;
      this.rowCount = rows;
      this.colCount = cols;
      this.uSub = uSub;
      this.vSub = vSub;
      this.gridPosIds = new int[rows + 1][closed ? cols : cols + 1];
      this.quads = new DecodedFace[rows][cols];
      this.tlCorner = new int[rows][cols];
      this.trCorner = new int[rows][cols];
      this.blCorner = new int[rows][cols];
      this.brCorner = new int[rows][cols];
      this.reversedWinding = new boolean[rows][cols];
      this.constrainedTop = new boolean[cols];
      this.constrainedBottom = new boolean[cols];
      this.constrainedLeft = new boolean[rows];
      this.constrainedRight = new boolean[rows];
    }
  }

  private static final class CircleFit {
    final Vector3f center;
    final Vector3f e1;
    final Vector3f e2;
    final Vector3f normal;
    final double cx;
    final double cy;
    final double[] angles;
    final double[] dThetas;
    final double[] radii;
    final double[] offsets;

    CircleFit(
      final Vector3f center,
      final Vector3f e1,
      final Vector3f e2,
      final Vector3f normal,
      final double cx,
      final double cy,
      final double[] angles,
      final double[] dThetas,
      final double[] radii,
      final double[] offsets
    ) {
      this.center = center;
      this.e1 = e1;
      this.e2 = e2;
      this.normal = normal;
      this.cx = cx;
      this.cy = cy;
      this.angles = angles;
      this.dThetas = dThetas;
      this.radii = radii;
      this.offsets = offsets;
    }

    Vector3f eval(final Vector3f[] points, final int seg, final double t, final boolean closed) {
      final int next = closed ? (seg + 1) % points.length : seg + 1;
      if(t <= 0.0) {
        return new Vector3f(points[seg]);
      }
      if(t >= 1.0) {
        return new Vector3f(points[next]);
      }
      final double theta = this.angles[seg] + this.dThetas[seg] * t;
      final double rad = this.radii[seg] + (this.radii[next] - this.radii[seg]) * t;
      final double z = this.offsets[seg] + (this.offsets[next] - this.offsets[seg]) * t;
      final double u = this.cx + rad * Math.cos(theta);
      final double v = this.cy + rad * Math.sin(theta);
      return new Vector3f(
        (float)(this.center.x + this.e1.x * u + this.e2.x * v + this.normal.x * z),
        (float)(this.center.y + this.e1.y * u + this.e2.y * v + this.normal.y * z),
        (float)(this.center.z + this.e1.z * u + this.e2.z * v + this.normal.z * z)
      );
    }
  }

  private TmdRingSubdivider() { }

  public static Result subdivide(
    final TmdPart objTable,
    final int specialFlags,
    final int textureWidth,
    final int textureHeight,
    final boolean drawTranslucent
  ) {
    return subdivide(objTable, specialFlags, textureWidth, textureHeight, drawTranslucent, null);
  }

  public static Result subdivide(
    final TmdPart objTable,
    final int specialFlags,
    final int textureWidth,
    final int textureHeight,
    final boolean drawTranslucent,
    @Nullable final FaceBlockMatcher faceBlockMatcher
  ) {
    return subdivide(objTable, specialFlags, textureWidth, textureHeight, drawTranslucent, faceBlockMatcher, 0);
  }

  static Result subdivide(final TmdPart objTable, final int specialFlags, final int textureWidth, final int textureHeight,
                          final boolean drawTranslucent, @Nullable final FaceBlockMatcher faceBlockMatcher, final int targetSegments) {
    final List<Vector3f> uniquePositions = new ArrayList<>();
    final Map<PosKey, Integer> posMap = new HashMap<>();
    final List<DecodedFace> faces = new ArrayList<>();
    boolean backfaceCulling = true;
    boolean anyTextured = false;
    int trianglesBefore = 0;

    final float[] colourScratch = new float[4];

    for(final TmdObjTable1c.Primitive primitive : objTable.primitives_10) {
      final int command = (primitive.header() | specialFlags) & 0xff04_0000;
      final int primitiveId = command >>> 24;
      if((primitiveId >>> 5 & 0b11) != 1) {
        throw new RuntimeException("Unsupported primitive type");
      }

      final boolean uniformLit = (specialFlags & 0x10) != 0;
      final boolean shaded = (command & 0x4_0000) != 0;
      final boolean gourad = (primitiveId & 0b1_0000) != 0;
      final boolean quad = (primitiveId & 0b1000) != 0;
      final boolean textured = (primitiveId & 0b100) != 0;
      final boolean translucent = ((primitiveId | specialFlags) & 0b10) != 0;
      final boolean lit = (primitiveId & 0b1) == 0;
      final boolean coloured = shaded || !lit || !textured;
      final int vertexCount = quad ? 4 : 3;

      if(textured && shaded) {
        throw new RuntimeException("Invalid primitive type");
      }
      if(!textured && !lit) {
        throw new RuntimeException("Invalid primitive type");
      }
      if(textured) {
        anyTextured = true;
      }

      int flags = 0;
      if(lit) {
        flags |= TmdCpuMesh.LIT_FLAG;
      }
      if(textured) {
        flags |= TmdCpuMesh.TEXTURED_FLAG;
      }
      if(coloured) {
        flags |= TmdCpuMesh.COLOURED_FLAG;
      }
      if(translucent) {
        flags |= TmdCpuMesh.TRANSLUCENT_FLAG;
        if(!textured || uniformLit) {
          backfaceCulling = false;
        }
      }
      if(quad) {
        flags |= TmdCpuMesh.QUAD_FLAG;
      }

      for(final byte[] data : primitive.data()) {
        final DecodedCorner[] corners = new DecodedCorner[vertexCount];
        for(int i = 0; i < vertexCount; i++) {
          corners[i] = new DecodedCorner();
        }

        int offset = 0;
        int clut = 0;
        int tpage = 0;
        Translucency translucency = null;
        if(textured) {
          for(int i = 0; i < vertexCount; i++) {
            corners[i].u = readUByte(data, offset++);
            corners[i].v = readUByte(data, offset++);
            if(i == 0) {
              clut = readUShort(data, offset);
            } else if(i == 1) {
              tpage = readUShort(data, offset);
              if(translucent) {
                translucency = Translucency.of((tpage >>> 5) & 0b11);
              }
            }
            offset += 2;
          }
          final Bpp bpp = Bpp.of((tpage >>> 7) & 0b11);
          if(bpp == Bpp.BITS_24) {
            if((textureWidth | textureHeight) == 0) {
              throw new RuntimeException("24bpp textures must have texture width/height specified");
            }
            for(int i = 0; i < vertexCount; i++) {
              corners[i].u /= textureWidth;
              corners[i].v /= textureHeight;
            }
          }
        }

        if(shaded || !lit) {
          for(int i = 0; i < vertexCount; i++) {
            final int col = readInt(data, offset);
            offset += 4;
            decodeColour(col, textured, colourScratch, corners[i]);
          }
        } else if(!textured) {
          final int col = readInt(data, offset);
          offset += 4;
          for(int i = 0; i < vertexCount; i++) {
            decodeColour(col, false, colourScratch, corners[i]);
          }
        } else {
          for(int i = 0; i < vertexCount; i++) {
            corners[i].r = 1.0f;
            corners[i].g = 1.0f;
            corners[i].b = 1.0f;
            corners[i].a = 1.0f;
          }
        }

        for(int i = 0; i < vertexCount; i++) {
          if(lit) {
            if(gourad || i == 0) {
              corners[i].normalIndex = readUShort(data, offset);
              offset += 2;
            } else {
              corners[i].normalIndex = corners[0].normalIndex;
            }
          }
          final int vIdx = readUShort(data, offset);
          offset += 2;
          corners[i].vertexIndex = vIdx;
          final Vector3f pos = objTable.vert_top_00[vIdx];
          final PosKey key = PosKey.of(pos);
          Integer posId = posMap.get(key);
          if(posId == null) {
            posId = uniquePositions.size();
            posMap.put(key, posId);
            uniquePositions.add(pos);
          }
          corners[i].posId = posId;
        }

        int faceFlags = flags;
        if(faceBlockMatcher != null && textured) {
          final int pageX = (tpage & 0xf) * 64;
          final int pageY = (tpage & 0x10) != 0 ? 256 : 0;
          final int clutX = (clut & 0x3f) * 16;
          final int clutY = clut >>> 6;
          final int bpp = (tpage >>> 7) & 0b11;
          int minU = Integer.MAX_VALUE;
          int maxU = Integer.MIN_VALUE;
          int minV = Integer.MAX_VALUE;
          int maxV = Integer.MIN_VALUE;
          for(int i = 0; i < vertexCount; i++) {
            final int u = readUByte(data, i * 4);
            final int v = readUByte(data, i * 4 + 1);
            if(u < minU) minU = u;
            if(u > maxU) maxU = u;
            if(v < minV) minV = v;
            if(v > maxV) maxV = v;
          }
          faceFlags |= faceBlockMatcher.matchFaceFlags(pageX, pageY, clutX, clutY, bpp, true, translucent, minU, minV, maxU, maxV);
        }

        final boolean eligibleQuad = quad && (translucent || drawTranslucent);
        faces.add(new DecodedFace(
          faces.size(), quad, lit, textured, coloured, translucent, eligibleQuad,
          tpage, clut, faceFlags, translucency, corners
        ));
        trianglesBefore += quad ? 2 : 1;
      }
    }

    if(faces.isEmpty()) {
      return new Result(null, new Stats(0, 0, 0, "no_eligible_quads"));
    }

    int eligibleQuadCount = 0;
    for(final DecodedFace face : faces) {
      if(face.eligibleQuad) {
        eligibleQuadCount++;
      }
    }
    if(eligibleQuadCount == 0) {
      return new Result(null, new Stats(0, trianglesBefore, trianglesBefore, "no_eligible_quads"));
    }

    // Build edge adjacency across ALL faces of this part
    final Map<EdgeKey, List<DecodedFace>> edgeToFaces = new HashMap<>();
    for(final DecodedFace face : faces) {
      final int n = face.perimeter.length;
      for(int i = 0; i < n; i++) {
        final int a = face.perimeter[i];
        final int b = face.perimeter[(i + 1) % n];
        if(a == b) {
          continue;
        }
        edgeToFaces.computeIfAbsent(EdgeKey.of(a, b), k -> new ArrayList<>(2)).add(face);
      }
    }

    // Extract connected components of eligible quads (stopping at non-eligible or >2-face edges, not discarding the component)
    final boolean[] visited = new boolean[faces.size()];
    final List<ShellGrid> shells = new ArrayList<>();
    final Set<Integer> subdividedFaceIds = new HashSet<>();
    boolean sawFlat = false;
    boolean sawSharedEdgeBlock = false;
    boolean sawRoundedRing = false;
    boolean sawRoundedGrid = false;

    for(final DecodedFace seed : faces) {
      if(!seed.eligibleQuad || visited[seed.id]) {
        continue;
      }
      final List<DecodedFace> component = new ArrayList<>();
      final Set<Integer> componentIds = new HashSet<>();
      final ArrayDeque<DecodedFace> queue = new ArrayDeque<>();
      visited[seed.id] = true;
      queue.add(seed);

      while(!queue.isEmpty()) {
        final DecodedFace cur = queue.poll();
        component.add(cur);
        componentIds.add(cur.id);
        final int n = cur.perimeter.length;
        for(int i = 0; i < n; i++) {
          final int a = cur.perimeter[i];
          final int b = cur.perimeter[(i + 1) % n];
          if(a == b) {
            continue;
          }
          final List<DecodedFace> adj = edgeToFaces.get(EdgeKey.of(a, b));
          if(adj == null || adj.size() != 2) {
            if(adj != null && adj.size() > 2) {
              sawSharedEdgeBlock = true;
            }
            continue;
          }
          for(final DecodedFace next : adj) {
            if(next == cur || !next.eligibleQuad) {
              continue;
            }
            if(!visited[next.id]) {
              visited[next.id] = true;
              queue.add(next);
            }
          }
        }
      }

      if(component.size() < MIN_STRIP_QUADS) {
        if(isFlatCoplanarStraight(component, uniquePositions)) {
          sawFlat = true;
        }
        continue;
      }

      final ShellGrid shell = detectShellGrid(component, componentIds, faces, edgeToFaces, uniquePositions);
      if(shell != null) {
        if(allBoundaryConstrained(shell) && shell.rowCount == 1) {
          sawSharedEdgeBlock = true;
          continue;
        }
        shells.add(shell);
        sawRoundedRing = true;
        for(final DecodedFace f : component) {
          subdividedFaceIds.add(f.id);
        }
        continue;
      }

      final ShellGrid openGrid = detectOpenGrid(component, componentIds, faces, edgeToFaces, uniquePositions);
      if(openGrid != null) {
        if(isFlatCoplanarStraightGrid(openGrid, uniquePositions)) {
          sawFlat = true;
          continue;
        }
        if(isStripFullyConstrained(openGrid)) {
          sawSharedEdgeBlock = true;
          continue;
        }
        shells.add(openGrid);
        sawRoundedGrid = true;
        for(final DecodedFace f : component) {
          subdividedFaceIds.add(f.id);
        }
      } else if(isFlatCoplanarStraight(component, uniquePositions)) {
        sawFlat = true;
      }
    }

    if(shells.isEmpty()) {
      final String reason = sawSharedEdgeBlock ? "shared_edge" : (sawFlat ? "flat" : "no_grid");
      return new Result(null, new Stats(0, trianglesBefore, trianglesBefore, reason));
    }

    // Preserve the baseline mesh when extra detail would exceed the existing per-part budget.
    long budget = MAX_ADDED_TRIANGLES_PER_PART;
    for(final ShellGrid shell : shells) {
      budget -= 2L * shell.rowCount * shell.colCount * (shell.uSub * shell.vSub - 1);
    }
    for(final ShellGrid shell : shells) {
      if(targetSegments <= 0 || budget <= 0) {
        break;
      }
      final int gridDetail = targetSegments >= 128 ? 8 : 6;
      final int u = shell.closed ? Math.clamp(Math.ceilDiv(targetSegments, shell.colCount), shell.uSub, 16) : (shell.colCount > 1 ? gridDetail : shell.uSub);
      final int v = shell.closed ? (shell.rowCount > 1 ? 4 : 1) : (shell.rowCount > 1 ? gridDetail : shell.vSub);
      final long cost = 2L * shell.rowCount * shell.colCount * (u * v - shell.uSub * shell.vSub);
      if(cost <= budget) {
        shell.uSub = u;
        shell.vSub = v;
        budget -= cost;
      }
    }
    long addedTriangles = 0L;
    for(final ShellGrid shell : shells) {
      final long origQuads = (long)shell.rowCount * shell.colCount;
      final long subQuadsPerOrig = (long)shell.uSub * shell.vSub;
      addedTriangles += origQuads * (subQuadsPerOrig - 1L) * 2L;
      if(addedTriangles > MAX_ADDED_TRIANGLES_PER_PART) {
        return new Result(null, new Stats(0, trianglesBefore, trianglesBefore, "too_large"));
      }
    }

    // Count output sizes per mesh slot
    final int[] translucentVerts = new int[Translucency.values().length];
    final int[] translucentIndices = new int[Translucency.values().length];
    int opaqueVerts = 0;
    int opaqueIndices = 0;
    int untexturedTranslucentVerts = 0;
    int untexturedTranslucentIndices = 0;

    int totalRounded = 0;
    int trianglesAfter = 0;
    final int vs = TmdCpuMesh.VERTEX_SIZE;

    for(final ShellGrid shell : shells) {
      totalRounded += shell.closed ? (shell.rowCount + 1) : 1;
      final int subQuads = shell.uSub * shell.vSub;
      final int addV = subQuads * 4 * vs;
      final int addI = subQuads * 6;
      for(int r = 0; r < shell.rowCount; r++) {
        for(int c = 0; c < shell.colCount; c++) {
          final DecodedFace f = shell.quads[r][c];
          trianglesAfter += subQuads * 2;
          if(f.translucent && f.textured) {
            final int ti = f.translucency.ordinal();
            translucentVerts[ti] += addV;
            translucentIndices[ti] += addI;
          } else if(f.translucent) {
            untexturedTranslucentVerts += addV;
            untexturedTranslucentIndices += addI;
          } else {
            opaqueVerts += addV;
            opaqueIndices += addI;
          }
        }
      }
    }

    for(final DecodedFace f : faces) {
      if(subdividedFaceIds.contains(f.id)) {
        continue;
      }
      final int vc = f.quad ? 4 : 3;
      final int ic = f.quad ? 6 : 3;
      final int addV = vc * vs;
      trianglesAfter += f.quad ? 2 : 1;
      if(f.translucent && f.textured) {
        final int ti = f.translucency.ordinal();
        translucentVerts[ti] += addV;
        translucentIndices[ti] += ic;
      } else if(f.translucent) {
        untexturedTranslucentVerts += addV;
        untexturedTranslucentIndices += ic;
      } else {
        opaqueVerts += addV;
        opaqueIndices += ic;
      }
    }

    final TmdObjLoaderMeshes meshes = new TmdObjLoaderMeshes();
    if(opaqueVerts != 0) {
      meshes.opaque = new TmdObjLoaderMesh(opaqueVerts, opaqueIndices, anyTextured, false, null);
    }
    if(untexturedTranslucentVerts != 0) {
      meshes.untexturedTranslucent = new TmdObjLoaderMesh(untexturedTranslucentVerts, untexturedTranslucentIndices, false, true, null);
    }
    final List<TmdObjLoaderMesh> transList = new ArrayList<>();
    for(int i = 0; i < translucentVerts.length; i++) {
      if(translucentVerts[i] != 0) {
        transList.add(new TmdObjLoaderMesh(translucentVerts[i], translucentIndices[i], anyTextured, true, Translucency.values()[i]));
      }
    }
    meshes.translucent = transList.toArray(TmdObjLoaderMesh[]::new);

    // Emit subdivided shell/grid quads
    final Vector3f n0 = new Vector3f();
    final Vector3f n1 = new Vector3f();
    final Vector3f n2 = new Vector3f();
    final Vector3f n3 = new Vector3f();

    for(final ShellGrid shell : shells) {
      final int rows = shell.rowCount;
      final int cols = shell.colCount;
      final int m = rows + 1;
      final int uSub = shell.uSub;
      final int vSub = shell.vSub;
      final int fineCols = shell.closed ? (cols * uSub) : (cols * uSub + 1);
      final int fineRows = rows * vSub + 1;

      final Vector3f[][] surface = new Vector3f[fineRows][fineCols];
      if(shell.closed) {
        final Vector3f[][] ringFine = new Vector3f[m][fineCols];
        for(int r = 0; r < m; r++) {
          final Vector3f[] origRing = new Vector3f[cols];
          for(int c = 0; c < cols; c++) {
            origRing[c] = uniquePositions.get(shell.gridPosIds[r][c]);
          }
          final boolean[] rowConstrained = r == 0 ? shell.constrainedTop : (r == rows ? shell.constrainedBottom : null);
          ringFine[r] = subdivideClosedRing(origRing, uSub, rowConstrained);
        }
        if(vSub == 1) {
          for(int r = 0; r < m; r++) {
            surface[r] = ringFine[r];
          }
        } else {
          final Vector3f[] colOrig = new Vector3f[m];
          for(int fc = 0; fc < fineCols; fc++) {
            for(int r = 0; r < m; r++) {
              colOrig[r] = ringFine[r][fc];
            }
            final Vector3f[] colFine = shell.torus
              ? subdivideClosedRing(Arrays.copyOf(colOrig, rows), vSub, null)
              : subdivideOpenCurveWithCorners(colOrig, vSub, null);
            for(int fr = 0; fr < fineRows; fr++) {
              surface[fr][fc] = colFine[fr % colFine.length];
            }
          }
        }
      } else {
        // Open regular grid / 1xN strip: open-ended centripetal Catmull-Rom along rows then columns
        final Vector3f[][] rowFine = new Vector3f[m][fineCols];
        for(int r = 0; r < m; r++) {
          final Vector3f[] origRow = new Vector3f[cols + 1];
          for(int c = 0; c <= cols; c++) {
            origRow[c] = uniquePositions.get(shell.gridPosIds[r][c]);
          }
          final boolean[] rowConstrained = r == 0 ? shell.constrainedTop : (r == rows ? shell.constrainedBottom : null);
          rowFine[r] = subdivideOpenCurveWithCorners(origRow, uSub, rowConstrained);
        }
        if(vSub == 1) {
          for(int r = 0; r < m; r++) {
            surface[r] = rowFine[r];
          }
        } else {
          final Vector3f[] colOrig = new Vector3f[m];
          for(int fc = 0; fc < fineCols; fc++) {
            for(int r = 0; r < m; r++) {
              colOrig[r] = rowFine[r][fc];
            }
            final boolean[] colConstrained = fc == 0 ? shell.constrainedLeft : (fc == fineCols - 1 ? shell.constrainedRight : null);
            final Vector3f[] colFine = subdivideOpenCurveWithCorners(colOrig, vSub, colConstrained);
            for(int fr = 0; fr < fineRows; fr++) {
              surface[fr][fc] = colFine[fr];
            }
          }
        }
      }

      // Emit sub-quads for every original quad using the shared surface array (zero cracks inside patch)
      for(int r = 0; r < rows; r++) {
        for(int c = 0; c < cols; c++) {
          final DecodedFace f = shell.quads[r][c];
          final TmdObjLoaderMesh mesh = targetMesh(meshes, f);
          final DecodedCorner cTL = f.corners[shell.tlCorner[r][c]];
          final DecodedCorner cTR = f.corners[shell.trCorner[r][c]];
          final DecodedCorner cBL = f.corners[shell.blCorner[r][c]];
          final DecodedCorner cBR = f.corners[shell.brCorner[r][c]];
          final boolean rev = shell.reversedWinding[r][c];

          if(f.lit) {
            readNormal(objTable, cTL.normalIndex, n0);
            readNormal(objTable, cTR.normalIndex, n1);
            readNormal(objTable, cBL.normalIndex, n2);
            readNormal(objTable, cBR.normalIndex, n3);
          }

          for(int dv = 0; dv < vSub; dv++) {
            final float t0 = (float)dv / vSub;
            final float t1 = (float)(dv + 1) / vSub;
            final int fr0 = r * vSub + dv;
            final int fr1 = fr0 + 1;

            for(int du = 0; du < uSub; du++) {
              final float s0 = (float)du / uSub;
              final float s1 = (float)(du + 1) / uSub;
              final int fc0 = shell.closed ? ((c * uSub + du) % fineCols) : (c * uSub + du);
              final int fc1 = shell.closed ? ((c * uSub + du + 1) % fineCols) : (fc0 + 1);

              final Vector3f pTL = surface[fr0][fc0];
              final Vector3f pTR = surface[fr0][fc1];
              final Vector3f pBL = surface[fr1][fc0];
              final Vector3f pBR = surface[fr1][fc1];

              emitQuadIndices(mesh);
              if(!rev) {
                emitBilerpVertex(mesh, f, pTL, s0, t0, cTL, cTR, cBL, cBR, n0, n1, n2, n3);
                emitBilerpVertex(mesh, f, pTR, s1, t0, cTL, cTR, cBL, cBR, n0, n1, n2, n3);
                emitBilerpVertex(mesh, f, pBL, s0, t1, cTL, cTR, cBL, cBR, n0, n1, n2, n3);
                emitBilerpVertex(mesh, f, pBR, s1, t1, cTL, cTR, cBL, cBR, n0, n1, n2, n3);
              } else {
                emitBilerpVertex(mesh, f, pTR, s1, t0, cTL, cTR, cBL, cBR, n0, n1, n2, n3);
                emitBilerpVertex(mesh, f, pTL, s0, t0, cTL, cTR, cBL, cBR, n0, n1, n2, n3);
                emitBilerpVertex(mesh, f, pBR, s1, t1, cTL, cTR, cBL, cBR, n0, n1, n2, n3);
                emitBilerpVertex(mesh, f, pBL, s0, t1, cTL, cTR, cBL, cBR, n0, n1, n2, n3);
              }
              mesh.vertexIndex += 4;
            }
          }
        }
      }
    }

    // Emit untouched non-ring faces verbatim
    for(final DecodedFace f : faces) {
      if(subdividedFaceIds.contains(f.id)) {
        continue;
      }
      final TmdObjLoaderMesh mesh = targetMesh(meshes, f);
      if(f.quad) {
        emitQuadIndices(mesh);
      } else {
        emitTriIndices(mesh);
      }
      for(final DecodedCorner corner : f.corners) {
        final Vector3f pos = objTable.vert_top_00[corner.vertexIndex];
        mesh.vertices[mesh.vertexOffset++] = pos.x;
        mesh.vertices[mesh.vertexOffset++] = pos.y;
        mesh.vertices[mesh.vertexOffset++] = pos.z;
        mesh.vertices[mesh.vertexOffset++] = corner.vertexIndex;

        if(f.lit) {
          readNormal(objTable, corner.normalIndex, n0);
          mesh.vertices[mesh.vertexOffset++] = n0.x;
          mesh.vertices[mesh.vertexOffset++] = n0.y;
          mesh.vertices[mesh.vertexOffset++] = n0.z;
        } else {
          mesh.vertexOffset += TmdCpuMesh.NORM_SIZE;
        }

        if(f.textured) {
          mesh.vertices[mesh.vertexOffset++] = corner.u;
          mesh.vertices[mesh.vertexOffset++] = corner.v;
          mesh.vertices[mesh.vertexOffset++] = f.tpage;
          mesh.vertices[mesh.vertexOffset++] = f.clut;
        } else {
          mesh.vertexOffset += TmdCpuMesh.UV_SIZE + TmdCpuMesh.TPAGE_SIZE + TmdCpuMesh.CLUT_SIZE;
        }

        mesh.vertices[mesh.vertexOffset++] = corner.r;
        mesh.vertices[mesh.vertexOffset++] = corner.g;
        mesh.vertices[mesh.vertexOffset++] = corner.b;
        mesh.vertices[mesh.vertexOffset++] = corner.a;
        mesh.vertices[mesh.vertexOffset++] = f.flags;
      }
      mesh.vertexIndex += f.corners.length;
    }

    final String roundReason = (sawRoundedRing && sawRoundedGrid) ? "rounded_mixed" : (sawRoundedRing ? "rounded_ring" : "rounded_grid");
    return new Result(new TmdCpuMesh.Part(meshes, backfaceCulling), new Stats(totalRounded, trianglesBefore, trianglesAfter, roundReason));
  }

  @Nullable
  private static ShellGrid detectShellGrid(
    final List<DecodedFace> component,
    final Set<Integer> componentIds,
    final List<DecodedFace> allFaces,
    final Map<EdgeKey, List<DecodedFace>> globalEdgeToFaces,
    final List<Vector3f> uniquePositions
  ) {
    final Map<EdgeKey, List<DecodedFace>> edgeMap = new HashMap<>();
    for(final DecodedFace f : component) {
      for(int i = 0; i < 4; i++) {
        final int a = f.perimeter[i];
        final int b = f.perimeter[(i + 1) % 4];
        if(a == b) {
          return null;
        }
        edgeMap.computeIfAbsent(EdgeKey.of(a, b), k -> new ArrayList<>(2)).add(f);
      }
    }

    // Collect boundary edges (degree 1) and reject any non-manifold edge
    final Map<Integer, List<Integer>> boundaryAdj = new LinkedHashMap<>();
    for(final Map.Entry<EdgeKey, List<DecodedFace>> entry : edgeMap.entrySet()) {
      final int deg = entry.getValue().size();
      if(deg > 2) {
        return null;
      }
      if(deg == 1) {
        final EdgeKey e = entry.getKey();
        boundaryAdj.computeIfAbsent(e.a, k -> new ArrayList<>(2)).add(e.b);
        boundaryAdj.computeIfAbsent(e.b, k -> new ArrayList<>(2)).add(e.a);
      }
    }

    if(boundaryAdj.isEmpty()) {
      return detectTorus(component, edgeMap, uniquePositions);
    }
    for(final List<Integer> nbrs : boundaryAdj.values()) {
      if(nbrs.size() != 2) {
        return null;
      }
    }

    // Trace closed boundary loops; cylindrical bands/shells have exactly 2
    final Set<Integer> seenVerts = new HashSet<>();
    final List<List<Integer>> loops = new ArrayList<>();
    for(final Integer start : boundaryAdj.keySet()) {
      if(seenVerts.contains(start)) {
        continue;
      }
      final List<Integer> loop = new ArrayList<>();
      int prev = -1;
      int cur = start;
      while(true) {
        seenVerts.add(cur);
        loop.add(cur);
        final List<Integer> nbrs = boundaryAdj.get(cur);
        final int next = nbrs.get(0) != prev ? nbrs.get(0) : nbrs.get(1);
        prev = cur;
        cur = next;
        if(cur == start) {
          break;
        }
        if(seenVerts.contains(cur)) {
          return null;
        }
      }
      loops.add(loop);
    }

    if(loops.size() != 2) {
      return null;
    }
    final List<Integer> startRing = loops.get(0);
    final List<Integer> endRing = loops.get(1);
    final int cols = startRing.size();
    if(cols < MIN_RING_VERTICES || endRing.size() != cols) {
      return null;
    }
    final Set<Integer> endRingSet = new HashSet<>(endRing);
    if(endRingSet.size() != cols) {
      return null;
    }

    if(component.size() % cols != 0) {
      return null;
    }
    final int rows = component.size() / cols;
    if(rows < 1) {
      return null;
    }

    final int vSub = (rows + 1) >= 3 ? HEIGHT_SUBDIVISIONS : 1;
    final ShellGrid grid = new ShellGrid(true, rows, cols, RING_SUBDIVISIONS, vSub);
    for(int c = 0; c < cols; c++) {
      grid.gridPosIds[0][c] = startRing.get(c);
    }

    final Set<Integer> usedQuads = new HashSet<>(component.size());
    final Set<Integer> allRingVerts = new HashSet<>(startRing);

    for(int r = 0; r < rows; r++) {
      final int[] nextRing = new int[cols];
      Arrays.fill(nextRing, -1);

      for(int c = 0; c < cols; c++) {
        final int a = grid.gridPosIds[r][c];
        final int b = grid.gridPosIds[r][(c + 1) % cols];
        final List<DecodedFace> candidates = edgeMap.get(EdgeKey.of(a, b));
        if(candidates == null) {
          return null;
        }

        DecodedFace chosen = null;
        for(final DecodedFace f : candidates) {
          if(!usedQuads.contains(f.id)) {
            if(chosen != null) {
              return null;
            }
            chosen = f;
          }
        }
        if(chosen == null) {
          return null;
        }
        usedQuads.add(chosen.id);

        if(!mapQuadToGridSlot(chosen, a, b, grid, r, c)) {
          return null;
        }
        final int oppA = chosen.corners[grid.blCorner[r][c]].posId;
        final int oppB = chosen.corners[grid.brCorner[r][c]].posId;

        if(nextRing[c] != -1 && nextRing[c] != oppA) {
          return null;
        }
        final int nextCol = (c + 1) % cols;
        if(nextRing[nextCol] != -1 && nextRing[nextCol] != oppB) {
          return null;
        }
        nextRing[c] = oppA;
        nextRing[nextCol] = oppB;
      }

      for(int c = 0; c < cols; c++) {
        if(nextRing[c] < 0 || !allRingVerts.add(nextRing[c])) {
          return null;
        }
        grid.gridPosIds[r + 1][c] = nextRing[c];
      }

      if(r == rows - 1) {
        for(int c = 0; c < cols; c++) {
          final List<DecodedFace> bEdge = edgeMap.get(EdgeKey.of(nextRing[c], nextRing[(c + 1) % cols]));
          if(bEdge == null || bEdge.size() != 1 || !endRingSet.contains(nextRing[c])) {
            return null;
          }
        }
      }
    }

    if(usedQuads.size() != component.size()) {
      return null;
    }

    for(int c = 0; c < cols; c++) {
      final int nc = (c + 1) % cols;
      grid.constrainedTop[c] = isEdgeConstrainedByOtherFace(grid.gridPosIds[0][c], grid.gridPosIds[0][nc], componentIds, allFaces, globalEdgeToFaces, uniquePositions);
      grid.constrainedBottom[c] = isEdgeConstrainedByOtherFace(grid.gridPosIds[rows][c], grid.gridPosIds[rows][nc], componentIds, allFaces, globalEdgeToFaces, uniquePositions);
    }
    return grid;
  }

  /** Detects a regular open quad grid (>=2x3 or >=3x2 -> 4x4) or 1xN/Nx1 strip (N>=3 -> 4x1 / 1x4). */
  @Nullable
  private static ShellGrid detectOpenGrid(
    final List<DecodedFace> component,
    final Set<Integer> componentIds,
    final List<DecodedFace> allFaces,
    final Map<EdgeKey, List<DecodedFace>> globalEdgeToFaces,
    final List<Vector3f> uniquePositions
  ) {
    final Map<EdgeKey, List<DecodedFace>> edgeMap = new HashMap<>();
    final Map<Integer, Integer> vertQuadCount = new HashMap<>();
    for(final DecodedFace f : component) {
      final Set<Integer> faceVerts = new HashSet<>(4);
      for(int i = 0; i < 4; i++) {
        final int a = f.perimeter[i];
        final int b = f.perimeter[(i + 1) % 4];
        if(a == b || !faceVerts.add(a)) {
          return null;
        }
        edgeMap.computeIfAbsent(EdgeKey.of(a, b), k -> new ArrayList<>(2)).add(f);
        vertQuadCount.merge(a, 1, Integer::sum);
      }
    }

    // Collect boundary edges (degree 1) and reject any non-manifold edge
    final Map<Integer, List<Integer>> boundaryAdj = new LinkedHashMap<>();
    for(final Map.Entry<EdgeKey, List<DecodedFace>> entry : edgeMap.entrySet()) {
      final int deg = entry.getValue().size();
      if(deg > 2) {
        return null;
      }
      if(deg == 1) {
        final EdgeKey e = entry.getKey();
        boundaryAdj.computeIfAbsent(e.a, k -> new ArrayList<>(2)).add(e.b);
        boundaryAdj.computeIfAbsent(e.b, k -> new ArrayList<>(2)).add(e.a);
      }
    }

    if(boundaryAdj.isEmpty()) {
      return null;
    }
    for(final List<Integer> nbrs : boundaryAdj.values()) {
      if(nbrs.size() != 2) {
        return null;
      }
    }

    // Every inner vertex has 4 quads, every boundary vertex has 2 quads (edge) or 1 quad (corner)
    int cornerCount = 0;
    for(final Map.Entry<Integer, Integer> entry : vertQuadCount.entrySet()) {
      final int v = entry.getKey();
      final int qCount = entry.getValue();
      final boolean onBoundary = boundaryAdj.containsKey(v);
      if(!onBoundary) {
        if(qCount != 4) {
          return null;
        }
      } else if(qCount == 1) {
        cornerCount++;
      } else if(qCount != 2) {
        return null;
      }
    }
    if(cornerCount != 4) {
      return null;
    }

    // Trace single simple boundary loop
    final Integer start = boundaryAdj.keySet().iterator().next();
    final List<Integer> loop = new ArrayList<>();
    final Set<Integer> seen = new HashSet<>();
    int prev = -1;
    int cur = start;
    while(true) {
      seen.add(cur);
      loop.add(cur);
      final List<Integer> nbrs = boundaryAdj.get(cur);
      final int next = nbrs.get(0) != prev ? nbrs.get(0) : nbrs.get(1);
      prev = cur;
      cur = next;
      if(cur == start) {
        break;
      }
      if(seen.contains(cur)) {
        return null;
      }
    }
    if(loop.size() != boundaryAdj.size()) {
      return null;
    }

    final int[] cornerIndices = new int[4];
    int ci = 0;
    for(int i = 0; i < loop.size(); i++) {
      if(vertQuadCount.get(loop.get(i)) == 1) {
        cornerIndices[ci++] = i;
      }
    }
    if(ci != 4) {
      return null;
    }

    final int len = loop.size();
    final int s0 = cornerIndices[1] - cornerIndices[0];
    final int s1 = cornerIndices[2] - cornerIndices[1];
    final int s2 = cornerIndices[3] - cornerIndices[2];
    final int s3 = len - cornerIndices[3] + cornerIndices[0];
    if(s0 != s2 || s1 != s3) {
      return null;
    }

    final int cols = s0;
    final int rows = s1;
    if(component.size() != rows * cols) {
      return null;
    }

    final int uSub;
    final int vSub;
    if((rows >= 2 && cols >= 3) || (rows >= 3 && cols >= 2)) {
      uSub = OPEN_GRID_SUBDIVISIONS;
      vSub = OPEN_GRID_SUBDIVISIONS;
    } else if(rows == 1 && cols >= MIN_STRIP_QUADS) {
      uSub = OPEN_GRID_SUBDIVISIONS;
      vSub = 1;
    } else if(cols == 1 && rows >= MIN_STRIP_QUADS) {
      uSub = 1;
      vSub = OPEN_GRID_SUBDIVISIONS;
    } else {
      return null;
    }

    final ShellGrid grid = new ShellGrid(false, rows, cols, uSub, vSub);
    final int cStart = cornerIndices[0];
    for(int c = 0; c <= cols; c++) {
      grid.gridPosIds[0][c] = loop.get((cStart + c) % len);
    }

    final Set<Integer> usedQuads = new HashSet<>(component.size());
    final Set<Integer> usedVerts = new HashSet<>();
    for(int c = 0; c <= cols; c++) {
      usedVerts.add(grid.gridPosIds[0][c]);
    }

    for(int r = 0; r < rows; r++) {
      final int[] nextRow = new int[cols + 1];
      Arrays.fill(nextRow, -1);

      for(int c = 0; c < cols; c++) {
        final int a = grid.gridPosIds[r][c];
        final int b = grid.gridPosIds[r][c + 1];
        final List<DecodedFace> candidates = edgeMap.get(EdgeKey.of(a, b));
        if(candidates == null) {
          return null;
        }

        DecodedFace chosen = null;
        for(final DecodedFace f : candidates) {
          if(!usedQuads.contains(f.id)) {
            if(chosen != null) {
              return null;
            }
            chosen = f;
          }
        }
        if(chosen == null) {
          return null;
        }
        usedQuads.add(chosen.id);

        if(!mapQuadToGridSlot(chosen, a, b, grid, r, c)) {
          return null;
        }
        final int oppA = chosen.corners[grid.blCorner[r][c]].posId;
        final int oppB = chosen.corners[grid.brCorner[r][c]].posId;

        if(nextRow[c] != -1 && nextRow[c] != oppA) {
          return null;
        }
        if(nextRow[c + 1] != -1 && nextRow[c + 1] != oppB) {
          return null;
        }
        nextRow[c] = oppA;
        nextRow[c + 1] = oppB;
      }

      for(int c = 0; c <= cols; c++) {
        if(nextRow[c] < 0 || !usedVerts.add(nextRow[c])) {
          return null;
        }
        grid.gridPosIds[r + 1][c] = nextRow[c];
      }
    }

    if(usedQuads.size() != component.size()) {
      return null;
    }

    // Verify all 4 sides lie on boundary edges (degree 1 in component)
    for(int c = 0; c < cols; c++) {
      final List<DecodedFace> b = edgeMap.get(EdgeKey.of(grid.gridPosIds[rows][c], grid.gridPosIds[rows][c + 1]));
      if(b == null || b.size() != 1) {
        return null;
      }
    }
    for(int r = 0; r < rows; r++) {
      final List<DecodedFace> left = edgeMap.get(EdgeKey.of(grid.gridPosIds[r][0], grid.gridPosIds[r + 1][0]));
      final List<DecodedFace> right = edgeMap.get(EdgeKey.of(grid.gridPosIds[r][cols], grid.gridPosIds[r + 1][cols]));
      if(left == null || left.size() != 1 || right == null || right.size() != 1) {
        return null;
      }
    }

    // Mark boundary edges that are shared with or lie on any other face of the part (stay strictly straight)
    for(int c = 0; c < cols; c++) {
      grid.constrainedTop[c] = isEdgeConstrainedByOtherFace(grid.gridPosIds[0][c], grid.gridPosIds[0][c + 1], componentIds, allFaces, globalEdgeToFaces, uniquePositions);
      grid.constrainedBottom[c] = isEdgeConstrainedByOtherFace(grid.gridPosIds[rows][c], grid.gridPosIds[rows][c + 1], componentIds, allFaces, globalEdgeToFaces, uniquePositions);
    }
    for(int r = 0; r < rows; r++) {
      grid.constrainedLeft[r] = isEdgeConstrainedByOtherFace(grid.gridPosIds[r][0], grid.gridPosIds[r + 1][0], componentIds, allFaces, globalEdgeToFaces, uniquePositions);
      grid.constrainedRight[r] = isEdgeConstrainedByOtherFace(grid.gridPosIds[r][cols], grid.gridPosIds[r + 1][cols], componentIds, allFaces, globalEdgeToFaces, uniquePositions);
    }
    return grid;
  }

  /** A closed tube has no boundary loops. Follow opposite edges through a complete quad lattice.
   * Require circular major rings and an untwisted seam, leaving arbitrary closed models alone. */
  @Nullable
  private static ShellGrid detectTorus(final List<DecodedFace> faces, final Map<EdgeKey, List<DecodedFace>> edges,
                                      final List<Vector3f> positions) {
    if(faces.size() < 36 || faces.size() > MAX_ADDED_TRIANGLES_PER_PART / 14) {
      return null;
    }
    final DecodedFace seed = faces.getFirst();
    for(int axis = 0; axis < 2; axis++) {
      final int start = seed.perimeter[axis];
      final int side = seed.perimeter[axis + 1];
      int a = start;
      int b = side;
      DecodedFace face = seed;
      final List<Integer> loop = new ArrayList<>();
      do {
        loop.add(a);
        final int[] p = face.perimeter;
        int i = 0;
        while(i < 4 && p[i] != a) {
          i++;
        }
        if(i == 4 || loop.size() > faces.size() / 6) {
          break;
        }
        final int nextA = p[(i + 1) % 4] == b ? p[(i + 3) % 4] : p[(i + 1) % 4];
        b = p[(i + 2) % 4];
        a = nextA;
        final List<DecodedFace> adj = edges.get(EdgeKey.of(a, b));
        face = adj.get(0) == face ? adj.get(1) : adj.get(0);
      } while(face != seed);
      final int cols = loop.size();
      if(face != seed || a != start || b != side || cols < 6 || faces.size() % cols != 0) {
        continue;
      }
      final int rows = faces.size() / cols;
      if(rows < 6 || rows > cols) {
        continue;
      }
      final ShellGrid grid = new ShellGrid(true, rows, cols, RING_SUBDIVISIONS, HEIGHT_SUBDIVISIONS);
      grid.torus = true;
      grid.gridPosIds[0] = loop.stream().mapToInt(Integer::intValue).toArray();
      final Set<Integer> used = new HashSet<>();
      final Set<Integer> vertices = new HashSet<>();
      for(int r = 0; r < rows; r++) {
        final int[] row = grid.gridPosIds[r];
        final int[] next = grid.gridPosIds[r + 1];
        final Vector3f[] loopPoints = Arrays.stream(row).mapToObj(positions::get).toArray(Vector3f[]::new);
        if(tryFitCircle(loopPoints, true) == null && fitEllipse(loopPoints) == null) {
          return null;
        }
        int expected = -1;
        for(int c = 0; c < cols; c++) {
          final int d = (c + 1) % cols;
          final List<DecodedFace> adj = edges.get(EdgeKey.of(row[c], row[d]));
          if(adj == null || !vertices.add(row[c])) {
            return null;
          }
          final DecodedFace previous = r > 0 ? grid.quads[r - 1][c] : null;
          final int anchor = c == 0 ? side : expected;
          final DecodedFace f = previous != null ? (adj.get(0) == previous ? adj.get(1) : adj.get(0))
            : (Arrays.stream(adj.get(0).perimeter).anyMatch(id -> id == anchor) ? adj.get(0) : adj.get(1));
          if(!used.add(f.id) || !mapQuadToGridSlot(f, row[c], row[d], grid, r, c)) {
            return null;
          }
          next[c] = f.corners[grid.blCorner[r][c]].posId;
          if(c > 0 && next[c] != expected) {
            return null;
          }
          expected = f.corners[grid.brCorner[r][c]].posId;
        }
        if(expected != next[0]) {
          return null;
        }
      }
      return Arrays.equals(grid.gridPosIds[0], grid.gridPosIds[rows]) ? grid : null;
    }
    return null;
  }

  private static boolean mapQuadToGridSlot(final DecodedFace chosen, final int a, final int b, final ShellGrid grid, final int r, final int c) {
    int edgeIdx = -1;
    boolean reversed = false;
    for(int i = 0; i < 4; i++) {
      final int p0 = chosen.perimeter[i];
      final int p1 = chosen.perimeter[(i + 1) % 4];
      if(p0 == a && p1 == b) {
        edgeIdx = i;
        reversed = false;
        break;
      }
      if(p0 == b && p1 == a) {
        edgeIdx = i;
        reversed = true;
        break;
      }
    }
    if(edgeIdx < 0) {
      return false;
    }

    final int[] perimToCorner = { 0, 1, 3, 2 };
    final int tl;
    final int tr;
    final int br;
    final int bl;
    if(!reversed) {
      tl = perimToCorner[edgeIdx];
      tr = perimToCorner[(edgeIdx + 1) % 4];
      br = perimToCorner[(edgeIdx + 2) % 4];
      bl = perimToCorner[(edgeIdx + 3) % 4];
    } else {
      tr = perimToCorner[edgeIdx];
      tl = perimToCorner[(edgeIdx + 1) % 4];
      bl = perimToCorner[(edgeIdx + 2) % 4];
      br = perimToCorner[(edgeIdx + 3) % 4];
    }

    grid.quads[r][c] = chosen;
    grid.tlCorner[r][c] = tl;
    grid.trCorner[r][c] = tr;
    grid.blCorner[r][c] = bl;
    grid.brCorner[r][c] = br;
    grid.reversedWinding[r][c] = reversed;
    return true;
  }

  private static boolean isEdgeConstrainedByOtherFace(
    final int aPosId,
    final int bPosId,
    final Set<Integer> componentIds,
    final List<DecodedFace> allFaces,
    final Map<EdgeKey, List<DecodedFace>> globalEdgeToFaces,
    final List<Vector3f> uniquePositions
  ) {
    final List<DecodedFace> adj = globalEdgeToFaces.get(EdgeKey.of(aPosId, bPosId));
    if(adj != null) {
      for(final DecodedFace f : adj) {
        if(!componentIds.contains(f.id)) {
          return true;
        }
      }
    }

    final Vector3f a = uniquePositions.get(aPosId);
    final Vector3f b = uniquePositions.get(bPosId);
    final double abx = (double)b.x - a.x;
    final double aby = (double)b.y - a.y;
    final double abz = (double)b.z - a.z;
    final double lenSq = abx * abx + aby * aby + abz * abz;
    final double len = Math.sqrt(lenSq);
    if(len < 1e-6) {
      return true;
    }

    final double eps = Math.max(1e-3, 1e-4 * len);
    final double epsT = eps / len;
    final double minX = Math.min(a.x, b.x) - eps;
    final double maxX = Math.max(a.x, b.x) + eps;
    final double minY = Math.min(a.y, b.y) - eps;
    final double maxY = Math.max(a.y, b.y) + eps;
    final double minZ = Math.min(a.z, b.z) - eps;
    final double maxZ = Math.max(a.z, b.z) + eps;

    for(final DecodedFace other : allFaces) {
      if(componentIds.contains(other.id)) {
        continue;
      }
      final int n = other.perimeter.length;
      boolean boxOverlap = false;
      for(int i = 0; i < n; i++) {
        final Vector3f p = uniquePositions.get(other.perimeter[i]);
        if(p.x >= minX && p.x <= maxX && p.y >= minY && p.y <= maxY && p.z >= minZ && p.z <= maxZ) {
          boxOverlap = true;
          break;
        }
      }
      if(!boxOverlap) {
        // Also check edge AABB overlap in case segment spans across [a, b]
        double oMinX = Double.POSITIVE_INFINITY, oMaxX = Double.NEGATIVE_INFINITY;
        double oMinY = Double.POSITIVE_INFINITY, oMaxY = Double.NEGATIVE_INFINITY;
        double oMinZ = Double.POSITIVE_INFINITY, oMaxZ = Double.NEGATIVE_INFINITY;
        for(int i = 0; i < n; i++) {
          final Vector3f p = uniquePositions.get(other.perimeter[i]);
          if(p.x < oMinX) oMinX = p.x;
          if(p.x > oMaxX) oMaxX = p.x;
          if(p.y < oMinY) oMinY = p.y;
          if(p.y > oMaxY) oMaxY = p.y;
          if(p.z < oMinZ) oMinZ = p.z;
          if(p.z > oMaxZ) oMaxZ = p.z;
        }
        if(oMaxX < minX || oMinX > maxX || oMaxY < minY || oMinY > maxY || oMaxZ < minZ || oMinZ > maxZ) {
          continue;
        }
      }

      // 1. Any vertex of other lying on segment AB
      for(int i = 0; i < n; i++) {
        final int pId = other.perimeter[i];
        if(pId == aPosId || pId == bPosId) {
          continue;
        }
        final Vector3f p = uniquePositions.get(pId);
        final double t = (((double)p.x - a.x) * abx + ((double)p.y - a.y) * aby + ((double)p.z - a.z) * abz) / lenSq;
        if(t >= -epsT && t <= 1.0 + epsT) {
          final double tc = Math.max(0.0, Math.min(1.0, t));
          final double dx = p.x - (a.x + tc * abx);
          final double dy = p.y - (a.y + tc * aby);
          final double dz = p.z - (a.z + tc * abz);
          if(dx * dx + dy * dy + dz * dz <= eps * eps) {
            return true;
          }
        }
      }

      // 2. Any edge PQ of other collinearly overlapping segment AB
      for(int i = 0; i < n; i++) {
        final Vector3f p = uniquePositions.get(other.perimeter[i]);
        final Vector3f q = uniquePositions.get(other.perimeter[(i + 1) % n]);
        final double tP = (((double)p.x - a.x) * abx + ((double)p.y - a.y) * aby + ((double)p.z - a.z) * abz) / lenSq;
        final double tQ = (((double)q.x - a.x) * abx + ((double)q.y - a.y) * aby + ((double)q.z - a.z) * abz) / lenSq;
        final double lo = Math.max(0.0, Math.min(tP, tQ));
        final double hi = Math.min(1.0, Math.max(tP, tQ));
        if(hi - lo <= 1e-4) {
          continue;
        }
        final double denom = tQ - tP;
        if(Math.abs(denom) < 1e-9) {
          continue;
        }
        final double sLo = Math.max(0.0, Math.min(1.0, (lo - tP) / denom));
        final double sHi = Math.max(0.0, Math.min(1.0, (hi - tP) / denom));
        if(distSqPointToPoint(
            p.x + sLo * (q.x - p.x), p.y + sLo * (q.y - p.y), p.z + sLo * (q.z - p.z),
            a.x + lo * abx, a.y + lo * aby, a.z + lo * abz
          ) <= eps * eps
          && distSqPointToPoint(
            p.x + sHi * (q.x - p.x), p.y + sHi * (q.y - p.y), p.z + sHi * (q.z - p.z),
            a.x + hi * abx, a.y + hi * aby, a.z + hi * abz
          ) <= eps * eps) {
          return true;
        }
      }
    }
    return false;
  }

  private static double distSqPointToPoint(final double ax, final double ay, final double az, final double bx, final double by, final double bz) {
    final double dx = ax - bx;
    final double dy = ay - by;
    final double dz = az - bz;
    return dx * dx + dy * dy + dz * dz;
  }

  private static boolean allBoundaryConstrained(final ShellGrid grid) {
    for(final boolean c : grid.constrainedTop) {
      if(!c) return false;
    }
    for(final boolean c : grid.constrainedBottom) {
      if(!c) return false;
    }
    return true;
  }

  private static boolean isStripFullyConstrained(final ShellGrid grid) {
    if(grid.vSub == 1) {
      return allBoundaryConstrained(grid);
    }
    if(grid.uSub == 1) {
      for(final boolean c : grid.constrainedLeft) {
        if(!c) return false;
      }
      for(final boolean c : grid.constrainedRight) {
        if(!c) return false;
      }
      return true;
    }
    return false;
  }

  private static boolean isFlatCoplanarStraight(final List<DecodedFace> component, final List<Vector3f> uniquePositions) {
    final List<Vector3f> pts = new ArrayList<>();
    final Set<Integer> seen = new HashSet<>();
    for(final DecodedFace f : component) {
      for(final int pId : f.perimeter) {
        if(seen.add(pId)) {
          pts.add(uniquePositions.get(pId));
        }
      }
    }
    return isCoplanar(pts);
  }

  private static boolean isFlatCoplanarStraightGrid(final ShellGrid grid, final List<Vector3f> uniquePositions) {
    final List<Vector3f> pts = new ArrayList<>();
    for(int r = 0; r <= grid.rowCount; r++) {
      for(int c = 0; c <= grid.colCount; c++) {
        pts.add(uniquePositions.get(grid.gridPosIds[r][c]));
      }
    }
    if(!isCoplanar(pts)) {
      return false;
    }
    // Keep a planar patch flat if:
    // - both rows and columns are straight (or it is a straight 1xN / Nx1 strip), or
    // - one axis consists of straight parallel lines (e.g. a planar trapezoid/banner).
    // Planar curved rows/columns with non-parallel straight radial spokes (e.g. a flat arc/fan) are rounded.
    boolean allRowsStraight = grid.colCount >= 2;
    for(int r = 0; r <= grid.rowCount && allRowsStraight; r++) {
      for(int c = 1; c < grid.colCount; c++) {
        if(!isCollinear(
          uniquePositions.get(grid.gridPosIds[r][c - 1]),
          uniquePositions.get(grid.gridPosIds[r][c]),
          uniquePositions.get(grid.gridPosIds[r][c + 1])
        )) {
          allRowsStraight = false;
          break;
        }
      }
    }
    boolean allColsStraight = grid.rowCount >= 2;
    for(int c = 0; c <= grid.colCount && allColsStraight; c++) {
      for(int r = 1; r < grid.rowCount; r++) {
        if(!isCollinear(
          uniquePositions.get(grid.gridPosIds[r - 1][c]),
          uniquePositions.get(grid.gridPosIds[r][c]),
          uniquePositions.get(grid.gridPosIds[r + 1][c])
        )) {
          allColsStraight = false;
          break;
        }
      }
    }
    if(allRowsStraight && allColsStraight) {
      return true;
    }
    if(allRowsStraight && (grid.rowCount < 2 || areLinesParallel(grid, uniquePositions, true))) {
      return true;
    }
    if(allColsStraight && (grid.colCount < 2 || areLinesParallel(grid, uniquePositions, false))) {
      return true;
    }
    return false;
  }

  private static boolean areLinesParallel(final ShellGrid grid, final List<Vector3f> uniquePositions, final boolean alongRows) {
    final int lineCount = alongRows ? grid.rowCount + 1 : grid.colCount + 1;
    final int lastStep = alongRows ? grid.colCount : grid.rowCount;
    double refX = 0.0, refY = 0.0, refZ = 0.0;
    boolean hasRef = false;
    final double parallelCos = Math.cos(Math.toRadians(2.0));
    for(int i = 0; i < lineCount; i++) {
      final Vector3f a = uniquePositions.get(alongRows ? grid.gridPosIds[i][0] : grid.gridPosIds[0][i]);
      final Vector3f b = uniquePositions.get(alongRows ? grid.gridPosIds[i][lastStep] : grid.gridPosIds[lastStep][i]);
      final double dx = b.x - a.x, dy = b.y - a.y, dz = b.z - a.z;
      final double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
      if(len < 1e-6) {
        continue;
      }
      final double nx = dx / len, ny = dy / len, nz = dz / len;
      if(!hasRef) {
        refX = nx; refY = ny; refZ = nz;
        hasRef = true;
      } else if(Math.abs(refX * nx + refY * ny + refZ * nz) < parallelCos) {
        return false;
      }
    }
    return hasRef;
  }

  private static boolean isCoplanar(final List<Vector3f> pts) {
    if(pts.size() <= 3) {
      return true;
    }
    final Vector3f p0 = pts.get(0);
    double nx = 0.0, ny = 0.0, nz = 0.0;
    double scale = 0.0;
    for(int i = 1; i < pts.size(); i++) {
      final double d = dist(p0, pts.get(i));
      if(d > scale) {
        scale = d;
      }
    }
    if(scale < 1e-6) {
      return true;
    }
    for(int i = 1; i < pts.size() - 1; i++) {
      final Vector3f a = pts.get(i);
      final Vector3f b = pts.get(i + 1);
      final double ax = a.x - p0.x, ay = a.y - p0.y, az = a.z - p0.z;
      final double bx = b.x - p0.x, by = b.y - p0.y, bz = b.z - p0.z;
      final double cx = ay * bz - az * by;
      final double cy = az * bx - ax * bz;
      final double cz = ax * by - ay * bx;
      final double len = Math.sqrt(cx * cx + cy * cy + cz * cz);
      if(len > Math.sqrt(nx * nx + ny * ny + nz * nz)) {
        nx = cx; ny = cy; nz = cz;
      }
    }
    final double nLen = Math.sqrt(nx * nx + ny * ny + nz * nz);
    if(nLen < 1e-6) {
      return true;
    }
    nx /= nLen; ny /= nLen; nz /= nLen;
    final double tol = Math.max(1e-3, 1e-3 * scale);
    for(final Vector3f p : pts) {
      final double d = Math.abs((p.x - p0.x) * nx + (p.y - p0.y) * ny + (p.z - p0.z) * nz);
      if(d > tol) {
        return false;
      }
    }
    return true;
  }

  private static boolean isCollinear(final Vector3f a, final Vector3f b, final Vector3f c) {
    final double abx = b.x - a.x, aby = b.y - a.y, abz = b.z - a.z;
    final double bcx = c.x - b.x, bcy = c.y - b.y, bcz = c.z - b.z;
    final double lab = Math.sqrt(abx * abx + aby * aby + abz * abz);
    final double lbc = Math.sqrt(bcx * bcx + bcy * bcy + bcz * bcz);
    if(lab < 1e-6 || lbc < 1e-6) {
      return true;
    }
    final double cos = (abx * bcx + aby * bcy + abz * bcz) / (lab * lbc);
    return cos > Math.cos(Math.toRadians(0.5));
  }

  private static boolean isSharpCorner(final Vector3f prev, final Vector3f curr, final Vector3f next) {
    final double d1x = (double)curr.x - prev.x;
    final double d1y = (double)curr.y - prev.y;
    final double d1z = (double)curr.z - prev.z;
    final double d2x = (double)next.x - curr.x;
    final double d2y = (double)next.y - curr.y;
    final double d2z = (double)next.z - curr.z;
    final double l1 = Math.sqrt(d1x * d1x + d1y * d1y + d1z * d1z);
    final double l2 = Math.sqrt(d2x * d2x + d2y * d2y + d2z * d2z);
    if(l1 < 1e-6 || l2 < 1e-6) {
      return true;
    }
    final double cos = Math.max(-1.0, Math.min(1.0, (d1x * d2x + d1y * d2y + d1z * d2z) / (l1 * l2)));
    return cos < SHARP_CORNER_COS;
  }

  /** Subdivides a closed ring respecting constrained straight edges and sharp >60 degree corners. */
  static Vector3f[] subdivideClosedRing(final Vector3f[] points, final int subdivisions, @Nullable final boolean[] edgeConstrained) {
    final int n = points.length;
    if(subdivisions <= 1) {
      final Vector3f[] out = new Vector3f[n];
      for(int i = 0; i < n; i++) {
        out[i] = new Vector3f(points[i]);
      }
      return out;
    }

    boolean anyConstrained = false;
    if(edgeConstrained != null) {
      for(final boolean c : edgeConstrained) {
        if(c) {
          anyConstrained = true;
          break;
        }
      }
    }
    int firstBreak = -1;
    final boolean[] sharp = new boolean[n];
    for(int i = 0; i < n; i++) {
      final Vector3f prev = points[(i - 1 + n) % n];
      final Vector3f curr = points[i];
      final Vector3f next = points[(i + 1) % n];
      if(isSharpCorner(prev, curr, next)) {
        sharp[i] = true;
        if(firstBreak < 0) {
          firstBreak = i;
        }
      }
    }

    if(!anyConstrained && firstBreak < 0) {
      return subdivideCurve(points, subdivisions, true);
    }

    final Vector3f[] out = new Vector3f[n * subdivisions];
    // Mark constrained edges linearly and split remaining spans into open curves between breaks/sharp corners
    final boolean[] isBreak = new boolean[n];
    for(int i = 0; i < n; i++) {
      final boolean prevC = edgeConstrained != null && edgeConstrained[(i - 1 + n) % n];
      final boolean nextC = edgeConstrained != null && edgeConstrained[i];
      isBreak[i] = sharp[i] || prevC || nextC;
    }

    // Fill constrained edges linearly first
    for(int i = 0; i < n; i++) {
      if(edgeConstrained != null && edgeConstrained[i]) {
        final Vector3f p1 = points[i];
        final Vector3f p2 = points[(i + 1) % n];
        out[i * subdivisions] = new Vector3f(p1);
        for(int s = 1; s < subdivisions; s++) {
          out[i * subdivisions + s] = lerpVec(p1, p2, (double)s / subdivisions);
        }
      }
    }

    // Find start break index for unconstrained open runs
    int anchor = -1;
    for(int i = 0; i < n; i++) {
      if(isBreak[i]) {
        anchor = i;
        break;
      }
    }
    if(anchor < 0) {
      return subdivideCurve(points, subdivisions, true);
    }

    int offset = 0;
    while(offset < n) {
      final int segStart = (anchor + offset) % n;
      if(edgeConstrained != null && edgeConstrained[segStart]) {
        offset++;
        continue;
      }
      int runLen = 1;
      while(offset + runLen < n) {
        final int idx = (anchor + offset + runLen) % n;
        if(isBreak[idx]) {
          break;
        }
        runLen++;
      }
      final Vector3f[] run = new Vector3f[runLen + 1];
      for(int k = 0; k <= runLen; k++) {
        run[k] = points[(segStart + k) % n];
      }
      final Vector3f[] sub = evalOpenCatmullRomRun(run, subdivisions);
      for(int k = 0; k < runLen; k++) {
        final int dstBase = ((segStart + k) % n) * subdivisions;
        for(int s = 0; s < subdivisions; s++) {
          out[dstBase + s] = sub[k * subdivisions + s];
        }
      }
      offset += runLen;
    }
    return out;
  }

  /**
   * Subdivides an open polyline using open-ended centripetal Catmull-Rom. Breaks the curve at any
   * vertex turning more than {@value #SHARP_CORNER_DEGREES} degrees or adjacent to a constrained edge.
   * Constrained edges stay strictly linear. Original points stay bit-exact.
   */
  static Vector3f[] subdivideOpenCurveWithCorners(final Vector3f[] points, final int subdivisions, @Nullable final boolean[] edgeConstrained) {
    final int n = points.length;
    if(subdivisions <= 1 || n <= 1) {
      final Vector3f[] out = new Vector3f[n];
      for(int i = 0; i < n; i++) {
        out[i] = new Vector3f(points[i]);
      }
      return out;
    }

    final int spans = n - 1;
    final Vector3f[] out = new Vector3f[spans * subdivisions + 1];

    final boolean[] isBreak = new boolean[n];
    isBreak[0] = true;
    isBreak[n - 1] = true;
    for(int i = 1; i < n - 1; i++) {
      final boolean prevC = edgeConstrained != null && edgeConstrained[i - 1];
      final boolean nextC = edgeConstrained != null && edgeConstrained[i];
      if(prevC || nextC || isSharpCorner(points[i - 1], points[i], points[i + 1])) {
        isBreak[i] = true;
      }
    }

    int start = 0;
    while(start < spans) {
      if(edgeConstrained != null && edgeConstrained[start]) {
        final Vector3f p1 = points[start];
        final Vector3f p2 = points[start + 1];
        out[start * subdivisions] = new Vector3f(p1);
        for(int s = 1; s < subdivisions; s++) {
          out[start * subdivisions + s] = lerpVec(p1, p2, (double)s / subdivisions);
        }
        start++;
        continue;
      }

      int end = start + 1;
      while(end < spans && !isBreak[end]) {
        end++;
      }

      final int runCount = end - start + 1;
      final Vector3f[] run = new Vector3f[runCount];
      System.arraycopy(points, start, run, 0, runCount);
      final Vector3f[] sub = subdivideCurve(run, subdivisions, false);
      System.arraycopy(sub, 0, out, start * subdivisions, (runCount - 1) * subdivisions);
      start = end;
    }
    out[out.length - 1] = new Vector3f(points[n - 1]);
    return out;
  }

  private static Vector3f[] evalOpenCatmullRomRun(final Vector3f[] run, final int subdivisions) {
    final int n = run.length;
    final int spans = n - 1;
    final Vector3f[] out = new Vector3f[spans * subdivisions + 1];
    for(int i = 0; i < spans; i++) {
      final Vector3f p1 = run[i];
      final Vector3f p2 = run[i + 1];
      out[i * subdivisions] = new Vector3f(p1);
      if(subdivisions > 1) {
        if(n == 2) {
          for(int s = 1; s < subdivisions; s++) {
            out[i * subdivisions + s] = lerpVec(p1, p2, (double)s / subdivisions);
          }
        } else {
          final Vector3f p0 = i > 0 ? run[i - 1] : new Vector3f(p1).mul(2.0f).sub(p2);
          final Vector3f p3 = i + 2 < n ? run[i + 2] : new Vector3f(p2).mul(2.0f).sub(p1);
          for(int s = 1; s < subdivisions; s++) {
            out[i * subdivisions + s] = evalCentripetalCatmullRom(p0, p1, p2, p3, (double)s / subdivisions);
          }
        }
      }
    }
    out[out.length - 1] = new Vector3f(run[n - 1]);
    return out;
  }

  /** Fit the first harmonic of uniformly spaced ellipse samples. Retain small authored offsets. */
  private record Ellipse(Vector3f centre, Vector3f cosine, Vector3f sine, double step) {
    Vector3f position(final double sample) {
      final double angle = sample * this.step;
      return new Vector3f(this.centre).fma((float)Math.cos(angle), this.cosine).fma((float)Math.sin(angle), this.sine);
    }

    Vector3f interpolate(final Vector3f[] points, final int i, final float t) {
      final int j = (i + 1) % points.length;
      return this.position(i + t)
        .fma(1 - t, new Vector3f(points[i]).sub(this.position(i)))
        .fma(t, new Vector3f(points[j]).sub(this.position(j)));
    }
  }

  @Nullable
  private static Ellipse fitEllipse(final Vector3f[] points) {
    final int n = points.length;
    if(n < 8) {
      return null;
    }
    final double step = 2 * Math.PI / n;
    final Vector3f centre = new Vector3f(), cosine = new Vector3f(), sine = new Vector3f();
    for(int i = 0; i < n; i++) {
      centre.add(points[i]);
      cosine.fma((float)Math.cos(step * i), points[i]);
      sine.fma((float)Math.sin(step * i), points[i]);
    }
    centre.div(n);
    cosine.mul(2.0f / n);
    sine.mul(2.0f / n);
    final float major = Math.max(cosine.length(), sine.length());
    final float width = new Vector3f(cosine).cross(sine).length() / major;
    if(!(width > 0.1f * major)) {
      return null;
    }
    final Ellipse ellipse = new Ellipse(centre, cosine, sine, step);
    for(int i = 0; i < n; i++) {
      if(ellipse.position(i).distance(points[i]) > CIRCLE_FIT_TOLERANCE * width) {
        return null;
      }
    }
    return ellipse;
  }

  /** Subdivides a closed ring (or open column curve) into {@code subdivisions} segments per span. */
  static Vector3f[] subdivideCurve(final Vector3f[] points, final int subdivisions, final boolean closed) {
    final int n = points.length;
    final int spans = closed ? n : n - 1;
    final int outLen = closed ? n * subdivisions : spans * subdivisions + 1;
    final Vector3f[] out = new Vector3f[outLen];

    final CircleFit circle = (closed || n >= 4) ? tryFitCircle(points, closed) : null;
    final Ellipse ellipse = closed && circle == null ? fitEllipse(points) : null;

    for(int i = 0; i < spans; i++) {
      final Vector3f p1 = points[i];
      final Vector3f p2 = points[closed ? (i + 1) % n : i + 1];
      out[i * subdivisions] = new Vector3f(p1); // Original point stays EXACTLY where it is

      if(subdivisions > 1) {
        final Vector3f p0;
        final Vector3f p3;
        if(closed) {
          p0 = points[(i - 1 + n) % n];
          p3 = points[(i + 2) % n];
        } else {
          p0 = i > 0 ? points[i - 1] : new Vector3f(p1).mul(2.0f).sub(p2);
          p3 = i + 2 < n ? points[i + 2] : new Vector3f(p2).mul(2.0f).sub(p1);
        }

        for(int s = 1; s < subdivisions; s++) {
          final double t = (double)s / subdivisions;
          if(circle != null) {
            out[i * subdivisions + s] = circle.eval(points, i, t, closed);
          } else if(ellipse != null) {
            out[i * subdivisions + s] = ellipse.interpolate(points, i, (float)t);
          } else {
            out[i * subdivisions + s] = evalCentripetalCatmullRom(p0, p1, p2, p3, t);
          }
        }
      }
    }
    if(!closed) {
      out[outLen - 1] = new Vector3f(points[n - 1]); // Original end point stays EXACTLY where it is
    }
    return out;
  }

  /**
   * Fits a circle to {@code points} in their best-fit plane (Kåsa least squares). Returns {@code null}
   * if any point deviates radially or out-of-plane by more than {@value #CIRCLE_FIT_TOLERANCE} * R,
   * or if angles are not strictly monotonic.
   */
  @Nullable
  private static CircleFit tryFitCircle(final Vector3f[] points, final boolean closed) {
    final int n = points.length;
    if(n < (closed ? MIN_RING_VERTICES : 4)) {
      return null;
    }

    double cx0 = 0.0;
    double cy0 = 0.0;
    double cz0 = 0.0;
    for(final Vector3f p : points) {
      cx0 += p.x;
      cy0 += p.y;
      cz0 += p.z;
    }
    cx0 /= n;
    cy0 /= n;
    cz0 /= n;

    // Plane normal via Newell's method
    double nx = 0.0;
    double ny = 0.0;
    double nz = 0.0;
    for(int i = 0; i < n; i++) {
      final Vector3f a = points[i];
      final Vector3f b = points[(i + 1) % n];
      final double ax = a.x - cx0;
      final double ay = a.y - cy0;
      final double az = a.z - cz0;
      final double bx = b.x - cx0;
      final double by = b.y - cy0;
      final double bz = b.z - cz0;
      nx += (ay - by) * (az + bz);
      ny += (az - bz) * (ax + bx);
      nz += (ax - bx) * (ay + by);
    }
    final double nLen = Math.sqrt(nx * nx + ny * ny + nz * nz);
    if(nLen < 1e-6) {
      return null;
    }
    nx /= nLen;
    ny /= nLen;
    nz /= nLen;

    // Orthonormal basis (e1, e2) in plane
    double e1x = Math.abs(nx) < 0.9 ? 1.0 : 0.0;
    double e1y = Math.abs(nx) < 0.9 ? 0.0 : 1.0;
    double e1z = 0.0;
    final double dot = e1x * nx + e1y * ny + e1z * nz;
    e1x -= dot * nx;
    e1y -= dot * ny;
    e1z -= dot * nz;
    final double e1Len = Math.sqrt(e1x * e1x + e1y * e1y + e1z * e1z);
    if(e1Len < 1e-6) {
      return null;
    }
    e1x /= e1Len;
    e1y /= e1Len;
    e1z /= e1Len;
    final double e2x = ny * e1z - nz * e1y;
    final double e2y = nz * e1x - nx * e1z;
    final double e2z = nx * e1y - ny * e1x;

    final double[] xs = new double[n];
    final double[] ys = new double[n];
    final double[] zs = new double[n];
    double xMean = 0.0;
    double yMean = 0.0;
    double r2Mean = 0.0;
    for(int i = 0; i < n; i++) {
      final double px = points[i].x - cx0;
      final double py = points[i].y - cy0;
      final double pz = points[i].z - cz0;
      xs[i] = px * e1x + py * e1y + pz * e1z;
      ys[i] = px * e2x + py * e2y + pz * e2z;
      zs[i] = px * nx + py * ny + pz * nz;
      xMean += xs[i];
      yMean += ys[i];
      r2Mean += xs[i] * xs[i] + ys[i] * ys[i];
    }
    xMean /= n;
    yMean /= n;
    r2Mean /= n;

    double sxx = 0.0;
    double syy = 0.0;
    double sxy = 0.0;
    double sxz = 0.0;
    double syz = 0.0;
    for(int i = 0; i < n; i++) {
      final double dx = xs[i] - xMean;
      final double dy = ys[i] - yMean;
      final double dz = (xs[i] * xs[i] + ys[i] * ys[i]) - r2Mean;
      sxx += dx * dx;
      syy += dy * dy;
      sxy += dx * dy;
      sxz += 0.5 * dx * dz;
      syz += 0.5 * dy * dz;
    }
    final double det = sxx * syy - sxy * sxy;
    if(Math.abs(det) < 1e-6) {
      return null;
    }
    final double cx = xMean + (syy * sxz - sxy * syz) / det;
    final double cy = yMean + (sxx * syz - sxy * sxz) / det;

    final double[] radii = new double[n];
    final double[] angles = new double[n];
    double rAvg = 0.0;
    for(int i = 0; i < n; i++) {
      final double dx = xs[i] - cx;
      final double dy = ys[i] - cy;
      radii[i] = Math.hypot(dx, dy);
      angles[i] = Math.atan2(dy, dx);
      rAvg += radii[i];
    }
    rAvg /= n;
    if(rAvg < 1e-4) {
      return null;
    }

    final double tol = CIRCLE_FIT_TOLERANCE * rAvg;
    for(int i = 0; i < n; i++) {
      if(Math.abs(radii[i] - rAvg) > tol || Math.abs(zs[i]) > tol) {
        return null;
      }
    }

    final int spans = closed ? n : n - 1;
    final double[] dThetas = new double[spans];
    int sign = 0;
    double totalAngle = 0.0;
    for(int i = 0; i < spans; i++) {
      final int next = closed ? (i + 1) % n : i + 1;
      double d = angles[next] - angles[i];
      while(d > Math.PI) {
        d -= 2.0 * Math.PI;
      }
      while(d <= -Math.PI) {
        d += 2.0 * Math.PI;
      }
      if(Math.abs(d) < 1e-4 || Math.abs(d) > Math.PI - 1e-3) {
        return null;
      }
      final int s = d > 0.0 ? 1 : -1;
      if(sign == 0) {
        sign = s;
      } else if(sign != s) {
        return null;
      }
      dThetas[i] = d;
      totalAngle += d;
    }
    if(closed && Math.abs(totalAngle - sign * 2.0 * Math.PI) > 0.05) {
      return null;
    }
    if(!closed && Math.abs(totalAngle) > 2.0 * Math.PI) {
      return null;
    }

    return new CircleFit(
      new Vector3f((float)cx0, (float)cy0, (float)cz0),
      new Vector3f((float)e1x, (float)e1y, (float)e1z),
      new Vector3f((float)e2x, (float)e2y, (float)e2z),
      new Vector3f((float)nx, (float)ny, (float)nz),
      cx, cy, angles, dThetas, radii, zs
    );
  }

  private static Vector3f evalCentripetalCatmullRom(
    final Vector3f p0,
    final Vector3f p1,
    final Vector3f p2,
    final Vector3f p3,
    final double t
  ) {
    final double d01 = Math.sqrt(Math.max(dist(p0, p1), 0.0));
    final double d12 = Math.sqrt(Math.max(dist(p1, p2), 0.0));
    final double d23 = Math.sqrt(Math.max(dist(p2, p3), 0.0));
    if(d12 < 1e-6) {
      return lerpVec(p1, p2, t);
    }

    final double t0 = 0.0;
    final double t1 = d01 < 1e-6 ? d12 : d01;
    final double t2 = t1 + d12;
    final double t3 = t2 + (d23 < 1e-6 ? d12 : d23);
    final double u = t1 + t * (t2 - t1);

    final double a1x = ((t1 - u) * p0.x + (u - t0) * p1.x) / (t1 - t0);
    final double a1y = ((t1 - u) * p0.y + (u - t0) * p1.y) / (t1 - t0);
    final double a1z = ((t1 - u) * p0.z + (u - t0) * p1.z) / (t1 - t0);

    final double a2x = ((t2 - u) * p1.x + (u - t1) * p2.x) / (t2 - t1);
    final double a2y = ((t2 - u) * p1.y + (u - t1) * p2.y) / (t2 - t1);
    final double a2z = ((t2 - u) * p1.z + (u - t1) * p2.z) / (t2 - t1);

    final double a3x = ((t3 - u) * p2.x + (u - t2) * p3.x) / (t3 - t2);
    final double a3y = ((t3 - u) * p2.y + (u - t2) * p3.y) / (t3 - t2);
    final double a3z = ((t3 - u) * p2.z + (u - t2) * p3.z) / (t3 - t2);

    final double b1x = ((t2 - u) * a1x + (u - t0) * a2x) / (t2 - t0);
    final double b1y = ((t2 - u) * a1y + (u - t0) * a2y) / (t2 - t0);
    final double b1z = ((t2 - u) * a1z + (u - t0) * a2z) / (t2 - t0);

    final double b2x = ((t3 - u) * a2x + (u - t1) * a3x) / (t3 - t1);
    final double b2y = ((t3 - u) * a2y + (u - t1) * a3y) / (t3 - t1);
    final double b2z = ((t3 - u) * a2z + (u - t1) * a3z) / (t3 - t1);

    final double cx = ((t2 - u) * b1x + (u - t1) * b2x) / (t2 - t1);
    final double cy = ((t2 - u) * b1y + (u - t1) * b2y) / (t2 - t1);
    final double cz = ((t2 - u) * b1z + (u - t1) * b2z) / (t2 - t1);
    return new Vector3f((float)cx, (float)cy, (float)cz);
  }

  private static double dist(final Vector3f a, final Vector3f b) {
    final double dx = b.x - a.x;
    final double dy = b.y - a.y;
    final double dz = b.z - a.z;
    return Math.sqrt(dx * dx + dy * dy + dz * dz);
  }

  private static Vector3f lerpVec(final Vector3f a, final Vector3f b, final double t) {
    return new Vector3f(
      (float)(a.x + (b.x - a.x) * t),
      (float)(a.y + (b.y - a.y) * t),
      (float)(a.z + (b.z - a.z) * t)
    );
  }

  private static TmdObjLoaderMesh targetMesh(final TmdObjLoaderMeshes meshes, final DecodedFace f) {
    if(f.translucent && f.textured) {
      for(final TmdObjLoaderMesh m : meshes.translucent) {
        if(m.translucency == f.translucency) {
          return m;
        }
      }
    } else if(f.translucent) {
      return meshes.untexturedTranslucent;
    }
    return meshes.opaque;
  }

  private static void emitTriIndices(final TmdObjLoaderMesh mesh) {
    final int adj = mesh.vertexIndex + 3;
    mesh.indices[mesh.indexOffset++] = mesh.vertexIndex + 2;
    mesh.indices[mesh.indexOffset++] = adj;
    mesh.indices[mesh.indexOffset++] = mesh.vertexIndex + 1;
    mesh.indices[mesh.indexOffset++] = adj;
    mesh.indices[mesh.indexOffset++] = mesh.vertexIndex;
    mesh.indices[mesh.indexOffset++] = adj;
  }

  private static void emitQuadIndices(final TmdObjLoaderMesh mesh) {
    final int adj1 = mesh.vertexIndex + 3;
    final int adj2 = mesh.vertexIndex;
    mesh.indices[mesh.indexOffset++] = mesh.vertexIndex + 2;
    mesh.indices[mesh.indexOffset++] = adj1;
    mesh.indices[mesh.indexOffset++] = mesh.vertexIndex + 1;
    mesh.indices[mesh.indexOffset++] = adj1;
    mesh.indices[mesh.indexOffset++] = mesh.vertexIndex;
    mesh.indices[mesh.indexOffset++] = adj1;
    mesh.indices[mesh.indexOffset++] = mesh.vertexIndex + 1;
    mesh.indices[mesh.indexOffset++] = adj2;
    mesh.indices[mesh.indexOffset++] = mesh.vertexIndex + 2;
    mesh.indices[mesh.indexOffset++] = adj2;
    mesh.indices[mesh.indexOffset++] = mesh.vertexIndex + 3;
    mesh.indices[mesh.indexOffset++] = adj2;
  }

  private static void emitBilerpVertex(
    final TmdObjLoaderMesh mesh,
    final DecodedFace f,
    final Vector3f pos,
    final float s,
    final float t,
    final DecodedCorner cTL,
    final DecodedCorner cTR,
    final DecodedCorner cBL,
    final DecodedCorner cBR,
    final Vector3f nTL,
    final Vector3f nTR,
    final Vector3f nBL,
    final Vector3f nBR
  ) {
    final float wTL = (1.0f - s) * (1.0f - t);
    final float wTR = s * (1.0f - t);
    final float wBL = (1.0f - s) * t;
    final float wBR = s * t;

    mesh.vertices[mesh.vertexOffset++] = pos.x;
    mesh.vertices[mesh.vertexOffset++] = pos.y;
    mesh.vertices[mesh.vertexOffset++] = pos.z;
    mesh.vertices[mesh.vertexOffset++] = cTL.vertexIndex;

    if(f.lit) {
      float nx = wTL * nTL.x + wTR * nTR.x + wBL * nBL.x + wBR * nBR.x;
      float ny = wTL * nTL.y + wTR * nTR.y + wBL * nBL.y + wBR * nBR.y;
      float nz = wTL * nTL.z + wTR * nTR.z + wBL * nBL.z + wBR * nBR.z;
      final float len = (float)Math.sqrt(nx * nx + ny * ny + nz * nz);
      if(len > 1e-6f) {
        nx /= len;
        ny /= len;
        nz /= len;
      }
      mesh.vertices[mesh.vertexOffset++] = nx;
      mesh.vertices[mesh.vertexOffset++] = ny;
      mesh.vertices[mesh.vertexOffset++] = nz;
    } else {
      mesh.vertexOffset += TmdCpuMesh.NORM_SIZE;
    }

    if(f.textured) {
      mesh.vertices[mesh.vertexOffset++] = wTL * cTL.u + wTR * cTR.u + wBL * cBL.u + wBR * cBR.u;
      mesh.vertices[mesh.vertexOffset++] = wTL * cTL.v + wTR * cTR.v + wBL * cBL.v + wBR * cBR.v;
      mesh.vertices[mesh.vertexOffset++] = f.tpage;
      mesh.vertices[mesh.vertexOffset++] = f.clut;
    } else {
      mesh.vertexOffset += TmdCpuMesh.UV_SIZE + TmdCpuMesh.TPAGE_SIZE + TmdCpuMesh.CLUT_SIZE;
    }

    mesh.vertices[mesh.vertexOffset++] = wTL * cTL.r + wTR * cTR.r + wBL * cBL.r + wBR * cBR.r;
    mesh.vertices[mesh.vertexOffset++] = wTL * cTL.g + wTR * cTR.g + wBL * cBL.g + wBR * cBR.g;
    mesh.vertices[mesh.vertexOffset++] = wTL * cTL.b + wTR * cTR.b + wBL * cBL.b + wBR * cBR.b;
    mesh.vertices[mesh.vertexOffset++] = wTL * cTL.a + wTR * cTR.a + wBL * cBL.a + wBR * cBR.a;
    mesh.vertices[mesh.vertexOffset++] = f.flags;
  }

  private static void readNormal(final TmdPart objTable, final int index, final Vector3f out) {
    if(index >= 0 && index < objTable.normal_top_08.length) {
      out.set(objTable.normal_top_08[index]);
    } else {
      out.zero();
    }
  }

  private static void decodeColour(final int col, final boolean textured, final float[] scratch, final DecodedCorner dst) {
    MathHelper.colourToFloat(col, scratch, 0);
    final float scale = textured ? 2.0f : 1.0f;
    dst.r = scratch[0] * scale;
    dst.g = scratch[1] * scale;
    dst.b = scratch[2] * scale;
    dst.a = scratch[3] * scale;
  }

  private static int readUByte(final byte[] data, final int offset) {
    return data[offset] & 0xff;
  }

  private static int readUShort(final byte[] data, final int offset) {
    return (int)MathHelper.get(data, offset, Short.BYTES);
  }

  private static int readInt(final byte[] data, final int offset) {
    return (int)MathHelper.get(data, offset, Integer.BYTES);
  }
}
