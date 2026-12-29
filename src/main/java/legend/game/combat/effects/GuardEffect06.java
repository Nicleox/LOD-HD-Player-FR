package legend.game.combat.effects;

import legend.core.renderer.MeshObj;
import legend.core.renderer.QuadBuilder;
import legend.core.renderer.QueuedModelStandard;
import legend.core.gte.MV;
import legend.core.memory.Method;
import legend.core.renderer.Obj;
import legend.core.renderer.StreamingPolyBuffer;
import legend.core.renderer.VertexOrder;
import legend.game.combat.hd.HdEffects;
import legend.game.scripting.ScriptState;
import legend.core.renderer.Translucency;
import org.joml.Math;
import org.joml.Matrix4f;
import org.joml.Vector2f;
import org.joml.Vector3f;

import java.util.Arrays;

import static legend.core.GameEngine.GPU;
import static legend.core.GameEngine.RENDERER;
import static legend.game.combat.SEffe.transformWorldspaceToScreenspace;

public class GuardEffect06 implements Effect<EffectManagerParams.VoidType> {
  private static final GuardEffectMetrics04[] guardEffectMetrics_800fa76c = {
    new GuardEffectMetrics04(0, 0),
    new GuardEffectMetrics04(0, -1000),
    new GuardEffectMetrics04(600, -300),
    new GuardEffectMetrics04(500, 600),
    new GuardEffectMetrics04(0, 1000),
    new GuardEffectMetrics04(-500, -100),
    new GuardEffectMetrics04(0, -1000),
  };

  public int _00 = 1;
  public int _02;
  public short _04;

  private final MV transforms = new MV();
  private final Matrix4f lineTransforms = new Matrix4f();
  private StreamingPolyBuffer shieldBuffer;
  private Obj capsuleLine;

  @Override
  public void tick(final ScriptState<EffectManagerData6c<EffectManagerParams.VoidType>> state) {

  }

  @Override
  @Method(0x800d2810L)
  public void render(final ScriptState<EffectManagerData6c<EffectManagerParams.VoidType>> state) {
    final EffectManagerData6c<EffectManagerParams.VoidType> manager = state.innerStruct_00;

    final Vector3f translation = new Vector3f();
    final Vector2f[] pos = new Vector2f[7];

    Arrays.setAll(pos, i -> new Vector2f());

    this._02++;
    this._04 += 0x400;

    //LAB_800d2888
    GuardEffectMetrics04 guardEffectMetrics;
    float effectZ = 0;
    for(int i = 6; i >= 0; i--) {
      //LAB_800d289c
      guardEffectMetrics = guardEffectMetrics_800fa76c[i];
      translation.x = manager.params_10.trans_04.x + (i != 0 ? manager.params_10.scale_16.x * 0x1000 / 4 : 0);
      translation.y = manager.params_10.trans_04.y + guardEffectMetrics.y_02 * manager.params_10.scale_16.y;
      translation.z = manager.params_10.trans_04.z + guardEffectMetrics.z_00 * manager.params_10.scale_16.z;
      effectZ = transformWorldspaceToScreenspace(translation, pos[i]);
    }

    effectZ /= 4.0f;
    int r = java.lang.Math.clamp(manager.params_10.colour_1c.x - 1 << 8, 0, 0x8000) >>> 7;
    int g = java.lang.Math.clamp(manager.params_10.colour_1c.y - 1 << 8, 0, 0x8000) >>> 7;
    int b = java.lang.Math.clamp(manager.params_10.colour_1c.z - 1 << 8, 0, 0x8000) >>> 7;
    r = Math.min((r + g + b) / 3 * 2, 0xff);

    //LAB_800d2a80
    //LAB_800d2a9c
    float managerZ = manager.params_10.z_22;
    final float totalZ = effectZ + managerZ;
    if(totalZ >= 0xa0) {
      if(totalZ >= 0xffe) {
        managerZ = 0xffe - effectZ;
      }

      if(this.shieldBuffer == null) {
        this.shieldBuffer = new StreamingPolyBuffer("Guard effect", VertexOrder.TRIANGLES, Translucency.B_PLUS_F);
      }
      this.shieldBuffer.begin();
      final float cr = manager.params_10.colour_1c.x / 255.0f;
      final float cg = manager.params_10.colour_1c.y / 255.0f;
      final float cb = manager.params_10.colour_1c.z / 255.0f;
      final float centerShade = r / 255.0f;

      for(int i = 0; i < 5; i++) {
        //LAB_800d2bc0
        // Main part of shield effect
        this.shieldBuffer.vertex(pos[i + 1].x, pos[i + 1].y, 0.0f, 0.0f, 1.0f, cr, cg, cb);
        this.shieldBuffer.vertex(pos[i + 2].x, pos[i + 2].y, 0.0f, 1.0f, 1.0f, cr, cg, cb);
        this.shieldBuffer.vertex(pos[    0].x, pos[    0].y, 0.0f, 0.5f, 0.0f, centerShade, centerShade, centerShade);
      }

      final MeshObj obj = this.shieldBuffer.upload();
      if(obj != null) {
        this.transforms.transfer.set(GPU.getOffsetX(), GPU.getOffsetY(), (effectZ + managerZ) * 4.0f);
        final QueuedModelStandard queued = RENDERER.queueOrthoModel(obj, this.transforms, QueuedModelStandard.class)
          .vertices(0, this.shieldBuffer.vertexCount());
        if(HdEffects.isMath()) {
          queued.proceduralMode(HdEffects.PROC_RAY_SOFT);
        }
      }

      if(this.capsuleLine == null && HdEffects.isMath()) {
        this.capsuleLine = new QuadBuilder("Guard radiant line capsule")
          .pos(-0.5f, 0.0f, 0.0f)
          .size(1.0f, 1.0f)
          .monochrome(1.0f)
          .build();
      }

      //LAB_800d2c78
      int s6 = 0x1000;
      r = manager.params_10.colour_1c.x;
      g = manager.params_10.colour_1c.y;
      b = manager.params_10.colour_1c.z;
      final int stepR = r >>> 2;
      final int stepG = g >>> 2;
      final int stepB = b >>> 2;

      //LAB_800d2cfc
      int baseX = 0;
      for(int i = 0; i < 4; i++) {
        s6 = s6 + this._04 / 4;
        baseX = (int)(baseX + manager.params_10.scale_16.x * 0x1000 / 4);
        r = r - stepR;
        g = g - stepG;
        b = b - stepB;

        //LAB_800d2d4c
        for(int n = 1; n < 7; n++) {
          guardEffectMetrics = guardEffectMetrics_800fa76c[n];
          translation.x = baseX + manager.params_10.trans_04.x;
          translation.y = guardEffectMetrics.y_02 * manager.params_10.scale_16.y * s6 / 0x1000 + manager.params_10.trans_04.y;
          translation.z = guardEffectMetrics.z_00 * manager.params_10.scale_16.z * s6 / 0x1000 + manager.params_10.trans_04.z;
          effectZ = transformWorldspaceToScreenspace(translation, pos[n]) / 4.0f;
        }

        //LAB_800d2e20
        for(int n = 0; n < 5; n++) {
          //LAB_800d2ee8
          // Radiant lines of shield effect
          final float lr = r / 255.0f;
          final float lg = g / 255.0f;
          final float lb = b / 255.0f;
          final float lz = (effectZ + managerZ) * 4.0f;
          if(!HdEffects.isMath() || HdEffects.FOUR_WAY) {
            final QueuedModelStandard nativeLine = RENDERER.queueLine(this.lineTransforms, lz, pos[n + 1], pos[n + 2])
              .translucency(Translucency.B_PLUS_F)
              .colour(lr, lg, lb)
              .screenspaceOffset(GPU.getOffsetX(), GPU.getOffsetY());
            if(HdEffects.FOUR_WAY) {
              nativeLine.proceduralVariant(false);
            }
          }
          if(this.capsuleLine != null) {
            final QueuedModelStandard hdLine = RENDERER.queueLine(this.capsuleLine, this.lineTransforms, lz, pos[n + 1], pos[n + 2], 2.4f)
              .translucency(Translucency.B_PLUS_F)
              .colour(lr, lg, lb)
              .screenspaceOffset(GPU.getOffsetX(), GPU.getOffsetY())
              .proceduralMode(HdEffects.PROC_CAPSULE_STREAK);
            if(HdEffects.FOUR_WAY) {
              hdLine.proceduralVariant(true);
            }
          }
        }

        //LAB_800d2fa4
      }
    }
  }

  @Override
  public void destroy(final ScriptState<EffectManagerData6c<EffectManagerParams.VoidType>> state) {
    if(this.shieldBuffer != null) {
      this.shieldBuffer.delete();
      this.shieldBuffer = null;
    }
    if(this.capsuleLine != null) {
      this.capsuleLine.delete();
      this.capsuleLine = null;
    }
  }
}
