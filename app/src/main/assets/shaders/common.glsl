// ---------------------------------------------------------------------------
// Shared by every fragment shader. The loader prepends the precision header
// and this file, so the app (GLES 2) and the browser preview (WebGL 1) run
// exactly the same code.
// ---------------------------------------------------------------------------
uniform float uTime;    // seconds since the current scene started (kept small for precision)
uniform float uFade;    // 0 = black ... 1 = full brightness (dip-to-black between showcase acts)
uniform float uUi;      // 1 = home screen: calmer under the rows and the clock; 0 = full-screen showcase
uniform vec2  uScreen;  // output surface size in pixels
uniform vec4  uGlass0;  // frosted-glass panel in surface pixels (x0, y0, x1, y1, GL origin bottom-left)
uniform vec4  uGlass1;
uniform vec2  uGlassR;  // corner radius of both panels in pixels
uniform float uGlassOn; // 0 = no panel on screen: every glass test is skipped

float h21(vec2 p) { p = fract(p * vec2(123.34, 456.21)); p += dot(p, p + 45.32); return fract(p.x * p.y); }
float h11(float p) { p = fract(p * .1031); p *= p + 33.33; p *= p + p; return fract(p); }

// Value noise from a 256x256 table of random bytes: the texture unit's bilinear
// filter does the interpolation, which is several times cheaper than hashing
// four corners on a small GPU.
uniform sampler2D uNoise;
float noise(vec2 p) {
  vec2 i = floor(p), f = fract(p);
  f = f * f * (3. - 2. * f);
  return texture2D(uNoise, (i + f + .5) * (1. / 256.)).r;
}
// +-1/2 step of the output from the same table: one texture read instead of a
// hash. Kept at full precision, so every screen pixel lands on its own texel.
// The 4K renderer writes 10-bit video and defines a finer step.
#ifndef DITHER_STEP
#define DITHER_STEP (1. / 255.)
#endif
float dither(vec2 px) { return (texture2D(uNoise, px * (1. / 256.)).r - .5) * DITHER_STEP; }

float n1(float x) {
  float i = floor(x), f = fract(x);
  f = f * f * (3. - 2. * f);
  return texture2D(uNoise, vec2((i + f + .5) * (1. / 256.), .5 / 256.)).r;
}

float fbm(vec2 p) {
  float v = 0., a = .5; mat2 m = mat2(1.6, 1.2, -1.2, 1.6);
  for (int i = 0; i < 5; i++) { v += a * noise(p); p = m * p; a *= .5; }
  return v;
}
float fbm4(vec2 p) {
  float v = 0., a = .5; mat2 m = mat2(1.6, 1.2, -1.2, 1.6);
  for (int i = 0; i < 4; i++) { v += a * noise(p); p = m * p; a *= .5; }
  return v;
}
float fbm3(vec2 p) {
  float v = 0., a = .5; mat2 m = mat2(1.6, 1.2, -1.2, 1.6);
  for (int i = 0; i < 3; i++) { v += a * noise(p); p = m * p; a *= .5; }
  return v;
}
float f1(float x) { return .5 * n1(x) + .25 * n1(x * 2.13 + 1.7) + .125 * n1(x * 4.31 + 3.1); }

float boxDist(vec2 p, vec4 r, float rad) {
  vec2 c = (r.xy + r.zw) * .5, h = (r.zw - r.xy) * .5;
  vec2 q = abs(p - c) - h + rad;
  return length(max(q, 0.)) + min(max(q.x, q.y), 0.) - rad;
}

bool inBox(vec2 p, vec4 r) { return p.x > r.x - 1. && p.x < r.z + 1. && p.y > r.y - 1. && p.y < r.w + 1.; }

// 1 inside a glass panel, 0 outside, anti-aliased at the rounded edge.
float glass(vec2 px) {
  if (uGlassOn < .5) return 0.;
  float g = 0.;
  if (inBox(px, uGlass0)) g = clamp(.5 - boxDist(px, uGlass0, uGlassR.x), 0., 1.);
  if (inBox(px, uGlass1)) g = max(g, clamp(.5 - boxDist(px, uGlass1, uGlassR.y), 0., 1.));
  return g;
}

// Picture grading shared by all passes: soft vignette, calmer under the UI, global fade.
float grade(vec2 uv) {
  vec2 q = uv - .5;
  float v = 1. - dot(q, q) * .8;
  float ui = mix(.5, 1., smoothstep(0., .45, uv.y)) * mix(.7, 1., smoothstep(0., .6, length(vec2(uv.x, 1. - uv.y))));
  return v * mix(1., ui, uUi) * uFade;
}
