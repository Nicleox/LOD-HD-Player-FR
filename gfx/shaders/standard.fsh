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

layout(std140) uniform effectShapes {
  vec4 effectShapeData[1024];
};

uniform vec3 recolour;
uniform vec2 uvOffset;
uniform float translucency;
uniform float discardTranslucency;
uniform float alpha;
uniform float useTextureAlpha;
uniform float smoothSprite;
uniform vec4 spriteRect;
uniform int spriteUsedClutMask;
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

float bsplineWeight(float x) {
  float ax = abs(x);
  if(ax < 1.0) {
    return (4.0 - 6.0 * ax * ax + 3.0 * ax * ax * ax) / 6.0;
  }
  if(ax < 2.0) {
    float t = 2.0 - ax;
    return (t * t * t) / 6.0;
  }
  return 0.0;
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

float linStep(float e0, float e1, float x) {
  return clamp((x - e0) / (e1 - e0), 0.0, 1.0);
}

vec3 radialRamp5(
  float r,
  vec3 c0, float r0,
  vec3 c1, float r1,
  vec3 c2, float r2,
  vec3 c3, float r3,
  vec3 c4, float r4
) {
  vec3 c = c0;
  c = mix(c, c1, linStep(r0, r1, r));
  c = mix(c, c2, linStep(r1, r2, r));
  c = mix(c, c3, linStep(r2, r3, r));
  c = mix(c, c4, smoothstep(r3, r4, r));
  return c;
}

// Unit peak keeps the authored flare centre. The wider tail scatters light off axis.
float opticalGlow(float distanceFromAxis, float coreWidth, float haloWidth) {
  float core = distanceFromAxis / coreWidth;
  float wing = distanceFromAxis / haloWidth;
  return 0.8 * exp(-core * core) + 0.2 / (1.0 + wing * wing);
}

// Analytic untextured SDF modes (negative smoothSprite values).
float evalProceduralMask(int mode, vec2 uv) {
  if(mode == -1) {
    // Soft glowing circular bokeh dot (PixelParticle).
    float r = length(uv - 0.5) * 2.0;
    float aa = max(fwidth(r), 0.04);
    float edge = 1.0 - smoothstep(1.0 - aa, 1.0, r);
    return clamp(opticalGlow(r, 0.34, 0.62) * edge, 0.0, 1.0);
  }
  if(mode == -2) {
    // Anti-aliased symmetric capsule streak with core + dual-lobe glow (sparks, hit streaks, LineParticle).
    float across = abs(uv.x - 0.5) * 2.0;
    float along = clamp(uv.y, 0.0, 1.0);
    float endDist = max(0.0, abs(along - 0.5) - 0.34) / 0.16;
    float d = length(vec2(across, endDist));
    float aa = max(fwidth(d), 0.04);
    float edge = 1.0 - smoothstep(1.0 - aa, 1.0, d);
    float core = exp(-4.8 * across * across);
    float halo = opticalGlow(across, 0.38, 0.72);
    return clamp(mix(halo, core, 0.55) * edge, 0.0, 1.0);
  }
  if(mode == -3) {
    // Soft lateral cross-width falloff for ray fans (AdditionStarburstEffect10, GradientRaysEffect24).
    float across = abs(uv.x - 0.5) * 2.0;
    float aa = max(fwidth(across), 0.02);
    float lat = pow(max(1.0 - across, 0.0), 1.35) * (1.0 - smoothstep(1.0 - aa, 1.0, across));
    float glow = opticalGlow(across, 0.32, 0.58) * (1.0 - smoothstep(0.86, 1.0, across));
    return clamp(mix(lat, glow, 0.45), 0.0, 1.0);
  }
  if(mode == -4) {
    // Analytic dual-lobe PSF + subtle outer ring for lens flares (LensFlareEffect50).
    float r = length(uv - 0.5) * 2.0;
    float aa = max(fwidth(r), 0.03);
    float edge = 1.0 - smoothstep(0.88 - aa, 1.0, r);
    float psf = opticalGlow(r, 0.24, 0.52);
    float ring = exp(-42.0 * (r - 0.68) * (r - 0.68)) * 0.28;
    return clamp((psf + ring) * edge, 0.0, 1.0);
  }
  if(mode == -5) {
    // Capsule-SDF electric bolt segment: hot narrow filament + wide plasma halo + rounded joints.
    float across = abs(uv.x - 0.5) * 2.0;
    float along = clamp(uv.y, 0.0, 1.0);
    float endDist = max(0.0, abs(along - 0.5) - 0.34) / 0.16;
    float d = length(vec2(across, endDist));
    float aa = max(fwidth(d), 0.04);
    float edge = 1.0 - smoothstep(1.0 - aa, 1.0, d);
    float core = exp(-14.0 * across * across);
    float halo = opticalGlow(across, 0.36, 0.72);
    return clamp(mix(halo * 0.82, 1.0, core) * edge, 0.0, 1.0);
  }
  return 1.0;
}

vec3 applyProceduralTint(int mode, vec2 uv, vec3 baseRgb, float mask, float flareAa) {
  vec3 safeRgb = clamp(baseRgb, vec3(0.0), vec3(1.0));
  if(mode == -4) {
    // Subtle chromatic dispersion across the outer lens-flare ring.
    float r = length(uv - 0.5) * 2.0;
    float edge = 1.0 - smoothstep(0.88 - flareAa, 1.0, r);
    vec3 chroma = vec3(
      exp(-48.0 * (r - 0.63) * (r - 0.63)),
      exp(-48.0 * (r - 0.68) * (r - 0.68)),
      exp(-48.0 * (r - 0.73) * (r - 0.73))
    );
    float peak = max(safeRgb.r, max(safeRgb.g, safeRgb.b));
    return safeRgb * mask + chroma * (0.20 * peak * edge);
  }
  if(mode == -5) {
    // Hot white-tinted core inside a saturated electric plasma halo.
    float across = abs(uv.x - 0.5) * 2.0;
    float core = exp(-14.0 * across * across);
    float peak = max(safeRgb.r, max(safeRgb.g, safeRgb.b));
    vec3 hotRgb = mix(safeRgb, vec3(peak), core * 0.75);
    return hotRgb * mask;
  }
  return safeRgb * mask;
}

float flareRay(vec2 p, float angleRad, float len, float baseW, float pxSize, float taperPow, float acrossPow) {
  float ca = cos(angleRad);
  float sa = sin(angleRad);
  float along = p.x * ca + p.y * sa;
  if(along <= 0.0 || along >= len) {
    return 0.0;
  }
  float perp = abs(-p.x * sa + p.y * ca);
  float t = clamp(along / len, 0.0, 1.0);
  float w = baseW * pow(max(1.0 - t, 0.0), taperPow) + 0.0012;
  float wEff = max(w, pxSize * 0.85);
  float across = pow(max(1.0 - smoothstep(0.0, wEff, perp), 0.0), acrossPow) * (w / wEff);
  float fade = (1.0 - smoothstep(len * 0.15, len, along)) * smoothstep(0.005, 0.075, along);
  return across * fade;
}

float flareRayPair(vec2 p, float angleRad, float len, float baseW, float pxSize, float taperPow, float acrossPow, float fadeInEnd) {
  float ca = cos(angleRad);
  float sa = sin(angleRad);
  float along = abs(p.x * ca + p.y * sa);
  if(along >= len) {
    return 0.0;
  }
  float perp = abs(-p.x * sa + p.y * ca);
  float t = clamp(along / len, 0.0, 1.0);
  float w = baseW * pow(max(1.0 - t, 0.0), taperPow) + 0.0012;
  float wEff = max(w, pxSize * 0.85);
  float across = pow(max(1.0 - smoothstep(0.0, wEff, perp), 0.0), acrossPow) * (w / wEff);
  float fade = (1.0 - smoothstep(len * 0.12, len, along)) * smoothstep(0.005, fadeInEnd, along);
  return across * fade;
}

vec3 evalTeardrop(vec2 uv, float pxX, vec3 cCore, vec3 cMid, vec3 cOuter, float bodyW, float coreW, float yMid, float coreBot) {
  float x = abs(uv.x - 0.5);
  float y = uv.y;
  float topFrac = linStep(0.015, 0.175, y);
  float topDome = sqrt(max(1.0 - (1.0 - topFrac) * (1.0 - topFrac), 0.0));
  float tailFrac = 1.0 - linStep(0.19, 0.96, y);
  float hwScale = topDome * (0.18 + 0.82 * pow(max(tailFrac, 0.0), 0.58));

  float wOuter = max(bodyW * hwScale, 0.006);
  float wOuterEff = max(wOuter, pxX * 0.85);
  float d = x / wOuterEff;
  float envY = smoothstep(0.01, 0.105, y) * (1.0 - smoothstep(0.54, 0.96, y));
  float body = clamp(1.0 - linStep(0.32, 1.00, d), 0.0, 1.0) * envY * (wOuter / wOuterEff);

  float coreTopFrac = linStep(0.055, 0.14, y);
  float coreTop = sqrt(max(1.0 - (1.0 - coreTopFrac) * (1.0 - coreTopFrac), 0.0));
  float coreTail = 1.0 - linStep(yMid, coreBot, y);
  float wCore = max(coreW * coreTop * (0.20 + 0.80 * pow(max(coreTail, 0.0), 0.55)), 0.004);
  float wCoreEff = max(wCore, pxX * 0.85);
  float dc = x / wCoreEff;
  float coreEnvY = smoothstep(0.055, 0.115, y) * (1.0 - smoothstep(yMid + 0.12, coreBot, y));
  float core = (1.0 - smoothstep(0.62, 1.08, dc)) * coreEnvY * (wCore / wCoreEff);

  vec3 rgb = mix(cOuter, cMid, linStep(0.10, 0.72, body)) * pow(max(body, 0.0), 0.90);
  rgb = mix(rgb, cCore, clamp(core, 0.0, 1.0));
  float edgeY = smoothstep(0.008, 0.032, y) * (1.0 - smoothstep(0.92, 0.98, y));
  float qm = edgeY * (1.0 - smoothstep(0.42, 0.49, x));
  return clamp(rgb * qm, 0.0, 1.0);
}

vec3 evalStar12(vec2 p, float pxDiagLong, float pxDiagShort, float pxR) {
  float edge = max(abs(p.x), abs(p.y));
  float r = length(p);
  float dLong = abs(p.x + p.y) * 0.70710678;
  float dShort = abs(p.x - p.y) * 0.70710678;

  float quadMask = 1.0 - smoothstep(0.455, 0.488, edge);
  if(quadMask <= 0.0) {
    return vec3(0.0);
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

  return clamp(starRgb * quadMask, 0.0, 1.0);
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

vec3 evalMathShape(int shape, vec2 uv, float pxSize, float pxX, float pxDiagLong, float pxDiagShort, float pxR) {
  vec2 p = uv - 0.5;
  if(shape == 12) {
    return evalStar12(p, pxDiagLong, pxDiagShort, pxR);
  }
  if(shape == 25) {
    return evalTeardrop(uv, pxX, vec3(1.00, 1.00, 1.00), vec3(0.48, 0.93, 0.28), vec3(0.24, 0.78, 0.04), 0.290, 0.145, 0.35, 0.64);
  }
  if(shape == 26) {
    return evalTeardrop(uv, pxX, vec3(1.00, 0.48, 0.64), vec3(1.00, 0.10, 0.32), vec3(0.62, 0.00, 0.09), 0.242, 0.134, 0.33, 0.61);
  }

  float edge = max(abs(p.x), abs(p.y));
  float qm = 1.0 - smoothstep(0.455, 0.492, edge);
  if(qm <= 0.0) {
    return vec3(0.0);
  }

  float r = length(p);
  float deg = 0.0174532925;
  if(shape == 4) {
    vec2 d = uv - vec2(0.493, 0.514);
    float r4 = length(d);
    float r4m = 1.0 - smoothstep(0.465, 0.496, edge);
    vec3 rgb = radialRamp5(r4,
      vec3(1.00, 1.00, 1.00), 0.095,
      vec3(0.75, 0.75, 0.75), 0.180,
      vec3(0.37, 0.37, 0.37), 0.270,
      vec3(0.14, 0.14, 0.14), 0.370,
      vec3(0.00, 0.00, 0.00), 0.490);
    float rays = flareRay(d, 45.0 * deg, 0.70, 0.056, pxSize, 0.18, 1.35) * 1.45
               + flareRay(d, 136.0 * deg, 0.54, 0.048, pxSize, 0.24, 1.38) * 1.25
               + flareRay(d, 224.0 * deg, 0.62, 0.052, pxSize, 0.20, 1.36) * 1.35
               + flareRay(d, 315.0 * deg, 0.57, 0.050, pxSize, 0.22, 1.38) * 1.30;
    // Four-point white sparkle. Diffuse a fraction of the ray energy around each diagonal.
    float across = abs(abs(d.x) - abs(d.y)) * 0.70710678;
    float halo = opticalGlow(across, 0.105, 0.16) * (1.0 - smoothstep(0.08, 0.56, r4));
    return clamp((rgb + vec3(0.88 * rays + 0.16 * halo)) * r4m, 0.0, 1.0);
  }
  if(shape == 6) {
    vec3 rgb = radialRamp5(r,
      vec3(0.965), 0.155,
      vec3(0.810), 0.230,
      vec3(0.650), 0.330,
      vec3(0.420), 0.405,
      vec3(0.000), 0.478);
    // Retain the authored radial ramp and taper the scattered light before the quad edge.
    vec3 glow = vec3(0.965 * opticalGlow(r, 0.31, 0.37));
    return clamp(mix(rgb, glow, 0.18) * qm, 0.0, 1.0);
  }
  if(shape == 9 || shape == 14) {
    bool isPink = shape == 9;
    vec2 d = uv - vec2(0.501, 0.501);
    float rc = length(d);
    vec3 tint = isPink ? vec3(0.88, 0.50, 0.58) : vec3(0.58, 0.50, 0.88);
    vec3 rgb;
    if(isPink) {
      rgb = radialRamp5(rc,
        vec3(1.00, 0.95, 0.96), 0.032,
        vec3(0.62, 0.34, 0.42), 0.092,
        vec3(0.25, 0.13, 0.16), 0.172,
        vec3(0.10, 0.055, 0.055), 0.320,
        vec3(0.0), 0.485);
    } else {
      rgb = radialRamp5(rc,
        vec3(1.00, 0.96, 1.00), 0.028,
        vec3(0.31, 0.30, 0.68), 0.070,
        vec3(0.105, 0.105, 0.220), 0.142,
        vec3(0.072, 0.072, 0.135), 0.325,
        vec3(0.0), 0.488);
    }
    float rays = flareRay(d, 356.0 * deg, 0.47, 0.020, pxSize, 0.65, 1.50) * 0.44
               + flareRay(d, 176.0 * deg, 0.47, 0.020, pxSize, 0.65, 1.50) * 0.42
               + flareRay(d, 45.0 * deg, 0.44, 0.018, pxSize, 0.68, 1.55) * 0.34
               + flareRay(d, 225.0 * deg, 0.44, 0.018, pxSize, 0.68, 1.55) * 0.32
               + flareRay(d, 116.0 * deg, 0.35, 0.016, pxSize, 0.72, 1.60) * 0.22
               + flareRay(d, 296.0 * deg, 0.35, 0.016, pxSize, 0.72, 1.60) * 0.22;
    vec3 res = rgb + tint * rays;
    if(!isPink) {
      float shortSpikes = flareRayPair(d, 6.5 * deg, 0.27, 0.028, pxSize, 0.98, 1.32, 0.034) * 0.46
                        + flareRayPair(d, 30.0 * deg, 0.19, 0.018, pxSize, 0.98, 1.32, 0.034) * 0.18
                        + flareRayPair(d, 51.0 * deg, 0.25, 0.026, pxSize, 0.98, 1.32, 0.034) * 0.34
                        + flareRayPair(d, 67.0 * deg, 0.24, 0.022, pxSize, 0.98, 1.32, 0.034) * 0.28
                        + flareRayPair(d, 97.0 * deg, 0.29, 0.030, pxSize, 0.98, 1.32, 0.034) * 0.58
                        + flareRayPair(d, 126.0 * deg, 0.29, 0.028, pxSize, 0.98, 1.32, 0.034) * 0.48
                        + flareRayPair(d, 141.0 * deg, 0.25, 0.024, pxSize, 0.98, 1.32, 0.034) * 0.36;
      res += vec3(0.54, 0.54, 0.98) * shortSpikes;
    }
    return clamp(res * qm, 0.0, 1.0);
  }
  if(shape == 10) {
    float r10 = length(uv - vec2(0.487, 0.489));
    vec3 rgb = radialRamp5(r10,
      vec3(0.451, 0.384, 0.416), 0.175,
      vec3(0.390, 0.330, 0.360), 0.220,
      vec3(0.240, 0.200, 0.220), 0.280,
      vec3(0.090, 0.080, 0.085), 0.330,
      vec3(0.000, 0.000, 0.000), 0.375);
    return clamp(rgb * qm, 0.0, 1.0);
  }
  if(shape == 13) {
    vec2 d = uv - vec2(0.477, 0.494);
    float r13 = length(d);
    vec3 rgb = radialRamp5(r13,
      vec3(1.00, 1.00, 1.00), 0.115,
      vec3(0.89, 0.85, 0.83), 0.175,
      vec3(0.61, 0.50, 0.48), 0.255,
      vec3(0.41, 0.32, 0.29), 0.340,
      vec3(0.00, 0.00, 0.00), 0.425);
    float wRing = 0.024;
    float wRingEff = max(wRing, pxSize * 0.90);
    float ring = pow(max(1.0 - smoothstep(0.0, wRingEff, abs(r13 - 0.332)), 0.0), 1.35) * (wRing / wRingEff);
    rgb += vec3(0.14, 0.10, 0.09) * ring;
    float rays = flareRay(d, 9.0 * deg, 0.41, 0.028, pxSize, 0.65, 1.45) * 0.26
               + flareRay(d, 39.0 * deg, 0.42, 0.030, pxSize, 0.65, 1.45) * 0.30
               + flareRay(d, 69.0 * deg, 0.38, 0.026, pxSize, 0.68, 1.45) * 0.22
               + flareRay(d, 102.0 * deg, 0.43, 0.028, pxSize, 0.65, 1.45) * 0.28
               + flareRay(d, 161.0 * deg, 0.44, 0.030, pxSize, 0.65, 1.45) * 0.30
               + flareRay(d, 191.0 * deg, 0.43, 0.028, pxSize, 0.65, 1.45) * 0.25
               + flareRay(d, 223.0 * deg, 0.41, 0.030, pxSize, 0.65, 1.45) * 0.34
               + flareRay(d, 247.0 * deg, 0.46, 0.028, pxSize, 0.65, 1.45) * 0.26
               + flareRay(d, 278.0 * deg, 0.43, 0.028, pxSize, 0.65, 1.45) * 0.26
               + flareRay(d, 309.0 * deg, 0.39, 0.026, pxSize, 0.68, 1.45) * 0.20
               + flareRay(d, 337.0 * deg, 0.39, 0.026, pxSize, 0.68, 1.45) * 0.20;
    return clamp((rgb + vec3(0.60, 0.48, 0.45) * rays) * qm, 0.0, 1.0);
  }
  if(shape == 15) {
    float r15 = length(uv - vec2(0.485, 0.507));
    vec3 rgb = radialRamp5(r15,
      vec3(1.00, 1.00, 1.00), 0.140,
      vec3(0.00, 1.00, 0.97), 0.238,
      vec3(0.00, 0.63, 0.60), 0.310,
      vec3(0.00, 0.50, 0.47), 0.390,
      vec3(0.00, 0.00, 0.00), 0.488);
    return clamp(rgb * qm, 0.0, 1.0);
  }
  if(shape == 16) {
    float r16 = length(uv - vec2(0.532, 0.512));
    vec3 rgb = radialRamp5(r16,
      vec3(1.000), 0.055,
      vec3(0.840), 0.135,
      vec3(0.580), 0.235,
      vec3(0.220), 0.335,
      vec3(0.000), 0.455);
    return clamp(rgb * qm, 0.0, 1.0);
  }
  if(shape == 17) {
    vec3 rgb = radialRamp5(r,
      vec3(1.00, 1.00, 0.82), 0.048,
      vec3(0.56, 0.48, 0.26), 0.115,
      vec3(0.21, 0.17, 0.06), 0.210,
      vec3(0.09, 0.07, 0.00), 0.330,
      vec3(0.00, 0.00, 0.00), 0.485);
    float rays = flareRay(p, 356.0 * deg, 0.42, 0.020, pxSize, 0.65, 1.50) * 0.24
               + flareRay(p, 175.0 * deg, 0.42, 0.020, pxSize, 0.65, 1.50) * 0.24
               + flareRay(p, 118.0 * deg, 0.38, 0.019, pxSize, 0.68, 1.55) * 0.28
               + flareRay(p, 299.0 * deg, 0.35, 0.019, pxSize, 0.68, 1.55) * 0.24
               + flareRay(p, 29.0 * deg, 0.31, 0.018, pxSize, 0.72, 1.60) * 0.19
               + flareRay(p, 209.0 * deg, 0.31, 0.018, pxSize, 0.72, 1.60) * 0.19
               + flareRay(p, 75.0 * deg, 0.32, 0.018, pxSize, 0.72, 1.60) * 0.19
               + flareRay(p, 255.0 * deg, 0.32, 0.018, pxSize, 0.72, 1.60) * 0.19
               + flareRay(p, 165.0 * deg, 0.30, 0.017, pxSize, 0.72, 1.60) * 0.14
               + flareRay(p, 345.0 * deg, 0.30, 0.017, pxSize, 0.72, 1.60) * 0.14;
    return clamp((rgb + vec3(0.95, 0.84, 0.44) * rays) * qm, 0.0, 1.0);
  }
  if(shape == 18) {
    float r18 = length(uv - vec2(0.5625, 0.5625));
    vec3 rgb = radialRamp5(r18,
      vec3(1.00, 0.84, 0.23), 0.115,
      vec3(0.97, 0.72, 0.26), 0.205,
      vec3(0.95, 0.44, 0.03), 0.285,
      vec3(0.32, 0.05, 0.00), 0.365,
      vec3(0.00, 0.00, 0.00), 0.425);
    return clamp(rgb * qm, 0.0, 1.0);
  }
  if(shape == 19) {
    vec3 rgb = radialRamp5(r,
      vec3(1.00, 1.00, 1.00), 0.115,
      vec3(0.60, 0.24, 1.00), 0.168,
      vec3(0.24, 0.00, 0.56), 0.215,
      vec3(0.06, 0.00, 0.16), 0.265,
      vec3(0.00, 0.00, 0.04), 0.480);
    float outerFade = 1.0 - smoothstep(0.41, 0.488, r);
    return clamp(rgb * outerFade * qm, 0.0, 1.0);
  }
  if(shape == 21) {
    vec3 rgb = radialRamp5(r,
      vec3(1.00, 1.00, 1.00), 0.115,
      vec3(1.00, 0.78, 0.34), 0.176,
      vec3(0.62, 0.46, 0.02), 0.245,
      vec3(0.26, 0.19, 0.00), 0.360,
      vec3(0.00, 0.00, 0.00), 0.486);
    float rays = flareRay(p, 11.0 * deg, 0.41, 0.058, pxSize, 0.48, 1.32) * 0.68
               + flareRay(p, 54.0 * deg, 0.43, 0.064, pxSize, 0.46, 1.30) * 0.72
               + flareRay(p, 101.0 * deg, 0.40, 0.058, pxSize, 0.48, 1.32) * 0.58
               + flareRay(p, 127.0 * deg, 0.35, 0.050, pxSize, 0.54, 1.40) * 0.30
               + flareRay(p, 176.0 * deg, 0.42, 0.058, pxSize, 0.48, 1.32) * 0.54
               + flareRay(p, 229.0 * deg, 0.41, 0.056, pxSize, 0.50, 1.32) * 0.52
               + flareRay(p, 273.0 * deg, 0.46, 0.064, pxSize, 0.44, 1.28) * 0.74
               + flareRay(p, 318.0 * deg, 0.43, 0.060, pxSize, 0.48, 1.32) * 0.66;
    vec3 spikeCol = mix(vec3(1.00, 0.92, 0.58), vec3(0.76, 0.56, 0.02), linStep(0.15, 0.34, r));
    return clamp((rgb + spikeCol * rays) * qm, 0.0, 1.0);
  }
  if(shape == 22) {
    float r22 = length(uv - vec2(0.478, 0.503));
    vec3 rgb = radialRamp5(r22,
      vec3(0.161), 0.055,
      vec3(0.320), 0.185,
      vec3(0.640), 0.352,
      vec3(0.460), 0.390,
      vec3(0.000), 0.445);
    return clamp(rgb * qm, 0.0, 1.0);
  }
  return vec3(0.0);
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
  bool useMath = smoothSprite >= 2.0 && vertBpp == 0;
  int mathShape = int(smoothSprite + 0.5);

  // Textured
  if(textured) {
    vec4 texColour;
    if(useMath) {
      if(discardTranslucency == 1.0 && translucent) {
        discard;
      }

      vec2 spriteUv = (vertUv + uvOffset - spriteRect.xy) / max(spriteRect.zw, vec2(1.0));
      if(mathShape >= 100 && mathShape < 356) {
        vec2 sampleUv = vertUv + uvOffset;
        vec2 minUv = spriteRect.xy + uvOffset;
        vec2 maxUv = minUv + max(spriteRect.zw - 1.0, 0.0);
        ivec2 iMin = ivec2(floor(minUv + 0.5));
        ivec2 iMax = ivec2(floor(maxUv + 0.5));
        float sourceCoverage = sourceFormulaCoverage(sampleUv, iMin, iMax);
        if(sourceCoverage <= 0.0) {
          discard;
        }
        float brightness = evalDataShapeBrightness(mathShape - 100, spriteUv);
        if(brightness <= 0.001) {
          discard;
        }
        vec3 shapeRgb = samplePaletteRamp(brightness, spriteUsedClutMask);
        bool isAdditive = translucencyMode == 2 || translucencyMode == 3 || translucencyMode == 4;
        texColour = vec4(isAdditive ? shapeRgb * sourceCoverage : shapeRgb, 1.0 / 31.0);
        smoothCoverage = sourceCoverage;
        useSmooth = true;
      } else {
        vec2 p = spriteUv - 0.5;
        float pxDiagLong = fwidth(p.x - p.y) * 0.70710678;
        float pxDiagShort = fwidth(p.x + p.y) * 0.70710678;
        float pxR = max(fwidth(p.x), fwidth(p.y));
        float pxX = fwidth(spriteUv.x);
        float pxSize = max(pxX, fwidth(spriteUv.y));

        vec3 shapeRgb = evalMathShape(mathShape, spriteUv, pxSize, pxX, pxDiagLong, pxDiagShort, pxR);
        if(shapeRgb.r <= 0.0 && shapeRgb.g <= 0.0 && shapeRgb.b <= 0.0) {
          discard;
        }

        texColour = vec4(shapeRgb, 1.0 / 31.0);
      }
    } else if(useSmooth && translucencyMode == 3) {
      // Subtractive (B_MINUS_F) 4x4 cubic B-spline contour reconstruction: eliminates blocky
      // stair-steps on small dark cutout sprites (e.g. Miranda's 32x16 transform feathers) with
      // zero ringing, zero additive glow, and no linear-light brightening.
      vec2 sampleUv = vertUv + uvOffset;
      vec2 minUv = spriteRect.xy + uvOffset;
      vec2 maxUv = minUv + max(spriteRect.zw - 1.0, 0.0);
      vec2 coord = sampleUv - 0.5;
      vec2 baseUv = floor(coord);
      vec2 f = coord - baseUv;

      ivec2 iMin = ivec2(floor(minUv + 0.5));
      ivec2 iMax = ivec2(floor(maxUv + 0.5));
      ivec2 iBase = ivec2(baseUv);

      float coverage = 0.0;
      float stpWeight = 0.0;
      vec3 rgbSum = vec3(0.0);
      for(int dy = -1; dy <= 2; dy++) {
        float wy = bsplineWeight(f.y - float(dy));
        for(int dx = -1; dx <= 2; dx++) {
          float w = wy * bsplineWeight(f.x - float(dx));
          vec4 c = fetch4bit(clamp(iBase + ivec2(dx, dy), iMin, iMax));
          float cov = texelCoverage(c);
          float wCov = w * cov;
          coverage += wCov;
          stpWeight += w * (c.a != 0.0 ? 1.0 : 0.0);
          rgbSum += c.rgb * wCov;
        }
      }

      // Hoist screen-space derivative before conditional discards for AMD/Intel/Mesa spec safety.
      float covFw = fwidth(coverage);
      if(coverage <= 0.001 || (useTextureAlpha != 0.0 && stpWeight <= 0.0)) {
        discard;
      }
      bool sampleHasStp = stpWeight >= 0.5 * coverage;
      if(discardTranslucency == 1.0 && translucent && sampleHasStp || discardTranslucency == 2.0 && (!translucent || !sampleHasStp)) {
        discard;
      }

      float aa = clamp(covFw * 0.75, 0.05, 0.28);
      float contour = smoothstep(0.42 - aa, 0.58 + aa, coverage);
      if(contour <= 0.001) {
        discard;
      }
      vec3 rgbMean = rgbSum / coverage;
      texColour.rgb = sampleHasStp ? (rgbMean * contour) : rgbMean;
      texColour.a = sampleHasStp ? (1.0 / 31.0) : 0.0;
      smoothCoverage = contour;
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

      // Filter emitted colour in linear light. Coverage remains a separate PS1 blend weight.
      // Subtractive and half-blended surfaces keep their original palette response.
      bool emitted = sampleHasStp && (translucencyMode == 2 || translucencyMode == 4);
      if(emitted) {
        c00.rgb = pow(max(c00.rgb, vec3(0.0)), vec3(2.2));
        c10.rgb = pow(max(c10.rgb, vec3(0.0)), vec3(2.2));
        c01.rgb = pow(max(c01.rgb, vec3(0.0)), vec3(2.2));
        c11.rgb = pow(max(c11.rgb, vec3(0.0)), vec3(2.2));
      }
      vec3 rgbSum = c00.rgb * (w00 * cov00) + c10.rgb * (w10 * cov10) + c01.rgb * (w01 * cov01) + c11.rgb * (w11 * cov11);
      if(emitted) {
        rgbSum = pow(max(rgbSum / coverage, vec3(0.0)), vec3(1.0 / 2.2)) * coverage;
      }
      bool isAdditive = sampleHasStp && (translucencyMode == 2 || translucencyMode == 4);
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
    int procMode = int(smoothSprite + (smoothSprite < 0.0 ? -0.5 : 0.5));
    if(procMode < 0) {
      // Hoist derivative before discard for non-NVIDIA GLSL portability.
      float procR = length(vertUv - 0.5) * 2.0;
      float procFlareAa = max(fwidth(procR), 0.03);
      float procMask = evalProceduralMask(procMode, vertUv);
      if(procMask <= 0.001) {
        discard;
      }
      if(translucencyMode == 1) {
        smoothCoverage = procMask;
        useSmooth = true;
      } else {
        outColour.rgb = applyProceduralTint(procMode, vertUv, outColour.rgb, procMask, procFlareAa);
      }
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
