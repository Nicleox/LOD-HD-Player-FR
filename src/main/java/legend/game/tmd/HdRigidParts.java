package legend.game.tmd;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import javax.annotation.Nullable;
import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.zip.GZIPInputStream;

/**
 * Finer shapes for small things the discs build from rigid pieces, such as birds and blown leaves. Each native piece gets one
 * closed, vertex-coloured mesh in that piece's own space, so the native animation, scripts, lighting and depth keep working.
 * Shapes are resources named after the SHA-256 of the native model. Anything missing or unreadable leaves the original in place.
 */
public final class HdRigidParts {
  static final String FOLDER = "rigid/";
  static final int MAGIC = 0x4c4f_4450; // LODP
  static final int VERSION = 1;
  private static final int MAX_PARTS = 64;
  /** Indices are stored as unsigned shorts. */
  private static final int MAX_VERTICES = 0xffff;
  private static final int MAX_INDICES = 1 << 20;

  private static final Logger LOGGER = LogManager.getLogger(HdRigidParts.class);
  private static final Map<String, Optional<TmdCpuMesh.Part[]>> CACHE = new ConcurrentHashMap<>();
  private static volatile boolean enabled;

  private HdRigidParts() { }

  /** Follows the HD/Native choice of the launch. Off until the release runtime says otherwise. */
  public static void activate(final boolean hd) {
    enabled = hd;
  }

  static boolean active() {
    return enabled;
  }

  /** One mesh per native piece, or null when the original has to be drawn. */
  @Nullable
  static TmdCpuMesh.Part[] find(@Nullable final String modelSha, final int partCount) {
    if(!enabled || modelSha == null) {
      return null;
    }

    final TmdCpuMesh.Part[] parts = CACHE.computeIfAbsent(modelSha, HdRigidParts::load).orElse(null);
    return parts != null && parts.length == partCount ? parts : null;
  }

  private static Optional<TmdCpuMesh.Part[]> load(final String modelSha) {
    try(final InputStream resource = HdRigidParts.class.getResourceAsStream(FOLDER + modelSha + ".parts.gz")) {
      return resource == null ? Optional.empty() : Optional.of(read(resource));
    } catch(final IOException failure) {
      LOGGER.warn("HD pieces of model {} are unreadable, drawing the original", modelSha, failure);
      return Optional.empty();
    }
  }

  static TmdCpuMesh.Part[] read(final InputStream compressed) throws IOException {
    final DataInputStream in = new DataInputStream(new BufferedInputStream(new GZIPInputStream(compressed)));
    require(in.readInt() == MAGIC && in.readInt() == VERSION, "unknown format");
    final int count = in.readInt();
    require(count > 0 && count <= MAX_PARTS, "piece count");

    final TmdCpuMesh.Part[] parts = new TmdCpuMesh.Part[count];
    for(int i = 0; i < count; i++) {
      parts[i] = readPart(in);
    }

    require(in.read() == -1, "trailing data");
    return parts;
  }

  private static TmdCpuMesh.Part readPart(final DataInputStream in) throws IOException {
    final int vertexCount = in.readInt();
    final int indexCount = in.readInt();
    require(vertexCount > 0 && vertexCount <= MAX_VERTICES, "vertex count");
    require(indexCount > 0 && indexCount <= MAX_INDICES && indexCount % 3 == 0, "index count");

    final int size = TmdCpuMesh.VERTEX_SIZE;
    final int normal = TmdCpuMesh.POS_SIZE;
    final int colour = normal + TmdCpuMesh.NORM_SIZE + TmdCpuMesh.UV_SIZE + TmdCpuMesh.TPAGE_SIZE + TmdCpuMesh.CLUT_SIZE;
    final int flags = colour + TmdCpuMesh.COLOUR_SIZE;
    final TmdObjLoaderMesh mesh = new TmdObjLoaderMesh(vertexCount * size, indexCount, false, false, null);

    for(int vertex = 0; vertex < vertexCount; vertex++) {
      for(int axis = 0; axis < 3; axis++) {
        final float position = in.readFloat();
        require(Float.isFinite(position), "position");
        mesh.vertices[vertex * size + axis] = position;
      }
      mesh.vertices[vertex * size + flags] = TmdCpuMesh.LIT_FLAG | TmdCpuMesh.COLOURED_FLAG;
    }

    for(int vertex = 0; vertex < vertexCount; vertex++) {
      for(int axis = 0; axis < 3; axis++) {
        mesh.vertices[vertex * size + normal + axis] = in.readByte() / 127.0f;
      }
    }

    for(int vertex = 0; vertex < vertexCount; vertex++) {
      for(int channel = 0; channel < 3; channel++) {
        mesh.vertices[vertex * size + colour + channel] = in.readUnsignedByte() / 255.0f;
      }
      mesh.vertices[vertex * size + colour + 3] = 1.0f;
    }

    // The renderer draws triangles with adjacency. Only quads use the neighbour, so it can be the vertex itself.
    for(int index = 0; index < indexCount; index++) {
      final int vertex = in.readUnsignedShort();
      require(vertex < vertexCount, "index");
      mesh.indices[index * 2] = vertex;
      mesh.indices[index * 2 + 1] = vertex;
    }

    final TmdObjLoaderMeshes meshes = new TmdObjLoaderMeshes();
    meshes.opaque = mesh;
    meshes.translucent = new TmdObjLoaderMesh[0];
    return new TmdCpuMesh.Part(meshes, true);
  }

  private static void require(final boolean condition, final String what) throws IOException {
    if(!condition) {
      throw new IOException("Invalid HD pieces: " + what);
    }
  }
}
