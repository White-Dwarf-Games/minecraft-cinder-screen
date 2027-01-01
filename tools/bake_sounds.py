"""Offline synthesis of the Cinder screen cue.

Outputs (src/main/resources/assets/cinder_screen/sounds/):
  cinder_theme.ogg   ~5.5 s continuous gentle theme spanning the whole cinematic

Design: a warm, soft pad, a low humming melody, airy breath and high glassy
shimmer underpin sparse, gentle fire crackles during the burns. The melody,
crackles and ambience share one fade-out so the cue settles with the visual
ember tail. There are no bells or chimes, no sub-bass boom and no distortion;
everything is synthesized from sine partials, filtered noise and a soft
synthesized reverb. Deterministic (fixed seeds).
"""
from pathlib import Path

import numpy as np
import soundfile as sf
from scipy.signal import butter, fftconvolve, sosfilt

ROOT = Path(__file__).resolve().parent.parent
OUT = ROOT / "src/main/resources/assets/cinder_screen/sounds"
OUT.mkdir(parents=True, exist_ok=True)
SR = 44100
DUR = 5.50
N = int(DUR * SR)
T = np.arange(N) / SR
T_RELEASE_START = 4.45
T_RELEASE_END = 5.45


def bandpass(x, lo, hi, order=2):
    lo = max(20.0, lo)
    hi = min(SR * 0.45, hi)
    sos = butter(order, [lo, hi], btype="band", fs=SR, output="sos")
    return sosfilt(sos, x, axis=0)


def lowpass(x, cutoff, order=2):
    sos = butter(order, min(cutoff, SR * 0.45), btype="low", fs=SR, output="sos")
    return sosfilt(sos, x, axis=0)


def highpass(x, cutoff, order=2):
    sos = butter(order, max(20.0, cutoff), btype="high", fs=SR, output="sos")
    return sosfilt(sos, x, axis=0)


def env(points):
    """Piecewise-linear envelope from [(seconds, value), ...]."""
    ts = [p[0] for p in points]
    vs = [p[1] for p in points]
    return np.interp(T, ts, vs)


def normalize_peak(x, peak):
    m = np.max(np.abs(x)) + 1e-12
    return x * (peak / m)


def pan_gains(pan):
    """Equal-power stereo gains for pan in [0, 1]."""
    angle = pan * np.pi * 0.5
    return np.cos(angle), np.sin(angle)


def make_pad():
    """Warm D major add9 pad with slow chorus and a gentle swell."""
    voices = [
        (73.42, 0.90, 0.34),   # D2
        (110.00, 0.68, 0.42),  # A2
        (146.83, 0.34, 0.50),  # D3
        (185.00, 0.22, 0.58),  # F#3
        (220.00, 0.16, 0.46),  # A3
        (329.63, 0.06, 0.60),  # E4
    ]
    shape = env(
        [
            (0.0, 0.0), (0.40, 0.30), (0.92, 0.80), (1.8, 0.86),
            (2.55, 0.84), (3.15, 1.0), (4.0, 0.92), (4.55, 0.95),
        ]
    )
    rng = np.random.default_rng(1101)
    left = np.zeros(N)
    right = np.zeros(N)
    for freq, amp, pan in voices:
        gl, gr = pan_gains(pan)
        for cents in (-5.0, 5.0):
            f = freq * 2.0 ** (cents / 1200.0)
            phase = rng.uniform(0.0, 2.0 * np.pi)
            lfo_rate = rng.uniform(0.13, 0.22)
            lfo = 1.0 + 0.10 * np.sin(2.0 * np.pi * lfo_rate * T + rng.uniform(0, 2 * np.pi))
            tone = np.sin(2.0 * np.pi * f * T + phase)
            tone += 0.10 * np.sin(2.0 * np.pi * 2.0 * f * T + phase * 1.7)
            left += tone * lfo * gl * amp
            right += tone * lfo * gr * amp
    left *= shape
    right *= shape
    return normalize_peak(left, 0.30), normalize_peak(right, 0.30)


def make_air():
    """Soft broadband breath plus a slow left-to-right high shimmer."""
    rng = np.random.default_rng(1202)
    # Broad breath.
    bl = normalize_peak(bandpass(rng.standard_normal(N), 450.0, 2800.0), 1.0)
    br = normalize_peak(bandpass(rng.standard_normal(N), 450.0, 2800.0), 1.0)
    breath_env = env(
        [
            (0.0, 0.0), (0.45, 0.45), (1.0, 0.85), (2.4, 0.78),
            (2.95, 0.82), (3.55, 1.0), (4.35, 0.78), (4.55, 0.70),
        ]
    )
    left = bl * breath_env * 0.105
    right = br * breath_env * 0.105

    # High shimmer moving across the stereo field during both reveals.
    sl = normalize_peak(bandpass(rng.standard_normal(N), 2200.0, 6000.0), 1.0)
    sr = normalize_peak(bandpass(rng.standard_normal(N), 2200.0, 6000.0), 1.0)
    shimmer_env = env(
        [
            (0.0, 0.0), (0.72, 0.0), (0.95, 0.32), (1.35, 0.85),
            (1.9, 0.62), (2.4, 0.36), (2.78, 0.16), (3.05, 0.10),
            (3.32, 0.55), (3.8, 0.88), (4.3, 0.50), (4.55, 0.35),
        ]
    )
    pan = env(
        [
            (0.0, 0.30), (0.85, 0.24), (2.55, 0.78), (3.1, 0.30),
            (4.35, 0.76), (5.4, 0.50),
        ]
    )
    gl, gr = pan_gains(pan)
    left += (sl * gl + sr * gr * 0.35) * shimmer_env * 0.075
    right += (sr * gr + sl * gl * 0.35) * shimmer_env * 0.075
    return left, right


def make_melody():
    """Quiet, low humming line in the D3-A3 register (soft sine, no edge)."""
    notes = [
        (0.55, 0.70, 146.83),  # D3
        (1.15, 0.70, 185.00),  # F#3
        (1.78, 0.85, 220.00),  # A3
        (2.55, 0.85, 185.00),  # F#3 (hold)
        (3.25, 0.70, 220.00),  # A3
        (3.75, 0.70, 185.00),  # F#3
        (4.25, 0.60, 146.83),  # D3 (resolution)
    ]
    left = np.zeros(N)
    right = np.zeros(N)
    attack = 0.18
    release = 0.45
    for start, hold, freq in notes:
        length = hold + release
        i0 = int(round(start * SR))
        n = min(int(length * SR), N - i0)
        if n <= 0:
            continue
        tt = np.arange(n) / SR
        # Very smooth attack and long release, with a held middle.
        e = np.ones(n)
        na = min(n, int(attack * SR))
        e[:na] = np.sin(np.linspace(0.0, np.pi * 0.5, na)) ** 2
        nr = min(n, int(release * SR))
        e[n - nr :] *= np.cos(np.linspace(0.0, np.pi * 0.5, nr)) ** 2
        # Slow, subtle vibrato arrives after the note has settled.
        vib_depth = 0.003 * np.clip((tt - 0.20) / 0.30, 0.0, 1.0)
        vibrato = vib_depth * np.sin(2.0 * np.pi * 4.2 * tt)
        for cents, pan, amp in ((-3.0, 0.42, 0.060), (3.0, 0.58, 0.053)):
            f = freq * 2.0 ** (cents / 1200.0)
            phase = 2.0 * np.pi * np.cumsum(f * (1.0 + vibrato)) / SR
            # Nearly pure fundamental: dark, humming, no bright harmonics.
            tone = np.sin(phase) + 0.07 * np.sin(2.0 * phase)
            gl, gr = pan_gains(pan)
            left[i0 : i0 + n] += tone * e * amp * gl
            right[i0 : i0 + n] += tone * e * amp * gr
    return left, right


def add_crackles(rng, left, right, count, t0, t1, weight, gain):
    """Adds gentle, sparse fire crackles: tiny band-passed noise pops."""
    for _ in range(count):
        u = rng.random()
        for _try in range(12):
            candidate = rng.random()
            if rng.random() < weight(t0 + (t1 - t0) * candidate):
                u = candidate
                break
        t = t0 + (t1 - t0) * u
        lo = rng.uniform(700.0, 2200.0)
        hi = min(8500.0, lo * rng.uniform(1.8, 3.2))
        dur = rng.uniform(0.003, 0.022)
        n = max(12, int(dur * SR))
        tt = np.arange(n) / SR
        body = rng.standard_normal(n) * np.exp(
            -tt / rng.uniform(0.0015, 0.006)
        )
        body *= 1.0 - np.exp(-tt / 0.0004)
        pop = bandpass(body, lo, hi)
        pop /= np.max(np.abs(pop)) + 1e-9
        i = int(t * SR)
        if i >= N - 1:
            continue
        m = min(n, N - i)
        gl, gr = pan_gains(rng.uniform(0.2, 0.8))
        a = gain * rng.uniform(0.30, 1.0)
        left[i : i + m] += pop[:m] * a * gl
        right[i : i + m] += pop[:m] * a * gr


def make_ir(rng, dur=2.4, decay=0.55):
    """Soft synthesized reverb impulse response (stereo, energy normalized)."""
    n = int(dur * SR)
    tt = np.arange(n) / SR
    envelope = np.exp(-tt / decay)
    ir_l = highpass(lowpass(rng.standard_normal(n), 3800.0), 180.0) * envelope
    ir_r = highpass(lowpass(rng.standard_normal(n), 3800.0), 180.0) * envelope
    fade = int(0.012 * SR)
    ramp = np.sin(np.linspace(0.0, np.pi * 0.5, fade)) ** 2
    ir_l[:fade] *= ramp
    ir_r[:fade] *= ramp
    ir_l /= np.sqrt(np.sum(ir_l * ir_l)) + 1e-12
    ir_r /= np.sqrt(np.sum(ir_r * ir_r)) + 1e-12
    return ir_l, ir_r


def make_theme():
    pad_l, pad_r = make_pad()
    air_l, air_r = make_air()
    melody_l, melody_r = make_melody()

    crackle_l = np.zeros(N)
    crackle_r = np.zeros(N)
    rng = np.random.default_rng(1303)

    def crackle_weight(t):
        burn1 = np.exp(-((t - 1.65) / 0.72) ** 2)
        burn2 = np.exp(-((t - 3.85) / 0.68) ** 2)
        return min(1.0, 0.10 + 0.95 * max(burn1, burn2))

    add_crackles(
        rng, crackle_l, crackle_r, 82, 0.35, 4.95, crackle_weight, gain=0.24
    )

    dry_l = pad_l + air_l + melody_l + crackle_l
    dry_r = pad_r + air_r + melody_r + crackle_r

    send_l = pad_l * 0.50 + air_l * 0.35 + melody_l * 0.85 + crackle_l * 0.45
    send_r = pad_r * 0.50 + air_r * 0.35 + melody_r * 0.85 + crackle_r * 0.45
    ir_l, ir_r = make_ir(np.random.default_rng(1404))
    wet_l = fftconvolve(send_l, ir_l, mode="full")[:N] * 0.42
    wet_r = fftconvolve(send_r, ir_r, mode="full")[:N] * 0.42

    left = highpass(dry_l + wet_l, 28.0)
    right = highpass(dry_r + wet_r, 28.0)

    # Shared release: ambience, melody, crackles and reverb all fade together
    # over a long, smooth cosine-squared curve.
    release = np.ones(N)
    i0 = int(T_RELEASE_START * SR)
    i1 = int(T_RELEASE_END * SR)
    release[i0:i1] = np.cos(
        np.linspace(0.0, np.pi * 0.5, i1 - i0)
    ) ** 2
    release[i1:] = 0.0
    # Short fade-in to guarantee a clean start.
    fade_in = int(0.12 * SR)
    release[:fade_in] *= np.sin(np.linspace(0.0, np.pi * 0.5, fade_in)) ** 2
    left *= release
    right *= release

    x = np.stack([left, right], axis=-1)
    x = normalize_peak(x, 0.60)
    path = OUT / "cinder_theme.ogg"
    sf.write(str(path), x.astype(np.float32), SR, format="OGG", subtype="VORBIS")
    rms = np.sqrt(np.mean(x * x))
    print(
        f"{path.name}: {N / SR:.2f}s peak={np.max(np.abs(x)):.3f} "
        f"rms={rms:.4f} ({20.0 * np.log10(rms + 1e-12):.1f} dBFS)"
    )


if __name__ == "__main__":
    make_theme()
