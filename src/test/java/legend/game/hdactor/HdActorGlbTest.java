package legend.game.hdactor;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The {@code .glb} reader, on small files made here. The real boss models are not public and are checked outside the tests. */
class HdActorGlbTest {
  /** Builds a GLB: accessors and buffer views are appended as data is added. */
  private static final class Glb {
    final JsonObject json = new JsonObject();
    private final ByteArrayOutputStream bin = new ByteArrayOutputStream();

    Glb() {
      for(final String key : new String[] {"bufferViews", "accessors", "nodes", "meshes", "materials", "textures", "images", "skins", "animations"}) {
        this.json.add(key, new JsonArray());
      }
    }

    int view(final byte[] data) {
      while(this.bin.size() % 4 != 0) {
        this.bin.write(0);
      }

      final JsonObject view = new JsonObject();
      view.addProperty("buffer", 0);
      view.addProperty("byteOffset", this.bin.size());
      view.addProperty("byteLength", data.length);
      this.bin.writeBytes(data);
      this.array("bufferViews").add(view);
      return this.array("bufferViews").size() - 1;
    }

    int accessor(final byte[] data, final int component, final String type, final int count) {
      final JsonObject accessor = new JsonObject();
      accessor.addProperty("bufferView", this.view(data));
      accessor.addProperty("componentType", component);
      accessor.addProperty("type", type);
      accessor.addProperty("count", count);
      this.array("accessors").add(accessor);
      return this.array("accessors").size() - 1;
    }

    int floats(final String type, final int width, final float... values) {
      final ByteBuffer out = ByteBuffer.allocate(values.length * 4).order(ByteOrder.LITTLE_ENDIAN);

      for(final float value : values) {
        out.putFloat(value);
      }

      return this.accessor(out.array(), 5126, type, values.length / width);
    }

    int shorts(final String type, final int width, final int... values) {
      final ByteBuffer out = ByteBuffer.allocate(values.length * 2).order(ByteOrder.LITTLE_ENDIAN);

      for(final int value : values) {
        out.putShort((short)value);
      }

      return this.accessor(out.array(), 5123, type, values.length / width);
    }

    JsonArray array(final String key) {
      return this.json.getAsJsonArray(key);
    }

    int add(final String key, final JsonObject object) {
      this.array(key).add(object);
      return this.array(key).size() - 1;
    }

    byte[] bytes() {
      final JsonObject buffer = new JsonObject();
      buffer.addProperty("byteLength", this.bin.size());
      final JsonArray buffers = new JsonArray();
      buffers.add(buffer);
      this.json.add("buffers", buffers);
      return container(this.json.toString(), this.bin.toByteArray());
    }
  }

  private static byte[] container(final String json, final byte[] bin) {
    final byte[] text = json.getBytes(StandardCharsets.UTF_8);
    final int jsonLength = (text.length + 3) & ~3;
    final int binLength = (bin.length + 3) & ~3;
    final ByteBuffer out = ByteBuffer.allocate(28 + jsonLength + binLength).order(ByteOrder.LITTLE_ENDIAN);
    out.putInt(0x46546C67).putInt(2).putInt(out.capacity());
    out.putInt(jsonLength).putInt(0x4E4F534A).put(text);

    for(int i = text.length; i < jsonLength; i++) {
      out.put((byte)' ');
    }

    out.putInt(binLength).putInt(0x004E4942).put(bin);
    return out.array();
  }

  private static JsonObject object(final Object... pairs) {
    final JsonObject out = new JsonObject();

    for(int i = 0; i < pairs.length; i += 2) {
      final String key = (String)pairs[i];

      if(pairs[i + 1] instanceof Number number) {
        out.addProperty(key, number);
      } else if(pairs[i + 1] instanceof String text) {
        out.addProperty(key, text);
      } else {
        out.add(key, (com.google.gson.JsonElement)pairs[i + 1]);
      }
    }

    return out;
  }

  private static JsonArray list(final Object... values) {
    final JsonArray out = new JsonArray();

    for(final Object value : values) {
      if(value instanceof Number number) {
        out.add(number);
      } else {
        out.add((com.google.gson.JsonElement)value);
      }
    }

    return out;
  }

  private static byte[] png(final int width, final int height) throws IOException {
    final var out = new ByteArrayOutputStream();
    ImageIO.write(new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB), "png", out);
    return out.toByteArray();
  }

  private static int image(final Glb glb, final byte[] data) {
    final int image = glb.add("images", object("bufferView", glb.view(data), "mimeType", "image/png"));
    return glb.add("textures", object("source", image));
  }

  /** A triangle facing +Z with u along +X and v down, weighted to {@code joint} when there is a skin. */
  private static JsonObject triangle(final Glb glb, final int joints) {
    final JsonObject attributes = object(
      "POSITION", glb.floats("VEC3", 3, 0, 0, 0, 1, 0, 0, 0, 1, 0),
      "NORMAL", glb.floats("VEC3", 3, 0, 0, 1, 0, 0, 1, 0, 0, 1),
      "TEXCOORD_0", glb.floats("VEC2", 2, 0, 1, 1, 1, 0, 0));

    if(joints > 0) {
      final int last = joints - 1;
      attributes.addProperty("JOINTS_0", glb.shorts("VEC4", 4, last, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0));
      attributes.addProperty("WEIGHTS_0", glb.floats("VEC4", 4, 1, 0, 0, 0, 0.5f, 0.5005f, 0, 0, 1, 0, 0, 0));
    }

    return object("attributes", attributes, "indices", glb.shorts("SCALAR", 1, 0, 1, 2));
  }

  /** A model with a chain of joints (node 0 is the root joint, node i the child of node i - 1) and one mesh node. */
  private static Glb model(final int joints) {
    final Glb glb = new Glb();

    for(int j = 0; j < joints; j++) {
      final JsonObject node = object("name", "joint" + j, "translation", list(0, 1, 0));

      if(j + 1 < joints) {
        node.add("children", list(j + 1));
      }

      glb.add("nodes", node);
    }

    final JsonObject mesh = object("name", "body", "primitives", list(triangle(glb, joints)));
    final JsonObject node = object("mesh", glb.add("meshes", mesh));

    if(joints > 0) {
      node.addProperty("skin", 0);
      final JsonArray order = new JsonArray();

      for(int j = 0; j < joints; j++) {
        order.add(j);
      }

      glb.add("skins", object("joints", order));
    }

    glb.add("nodes", node);
    return glb;
  }

  static byte[] fixture() {
    return model(1).bytes();
  }

  /**
   * As {@link #fixture}, with one material per name (null for a material without a name). The first {@code drawn} materials get a triangle each;
   * any others are used by nothing.
   */
  static byte[] materialFixture(final int drawn, final String... names) {
    final Glb glb = model(1);
    for(final String name : names) {
      glb.add("materials", name == null ? object() : object("name", name));
    }
    final var primitives = glb.array("meshes").get(0).getAsJsonObject().getAsJsonArray("primitives");
    for(int i = 0; i < drawn; i++) {
      if(i > 0) primitives.add(triangle(glb, 1));
      primitives.get(i).getAsJsonObject().addProperty("material", i);
    }
    return glb.bytes();
  }

  @Test
  void materialsKeepTheirNamesAndBlendingStaysRefused() throws IOException {
    final var materials = HdActorGlb.read(materialFixture(2, "membrane", null), "test.glb").materials();
    assertEquals("membrane", materials.get(0).name());
    assertNull(materials.get(1).name());
    assertNull(read(model(1)).materials().get(0).name());
    assertTrue(refused(1, glb -> {
      glb.add("materials", object("name", "membrane", "alphaMode", "BLEND"));
      primitive(glb).addProperty("material", 0);
    }).contains("BLEND"));
  }

  private static HdActorGlb.Asset read(final Glb glb) throws IOException {
    return HdActorGlb.read(glb.bytes(), "test.glb");
  }

  private static String refused(final int joints, final Consumer<Glb> damage) {
    final Glb glb = model(joints);
    damage.accept(glb);
    return assertThrows(IOException.class, () -> read(glb)).getMessage();
  }

  private static JsonObject primitive(final Glb glb) {
    return glb.array("meshes").get(0).getAsJsonObject().getAsJsonArray("primitives").get(0).getAsJsonObject();
  }

  @Test
  void sharedImageUsesOneAllocation() throws IOException {
    final Glb glb = model(1);
    final int texture = image(glb, png(8, 8));
    for(int i = 0; i < 256; i++) {
      glb.add("materials", object("normalTexture", object("index", texture)));
    }
    final var materials = read(glb).materials();
    for(int i = 1; i < 256; i++) {
      org.junit.jupiter.api.Assertions.assertSame(materials.get(0).normal(), materials.get(i).normal());
    }
  }

  @Test
  void singularSocketAncestorRefused() {
    assertTrue(refused(2, glb -> {
      glb.array("nodes").get(0).getAsJsonObject().add("scale", list(1, 0, 1));
      final int socket = glb.add("nodes", object("name", "socket_weapon"));
      glb.array("nodes").get(1).getAsJsonObject().add("children", list(socket));
    }).contains("singular socket"));
  }

  @Test
  void zeroOneTwentyTwoAndNinetySixJointsAreAccepted() throws IOException {
    final var rigid = read(model(0));
    assertEquals(0, rigid.joints().size());
    assertNull(rigid.primitives().get(0).joints4());
    assertNull(rigid.primitives().get(0).weights4());

    for(final int joints : new int[] {1, 22, 96}) {
      final var asset = read(model(joints));
      assertEquals(joints, asset.joints().size());
      assertEquals(joints - 1, asset.primitives().get(0).joints4()[0]);
      assertEquals(joints == 1 ? -1 : joints - 2, asset.joints().get(joints - 1).parent());
      // the rest position of the last joint of the chain
      assertEquals(joints, asset.joints().get(joints - 1).restWorld()[13], 1.0e-6);
    }
  }

  @Test
  void ninetySevenJointsAreRefused() {
    final var glb = model(97);
    assertTrue(assertThrows(IOException.class, () -> read(glb)).getMessage().contains("97 joints"));
  }

  @Test
  void weightsNearOneAreNormalisedAndFurtherOffAreRefused() throws IOException {
    final float[] weights = read(model(2)).primitives().get(0).weights4();
    assertEquals(1.0f, weights[4] + weights[5], 1.0e-6f);

    assertTrue(refused(2, glb -> primitive(glb).getAsJsonObject("attributes")
      .addProperty("WEIGHTS_0", glb.floats("VEC4", 4, 1, 0, 0, 0, 0.5f, 0.6f, 0, 0, 1, 0, 0, 0))).contains("sum to"));
  }

  @Test
  void twoPrimitivesWithTheirOwnMaterialsAndMaps() throws IOException {
    final Glb glb = model(1);
    final byte[] base = png(2, 2);
    final byte[] normal = png(3, 1);
    final byte[] mr = png(4, 1);
    final byte[] emissive = png(5, 1);
    glb.add("materials", object(
      "pbrMetallicRoughness", object("baseColorTexture", object("index", image(glb, base)), "metallicRoughnessTexture", object("index", image(glb, mr)), "metallicFactor", 0.25, "roughnessFactor", 0.5),
      "normalTexture", object("index", image(glb, normal), "scale", 0.75),
      "emissiveTexture", object("index", image(glb, emissive)),
      "emissiveFactor", list(1, 0.5, 0),
      "alphaMode", "MASK",
      "alphaCutoff", 0.25));
    primitive(glb).addProperty("material", 0);
    glb.array("meshes").get(0).getAsJsonObject().getAsJsonArray("primitives").add(triangle(glb, 1));

    final var asset = read(glb);
    assertEquals(2, asset.primitives().size());
    assertEquals(2, asset.materials().size());
    assertEquals("body", asset.primitives().get(1).meshName());
    assertEquals(0, asset.primitives().get(0).materialIndex());
    assertEquals(1, asset.primitives().get(1).materialIndex());

    final var full = asset.materials().get(0);
    assertArrayEquals(base, full.baseColor());
    assertArrayEquals(normal, full.normal());
    assertArrayEquals(mr, full.metallicRoughness());
    assertArrayEquals(emissive, full.emissive());
    assertEquals(0.75f, full.normalScale());
    assertEquals(0.25f, full.metallicFactor());
    assertEquals(0.5f, full.roughnessFactor());
    assertArrayEquals(new float[] {1, 0.5f, 0}, full.emissiveFactor());
    assertEquals(HdActorGlb.AlphaMode.MASK, full.alphaMode());
    assertEquals(0.25f, full.alphaCutoff());

    final var fallback = asset.materials().get(1);
    assertNotNull(ImageIO.read(new java.io.ByteArrayInputStream(fallback.baseColor())));
    assertArrayEquals(new float[] {1, 1, 1, 1}, fallback.baseColorFactor());
    assertNull(fallback.normal());
    assertEquals(1.0f, fallback.metallicFactor());
  }

  @Test
  void missingTangentsAreGeneratedAndStoredOnesAreKept() throws IOException {
    final float[] generated = read(model(0)).primitives().get(0).tangents();

    for(int v = 0; v < 3; v++) {
      assertEquals(1.0f, generated[v * 4], 1.0e-6f);
      assertEquals(0.0f, generated[v * 4 + 1], 1.0e-6f);
      assertEquals(0.0f, generated[v * 4 + 2], 1.0e-6f);
      // u along +X, v down, normal +Z: the bitangent cross(n, t) * w must be +Y
      assertEquals(1.0f, generated[v * 4 + 3]);
    }

    final Glb glb = model(0);
    primitive(glb).getAsJsonObject("attributes").addProperty("TANGENT", glb.floats("VEC4", 4, 0, 1, 0, -1, 0, 1, 0, -1, 0, 1, 0, -1));
    assertArrayEquals(new float[] {0, 1, 0, -1, 0, 1, 0, -1, 0, 1, 0, -1}, read(glb).primitives().get(0).tangents());
  }

  @Test
  void tangentsStayFiniteForTrianglesWithoutUvAreaOrZeroNormals() {
    final float[] out = TangentGenerator.generate(new float[] {0, 0, 0, 0, 0, 0, 0, 0, 0}, new float[] {1, 0, 0, 0, 0, 0, 0, 1, 0}, new float[6], new int[] {0, 1, 2});

    for(int v = 0; v < 3; v++) {
      final float length = (float)Math.sqrt(out[v * 4] * out[v * 4] + out[v * 4 + 1] * out[v * 4 + 1] + out[v * 4 + 2] * out[v * 4 + 2]);
      assertEquals(1.0f, length, 1.0e-6f);
    }

    // at right angles to the normal
    assertEquals(0.0f, out[0], 1.0e-6f);
    assertEquals(0.0f, out[9], 1.0e-6f);
  }

  @Test
  void clipsSampleStepLinearAndRotationTheShortWay() throws IOException {
    final Glb glb = model(2);
    final int times = glb.floats("SCALAR", 1, 0, 1);
    final float half = (float)Math.sqrt(0.5);
    final int move = glb.floats("VEC3", 3, 0, 0, 0, 2, 4, 6);
    final int size = glb.floats("VEC3", 3, 1, 1, 1, 3, 3, 3);
    // the second key is written with the opposite sign: the sample must still take the quarter turn
    final int turn = glb.floats("VEC4", 4, 0, 0, 0, 1, 0, 0, -half, -half);
    glb.add("animations", object(
      "name", "wave",
      "samplers", list(object("input", times, "output", move), object("input", times, "output", turn), object("input", times, "output", size, "interpolation", "STEP")),
      "channels", list(
        object("sampler", 0, "target", object("node", 1, "path", "translation")),
        object("sampler", 1, "target", object("node", 0, "path", "rotation")),
        object("sampler", 2, "target", object("node", 0, "path", "scale")),
        object("sampler", 0, "target", object("node", 2, "path", "translation")))));

    final var clip = read(glb).clips().get(0);
    assertEquals("wave", clip.name());
    assertEquals(1.0f, clip.durationSec());
    // the channel on the mesh node is left out
    assertEquals(3, clip.channels().size());
    assertEquals(1, clip.channels().get(0).joint());
    assertArrayEquals(new float[] {1, 2, 3}, clip.channels().get(0).sample(0.5, new float[3]));
    assertArrayEquals(new float[] {0, 0, 0}, clip.channels().get(0).sample(-1, new float[3]));
    assertArrayEquals(new float[] {2, 4, 6}, clip.channels().get(0).sample(5, new float[3]));
    assertArrayEquals(new float[] {1, 1, 1}, clip.channels().get(2).sample(0.9, new float[3]));
    assertArrayEquals(new float[] {3, 3, 3}, clip.channels().get(2).sample(1, new float[3]));

    final float[] q = clip.channels().get(1).sample(0.5, new float[4]);
    assertEquals(Math.sin(Math.PI / 8), Math.abs(q[2]), 1.0e-6);
    assertEquals(Math.cos(Math.PI / 8), Math.abs(q[3]), 1.0e-6);
  }

  @Test
  void socketsRecordTheirJointAndOffset() throws IOException {
    final Glb glb = model(2);
    final int socket = glb.add("nodes", object("name", "socket_weapon", "translation", list(0, 0, 3)));
    glb.array("nodes").get(1).getAsJsonObject().add("children", list(socket));
    final var found = read(glb).sockets();
    assertEquals(1, found.size());
    assertEquals(1, found.get(0).joint());
    assertEquals(3, found.get(0).offset()[14], 1.0e-9);
    assertEquals(0, found.get(0).offset()[13], 1.0e-9);
  }

  @Test
  void optionalExtensionsAreIgnoredAndRequiredOnesRefused() throws IOException {
    final Glb glb = model(1);
    glb.json.add("extensionsUsed", stringList("KHR_materials_volume", "FB_ngon_encoding"));
    read(glb);

    assertTrue(refused(1, g -> g.json.add("extensionsRequired", stringList("KHR_draco_mesh_compression"))).contains("KHR_draco"));
  }

  private static JsonArray stringList(final String... values) {
    final JsonArray out = new JsonArray();
    Arrays.stream(values).forEach(out::add);
    return out;
  }

  @Test
  void externalFilesAreRefused() throws IOException {
    assertTrue(refused(1, glb -> glb.add("images", object("uri", "skin.png"))).contains("not embedded"));

    final String json = "{\"buffers\":[{\"byteLength\":4,\"uri\":\"a.bin\"}]}";
    assertTrue(assertThrows(IOException.class, () -> HdActorGlb.read(container(json, new byte[4]), "x.glb")).getMessage().contains("external buffer"));
  }

  @Test
  void malformedContainersAreRefused() {
    final byte[] good = model(1).bytes();

    for(final Consumer<ByteBuffer> damage : java.util.List.<Consumer<ByteBuffer>>of(
      b -> b.putInt(0, 0), b -> b.putInt(4, 1), b -> b.putInt(8, good.length + 4), b -> b.putInt(12, good.length), b -> b.putInt(16, 0))) {
      final byte[] bad = good.clone();
      damage.accept(ByteBuffer.wrap(bad).order(ByteOrder.LITTLE_ENDIAN));
      assertThrows(IOException.class, () -> HdActorGlb.read(bad, "bad.glb"));
    }

    assertThrows(IOException.class, () -> HdActorGlb.read(Arrays.copyOf(good, good.length - 8), "cut.glb"));
    assertThrows(IOException.class, () -> HdActorGlb.read(new byte[10], "tiny.glb"));
    assertThrows(IOException.class, () -> HdActorGlb.read(container("[1]", new byte[4]), "array.glb"));
  }

  @Test
  void damagedDataIsRefused() {
    assertTrue(refused(0, glb -> glb.array("nodes").get(0).getAsJsonObject().add("children", list(0))).contains("child"));

    assertTrue(refused(3, glb -> glb.array("nodes").get(2).getAsJsonObject().add("children", list(0))).contains("cycle"));

    assertTrue(refused(0, glb -> primitive(glb).addProperty("indices", glb.shorts("SCALAR", 1, 0, 1, 3))).contains("past the last vertex"));

    assertTrue(refused(0, glb -> primitive(glb).getAsJsonObject("attributes").addProperty("POSITION", glb.floats("VEC3", 3, 0, 0, 0, Float.NaN, 0, 0, 0, 1, 0)))
      .contains("not finite"));

    assertTrue(refused(0, glb -> glb.array("accessors").get(0).getAsJsonObject().addProperty("count", 4000)).contains("outside its buffer view"));

    assertTrue(refused(0, glb -> glb.array("bufferViews").get(0).getAsJsonObject().addProperty("byteLength", 1 << 30)).contains("outside the data"));

    assertTrue(refused(1, glb -> primitive(glb).getAsJsonObject("attributes").addProperty("JOINTS_0", glb.shorts("VEC4", 4, 1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0)))
      .contains("does not have"));

    assertTrue(refused(1, glb -> primitive(glb).getAsJsonObject("attributes").addProperty("JOINTS_1", 0)).contains("four influences"));

    assertTrue(refused(1, glb -> primitive(glb).getAsJsonObject("attributes").remove("WEIGHTS_0")).contains("WEIGHTS_0"));
  }

  @Test
  void oversizedImagesAreRefused() throws IOException {
    final byte[] huge = png(2, 2);
    ByteBuffer.wrap(huge).putInt(16, HdActorGlb.MAX_TEXTURE_SIDE + 1);

    assertTrue(refused(0, glb -> {
      glb.add("materials", object("pbrMetallicRoughness", object("baseColorTexture", object("index", image(glb, huge)))));
      primitive(glb).addProperty("material", 0);
    }).contains("limit is 8192"));
  }
}
