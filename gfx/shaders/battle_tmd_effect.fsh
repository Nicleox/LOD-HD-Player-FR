#version 330 core

in GS_OUT {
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

  smooth float depth;
  smooth float depthOffset;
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
uniform float discardTranslucency;
uniform int tmdTranslucency;
uniform int ctmdFlags;
uniform int effectTmdMode;
uniform int effectBlockCount;
/** Up to 16 texture blocks x 4 vec4s: [i*4+0]=(pageX,pageY,clutX,clutY), [i*4+1]=(minU,minV,maxU,maxV), [i*4+2]=(treatment,wrapU,wrapV,0), [i*4+3]=(scrollMinU,scrollMinV,scrollMaxU,scrollMaxV). */
uniform vec4 effectBlocks[64];
uniform sampler2D tex24;
uniform usampler2D tex15;

layout(location = 0) out vec4 outColour;

vec4 fetch4bit(ivec2 txTy, out uint clutWord) {
  int wordX = int(vertTpage.x) + (txTy.x >> 2);
  int wordY = int(vertTpage.y) + txTy.y;
  uint indexWord = texelFetch(tex15, ivec2(wordX, wordY), 0).r;
  int p = int((indexWord >> uint((txTy.x & 3) << 2)) & 0xfu);
  uint pixel = texelFetch(tex15, ivec2(int(vertClut.x) + p, int(vertClut.y)), 0).r;
  clutWord = pixel;
  return vec4(
    float(pixel        & 0x1fu) / 31.0,
    float(pixel >>  5u & 0x1fu) / 31.0,
    float(pixel >> 10u & 0x1fu) / 31.0,
    float(pixel >> 15u & 0x1fu) / 31.0
  );
}

float texelCoverage(uint clutWord) {
  return clutWord == 0u ? 0.0 : 1.0;
}

int wrapCoord(int c, int lo, int hi) {
  int span = hi - lo + 1;
  int r = (c - lo) % span;
  if(r < 0) {
    r += span;
  }
  return lo + r;
}

void main() {
  if(gl_FragCoord.x < scissorX || gl_FragCoord.x >= scissorX + scissorW || gl_FragCoord.y < scissorY || gl_FragCoord.y >= scissorY + scissorH) {
    discard;
  }

  if(projectionMode == 2) {
    gl_FragDepth = (depth - znear) * zdiffInv + depthOffset;
  } else {
    gl_FragDepth = gl_FragCoord.z;
  }

  bool uniformLit = (ctmdFlags & 0x10) != 0;
  bool translucent = (vertFlags & 0x8) != 0 || (ctmdFlags & 0x2) != 0;
  bool textured = (vertFlags & 0x2) != 0;
  outColour = vertColour;

  int translucencyMode = translucency + 1;
  if(translucent && (!textured || uniformLit)) {
    translucencyMode = tmdTranslucency + 1;
  }

  float smoothCoverage = 1.0;
  bool useEffectSmooth = false;
  if(textured) {
    vec4 texColour;
    int treatment = 0;
    vec4 blockBounds = vec4(0.0);
    vec4 scrollBounds = vec4(0.0, 0.0, -1.0, -1.0);
    bool blockWrapU = false;
    bool blockWrapV = false;

    if(effectTmdMode != 0 && vertBpp == 0 && translucent && discardTranslucency != 1.0) {
      int origDecision = (vertFlags >> 6) & 0x1f;
      if((vertFlags & 0x20) != 0) {
        treatment = 0;
      } else if(origDecision > 0) {
        if(origDecision <= effectBlockCount) {
          int base = (origDecision - 1) * 4;
          vec4 b = effectBlocks[base + 1];
          vec4 p = effectBlocks[base + 2];
          vec4 s = effectBlocks[base + 3];
          treatment = int(p.x + 0.5);
          blockBounds = b;
          blockWrapU = p.y > 0.5;
          blockWrapV = p.z > 0.5;
          scrollBounds = s;
        }
      } else {
        vec4 pageClut = vec4(vertTpage, vertClut);
        vec4 fBounds = faceUvBounds;
        int matchCount = 0;
        int matchedIndex = -1;
        for(int i = 0; i < 16; i++) {
          if(i >= effectBlockCount) {
            break;
          }
          int base = i * 4;
          vec4 pc = effectBlocks[base];
          vec4 b = effectBlocks[base + 1];
          if(all(lessThan(abs(pc - pageClut), vec4(0.5)))
            && fBounds.x >= b.x - 0.01 && fBounds.z <= b.z + 0.01
            && fBounds.y >= b.y - 0.01 && fBounds.w <= b.w + 0.01) {
            matchCount++;
            matchedIndex = i;
          }
        }
        if(matchCount == 1) {
          int base = matchedIndex * 4;
          vec4 b = effectBlocks[base + 1];
          vec4 p = effectBlocks[base + 2];
          vec4 s = effectBlocks[base + 3];
          treatment = int(p.x + 0.5);
          blockBounds = b;
          blockWrapU = p.y > 0.5;
          blockWrapV = p.z > 0.5;
          scrollBounds = s;
        }
      }
    }

    if(treatment == 1) {
      vec2 sampleUv = vertUv + uvOffset;
      ivec2 iMin = clamp(ivec2(floor(blockBounds.xy + 0.5)), ivec2(0), ivec2(255));
      ivec2 iMax = clamp(ivec2(floor(blockBounds.zw + 0.5)), iMin, ivec2(255));

      // Distort only within the curtain, fixing the taps at atlas boundaries.
      vec2 local = (vertUv - vec2(iMin)) / max(vec2(iMax - iMin), vec2(1.0));
      vec2 side = min(local, vec2(1.0) - local);
      if(effectTmdMode == 3) {
        float envelope = smoothstep(0.0, 0.16, side.x) * smoothstep(0.0, 0.10, side.y);
        sampleUv.x += envelope * (0.65 * sin(local.y * 12.56637) + 0.25 * sin(local.y * 31.41593));
      }
      bool hasScrollRect = scrollBounds.z >= scrollBounds.x && scrollBounds.w >= scrollBounds.y;
      ivec2 sMin = iMin;
      ivec2 sMax = iMax;
      bool inScrollY = blockWrapV;
      if(hasScrollRect) {
        sMin = clamp(ivec2(floor(scrollBounds.xy + 0.5)), iMin, iMax);
        sMax = clamp(ivec2(floor(scrollBounds.zw + 0.5)), sMin, iMax);
        inScrollY = vertUv.y >= float(sMin.y) - 0.01 && vertUv.y <= float(sMax.y) + 1.01;
      }
      int vLo = hasScrollRect ? sMin.y : iMin.y;
      int vHi = hasScrollRect ? sMax.y : iMax.y;

      int nx = blockWrapU ? wrapCoord(int(floor(sampleUv.x)), iMin.x, iMax.x) : clamp(int(floor(sampleUv.x)), iMin.x, iMax.x);
      bool nxInScroll = !hasScrollRect || (nx >= sMin.x && nx <= sMax.x);
      bool nyWrap = hasScrollRect ? (inScrollY && nxInScroll) : blockWrapV;
      int ny = nyWrap ? wrapCoord(int(floor(sampleUv.y)), vLo, vHi) : clamp(int(floor(sampleUv.y)), iMin.y, iMax.y);
      uint wNearest;
      fetch4bit(ivec2(nx, ny), wNearest);
      if(texelCoverage(wNearest) <= 0.0) {
        discard;
      }

      vec2 coord = sampleUv - 0.5;
      vec2 baseUv = floor(coord);
      vec2 f = coord - baseUv;
      ivec2 iBase = ivec2(baseUv);

      int x0 = blockWrapU ? wrapCoord(iBase.x, iMin.x, iMax.x) : clamp(iBase.x, iMin.x, iMax.x);
      int x1 = blockWrapU ? wrapCoord(iBase.x + 1, iMin.x, iMax.x) : clamp(iBase.x + 1, iMin.x, iMax.x);
      bool x0InScroll = !hasScrollRect || (x0 >= sMin.x && x0 <= sMax.x);
      bool x1InScroll = !hasScrollRect || (x1 >= sMin.x && x1 <= sMax.x);
      bool wrapY0 = hasScrollRect ? (inScrollY && x0InScroll) : blockWrapV;
      bool wrapY1 = hasScrollRect ? (inScrollY && x1InScroll) : blockWrapV;

      int y0Clamp = clamp(iBase.y, iMin.y, iMax.y);
      int y1Clamp = clamp(iBase.y + 1, iMin.y, iMax.y);
      int y00 = wrapY0 ? wrapCoord(iBase.y, vLo, vHi) : y0Clamp;
      int y01 = wrapY0 ? wrapCoord(iBase.y + 1, vLo, vHi) : y1Clamp;
      int y10 = wrapY1 ? wrapCoord(iBase.y, vLo, vHi) : y0Clamp;
      int y11 = wrapY1 ? wrapCoord(iBase.y + 1, vLo, vHi) : y1Clamp;

      uint w00Word, w10Word, w01Word, w11Word;
      vec4 c00 = fetch4bit(ivec2(x0, y00), w00Word);
      vec4 c10 = fetch4bit(ivec2(x1, y10), w10Word);
      vec4 c01 = fetch4bit(ivec2(x0, y01), w01Word);
      vec4 c11 = fetch4bit(ivec2(x1, y11), w11Word);

      float cov00 = texelCoverage(w00Word);
      float cov10 = texelCoverage(w10Word);
      float cov01 = texelCoverage(w01Word);
      float cov11 = texelCoverage(w11Word);

      bool anyWrapped = y00 != y0Clamp || y01 != y1Clamp || y10 != y0Clamp || y11 != y1Clamp;
      float wx0 = 1.0 - f.x;
      float wx1 = f.x;
      if(hasScrollRect && anyWrapped && x0InScroll != x1InScroll) {
        if(x0InScroll == nxInScroll) {
          wx0 = 1.0;
          wx1 = 0.0;
        } else {
          wx0 = 0.0;
          wx1 = 1.0;
        }
      }
      float w00 = wx0 * (1.0 - f.y);
      float w10 = wx1 * (1.0 - f.y);
      float w01 = wx0 * f.y;
      float w11 = wx1 * f.y;

      float coverage = w00 * cov00 + w10 * cov10 + w01 * cov01 + w11 * cov11;
      if(coverage <= 0.0) {
        discard;
      }

      // Filter emitted colour in linear light. Coverage remains a separate PS1 blend weight.
      // Subtractive and half-blended surfaces keep their original palette response.
      bool emitted = (translucencyMode == 2 || translucencyMode == 4);
      if(emitted) {
        c00.rgb = pow(c00.rgb, vec3(2.2));
        c10.rgb = pow(c10.rgb, vec3(2.2));
        c01.rgb = pow(c01.rgb, vec3(2.2));
        c11.rgb = pow(c11.rgb, vec3(2.2));
      }
      vec3 rgbSum = c00.rgb * (w00 * cov00) + c10.rgb * (w10 * cov10) + c01.rgb * (w01 * cov01) + c11.rgb * (w11 * cov11);
      if(emitted) {
        rgbSum = pow(rgbSum / coverage, vec3(1.0 / 2.2)) * coverage;
      }
      bool isAdditive = translucencyMode == 2 || translucencyMode == 3 || translucencyMode == 4;
      // Retain nearest-pixel ownership and the original texture. Feather the inside of
      // translucent cutouts where the old bilinear filter stopped at half intensity.
      if(effectTmdMode >= 2 && coverage < 1.0) {
        float feather = smoothstep(0.25, 0.97, coverage);
        rgbSum *= feather;
        coverage *= feather;
        if(coverage <= 0.00001) {
          discard;
        }
      }
      texColour.rgb = isAdditive ? rgbSum : (rgbSum / coverage);
      if(effectTmdMode >= 3) {
        float edge = 1.0;
        if(effectTmdMode == 3) {
          edge = mix(0.60, 1.0, smoothstep(0.0, 0.08, side.x));
        } else if(effectTmdMode == 4) {
          edge = mix(0.32, 1.0, smoothstep(0.0, 0.13, side.x));
        } else if(effectTmdMode == 5) {
          edge = mix(0.45, 1.0, smoothstep(0.0, 0.10, side.y));
        }
        if(isAdditive) {
          texColour.rgb *= edge;
          // Lift the dim coloured shoulders of emitted light without whitening its core.
          if(effectTmdMode >= 5 && (translucencyMode == 2 || translucencyMode == 4)) {
            texColour.rgb += 0.14 * texColour.rgb * (1.0 - clamp(texColour.rgb, 0.0, 1.0));
          }
        } else {
          coverage *= edge;
        }
      }
      texColour.a = 1.0 / 31.0;
      smoothCoverage = coverage;
      useEffectSmooth = true;
    } else {
      if(vertBpp == 0 || vertBpp == 1) {
        ivec2 uv = ivec2(vertTpage.x + (vertUv.x + uvOffset.x) * widthMultiplier, vertTpage.y + vertUv.y + uvOffset.y);
        ivec4 indexVec = ivec4(texelFetch(tex15, uv, 0));
        int p = (indexVec.r >> ((int(vertTpage.x + vertUv.x) & widthMask) << indexShift)) & indexMask;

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

      if(texColour.a == 0 && texColour.r == 0 && texColour.g == 0 && texColour.b == 0) {
        discard;
      }

      if(discardTranslucency == 1 && translucent && texColour.a != 0 || discardTranslucency == 2 && (!translucent || texColour.a == 0)) {
        discard;
      }
    }

    outColour = clamp(outColour * texColour, 0.0, 1.0);
  } else {
    if(discardTranslucency == 1 && translucent || discardTranslucency == 2 && !translucent) {
      discard;
    }
  }

  outColour.rgb *= recolour;

  if(translucent && translucencyMode == 1) {
    outColour.a = useEffectSmooth ? 0.5 * smoothCoverage : 0.5;
  } else {
    outColour.a = 1.0;
  }
}
