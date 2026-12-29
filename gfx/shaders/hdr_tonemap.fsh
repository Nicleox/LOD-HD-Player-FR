#version 330 core

smooth in vec2 vertUv;
layout(location = 0) out vec4 frag;

uniform sampler2D hdrScene;
uniform sampler2D bloomTex;
uniform float bloomStrength;

// Identity-preserving chromatic shoulder tone-mapper:
// - Exact identity on [0.0, 0.85] so shadows, characters, dark B_MINUS_F spells, and midtones never darken.
// - Smooth C1 shoulder compresses HDR > 0.85 monotonically into (0.85, 1.0) (white 1.0 -> ~0.925) with
//   gentle hue-preserving highlight roll-off so overlapping additive lights keep rich colored shoulders.
vec3 tonemapIdentityShoulder(vec3 c) {
  c = max(c, vec3(0.0));
  const float knee = 0.85;
  const float span = 1.0 - knee;
  vec3 over = max(c - vec3(knee), vec3(0.0));
  vec3 compressed = vec3(knee) + span * (over / (over + vec3(span)));
  vec3 mapped = min(c, vec3(knee)) + (compressed - vec3(knee));

  float peak = max(c.r, max(c.g, c.b));
  float overPeak = max(peak - 1.35, 0.0);
  float desat = overPeak / (overPeak + 3.0);
  float luma = dot(mapped, vec3(0.2126, 0.7152, 0.0722));
  return clamp(mix(mapped, vec3(luma), desat * 0.45), vec3(0.0), vec3(1.0));
}

void main() {
  vec3 scene = max(texture(hdrScene, vertUv).rgb, vec3(0.0));
  vec3 bloom = max(texture(bloomTex, vertUv).rgb, vec3(0.0));
  vec3 hdr = scene + bloom * bloomStrength;
  frag = vec4(tonemapIdentityShoulder(hdr), 1.0);
}
