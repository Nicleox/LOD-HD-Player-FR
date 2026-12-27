package legend.game.hdactor;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.joml.Matrix4d;
import org.joml.Quaterniond;

import javax.annotation.Nullable;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;

/**
 * A bounded reader of a self-contained {@code .glb} for HD actors: zero joints (a rigid model) or up to 96, any number of primitives and
 * materials, up to four influences per vertex, the material maps of the surface shader, sockets and embedded animations.
 *
 * <p>Vertex data is returned exactly as stored (positions are not moved by node transforms; each primitive carries the world matrix of its
 * node). The only changes are that weights within {@link #WEIGHT_SUM_ERROR} of 1 are normalised and that missing tangents are generated.
 * Anything outside the limits, and any required extension, is refused with an {@link IOException}. Sizes are checked before arrays are made.
 */
public final class HdActorGlb {
  public static final long MAX_FILE_BYTES = 128L * 1024 * 1024;
  public static final long MAX_JSON_BYTES = 16L * 1024 * 1024;
  public static final int MAX_NODES = 4096;
  public static final int MAX_ACCESSORS = 16384;
  public static final int MAX_BUFFER_VIEWS = 16384;
  public static final int MAX_VERTICES = 500_000;
  public static final int MAX_INDICES = 3_000_000;
  public static final int MAX_JOINTS = 96;
  public static final int MAX_PRIMITIVES = 256;
  public static final int MAX_MATERIALS = 256;
  public static final int MAX_CLIPS = 1024;
  /** Over all clips: key times plus key values */
  public static final int MAX_ANIMATION_FLOATS = 4_000_000;
  public static final int MAX_TEXTURE_SIDE = 8192;
  public static final double WEIGHT_SUM_ERROR = 1.0e-3;

  private static final int FLOAT = 5126;

  private static byte[] white;

  private HdActorGlb() { }

  public record Asset(String name, String sha256, List<Joint> joints, List<Primitive> primitives, List<Material> materials, List<Socket> sockets, List<Clip> clips) { }

  /**
   * A skin joint, in skin order. {@code parent} is the nearest ancestor that is also a joint, or -1. Matrices are column-major 4x4.
   */
  public record Joint(String name, int parent, double[] inverseBind, double[] restWorld) { }

  /**
   * {@code joints4} and {@code weights4} are null when the model has no skin. {@code nodeWorld} is the column-major world matrix of the node that carries
   * the mesh; glTF ignores it for skinned meshes.
   */
  public record Primitive(String meshName, int materialIndex, int vertexCount, float[] positions, float[] normals, float[] uvs, float[] tangents, int[] indices,
      @Nullable int[] joints4, @Nullable float[] weights4, double[] nodeWorld) { }

  public enum AlphaMode { OPAQUE, MASK }

  /** Images are the embedded PNG or JPEG bytes. The base colour is a 1x1 white PNG when the material has none. {@code name} is null without one. */
  public record Material(byte[] baseColor, float[] baseColorFactor, @Nullable byte[] normal, float normalScale, @Nullable byte[] metallicRoughness,
      float metallicFactor, float roughnessFactor, @Nullable byte[] emissive, float[] emissiveFactor, AlphaMode alphaMode, float alphaCutoff, boolean doubleSided, @Nullable String name) { }

  /** A node whose name starts with {@code socket_}: its joint (-1 if none above it) and its column-major rest matrix relative to that joint. */
  public record Socket(String name, int joint, double[] offset) { }

  public enum Property { TRANSLATION, ROTATION, SCALE }

  public enum Interpolation { STEP, LINEAR }

  /** Times are strictly increasing seconds; values are 3 floats per key, or 4 (x, y, z, w quaternion) for rotations. */
  public record Channel(int joint, Property path, Interpolation interpolation, float[] times, float[] values) {
    public int width() {
      return this.path == Property.ROTATION ? 4 : 3;
    }

    /** Writes the value at {@code time}, clamped to the first and last key, into {@code out} (length {@link #width}). Rotations take the short way. */
    public float[] sample(final double time, final float[] out) {
      final int width = this.width();
      final int last = this.times.length - 1;

      int low = 0;
      int high = last;

      if(!(time > this.times[0])) {
        high = 0;
      } else if(time >= this.times[last]) {
        low = last;
      } else {
        while(high - low > 1) {
          final int mid = (low + high) >>> 1;

          if(this.times[mid] <= time) {
            low = mid;
          } else {
            high = mid;
          }
        }
      }

      if(low == high || this.interpolation == Interpolation.STEP) {
        System.arraycopy(this.values, low * width, out, 0, width);
        return out;
      }

      final float t = (float)((time - this.times[low]) / (this.times[high] - this.times[low]));

      if(this.path == Property.ROTATION) {
        final int a = low * 4;
        final int b = high * 4;
        final Quaterniond q = new Quaterniond(this.values[a], this.values[a + 1], this.values[a + 2], this.values[a + 3]).normalize();
        q.slerp(new Quaterniond(this.values[b], this.values[b + 1], this.values[b + 2], this.values[b + 3]).normalize(), t);
        out[0] = (float)q.x;
        out[1] = (float)q.y;
        out[2] = (float)q.z;
        out[3] = (float)q.w;
        return out;
      }

      for(int i = 0; i < width; i++) {
        out[i] = this.values[low * width + i] * (1.0f - t) + this.values[high * width + i] * t;
      }

      return out;
    }
  }

  public record Clip(String name, float durationSec, List<Channel> channels) { }

  public static Asset read(final Path file) throws IOException {
    final long size = Files.size(file);

    if(size > MAX_FILE_BYTES) {
      throw new IOException("GLB is " + size + " bytes, the limit is " + MAX_FILE_BYTES);
    }

    return read(Files.readAllBytes(file), file.getFileName().toString());
  }

  public static Asset read(final byte[] data, final String name) throws IOException {
    try {
      if(data.length > MAX_FILE_BYTES) {
        throw new IOException("GLB is larger than " + MAX_FILE_BYTES + " bytes");
      }

      return new Reader(data, name).run();
    } catch(final RuntimeException e) {
      // Wrong JSON types and the like
      throw new IOException("Damaged GLB " + name + ": " + e.getClass().getSimpleName() + (e.getMessage() == null ? "" : ": " + e.getMessage()), e);
    }
  }

  private record Accessor(int start, int stride, int count, int component, int width, boolean normalized) { }

  private static final class Reader {
    private final byte[] data;
    private final String name;
    private JsonObject root;
    private ByteBuffer bin;
    private int binStart;
    private int binLength;
    private JsonArray views;
    private JsonArray accessors;
    private JsonArray nodes;
    private int[] nodeParent;
    private Matrix4d[] nodeWorld;
    private int[] jointOfNode;
    private int totalVertices;
    private final java.util.Map<Integer, byte[]> imageCache = new java.util.HashMap<>();
    private long imageBytes;
    private long decodedBytes;
    private int totalIndices;
    private int animationFloats;

    private Reader(final byte[] data, final String name) {
      this.data = data;
      this.name = name;
    }

    private IOException fail(final String message) {
      return new IOException(this.name + ": " + message);
    }

    private Asset run() throws IOException {
      this.container();

      final JsonArray required = array(this.root, "extensionsRequired");

      if(!required.isEmpty()) {
        throw this.fail("requires the glTF extension " + required.get(0).getAsString());
      }

      this.buffers();
      this.nodes();

      final List<Joint> joints = this.joints();
      final List<Material> materials = this.materials();
      final List<Primitive> primitives = this.primitives(joints.size(), materials);

      return new Asset(this.name, sha256(this.data), List.copyOf(joints), List.copyOf(primitives), List.copyOf(materials), List.copyOf(this.sockets()), List.copyOf(this.clips()));
    }

    private void container() throws IOException {
      if(this.data.length < 28) {
        throw this.fail("too small to be a GLB");
      }

      final ByteBuffer b = ByteBuffer.wrap(this.data).order(ByteOrder.LITTLE_ENDIAN);

      if(b.getInt(0) != 0x46546C67 || b.getInt(4) != 2) {
        throw this.fail("not a glTF 2.0 binary file");
      }

      if((b.getInt(8) & 0xFFFFFFFFL) != this.data.length) {
        throw this.fail("truncated (the header length does not match)");
      }

      final long jsonLength = b.getInt(12) & 0xFFFFFFFFL;

      if(b.getInt(16) != 0x4E4F534A) {
        throw this.fail("the first chunk is not JSON");
      }

      if(jsonLength > MAX_JSON_BYTES || 20 + jsonLength > this.data.length) {
        throw this.fail("the JSON chunk is too long");
      }

      this.root = JsonParser.parseString(new String(this.data, 20, (int)jsonLength, StandardCharsets.UTF_8)).getAsJsonObject();

      long position = 20 + jsonLength;
      boolean haveBin = false;

      while(position + 8 <= this.data.length) {
        final long length = b.getInt((int)position) & 0xFFFFFFFFL;

        if(position + 8 + length > this.data.length) {
          throw this.fail("a chunk is longer than the file");
        }

        if(b.getInt((int)position + 4) == 0x004E4942 && !haveBin) {
          haveBin = true;
          this.binStart = (int)position + 8;
          this.binLength = (int)length;
        }

        position += 8 + length;
      }

      if(position != this.data.length || !haveBin) {
        throw this.fail("damaged chunks, or no binary chunk");
      }

      this.bin = ByteBuffer.wrap(this.data).order(ByteOrder.LITTLE_ENDIAN);
    }

    private void buffers() throws IOException {
      final JsonArray buffers = array(this.root, "buffers");

      if(buffers.size() != 1) {
        throw this.fail("needs exactly one embedded buffer");
      }

      final JsonObject buffer = buffers.get(0).getAsJsonObject();

      if(buffer.has("uri")) {
        throw this.fail("refers to an external buffer");
      }

      final long declared = number(buffer, "byteLength", -1);

      if(declared < 0 || declared > this.binLength) {
        throw this.fail("the buffer is longer than the binary chunk");
      }

      this.views = array(this.root, "bufferViews");
      this.accessors = array(this.root, "accessors");

      if(this.views.size() > MAX_BUFFER_VIEWS || this.accessors.size() > MAX_ACCESSORS) {
        throw this.fail("too many accessors or buffer views");
      }

      for(final JsonElement element : this.views) {
        final JsonObject view = element.getAsJsonObject();
        final long offset = number(view, "byteOffset", 0);
        final long length = number(view, "byteLength", -1);
        final long stride = number(view, "byteStride", 0);

        if(number(view, "buffer", 0) != 0 || offset < 0 || length < 0 || offset > declared || length > declared - offset || stride < 0 || stride > 252) {
          throw this.fail("a buffer view lies outside the data");
        }
      }

      for(final JsonElement element : array(this.root, "images")) {
        if(element.getAsJsonObject().has("uri")) {
          throw this.fail("refers to an image that is not embedded");
        }
      }
    }

    private Accessor accessor(final int index) throws IOException {
      if(index < 0 || index >= this.accessors.size()) {
        throw this.fail("accessor " + index + " does not exist");
      }

      final JsonObject accessor = this.accessors.get(index).getAsJsonObject();

      if(accessor.has("sparse") || !accessor.has("bufferView")) {
        throw this.fail("accessor " + index + " is sparse or has no data");
      }

      final int viewIndex = accessor.get("bufferView").getAsInt();

      if(viewIndex < 0 || viewIndex >= this.views.size()) {
        throw this.fail("accessor " + index + " refers to a missing buffer view");
      }

      final int component = (int)number(accessor, "componentType", 0);
      final int size = switch(component) {
        case 5120, 5121 -> 1;
        case 5122, 5123 -> 2;
        case 5125, FLOAT -> 4;
        default -> throw this.fail("accessor " + index + " has an unknown component type");
      };
      final int width = switch(accessor.has("type") ? accessor.get("type").getAsString() : "") {
        case "SCALAR" -> 1;
        case "VEC2" -> 2;
        case "VEC3" -> 3;
        case "VEC4" -> 4;
        case "MAT4" -> 16;
        default -> throw this.fail("accessor " + index + " has an unsupported type");
      };
      final long count = number(accessor, "count", -1);
      final JsonObject view = this.views.get(viewIndex).getAsJsonObject();
      final long viewStart = number(view, "byteOffset", 0);
      final long viewLength = number(view, "byteLength", 0);
      final long element = (long)size * width;
      final long declaredStride = number(view, "byteStride", 0);
      final long stride = declaredStride == 0 ? element : declaredStride;
      final long offset = number(accessor, "byteOffset", 0);

      // The count is bounded by the view length first, so the multiplication below cannot overflow
      if(count < 1 || count > viewLength || stride < element || offset < 0 || offset > viewLength || offset + (count - 1) * stride + element > viewLength) {
        throw this.fail("accessor " + index + " reads outside its buffer view");
      }

      final boolean normalized = accessor.has("normalized") && accessor.get("normalized").getAsBoolean();
      return new Accessor((int)(this.binStart + viewStart + offset), (int)stride, (int)count, component, width, normalized);
    }

    private float[] floats(final Accessor accessor, final int width, final String what) throws IOException {
      if(accessor.component != FLOAT || accessor.width != width || accessor.normalized) {
        throw this.fail(what + " must be stored as floats with " + width + " components");
      }

      final float[] out = new float[accessor.count * width];

      for(int i = 0; i < accessor.count; i++) {
        for(int c = 0; c < width; c++) {
          final float value = this.bin.getFloat(accessor.start + i * accessor.stride + c * 4);

          if(!Float.isFinite(value)) {
            throw this.fail(what + " holds a number that is not finite");
          }

          out[i * width + c] = value;
        }
      }

      return out;
    }

    private long unsigned(final Accessor accessor, final int element, final int component) {
      return switch(accessor.component) {
        case 5121 -> this.bin.get(accessor.start + element * accessor.stride + component) & 0xFFL;
        case 5123 -> this.bin.getShort(accessor.start + element * accessor.stride + component * 2) & 0xFFFFL;
        default -> this.bin.getInt(accessor.start + element * accessor.stride + component * 4) & 0xFFFFFFFFL;
      };
    }

    private void nodes() throws IOException {
      this.nodes = array(this.root, "nodes");
      final int count = this.nodes.size();

      if(count == 0 || count > MAX_NODES) {
        throw this.fail("needs 1 to " + MAX_NODES + " nodes");
      }

      this.nodeParent = new int[count];
      Arrays.fill(this.nodeParent, -1);

      for(int i = 0; i < count; i++) {
        for(final JsonElement element : array(this.nodes.get(i).getAsJsonObject(), "children")) {
          final int child = element.getAsInt();

          if(child < 0 || child >= count || child == i || this.nodeParent[child] != -1) {
            throw this.fail("node " + i + " has a child that is missing, itself, or already has a parent");
          }

          this.nodeParent[child] = i;
        }
      }

      for(int i = 0; i < count; i++) {
        int steps = 0;

        for(int k = i; k >= 0; k = this.nodeParent[k]) {
          if(++steps > count) {
            throw this.fail("the node hierarchy has a cycle");
          }
        }
      }

      this.nodeWorld = new Matrix4d[count];

      for(int i = 0; i < count; i++) {
        // Parents first, without recursion
        final ArrayList<Integer> chain = new ArrayList<>();

        for(int k = i; k >= 0 && this.nodeWorld[k] == null; k = this.nodeParent[k]) {
          chain.add(k);
        }

        for(int c = chain.size() - 1; c >= 0; c--) {
          final int k = chain.get(c);
          final Matrix4d local = this.local(k);
          this.nodeWorld[k] = this.nodeParent[k] < 0 ? local : new Matrix4d(this.nodeWorld[this.nodeParent[k]]).mul(local);

          if(!this.nodeWorld[k].isFinite()) {
            throw this.fail("node " + k + " has a transform that is not finite");
          }
        }
      }

      this.jointOfNode = new int[count];
      Arrays.fill(this.jointOfNode, -1);
    }

    private Matrix4d local(final int index) throws IOException {
      final JsonObject node = this.nodes.get(index).getAsJsonObject();

      if(node.has("matrix")) {
        return new Matrix4d().set(this.doubles(node, "matrix", 16, null));
      }

      final double[] t = this.doubles(node, "translation", 3, new double[] {0, 0, 0});
      final double[] q = this.doubles(node, "rotation", 4, new double[] {0, 0, 0, 1});
      final double[] s = this.doubles(node, "scale", 3, new double[] {1, 1, 1});

      if(Math.abs(Math.sqrt(q[0] * q[0] + q[1] * q[1] + q[2] * q[2] + q[3] * q[3]) - 1) > 1.0e-3) {
        throw this.fail("node " + index + " has a rotation that is not a unit quaternion");
      }

      return new Matrix4d().translationRotateScale(t[0], t[1], t[2], q[0], q[1], q[2], q[3], s[0], s[1], s[2]);
    }

    private double[] doubles(final JsonObject object, final String key, final int count, @Nullable final double[] fallback) throws IOException {
      if(!object.has(key)) {
        if(fallback == null) {
          throw this.fail(key + " is missing");
        }

        return fallback;
      }

      final JsonArray array = object.getAsJsonArray(key);

      if(array.size() != count) {
        throw this.fail(key + " needs " + count + " numbers");
      }

      final double[] out = new double[count];

      for(int i = 0; i < count; i++) {
        out[i] = array.get(i).getAsDouble();

        if(!Double.isFinite(out[i])) {
          throw this.fail(key + " holds a number that is not finite");
        }
      }

      return out;
    }

    private String nodeName(final int node, final String fallback) {
      final JsonObject object = this.nodes.get(node).getAsJsonObject();
      return object.has("name") ? object.get("name").getAsString() : fallback;
    }

    private int jointAbove(final int node) {
      int a = this.nodeParent[node];

      while(a >= 0 && this.jointOfNode[a] < 0) {
        a = this.nodeParent[a];
      }

      return a < 0 ? -1 : a;
    }

    private List<Joint> joints() throws IOException {
      final JsonArray skins = array(this.root, "skins");

      if(skins.isEmpty()) {
        return new ArrayList<>();
      }

      if(skins.size() != 1) {
        throw this.fail("has " + skins.size() + " skins; one is supported");
      }

      final JsonObject skin = skins.get(0).getAsJsonObject();
      final JsonArray list = array(skin, "joints");
      final int count = list.size();

      if(count < 1 || count > MAX_JOINTS) {
        throw this.fail("has " + count + " joints; 1 to " + MAX_JOINTS + " are supported");
      }

      final int[] joint = new int[count];

      for(int j = 0; j < count; j++) {
        joint[j] = list.get(j).getAsInt();

        if(joint[j] < 0 || joint[j] >= this.nodes.size() || this.jointOfNode[joint[j]] >= 0) {
          throw this.fail("joint " + j + " is a missing or repeated node");
        }

        this.jointOfNode[joint[j]] = j;
      }

      float[] inverseBind = null;

      if(skin.has("inverseBindMatrices")) {
        final Accessor accessor = this.accessor(skin.get("inverseBindMatrices").getAsInt());

        if(accessor.count != count) {
          throw this.fail("needs one inverse-bind matrix per joint");
        }

        inverseBind = this.floats(accessor, 16, "inverse-bind matrices");
      }

      final List<Joint> joints = new ArrayList<>(count);

      for(int j = 0; j < count; j++) {
        final double[] matrix = new double[16];

        if(inverseBind == null) {
          new Matrix4d().get(matrix);
        } else {
          for(int i = 0; i < 16; i++) {
            matrix[i] = inverseBind[j * 16 + i];
          }

          final double det = new Matrix4d().set(matrix).determinant3x3();

          if(Math.abs(matrix[3]) > 1.0e-4 || Math.abs(matrix[7]) > 1.0e-4 || Math.abs(matrix[11]) > 1.0e-4 || Math.abs(matrix[15] - 1) > 1.0e-4 || !(Math.abs(det) > 1.0e-12)) {
            throw this.fail("joint " + j + " has an inverse-bind matrix that is not an invertible affine transform");
          }
        }

        final int above = this.jointAbove(joint[j]);
        joints.add(new Joint(this.nodeName(joint[j], "joint" + j), above < 0 ? -1 : this.jointOfNode[above], matrix, this.nodeWorld[joint[j]].get(new double[16])));
      }

      return joints;
    }

    @Nullable
    private byte[] image(@Nullable final JsonObject owner, final String key) throws IOException {
      if(owner == null || !owner.has(key)) {
        return null;
      }

      final JsonObject info = owner.getAsJsonObject(key);

      if(number(info, "texCoord", 0) != 0) {
        throw this.fail(key + " uses a second set of UVs");
      }

      final JsonArray textures = array(this.root, "textures");
      final int texture = info.get("index").getAsInt();

      if(texture < 0 || texture >= textures.size() || !textures.get(texture).getAsJsonObject().has("source")) {
        throw this.fail(key + " refers to a missing texture or image");
      }

      final JsonArray images = array(this.root, "images");
      final int source = textures.get(texture).getAsJsonObject().get("source").getAsInt();

      if(source < 0 || source >= images.size()) {
        throw this.fail(key + " refers to a missing image");
      }

      final byte[] cached = this.imageCache.get(source);
      if(cached != null) {
        return cached;
      }
      final JsonObject image = images.get(source).getAsJsonObject();
      final int view = image.has("bufferView") ? image.get("bufferView").getAsInt() : -1;

      if(view < 0 || view >= this.views.size()) {
        throw this.fail(key + " image is not embedded");
      }

      final String mime = image.has("mimeType") ? image.get("mimeType").getAsString() : "";
      final int start = (int)(this.binStart + number(this.views.get(view).getAsJsonObject(), "byteOffset", 0));
      final int length = (int)number(this.views.get(view).getAsJsonObject(), "byteLength", 0);
      final int[] size = switch(mime) {
        case "image/png" -> pngSize(this.data, start, length);
        case "image/jpeg" -> jpegSize(this.data, start, length);
        default -> throw this.fail(key + " image is not a PNG or JPEG");
      };

      if(size == null) {
        throw this.fail(key + " image is damaged");
      }

      if(size[0] < 1 || size[1] < 1 || size[0] > MAX_TEXTURE_SIDE || size[1] > MAX_TEXTURE_SIDE) {
        throw this.fail(key + " image is " + size[0] + " x " + size[1] + "; the limit is " + MAX_TEXTURE_SIDE);
      }

      // Different image indices can alias overlapping buffer views.
      this.imageBytes += length;
      this.decodedBytes += 4L * size[0] * size[1];
      if(this.imageBytes > MAX_FILE_BYTES || this.decodedBytes > 256L * 1024 * 1024) {
        throw this.fail("total image budget exceeded");
      }
      final byte[] bytes = Arrays.copyOfRange(this.data, start, start + length);
      this.imageCache.put(source, bytes);
      return bytes;
    }

    private float factor(@Nullable final JsonObject object, final String key, final float fallback) throws IOException {
      if(object == null || !object.has(key)) {
        return fallback;
      }

      final float value = object.get(key).getAsFloat();

      if(!Float.isFinite(value)) {
        throw this.fail(key + " is not finite");
      }

      return value;
    }

    private float[] factors(@Nullable final JsonObject object, final String key, final float[] fallback) throws IOException {
      if(object == null || !object.has(key)) {
        return fallback;
      }

      final double[] values = this.doubles(object, key, fallback.length, null);
      final float[] out = new float[values.length];

      for(int i = 0; i < out.length; i++) {
        out[i] = (float)values[i];
      }

      return out;
    }

    private List<Material> materials() throws IOException {
      final JsonArray list = array(this.root, "materials");

      if(list.size() > MAX_MATERIALS) {
        throw this.fail("too many materials");
      }

      final List<Material> materials = new ArrayList<>();

      for(final JsonElement element : list) {
        materials.add(this.material(element.getAsJsonObject()));
      }

      return materials;
    }

    private Material material(final JsonObject material) throws IOException {
      final JsonObject pbr = material.has("pbrMetallicRoughness") ? material.getAsJsonObject("pbrMetallicRoughness") : null;
      final JsonObject normal = material.has("normalTexture") ? material.getAsJsonObject("normalTexture") : null;
      final byte[] base = this.image(pbr, "baseColorTexture");
      final String mode = material.has("alphaMode") ? material.get("alphaMode").getAsString() : "OPAQUE";

      if(!"OPAQUE".equals(mode) && !"MASK".equals(mode)) {
        throw this.fail("alpha mode " + mode + " is not supported (OPAQUE or MASK)");
      }

      return new Material(
        base == null ? whitePng() : base,
        this.factors(pbr, "baseColorFactor", new float[] {1, 1, 1, 1}),
        this.image(material, "normalTexture"),
        this.factor(normal, "scale", 1.0f),
        this.image(pbr, "metallicRoughnessTexture"),
        this.factor(pbr, "metallicFactor", 1.0f),
        this.factor(pbr, "roughnessFactor", 1.0f),
        this.image(material, "emissiveTexture"),
        this.factors(material, "emissiveFactor", new float[] {0, 0, 0}),
        AlphaMode.valueOf(mode),
        this.factor(material, "alphaCutoff", 0.5f),
        material.has("doubleSided") && material.get("doubleSided").getAsBoolean(),
        material.has("name") && material.get("name").isJsonPrimitive() ? material.get("name").getAsString() : null
      );
    }

    private List<Primitive> primitives(final int joints, final List<Material> materials) throws IOException {
      final JsonArray meshes = array(this.root, "meshes");
      final int fileMaterials = materials.size();
      int defaultMaterial = -1;
      final List<Primitive> primitives = new ArrayList<>();

      for(int node = 0; node < this.nodes.size(); node++) {
        final JsonObject object = this.nodes.get(node).getAsJsonObject();

        if(!object.has("mesh")) {
          continue;
        }

        final int meshIndex = object.get("mesh").getAsInt();

        if(meshIndex < 0 || meshIndex >= meshes.size()) {
          throw this.fail("node " + node + " refers to a missing mesh");
        }

        if(joints > 0 && (!object.has("skin") || object.get("skin").getAsInt() != 0)) {
          throw this.fail("node " + node + " has a mesh that does not use the skin");
        }

        final JsonObject mesh = meshes.get(meshIndex).getAsJsonObject();
        final String meshName = mesh.has("name") ? mesh.get("name").getAsString() : "mesh" + meshIndex;

        for(final JsonElement element : array(mesh, "primitives")) {
          final JsonObject primitive = element.getAsJsonObject();
          int material = (int)number(primitive, "material", -1);

          if(!primitive.has("material")) {
            if(defaultMaterial < 0) {
              defaultMaterial = materials.size();
              materials.add(this.material(new JsonObject()));
            }

            material = defaultMaterial;
          } else if(material < 0 || material >= fileMaterials) {
            throw this.fail("a primitive refers to a missing material");
          }

          if(primitives.size() >= MAX_PRIMITIVES) {
            throw this.fail("too many primitives");
          }

          primitives.add(this.primitive(primitive, meshName, material, joints, this.nodeWorld[node].get(new double[16])));
        }
      }

      if(primitives.isEmpty()) {
        throw this.fail("has no mesh");
      }

      return primitives;
    }

    private Accessor attribute(final JsonObject attributes, final String key) throws IOException {
      if(!attributes.has(key)) {
        throw this.fail("a primitive has no " + key);
      }

      return this.accessor(attributes.get(key).getAsInt());
    }

    private Primitive primitive(final JsonObject primitive, final String meshName, final int material, final int joints, final double[] world) throws IOException {
      if(number(primitive, "mode", 4) != 4 || !primitive.has("indices") || primitive.has("targets")) {
        throw this.fail("only indexed triangle lists without morph targets are supported");
      }

      final JsonObject attributes = primitive.getAsJsonObject("attributes");

      if(attributes.has("JOINTS_1") || attributes.has("WEIGHTS_1")) {
        throw this.fail("more than four influences per vertex");
      }

      final Accessor position = this.attribute(attributes, "POSITION");
      final Accessor index = this.accessor(primitive.get("indices").getAsInt());
      final int count = position.count;

      // Bounded before anything large is made
      if(count > MAX_VERTICES - this.totalVertices) {
        throw this.fail("more than " + MAX_VERTICES + " vertices");
      }

      if(index.count % 3 != 0 || index.count > MAX_INDICES - this.totalIndices) {
        throw this.fail("indices are not triangles, or more than " + MAX_INDICES);
      }

      this.totalVertices += count;
      this.totalIndices += index.count;

      final float[] positions = this.floats(position, 3, "positions");
      final float[] normals = this.perVertex(attributes, "NORMAL", 3, count);
      final float[] uvs = this.perVertex(attributes, "TEXCOORD_0", 2, count);

      if(index.width != 1 || index.component != 5121 && index.component != 5123 && index.component != 5125) {
        throw this.fail("indices must be unsigned integers");
      }

      final int[] indices = new int[index.count];

      for(int i = 0; i < index.count; i++) {
        final long value = this.unsigned(index, i, 0);

        if(value >= count) {
          throw this.fail("an index points past the last vertex");
        }

        indices[i] = (int)value;
      }

      final float[] tangents;

      if(attributes.has("TANGENT")) {
        tangents = this.perVertex(attributes, "TANGENT", 4, count);

        for(int v = 0; v < count; v++) {
          if(Math.abs(Math.abs(tangents[v * 4 + 3]) - 1.0f) > 1.0e-3f) {
            throw this.fail("a tangent has a handedness that is not 1 or -1");
          }
        }
      } else {
        tangents = TangentGenerator.generate(positions, normals, uvs, indices);
      }

      int[] influences = null;
      float[] weights = null;

      if(joints > 0) {
        final Accessor joint = this.attribute(attributes, "JOINTS_0");

        if(joint.count != count || joint.width != 4 || joint.normalized || joint.component != 5121 && joint.component != 5123) {
          throw this.fail("joint numbers must be four unsigned bytes or shorts per vertex");
        }

        weights = this.perVertex(attributes, "WEIGHTS_0", 4, count);
        influences = new int[count * 4];

        for(int v = 0; v < count; v++) {
          double sum = 0;

          for(int k = 0; k < 4; k++) {
            final long j = this.unsigned(joint, v, k);

            if(j >= joints) {
              throw this.fail("a vertex refers to a joint the skin does not have");
            }

            if(weights[v * 4 + k] < 0) {
              throw this.fail("a skin weight is negative");
            }

            influences[v * 4 + k] = (int)j;
            sum += weights[v * 4 + k];
          }

          if(Math.abs(sum - 1) > WEIGHT_SUM_ERROR) {
            throw this.fail("the skin weights of a vertex sum to " + sum);
          }

          for(int k = 0; k < 4; k++) {
            weights[v * 4 + k] = (float)(weights[v * 4 + k] / sum);
          }
        }
      }

      return new Primitive(meshName, material, count, positions, normals, uvs, tangents, indices, influences, weights, world);
    }

    private float[] perVertex(final JsonObject attributes, final String key, final int width, final int count) throws IOException {
      final Accessor accessor = this.attribute(attributes, key);

      if(accessor.count != count) {
        throw this.fail(key + " does not have one entry per vertex");
      }

      return this.floats(accessor, width, key);
    }

    private List<Socket> sockets() throws IOException {
      final List<Socket> sockets = new ArrayList<>();

      for(int node = 0; node < this.nodes.size(); node++) {
        final String socket = this.nodeName(node, "");

        if(!socket.startsWith("socket_")) {
          continue;
        }

        final int above = this.jointAbove(node);
        if(above >= 0 && !(Math.abs(this.nodeWorld[above].determinant()) > 1e-15)) {
          throw this.fail("singular socket parent: " + socket);
        }
        final Matrix4d offset = above < 0 ? new Matrix4d(this.nodeWorld[node]) : new Matrix4d(this.nodeWorld[above]).invert().mul(this.nodeWorld[node]);
        if(!offset.isFinite()) {
          throw this.fail("non-finite socket: " + socket);
        }
        sockets.add(new Socket(socket, above < 0 ? -1 : this.jointOfNode[above], offset.get(new double[16])));
      }

      return sockets;
    }

    private List<Clip> clips() throws IOException {
      final JsonArray animations = array(this.root, "animations");

      if(animations.size() > MAX_CLIPS) {
        throw this.fail("too many animations");
      }

      final List<Clip> clips = new ArrayList<>();

      for(int a = 0; a < animations.size(); a++) {
        final JsonObject animation = animations.get(a).getAsJsonObject();
        final JsonArray samplers = array(animation, "samplers");
        final List<Channel> channels = new ArrayList<>();
        float duration = 0;

        for(final JsonElement element : array(animation, "channels")) {
          final JsonObject channel = element.getAsJsonObject();
          final JsonObject target = channel.getAsJsonObject("target");
          final int node = (int)number(target, "node", -1);

          if(node >= this.nodes.size()) {
            throw this.fail("an animation targets a missing node");
          }

          // Only joints are animated here; anything else in the clip is left out
          if(node < 0 || this.jointOfNode[node] < 0) {
            continue;
          }

          final Property path = switch(target.get("path").getAsString()) {
            case "translation" -> Property.TRANSLATION;
            case "rotation" -> Property.ROTATION;
            case "scale" -> Property.SCALE;
            default -> null;
          };

          if(path == null) {
            continue;
          }

          final int samplerIndex = channel.get("sampler").getAsInt();

          if(samplerIndex < 0 || samplerIndex >= samplers.size()) {
            throw this.fail("an animation refers to a missing sampler");
          }

          final JsonObject sampler = samplers.get(samplerIndex).getAsJsonObject();
          final String interpolation = sampler.has("interpolation") ? sampler.get("interpolation").getAsString() : "LINEAR";

          if(!"STEP".equals(interpolation) && !"LINEAR".equals(interpolation)) {
            throw this.fail("animation interpolation " + interpolation + " is not supported");
          }

          final Accessor input = this.accessor(sampler.get("input").getAsInt());
          final Accessor output = this.accessor(sampler.get("output").getAsInt());
          final int width = path == Property.ROTATION ? 4 : 3;

          if(output.count != input.count) {
            throw this.fail("an animation has different numbers of times and values");
          }

          final long floats = (long)input.count * (1 + width);

          if(floats > MAX_ANIMATION_FLOATS - this.animationFloats) {
            throw this.fail("the animations are too long");
          }

          this.animationFloats += (int)floats;

          final float[] times = this.floats(input, 1, "animation times");

          for(int i = 0; i < times.length; i++) {
            if(times[i] < 0 || i > 0 && !(times[i] > times[i - 1])) {
              throw this.fail("animation times must be increasing");
            }
          }

          duration = Math.max(duration, times[times.length - 1]);
          channels.add(new Channel(this.jointOfNode[node], path, Interpolation.valueOf(interpolation), times, this.floats(output, width, "animation values")));
        }

        clips.add(new Clip(animation.has("name") ? animation.get("name").getAsString() : "animation" + a, duration, List.copyOf(channels)));
      }

      return clips;
    }
  }

  private static JsonArray array(final JsonObject object, final String key) {
    return object.has(key) ? object.getAsJsonArray(key) : new JsonArray();
  }

  private static long number(final JsonObject object, final String key, final long fallback) {
    return object.has(key) ? object.get(key).getAsLong() : fallback;
  }

  private static synchronized byte[] whitePng() {
    if(white == null) {
      final BufferedImage image = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
      image.setRGB(0, 0, 0xFFFFFFFF);

      try(final ByteArrayOutputStream out = new ByteArrayOutputStream()) {
        ImageIO.write(image, "png", out);
        white = out.toByteArray();
      } catch(final IOException e) {
        throw new UncheckedIOException(e);
      }
    }

    return white.clone();
  }

  /** Width and height from the PNG header, or null. Nothing is decoded. */
  @Nullable
  private static int[] pngSize(final byte[] data, final int start, final int length) {
    final byte[] signature = {(byte)0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A};

    if(length < 33 || !Arrays.equals(data, start, start + 8, signature, 0, 8)
      || data[start + 12] != 'I' || data[start + 13] != 'H' || data[start + 14] != 'D' || data[start + 15] != 'R') {
      return null;
    }

    final ByteBuffer b = ByteBuffer.wrap(data);
    return new int[] {b.getInt(start + 16), b.getInt(start + 20)};
  }

  /** Width and height from the first JPEG start-of-frame marker, or null. Nothing is decoded. */
  @Nullable
  private static int[] jpegSize(final byte[] data, final int start, final int length) {
    if(length < 4 || (data[start] & 0xFF) != 0xFF || (data[start + 1] & 0xFF) != 0xD8) {
      return null;
    }

    int i = 2;

    while(i + 4 <= length) {
      if((data[start + i] & 0xFF) != 0xFF) {
        return null;
      }

      while(i < length && (data[start + i] & 0xFF) == 0xFF) {
        i++;
      }

      if(i >= length) {
        return null;
      }

      final int marker = data[start + i++] & 0xFF;

      if(marker == 0xD8 || marker == 0x01 || marker >= 0xD0 && marker <= 0xD7) {
        continue;
      }

      if(i + 2 > length) {
        return null;
      }

      final int segment = (data[start + i] & 0xFF) << 8 | data[start + i + 1] & 0xFF;

      if(segment < 2 || i + segment > length) {
        return null;
      }

      if(marker >= 0xC0 && marker <= 0xCF && marker != 0xC4 && marker != 0xC8 && marker != 0xCC) {
        if(segment < 8) {
          return null;
        }

        final int height = (data[start + i + 3] & 0xFF) << 8 | data[start + i + 4] & 0xFF;
        final int width = (data[start + i + 5] & 0xFF) << 8 | data[start + i + 6] & 0xFF;
        return new int[] {width, height};
      }

      i += segment;
    }

    return null;
  }

  private static String sha256(final byte[] data) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
    } catch(final NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }
}
