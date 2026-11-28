// Polarlicht: aurora curtains over a mountain lake at night.
// Each curtain has a lower edge with small folds, vertical rays and slow waves
// that drift along it; green oxygen light at the bottom turns violet and red
// higher up. Only where a curtain glows brightly is its edge sharp with a pink
// nitrogen border: a sharp edge on faint light reads as a dark hill in the sky.
// The lake mirrors sky, aurora and mountains with gentle ripples.
uniform vec2 uRes;
uniform vec2 uCam;
varying vec2 vUv;

const float HZ = .30;   // horizon height

float edge(float x, float seed, float base, float amp, float t) {
  return base + amp * (f1(x * 1.1 + seed + t * .35) - .45) * 2.4 + .045 * sin(x * 2.7 + seed * 3. - t * 1.6)
       + .012 * (n1(x * 7.3 + seed * 4. - t * .9) - .5);          // small folds along the edge
}

// soft: how far the light fades in below the edge (.008 = a sharp edge)
vec3 curtain(vec2 p, float seed, float base, float amp, float speed, float bright, float tall, float soft) {
  float t = uTime * speed;
  float x = p.x;
  float yb = edge(x, seed, base, amp, t);
  float h = p.y - yb;
  if (h < -.1) return vec3(0.);
  float seg = smoothstep(.30 + seed * .03, .72, n1(x * .9 + seed * 2.3 - t * .25));  // the curtain only glows in patches
  if (seg <= 0.) return vec3(0.);
  soft = mix(.06, soft, smoothstep(.35, .9, seg));   // faint light has no crisp lower border
  float crisp = 1. - smoothstep(.01, .03, soft);
  // folds seen edge-on glow brighter: where the lower edge turns steeply
  float fold = min(abs(cos(x * 2.7 + seed * 3. - t * 1.6)) * 1.2 + abs(sin(x * 4.3 + t)) * .8, 3.);
  float len = tall * (.35 + .9 * n1(x * 2.2 + seed * 5. - t * .5));
  float rays = n1(x * 55. + seed * 11. + t * 2.) * .65 + n1(x * 140. - t * 3. + seed) * .35;
  rays = .12 + .88 * rays * rays * rays;   // separate rays with dark sky between them, not an even glow
  float hp = max(h, 0.);
  float above = (exp(-hp / (len * .45)) * 1.4 + exp(-hp / (len * 2.2)) * .35 * rays) * smoothstep(-soft * .4, soft, h);
  float fringe = exp(-abs(h) * 160.) * .18 * seg * crisp;   // the pink border, only where it glows
  float pulse = .75 + .25 * sin(x * 6. - t * 7. + seed * 7.);
  float I = (above * (.55 + .45 * rays) + fringe) * pulse * bright * seg * (1. + fold * .5);
  float k = smoothstep(0., len * 1.6, hp);
  vec3 low = mix(vec3(.10, 1., .40), vec3(.04, .85, .68), .5 + .5 * sin(x * 1.3 + seed));
  vec3 high = mix(vec3(.48, .16, .92), vec3(.92, .15, .40), .5 + .5 * sin(x * .9 + seed * 2.));
  vec3 c = mix(low, high, k * k);
  c = mix(vec3(1., .32, .62), c, min(1., smoothstep(-.006, .008, h) + 1. - crisp));
  return c * I;
}

vec3 auroraMain(vec2 p) { return curtain(p, 0., HZ + .22, .11, .045, 1.25, .13, .008); }

vec3 aurora(vec2 p) {
  return auroraMain(p)                                                        // the main ribbon
       + curtain(vec2(p.x * 1.3 - .7, p.y), 7.1, HZ + .40, .12, .055, .45, .16, .06); // a faint, higher veil, soft below
}

vec3 sky(vec2 p, float y) {
  vec3 col = mix(vec3(.010, .022, .050), vec3(.002, .004, .014), smoothstep(0., .6, y));
  col += vec3(.012, .045, .035) * exp(-y * 9.);                 // airglow above the horizon
  float band = exp(-pow((y - .40 + p.x * .18) * 3.4, 2.));       // faint Milky Way
  if (band > .02) col += vec3(.055, .05, .065) * band * fbm3(p * 3.2 + 4.);
  return col;
}

// jagged peaks: ridged noise (sharp crests, soft valleys)
float ridge(float x, float seed, float base, float amp) {
  float r = 1. - abs(n1(x * 1.7 + seed) * 2. - 1.);
  float r2 = 1. - abs(n1(x * 4.1 + seed * 2.) * 2. - 1.);
  return base + amp * (r * r * .75 + r2 * .25 + .12 * n1(x * 13. + seed));
}

void main() {
  float asp = uRes.x / uRes.y;
  vec2 uv = vUv;
  float px = (uv.x - .5) * asp + uCam.x * .05;
  bool water = uv.y < HZ;
  float d = max(HZ - uv.y, 0.);
  float my = water ? HZ + d * .92 : uv.y;                         // mirrored sky coordinate
  float wob = water ? (n1(1.2 / (d + .03) + uTime * .4) - .5) * .012 * smoothstep(0., .08, d) : 0.;
  vec2 p = vec2(px + wob, my);
  float y = my - HZ;
  // the mirror image in the lake only needs the main ribbon
  vec3 col = sky(p, y) + (water ? auroraMain(p) : aurora(p));
  float a = water ? 1. : (1. - smoothstep(0., .14, y)) * .8;

  // two mountain ranges, mirrored in the lake (only evaluated near the horizon)
  if (my < HZ + .17) {
    float far = ridge(px * .9 + .3 + wob, 1.3, HZ + .004, .11);
    float near = ridge(px * 1.4 - 2. + wob, 6.1, HZ - .004, .05);
    float mf = smoothstep(far + .0025, far - .0025, my);
    float mn = smoothstep(near + .0025, near - .0025, my);
    float snow = smoothstep(far - .035, far - .004, my) * mf;
    vec3 aur = vec3(.06, .32, .18) * (.7 + .3 * sin(px * 2. + uTime * .03));  // aurora light on the snow
    col = mix(col, vec3(.020, .030, .048) + aur * snow * .5, mf);
    col = mix(col, vec3(.006, .009, .016), mn);
    a = max(a, max(mf, mn));
  }
  if (water) col = col * (.30 + .22 * exp(-d * 9.)) + vec3(0., .004, .008);

  // a calm, dark shoreline in the foreground
  if (uv.y < .12) {
    float shore = .035 + .025 * f1(uv.x * asp * 1.7 + 9.);
    float fg = smoothstep(shore + .002, shore - .002, uv.y);
    col = mix(col, vec3(.002, .003, .006), fg);
    a = max(a, fg);
  }
  gl_FragColor = vec4(col * grade(vUv), a);
}
