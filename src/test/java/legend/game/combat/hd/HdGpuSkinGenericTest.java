package legend.game.combat.hd;

import legend.core.renderer.QueuedModelSkinned;
import legend.game.submap.fieldparty.FieldPartyRigSkin;
import org.joml.Matrix3f;
import org.junit.jupiter.api.Test;
import org.lwjgl.BufferUtils;

import java.nio.FloatBuffer;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Card skinning for any skinned body: input checks, the 24 and 28 float layouts, and the shader maths on a small enemy-sized palette. */
class HdGpuSkinGenericTest {
  private static final int VERTICES = 60;

  private final float[] base = new float[VERTICES * 16];
  private final float[] source = new float[VERTICES * 16];
  private final int[] indices = {0, 1, 2, 2, 1, VERTICES - 1};
  private final int[] influences = new int[VERTICES * 4];
  private final float[] weights = new float[VERTICES * 4];
  private final float[] tangents = new float[VERTICES * 4];

  private void fill(final int joints) {
    final Random random = new Random(11);

    for(int i = 0; i < this.base.length; i++) {
      this.base[i] = random.nextFloat();
      this.source[i] = random.nextFloat() * 200.0f - 100.0f;
    }

    for(int v = 0; v < VERTICES; v++) {
      final float nx = random.nextFloat() - 0.5f;
      final float ny = random.nextFloat() - 0.5f;
      final float nz = random.nextFloat() - 0.5f;
      final float length = (float)Math.sqrt(nx * nx + ny * ny + nz * nz);
      this.source[v * 16 + 4] = nx / length;
      this.source[v * 16 + 5] = ny / length;
      this.source[v * 16 + 6] = nz / length;
      float total = 0.0f;

      for(int k = 0; k < 4; k++) {
        this.influences[v * 4 + k] = random.nextInt(joints);
        this.weights[v * 4 + k] = 0.1f + random.nextFloat();
        total += this.weights[v * 4 + k];
        this.tangents[v * 4 + k] = v * 4 + k + 0.5f;
      }

      for(int k = 0; k < 4; k++) {
        this.weights[v * 4 + k] /= total;
      }
    }
  }

  private String reason(final int joints) {
    return HdGpuSkin.genericReason(joints, this.base, this.source, this.indices, this.influences, this.weights, this.tangents);
  }

  @Test
  void acceptsOneToNinetySixJoints() {
    this.fill(1);
    assertNull(this.reason(1));
    this.fill(96);
    assertNull(this.reason(96));
    assertNull(HdGpuSkin.genericReason(96, this.base, this.source, this.indices, this.influences, this.weights, null));
  }

  @Test
  void refusesBadInput() {
    this.fill(1);
    assertTrue(this.reason(0).contains("joints"));
    assertTrue(this.reason(97).contains("97"));
    assertTrue(HdGpuSkin.genericReason(1, this.base, new float[16], this.indices, this.influences, this.weights, null).contains("vertex arrays"));
    assertTrue(HdGpuSkin.genericReason(1, new float[17], new float[17], this.indices, this.influences, this.weights, null).contains("vertex arrays"));
    assertTrue(HdGpuSkin.genericReason(1, new float[0], new float[0], new int[0], new int[0], new float[0], null).contains("vertex arrays"));
    assertTrue(HdGpuSkin.genericReason(1, this.base, this.source, this.indices, new int[4], this.weights, null).contains("joint arrays"));
    assertTrue(HdGpuSkin.genericReason(1, this.base, this.source, this.indices, this.influences, new float[4], null).contains("joint arrays"));
    assertTrue(HdGpuSkin.genericReason(1, this.base, this.source, this.indices, this.influences, this.weights, new float[3]).contains("tangents"));
    assertTrue(HdGpuSkin.genericReason(1, this.base, this.source, new int[] {0, 1, VERTICES}, this.influences, this.weights, null).contains("vertex index"));
    this.influences[5] = 1;
    assertTrue(this.reason(1).contains("joint index"));
  }

  @Test
  void disabledOrUnusableMakesNothingAndTouchesNoGraphics() {
    this.fill(4);
    assertNull(HdGpuSkin.createGeneric("test", 4, this.base, this.source, this.indices, this.influences, this.weights, null, false));
    assertNull(HdGpuSkin.createGeneric("test", 97, this.base, this.source, this.indices, this.influences, this.weights, null, true));
  }

  @Test
  void withoutTangentsItIsByteForByteThePartyLayout() {
    this.fill(22);
    final float[] party = HdGpuSkin.build(this.base, this.source, VERTICES, this.influences, this.weights);
    assertArrayEquals(party, HdGpuSkin.buildGeneric(this.base, this.source, VERTICES, this.influences, this.weights, null));
  }

  @Test
  void tangentsAreAppendedAfterTheTwentyFour() {
    this.fill(22);
    final float[] party = HdGpuSkin.build(this.base, this.source, VERTICES, this.influences, this.weights);
    final float[] out = HdGpuSkin.buildGeneric(this.base, this.source, VERTICES, this.influences, this.weights, this.tangents);
    assertEquals(VERTICES * HdGpuSkin.STRIDE_TANGENT, out.length);

    for(int v = 0; v < VERTICES; v++) {
      for(int i = 0; i < HdGpuSkin.STRIDE; i++) {
        assertEquals(party[v * HdGpuSkin.STRIDE + i], out[v * HdGpuSkin.STRIDE_TANGENT + i]);
      }

      for(int i = 0; i < 4; i++) {
        assertEquals(this.tangents[v * 4 + i], out[v * HdGpuSkin.STRIDE_TANGENT + HdGpuSkin.STRIDE + i]);
      }
    }
  }

  @Test
  void theCardMatchesTheCpuKernelForAnEnemySizedRig() {
    final int joints = 22;
    this.fill(joints);
    final Random random = new Random(5);
    final float[] palette = new float[joints * QueuedModelSkinned.PALETTE_STRIDE];

    for(int j = 0; j < joints; j++) {
      final Matrix3f lin = new Matrix3f().rotateXYZ(random.nextFloat() * 3.0f, random.nextFloat() * 3.0f, random.nextFloat() * 3.0f).scale(0.5f + random.nextFloat());
      final Matrix3f normal = new Matrix3f(lin).invert().transpose();
      final int a = j * QueuedModelSkinned.PALETTE_STRIDE;

      for(int r = 0; r < 3; r++) {
        for(int c = 0; c < 3; c++) {
          palette[a + r * 4 + c] = lin.get(c, r);
          palette[a + 12 + r * 3 + c] = normal.get(c, r);
        }

        palette[a + r * 4 + 3] = random.nextFloat() * 100.0f - 50.0f;
      }
    }

    final FloatBuffer packed = BufferUtils.createFloatBuffer(QueuedModelSkinned.MAX_JOINTS * QueuedModelSkinned.VEC4_PER_JOINT * 4);
    QueuedModelSkinned.pack(palette, joints, packed);
    final float[] packedArray = new float[packed.remaining()];
    packed.get(packedArray);

    final float[] cpu = new float[VERTICES * 16];
    FieldPartyRigSkin.skinVertices(palette, this.source, this.influences, this.weights, VERTICES, cpu);

    final float[] card = HdGpuSkin.buildGeneric(this.base, this.source, VERTICES, this.influences, this.weights, this.tangents);
    final float[] outPos = new float[3];
    final float[] outNormal = new float[3];

    for(int v = 0; v < VERTICES; v++) {
      final int o = v * HdGpuSkin.STRIDE_TANGENT;
      final int[] joints4 = new int[4];
      final float[] weights4 = new float[4];

      for(int k = 0; k < 4; k++) {
        joints4[k] = (int)card[o + 16 + k];
        weights4[k] = card[o + 20 + k];
      }

      HdGpuSkin.shaderMath(packedArray, joints4, weights4, new float[] {card[o], card[o + 1], card[o + 2]}, new float[] {card[o + 4], card[o + 5], card[o + 6]}, outPos, outNormal);

      for(int i = 0; i < 3; i++) {
        assertEquals(cpu[v * 16 + i], outPos[i], 0.01f);
        assertEquals(cpu[v * 16 + 4 + i], outNormal[i], 1.0e-5f);
      }
    }
  }
}
