// Every point is a soft Gaussian disc. Gain, vignette and fade are applied once
// per point in the vertex shader and the glass panels in the tone-mapping pass,
// because this is the most-run code in Lumen: the small GPU blends millions of
// overlapping point pixels per frame. What is left is one exp2 at half precision.
uniform float uKind;
precision mediump float;
varying vec3  vCol;
varying float vSharp;   // -4 * sharpness / ln 2: exp2(r^2 * vSharp) = exp(-4 r^2 sharpness)
varying float vAlpha;

void main() {
  vec2 d = gl_PointCoord - .5;
  float I = exp2(dot(d, d) * vSharp);
  if (uKind > .5 && uKind < 1.5) gl_FragColor = vec4(0., 0., 0., I * vAlpha);  // dust only darkens
  else gl_FragColor = vec4(vCol * I, 1.);
}
