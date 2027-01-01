package legend.game.tmd;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.zip.GZIPOutputStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HdRigidPartsTest {
  private static final String PERCHED_CROW = "fa2168f429328f5b6c3ad71c5895169472fc9ee5906a0a6b10e49ffd7be15a54";

  @AfterEach
  void nativeAgain() {
    HdRigidParts.activate(false);
  }

  /** The piece counts are those of the native models: a mismatch would silently draw the original. */
  @ParameterizedTest
  @CsvSource({
    PERCHED_CROW + ",32,40",
    "cf74c8c8663b9a4a84a755d93a33d6b33af042b459e0df9c8c8cccd57329a4f2,5,45",
    "c83b3524f449d58ed7e52d20d8df5dc6484034f9aea777c7e5e3235f63fa7d58,35,16",
    "1de18607fa01a25d937e27c7675fc5717e7fe34a4b2fbf30ebb7aa43bf937dee,20,8",
    "7600bd877cd0b33a76c16bb2526848d2c72395975f8d043b03b233a801503224,5,25",
    "b15086be4ebe124d5dae239346e1f02498db3d3acd8e650c3f0a500027303ecb,16,37",
    "f3379613df58e36bf569536b61a4ba13b3d5109ac9e0893ff8e17ecf68aecc3a,18,52",
  })
  void shippedShapesAreClosedLitAndSizedLikeTheirPieces(final String model, final int pieces, final float reach) {
    HdRigidParts.activate(true);
    final TmdCpuMesh.Part[] parts = HdRigidParts.find(model, pieces);
    assertNotNull(parts);

    for(final TmdCpuMesh.Part part : parts) {
      final TmdObjLoaderMesh mesh = part.meshes().opaque;
      assertEquals(1, part.meshes().meshCount());
      assertTrue(part.backfaceCulling());
      assertTrue(signedVolume(mesh) > 0, "faces must point outwards or culling hides them");

      for(int v = 0; v < mesh.vertices.length; v += TmdCpuMesh.VERTEX_SIZE) {
        for(int axis = 0; axis < 3; axis++) {
          assertTrue(Math.abs(mesh.vertices[v + axis]) <= reach, "a vertex left its piece");
        }
        final float x = mesh.vertices[v + 4];
        final float y = mesh.vertices[v + 5];
        final float z = mesh.vertices[v + 6];
        assertEquals(1.0f, Math.sqrt(x * x + y * y + z * z), 0.02f);
        assertEquals(TmdCpuMesh.LIT_FLAG | TmdCpuMesh.COLOURED_FLAG, mesh.vertices[v + TmdCpuMesh.VERTEX_SIZE - 1]);
      }
    }
  }

  @Test
  void nativePlayUnknownModelsAndOtherPieceCountsKeepTheOriginal() {
    assertNull(HdRigidParts.find(PERCHED_CROW, 32));

    HdRigidParts.activate(true);
    assertNull(HdRigidParts.find(null, 32));
    assertNull(HdRigidParts.find("0".repeat(64), 32));
    assertNull(HdRigidParts.find(PERCHED_CROW, 31));
  }

  @Test
  void aTriangleIsReadIntoTheRendererLayout() throws IOException {
    final TmdObjLoaderMesh mesh = HdRigidParts.read(new ByteArrayInputStream(file(3, 0, 1, 2)))[0].meshes().opaque;

    assertArrayEquals(new int[]{0, 0, 1, 1, 2, 2}, mesh.indices);
    assertArrayEquals(new float[]{1, 2, 3, 0, 0, -1, 0, 0, 0, 0, 0, 1, 0.2f, 0, 1, 5},
      java.util.Arrays.copyOf(mesh.vertices, TmdCpuMesh.VERTEX_SIZE), 0.001f);
  }

  @Test
  void damagedFilesAreRefused() throws IOException {
    final byte[] good = file(3, 0, 1, 2);
    assertThrows(IOException.class, () -> HdRigidParts.read(new ByteArrayInputStream(new byte[]{1, 2, 3})));
    assertThrows(IOException.class, () -> HdRigidParts.read(new ByteArrayInputStream(java.util.Arrays.copyOf(good, good.length / 2))));
    assertThrows(IOException.class, () -> HdRigidParts.read(new ByteArrayInputStream(file(3, 0, 1, 3))));
    assertThrows(IOException.class, () -> HdRigidParts.read(new ByteArrayInputStream(file(3, 0, 1))));
    assertThrows(IOException.class, () -> HdRigidParts.read(new ByteArrayInputStream(file(0))));
  }

  private static byte[] file(final int vertices, final int... indices) throws IOException {
    final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    try(final DataOutputStream out = new DataOutputStream(new GZIPOutputStream(bytes))) {
      out.writeInt(HdRigidParts.MAGIC);
      out.writeInt(HdRigidParts.VERSION);
      out.writeInt(1);
      out.writeInt(vertices);
      out.writeInt(indices.length);
      for(int i = 0; i < vertices; i++) {
        out.writeFloat(1 + i);
        out.writeFloat(2);
        out.writeFloat(3);
      }
      for(int i = 0; i < vertices; i++) {
        out.write(new byte[]{0, -127, 0});
      }
      for(int i = 0; i < vertices; i++) {
        out.write(new byte[]{(byte)255, 51, 0});
      }
      for(final int index : indices) {
        out.writeShort(index);
      }
    }
    return bytes.toByteArray();
  }

  private static double signedVolume(final TmdObjLoaderMesh mesh) {
    double volume = 0;
    for(int i = 0; i < mesh.indices.length; i += 6) {
      final int a = mesh.indices[i] * TmdCpuMesh.VERTEX_SIZE;
      final int b = mesh.indices[i + 2] * TmdCpuMesh.VERTEX_SIZE;
      final int c = mesh.indices[i + 4] * TmdCpuMesh.VERTEX_SIZE;
      final float[] v = mesh.vertices;
      volume += v[a] * (v[b + 1] * v[c + 2] - v[b + 2] * v[c + 1])
        + v[a + 1] * (v[b + 2] * v[c] - v[b] * v[c + 2])
        + v[a + 2] * (v[b] * v[c + 1] - v[b + 1] * v[c]);
    }
    return volume;
  }
}
