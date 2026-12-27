#version 330 core

// Surface shader for HD actors. Scissor, depth, translucency, recolour and alpha behave as in standard.fsh.
// With no maps, metallic 0 and roughness 1 the result is the standard shader's lit texture plus a faint highlight.
smooth in vec2 vertUv;
smooth in vec4 vertColour;
flat in int vertFlags;
flat in int vertModelIdx;

smooth in vec3 vertModelPos;
smooth in vec3 vertModelNormal;
smooth in vec4 vertModelTangent;
flat in vec3 vertCameraPos;
flat in int vertCameraValid;

smooth in float depth;
smooth in float depthOffset;

struct Light {
  mat4 lightDirection;
  mat3 lightColour;
  vec4 backgroundColour;
};

/** 32-float (128-byte) stride */
layout(std140) uniform lighting {
  Light[128] lights;
};

layout(std140) uniform projectionInfo {
  float znear;
  float zfar;
  float zdiffInv;
  float projectionMode;
};

layout(std140) uniform scissor {
  float scissorX;
  float scissorY;
  float scissorW;
  float scissorH;
};

uniform vec3 recolour;
uniform vec2 uvOffset;
uniform float translucency;
uniform float discardTranslucency;
uniform float alpha;
uniform float useTextureAlpha;

// Unit 1 (tex15) is left to the other shaders
uniform sampler2D tex24;
uniform sampler2D normalTex;
uniform sampler2D mrTex;
uniform sampler2D emissiveTex;

uniform vec4 baseColorFactor;
/** x: metallic, y: roughness, z: normal scale, w: alpha cutoff (0 for opaque) */
uniform vec4 pbrFactors;
/** rgb: emissive factor, w: which maps are bound (1 normal, 2 metallic-roughness, 4 emissive) */
uniform vec4 emissiveFactor;

layout(location = 0) out vec4 outColour;

const float PI = 3.14159265358979;
const float GAMMA = 2.2;

vec3 toLinear(vec3 colour) {
  return pow(max(colour, vec3(0.0)), vec3(GAMMA));
}

vec3 safeNormalize(vec3 value, vec3 fallback) {
  float size = length(value);
  return size > 1e-6 ? value / size : fallback;
}

vec3 shade(vec3 texel, vec2 uv) {
  int maps = int(emissiveFactor.w + 0.5);
  vec3 geometric = safeNormalize(vertModelNormal, vec3(0.0, 0.0, 1.0));
  vec3 n = geometric;

  if((maps & 1) != 0) {
    vec3 tangent = safeNormalize(vertModelTangent.xyz - geometric * dot(geometric, vertModelTangent.xyz), vec3(0.0));
    vec3 bitangent = cross(geometric, tangent) * vertModelTangent.w;
    vec3 mapped = texture(normalTex, uv).xyz * 2.0 - 1.0;
    mapped.xy *= pbrFactors.z;
    n = safeNormalize(tangent * mapped.x + bitangent * mapped.y + geometric * mapped.z, geometric);
  }

  float metallic = pbrFactors.x;
  float roughness = pbrFactors.y;

  if((maps & 2) != 0) {
    vec4 mr = texture(mrTex, uv);
    roughness *= mr.g;
    metallic *= mr.b;
  }

  metallic = clamp(metallic, 0.0, 1.0);
  roughness = clamp(roughness, 0.045, 1.0);

  vec3 base = toLinear(texel) * baseColorFactor.rgb;
  vec3 f0 = mix(vec3(0.04), base, metallic);
  float a2 = pow(roughness, 4.0);

  vec3 toCamera = vertCameraPos - vertModelPos;
  float cameraDistance = length(toCamera);
  bool highlights = vertCameraValid == 1 && cameraDistance > 1e-6;
  vec3 v = highlights ? toCamera / cameraDistance : n;
  float ndv = max(dot(n, v), 1e-4);

  Light l = lights[vertModelIdx];
  vec3 diffuse = vec3(0.0);
  vec3 specular = vec3(0.0);

  for(int i = 0; i < 3; i++) {
    // Row i of the light matrix is the direction of light i in model space; its length is the light's strength, as skinned.vsh uses it
    vec3 row = vec3(l.lightDirection[0][i], l.lightDirection[1][i], l.lightDirection[2][i]);
    float strength = length(row);

    // Unused lights are all zeros and are never normalised
    if(!(strength > 1e-4)) {
      continue;
    }

    diffuse += l.lightColour[i] * clamp(dot(row, n), 0.0, 8.0);

    vec3 direction = row / strength;
    float ndl = dot(n, direction);
    vec3 halfway = direction + v;
    float halfwayLength = length(halfway);

    if(highlights && ndl > 0.0 && halfwayLength > 1e-4) {
      halfway /= halfwayLength;
      float ndh = max(dot(n, halfway), 0.0);
      float vdh = max(dot(v, halfway), 0.0);
      float denominator = ndh * ndh * (a2 - 1.0) + 1.0;
      float distribution = a2 / max(PI * denominator * denominator, 1e-7);
      float visibility = 0.5 / max(ndl * sqrt(ndv * ndv * (1.0 - a2) + a2) + ndv * sqrt(ndl * ndl * (1.0 - a2) + a2), 1e-6);
      vec3 fresnel = f0 + (1.0 - f0) * pow(1.0 - vdh, 5.0);
      vec3 radiance = toLinear(clamp(l.lightColour[i] * strength, 0.0, 2.0));
      specular += clamp(distribution * visibility * fresnel * ndl * PI, 0.0, 8.0) * radiance;
    }
  }

  // The lit colour exactly as skinned.vsh and standard.fsh make it, then in linear light
  vec3 lit = clamp(clamp(diffuse + l.backgroundColour.rgb, 0.0, 8.0) * vertColour.rgb, 0.0, 2.0);
  vec3 ambient = clamp(l.backgroundColour.rgb * vertColour.rgb, 0.0, 2.0);
  vec3 colour = base * (1.0 - metallic) * toLinear(lit) + base * metallic * toLinear(ambient) + specular;

  if((maps & 4) != 0) {
    colour += toLinear(texture(emissiveTex, uv).rgb) * emissiveFactor.rgb;
  } else {
    colour += emissiveFactor.rgb;
  }

  return pow(clamp(colour, 0.0, 1.0), vec3(1.0 / GAMMA));
}

void main() {
  // Older Intel iGPUs are buggy and don't implement scissoring properly, causing the Shirley fight to lock up when
  // she transforms into another character. This is a workaround and reimplements scissoring at the shader level.
  if(gl_FragCoord.x < scissorX || gl_FragCoord.x >= scissorX + scissorW || gl_FragCoord.y < scissorY || gl_FragCoord.y >= scissorY + scissorH) {
    discard;
  }

  // Linearize depth for perspective transforms so that we can render ortho models at specific depths
  if(projectionMode == 2) {
    gl_FragDepth = (depth - znear) * zdiffInv + depthOffset;
  } else {
    gl_FragDepth = gl_FragCoord.z;
  }

  bool translucent = (vertFlags & 0x8) != 0 || translucency != 0;
  bool textured = (vertFlags & 0x2) != 0;
  bool lit = (vertFlags & 0x1) != 0;
  outColour = vec4(vertColour.rgb, lit ? 1.0 : vertColour.a);

  int translucencyMode = int(translucency);

  if(textured) {
    vec2 uv = vertUv + uvOffset;
    vec4 texColour = texture(tex24, uv);

    // Discard if (0, 0, 0, 0), or if alpha is 0 and we're using texture alpha mode
    if(texColour.a == 0 && (useTextureAlpha != 0 || texColour.r == 0 && texColour.g == 0 && texColour.b == 0)) {
      discard;
    }

    // Masked materials
    if(pbrFactors.w > 0.0 && texColour.a * baseColorFactor.a < pbrFactors.w) {
      discard;
    }

    // If translucent primitive and texture pixel translucency bit is set, pixel is translucent so we defer rendering
    if(discardTranslucency == 1 && translucent && texColour.a != 0 || discardTranslucency == 2 && (!translucent || texColour.a == 0)) {
      discard;
    }

    if(lit) {
      outColour = vec4(shade(texColour.rgb, uv), texColour.a);
    } else {
      outColour = clamp(outColour * texColour, 0.0, 1.0);
    }
  } else {
    // Untextured translucent primitives don't have a translucency bit so we always discard during the appropriate discard modes
    if(discardTranslucency == 1 && translucent || discardTranslucency == 2 && !translucent) {
      discard;
    }

    if(lit) {
      outColour = vec4(shade(vec3(1.0), vertUv + uvOffset), 1.0);
    }
  }

  outColour.rgb *= recolour;

  if(alpha != -1) {
    if(useTextureAlpha == 0) {
      outColour.a = alpha;
    } else {
      outColour.a *= alpha;

      if(translucencyMode == 2 || translucencyMode == 3) {
        outColour.rgb *= outColour.a;
      }
    }
  } else if(useTextureAlpha == 0) {
    if(translucent && translucencyMode == 1) { // (B+F)/2 translucency
      outColour.a = 0.5;
    } else {
      outColour.a = 1.0;
    }
  }
}
