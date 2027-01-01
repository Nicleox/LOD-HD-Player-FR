package legend.game.tmd;

import legend.core.renderer.Mesh;
import legend.core.renderer.MeshObj;
import legend.core.renderer.Translucency;
import org.joml.Vector3f;

import javax.annotation.Nullable;

public class TmdMeshObj extends MeshObj {
  /** For each mesh, or null when it has the corners of the model on the disc */
  @Nullable
  private CurvedVertices[] curved;

  public TmdMeshObj(final String name, final Mesh[] meshes) {
    super(name, meshes);
  }

  public TmdMeshObj(final String name, final Mesh[] meshes, final boolean backfaceCulling) {
    super(name, meshes, backfaceCulling);
  }

  TmdMeshObj(final String name, final Mesh[] meshes, final CurvedVertices[] curved, final boolean backfaceCulling) {
    super(name, meshes, backfaceCulling);
    this.curved = curved;
  }

  /** Shows the new place of the vertices of the model, for the effects that move them one by one */
  public void followVertices(final Vector3f[] vertices) {
    for(int i = 0; i < this.meshes.length; i++) {
      final float[] target = this.meshes[i].vertices();
      if(this.curved != null && this.curved[i] != null) {
        this.curved[i].follow(vertices, target);
      } else {
        for(int offset = 0; offset < target.length; offset += TmdCpuMesh.VERTEX_SIZE) {
          final Vector3f vertex = vertices[(int)target[offset + 3]];
          target[offset] = vertex.x;
          target[offset + 1] = vertex.y;
          target[offset + 2] = vertex.z;
        }
      }
      this.meshes[i].update();
    }
  }

  @Override
  public boolean shouldRender(@Nullable final Translucency translucency) {
    // For untextured translucent faces, no translucency is defined in the TMD data and will be passed in at runtime via tmdGp0Tpage_1f8003ec
    return super.shouldRender(translucency) || translucency != null && this.translucencies.isEmpty();
  }

  @Override
  public boolean shouldRender(@Nullable final Translucency translucency, final int layer) {
    return super.shouldRender(translucency, layer) || translucency != null && this.translucencies.isEmpty();
  }
}
