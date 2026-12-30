"""Offline synthesis of the Cinder splash sound effects.

Outputs (src/main/resources/assets/cinder_splash/sounds/):
  fire_bed.ogg      ~6.0 s crackling fire bed spanning the whole cinematic
  ignite.ogg        ~1.6 s ignition whoosh for the Mojang logo burn (t = 0.85 s)
  burn_whoosh.ogg   ~2.4 s heavy fire whoosh for the full-screen burn (t = 3.10 s)

Everything is synthesized from filtered noise, sine sweeps and decaying
crackle impulses; no samples are used. Deterministic (fixed seeds).
"""
from pathlib import Path

import numpy as np
import soundfile as sf
from scipy.signal import butter, sosfilt

ROOT = Path(__file__).resolve().parent.parent
OUT = ROOT / "src/main/resources/assets/cinder_splash/sounds"
OUT.mkdir(parents=True, exist_ok=True)
SR = 44100


def bandpass(x, lo, hi, order=2):
    lo = max(20.0, lo)
    hi = min(SR * 0.45, hi)
    sos = butter(order, [lo, hi], btype="band", fs=SR, output="sos")
    return sosfilt(sos, x)


def lowpass(x, cutoff, order=2):
    sos = butter(order, min(cutoff, SR * 0.45), btype="low", fs=SR, output="sos")
    return sosfilt(sos, x)


def highpass(x, cutoff, order=2):
    sos = butter(order, max(20.0, cutoff), btype="high", fs=SR, output="sos")
    return sosfilt(sos, x)


def adsr_env(n, points):
    """Piecewise-linear envelope from [(seconds, value), ...]."""
    t = np.arange(n) / SR
    ts = [p[0] for p in points]
    vs = [p[1] for p in points]
    return np.interp(t, ts, vs)


def pop(rng, dur, lo, hi):
    n = int(dur * SR)
    t = np.arange(n) / SR
    decay = rng.uniform(18.0, 70.0)
    burst = rng.standard_normal(n) * np.exp(-t * decay)
    # tiny click at the head
    burst[: max(1, n // 12)] += rng.standard_normal(max(1, n // 12)) * 0.6
    return bandpass(burst, lo, hi) * rng.uniform(0.4, 1.0)


def add_crackles(rng, left, right, count, t0, t1, amp=1.0, density_curve=None):
    n = len(left)
    for _ in range(count):
        u = rng.random()
        if density_curve is not None:
            # sample position via rejection against the density curve
            for _try in range(8):
                u = rng.random()
                if rng.random() < density_curve(u):
                    break
        t = t0 + (t1 - t0) * u
        i = int(t * SR)
        if i >= n - 1:
            continue
        lo = rng.uniform(900.0, 2400.0)
        hi = lo * rng.uniform(1.6, 3.2)
        length = rng.uniform(0.004, 0.035)
        p = pop(rng, length, lo, hi)
        m = min(len(p), n - i)
        pan = rng.uniform(0.25, 0.75)
        gain = amp * rng.uniform(0.25, 1.0)
        left[i : i + m] += p[:m] * gain * (1.0 - pan)
        right[i : i + m] += p[:m] * gain * pan


def stereo_noise(rng, n, lo, hi, order=2):
    l = bandpass(rng.standard_normal(n), lo, hi, order)
    r = bandpass(rng.standard_normal(n), lo, hi, order)
    return l, r


def normalize(l, r, peak=0.86, drive=1.0):
    x = np.stack([l, r], axis=-1)
    m = np.max(np.abs(x)) + 1e-9
    x = x / m
    if drive != 1.0:
        x = np.tanh(x * drive) / np.tanh(drive)
    x = x * peak
    return x


def save(name, left, right, peak=0.84, drive=1.0):
    x = normalize(left, right, peak, drive)
    path = OUT / name
    sf.write(str(path), x.astype(np.float32), SR, format="OGG", subtype="VORBIS")
    print(f"{name}: {len(left) / SR:.2f}s peak={np.max(np.abs(x)):.2f} rms={np.sqrt(np.mean(x * x)):.3f}")


def make_fire_bed():
    rng = np.random.default_rng(1001)
    dur = 6.0
    n = int(dur * SR)
    t = np.arange(n) / SR
    # low roar: two decorrelated low-passed noise beds with slow drift
    rl, rr = stereo_noise(rng, n, 45.0, 320.0)
    slow = 0.72 + 0.28 * np.sin(t * 2.1 + 0.4) * np.sin(t * 0.9 + 1.3)
    roar_l = rl * slow * 0.9
    roar_r = rr * (0.72 + 0.28 * np.sin(t * 1.7 + 2.0) * np.sin(t * 1.1 + 0.2)) * 0.9
    # mid crackle hiss
    hl, hr = stereo_noise(rng, n, 900.0, 4800.0)
    flick = 0.55 + 0.45 * lowpass(rng.standard_normal(n), 9.0, 2) * 6.0
    flick = np.clip(flick, 0.25, 1.6)
    hiss_l = hl * flick * 0.24
    hiss_r = hr * flick * 0.24
    left = roar_l + hiss_l
    right = roar_r + hiss_r
    density = lambda u: 0.35 + 0.65 * np.exp(-((u - 0.55) ** 2) / 0.09)
    add_crackles(rng, left, right, 170, 0.18, 5.55, amp=0.55, density_curve=density)
    env = adsr_env(
        n,
        [(0.0, 0.0), (0.30, 0.55), (0.82, 0.62), (0.95, 0.95), (1.6, 0.82), (2.55, 0.72),
         (3.06, 0.80), (3.25, 1.05), (4.2, 0.92), (4.75, 0.62), (5.35, 0.26), (5.95, 0.0)],
    )
    save("fire_bed.ogg", left * env, right * env, peak=0.80, drive=1.15)


def make_ignite():
    rng = np.random.default_rng(2002)
    dur = 1.7
    n = int(dur * SR)
    t = np.arange(n) / SR
    l = np.zeros(n)
    r = np.zeros(n)
    # sweeping airy whoosh assembled from overlapping band-passed noise layers
    layers = [(220.0, 520.0, 0.10, 0.46), (480.0, 1000.0, 0.16, 0.42), (950.0, 1900.0, 0.22, 0.38),
              (1800.0, 3400.0, 0.27, 0.30), (3000.0, 5600.0, 0.30, 0.22)]
    for lo, hi, center, width in layers:
        nl = bandpass(rng.standard_normal(n), lo, hi)
        nr = bandpass(rng.standard_normal(n), lo, hi)
        e = np.exp(-((t - center) ** 2) / (2.0 * width * width)) + 0.55 * np.exp(-np.maximum(t - center, 0.0) / 0.30) * (t >= center)
        l += nl * e
        r += nr * e
    # warm low thump
    freq = 112.0 * np.exp(-t * 2.4) + 52.0
    phase = 2.0 * np.pi * np.cumsum(freq) / SR
    thump = np.sin(phase) * np.exp(-t * 5.5) * (1.0 - np.exp(-t * 60.0))
    l += thump * 0.9
    r += thump * 0.9
    env = adsr_env(n, [(0.0, 0.0), (0.02, 0.25), (0.30, 1.0), (0.8, 0.42), (1.35, 0.10), (1.68, 0.0)])
    l *= env
    r *= env
    add_crackles(rng, l, r, 34, 0.05, 1.15, amp=0.5)
    save("ignite.ogg", l, r, peak=0.82, drive=1.25)


def make_burn_whoosh():
    rng = np.random.default_rng(3003)
    dur = 2.6
    n = int(dur * SR)
    t = np.arange(n) / SR
    l = np.zeros(n)
    r = np.zeros(n)
    # deep ignition boom
    freq = 88.0 * np.exp(-t * 1.8) + 36.0
    phase = 2.0 * np.pi * np.cumsum(freq) / SR
    boom = np.sin(phase) * np.exp(-t * 2.6) * (1.0 - np.exp(-t * 40.0))
    l += boom * 1.1
    r += boom * 1.1
    # roaring low-mid swell
    rl = bandpass(rng.standard_normal(n), 60.0, 520.0)
    rr = bandpass(rng.standard_normal(n), 60.0, 520.0)
    swell = adsr_env(n, [(0.0, 0.0), (0.10, 0.30), (0.34, 1.0), (0.9, 0.62), (1.6, 0.25), (2.5, 0.0)])
    l += rl * swell * 1.15
    r += rr * swell * 1.15
    # airy sweep over the top
    layers = [(260.0, 620.0, 0.20, 0.42), (560.0, 1250.0, 0.30, 0.44), (1100.0, 2300.0, 0.38, 0.40),
              (2100.0, 4200.0, 0.44, 0.34), (3600.0, 6500.0, 0.48, 0.26)]
    for lo, hi, center, width in layers:
        nl = bandpass(rng.standard_normal(n), lo, hi)
        nr = bandpass(rng.standard_normal(n), lo, hi)
        e = np.exp(-((t - center) ** 2) / (2.0 * width * width)) + 0.5 * np.exp(-np.maximum(t - center, 0.0) / 0.42) * (t >= center)
        l += nl * e * 0.9
        r += nr * e * 0.9
    env = adsr_env(n, [(0.0, 1.0), (1.5, 1.0), (2.0, 0.45), (2.58, 0.0)])
    l *= env
    r *= env
    add_crackles(rng, l, r, 70, 0.08, 1.9, amp=0.55)
    save("burn_whoosh.ogg", l, r, peak=0.88, drive=1.5)


if __name__ == "__main__":
    make_fire_bed()
    make_ignite()
    make_burn_whoosh()
