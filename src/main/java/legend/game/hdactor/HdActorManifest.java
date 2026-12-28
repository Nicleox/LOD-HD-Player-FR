package legend.game.hdactor;

import com.google.gson.*;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;

/**
 * Battle actor. File names are relative to a single actor directory. Version 1 targets an enemy by monster id and archive. Version 2 targets a party
 * member's Dragoon model by form name; {@code dragoon} is then set, {@code monsterId} is -1, {@code archive} is empty and {@code archiveSha} is the
 * SHA-256 of that form's original {@code characters/<form>/models/dragoon/32}.
 */
public record HdActorManifest(String id, String label, int monsterId, String archive, int parts,
    String fingerprint, String archiveSha, FileRef mesh, boolean pbr, boolean cull, String tier,
    FileRef rig, Map<Integer, Long> groups, long retained, List<Socket> sockets, List<String> additiveMaterials, String dragoon) {
  /** The ten Dragoon forms, named as the game's {@code characters} folders are */
  public static final List<String> DRAGOON_FORMS = List.of("dart", "divine", "lavitz", "albert", "shana", "miranda", "rose", "haschel", "meru", "kongol");

  public record Socket(String name, String joint, FileRef prop, long bit) { }

  public record FileRef(String name, String sha) {
    public FileRef {
      require(name.matches("[A-Za-z0-9_-][A-Za-z0-9_.-]{0,126}") && !name.endsWith("."), "file name");
      require(sha.matches("[0-9a-f]{64}"), "sha256");
    }

    byte[] verified(final Path root, final int limit) throws IOException {
      final byte[] bytes = read(root.resolve(this.name), limit);
      try {
        require(this.sha.equals(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))), this.name);
      } catch(final NoSuchAlgorithmException impossible) {
        throw new AssertionError(impossible);
      }
      return bytes;
    }
  }

  static byte[] read(final Path path, final int limit) throws IOException {
    if(!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) || Files.size(path) > limit) {
      throw new IOException("Missing, linked or oversized " + path.getFileName());
    }
    try(var in = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) {
      final byte[] data = in.readNBytes(limit + 1);
      require(data.length <= limit, "size");
      return data;
    }
  }

  static void require(final boolean valid, final String field) {
    if(!valid) throw new IllegalArgumentException("Invalid actor " + field);
  }

  static JsonObject json(final byte[] bytes) throws IOException {
    try(var in = new JsonReader(new StringReader(StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()))) {
      in.setStrictness(Strictness.STRICT);
      final var result = value(in, 0);
      require(result.isJsonObject() && in.peek() == JsonToken.END_DOCUMENT, "document");
      return result.getAsJsonObject();
    }
  }

  private static JsonElement value(final JsonReader in, final int depth) throws IOException {
    require(depth < 16, "depth");
    return switch(in.peek()) {
      case BEGIN_OBJECT -> {
        in.beginObject();
        final var object = new JsonObject();
        while(in.hasNext()) {
          final String key = in.nextName();
          require(!object.has(key), key);
          object.add(key, value(in, depth + 1));
        }
        in.endObject();
        yield object;
      }
      case BEGIN_ARRAY -> {
        final var array = new JsonArray();
        in.beginArray();
        while(in.hasNext()) array.add(value(in, depth + 1));
        in.endArray();
        yield array;
      }
      case STRING -> new JsonPrimitive(in.nextString());
      case NUMBER -> new JsonPrimitive(new java.math.BigDecimal(in.nextString()));
      case BOOLEAN -> new JsonPrimitive(in.nextBoolean());
      default -> throw new IOException("Unexpected actor value");
    };
  }

  static void keys(final JsonObject obj, final String names) {
    require(obj != null && Set.of(names.split(" ")).containsAll(obj.keySet()), "keys");
  }

  static String string(final JsonObject obj, final String key) {
    require(obj.has(key) && obj.get(key).getAsJsonPrimitive().isString(), key);
    final String s = obj.get(key).getAsString();
    require(!s.isBlank() && s.length() <= 128 && s.chars().noneMatch(Character::isISOControl), key);
    return s;
  }

  private static boolean flag(final JsonObject obj, final String key) {
    require(obj.has(key) && obj.get(key).getAsJsonPrimitive().isBoolean(), key);
    return obj.get(key).getAsBoolean();
  }

  static int integer(final JsonElement e, final int min, final int max) {
    require(e != null && e.getAsJsonPrimitive().isNumber(), "number");
    final var number = e.getAsBigDecimal();
    require(number.doubleValue() >= min && number.doubleValue() <= max, "range");
    return number.intValueExact();
  }

  static JsonArray optional(final JsonObject obj, final String key) {
    return obj.has(key) ? obj.getAsJsonArray(key) : new JsonArray();
  }

  private static long bits(final JsonArray values, final int parts) {
    long mask = 0;
    for(final var v : values) {
      final long bit = 1L << integer(v, 0, parts - 1);
      require((mask & bit) == 0, "duplicate bit");
      mask |= bit;
    }
    return mask;
  }

  public static HdActorManifest parse(final byte[] bytes) throws IOException {
    final var root = json(bytes);
    keys(root, "schema id label domain target mesh driver visibility_groups retained_native_parts sockets additive_materials");
    final String schema = string(root, "schema");
    require((schema.equals("lod-hd-actor-v1") || schema.equals("lod-hd-actor-v2")) && string(root, "domain").equals("battle"), "schema/domain");
    final boolean dragoon = schema.equals("lod-hd-actor-v2");
    final String id = string(root, "id");
    require(id.matches("[a-z0-9_-]+"), "id");
    final var target = root.getAsJsonObject("target");
    keys(target, dragoon ? "dragoon native_parts native_fingerprint native_model_sha256" : "archive monster_id native_parts native_fingerprint native_archive_sha256");
    final int parts = integer(target.get("native_parts"), 1, 64);
    final String form = dragoon ? string(target, "dragoon") : null;
    require(form == null || DRAGOON_FORMS.contains(form), "dragoon form");
    final String archive = dragoon ? "" : string(target, "archive");
    final String fingerprint = string(target, "native_fingerprint");
    final String sha = string(target, dragoon ? "native_model_sha256" : "native_archive_sha256");
    require((dragoon || archive.matches("[1-9][0-9]{0,5}")) && fingerprint.matches("[0-9a-f]{64}") && sha.matches("[0-9a-f]{64}"), "identity");
    final var mesh = root.getAsJsonObject("mesh");
    keys(mesh, "glb glb_sha256 pbr backface_culling");
    final var driver = root.getAsJsonObject("driver");
    keys(driver, "tier rig_file rig_sha256");
    final String tier = string(driver, "tier");
    require(Set.of("flat_parts", "live_rig").contains(tier), "tier");
    final long retained = bits(optional(root, "retained_native_parts"), parts);
    final var groups = new HashMap<Integer, Long>();
    for(final var item : optional(root, "visibility_groups")) {
      final var g = item.getAsJsonObject();
      keys(g, "primitive hide_when_all_bits");
      final long mask = bits(optional(g, "hide_when_all_bits"), parts);
      require(mask != 0 && groups.put(integer(g.get("primitive"), 0, 255), mask) == null, "visibility");
    }
    final var sockets = new ArrayList<Socket>();
    final var names = new HashSet<String>();
    long used = retained;
    for(final var item : optional(root, "sockets")) {
      final var s = item.getAsJsonObject();
      keys(s, "name joint prop_glb prop_sha256 native_part_bit");
      final long bit = 1L << integer(s.get("native_part_bit"), 0, parts - 1);
      require((used & bit) == 0 && names.add(string(s, "name")), "socket");
      used |= bit;
      sockets.add(new Socket(string(s, "name"), string(s, "joint"),
        new FileRef(string(s, "prop_glb"), string(s, "prop_sha256")), bit));
    }
    return new HdActorManifest(id, string(root, "label"), dragoon ? -1 : integer(target.get("monster_id"), 0, 65535), archive,
      parts, fingerprint, sha, new FileRef(string(mesh, "glb"), string(mesh, "glb_sha256")),
      flag(mesh, "pbr"), flag(mesh, "backface_culling"), tier,
      new FileRef(string(driver, "rig_file"), string(driver, "rig_sha256")), Map.copyOf(groups), retained, List.copyOf(sockets), materialNames(root), form);
  }

  /** The optional {@code additive_materials}: names of body materials to draw as added light. Empty without the key. */
  private static List<String> materialNames(final JsonObject root) {
    final String key = "additive_materials";
    if(!root.has(key)) return List.of();
    require(root.get(key).isJsonArray() && root.getAsJsonArray(key).size() <= HdActorGlb.MAX_MATERIALS, key);
    final var names = new LinkedHashSet<String>();
    for(final var item : root.getAsJsonArray(key)) {
      require(item.isJsonPrimitive() && item.getAsJsonPrimitive().isString(), key);
      final String name = item.getAsString();
      require(!name.isBlank() && name.length() <= 128 && name.chars().noneMatch(Character::isISOControl) && names.add(name), key);
    }
    return List.copyOf(names);
  }
}
