// Silk, Kosmos and Tageszeit. Rendered into a low-resolution buffer (the
// pictures are soft by nature); stars are drawn separately at full resolution.
// Alpha = how much of the star layer this pixel hides (mountains, dust).
uniform vec2  uRes;      // render target size in pixels
uniform vec3  uTint;     // colour of the focused app
uniform vec2  uCam;      // parallax camera, follows the focus
uniform vec4  uRipple;   // x, y (uv), age (s), strength
uniform float uSceneA;   // current scene: 0 silk, 1 cosmos, 2 dusk
uniform float uSceneB;   // previous scene (cross-fade source)
uniform float uMix;      // cross-fade progress 0..1
uniform float uSun;      // real sun elevation, -1..1 (35 degrees = 1)
uniform float uSunX;     // sun azimuth mapped to screen x
uniform float uMoon;     // moon phase angle in radians (0 new, pi full)
varying vec2 vUv;

vec4 silk(vec2 uv) {
  float asp = uRes.x / uRes.y;
  vec2 p = (uv - .5) * vec2(asp, 1.) * 1.7 + uCam * .5;
  float t = uTime * .045;
  vec2 q = vec2(fbm3(p + vec2(0., t)), fbm3(p + vec2(5.2, 1.3) - t)) * 1.1;
  vec2 r = vec2(fbm3(p + 2.8 * q + vec2(1.7, 9.2) + t * 1.3), fbm3(p + 2.8 * q + vec2(8.3, 2.8) - t * .9)) * 1.1;
  float f = fbm4(p + 2.6 * r);
  vec3 col = mix(vec3(.010, .010, .028), vec3(.11, .06, .34), smoothstep(.2, .95, length(q)));
  col = mix(col, uTint, smoothstep(.38, .95, f) * .9);
  float sheen = pow(.5 + .5 * sin(f * 15. + r.x * 6. - uTime * .35), 10.);
  col += (uTint * .7 + .25) * sheen * .22 * smoothstep(.3, .8, f);
  return vec4(col, 1.);
}

vec4 cosmos(vec2 uv) {
  float asp = uRes.x / uRes.y;
  vec2 p = (uv - .5) * vec2(asp, 1.);
  float n  = fbm4(p * 2.0 + uCam * .25 + vec2(uTime * .008, 0.));
  float n2 = fbm4(p * 3.4 - uCam * .18 + 7.3 - vec2(0., uTime * .006));
  float n3 = fbm3(p * 5. - uCam * .1 + 2.);
  vec3 col = vec3(.004, .005, .016);
  col += uTint * pow(n, 2.4) * 1.5;
  col += vec3(.34, .10, .58) * pow(n2, 2.8) * 1.9;
  col += vec3(.05, .30, .42) * pow(n3, 3.5) * 1.6;
  // dark dust lanes swallow part of the glow and the stars behind them
  float dust = smoothstep(.50, .80, fbm4(p * 1.5 + uCam * .3 + vec2(3.1, -uTime * .004)));
  col *= 1. - dust * .6;
  // occasional shooting star
  float ts = mod(uTime, 9.) / 1.1;
  if (ts < 1.) {
    vec2 a = vec2(.3 + .5 * h21(vec2(floor(uTime / 9.))), .85);
    vec2 head = a + vec2(.55, -.32) * ts;
    vec2 pa = uv - a, ba = head - a;
    float hgt = clamp(dot(pa, ba) / dot(ba, ba), 0., 1.);
    float d = length((pa - ba * hgt) * vec2(asp, 1.));
    col += vec3(1., .95, .9) * exp(-d * 500.) * hgt * hgt * (1. - ts) * 1.6;
  }
  return vec4(col, dust * .85);
}

vec4 dusk(vec2 uv) {
  float asp = uRes.x / uRes.y;
  float e = uSun;
  float day = smoothstep(-.12, .45, e);
  float gold = exp(-pow((e - .02) * 4., 2.));
  vec3 top = mix(vec3(.010, .014, .045), vec3(.07, .20, .50), day);
  vec3 hor = mix(vec3(.035, .045, .11), vec3(.40, .56, .78), day);
  top = mix(top, vec3(.22, .12, .42), gold * .7);
  hor = mix(hor, vec3(1., .46, .22), gold * .85);
  vec3 col = mix(hor, top, smoothstep(.25, 1., uv.y));
  float a = mix(1. - smoothstep(.32, .78, uv.y), 1., day);  // stars fade toward the horizon and by day
  // the sun sinks behind the hills while the moon comes out: both fade across the twilight
  float sunV = smoothstep(-.14, -.06, e);
  if (sunV > 0.) {
    vec2 sp = vec2(uSunX - uCam.x * .02, .34 + .55 * e);
    float d = length((uv - sp) * vec2(asp, 1.));
    vec3 sc = mix(vec3(1., .55, .25), vec3(1., .96, .85), day);
    col += sc * (smoothstep(.04, .034, d) + .35 * exp(-d * 7.) + .12 * exp(-d * 2.)) * sunV;
  }
  if (sunV < 1.) {
    // moon with its real phase
    float mv = 1. - sunV;
    vec2 mp = vec2(.72 - uCam.x * .02, .78);
    vec2 l = (uv - mp) * vec2(asp, 1.) / .036;
    float r2 = dot(l, l);
    if (r2 < 1.4) {
      vec3 nrm = vec3(l, sqrt(max(0., 1. - r2)));
      vec3 sunDir = vec3(sin(uMoon), 0., -cos(uMoon));
      float lit = smoothstep(-.06, .10, dot(nrm, sunDir));
      float disc = smoothstep(1., .92, r2) * mv;
      float maria = .82 + .18 * fbm3(l * 2.2 + 3.);
      col = mix(col, vec3(.86, .89, .97) * lit * maria + vec3(.010, .012, .02), disc);
      a = max(a, disc);
    }
    float d = length((uv - mp) * vec2(asp, 1.));
    col += vec3(.55, .62, .8) * .06 * exp(-d * 6.) * (1. - cos(uMoon)) * .5 * mv;
  }
  for (int i = 0; i < 4; i++) {
    if (uv.y > .64) break;          // above the highest possible peak
    float k = float(i);
    float x = uv.x * asp * (1.1 + k * .55) + uCam.x * (.15 + k * .35) + k * 13.7 + uTime * .004 * (k + 1.);
    float h = .46 - k * .085 + (fbm4(vec2(x * 1.4, k * 3.1)) - .47) * (.24 - k * .03);
    vec3 lc = mix(hor * .75, vec3(.006, .008, .016) + uTint * .05, (k + 1.) / 4.);
    float m = smoothstep(h + .0025, h - .0025, uv.y);
    col = mix(col, lc, m);
    col += hor * .10 * exp(-abs(uv.y - h) * 40.) * (1. - k * .25) * (1. - m);
    a = max(a, m);
  }
  return vec4(col, a);
}

vec4 scene(float id, vec2 uv) {
  if (id < .5) return silk(uv);
  if (id < 1.5) return cosmos(uv);
  return dusk(uv);
}

void main() {
  float asp = uRes.x / uRes.y;
  vec2 uv = vUv;
  // shock-wave ripple from the pressed card
  vec2 rd = (uv - uRipple.xy) * vec2(asp, 1.);
  float rl = length(rd);
  float w = exp(-pow((rl - uRipple.z * .75) * 12., 2.)) * exp(-uRipple.z * 1.6) * uRipple.w;
  uv += (rd / (rl + 1e-4)) / vec2(asp, 1.) * w * .018;

  vec4 c = scene(uSceneA, uv);
  if (uMix < 1.) c = mix(scene(uSceneB, uv), c, uMix);
  c.rgb += (uTint * .6 + .15) * w * .22;
  c.rgb *= grade(vUv);
  gl_FragColor = c;
}
