// Scales the low-resolution scene up to the full surface, frosts it behind the
// glass panels, grades it and dithers away banding in the dark tones. It runs
// for every screen pixel, so the main path is half precision.
uniform sampler2D uScene;
uniform vec2  uSceneTexel;  // 1 / render target size
uniform float uGain;
varying vec2 vUv;

vec3 frost(vec2 uv) {       // only behind a panel
  vec2 r1 = uSceneTexel * 2.5, r2 = uSceneTexel * 5.5;
  vec3 s = texture2D(uScene, uv).rgb * 2.;
  s += texture2D(uScene, uv + vec2( r1.x, 0.)).rgb + texture2D(uScene, uv + vec2(-r1.x, 0.)).rgb;
  s += texture2D(uScene, uv + vec2(0.,  r1.y)).rgb + texture2D(uScene, uv + vec2(0., -r1.y)).rgb;
  s += texture2D(uScene, uv + r2 * vec2( .7,  .7)).rgb + texture2D(uScene, uv + r2 * vec2(-.7,  .7)).rgb;
  s += texture2D(uScene, uv + r2 * vec2( .7, -.7)).rgb + texture2D(uScene, uv + r2 * vec2(-.7, -.7)).rgb;
  s += texture2D(uScene, uv + vec2( r2.x, 0.)).rgb + texture2D(uScene, uv + vec2(-r2.x, 0.)).rgb;
  s += texture2D(uScene, uv + vec2(0.,  r2.y)).rgb + texture2D(uScene, uv + vec2(0., -r2.y)).rgb;
  return s / 14.;
}

precision mediump float;

void main() {
  vec3 col = texture2D(uScene, vUv).rgb;
  float g = glass(gl_FragCoord.xy);
  if (g > 0.) col = mix(col, frost(vUv) * 1.12 + .03 * uFade, g);   // the lift fades out with the picture
  gl_FragColor = vec4(col * uGain + dither(gl_FragCoord.xy), 1.);
}
