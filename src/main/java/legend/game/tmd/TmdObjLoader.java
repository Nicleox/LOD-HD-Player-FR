package legend.game.tmd;

import legend.core.gte.MV;
import legend.core.gte.ModelPart10;
import legend.core.renderer.BufferUsage;
import legend.core.renderer.Mesh;
import legend.core.renderer.MeshObj;
import legend.core.renderer.Obj;
import legend.core.renderer.VertexOrder;
import legend.game.types.Model124;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;

import java.util.Arrays;
import java.util.Collections;

import static legend.core.GameEngine.RENDERER;

public final class TmdObjLoader {
  private TmdObjLoader() { }

  public static final int POS_SIZE = TmdCpuMesh.POS_SIZE;
  public static final int NORM_SIZE = TmdCpuMesh.NORM_SIZE;
  public static final int UV_SIZE = TmdCpuMesh.UV_SIZE;
  public static final int COLOUR_SIZE = TmdCpuMesh.COLOUR_SIZE;
  //TODO this isn't great, clut/tpage is only set per face, but we're uploading it per vertex
  public static final int TPAGE_SIZE = TmdCpuMesh.TPAGE_SIZE;
  public static final int CLUT_SIZE = TmdCpuMesh.CLUT_SIZE;
  public static final int FLAGS_SIZE = TmdCpuMesh.FLAGS_SIZE;

  public static final int VERTEX_SIZE = TmdCpuMesh.VERTEX_SIZE;

  public static final int LIT_FLAG = TmdCpuMesh.LIT_FLAG;
  public static final int TEXTURED_FLAG = TmdCpuMesh.TEXTURED_FLAG;
  public static final int COLOURED_FLAG = TmdCpuMesh.COLOURED_FLAG;
  public static final int TRANSLUCENT_FLAG = TmdCpuMesh.TRANSLUCENT_FLAG;
  /** Used for culling quads that are too close to the screen */
  public static final int QUAD_FLAG = TmdCpuMesh.QUAD_FLAG;

  public static Obj[] fromTmd(final String name, final Tmd tmd) {
    return fromTmd(name, tmd, 0);
  }

  public static Obj[] fromTmd(final String name, final Tmd tmd, final int specialFlags) {
    final Obj[] objs = new Obj[tmd.objTable.length];

    for(int objIndex = 0; objIndex < tmd.objTable.length; objIndex++) {
      objs[objIndex] = fromObjTable(name, tmd.objTable[objIndex], specialFlags);
    }

    return objs;
  }

  public static void fromModel(final String name, final Model124 model) {
    fromModel(name, model, 0, 0);
  }

  public static void fromModel(final String name, final Model124 model, final int textureWidth, final int textureHeight) {
    final TmdCpuMesh.Part[] hdParts = HdRigidParts.find(model.nativeModelSha256, model.modelParts_00.length);
    upload(name, model, hdParts != null ? hdParts : decode(model, textureWidth, textureHeight));
  }

  /** A hero, a villager or a monster: the player can ask for a rounder shape. Everything else keeps the edges it has on the disc. */
  public static void fromActor(final String name, final Model124 model) {
    fromActor(name, model, 0, 0);
  }

  public static void fromActor(final String name, final Model124 model, final int textureWidth, final int textureHeight) {
    final TmdCpuMesh.Part[] hdParts = HdRigidParts.find(model.nativeModelSha256, model.modelParts_00.length);
    if(hdParts != null) {
      upload(name, model, hdParts);
      return;
    }

    final TmdCpuMesh.Part[] parts = decode(model, textureWidth, textureHeight);
    upload(name, model, RoundedActors.wanted(model.nativeModelSha256) ? TmdSmoother.smooth(parts, poses(model), TmdSmoother.SEGMENTS) : parts);
  }

  private static TmdCpuMesh.Part[] decode(final Model124 model, final int textureWidth, final int textureHeight) {
    final TmdCpuMesh.Part[] parts = new TmdCpuMesh.Part[model.modelParts_00.length];
    Arrays.setAll(parts, i -> TmdCpuMesh.decode(model.modelParts_00[i].tmd_08, 0, textureWidth, textureHeight));
    return parts;
  }

  /** Where the first image of its animation puts each piece of a model that was just loaded */
  private static Matrix4fc[] poses(final Model124 model) {
    final Matrix4fc[] poses = new Matrix4fc[model.modelParts_00.length];
    Arrays.setAll(poses, i -> {
      final MV coord = model.modelParts_00[i].coord2_04.coord;
      return new Matrix4f(coord).setTranslation(coord.transfer);
    });
    return poses;
  }

  private static void upload(final String name, final Model124 model, final TmdCpuMesh.Part[] parts) {
    for(int i = 0; i < parts.length; i++) {
      final ModelPart10 part = model.modelParts_00[i];

      if(part.tmd_08.obj != null) {
        part.tmd_08.obj.delete();
      }

      part.tmd_08.obj = fromCpuMesh(name + " part " + i, parts[i]);
    }
  }

  public static MeshObj fromObjTable(final String name, final TmdObjTable1c objTable) {
    return fromObjTable(name, objTable, 0);
  }

  public static MeshObj fromObjTable(final String name, final TmdObjTable1c objTable, final int specialFlags) {
    return fromObjTable(name, objTable, specialFlags, 0, 0);
  }

  public static MeshObj fromObjTable(final String name, final TmdObjTable1c objTable, final int specialFlags, final int textureWidth, final int textureHeight) {
    return fromCpuMesh(name, TmdCpuMesh.decode(objTable, specialFlags, textureWidth, textureHeight));
  }

  public static MeshObj fromCpuMesh(final String name, final TmdCpuMesh.Part decoded) {
    final TmdObjLoaderMeshes tmdMeshes = decoded.meshes();
    final Mesh[] meshes = new Mesh[tmdMeshes.meshCount()];
    int meshIndex = 0;

    if(tmdMeshes.opaque != null) {
      meshes[meshIndex++] = createMesh(name + " (opaque)", tmdMeshes.opaque);
    }

    if(tmdMeshes.untexturedTranslucent != null) {
      meshes[meshIndex++] = createMesh(name + " (untextured translucent)", tmdMeshes.untexturedTranslucent);
    }

    for(int i = 0; i < tmdMeshes.translucent.length; i++) {
      meshes[meshIndex++] = createMesh(name + " (" + tmdMeshes.translucent[i].translucency + ')', tmdMeshes.translucent[i]);
    }

    final Mesh[] reversed = new Mesh[meshes.length];
    Arrays.setAll(reversed, i -> meshes[meshes.length - i - 1]);
    final CurvedVertices[] curved = tmdMeshes.all().stream().map(mesh -> mesh.curved).toArray(CurvedVertices[]::new);
    Collections.reverse(Arrays.asList(curved));
    return new TmdMeshObj(name, reversed, curved, decoded.backfaceCulling());
  }

  private static Mesh createMesh(final String name, final TmdObjLoaderMesh tmdMesh) {
    final Mesh mesh = RENDERER.api().makeMesh(name, VertexOrder.TRIANGLES_ADJACENCY, tmdMesh.vertices, tmdMesh.indices, tmdMesh.textured, tmdMesh.translucent, tmdMesh.translucency, BufferUsage.STATIC);

    mesh.attribute(0, 0L, POS_SIZE, VERTEX_SIZE);

    int meshIndex = 1;
    int meshOffset = POS_SIZE;

    mesh.attribute(meshIndex, meshOffset, NORM_SIZE, VERTEX_SIZE);
    meshIndex++;
    meshOffset += NORM_SIZE;

    mesh.attribute(meshIndex, meshOffset, UV_SIZE, VERTEX_SIZE);
    meshIndex++;
    meshOffset += UV_SIZE;

    mesh.attribute(meshIndex, meshOffset, TPAGE_SIZE, VERTEX_SIZE);
    meshIndex++;
    meshOffset += TPAGE_SIZE;

    mesh.attribute(meshIndex, meshOffset, CLUT_SIZE, VERTEX_SIZE);
    meshIndex++;
    meshOffset += CLUT_SIZE;

    mesh.attribute(meshIndex, meshOffset, COLOUR_SIZE, VERTEX_SIZE);
    meshIndex++;
    meshOffset += COLOUR_SIZE;

    mesh.attribute(meshIndex, meshOffset, FLAGS_SIZE, VERTEX_SIZE);
    return mesh;
  }
}
