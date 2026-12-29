package legend.game.combat.effects;

import legend.core.gte.MV;
import legend.core.memory.Method;
import legend.game.combat.hd.HdEffectSpriteLogger;
import legend.game.combat.hd.HdEffects;
import legend.game.scripting.ScriptState;
import org.joml.Vector3f;
import org.joml.Vector3i;

import java.util.Arrays;

import static legend.game.Graphics.tmdGp0Tpage_1f8003ec;
import static legend.game.Graphics.zOffset_1f8003e8;
import static legend.game.combat.SEffe.FUN_800e61e4;
import static legend.game.combat.SEffe.FUN_800e62a8;
import static legend.game.combat.SEffe.calculateEffectTransforms;
import static legend.game.combat.SEffe.renderBillboardSpriteEffect;
import static legend.game.combat.SEffe.renderTmdSpriteEffect;

public class SpriteWithTrailEffect30 implements Effect<EffectManagerParams.ColourType> {
  /**
   * <ul>
   *   <li>0x4 - use colour</li>
   *   <li>0x8 - use scale</li>
   * </ul>
   */
  public int colourAndScaleFlags_00;
  public int effectFlag_04;
  public int countCopies_08;
  public int countTransformSteps_0c;
  public int colourAndScaleTransformModifier_10;
  /** This value is always modified when indexing to remain within the range of count */
  public int translationIndexBase_14;
  public Vector3f[] instanceTranslations_18;
  public Sub subEffect_1c;

  public SpriteWithTrailEffect30(final int count) {
    this.countCopies_08 = count;
    if(count != 0) {
      this.instanceTranslations_18 = new Vector3f[count];
      Arrays.setAll(this.instanceTranslations_18, i -> new Vector3f());
    } else {
      this.instanceTranslations_18 = null;
    }
  }

  @Override
  @Method(0x801196bcL)
  public void tick(final ScriptState<EffectManagerData6c<EffectManagerParams.ColourType>> state) {
    final EffectManagerData6c<EffectManagerParams.ColourType> manager = state.innerStruct_00;

    if(this.countCopies_08 != 0) {
      final MV transformMatrix = new MV();
      calculateEffectTransforms(transformMatrix, manager);
      this.instanceTranslations_18[this.translationIndexBase_14 % this.countCopies_08].set(transformMatrix.transfer);
      this.translationIndexBase_14++;
    }

    //LAB_80119778
  }

  /** Some effects use CTMD render pipeline if type == 0x300_0000 */
  @Override
  @Method(0x80118e98L)
  public void render(final ScriptState<EffectManagerData6c<EffectManagerParams.ColourType>> state) {
    final EffectManagerData6c<EffectManagerParams.ColourType> manager = state.innerStruct_00;

    if(manager.params_10.flags_00 >= 0) { // No errors
      final MV transformMatrix = new MV();
      calculateEffectTransforms(transformMatrix, manager);

      final int type = this.effectFlag_04 & 0xff00_0000;
      if(type == 0x300_0000) {
        final TmdSpriteEffect10 sprite = (TmdSpriteEffect10)this.subEffect_1c;

        //LAB_80118f38
        if((manager.params_10.flags_00 & 0x4000_0000) != 0) {
          tmdGp0Tpage_1f8003ec = manager.params_10.flags_00 >>> 23 & 0x60;
        } else {
          //LAB_80118f5c
          tmdGp0Tpage_1f8003ec = sprite.tpage_10;
        }

        //LAB_80118f68
        zOffset_1f8003e8 = manager.params_10.z_22;

        if((manager.params_10.flags_00 & 0x40) == 0) {
          FUN_800e61e4((manager.params_10.colour_1c.x << 5) / (float)0x1000, (manager.params_10.colour_1c.y << 5) / (float)0x1000, (manager.params_10.colour_1c.z << 5) / (float)0x1000);
        }

        //LAB_80118f9c
        renderTmdSpriteEffect(sprite.tmd_08, sprite.tmd_08.getObj(), manager.params_10, transformMatrix);
      } else if(type == 0x400_0000) {
        final BillboardSpriteEffect0c sprite = (BillboardSpriteEffect0c)this.subEffect_1c;
        if(HdEffectSpriteLogger.ENABLED) {
          HdEffectSpriteLogger.setSource("SpriteWithTrailEffect30");
          try {
            renderBillboardSpriteEffect(sprite.metrics_04, manager.params_10, transformMatrix);
          } finally {
            HdEffectSpriteLogger.setSource(null);
          }
        } else {
          renderBillboardSpriteEffect(sprite.metrics_04, manager.params_10, transformMatrix);
        }
      }

      //LAB_80118fac
      if(this.countCopies_08 != 0) {
        final EffectManagerParams.ColourType effectParams = new EffectManagerParams.ColourType();
        final Vector3i colour = new Vector3i();
        final Vector3f stepScale = new Vector3f();

        //LAB_80118fc4
        effectParams.set(manager.params_10);

        final int combinedSteps = this.countCopies_08 * (this.countTransformSteps_0c + 1);
        if((this.colourAndScaleFlags_00 & 0x4) != 0) {
          final int brightness = this.colourAndScaleTransformModifier_10 - 0x1000;
          effectParams.r_28 = effectParams.colour_1c.x << 12;
          effectParams.g_2c = effectParams.colour_1c.y << 12;
          effectParams.b_30 = effectParams.colour_1c.z << 12;
          colour.x = effectParams.colour_1c.x * brightness / combinedSteps;
          colour.y = effectParams.colour_1c.y * brightness / combinedSteps;
          colour.z = effectParams.colour_1c.z * brightness / combinedSteps;
        }

        //LAB_801190a8
        if((this.colourAndScaleFlags_00 & 0x8) != 0) {
          final float scaleModifier = (this.colourAndScaleTransformModifier_10 - 0x1000) / (float)0x1000;
          stepScale.x = effectParams.scale_16.x * scaleModifier / combinedSteps;
          stepScale.y = effectParams.scale_16.y * scaleModifier / combinedSteps;
          stepScale.z = effectParams.scale_16.z * scaleModifier / combinedSteps;
        }

        //LAB_80119130
        //LAB_8011914c
        final boolean smoothTrail = HdEffects.proceduralPass() && this.countCopies_08 >= 3 && this.translationIndexBase_14 >= 3;
        final Vector3f headOrigin = new Vector3f(transformMatrix.transfer);
        final Vector3f prevPoint = new Vector3f(headOrigin);
        final int totalAvailable = Math.min(this.countCopies_08, this.translationIndexBase_14);
        for(int i = 1; i < this.countCopies_08 && i < this.translationIndexBase_14; i++) {
          final Vector3f instTranslation = this.instanceTranslations_18[(this.translationIndexBase_14 - i - 1) % this.countCopies_08];
          final Vector3f p0 = i <= 1 ? headOrigin : this.instanceTranslations_18[(this.translationIndexBase_14 - i + 1) % this.countCopies_08];
          final Vector3f p1 = prevPoint;
          final Vector3f p2 = instTranslation;
          final Vector3f p3 = (i + 1 < totalAvailable)
            ? this.instanceTranslations_18[(this.translationIndexBase_14 - i - 2) % this.countCopies_08]
            : p2;

          final int steps = this.countTransformSteps_0c + 1;
          final float stepX = (instTranslation.x - prevPoint.x) / steps;
          final float stepY = (instTranslation.y - prevPoint.y) / steps;
          final float stepZ = (instTranslation.z - prevPoint.z) / steps;

          float x = prevPoint.x;
          float y = prevPoint.y;
          float z = prevPoint.z;

          //LAB_80119204
          for(int j = this.countTransformSteps_0c; j >= 0; j--) {
            final float subT = (float)(this.countTransformSteps_0c - j + 1) / steps;
            if((this.colourAndScaleFlags_00 & 0x4) != 0) {
              effectParams.r_28 += colour.x;
              effectParams.g_2c += colour.y;
              effectParams.b_30 += colour.z;
              //LAB_80119254
              //LAB_80119270
              //LAB_8011928c
              final float taper = smoothTrail ? (float)Math.pow(Math.max(1.0f - (float)(i - 1 + subT) / totalAvailable, 0.0f), 0.35) : 1.0f;
              effectParams.colour_1c.x = Math.round((effectParams.r_28 >> 12) * taper);
              effectParams.colour_1c.y = Math.round((effectParams.g_2c >> 12) * taper);
              effectParams.colour_1c.z = Math.round((effectParams.b_30 >> 12) * taper);
            }

            //LAB_80119294
            if((this.colourAndScaleFlags_00 & 0x8) != 0) {
              //LAB_801192e4
              //LAB_80119300
              //LAB_8011931c
              effectParams.scale_16.add(stepScale);
            }

            //LAB_80119324
            if(smoothTrail) {
              // Centripetal-style Catmull-Rom cubic interpolation for smooth curved sprite trails.
              x = catmullRom(p0.x, p1.x, p2.x, p3.x, subT);
              y = catmullRom(p0.y, p1.y, p2.y, p3.y, subT);
              z = catmullRom(p0.z, p1.z, p2.z, p3.z, subT);
            } else {
              x += stepX;
              y += stepY;
              z += stepZ;
            }

            //LAB_80119348
            //LAB_80119360
            //LAB_80119378
            transformMatrix.transfer.set(x, y, z);
            transformMatrix.scaleLocal(effectParams.scale_16);

            if(type == 0x300_0000) {
              //LAB_801193f0
              final TmdSpriteEffect10 subEffect = (TmdSpriteEffect10)this.subEffect_1c;
              renderTmdSpriteEffect(subEffect.tmd_08, subEffect.tmd_08.getObj(), effectParams, transformMatrix);
            } else if(type == 0x400_0000) {
              final BillboardSpriteEffect0c subEffect = (BillboardSpriteEffect0c)this.subEffect_1c;
              if(HdEffectSpriteLogger.ENABLED) {
                HdEffectSpriteLogger.setSource("SpriteWithTrailEffect30");
                try {
                  renderBillboardSpriteEffect(subEffect.metrics_04, effectParams, transformMatrix);
                } finally {
                  HdEffectSpriteLogger.setSource(null);
                }
              } else {
                renderBillboardSpriteEffect(subEffect.metrics_04, effectParams, transformMatrix);
              }
            }
            //LAB_80119400
            //LAB_80119404
          }
          prevPoint.set(x, y, z);
          //LAB_8011940c
        }

        //LAB_80119420
        if(type == 0x300_0000 && (manager.params_10.flags_00 & 0x40) == 0) {
          FUN_800e62a8();
        }
      }
    }

    //LAB_80119454
  }

  @Override
  public void destroy(final ScriptState<EffectManagerData6c<EffectManagerParams.ColourType>> state) {
    if(this.subEffect_1c instanceof final TmdSpriteEffect10 effect) {
      effect.tmd_08.delete();
    }
  }

  private static float catmullRom(final float p0, final float p1, final float p2, final float p3, final float t) {
    final float t2 = t * t;
    final float t3 = t2 * t;
    return 0.5f * (
      (2.0f * p1)
      + (-p0 + p2) * t
      + (2.0f * p0 - 5.0f * p1 + 4.0f * p2 - p3) * t2
      + (-p0 + 3.0f * p1 - 3.0f * p2 + p3) * t3
    );
  }

  public static class Sub {
    public int flags_00;
  }
}
