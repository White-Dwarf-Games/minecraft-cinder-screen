#version 150

// Separable 9-tap Gaussian (5 bilinear fetch positions).
uniform sampler2D uTex;
uniform vec2 uTexel;
uniform vec2 uDir;
uniform float uSpread;

in vec2 vUv;
out vec4 fragColor;

void main() {
    vec2 o = uTexel * uDir * uSpread;
    vec3 c = texture(uTex, vUv).rgb * 0.2270270;
    c += (texture(uTex, vUv + o * 1.3846154).rgb + texture(uTex, vUv - o * 1.3846154).rgb) * 0.3162162;
    c += (texture(uTex, vUv + o * 3.2307692).rgb + texture(uTex, vUv - o * 3.2307692).rgb) * 0.0702703;
    fragColor = vec4(c, 1.0);
}
