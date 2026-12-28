package legend.game.combat.hd;

import javax.annotation.Nullable;

public final class HdEffects {
  public enum Mode {
    ORIGINAL,
    SMOOTH,
  }

  public static final Mode MODE = parseMode(System.getProperty("hdbattle.effects"));

  private HdEffects() { }

  public static Mode parseMode(@Nullable final String value) {
    if(value != null && value.trim().equalsIgnoreCase("smooth")) {
      return Mode.SMOOTH;
    }

    return Mode.ORIGINAL;
  }

  public static boolean isSmooth() {
    return MODE == Mode.SMOOTH;
  }

  /**
   * Normalizes a sprite rectangle {@code (u, v, w, h)} in texels so width and height are non-negative.
   * Returns {@code {minU, minV, width, height}}.
   */
  public static float[] normalizeSpriteRect(final int u, final int v, final int w, final int h) {
    final float minU = w >= 0 ? u : u + w;
    final float minV = h >= 0 ? v : v + h;
    return new float[] { minU, minV, Math.abs(w), Math.abs(h) };
  }

  /** Clamps a texel index to {@code [min, min + max(size - 1, 0)]}. */
  public static int clampTexelCoord(final int coord, final int min, final int size) {
    final int max = min + Math.max(size - 1, 0);
    return Math.max(min, Math.min(max, coord));
  }

  /**
   * Blends four RGBA texels with bilinear weights {@code (fx, fy)} where {@code (0, 0, 0, 0)} counts
   * as zero coverage. Returns {@code {r, g, b, coverage, stpWeight}}.
   */
  public static float[] blendFourTexels(
    final float[] c00,
    final float[] c10,
    final float[] c01,
    final float[] c11,
    final float fx,
    final float fy,
    final boolean additive
  ) {
    final float cov00 = isEmpty(c00) ? 0.0f : 1.0f;
    final float cov10 = isEmpty(c10) ? 0.0f : 1.0f;
    final float cov01 = isEmpty(c01) ? 0.0f : 1.0f;
    final float cov11 = isEmpty(c11) ? 0.0f : 1.0f;

    final float stp00 = c00[3] != 0.0f ? 1.0f : 0.0f;
    final float stp10 = c10[3] != 0.0f ? 1.0f : 0.0f;
    final float stp01 = c01[3] != 0.0f ? 1.0f : 0.0f;
    final float stp11 = c11[3] != 0.0f ? 1.0f : 0.0f;

    final float w00 = (1.0f - fx) * (1.0f - fy);
    final float w10 = fx * (1.0f - fy);
    final float w01 = (1.0f - fx) * fy;
    final float w11 = fx * fy;

    final float coverage = w00 * cov00 + w10 * cov10 + w01 * cov01 + w11 * cov11;
    final float stpWeight = w00 * stp00 + w10 * stp10 + w01 * stp01 + w11 * stp11;

    if(coverage <= 0.0f) {
      return new float[] { 0.0f, 0.0f, 0.0f, 0.0f, 0.0f };
    }

    final float rSum = c00[0] * (w00 * cov00) + c10[0] * (w10 * cov10) + c01[0] * (w01 * cov01) + c11[0] * (w11 * cov11);
    final float gSum = c00[1] * (w00 * cov00) + c10[1] * (w10 * cov10) + c01[1] * (w01 * cov01) + c11[1] * (w11 * cov11);
    final float bSum = c00[2] * (w00 * cov00) + c10[2] * (w10 * cov10) + c01[2] * (w01 * cov01) + c11[2] * (w11 * cov11);

    if(additive) {
      return new float[] { rSum, gSum, bSum, coverage, stpWeight };
    }

    return new float[] { rSum / coverage, gSum / coverage, bSum / coverage, coverage, stpWeight };
  }

  private static boolean isEmpty(final float[] c) {
    return c[0] == 0.0f && c[1] == 0.0f && c[2] == 0.0f && c[3] == 0.0f;
  }
}
