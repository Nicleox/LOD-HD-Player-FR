package legend.game.combat.particles;

import legend.core.renderer.QueuedModelStandard;
import legend.core.gte.MV;
import legend.game.combat.effects.EffectManagerData6c;
import legend.game.combat.effects.EffectManagerParams;
import legend.game.combat.hd.HdEffects;
import legend.game.combat.types.BattleObject;
import legend.game.scripting.ScriptState;
import legend.core.renderer.Translucency;
import org.joml.Vector2f;
import org.joml.Vector3f;

import javax.annotation.Nullable;

import static legend.core.GameEngine.GPU;
import static legend.core.GameEngine.RENDERER;
import static legend.game.combat.SEffe.FUN_800cfc20;

public class PixelParticle extends ParticleEffectData98 {
  private final MV mv = new MV();

  public PixelParticle(final ParticleManager manager, @Nullable final BattleObject parentBobj, final ParticleEffectData98Inner24 effectInner, final int type, final int count) {
    super(manager, parentBobj, effectInner, type, count);
  }

  @Override
  protected void init(final int flags) {

  }

  @Override
  protected void reinitInstanceType(final EffectManagerData6c<EffectManagerParams.ParticleType> manager, final ParticleEffectInstance94 inst) {

  }

  @Override
  public void render(final ScriptState<EffectManagerData6c<EffectManagerParams.ParticleType>> state) {
    final EffectManagerData6c<EffectManagerParams.ParticleType> manager = state.innerStruct_00;
    this.countFramesRendered_52++;

    //LAB_800fde38
    for(int i = 0; i < this.countParticleInstance_50; i++) {
      final ParticleEffectInstance94 inst = this.particleArray_68[i];

      if(inst.tick(manager)) {
        inst.beforeRender(manager);

        final Vector3f colour = new Vector3f();
        inst.tickAttributes(manager, colour);

        final Vector2f ref = new Vector2f();

        float z = FUN_800cfc20(inst.managerRotation_68, inst.managerTranslation_2c, inst.particlePosition_50, ref) / 4.0f;
        final float zCombined = z + manager.params_10.z_22;
        if(zCombined >= 0xa0) {
          if(zCombined >= 0xffe) {
            z = 0xffe - manager.params_10.z_22;
          }

          //LAB_800fdf44
          final float px = ref.x + GPU.getOffsetX();
          final float py = ref.y + GPU.getOffsetY();
          final float pz = (z + manager.params_10.z_22) * 4.0f;
          if(!HdEffects.isMath() || HdEffects.FOUR_WAY) {
            this.mv.identity();
            this.mv.transfer.set(px, py, pz);
            final QueuedModelStandard nativeDot = RENDERER.queueOrthoModel(RENDERER.opaqueQuad, this.mv, QueuedModelStandard.class)
              .translucency(Translucency.B_PLUS_F)
              .colour(colour);
            if(HdEffects.FOUR_WAY) {
              nativeDot.proceduralVariant(false);
            }
          }
          if(HdEffects.isMath()) {
            this.mv.identity();
            this.mv.m00 = 3.2f;
            this.mv.m11 = 3.2f;
            this.mv.transfer.set(px + 0.5f, py + 0.5f, pz);
            final QueuedModelStandard hdDot = RENDERER.queueOrthoModel(RENDERER.centredQuadOpaque, this.mv, QueuedModelStandard.class)
              .translucency(Translucency.B_PLUS_F)
              .colour(colour)
              .proceduralMode(HdEffects.PROC_BOKEH_DOT)
              .interpolateOrtho(this, inst);
            if(HdEffects.FOUR_WAY) {
              hdDot.proceduralVariant(true);
            }
          }
        }
      }
    }

    //LAB_800fdfe8
    if(this.scaleOrUseEffectAcceleration_6c) {
      this.effectAcceleration_70.mul(this.scaleParticleAcceleration_80);
    }

    //LAB_800fe044
  }
}
