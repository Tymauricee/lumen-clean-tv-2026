// Star layer, drawn as point sprites at full surface resolution so every star
// stays a crisp pin-prick. Three depth layers drift with the parallax camera.
attribute float aId;
uniform vec2  uScreen;
uniform vec2  uCam;
uniform float uTime;
uniform float uCount;    // how many stars are visible
uniform float uSpikes;   // 1 = the brightest stars get diffraction spikes
varying vec3  vCol;
varying float vSpike;

float hs(float p) { p = fract(p * .1031); p *= p + 33.33; p *= p + p; return fract(p); }

void main() {
  vCol = vec3(0.);
  vSpike = 0.;
  if (aId >= uCount) { gl_Position = vec4(3., 3., 0., 1.); gl_PointSize = 1.; return; }
  float h1 = hs(aId * 1.618 + .11), h2 = hs(aId * 2.414 + .73), h3 = hs(aId * 3.732 + .37), h4 = hs(aId * 5.123 + .91);
  float depth = 1. + floor(h3 * 3.);
  vec2 p = vec2(h1, h2) + uCam * vec2(-.022, -.03) * depth + vec2(uTime * .0012 * depth, 0.);
  p = fract(p) * 1.04 - .02;
  float mag = pow(h4, 9.);
  float tw = .62 + .38 * sin(uTime * (.6 + 2.4 * h3) + h1 * 60.);
  float px = uScreen.y / 1080.;
  float size = (1.6 + 2.6 * mag + .5 / depth) * px;
  vSpike = step(.9965, h4) * uSpikes;
  gl_PointSize = size * (vSpike > .5 ? 14. : 4.);
  vCol = mix(vec3(1., .82, .66), vec3(.70, .82, 1.), h2) * (.16 + 1.9 * mag + .25 / depth) * tw;
  gl_Position = vec4(p * 2. - 1., 0., 1.);
}
