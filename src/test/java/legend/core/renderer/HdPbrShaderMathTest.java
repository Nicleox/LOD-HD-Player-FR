package legend.core.renderer;

import legend.core.memory.types.IntRef;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The maths of the surface shader, mirrored from skinned_pbr.vsh and .fsh (no graphics card here): the light rows and lit colour agree with what
 * skinned.vsh and standard.fsh show, unused lights and singular matrices give no NaN, and both shaders compile.
 */
class HdPbrShaderMathTest {
  private static final float PI = (float)Math.PI;

  private static float clamp(final float v, final float low, final float high) {
    return Math.max(low, Math.min(high, v));
  }

  private static float toLinear(final float c) {
    return (float)Math.pow(Math.max(c, 0.0f), 2.2);
  }

  /** skinned_pbr.fsh shade() with no maps; {@code light} is the matrix and colours as stored in the lighting block */
  private static Vector3f shade(final Matrix4f direction, final Matrix3f colour, final Vector3f ambient, final Vector3f normal, final Vector3f toCamera,
      final boolean cameraValid, final Vector3f texel, final float metallic, float roughness) {
    roughness = clamp(roughness, 0.045f, 1.0f);
    final Vector3f base = new Vector3f(toLinear(texel.x), toLinear(texel.y), toLinear(texel.z));
    final float a2 = (float)Math.pow(roughness, 4.0);
    final boolean highlights = cameraValid && toCamera.length() > 1e-6f;
    final Vector3f v = highlights ? new Vector3f(toCamera).normalize() : new Vector3f(normal);
    final float ndv = Math.max(normal.dot(v), 1e-4f);
    final Vector3f diffuse = new Vector3f();
    final Vector3f specular = new Vector3f();

    for(int i = 0; i < 3; i++) {
      final Vector3f row = direction.getRow(i, new Vector4f()).xyz(new Vector3f());
      final float strength = row.length();

      if(!(strength > 1e-4f)) {
        continue;
      }

      final Vector3f lightColour = colour.getColumn(i, new Vector3f());
      diffuse.add(new Vector3f(lightColour).mul(clamp(row.dot(normal), 0.0f, 8.0f)));

      final Vector3f d = new Vector3f(row).div(strength);
      final float ndl = normal.dot(d);
      final Vector3f half = new Vector3f(d).add(v);

      if(highlights && ndl > 0.0f && half.length() > 1e-4f) {
        half.normalize();
        final float ndh = Math.max(normal.dot(half), 0.0f);
        final float vdh = Math.max(v.dot(half), 0.0f);
        final float denominator = ndh * ndh * (a2 - 1.0f) + 1.0f;
        final float distribution = a2 / Math.max(PI * denominator * denominator, 1e-7f);
        final float visibility = 0.5f / Math.max(ndl * (float)Math.sqrt(ndv * ndv * (1.0f - a2) + a2) + ndv * (float)Math.sqrt(ndl * ndl * (1.0f - a2) + a2), 1e-6f);
        final float f = (float)Math.pow(1.0f - vdh, 5.0);

        for(int c = 0; c < 3; c++) {
          final float f0 = 0.04f * (1.0f - metallic) + base.get(c) * metallic;
          final float radiance = toLinear(clamp(lightColour.get(c) * strength, 0.0f, 2.0f));
          specular.setComponent(c, specular.get(c) + clamp(distribution * visibility * (f0 + (1.0f - f0) * f) * ndl * PI, 0.0f, 8.0f) * radiance);
        }
      }
    }

    final Vector3f out = new Vector3f();

    for(int c = 0; c < 3; c++) {
      final float lit = clamp(clamp(diffuse.get(c) + ambient.get(c), 0.0f, 8.0f), 0.0f, 2.0f);
      final float linear = base.get(c) * (1.0f - metallic) * toLinear(lit) + base.get(c) * metallic * toLinear(clamp(ambient.get(c), 0.0f, 2.0f)) + specular.get(c);
      out.setComponent(c, (float)Math.pow(clamp(linear, 0.0f, 1.0f), 1.0 / 2.2));
    }

    return out;
  }

  /** skinned.vsh then standard.fsh for a lit, textured vertex with a white vertex colour */
  private static Vector3f standard(final Matrix4f direction, final Matrix3f colour, final Vector3f ambient, final Vector3f normal, final Vector3f texel) {
    final Vector4f intensity = direction.transform(new Vector4f(normal, 1.0f));
    final Vector3f clamped = new Vector3f(clamp(intensity.x, 0, 8), clamp(intensity.y, 0, 8), clamp(intensity.z, 0, 8));
    final Vector3f lit = colour.transform(clamped).add(ambient);
    return new Vector3f(
      clamp(clamp(lit.x, 0, 2) * texel.x, 0, 1),
      clamp(clamp(lit.y, 0, 2) * texel.y, 0, 1),
      clamp(clamp(lit.z, 0, 2) * texel.z, 0, 1));
  }

  private static Matrix4f lightMatrix(final Vector3f first, final Vector3f second, final Vector3f third) {
    return new Matrix4f().zero()
      .setRow(0, new Vector4f(first, 0)).setRow(1, new Vector4f(second, 0)).setRow(2, new Vector4f(third, 0)).setRow(3, new Vector4f(0, 0, 0, 1));
  }

  private static Vector3f unit(final Random random) {
    return new Vector3f(random.nextFloat() - 0.5f, random.nextFloat() - 0.5f, random.nextFloat() - 0.5f).normalize();
  }

  @Test
  void withNoMapsTheLitColourStaysCloseToTodaysLook() {
    final Random random = new Random(3);
    float worst = 0.0f;
    float total = 0.0f;
    final int samples = 2000;

    for(int i = 0; i < samples; i++) {
      final Matrix4f direction = lightMatrix(unit(random).mul(0.2f + random.nextFloat()), unit(random).mul(random.nextFloat()), unit(random).mul(random.nextFloat()));
      final Matrix3f colour = new Matrix3f(random.nextFloat(), random.nextFloat(), random.nextFloat(), random.nextFloat() * 0.5f, random.nextFloat() * 0.5f, random.nextFloat() * 0.5f, 0.2f, 0.2f, 0.2f);
      final Vector3f ambient = new Vector3f(random.nextFloat() * 0.6f);
      final Vector3f normal = unit(random);
      final Vector3f texel = new Vector3f(0.2f + random.nextFloat() * 0.8f, 0.2f + random.nextFloat() * 0.8f, 0.2f + random.nextFloat() * 0.8f);
      final Vector3f expected = standard(direction, colour, ambient, normal, texel);

      // Without a camera there are no highlights: the same picture
      final Vector3f plain = shade(direction, colour, ambient, normal, unit(random), false, texel, 0.0f, 1.0f);
      assertEquals(expected.x, plain.x, 1e-4f);
      assertEquals(expected.y, plain.y, 1e-4f);
      assertEquals(expected.z, plain.z, 1e-4f);

      // With one, a rough surface only gains a faint highlight
      final Vector3f shiny = shade(direction, colour, ambient, normal, unit(random), true, texel, 0.0f, 1.0f);
      final float gain = Math.max(shiny.x - expected.x, Math.max(shiny.y - expected.y, shiny.z - expected.z));
      assertTrue(gain >= -1e-4f);
      worst = Math.max(worst, gain);
      total += gain;
    }

    assertTrue(total / samples < 0.03f, "mean gain " + total / samples);
    assertTrue(worst < 0.35f, "worst gain " + worst);
  }

  @Test
  void zeroLightsGiveOnlyAmbientAndNeverNaN() {
    final Matrix4f none = lightMatrix(new Vector3f(), new Vector3f(), new Vector3f());
    final Vector3f texel = new Vector3f(0.5f);
    final Vector3f out = shade(none, new Matrix3f(), new Vector3f(0.5f), new Vector3f(0, 0, 1), new Vector3f(0, 0, 1), true, texel, 0.0f, 0.0f);
    assertEquals(0.25f, out.x, 1e-4f);
    final Vector3f dark = shade(none, new Matrix3f(), new Vector3f(), new Vector3f(0, 0, 1), new Vector3f(), true, texel, 1.0f, 0.0f);
    assertEquals(0.0f, dark.x);
    assertFalse(Float.isNaN(dark.y));
  }

  @Test
  void aLightStraightBehindTheViewDirectionAndACameraOnTheSurfaceAreSafe() {
    final Matrix4f direction = lightMatrix(new Vector3f(0, 0, -1), new Vector3f(), new Vector3f());
    final Matrix3f white = new Matrix3f().scaling(1.0f, 1.0f, 1.0f);
    // direction + view = 0: the half vector has no length
    final Vector3f opposite = shade(direction, white, new Vector3f(), new Vector3f(0, 0, -1), new Vector3f(0, 0, 1), true, new Vector3f(1), 0.5f, 0.5f);
    assertFalse(Float.isNaN(opposite.x));
    final Vector3f touching = shade(direction, white, new Vector3f(), new Vector3f(0, 0, -1), new Vector3f(), true, new Vector3f(1), 0.5f, 0.5f);
    assertFalse(Float.isNaN(touching.x));
  }

  /** skinned_pbr.vsh: the camera position in model space, or null when the matrix is singular */
  private static Vector3f cameraPosition(final Matrix4f camera, final Matrix4f model) {
    final Matrix4f mv = new Matrix4f(camera).mul(model);

    if(!(Math.abs(mv.determinant()) > 1e-8f)) {
      return null;
    }

    final Vector4f origin = mv.invert(new Matrix4f()).transform(new Vector4f(0, 0, 0, 1));
    return new Vector3f(origin.x, origin.y, origin.z);
  }

  @Test
  void theCameraIsFoundInModelSpaceAndASingularMatrixGivesNoHighlight() {
    final Matrix4f camera = new Matrix4f().lookAt(0, 0, 10, 0, 0, 0, 0, 1, 0);
    final Matrix4f model = new Matrix4f().translation(1, 2, 3).rotateY(1.0f).scale(2);
    final Vector3f found = cameraPosition(camera, model);
    final Vector3f expected = new Vector3f(0, 0, 10).mulPosition(new Matrix4f(model).invert());
    assertEquals(expected.x, found.x, 1e-4f);
    assertEquals(expected.y, found.y, 1e-4f);
    assertEquals(expected.z, found.z, 1e-4f);

    assertEquals(null, cameraPosition(camera, new Matrix4f().scaling(1, 0, 1)));
  }

  private static String shader(final String name) throws IOException {
    return Files.readString(Path.of("gfx", "shaders", name)).replace("\r\n", "\n");
  }

  /** The mirror above is only worth anything while the shader still has these lines. */
  @Test
  void theShadersKeepTheGuardsAndTextureUnits() throws IOException {
    final String vsh = shader("skinned_pbr.vsh");
    final String fsh = shader("skinned_pbr.fsh");
    assertTrue(vsh.contains("if(abs(determinant(mv)) > 1e-8) {"));
    assertTrue(vsh.contains("layout(location = 9) in vec4 inTangent;"));
    assertTrue(fsh.contains("if(!(strength > 1e-4)) {"));
    assertTrue(fsh.contains("halfwayLength > 1e-4"));
    assertTrue(fsh.contains("vec3 row = vec3(l.lightDirection[0][i], l.lightDirection[1][i], l.lightDirection[2][i]);"));
    assertTrue(fsh.contains("gl_FragDepth = (depth - znear) * zdiffInv + depthOffset;"));
    assertFalse(fsh.contains("tex15;"));

    final String engine = Files.readString(Path.of("src", "main", "java", "legend", "core", "renderer", "RenderEngine.java")).replace("\r\n", "\n");

    for(final String unit : new String[] {"\"tex24\").set(0)", "\"normalTex\").set(2)", "\"mrTex\").set(3)", "\"emissiveTex\").set(4)"}) {
      assertTrue(engine.contains(unit), unit);
    }
  }

  /** Each stage is compiled by the shader compiler the game already ships for OpenGL ES; linking is only checked by the graphics driver. */
  @Test
  void bothStagesCompile() throws IOException {
    assertFalse(ShaderManager.transpileShader(shader("skinned_pbr.vsh"), ShaderStage.VERTEX, new IntRef()).isEmpty());
    assertFalse(ShaderManager.transpileShader(shader("skinned_pbr.fsh"), ShaderStage.FRAGMENT, new IntRef()).isEmpty());
  }
}
