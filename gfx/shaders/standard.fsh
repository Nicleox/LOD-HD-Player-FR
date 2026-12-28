#version 330 core

smooth in vec2 vertUv;
flat in vec2 vertTpage;
flat in vec2 vertClut;
flat in int vertBpp;
smooth in vec4 vertColour;
flat in int vertFlags;

flat in float widthMultiplier;
flat in int widthMask;
flat in int indexShift;
flat in int indexMask;

smooth in float depth;
smooth in float depthOffset;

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
uniform float smoothSprite;
uniform vec4 spriteRect;
uniform sampler2D tex24;
uniform usampler2D tex15;

layout(location = 0) out vec4 outColour;

vec4 fetch4bit(ivec2 txTy) {
  int wordX = int(vertTpage.x) + (txTy.x >> 2);
  int wordY = int(vertTpage.y) + txTy.y;
  uint indexWord = texelFetch(tex15, ivec2(wordX, wordY), 0).r;
  int p = int((indexWord >> uint((txTy.x & 3) << 2)) & 0xfu);
  uint pixel = texelFetch(tex15, ivec2(int(vertClut.x) + p, int(vertClut.y)), 0).r;
  return vec4(
    float(pixel        & 0x1fu) / 31.0,
    float(pixel >>  5u & 0x1fu) / 31.0,
    float(pixel >> 10u & 0x1fu) / 31.0,
    float(pixel >> 15u & 0x1fu) / 31.0
  );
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
  outColour = vertColour;

  int translucencyMode = int(translucency);
  float smoothCoverage = 1.0;
  bool useSmooth = smoothSprite != 0.0 && vertBpp == 0;

  // Textured
  if(textured) {
    vec4 texColour;
    if(useSmooth) {
      vec2 sampleUv = vertUv + uvOffset;
      vec2 minUv = spriteRect.xy + uvOffset;
      vec2 maxUv = minUv + max(spriteRect.zw - 1.0, 0.0);
      vec2 coord = sampleUv - 0.5;
      vec2 baseUv = floor(coord);
      vec2 f = coord - baseUv;

      ivec2 iMin = ivec2(floor(minUv + 0.5));
      ivec2 iMax = ivec2(floor(maxUv + 0.5));
      ivec2 iBase = ivec2(baseUv);
      ivec2 p00 = clamp(iBase, iMin, iMax);
      ivec2 p10 = clamp(iBase + ivec2(1, 0), iMin, iMax);
      ivec2 p01 = clamp(iBase + ivec2(0, 1), iMin, iMax);
      ivec2 p11 = clamp(iBase + ivec2(1, 1), iMin, iMax);

      vec4 c00 = fetch4bit(p00);
      vec4 c10 = fetch4bit(p10);
      vec4 c01 = fetch4bit(p01);
      vec4 c11 = fetch4bit(p11);

      float cov00 = (c00.r == 0.0 && c00.g == 0.0 && c00.b == 0.0 && c00.a == 0.0) ? 0.0 : 1.0;
      float cov10 = (c10.r == 0.0 && c10.g == 0.0 && c10.b == 0.0 && c10.a == 0.0) ? 0.0 : 1.0;
      float cov01 = (c01.r == 0.0 && c01.g == 0.0 && c01.b == 0.0 && c01.a == 0.0) ? 0.0 : 1.0;
      float cov11 = (c11.r == 0.0 && c11.g == 0.0 && c11.b == 0.0 && c11.a == 0.0) ? 0.0 : 1.0;

      float stp00 = c00.a != 0.0 ? 1.0 : 0.0;
      float stp10 = c10.a != 0.0 ? 1.0 : 0.0;
      float stp01 = c01.a != 0.0 ? 1.0 : 0.0;
      float stp11 = c11.a != 0.0 ? 1.0 : 0.0;

      float w00 = (1.0 - f.x) * (1.0 - f.y);
      float w10 = f.x * (1.0 - f.y);
      float w01 = (1.0 - f.x) * f.y;
      float w11 = f.x * f.y;

      float coverage = w00 * cov00 + w10 * cov10 + w01 * cov01 + w11 * cov11;
      float stpWeight = w00 * stp00 + w10 * stp10 + w01 * stp01 + w11 * stp11;

      if(coverage <= 0.0 || (useTextureAlpha != 0.0 && stpWeight <= 0.0)) {
        discard;
      }

      bool sampleHasStp = stpWeight >= 0.5 * coverage;
      if(discardTranslucency == 1.0 && translucent && sampleHasStp || discardTranslucency == 2.0 && (!translucent || !sampleHasStp)) {
        discard;
      }

      vec3 rgbSum = c00.rgb * (w00 * cov00) + c10.rgb * (w10 * cov10) + c01.rgb * (w01 * cov01) + c11.rgb * (w11 * cov11);
      bool isAdditive = sampleHasStp && (translucencyMode == 2 || translucencyMode == 3 || translucencyMode == 4);
      texColour.rgb = isAdditive ? rgbSum : (rgbSum / coverage);
      texColour.a = sampleHasStp ? (1.0 / 31.0) : 0.0;
      smoothCoverage = coverage;
    } else {
      if(vertBpp == 0 || vertBpp == 1) {
        // Calculate CLUT index
        ivec2 uv = ivec2(vertTpage.x + (vertUv.x + uvOffset.x) * widthMultiplier, vertTpage.y + vertUv.y + uvOffset.y);
        ivec4 indexVec = ivec4(texelFetch(tex15, uv, 0));
        int p = (indexVec.r >> ((int(vertTpage.x + vertUv.x) & widthMask) << indexShift)) & indexMask;

        // Pull actual pixel colour from CLUT
        uint pixel = texelFetch(tex15, ivec2(vertClut.x + p, vertClut.y), 0).r;
        texColour.a = float(pixel >> 15 & 0x1fu) / 31.0;
        texColour.b = float(pixel >> 10 & 0x1fu) / 31.0;
        texColour.g = float(pixel >>  5 & 0x1fu) / 31.0;
        texColour.r = float(pixel       & 0x1fu) / 31.0;
      } else if(vertBpp == 2) {
        ivec2 uv = ivec2(vertTpage.x + (vertUv.x + uvOffset.x), vertTpage.y + vertUv.y + uvOffset.y);
        uint pixel = texelFetch(tex15, uv, 0).r;
        texColour.a = float(pixel >> 15 & 0x1fu) / 31.0;
        texColour.b = float(pixel >> 10 & 0x1fu) / 31.0;
        texColour.g = float(pixel >>  5 & 0x1fu) / 31.0;
        texColour.r = float(pixel       & 0x1fu) / 31.0;
      } else {
        texColour = texture(tex24, vertUv + uvOffset);
      }

      // Discard if (0, 0, 0, 0), or if alpha is 0 and we're using texture alpha mode
      if(texColour.a == 0 && (useTextureAlpha != 0 || texColour.r == 0 && texColour.g == 0 && texColour.b == 0)) {
        discard;
      }

      // If translucent primitive and texture pixel translucency bit is set, pixel is translucent so we defer rendering
      if(discardTranslucency == 1 && translucent && texColour.a != 0 || discardTranslucency == 2 && (!translucent || texColour.a == 0)) {
        discard;
      }
    }

    outColour = clamp(outColour * texColour, 0.0, 1.0);
  } else {
    // Untextured translucent primitives don't have a translucency bit so we always discard during the appropriate discard modes
    if(discardTranslucency == 1 && translucent || discardTranslucency == 2 && !translucent) {
      discard;
    }
  }

  outColour.rgb *= recolour;

  if(alpha != -1) {
    if(useTextureAlpha == 0) {
      outColour.a = (useSmooth && translucencyMode == 1) ? alpha * smoothCoverage : alpha;
    } else {
      outColour.a *= alpha;

      if(translucencyMode == 2 || translucencyMode == 3) {
        outColour.rgb *= outColour.a;
      }
    }
  } else if(useTextureAlpha == 0) {
    if(translucent && translucencyMode == 1) { // (B+F)/2 translucency
      outColour.a = useSmooth ? 0.5 * smoothCoverage : 0.5;
    } else {
      outColour.a = 1.0;
    }
  }
}
