#version 150

// Cinder splash cinematic. Everything is evaluated per pixel from baked SDF
// wordmarks and a tileable noise field; nothing is uploaded per frame.
//
// uMode 0: premultiplied-alpha scene layer composited over the frame buffer
//          (which already holds the live title screen during the final burn).
// uMode 1: emission only, rendered at half resolution as bloom source.

uniform sampler2D uMojang;
uniform sampler2D uCinder;
uniform sampler2D uNoise;
uniform vec2 uRes;
uniform float uTime;
uniform vec4 uLogoRect;    // xy = half extents in pixels, centred
uniform vec4 uCinderRect;  // xy = half extents in pixels, centred
uniform float uMode;

in vec2 vUv;
out vec4 fragColor;

const float T_RED_END = 0.55;
const float T_LOGO_START = 0.85;
const float T_LOGO_END = 2.55;
const float T_HOLD_END = 3.10;
const float T_FULL_START = 3.10;
const float T_FULL_END = 4.65;

const float SDF_SPREAD = 32.0;
const float TEX_W = 2048.0;
const float LAG = 0.022; // how far behind the burn line CINDER surfaces

const vec3 WHITE_INK = vec3(1.0, 0.985, 0.965);
const vec3 MOJANG_RED = vec3(0.937, 0.196, 0.239);
const vec3 EMBER_DEEP = vec3(1.00, 0.235, 0.025);
const vec3 EMBER_MID = vec3(1.00, 0.55, 0.14);
const vec3 EMBER_CORE = vec3(1.00, 0.86, 0.60);
const vec3 EMBER_WHITE = vec3(1.00, 0.97, 0.90);

float ease(float x) {
    x = clamp(x, 0.0, 1.0);
    return x * x * (3.0 - 2.0 * x);
}

void main() {
    vec2 res = uRes;
    vec2 frag = vec2(gl_FragCoord.x, res.y - gl_FragCoord.y); // top-down pixels
    vec2 suv = frag / res;
    vec2 center = res * 0.5;
    float t = uTime;
    float aspect = res.x / res.y;
    float scalePx = res.y / 1080.0;

    // ---- wordmark samples -------------------------------------------------
    vec2 lm = (frag - (center - uLogoRect.xy)) / (2.0 * uLogoRect.xy);
    vec2 lc = (frag - (center - uCinderRect.xy)) / (2.0 * uCinderRect.xy);
    float mIn = step(0.0, lm.x) * step(lm.x, 1.0) * step(0.0, lm.y) * step(lm.y, 1.0);
    float cIn = step(0.0, lc.x) * step(lc.x, 1.0) * step(0.0, lc.y) * step(lc.y, 1.0);
    vec4 mT = texture(uMojang, clamp(lm, 0.0, 1.0));
    vec4 cT = texture(uCinder, clamp(lc, 0.0, 1.0));

    float mBakePx = (2.0 * uLogoRect.x) / TEX_W;
    float cBakePx = (2.0 * uCinderRect.x) / TEX_W;
    float mDpx = (mT.r - 0.5) * 2.0 * SDF_SPREAD * mBakePx;
    float cDpx = (cT.r - 0.5) * 2.0 * SDF_SPREAD * cBakePx;
    float mAa = max(length(vec2(dFdx(mDpx), dFdy(mDpx))), 1e-4) * 0.85;
    float cAa = max(length(vec2(dFdx(cDpx), dFdy(cDpx))), 1e-4) * 0.85;
    float mCov = clamp(mDpx / mAa + 0.5, 0.0, 1.0) * mIn;
    float cCov = clamp(cDpx / cAa + 0.5, 0.0, 1.0) * cIn;
    float mInkT = mT.g * mIn;
    float mInkW = mT.b * mIn;
    float cInkT = cT.g * cIn;
    float cInkW = cT.b * cIn;

    // ---- logo burn front --------------------------------------------------
    // A single flame line sweeping left to right across the wordmark. Its
    // wobble is sampled along the logo height and drifts with time, so the
    // front never folds into blobs: it stays one crisp, irregular edge.
    float lRaw = clamp((t - T_LOGO_START) / (T_LOGO_END - T_LOGO_START), 0.0, 1.0);
    float lBase = mix(-0.15, 1.17, ease(lRaw));
    // Slow domain warp (noise R is the only low-frequency channel).
    float lwx = (texture(uNoise, vec2(lm.y * 0.75 + 0.31, 0.11 * t + 0.52)).r - 0.5) * 0.40;
    float lw1 = texture(uNoise, vec2(lm.y * 0.52 + lwx + 0.11, 0.20 * t + 0.37)).g;
    float lw2 = texture(uNoise, vec2(lm.y * 1.18 + lwx * 0.6 + 0.53, 0.32 * t + 0.19)).g;
    float lw3 = texture(uNoise, vec2(lm.y * 2.40 + 0.27, 0.48 * t + 0.83)).b;
    float lFront = lBase + (lw1 - 0.5) * 0.150 + (lw2 - 0.5) * 0.066 + (lw3 - 0.5) * 0.012;
    float ld = lm.x - lFront;               // < 0 consumed, > 0 intact

    // ---- full-screen burn front -------------------------------------------
    // Rises from the bottom edge to the top like a sheet of burning paper.
    float fRaw = clamp((t - T_FULL_START) / (T_FULL_END - T_FULL_START), 0.0, 1.0);
    float u = 1.0 - suv.y;
    float fBase = mix(-0.12, 1.26, ease(fRaw)) + (suv.x - 0.5) * 0.05;
    float xs = suv.x * aspect;
    float fwx = (texture(uNoise, vec2(xs * 0.55 + 0.50, 0.09 * t + 0.20)).r - 0.5) * 0.70;
    float fw1 = texture(uNoise, vec2(xs * 0.36 + fwx + 0.19, 0.15 * t + 0.61)).g;
    float fw2 = texture(uNoise, vec2(xs * 0.70 + fwx * 0.6 + 0.71, 0.26 * t + 0.23)).g;
    float fw3 = texture(uNoise, vec2(xs * 1.60 + 0.43, 0.42 * t + 0.57)).b;
    float fFront = fBase + (fw1 - 0.5) * 0.32 + (fw2 - 0.5) * 0.13 + (fw3 - 0.5) * 0.024;
    float fd = u - fFront;                  // < 0 consumed, > 0 intact

    // Distance to each flame line along its sweep axis, in screen pixels.
    // Each front is a 1D height field (front sampled across the other axis),
    // so this stays exact and free of gradient blow-ups on steep tongues.
    float lPx = ld * (2.0 * uLogoRect.x);
    float fPx = fd * res.y;

    // Organic fire noise (flicker, band thickness, fuel).
    float nA = texture(uNoise, frag / res.y * 1.05 + vec2(0.02, 0.17) * t).g;
    float nB = texture(uNoise, frag / res.y * 2.65 + vec2(-0.035, 0.29) * t).b;
    float nC = texture(uNoise, frag / res.y * 6.20 + vec2(0.03, 0.46) * t).b;

    vec3 outRgb = vec3(0.0);
    float outA = 1.0;
    vec3 emission = vec3(0.0);

    if (t < T_LOGO_START) {
        // ---- Phase 1: vanilla red loading screen fading to black -----------
        float fade = ease(t / T_RED_END);
        vec3 bg = MOJANG_RED * (1.0 - fade);
        outRgb = bg + vec3(1.0) * mCov;
        outA = 1.0;
    } else if (t < T_LOGO_END) {
        // ---- Phase 2: Mojang wordmark burns away, CINDER surfaces ----------
        float mBurned = smoothstep(0.004, -0.004, ld);
        float rd = ld + LAG;                // CINDER surfaces just behind the line
        float cReveal = smoothstep(0.004, -0.004, rd);

        float logoMask = smoothstep(-0.075, 0.0, lm.x) * (1.0 - smoothstep(1.0, 1.075, lm.x))
                       * smoothstep(-0.17, -0.02, lm.y) * (1.0 - smoothstep(1.02, 1.17, lm.y));
        float lgW = (12.0 + 21.0 * nA) * scalePx;
        float lcW = (2.3 + 2.2 * nB) * scalePx;
        float q = lPx / lgW;
        float glow = exp(-q * q);
        float qh = lPx / (lgW * 2.4);
        float halo = exp(-qh * qh);
        float qc = lPx / lcW;
        float core = exp(-qc * qc);
        float flick = clamp(0.55 + 0.55 * nC + 0.45 * nB, 0.20, 1.40);
        float fuel = clamp(0.22 + 0.95 * max(mInkW, cInkW) + 1.05 * max(mInkT, cInkT), 0.0, 1.85);
        emission = (EMBER_DEEP * (glow * 0.62 + halo * 0.24) + EMBER_MID * glow * glow * 0.30
                  + EMBER_CORE * core * 0.88 + EMBER_WHITE * pow(core, 3.0) * 0.58)
                 * flick * fuel * logoMask;

        float heat = clamp(core * 1.05 + glow * 0.40, 0.0, 1.0);
        vec3 mCol = mix(vec3(1.0), EMBER_MID, heat * 0.82);

        float late = 1.0 - smoothstep(T_LOGO_END - 0.24, T_LOGO_END, t);
        float hotC = smoothstep(0.20, 0.0, -rd) * late;
        vec3 cCol = mix(WHITE_INK, EMBER_MID, hotC * 0.85);

        outRgb = mCol * mCov * (1.0 - mBurned) + cCol * cCov * cReveal;
        outA = 1.0;
    } else if (t < T_HOLD_END) {
        // ---- Phase 3: CINDER holds; warm embers linger on the letter edges --
        float after = smoothstep(T_LOGO_END, T_LOGO_END + 0.14, t) * (1.0 - smoothstep(T_HOLD_END - 0.14, T_HOLD_END, t));
        float breathe = 0.80 + 0.20 * sin(t * 9.0);
        emission = EMBER_DEEP * (cInkT * 0.26 + cInkW * 0.08) * after * breathe
                 + EMBER_MID * cCov * 0.045 * after;
        outRgb = WHITE_INK * cCov;
        outA = 1.0;
    } else if (t < T_FULL_END) {
        // ---- Phase 4: the whole splash burns away to the live menu ----------
        float burned = smoothstep(0.004, -0.004, fd);
        float intact = 1.0 - burned;

        float fgW = (17.0 + 32.0 * nA) * scalePx;
        float fcW = (2.8 + 3.0 * nB) * scalePx;
        float q = fPx / fgW;
        float glow = exp(-q * q);
        float qh = fPx / (fgW * 2.3);
        float halo = exp(-qh * qh);
        float qc = fPx / fcW;
        float core = exp(-qc * qc);
        float flick = clamp(0.52 + 0.58 * nC + 0.46 * nB, 0.20, 1.40);
        float fuel = clamp(0.20 + 0.95 * cInkW + 1.00 * cInkT + 0.55 * cCov, 0.0, 1.95);
        emission = (EMBER_DEEP * (glow * 0.64 + halo * 0.26) + EMBER_MID * glow * glow * 0.30
                  + EMBER_CORE * core * 0.92 + EMBER_WHITE * pow(core, 3.0) * 0.62)
                 * flick * fuel;

        float heat = clamp(core * 1.05 + glow * 0.50, 0.0, 1.0);
        vec3 cCol = mix(WHITE_INK, EMBER_MID, heat * 0.85);
        outRgb = cCol * cCov * intact + emission;
        outA = intact;
        emission = vec3(0.0); // already folded into outRgb for this phase
    } else {
        outRgb = vec3(0.0);
        outA = 0.0;
    }

    if (uMode > 0.5) {
        fragColor = vec4(emission, 1.0);
    } else {
        fragColor = vec4(outRgb + emission, outA);
    }
}
