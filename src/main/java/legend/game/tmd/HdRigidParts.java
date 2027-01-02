package legend.game.tmd;

import legend.core.gpu.Bpp;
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
 * Finer shapes for things the discs build from rigid pieces, such as birds, blown leaves and the dragon of the first forest. Each
 * native piece gets one closed mesh in that piece's own space, so the native animation, scripts, lighting and depth keep working.
 * Version 1 is coloured by vertex. Version 2 is painted: it comes with a picture, see {@link HdRigidPictures}.
 * Shapes are resources named after the SHA-256 of the native model. Anything missing or unreadable leaves the original in place.
 */
public final class HdRigidParts {
  static final String FOLDER = "rigid/";
  static final int MAGIC = 0x4c4f_4450; // LODP
  static final int VERSION = 1;
  static final int PAINTED_VERSION = 2;
  /** A 24-bit texture page: the shader then takes the colour from the picture, with coordinates from 0 to 1 */
  private static final int PICTURE_TPAGE = Bpp.BITS_24.ordinal() << 7;
  private static final int MAX_PARTS = 64;
  /** Indices are stored as unsigned shorts. */
  private static final int MAX_VERTICES = 0xffff;
  private static final int MAX_INDICES = 1 << 20;

  private static final Logger LOGGER = LogManager.getLogger(HdRigidParts.class);
  private static final Map<String, Optional<Shape>> CACHE = new ConcurrentHashMap<>();
  private static volatile boolean enabled;

  private HdRigidParts() { }

  record Shape(TmdCpuMesh.Part[] parts, boolean painted) { }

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
    final Shape shape = shape(modelSha);
    return shape != null && shape.parts.length == partCount ? shape.parts : null;
  }

  /** Whether HD draws this model with its own picture, so that no texture made for the original may be put on it */
  public static boolean painted(@Nullable final String modelSha, final int partCount) {
    final Shape shape = shape(modelSha);
    return shape != null && shape.painted && shape.parts.length == partCount;
  }

  /** Whether this release has a shape for the model, drawn or not. Another HD version of it then has to step aside. */
  public static boolean ships(final String modelSha) {
    return HdRigidParts.class.getResource(FOLDER + modelSha + ".parts.gz") != null;
  }

  /** Reads the shape ahead of time, and its picture, so that the thread that draws does not wait for them. */
  public static void prepare(@Nullable final String modelSha) {
    final Shape shape = shape(modelSha);
    if(shape != null && shape.painted) {
      HdRigidPictures.prepare(modelSha);
    }
  }

  /** The picture cannot be read: the original is drawn from now on. */
  static void refuse(final String modelSha) {
    CACHE.put(modelSha, Optional.empty());
  }

  @Nullable
  private static Shape shape(@Nullable final String modelSha) {
    return enabled && modelSha != null ? CACHE.computeIfAbsent(modelSha, HdRigidParts::load).orElse(null) : null;
  }

  private static Optional<Shape> load(final String modelSha) {
    try(final InputStream resource = HdRigidParts.class.getResourceAsStream(FOLDER + modelSha + ".parts.gz")) {
      if(resource == null) {
        return Optional.empty();
      }

      final Shape shape = read(resource);
      require(!shape.painted || HdRigidPictures.exists(modelSha), "no picture");
      return Optional.of(shape);
    } catch(final IOException failure) {
      LOGGER.warn("HD pieces of model {} are unreadable, drawing the original", modelSha, failure);
      return Optional.empty();
    }
  }

  static Shape read(final InputStream compressed) throws IOException {
    final DataInputStream in = new DataInputStream(new BufferedInputStream(new GZIPInputStream(compressed), 1 << 16));
    require(in.readInt() == MAGIC, "unknown format");
    final int version = in.readInt();
    require(version == VERSION || version == PAINTED_VERSION, "unknown version");
    final boolean painted = version == PAINTED_VERSION;
    final int count = in.readInt();
    require(count > 0 && count <= MAX_PARTS, "piece count");

    final TmdCpuMesh.Part[] parts = new TmdCpuMesh.Part[count];
    for(int i = 0; i < count; i++) {
      parts[i] = readPart(in, painted);
    }

    require(in.read() == -1, "trailing data");
    return new Shape(parts, painted);
  }

  private static TmdCpuMesh.Part readPart(final DataInputStream in, final boolean painted) throws IOException {
    final int vertexCount = in.readInt();
    final int indexCount = in.readInt();
    require(vertexCount > 0 && vertexCount <= MAX_VERTICES, "vertex count");
    require(indexCount > 0 && indexCount <= MAX_INDICES && indexCount % 3 == 0, "index count");

    final int size = TmdCpuMesh.VERTEX_SIZE;
    final int normal = TmdCpuMesh.POS_SIZE;
    final int uv = normal + TmdCpuMesh.NORM_SIZE;
    final int tpage = uv + TmdCpuMesh.UV_SIZE;
    final int colour = tpage + TmdCpuMesh.TPAGE_SIZE + TmdCpuMesh.CLUT_SIZE;
    final int flags = colour + TmdCpuMesh.COLOUR_SIZE;
    final TmdObjLoaderMesh mesh = new TmdObjLoaderMesh(vertexCount * size, indexCount, painted, false, null);

    for(int vertex = 0; vertex < vertexCount; vertex++) {
      for(int axis = 0; axis < 3; axis++) {
        final float position = in.readFloat();
        require(Float.isFinite(position), "position");
        mesh.vertices[vertex * size + axis] = position;
      }
      mesh.vertices[vertex * size + flags] = TmdCpuMesh.LIT_FLAG | TmdCpuMesh.COLOURED_FLAG | (painted ? TmdCpuMesh.TEXTURED_FLAG : 0);
    }

    for(int vertex = 0; vertex < vertexCount; vertex++) {
      for(int axis = 0; axis < 3; axis++) {
        mesh.vertices[vertex * size + normal + axis] = in.readByte() / 127.0f;
      }
    }

    for(int vertex = 0; vertex < vertexCount; vertex++) {
      for(int channel = 0; channel < 3; channel++) {
        mesh.vertices[vertex * size + colour + channel] = in.readUnsignedByte() / (painted ? 128.0f : 255.0f);
      }
      mesh.vertices[vertex * size + colour + 3] = 1.0f;
    }

    if(painted) {
      for(int vertex = 0; vertex < vertexCount; vertex++) {
        mesh.vertices[vertex * size + uv] = in.readUnsignedShort() / 65535.0f;
        mesh.vertices[vertex * size + uv + 1] = in.readUnsignedShort() / 65535.0f;
        mesh.vertices[vertex * size + tpage] = PICTURE_TPAGE;
      }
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
