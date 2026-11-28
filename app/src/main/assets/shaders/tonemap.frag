// Galaxie: the light is summed in a 16-bit float buffer. This pass maps it to
// the screen with the ACES filmic curve, so the bright core rolls off softly
// instead of clipping to a flat white disc, then fades and dithers. It runs for
// every screen pixel, so everything after the inputs is half precision.
uniform sampler2D uHdr;
uniform float uExposure;
varying vec2 vUv;
precision mediump float;

vec3 aces(vec3 x) {   // Narkowicz 2015 fit of the ACES filmic tone curve
  return clamp((x * (2.51 * x + .03)) / (x * (2.43 * x + .59) + .14), 0., 1.);
}

void main() {
  // the curve is flat above 10; the clamp keeps x * x inside half-float range
  vec3 c = min(texture2D(uHdr, vUv).rgb * uExposure, vec3(32.));
  c *= 1. - .7 * glass(gl_FragCoord.xy);   // calmer behind the frosted panels
  // Tone-map the brightest channel and scale the colour with it, so a hot
  // core keeps its warm hue; a little of the per-channel curve brings back a
  // natural white at the very centre.
  float m = max(max(c.r, c.g), max(c.b, 1e-4));
  vec3 keepHue = c * (aces(vec3(m)).r / m);
  c = mix(keepHue, aces(c), .3) * uFade;
  gl_FragColor = vec4(c + dither(gl_FragCoord.xy), 1.);
}
