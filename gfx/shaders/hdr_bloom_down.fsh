#version 330 core

smooth in vec2 vertUv;
layout(location = 0) out vec4 frag;

uniform sampler2D sourceTex;
uniform vec2 texelSize;
uniform int brightPass;
uniform float threshold;
uniform float knee;

vec3 safeHdr(vec3 c) {
  // Reject negative B_MINUS_F values and clamp runaway values to prevent NaN/Inf bloom blowouts.
  return clamp(max(c, vec3(0.0)), vec3(0.0), vec3(12.0));
}

vec3 extractEmissive(vec3 c) {
  float luma = max(c.r, max(c.g, c.b));
  float soft = clamp(luma - threshold + knee, 0.0, 2.0 * knee);
  soft = soft * soft / max(4.0 * knee, 1e-4);
  float contrib = max(soft, luma - threshold);
  return c * (contrib / max(luma, 1e-4));
}

void main() {
  vec2 halfPixel = texelSize * 0.5;
  vec3 c  = safeHdr(texture(sourceTex, vertUv).rgb);
  vec3 tl = safeHdr(texture(sourceTex, vertUv + vec2(-halfPixel.x, -halfPixel.y)).rgb);
  vec3 tr = safeHdr(texture(sourceTex, vertUv + vec2( halfPixel.x, -halfPixel.y)).rgb);
  vec3 bl = safeHdr(texture(sourceTex, vertUv + vec2(-halfPixel.x,  halfPixel.y)).rgb);
  vec3 br = safeHdr(texture(sourceTex, vertUv + vec2( halfPixel.x,  halfPixel.y)).rgb);

  vec3 sum = (c * 4.0 + tl + tr + bl + br) * 0.125;
  if(brightPass != 0) {
    sum = extractEmissive(sum);
  }
  frag = vec4(sum, 1.0);
}
