"""Bake the textures used by the Cinder world/server loading screen.

Outputs (src/main/resources/assets/cinder_screen/textures/gui/cinder/):
  loading_world.png     1280x720  RGBA  graded Minecraft panorama placeholder
  loading_wordmark.png  RGBA     CINDER wordmark with ember glow/shadow

Constants shared with dev.cinder.screen.CinderLoadingScreen:
  WORDMARK_INK_HEIGHT = 160 px (ink height in the baked texture)
  WORDMARK_PAD        = 56 px  (transparent padding around the ink)
"""
from pathlib import Path

import numpy as np
from PIL import Image, ImageFilter

ROOT = Path(__file__).resolve().parent.parent
RES = ROOT / "src/main/resources/assets/cinder_screen/textures/gui/cinder"
PANORAMA = ROOT / "tools/preview/panorama_0.png"
SDF = RES / "cinder_sdf.png"

WORDMARK_INK_HEIGHT = 160
WORDMARK_PAD = 56
W, H = 1280, 720


def smoothstep(e0, e1, x):
    t = np.clip((x - e0) / (e1 - e0), 0.0, 1.0)
    return t * t * (3.0 - 2.0 * t)


def bake_world() -> None:
    src = Image.open(PANORAMA).convert("RGB")
    cw = src.width
    ch = int(round(cw * H / W))
    top = (src.height - ch) // 2 - 30
    crop = src.crop((0, top, cw, top + ch)).resize((W, H), Image.Resampling.LANCZOS)

    a = np.asarray(crop).astype(np.float32) / 255.0
    a = np.clip((a - 0.5) * 1.12 + 0.5, 0.0, 1.0)
    a[..., 0] *= 1.06
    a[..., 1] *= 1.01
    a[..., 2] *= 0.96

    y = np.linspace(0.0, 1.0, H)[:, None]
    x = np.linspace(0.0, 1.0, W)[None, :]
    r = np.sqrt(((x - 0.5) * 1.15) ** 2 + ((y - 0.5) * 1.05) ** 2)
    a *= (1.0 - 0.38 * smoothstep(0.38, 0.86, r))[..., None]
    a *= (1.0 - 0.52 * smoothstep(0.62, 1.0, y))[..., None]
    a *= (1.0 - 0.30 * smoothstep(0.55, 0.0, x) * smoothstep(0.25, 0.75, y))[..., None]
    a = np.clip(a, 0.0, 1.0)

    rgba = np.zeros((H, W, 4), dtype=np.uint8)
    rgba[..., :3] = np.round(a * 255.0).astype(np.uint8)
    rgba[..., 3] = 255
    out = RES / "loading_world.png"
    Image.fromarray(rgba, "RGBA").save(out)
    print("saved", out, (W, H))


def bake_wordmark() -> None:
    sdf = np.asarray(Image.open(SDF).convert("RGBA"))
    r = sdf[..., 0].astype(np.float32) / 255.0
    alpha = np.clip((r - 0.5) * 64.0 + 0.5, 0.0, 1.0)
    mask = Image.fromarray((alpha * 255).astype(np.uint8), "L")
    mask = mask.crop(mask.getbbox())

    scale = WORDMARK_INK_HEIGHT / mask.height
    tw = int(round(mask.width * scale))
    ink = mask.resize((tw, WORDMARK_INK_HEIGHT), Image.Resampling.LANCZOS)
    pad = WORDMARK_PAD
    w, h = tw + pad * 2, WORDMARK_INK_HEIGHT + pad * 2

    # plain warm-white ink, no ember glow or surrounding color
    ink_arr = np.asarray(ink).astype(np.float32) / 255.0
    ink_layer = np.zeros((h, w, 4), dtype=np.float32)
    ink_layer[pad:pad + WORDMARK_INK_HEIGHT, pad:pad + tw, 0] = 1.0
    ink_layer[pad:pad + WORDMARK_INK_HEIGHT, pad:pad + tw, 1] = 0.965
    ink_layer[pad:pad + WORDMARK_INK_HEIGHT, pad:pad + tw, 2] = 0.915
    ink_layer[pad:pad + WORDMARK_INK_HEIGHT, pad:pad + tw, 3] = ink_arr

    # keep only a subtle dark drop shadow for legibility; no colored halo
    shadow = Image.new("L", (w, h), 0)
    shadow.paste(ink, (pad + 6, pad + 10))
    shadow = shadow.filter(ImageFilter.GaussianBlur(10))
    sh_arr = np.asarray(shadow).astype(np.float32) / 255.0
    shadow_layer = np.zeros((h, w, 4), dtype=np.float32)
    shadow_layer[..., 0:3] = (0.0, 0.0, 0.0)
    shadow_layer[..., 3] = np.clip(sh_arr * 1.2, 0.0, 1.0) * 0.55

    out = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    for layer in (shadow_layer, ink_layer):
        li = Image.fromarray((np.clip(layer, 0, 1) * 255).astype(np.uint8), "RGBA")
        out = Image.alpha_composite(out, li)
    dest = RES / "loading_wordmark.png"
    out.save(dest)
    print("saved", dest, (w, h), "ink", (tw, WORDMARK_INK_HEIGHT), "pad", pad)


if __name__ == "__main__":
    bake_world()
    bake_wordmark()
