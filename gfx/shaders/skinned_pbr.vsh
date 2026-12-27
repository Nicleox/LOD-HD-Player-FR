#version 330 core

// Surface shader for HD actors: skinned.vsh plus a tangent, with lighting left to skinned_pbr.fsh. Built only when a body asks for it.
layout(location = 0) in vec4 inPos; // w is vertex index
layout(location = 1) in vec3 inNorm;
layout(location = 2) in vec2 inUv;
layout(location = 5) in vec4 inColour;
layout(location = 6) in float inFlags;
layout(location = 7) in vec4 inJoints;
layout(location = 8) in vec4 inWeights;
layout(location = 9) in vec4 inTangent; // w is the handedness

smooth out vec2 vertUv;
smooth out vec4 vertColour;
flat out int vertFlags;
flat out int vertModelIdx;

// All in model space, where the light rows already are
smooth out vec3 vertModelPos;
smooth out vec3 vertModelNormal;
smooth out vec4 vertModelTangent;
flat out vec3 vertCameraPos;
flat out int vertCameraValid;

smooth out float depth;
smooth out float depthOffset;

uniform float modelIndex;
uniform vec4 jointPalette[576];

struct ModelTransforms {
  mat4 model;
  vec4 screenOffset;
};

layout(std140) uniform transforms {
  mat4 camera;
  mat4 projection;
};

/** 20-float (80-byte) stride */
layout(std140) uniform transforms2 {
  ModelTransforms[128] modelTransforms;
};

layout(std140) uniform projectionInfo {
  float znear;
  /** PS1 projection plane distance (H) */
  float zfar;
  float zdiffInv;
  /** 0: ortho, 1: PS1 perspective, 2: modern perspective */
  float projectionMode;
};

void main() {
  vec3 skinnedPos = vec3(0.0);
  vec3 skinnedNorm = vec3(0.0);
  vec3 skinnedTangent = vec3(0.0);

  for(int k = 0; k < 4; k++) {
    float w = inWeights[k];

    if(w == 0.0) {
      continue;
    }

    int b = int(inJoints[k]) * 6;
    skinnedPos += w * vec3(dot(jointPalette[b].xyz, inPos.xyz) + jointPalette[b].w, dot(jointPalette[b + 1].xyz, inPos.xyz) + jointPalette[b + 1].w, dot(jointPalette[b + 2].xyz, inPos.xyz) + jointPalette[b + 2].w);
    skinnedNorm += w * vec3(dot(jointPalette[b + 3].xyz, inNorm), dot(jointPalette[b + 4].xyz, inNorm), dot(jointPalette[b + 5].xyz, inNorm));
    // Tangents move with the surface, so by the affine rows and not by the normal matrix
    skinnedTangent += w * vec3(dot(jointPalette[b].xyz, inTangent.xyz), dot(jointPalette[b + 1].xyz, inTangent.xyz), dot(jointPalette[b + 2].xyz, inTangent.xyz));
  }

  float normalLength = length(skinnedNorm);
  skinnedNorm = normalLength > 1e-6 ? skinnedNorm / normalLength : vec3(0.0, 0.0, 1.0);

  // Gram-Schmidt against the normal; any direction at right angles to it if nothing is left
  skinnedTangent -= skinnedNorm * dot(skinnedNorm, skinnedTangent);
  float tangentLength = length(skinnedTangent);

  if(tangentLength > 1e-6) {
    skinnedTangent /= tangentLength;
  } else {
    vec3 axis = abs(skinnedNorm.x) < 0.9 ? vec3(1.0, 0.0, 0.0) : vec3(0.0, 1.0, 0.0);
    skinnedTangent = normalize(axis - skinnedNorm * dot(skinnedNorm, axis));
  }

  vec4 pos = vec4(skinnedPos, 1.0);

  vertFlags = int(inFlags);
  vertModelIdx = int(modelIndex);
  bool coloured = (vertFlags & 0x4) != 0;
  bool lit = (vertFlags & 0x1) != 0;

  // A lit vertex keeps its colour for the fragment shader; the others are done here as in skinned.vsh
  vertColour = lit || coloured ? inColour : vec4(1.0);

  vertModelPos = skinnedPos;
  vertModelNormal = skinnedNorm;
  vertModelTangent = vec4(skinnedTangent, inTangent.w);

  ModelTransforms t = modelTransforms[int(modelIndex)];

  mat4 mv = camera * t.model;
  vertCameraPos = vec3(0.0);
  vertCameraValid = 0;

  if(abs(determinant(mv)) > 1e-8) {
    vertCameraPos = (inverse(mv) * vec4(0.0, 0.0, 0.0, 1.0)).xyz;
    vertCameraValid = 1;
  }

  gl_Position = mv * pos;

  if(projectionMode == 1) { // Low quality submap projection
    // Projection plane division
    float z = clamp(gl_Position.z, 0, 65536);
    if(z != 0) {
      gl_Position.xy *= zfar / z;
    }
  }

  depthOffset = 0.0;

  if(projectionMode == 2) { // High quality projection
    depthOffset = t.screenOffset.z * zdiffInv; // Depth is computed in the fragment shader
  } else if(t.screenOffset.z != 0) {
    gl_Position.z += t.screenOffset.z;
  }

  gl_Position.xy += t.screenOffset.xy;
  gl_Position = projection * gl_Position;
  vertUv = inUv;

  depth = gl_Position.z;
}
