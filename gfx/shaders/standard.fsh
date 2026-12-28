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
  bool useSmooth = smoothSprite == 1.0 && vertBpp == 0;
  bool useMath = smoothSprite == 2.0 && vertBpp == 0;

  // Textured
  if(textured) {
    vec4 texColour;
    if(useMath) {
      if(discardTranslucency == 1.0 && translucent) {
        discard;
      }

      vec2 spriteUv = (vertUv + uvOffset - spriteRect.xy) / max(spriteRect.zw, vec2(1.0));
      vec2 p = spriteUv - 0.5;
      float edge = max(abs(p.x), abs(p.y));
      float r = length(p);
      float dLong = abs(p.x + p.y) * 0.70710678;
      float dShort = abs(p.x - p.y) * 0.70710678;
      float pxDiagLong = fwidth(p.x - p.y) * 0.70710678;
      float pxDiagShort = fwidth(p.x + p.y) * 0.70710678;
      float pxR = max(fwidth(p.x), fwidth(p.y));

      float quadMask = 1.0 - smoothstep(0.455, 0.488, edge);
      if(quadMask <= 0.0) {
        discard;
      }

      // Smooth rounded white core with lilac-blue falloff
      float coreHot = pow(max(1.0 - smoothstep(0.035, 0.17, r), 0.0), 1.30);
      float coreHalo = pow(max(1.0 - smoothstep(0.02, 0.285, r), 0.0), 1.05);
      vec3 starRgb = vec3(coreHot * 1.18) + vec3(0.76, 0.70, 1.00) * (coreHalo * vec3(1.24, 1.20, 1.46));

      // Two long diagonal rays (top-left to bottom-right), thin, soft, purple tips
      float lenLong = 0.635;
      float tLong = clamp(dLong / lenLong, 0.0, 1.0);
      float wLong = 0.098 * pow(max(1.0 - tLong, 0.0), 0.52) + 0.002;
      float wLongEff = max(wLong, pxDiagLong * 0.85);
      float acrossLong = pow(max(1.0 - smoothstep(0.0, wLongEff, dShort), 0.0), 1.45) * (wLong / wLongEff);
      float alongLong = (1.0 - smoothstep(0.06, lenLong, dLong)) * smoothstep(0.10, 0.21, dLong);
      float longTipGlow = (1.0 - smoothstep(0.28, lenLong, dLong)) * smoothstep(0.16, 0.30, dLong);
      float longVal = acrossLong * (alongLong * 1.18 + longTipGlow * 0.62);
      vec3 tintLong = mix(vec3(0.74, 0.68, 1.00), vec3(0.44, 0.34, 0.80), smoothstep(0.18, 0.90, tLong));
      starRgb += tintLong * longVal;

      // Two short diagonal rays (top-right to bottom-left), thin, soft, purple tips
      float lenShort = 0.48;
      float tShort = clamp(dShort / lenShort, 0.0, 1.0);
      float wShort = 0.088 * pow(max(1.0 - tShort, 0.0), 0.56) + 0.002;
      float wShortEff = max(wShort, pxDiagShort * 0.85);
      float acrossShort = pow(max(1.0 - smoothstep(0.0, wShortEff, dLong), 0.0), 1.45) * (wShort / wShortEff);
      float alongShort = (1.0 - smoothstep(0.06, lenShort, dShort)) * smoothstep(0.10, 0.21, dShort);
      float shortVal = acrossShort * alongShort * 1.16;
      vec3 tintShort = mix(vec3(0.72, 0.66, 1.00), vec3(0.40, 0.30, 0.74), smoothstep(0.18, 0.90, tShort));
      starRgb += tintShort * shortVal;

      // Faint dark-blue thin soft ring
      float rRing = 0.415;
      float wRing = 0.066;
      float wRingEff = max(wRing, pxR * 0.85);
      float ringVal = pow(max(1.0 - smoothstep(0.0, wRingEff, abs(r - rRing)), 0.0), 1.25) * (wRing / wRingEff);
      starRgb += vec3(0.072, 0.066, 0.285) * ringVal;

      starRgb = clamp(starRgb * quadMask, 0.0, 1.0);
      if(starRgb.r <= 0.0 && starRgb.g <= 0.0 && starRgb.b <= 0.0) {
        discard;
      }

      texColour = vec4(starRgb, 1.0 / 31.0);
    } else if(useSmooth) {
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
