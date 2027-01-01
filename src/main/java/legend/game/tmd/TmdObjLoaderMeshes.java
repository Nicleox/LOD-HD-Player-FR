package legend.game.tmd;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class TmdObjLoaderMeshes {
  public TmdObjLoaderMesh opaque;
  public TmdObjLoaderMesh untexturedTranslucent;
  public TmdObjLoaderMesh[] translucent;

  public int meshCount() {
    int meshCount = this.translucent.length;

    if(this.opaque != null) {
      meshCount++;
    }

    if(this.untexturedTranslucent != null) {
      meshCount++;
    }

    return meshCount;
  }

  /** In the order they are uploaded */
  public List<TmdObjLoaderMesh> all() {
    final List<TmdObjLoaderMesh> all = new ArrayList<>();
    if(this.opaque != null) {
      all.add(this.opaque);
    }
    if(this.untexturedTranslucent != null) {
      all.add(this.untexturedTranslucent);
    }
    all.addAll(Arrays.asList(this.translucent));
    return all;
  }
}
