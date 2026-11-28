uniform sampler2D uScene;  // scene buffer: alpha = how much of the star layer it hides
uniform float uGain;
varying vec3  vCol;
varying float vSpike;

void main() {
  vec2 d = gl_PointCoord - .5;
  float r2 = dot(d, d) * 4.;
  float I;
  if (vSpike > .5) {
    vec2 a = abs(d) * 2.;
    I = exp(-r2 * 190.) * 2.2 + exp(-r2 * 22.) * .12
      + (exp(-a.x * 70.) * exp(-a.y * 3.2) + exp(-a.y * 70.) * exp(-a.x * 3.2)) * .55;
  } else {
    I = exp(-r2 * 16.) + exp(-r2 * 4.) * .06;
  }
  vec2 uv = gl_FragCoord.xy / uScreen;
  float vis = (1. - texture2D(uScene, uv).a) * (1. - glass(gl_FragCoord.xy)) * grade(uv);
  gl_FragColor = vec4(vCol * I * uGain * vis, 1.);
}
