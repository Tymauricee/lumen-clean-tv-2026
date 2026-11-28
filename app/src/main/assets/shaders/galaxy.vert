// Galaxie: a spiral galaxy from the density-wave model. Every star moves on its
// own ellipse; the ellipses are turned a little further with every radius, and
// where neighbouring orbits crowd together the spiral arms appear. The arms are
// a traffic jam, not a fixed structure: the stars stream through them, and gas
// lights up pink and blue while it passes through (star formation).
attribute float aId;
uniform float uTime;
uniform vec4  uCam;     // yaw, pitch, distance, focal length
uniform vec3  uView;    // screen offset x, y and roll
uniform vec2  uScreen;
uniform float uKind;    // 0 stars, 1 dust, 2 star-forming regions, 3 background stars, 4 core glow
uniform float uPointScale; // 1 live; smaller for the dense 4K offline render
uniform float uGain;
uniform float uUi;
uniform float uFade;
varying vec3  vCol;
varying float vSharp;
varying float vAlpha;

float hs(float n, float k) {
  vec3 p3 = fract(vec3(n, k, n + k * 7.13) * .1031);
  p3 += dot(p3, p3.zyx + 31.32);
  return fract((p3.x + p3.y) * p3.z);
}

// grade() from common.glsl (which only fragment shaders get), once per point:
// vignette, calmer under the UI, fade. It changes slowly across the screen, so
// this looks the same as grading every pixel of every point, at a tiny cost.
float gradeAt(vec2 uv) {
  vec2 q = uv - .5;
  float v = 1. - dot(q, q) * .8;
  float ui = mix(.5, 1., smoothstep(0., .45, uv.y)) * mix(.7, 1., smoothstep(0., .6, length(vec2(uv.x, 1. - uv.y))));
  return v * mix(1., ui, uUi) * uFade;
}

const float TWIST = 6.0;   // how far the orbits turn per unit radius

// Minor / major axis of the orbit at radius a. Elongated inside (a small bar),
// rounder outside, so neighbouring orbits crowd evenly and the arms stay clear.
float ratio(float a) {
  return 1. - min(.6, .65 / (a * TWIST + .45)) * smoothstep(0., .08, a) * (1. - smoothstep(1., 1.5, a));
}

vec3 orbit(float a, float th, float y, out float dens) {
  float k = ratio(a), dl = 1. - k;
  float c = cos(th), s = sin(th);
  vec2 e = vec2(a * c, a * k * s);
  float ph = a * TWIST + uTime * .006;
  float cp = cos(ph), sp = sin(ph);
  // how tightly neighbouring orbits are packed here: > 1 inside an arm
  dens = 1. / max(.35, 1. - dl * s * s + a * dl * TWIST * sin(2. * th));
  return vec3(e.x * cp - e.y * sp, y, e.x * sp + e.y * cp);
}

void main() {
  float id = aId;
  float r1 = hs(id, 1.), r2 = hs(id, 2.), r3 = hs(id, 3.), r4 = hs(id, 4.), r5 = hs(id, 5.), r6 = hs(id, 6.);
  float g = sqrt(-2. * log(max(r4, 1e-5))) * cos(6.2831853 * r5);   // normal distribution
  vec3 P;
  vec3 col = vec3(0.);
  float size;
  float sharp = 16.;
  float alpha = 1.;
  float dens = 1.;
  if (uKind < .5) {                                    // stars
    bool bulge = r6 < .10;
    float a = bulge ? .09 * -log(max(r1, 1e-4)) : .27 * (-log(max(r1, 1e-4)) - log(max(r2, 1e-4)));
    if (a > 1.4) a = 1.4 * r5;                          // no pile-up at the rim
    float th = r3 * 6.2831853 + uTime * .010 / (a + .045);
    P = orbit(a, th, g * (.012 + .09 * exp(-a / .075)), dens);
    float hot = clamp((dens - 1.25) * 1.4 + (r2 - .5) * .5, 0., 1.);
    vec3 warm = vec3(1., .80, .58);
    col = bulge ? warm * (.8 + .4 * r2) : mix(mix(warm, vec3(.95, .93, 1.), r5), vec3(.62, .76, 1.), hot);
    col *= (.38 + 1.9 * pow(r2, 10.)) * (bulge ? .6 : 1.) * (.75 + .3 * dens);
    size = (1.5 + 2.2 * pow(r2, 6.)) * 4.;
  } else if (uKind < 1.5) {                            // dust lanes, on the inner edge of the arms
    float a = .18 + .95 * sqrt(r1);
    float th = r3 * 6.2831853 + uTime * .010 / (a + .045);
    P = orbit(a, th, g * .008, dens);
    float d2;
    vec3 unused = orbit(a, th + .22, 0., d2);
    alpha = smoothstep(1.35, 2.0, d2) * (.12 + .12 * r2);
    size = 10. + 26. * r5;
    sharp = 5.;
  } else if (uKind < 2.5) {                            // star-forming regions light up inside the arms
    float a = .22 + .9 * r1;
    float th = r3 * 6.2831853 + uTime * .010 / (a + .045);
    P = orbit(a, th, g * .01, dens);
    col = mix(vec3(1., .30, .55), vec3(.55, .72, 1.), step(.55, r2)) * smoothstep(1.5, 2.2, dens) * (.35 + .6 * r5);
    size = 4. + 12. * r5 * r5;
    sharp = 9.;
  } else if (uKind < 3.5) {                            // far background stars on a sphere
    float z = r1 * 2. - 1., ang = r2 * 6.2831853, rr = sqrt(1. - z * z);
    P = vec3(rr * cos(ang), z, rr * sin(ang)) * 40.;
    col = mix(vec3(1., .85, .7), vec3(.75, .85, 1.), r3) * (.15 + 1.2 * pow(r4, 12.));
    size = (1.3 + 1.6 * pow(r4, 8.)) * 4.;
  } else if (r6 < .05) {                              // soft glow of the core
    float a = .05 * -log(max(r1, 1e-4));
    P = orbit(a, r3 * 6.2831853, g * .03, dens);
    col = vec3(1., .78, .52) * .026;
    size = 60. + 200. * r2;
    sharp = 5.5;
  } else {                                             // unresolved starlight that traces the arms
    float a = .25 * (-log(max(r1, 1e-4)) - log(max(r2, 1e-4)));
    if (a > 1.35) a = 1.35 * r5;
    float th = r3 * 6.2831853 + uTime * .010 / (a + .045);
    P = orbit(a, th, g * .02, dens);
    float arm = smoothstep(1.1, 2.0, dens);
    col = mix(vec3(1., .82, .62) * .03, vec3(.55, .68, 1.) * .06, arm) * (.5 + .9 * arm);
    size = 22. + 44. * r5;
    sharp = 5.;
  }

  // camera: orbit around the galaxy, look down at an angle
  float cy = cos(uCam.x), sy = sin(uCam.x);
  vec3 p = vec3(cy * P.x + sy * P.z, P.y, -sy * P.x + cy * P.z);
  float cp = cos(uCam.y), sp = sin(uCam.y);
  p = vec3(p.x, cp * p.y + sp * p.z, -sp * p.y + cp * p.z);
  p.z += uCam.z;
  vSharp = -5.7707802 * sharp;   // -4 / ln 2 * sharp, for exp2 in the fragment shader
  if (p.z < .05) { vCol = vec3(0.); vAlpha = 0.; gl_Position = vec4(3., 3., 0., 1.); gl_PointSize = 1.; return; }
  vec2 s = p.xy * uCam.w / p.z;
  float cr = cos(uView.z), sr = sin(uView.z);
  s = vec2(cr * s.x - sr * s.y, sr * s.x + cr * s.y);
  gl_Position = vec4(s.x * uScreen.y / uScreen.x + uView.x, s.y + uView.y, 0., 1.);
  float persp = (uKind > 2.5 && uKind < 3.5) ? 1. : clamp(1.8 / p.z, .7, 1.5);
  gl_PointSize = max(1., size * uScreen.y / 1080. * persp * uPointScale);
  vCol = col * uGain * gradeAt(clamp(gl_Position.xy * .5 + .5, 0., 1.));
  vAlpha = alpha * min(1., uFade * 1.5);
}
