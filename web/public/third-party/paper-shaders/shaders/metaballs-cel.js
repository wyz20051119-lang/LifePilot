/* * * * * * * * * * * * * * * * * * * * * * * * * * * *
 *  Cel-Shaded Candy Metaballs + Manga Halftone Shader *
 *  Metaballs algorithm: Paper Shaders (Apache-2.0)    *
 *    https://github.com/paper-design/shaders          *
 *  Manga Halftone Dot Field inspired by:              *
 *    atom63/halftone-animation (MIT)                  *
 *    https://github.com/atom63/halftone-animation     *
 * * * * * * * * * * * * * * * * * * * * * * * * * * * */

import {} from '../shader-sizing.js';
import { declarePI, proceduralHash11, colorBandingFix } from '../shader-utils.js';

export const celMetaballsMeta = {
  maxColorCount: 8,
  maxBallsCount: 16
};

export const celMetaballsFragmentShader = `#version 300 es
precision mediump float;

uniform float u_time;
uniform vec2 u_resolution;
uniform float u_dpr;

uniform vec4 u_colorBack;
uniform vec4 u_colorInk;
uniform vec4 u_colorDot;
uniform vec4 u_colors[${celMetaballsMeta.maxColorCount}];
uniform float u_colorsCount;
uniform float u_size;
uniform float u_count;

in vec2 v_objectUV;
out vec4 fragColor;

${declarePI}
${proceduralHash11}

float noise1(float x) {
  float i = floor(x);
  float f = fract(x);
  float u = f * f * (3.0 - 2.0 * f);
  return mix(hash11(i), hash11(i + 1.0), u);
}

float getBallShape(vec2 uv, vec2 c, float p) {
  float s = 0.5 * length(uv - c);
  s = 1.0 - clamp(s, 0.0, 1.0);
  return pow(s, p);
}

void main() {
  vec2 shape_uv = v_objectUV + 0.5;
  const float firstFrameOffset = 2503.4;
  float t = 0.22 * (u_time + firstFrameOffset);

  vec3 totalColor = vec3(0.0);
  float totalShape = 0.0;
  float totalOpacity = 0.0;

  for (int i = 0; i < ${celMetaballsMeta.maxBallsCount}; i++) {
    if (i >= int(ceil(u_count))) break;

    float idxFract = float(i) / float(${celMetaballsMeta.maxBallsCount});
    float angle = TWO_PI * idxFract;
    float speed = 1.0 - 0.22 * idxFract;

    float nx = noise1(angle * 10.0 + float(i) * 3.1 + t * speed);
    float ny = noise1(angle * 20.0 + float(i) * 5.7 - t * speed * 0.92);
    vec2 pos = vec2(0.5) + 0.88 * (vec2(nx, ny) - 0.5);

    int safeIndex = i % int(u_colorsCount + 0.5);
    vec4 ballColor = u_colors[safeIndex];
    ballColor.rgb *= ballColor.a;

    float shape = getBallShape(shape_uv, pos, 40.0 - 26.0 * u_size);
    shape *= pow(u_size, 0.22);
    shape = smoothstep(0.0, 1.0, shape);

    totalColor += ballColor.rgb * shape;
    totalShape += shape;
    totalOpacity += ballColor.a * shape;
  }

  totalColor /= max(totalShape, 1e-4);
  totalOpacity /= max(totalShape, 1e-4);

  // Razor-sharp cel-shaded metaball contour + crisp comic ink line + cel highlight band
  float ew = max(fwidth(totalShape), 0.0045);
  float bodyMask = smoothstep(0.42, 0.42 + ew, totalShape);
  float rimOuter = smoothstep(0.394, 0.394 + ew, totalShape);
  float outlineMask = clamp(rimOuter - bodyMask, 0.0, 1.0);
  float innerHighlight = smoothstep(0.73, 0.73 + ew * 1.2, totalShape);

  vec3 bgColor = u_colorBack.rgb;
  vec3 celFill = mix(totalColor, mix(totalColor, vec3(1.0), 0.38), innerHighlight * 0.60);
  vec3 color = mix(bgColor, celFill, bodyMask * totalOpacity);
  color = mix(color, u_colorInk.rgb, outlineMask * u_colorInk.a);

  // Ultra-crisp Retina-scaled Manga Halftone Screentone Dot Field (atom63/halftone-animation)
  float dpr = max(u_dpr, 1.0);
  float gridSize = 22.0 * dpr;
  vec2 cellCoord = gl_FragCoord.xy / gridSize;
  vec2 cellCenter = (floor(cellCoord) + 0.5) * gridSize;
  vec2 cellUv = fract(cellCoord) - 0.5;
  vec2 normCell = cellCenter / max(u_resolution, vec2(1.0));

  float waveA = sin(normCell.x * 5.2 + t * 1.35 + cos(normCell.y * 4.4 - t * 0.95));
  float waveB = cos(normCell.y * 6.0 - t * 1.10 + sin(normCell.x * 3.8 + t * 0.75));
  float field = clamp(0.5 + 0.28 * waveA + 0.22 * waveB, 0.0, 1.0);

  float dotRadius = mix(0.055, 0.20, field) + bodyMask * 0.065;
  float dist = length(cellUv);
  float aa = max(fwidth(dist), 0.015);
  float dotMask = 1.0 - smoothstep(dotRadius - aa, dotRadius + aa, dist);
  float dotAlpha = u_colorDot.a * (0.48 + 0.52 * field + bodyMask * 0.36);
  color = mix(color, u_colorDot.rgb, dotMask * clamp(dotAlpha, 0.0, 0.44));

  ${colorBandingFix}
  fragColor = vec4(color, 1.0);
}
`;
