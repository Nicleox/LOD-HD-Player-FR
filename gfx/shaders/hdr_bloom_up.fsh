#version 330 core

smooth in vec2 vertUv;
layout(location = 0) out vec4 frag;

uniform sampler2D sourceTex;
uniform vec2 texelSize;

void main() {
  vec2 hp = texelSize * 0.5;
  vec3 sum = vec3(0.0);
  sum += max(texture(sourceTex, vertUv + vec2(-hp.x * 2.0, 0.0)).rgb, vec3(0.0));
  sum += max(texture(sourceTex, vertUv + vec2( hp.x * 2.0, 0.0)).rgb, vec3(0.0));
  sum += max(texture(sourceTex, vertUv + vec2(0.0, -hp.y * 2.0)).rgb, vec3(0.0));
  sum += max(texture(sourceTex, vertUv + vec2(0.0,  hp.y * 2.0)).rgb, vec3(0.0));
  sum += max(texture(sourceTex, vertUv + vec2(-hp.x, -hp.y)).rgb, vec3(0.0)) * 2.0;
  sum += max(texture(sourceTex, vertUv + vec2( hp.x, -hp.y)).rgb, vec3(0.0)) * 2.0;
  sum += max(texture(sourceTex, vertUv + vec2(-hp.x,  hp.y)).rgb, vec3(0.0)) * 2.0;
  sum += max(texture(sourceTex, vertUv + vec2( hp.x,  hp.y)).rgb, vec3(0.0)) * 2.0;
  frag = vec4(sum / 12.0, 1.0);
}
