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
  smooth vec3 viewPos;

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
uniform float effectTimeSeconds;
uniform int effectBlockCount;
uniform int depthAvailable;
uniform int usePs1Depth;
uniform sampler2D opaqueDepthCopy;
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
  // GLSL leaves integer remainder with a negative operand undefined.
  int delta = c - lo;
  int r = delta < 0 ? span - 1 - ((-1 - delta) % span) : delta % span;
  return lo + r;
}

// Analytic curl of a band-limited noise potential, in texel space. Each
// wave's velocity is perpendicular to its wave vector, so divergence is zero.
vec2 curtainFlow(vec2 uv, float time) {
  const vec3 kx = vec3(0.08, -0.19, 0.33);
  const vec3 ky = vec3(0.21, 0.13, 0.39);
  vec3 phase = uv.x * kx + uv.y * ky + time * vec3(1.17, -0.83, 1.91);
  vec3 wave = cos(phase) * vec3(2.2, 1.1, 0.34);
  return vec2(dot(wave, ky), -dot(wave, kx));
}

// Cubic B-spline weights for offsets -1, 0, 1, 2. Nonnegative weights keep
// both decoded light and transparent coverage within the source range.
vec4 cubicWeights(float t) {
  float s = 1.0 - t;
  return vec4(s*s*s, 4.0 - 6.0*t*t + 3.0*t*t*t,
              4.0 - 6.0*s*s + 3.0*s*s*s, t*t*t) / 6.0;
}

vec4 cubicLight(ivec2 origin, vec2 f, ivec2 lo, ivec2 hi, bool wrapU,
                bool wrapV, int vLo, int vHi, int xLo, int xHi) {
  vec4 wx = cubicWeights(f.x);
  vec4 wy = cubicWeights(f.y);
  ivec4 rows = origin.y + ivec4(-1, 0, 1, 2);
  for(int j = 0; j < 4; j++) {
    rows[j] = wrapV ? wrapCoord(rows[j], vLo, vHi) : clamp(rows[j], lo.y, hi.y);
  }
  vec4 light = vec4(0.0);
  for(int i = 0; i < 4; i++) {
    int x = origin.x + i - 1;
    x = wrapU ? wrapCoord(x, lo.x, hi.x) : clamp(x, lo.x, hi.x);
    x = clamp(x, xLo, xHi);
    for(int j = 0; j < 4; j++) {
      uint word;
      vec3 rgb = fetch4bit(ivec2(x, rows[j]), word).rgb;
      light += vec4(pow(max(rgb, vec3(0.0)), vec3(2.2)), 1.0) * (wx[i] * wy[j] * texelCoverage(word));
    }
  }
  return light;
}

void main() {
  // Evaluate derivatives before any non-uniform discard. Unlit DEFF rings lack
  // normals, so use the view-space tangents of the rounded surface.
  float silhouette = 1.0;
  if(effectTmdMode == 6 && projectionMode != 0.0) {
    vec3 normal = cross(dFdx(viewPos), dFdy(viewPos));
    float lengthProduct = dot(normal, normal) * dot(viewPos, viewPos);
    if(lengthProduct > 1e-16) {
      float ndotv = clamp(abs(dot(normal, -viewPos)) * inversesqrt(lengthProduct), 0.0, 1.0);
      silhouette = pow(max(ndotv, 0.0), 0.45);
    }
  }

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

    if(effectTmdMode == 8 && discardTranslucency != 1.0) {
      vec2 span = max(faceUvBounds.zw - faceUvBounds.xy, vec2(1.0));
      vec2 local = (vertUv - faceUvBounds.xy) / span;
      float r = length(local * 2.0 - 1.0);
      float aa = max(fwidth(r), 0.02);
      float edge = 1.0 - smoothstep(0.92 - aa, 1.0, r);
      float core = exp(-2.3 * r * r) * edge;
      if(core <= 0.002) {
        discard;
      }
      texColour = vec4(vec3(core), 1.0 / 31.0);
      smoothCoverage = core;
      useEffectSmooth = true;
    } else if(treatment == 1) {
      vec2 sampleUv = vertUv + uvOffset;
      ivec2 iMin = clamp(ivec2(floor(blockBounds.xy + 0.5)), ivec2(0), ivec2(255));
      ivec2 iMax = clamp(ivec2(floor(blockBounds.zw + 0.5)), iMin, ivec2(255));

      // Distort only within the curtain, fixing the taps at atlas boundaries.
      vec2 local = (vertUv - vec2(iMin)) / max(vec2(iMax - iMin), vec2(1.0));
      vec2 side = min(local, vec2(1.0) - local);
      if(effectTmdMode == 3 || effectTmdMode == 4) {
        float envelope = smoothstep(0.0, 0.16, side.x) * smoothstep(0.0, 0.10, side.y);
        float amplitude = effectTmdMode == 3 ? 1.0 : 0.35;
        sampleUv += envelope * amplitude * curtainFlow(vertUv - vec2(iMin), effectTimeSeconds);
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

      float coverage;
      vec3 rgbSum;
      if(translucencyMode == 2 || translucencyMode == 4) {
        // A partial-width scroll seam must never mix wrapped and stationary
        // columns. Extend the nearest pixel's side through the outer taps too.
        int xLo = iMin.x;
        int xHi = iMax.x;
        if(hasScrollRect && inScrollY && (iBase.y - 1 < vLo || iBase.y + 2 > vHi)) {
          if(nxInScroll) {
            xLo = sMin.x;
            xHi = sMax.x;
          } else if(nx < sMin.x) {
            xHi = sMin.x - 1;
          } else {
            xLo = sMax.x + 1;
          }
        }
        vec4 light = cubicLight(iBase, f, iMin, iMax, blockWrapU, nyWrap, vLo, vHi, xLo, xHi);
        coverage = light.a;
        if(coverage <= 0.0) {
          discard;
        }
        rgbSum = pow(max(light.rgb / coverage, vec3(0.0)), vec3(1.0 / 2.2)) * coverage;
      } else {
        // Preserve subtractive darkness and half-blended palette response.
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

        coverage = w00 * cov00 + w10 * cov10 + w01 * cov01 + w11 * cov11;
        if(coverage <= 0.0) {
          discard;
        }
        rgbSum = c00.rgb * (w00 * cov00) + c10.rgb * (w10 * cov10) + c01.rgb * (w01 * cov01) + c11.rgb * (w11 * cov11);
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

  if(useEffectSmooth && effectTmdMode >= 3 && effectTmdMode <= 7 && translucencyMode != 3 && projectionMode != 0.0) {
    float fade = silhouette;
    if(depthAvailable != 0) {
      float scene = texelFetch(opaqueDepthCopy, ivec2(gl_FragCoord.xy), 0).r;
      // PS1 perspective divides only XY, then uses a linear 0..1,000,000
      // orthographic Z. Its zdiffInv is 1/H, not inverse depth range.
      // Keep face-averaged Z for the depth test but feather per fragment.
      bool ps1 = projectionMode == 1.0;
      float fragment = ps1 && usePs1Depth != 0 ? depth * 0.5 + 0.5 : gl_FragDepth;
      float depthRange = ps1 ? 1000000.0 : 1.0 / zdiffInv;
      if(scene < 1.0) {
        fade *= smoothstep(0.0, 36.0, (scene - fragment) * depthRange);
      }
    }
    if(translucencyMode == 1) {
      outColour.a *= fade;
    } else {
      outColour.rgb *= fade;
    }
  }
}
