#version 330 core
layout (triangles_adjacency) in;
layout (triangle_strip, max_vertices = 3) out;

in VS_OUT {
  smooth vec2 vertUv;
  flat vec2 vertTpage;
  flat vec2 vertClut;
  flat int vertBpp;
  smooth vec4 vertColour;
  flat int vertFlags;

  flat int translucency;

  flat float widthMultiplier;
  flat int widthMask;
  flat int indexShift;
  flat int indexMask;

  smooth float viewspaceZ;

  smooth float depth;
  smooth float depthOffset;
} vs_out[];

in vec3 effectViewPosition[];

out GS_OUT {
  smooth vec2 vertUv;
  flat vec2 vertTpage;
  flat vec2 vertClut;
  flat int vertBpp;
  smooth vec4 vertColour;
  flat int vertFlags;

  flat int translucency;

  flat float widthMultiplier;
  flat int widthMask;
  flat int indexShift;
  flat int indexMask;

  flat vec4 faceUvBounds;
  smooth vec3 viewPos;

  smooth float depth;
  smooth float depthOffset;
} gs_out;

layout(std140) uniform projectionInfo {
  float znear;
  /** PS1 projection plane distance (H) */
  float zfar;
  float zdiffInv;
  /** 0: ortho, 1: PS1 perspective, 2: modern perspective */
  float projectionMode;
};

uniform int usePs1Depth;

void emit(int, float, vec4);

void main() {
  // If any vertex is too close to the camera, cull the whole face
  if(zfar >= vs_out[0].viewspaceZ * 2.0) {
    return;
  }

  if(zfar >= vs_out[2].viewspaceZ * 2.0) {
    return;
  }

  if(zfar >= vs_out[4].viewspaceZ * 2.0) {
    return;
  }

  float avgDepth = gl_in[0].gl_Position.z + gl_in[2].gl_Position.z + gl_in[4].gl_Position.z;
  int vertexCount = 3;

  vec2 u0 = vs_out[0].vertUv;
  vec2 u2 = vs_out[2].vertUv;
  vec2 u4 = vs_out[4].vertUv;
  vec2 minUv = min(u0, min(u2, u4));
  vec2 maxUv = max(u0, max(u2, u4));
  bool isQuad = (vs_out[0].vertFlags & 0x10) != 0;

  // Quad, check adjacent vertex (holds the 4th corner of the quad)
  if(isQuad) {
    if(zfar >= vs_out[1].viewspaceZ * 2.0) {
      return;
    }

    avgDepth += gl_in[1].gl_Position.z;
    vertexCount++;
    vec2 u1 = vs_out[1].vertUv;
    minUv = min(minUv, u1);
    maxUv = max(maxUv, u1);
  }

  avgDepth /= vertexCount;
  vec4 uvBounds = vec4(minUv, maxUv);

  emit(0, avgDepth, uvBounds);
  emit(2, avgDepth, uvBounds);
  emit(4, avgDepth, uvBounds);
  EndPrimitive();
}

void emit(int i, float depth, vec4 uvBounds) {
  gs_out.vertUv = vs_out[i].vertUv;
  gs_out.vertTpage = vs_out[i].vertTpage;
  gs_out.vertClut = vs_out[i].vertClut;
  gs_out.vertBpp = vs_out[i].vertBpp;
  gs_out.vertColour = vs_out[i].vertColour;
  gs_out.vertFlags = vs_out[i].vertFlags;
  gs_out.translucency = vs_out[i].translucency;
  gs_out.widthMultiplier = vs_out[i].widthMultiplier;
  gs_out.widthMask = vs_out[i].widthMask;
  gs_out.indexShift = vs_out[i].indexShift;
  gs_out.indexMask = vs_out[i].indexMask;
  gs_out.faceUvBounds = uvBounds;
  gs_out.viewPos = effectViewPosition[i];
  gs_out.depth = vs_out[i].depth;
  gs_out.depthOffset = vs_out[i].depthOffset;

  gl_Position = gl_in[i].gl_Position;

  if(usePs1Depth != 0) {
    gl_Position.z = depth;
  }

  EmitVertex();
}
