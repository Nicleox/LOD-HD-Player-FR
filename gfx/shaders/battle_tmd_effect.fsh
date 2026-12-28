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
  flat int faceUvValid;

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

layout(std140) uniform effectShapes {
  vec4 effectShapeData[1024];
};

uniform vec3 recolour;
uniform vec2 uvOffset;
uniform float discardTranslucency;
uniform int tmdTranslucency;
uniform int ctmdFlags;
uniform int effectTmdMode;
uniform int effectRectCount;
uniform int effectRectOverflowMode;
/** Up to 8 entries x 3 vec4s: [i*3+0]=(tpageX,tpageY,clutX,clutY), [i*3+1]=(minU,minV,maxU,maxV), [i*3+2]=(treatment,shapeId,usedClutMask,0). */
uniform vec4 effectRects[24];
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

float texelCoverage(vec4 c) {
  return (c.r == 0.0 && c.g == 0.0 && c.b == 0.0 && c.a == 0.0) ? 0.0 : 1.0;
}

float sourceFormulaCoverage(vec2 sampleUv, ivec2 iMin, ivec2 iMax) {
  ivec2 iNearest = clamp(ivec2(floor(sampleUv)), iMin, iMax);
  if(texelCoverage(fetch4bit(iNearest)) <= 0.0) {
    return 0.0;
  }
  vec2 coord = sampleUv - 0.5;
  vec2 baseUv = floor(coord);
  vec2 f = coord - baseUv;
  ivec2 iBase = ivec2(baseUv);
  float c00 = texelCoverage(fetch4bit(clamp(iBase, iMin, iMax)));
  float c10 = texelCoverage(fetch4bit(clamp(iBase + ivec2(1, 0), iMin, iMax)));
  float c01 = texelCoverage(fetch4bit(clamp(iBase + ivec2(0, 1), iMin, iMax)));
  float c11 = texelCoverage(fetch4bit(clamp(iBase + ivec2(1, 1), iMin, iMax)));
  float w00 = (1.0 - f.x) * (1.0 - f.y);
  float w10 = f.x * (1.0 - f.y);
  float w01 = (1.0 - f.x) * f.y;
  float w11 = f.x * f.y;
  return w00 * c00 + w10 * c10 + w01 * c01 + w11 * c11;
}

float sampleShapeCurve(vec4 c0, vec4 c1, float x) {
  float t = clamp(x, 0.0, 1.0) * 7.0;
  int i0 = min(int(floor(t)), 6);
  float f = t - float(i0);
  float stops[8] = float[8](c0.x, c0.y, c0.z, c0.w, c1.x, c1.y, c1.z, c1.w);
  return mix(stops[i0], stops[i0 + 1], f);
}

float evalDataShapeBrightness(int shapeIndex, vec2 uv) {
  int base = shapeIndex * 4;
  vec4 header = effectShapeData[base];
  vec4 params = effectShapeData[base + 1];
  vec4 c0 = effectShapeData[base + 2];
  vec4 c1 = effectShapeData[base + 3];
  int kind = int(header.x + 0.5);
  float edge = max(abs(uv.x - 0.5), abs(uv.y - 0.5));

  if(kind == 1) {
    float rn = clamp(length(uv - header.yz) / max(header.w, 1e-4), 0.0, 1.0);
    float edgeMask = 1.0 - smoothstep(0.46, 0.495, edge);
    return clamp(sampleShapeCurve(c0, c1, rn) * edgeMask, 0.0, 1.0);
  }
  if(kind == 2) {
    float b = sampleShapeCurve(c0, c1, uv.x);
    if(params.x > 0.0) {
      b *= smoothstep(0.0, params.x, uv.y) * (1.0 - smoothstep(1.0 - params.x, 1.0, uv.y));
    }
    return clamp(b, 0.0, 1.0);
  }
  if(kind == 3) {
    float b = sampleShapeCurve(c0, c1, uv.y);
    if(params.x > 0.0) {
      b *= smoothstep(0.0, params.x, uv.x) * (1.0 - smoothstep(1.0 - params.x, 1.0, uv.x));
    }
    return clamp(b, 0.0, 1.0);
  }
  if(kind == 4) {
    vec2 d = uv - header.yz;
    float rn = clamp(length(d) / max(header.w, 1e-4), 0.0, 1.0);
    float b = sampleShapeCurve(c0, c1, rn);
    if(params.x > 0.0 && params.y != 0.0) {
      float angle = atan(d.y, d.x);
      float lobe = pow(max(0.5 + 0.5 * cos(params.x * (angle - params.w)), 0.0), max(params.z, 0.01));
      float env = smoothstep(0.02, 0.15, rn) * (1.0 - smoothstep(0.4, 1.0, rn));
      b += params.y * lobe * env;
    }
    float edgeMask = 1.0 - smoothstep(0.46, 0.495, edge);
    return clamp(b * edgeMask, 0.0, 1.0);
  }
  return 0.0;
}

vec3 samplePaletteRamp(float brightness, int usedMask) {
  float b = clamp(brightness, 0.0, 1.0);
  if(b <= 0.0 || usedMask == 0) {
    return vec3(0.0);
  }
  float maxLum = 0.0;
  for(int i = 0; i < 16; i++) {
    if(((usedMask >> i) & 1) == 0) {
      continue;
    }
    uint px = texelFetch(tex15, ivec2(int(vertClut.x) + i, int(vertClut.y)), 0).r;
    if(px == 0u) {
      continue;
    }
    vec3 c = vec3(float(px & 0x1fu), float((px >> 5u) & 0x1fu), float((px >> 10u) & 0x1fu)) / 31.0;
    float lum = dot(c, vec3(0.299, 0.587, 0.114));
    maxLum = max(maxLum, lum);
  }
  if(maxLum <= 0.0) {
    return vec3(0.0);
  }
  float lowL = 0.0;
  vec3 lowC = vec3(0.0);
  float highL = 2.0;
  vec3 highC = vec3(0.0);
  for(int i = 0; i < 16; i++) {
    if(((usedMask >> i) & 1) == 0) {
      continue;
    }
    uint px = texelFetch(tex15, ivec2(int(vertClut.x) + i, int(vertClut.y)), 0).r;
    if(px == 0u) {
      continue;
    }
    vec3 c = vec3(float(px & 0x1fu), float((px >> 5u) & 0x1fu), float((px >> 10u) & 0x1fu)) / 31.0;
    float l = dot(c, vec3(0.299, 0.587, 0.114)) / maxLum;
    if(l <= b && l >= lowL) {
      lowL = l;
      lowC = c;
    }
    if(l >= b && l <= highL) {
      highL = l;
      highC = c;
    }
  }
  if(highL > 1.5 || highL - lowL <= 1e-5) {
    return lowC;
  }
  return mix(lowC, highC, clamp((b - lowL) / (highL - lowL), 0.0, 1.0));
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
    int shapeId = 0;
    int usedClutMask = 0;

    if(effectTmdMode != 0 && vertBpp == 0 && translucent && faceUvValid != 0 && discardTranslucency != 1.0) {
      treatment = effectRectOverflowMode;
      vec4 pageClut = vec4(vertTpage, vertClut);
      for(int i = 0; i < 8; i++) {
        if(i >= effectRectCount) {
          break;
        }
        int base = i * 3;
        vec4 pc = effectRects[base];
        vec4 b = effectRects[base + 1];
        if(all(lessThan(abs(pc - pageClut), vec4(0.5))) && all(lessThan(abs(b - faceUvBounds), vec4(0.5)))) {
          vec4 p = effectRects[base + 2];
          treatment = int(p.x + 0.5);
          shapeId = int(p.y + 0.5);
          usedClutMask = int(p.z + 0.5);
          break;
        }
      }
    }

    vec2 sampleUv = vertUv + uvOffset;
    if(treatment == 2 && effectTmdMode == 2 && shapeId >= 100 && shapeId < 356) {
      ivec2 iMin = clamp(ivec2(floor(faceUvBounds.xy + uvOffset + 0.5)), ivec2(0), ivec2(255));
      ivec2 iMax = clamp(ivec2(floor(faceUvBounds.zw + uvOffset + 0.5)), iMin, ivec2(255));
      float sourceCoverage = sourceFormulaCoverage(sampleUv, iMin, iMax);
      if(sourceCoverage <= 0.0) {
        discard;
      }
      vec2 rectSize = max(faceUvBounds.zw - faceUvBounds.xy + 1.0, vec2(1.0));
      vec2 spriteUv = (sampleUv - faceUvBounds.xy) / rectSize;
      float brightness = evalDataShapeBrightness(shapeId - 100, spriteUv);
      if(brightness <= 0.001) {
        discard;
      }
      vec3 shapeRgb = samplePaletteRamp(brightness, usedClutMask);
      bool isAdditive = translucencyMode == 2 || translucencyMode == 3 || translucencyMode == 4;
      texColour = vec4(isAdditive ? shapeRgb * sourceCoverage : shapeRgb, 1.0 / 31.0);
      smoothCoverage = sourceCoverage;
      useEffectSmooth = true;
    } else if(treatment == 1 || treatment == 2) {
      ivec2 iMin = clamp(ivec2(floor(faceUvBounds.xy + uvOffset + 0.5)), ivec2(0), ivec2(255));
      ivec2 iMax = clamp(ivec2(floor(faceUvBounds.zw + uvOffset + 0.5)), iMin, ivec2(255));
      vec2 coord = sampleUv - 0.5;
      vec2 baseUv = floor(coord);
      vec2 f = coord - baseUv;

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

      float w00 = (1.0 - f.x) * (1.0 - f.y);
      float w10 = f.x * (1.0 - f.y);
      float w01 = (1.0 - f.x) * f.y;
      float w11 = f.x * f.y;

      float coverage = w00 * cov00 + w10 * cov10 + w01 * cov01 + w11 * cov11;
      if(coverage <= 0.0) {
        discard;
      }

      vec3 rgbSum = c00.rgb * (w00 * cov00) + c10.rgb * (w10 * cov10) + c01.rgb * (w01 * cov01) + c11.rgb * (w11 * cov11);
      bool isAdditive = translucencyMode == 2 || translucencyMode == 3 || translucencyMode == 4;
      texColour.rgb = isAdditive ? rgbSum : (rgbSum / coverage);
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
