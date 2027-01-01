#version 150

// Particles are fully GPU-evaluated from a static, pre-baked vertex buffer:
// six vertices per particle, each carrying its own launch parameters.

uniform vec2 uRes;
uniform float uTime;
uniform float uTailFade; // 1 during the splash, fades to 0 for the ember tail

in vec2 aCorner;   // quad corner in [-1, 1]
in vec4 aSeed;     // four random values in [0, 1]
in vec2 aOrigin;   // screen position (u, v), top-down, 0..1
in vec2 aVel;      // height units per second (x aspect-corrected, y down)
in vec4 aParams;   // x: spawn time, y: life, z: size in px @1080p, w: kind

out vec2 vLocal;
out vec4 vColor;
out float vKind;

void main() {
    float age = uTime - aParams.x;
    float life = aParams.y;
    float k = clamp(age / life, 0.0, 1.0);
    float kind = aParams.w;
    float aspect = uRes.x / uRes.y;
    float tt = age;
    vec2 pos = vec2(aOrigin.x * aspect, aOrigin.y);
    float scale = uRes.y / 1080.0;
    float sizePx = aParams.z * scale;
    float swayPhase = aSeed.x * 6.2831853;
    vec2 offs = vec2(0.0);
    float stretch = 1.0;
    vec3 col = vec3(1.0);
    float inten = 0.0;

    if (kind < 0.5) {
        // Ember: rises, sways, cools from pale gold to deep red.
        float sway = sin(swayPhase + tt * (4.0 + aSeed.y * 5.0));
        float sway2 = cos(swayPhase * 1.7 + tt * (2.0 + aSeed.z * 2.5));
        offs = aVel * tt + vec2(sway * 0.016 + sway2 * 0.008, 0.0) * (0.35 + tt * 1.25);
        float flick = 0.64 + 0.36 * sin(swayPhase * 2.3 + tt * (17.0 + aSeed.w * 17.0));
        float heat = 1.0 - smoothstep(0.08, 0.80, k);
        col = mix(vec3(1.0, 0.16, 0.02), vec3(1.0, 0.48, 0.10), heat);
        col = mix(col, vec3(1.0, 0.82, 0.45), smoothstep(0.62, 1.0, heat) * 0.72);
        float fadeIn = smoothstep(0.0, 0.07, k);
        float fadeOut = 1.0 - smoothstep(0.55, 1.0, k);
        inten = flick * fadeIn * fadeOut * (0.46 + 0.52 * heat);
        sizePx *= mix(0.78, 1.22, smoothstep(0.0, 0.32, k)) * (1.0 - 0.32 * k);
    } else if (kind < 1.5) {
        // Spark: fast, tiny, stretched along its velocity.
        offs = aVel * tt + vec2(sin(swayPhase + tt * 22.0) * 0.007 * tt, 0.0);
        float fade = 1.0 - smoothstep(0.40, 1.0, k);
        float flick = 0.72 + 0.28 * sin(swayPhase * 3.1 + tt * 44.0);
        col = mix(vec3(1.0, 0.44, 0.10), vec3(1.0, 0.86, 0.58), 0.62);
        inten = fade * flick * 0.85;
        stretch = 2.6 + aSeed.w * 3.0;
        sizePx *= (1.0 - 0.42 * k);
    } else {
        // Ash: slow, dim, soft flake.
        float sway = sin(swayPhase + tt * (1.5 + aSeed.y * 2.0));
        offs = aVel * tt + vec2(sway * 0.020 * (0.5 + tt), cos(swayPhase + tt * 1.3) * 0.006 * tt);
        float fadeIn = smoothstep(0.0, 0.25, k);
        float fadeOut = 1.0 - smoothstep(0.55, 1.0, k);
        col = vec3(1.0, 0.62, 0.40) * (0.55 + 0.45 * aSeed.z);
        inten = 0.060 * fadeIn * fadeOut;
    }

    pos += offs;
    inten *= uTailFade;
    float alive = step(0.0, age) * step(age, life);
    if (alive < 0.5 || inten <= 0.0005) {
        gl_Position = vec4(2.0, 2.0, 2.0, 1.0);
        vLocal = vec2(0.0);
        vColor = vec4(0.0);
        vKind = kind;
        return;
    }

    vec2 dir = aVel;
    float speed = length(dir);
    dir = speed > 1e-5 ? dir / speed : vec2(0.0, -1.0);
    vec2 side = vec2(-dir.y, dir.x);
    vec2 offUv = (side * aCorner.x * sizePx + dir * aCorner.y * sizePx * stretch) / uRes.y;
    pos += offUv;
    vec2 ndc = vec2(pos.x / aspect * 2.0 - 1.0, 1.0 - pos.y * 2.0);
    gl_Position = vec4(ndc, 0.0, 1.0);
    vLocal = aCorner;
    vColor = vec4(col, inten);
    vKind = kind;
}
