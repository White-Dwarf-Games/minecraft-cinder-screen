#version 150

// Additive bloom composite: tight half-res glow plus wide quarter-res glow.
uniform sampler2D uHalf;
uniform sampler2D uQuarter;
uniform float uStrength;

in vec2 vUv;
out vec4 fragColor;

void main() {
    vec3 a = texture(uHalf, vUv).rgb;
    vec3 b = texture(uQuarter, vUv).rgb;
    fragColor = vec4((a * 0.55 + b * 0.90) * uStrength, 1.0);
}
