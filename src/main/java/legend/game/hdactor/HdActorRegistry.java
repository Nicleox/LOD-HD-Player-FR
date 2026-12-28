package legend.game.hdactor;

import legend.game.release.ReleaseRuntime;
import org.apache.logging.log4j.LogManager;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;

import static legend.game.hdactor.HdActorManifest.*;

/** One launch snapshot. Decode only the selected enemy or Dragoon form, sharing read-only geometry across battle slots. */
public final class HdActorRegistry {
  private static final org.apache.logging.log4j.Logger LOGGER = LogManager.getLogger(HdActorRegistry.class);
  private final Map<Integer, Candidate> actors = new HashMap<>();
  private final Map<String, Candidate> dragoons = new HashMap<>();

  public record Prop(Socket socket, HdActorGlb.Socket anchor, HdActorGlb.Asset mesh) { }
  public record Actor(HdActorManifest manifest, HdActorGlb.Asset mesh, String rig, List<Prop> props) { }

  /** Optional, independently validated identities for alternate animated models in effect packages. */
  public record Opening(int file, int parts, String sha256, String fingerprint) { }
  public record Scene(String form, int pack, int file, String sha256, String fingerprint, int parts, String archive, Opening normal, List<Integer> extraParts) {
    public Scene {
      if(extraParts == null || extraParts.isEmpty()) {
        extraParts = List.of();
      } else {
        require(parts >= 1 && parts <= 64 && extraParts.size() < parts, "extra_parts");
        final var sorted = new TreeSet<Integer>();
        for(final Integer extra : extraParts) {
          require(extra != null && extra >= 0 && extra < parts && sorted.add(extra), "extra_parts");
        }
        extraParts = List.copyOf(sorted);
      }
    }

    public Scene(final String form, final int pack, final int file, final String sha256, final String fingerprint, final int parts, final String archive) {
      this(form, pack, file, sha256, fingerprint, parts, archive, null, List.of());
    }

    public Scene(final String form, final int pack, final int file, final String sha256, final String fingerprint, final int parts, final String archive, final Opening normal) {
      this(form, pack, file, sha256, fingerprint, parts, archive, normal, List.of());
    }

    public int actorParts() {
      return this.parts - this.extraParts.size();
    }

    public long extraMask() {
      long mask = 0L;
      for(final int extra : this.extraParts) mask |= 1L << extra;
      return mask;
    }

    public long actorMask(final long sceneMask) {
      if(this.extraParts.isEmpty()) return sceneMask;
      final long extra = this.extraMask();
      long out = 0L;
      int actorIndex = 0;
      for(int sceneIndex = 0; sceneIndex < this.parts; sceneIndex++) {
        if((extra & (1L << sceneIndex)) != 0) continue;
        if((sceneMask & (1L << sceneIndex)) != 0) out |= 1L << actorIndex;
        actorIndex++;
      }
      if(this.parts < 64) out |= (sceneMask >>> this.parts) << actorIndex;
      return out;
    }

    public long sceneMask(final long actorMask) {
      if(this.extraParts.isEmpty()) return actorMask;
      final long extra = this.extraMask();
      long out = 0L;
      int actorIndex = 0;
      for(int sceneIndex = 0; sceneIndex < this.parts; sceneIndex++) {
        if((extra & (1L << sceneIndex)) != 0) continue;
        if((actorMask & (1L << actorIndex)) != 0) out |= 1L << sceneIndex;
        actorIndex++;
      }
      return out;
    }

    public int[] actorPartIndices() {
      final int[] indices = new int[this.actorParts()];
      final long extra = this.extraMask();
      int actorIndex = 0;
      for(int sceneIndex = 0; sceneIndex < this.parts; sceneIndex++) {
        if((extra & (1L << sceneIndex)) != 0) continue;
        indices[actorIndex++] = sceneIndex;
      }
      return indices;
    }
  }

  static List<Scene> scenes(final Path root, final HdActorManifest manifest) throws IOException {
    final Path file = root.resolve("dragoon-scenes.json");
    if(manifest.dragoon() == null || !Files.exists(file, LinkOption.NOFOLLOW_LINKS)) return List.of();
    final var config = json(read(file, 65536));
    keys(config, "scenes");
    final var result = new ArrayList<Scene>();
    final var seen = new HashSet<Integer>();
    for(final var value : config.getAsJsonArray("scenes")) {
      final var item = value.getAsJsonObject();
      keys(item, "package file sha256 fingerprint normal extra_parts");
      final int pack = integer(item.get("package"), 0, 999999);
      final String hash = string(item, "sha256");
      final String fingerprint = string(item, "fingerprint");
      require(seen.add(pack) && hash.matches("[0-9a-f]{64}") && fingerprint.matches("[0-9a-f]{64}"), "scene identity");
      final int index = integer(item.get("file"), 0, 65535);
      Opening opening = null;
      if(item.has("normal")) {
        final var normal = item.getAsJsonObject("normal");
        keys(normal, "file parts sha256 fingerprint");
        opening = new Opening(integer(normal.get("file"), 0, 65535), integer(normal.get("parts"), 1, 64),
          string(normal, "sha256"), string(normal, "fingerprint"));
        require(opening.file() != index && opening.sha256().matches("[0-9a-f]{64}")
          && opening.fingerprint().matches("[0-9a-f]{64}"), "normal scene identity");
      }
      List<Integer> extraParts = List.of();
      if(item.has("extra_parts")) {
        final var raw = item.get("extra_parts");
        require(raw.isJsonArray(), "extra_parts");
        final var arr = raw.getAsJsonArray();
        final int sceneParts = manifest.parts() + arr.size();
        require(sceneParts <= 64, "extra_parts");
        final var extras = new TreeSet<Integer>();
        for(final var entry : arr) {
          require(extras.add(integer(entry, 0, sceneParts - 1)), "duplicate extra_part");
        }
        extraParts = List.copyOf(extras);
      }
      result.add(new Scene(manifest.dragoon(), pack, index, hash, fingerprint, manifest.parts() + extraParts.size(), manifest.archiveSha(), opening, extraParts));
    }
    return List.copyOf(result);
  }

  public Scene scene(final Path directory, final Path model) {
    Scene match = null;
    for(final var candidate : this.dragoons.values()) {
      if(candidate == null) continue;
      for(final Scene scene : candidate.scenes) {
        if(!directory.endsWith(Path.of("SECT", "DRGN0.BIN", Integer.toString(scene.pack())))) continue;
        final String normal = scene.form().equals("divine") ? "dart" : scene.form();
        if(!model.endsWith(Path.of("characters", normal, "models", "combat"))
          && !model.endsWith(Path.of("characters", scene.form(), "models", "dragoon"))) continue;
        if(match != null) return null;
        match = scene;
      }
    }
    return match;
  }

  private static final class Candidate {
    final Path root;
    final HdActorManifest manifest;
    List<Scene> scenes = List.of();
    private java.lang.ref.SoftReference<Actor> cached = new java.lang.ref.SoftReference<>(null);

    Candidate(final Path path) throws IOException {
      this.root = path;
      this.manifest = parse(read(path.resolve("actor.json"), 65536));
      try {
        this.scenes = scenes(path, this.manifest);
      } catch(final IOException | RuntimeException invalid) {
        LOGGER.warn("Keeping native effect models for {}", this.manifest.id(), invalid);
      }
    }

    private HdActorGlb.Asset load(final FileRef file) throws IOException {
      return HdActorGlb.read(file.verified(this.root, (int)HdActorGlb.MAX_FILE_BYTES), file.name());
    }

    synchronized Actor resolve() throws IOException {
      final Actor old = this.cached.get();
      if(old != null) return old;
      final var m = this.manifest;
      final var rig = json(m.rig().verified(this.root, 262144));
      require(string(rig, "mode").equals(m.tier() + "_v1") && integer(rig.get("native_parts"), 1, 64) == m.parts(), "rig");
      final var mesh = this.load(m.mesh());
      require(!mesh.joints().isEmpty(), "skin");
      for(final int primitive : m.groups().keySet()) require(primitive < mesh.primitives().size(), "primitive");
      // Each name must pick out exactly one material that the body really draws with
      for(final String name : m.additiveMaterials()) {
        final var named = java.util.stream.IntStream.range(0, mesh.materials().size()).filter(i -> name.equals(mesh.materials().get(i).name())).toArray();
        require(named.length == 1 && mesh.primitives().stream().anyMatch(p -> p.materialIndex() == named[0]), "additive material " + name);
      }
      final var props = new ArrayList<Prop>();
      final var assets = new HashMap<FileRef, HdActorGlb.Asset>();
      for(final var s : m.sockets()) {
        final var matches = mesh.sockets().stream().filter(a -> a.name().equals(s.name())).toList();
        require(matches.size() == 1 && matches.getFirst().joint() >= 0 &&
          mesh.joints().get(matches.getFirst().joint()).name().equals(s.joint()), "socket joint");
        if(!assets.containsKey(s.prop())) assets.put(s.prop(), this.load(s.prop()));
        final var prop = assets.get(s.prop());
        require(prop.joints().isEmpty(), "rigid prop");
        props.add(new Prop(s, matches.getFirst(), prop));
      }
      final var actor = new Actor(m, mesh, rig.toString(), List.copyOf(props));
      this.cached = new java.lang.ref.SoftReference<>(actor);
      return actor;
    }
  }

  public static HdActorRegistry forLaunch() {
    return forLaunch(ReleaseRuntime.actorFolders());
  }

  public static HdActorRegistry forLaunch(final List<Path> releaseFolders) {
    final var registry = new HdActorRegistry();
    if(releaseFolders != null) {
      registry.scan(releaseFolders);
      return registry;
    }
    final String catalog = System.getProperty("hd.actors.catalog", "");
    if(!catalog.isBlank()) registry.scan(Arrays.stream(catalog.split(java.io.File.pathSeparator)).map(Path::of).toList());
    final String dir = System.getProperty("hd.actors.dir", "");
    if(!dir.isBlank()) {
      try(var children = Files.list(Path.of(dir))) {
        registry.scan(children.filter(Files::isDirectory).sorted().limit(1024).toList());
      } catch(final IOException | RuntimeException error) {
        LOGGER.warn("Cannot enumerate battle overrides", error);
      }
    }
    return registry;
  }

  void scan(final List<Path> folders) {
    final var layer = new HashMap<Integer, Candidate>();
    final var dragoonLayer = new HashMap<String, Candidate>();
    for(final var folder : folders) {
      try {
        if(!Files.isDirectory(folder, LinkOption.NOFOLLOW_LINKS) || Files.readAttributes(folder,
            java.nio.file.attribute.BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS).isOther()) continue;
        final var candidate = new Candidate(folder);
        final String form = candidate.manifest.dragoon();
        if(form == null) {
          add(layer, candidate.manifest.monsterId(), candidate);
        } else {
          add(dragoonLayer, form, candidate);
        }
      } catch(final IOException | RuntimeException error) {
        LOGGER.warn("Ignoring invalid battle actor {}", folder, error);
      }
    }
    this.actors.putAll(layer);
    this.dragoons.putAll(dragoonLayer);
  }

  /** Two folders of one layer with the same target keep the original model */
  private static <K> void add(final Map<K, Candidate> layer, final K key, final Candidate candidate) {
    if(layer.containsKey(key)) {
      LOGGER.warn("Ambiguous battle actor {}, keeping native", key);
      layer.put(key, null);
    } else {
      layer.put(key, candidate);
    }
  }

  public boolean hasBattleActors() {
    return !this.actors.isEmpty();
  }

  public boolean hasDragoonActors() {
    return !this.dragoons.isEmpty();
  }

  public Actor battle(final int id) throws IOException {
    return resolve(this.actors, id);
  }

  /** The actor for a Dragoon form such as {@code lavitz} or {@code divine}, or null when none is configured */
  public Actor dragoon(final String form) throws IOException {
    return resolve(this.dragoons, form);
  }

  private static <K> Actor resolve(final Map<K, Candidate> map, final K key) throws IOException {
    if(!map.containsKey(key)) return null;
    final var candidate = map.get(key);
    if(candidate == null) throw new IOException("Ambiguous actor");
    return candidate.resolve();
  }
}
