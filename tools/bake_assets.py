"""Bake the textures used by the Cinder splash shaders.

Outputs (src/main/resources/assets/cinder_splash/textures/gui/cinder/):
  mojang_sdf.png   2048x512  R = signed distance, G = tight ink blur, B = wide ink blur
  cinder_sdf.png   2048x512  same layout, typeset locally in Arial Black
  noise.png        512x512   R = low fbm, G = mid fbm, B = high fbm, A = fine grain
"""
import io
import os
import zipfile
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFont
from scipy.ndimage import distance_transform_edt, gaussian_filter

ROOT = Path(__file__).resolve().parent.parent
OUT = ROOT / "src/main/resources/assets/cinder_splash/textures/gui/cinder"
OUT.mkdir(parents=True, exist_ok=True)

W, H = 2048, 512
SPREAD = 32.0  # baked pixels represented by half of the SDF range
FONT = r"C:\Windows\Fonts\ariblk.ttf"


def signed_distance(mask: np.ndarray, spread: float) -> np.ndarray:
    """mask: bool array, True inside. Returns sdf in [0,1], 0.5 at the contour."""
    inside = distance_transform_edt(mask)
    outside = distance_transform_edt(~mask)
    # pixel-centre convention: the contour sits between inside and outside pixels
    d = np.where(mask, inside - 0.5, -(outside - 0.5))
    return np.clip(0.5 + 0.5 * d / spread, 0.0, 1.0)


def pack_sdf(mask: np.ndarray, ink_scale: float) -> Image.Image:
    r = signed_distance(mask, SPREAD)
    f = mask.astype(np.float32)
    tight = np.clip(gaussian_filter(f, sigma=6.0 * ink_scale), 0, 1)
    wide = np.clip(gaussian_filter(f, sigma=26.0 * ink_scale) * 1.6, 0, 1)
    rgba = np.zeros((mask.shape[0], mask.shape[1], 4), dtype=np.uint8)
    rgba[..., 0] = np.round(r * 255.0)
    rgba[..., 1] = np.round(tight * 255.0)
    rgba[..., 2] = np.round(wide * 255.0)
    rgba[..., 3] = 255
    return Image.fromarray(rgba, "RGBA")


def bake_mojang() -> None:
    cache = Path(os.environ.get("TEMP", ".")) / "mojangstudios.png"
    if not cache.exists():
        jar = Path(os.environ["USERPROFILE"]) / (
            ".gradle/caches/fabric-loom/1.20.1/minecraft-client.jar"
        )
        with zipfile.ZipFile(jar) as z:
            cache.write_bytes(z.read("assets/minecraft/textures/gui/title/mojangstudios.png"))
    src = Image.open(cache).convert("RGBA")
    a = np.array(src)
    # The 512x512 vanilla texture stores the wordmark as two 512x256 halves:
    # the top half is the left half of "MOJANG / STUDIOS", the bottom half is
    # the right half. Vanilla draws those two halves side by side (120x60 each).
    left = Image.fromarray(a[0:256, 0:512]).resize((1024, 512), Image.Resampling.BICUBIC)
    right = Image.fromarray(a[256:512, 0:512]).resize((1024, 512), Image.Resampling.BICUBIC)
    alpha = np.zeros((512, 2048), dtype=np.float32)
    alpha[:, :1024] = np.array(left)[..., 3] / 255.0
    alpha[:, 1024:] = np.array(right)[..., 3] / 255.0
    mask = alpha > 0.5
    img = pack_sdf(mask, ink_scale=1.0)
    img.save(OUT / "mojang_sdf.png")
    ys, xs = np.where(mask)
    print("mojang extent", xs.min(), xs.max(), ys.min(), ys.max())


def render_cinder_mask() -> np.ndarray:
    text = "CINDER"
    # measure at a reference size, then scale to the target cap height
    ref = ImageFont.truetype(FONT, 400)
    box = ref.getbbox("C")
    cap_ref = box[3] - box[1]
    target_cap = 322.0
    size = int(round(400 * target_cap / cap_ref))
    ss = 2
    font = ImageFont.truetype(FONT, size * ss)
    tracking = round(size * ss * 0.04)
    advances = [font.getlength(ch) for ch in text]
    total = sum(advances) + tracking * (len(text) - 1)
    big = Image.new("L", (W * ss, H * ss), 0)
    d = ImageDraw.Draw(big)
    x = (W * ss - total) / 2.0
    # vertical centring on the cap height
    cap = font.getbbox("C")
    baseline = (H * ss) / 2.0 + (cap[3] - cap[1]) / 2.0 - cap[3]
    for ch, adv in zip(text, advances):
        bb = font.getbbox(ch)
        d.text((x - bb[0], baseline), ch, font=font, fill=255)
        x += adv + tracking
    big = big.resize((W, H), Image.Resampling.LANCZOS)
    mask = np.array(big) > 127
    ys, xs = np.where(mask)
    print("cinder extent", xs.min(), xs.max(), ys.min(), ys.max(), "font", size, "total", total / ss)
    return mask


def bake_cinder() -> None:
    mask = render_cinder_mask()
    img = pack_sdf(mask, ink_scale=1.0)
    img.save(OUT / "cinder_sdf.png")


def periodic_field(rng: np.random.Generator, beta: float, low_cut: float, size: int = 512) -> np.ndarray:
    white = rng.standard_normal((size, size))
    fy = np.fft.fftfreq(size)[:, None]
    fx = np.fft.fftfreq(size)[None, :]
    k = np.sqrt(fx * fx + fy * fy)
    k[0, 0] = 1.0
    filt = 1.0 / np.power(k, beta)
    filt[k < low_cut] = 0.0
    filt[0, 0] = 0.0
    field = np.real(np.fft.ifft2(np.fft.fft2(white) * filt))
    field -= field.mean()
    field /= field.std() + 1e-9
    return field


def bake_noise() -> None:
    rng = np.random.default_rng(0xC1D3E2)
    n = 512
    low = periodic_field(rng, 3.1, 1.0 / n * 2.0)
    mid = periodic_field(rng, 2.5, 1.0 / n * 8.0)
    high = periodic_field(rng, 1.9, 1.0 / n * 20.0)
    grain = periodic_field(rng, 1.1, 1.0 / n * 48.0)

    def pack(f: np.ndarray, gain: float) -> np.ndarray:
        return np.clip(0.5 + 0.5 * np.tanh(f * gain) * 1.15, 0.0, 1.0)

    rgba = np.zeros((n, n, 4), dtype=np.uint8)
    rgba[..., 0] = np.round(pack(low, 0.65) * 255)
    rgba[..., 1] = np.round(pack(mid, 0.75) * 255)
    rgba[..., 2] = np.round(pack(high, 0.8) * 255)
    rgba[..., 3] = np.round(pack(grain, 0.7) * 255)
    Image.fromarray(rgba, "RGBA").save(OUT / "noise.png")
    for name, ch in zip("RGBA", range(4)):
        print("noise", name, rgba[..., ch].min(), rgba[..., ch].max(), round(float(rgba[..., ch].mean()), 1))


if __name__ == "__main__":
    bake_mojang()
    bake_cinder()
    bake_noise()
