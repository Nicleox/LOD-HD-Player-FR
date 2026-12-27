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

  private static final class Candidate {
    final Path root;
    final HdActorManifest manifest;
    private java.lang.ref.SoftReference<Actor> cached = new java.lang.ref.SoftReference<>(null);

    Candidate(final Path path) throws IOException {
      this.root = path;
      this.manifest = parse(read(path.resolve("actor.json"), 65536));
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
