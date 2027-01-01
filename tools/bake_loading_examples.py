"""Bake 20 example loading backgrounds from the vanilla panorama faces.

Outputs:
  src/main/resources/assets/cinder_screen/loading/backgrounds/world_01.jpg ... world_20.jpg
  src/main/resources/assets/cinder_screen/loading/loading_backgrounds.txt
"""
from pathlib import Path

import numpy as np
from PIL import Image, ImageOps

ROOT = Path(__file__).resolve().parent.parent
PREVIEW = ROOT / "tools/preview"
OUT = ROOT / "src/main/resources/assets/cinder_screen/loading/backgrounds"
LIST = ROOT / "src/main/resources/assets/cinder_screen/loading/loading_backgrounds.txt"
W, H = 1280, 720
PALETTES = [
    (1.06, 1.01, 0.96),  # warm sunset
    (1.02, 1.04, 1.06),  # cool morning
    (1.12, 1.00, 0.84),  # golden hour
    (0.94, 0.99, 1.12),  # deep twilight
    (1.14, 0.93, 0.88),  # rose dusk
    (0.96, 1.08, 0.98),  # emerald air
    (0.88, 0.92, 1.16),  # blue hour
    (1.10, 1.06, 0.90),  # amber haze
]

def smoothstep(a, b, x):
    t = np.clip((x - a) / (b - a), 0, 1)
    return t * t * (3 - 2 * t)

def bake(index: int) -> None:
    face = index % 6
    variant = index // 6
    src = Image.open(PREVIEW / f"panorama_{face}.png").convert("RGB")
    if variant & 1:
        src = ImageOps.mirror(src)
    cw = src.width
    ch = int(round(cw * H / W))
    shifts = [0, -24, 24, -48]
    top = max(0, min(src.height - ch, (src.height - ch) // 2 + shifts[variant % 4]))
    crop = src.crop((0, top, cw, top + ch)).resize((W, H), Image.Resampling.LANCZOS)
    a = np.asarray(crop).astype(np.float32) / 255.0
    a = np.clip((a - 0.5) * 1.10 + 0.5, 0, 1)
    r, g, b = PALETTES[(face + variant * 3) % len(PALETTES)]
    a[..., 0] *= r
    a[..., 1] *= g
    a[..., 2] *= b
    y = np.linspace(0, 1, H)[:, None]
    x = np.linspace(0, 1, W)[None, :]
    radius = np.sqrt(((x - 0.5) * 1.15) ** 2 + ((y - 0.5) * 1.05) ** 2)
    a *= (1.0 - 0.32 * smoothstep(0.38, 0.86, radius))[..., None]
    a *= (1.0 - 0.46 * smoothstep(0.62, 1.0, y))[..., None]
    a *= (1.0 - 0.28 * smoothstep(0.55, 0.0, x) * smoothstep(0.25, 0.75, y))[..., None]
    a = np.clip(a, 0, 1)
    rgb = np.round(a * 255).astype(np.uint8)
    out = OUT / f"world_{index + 1:02d}.jpg"
    Image.fromarray(rgb, "RGB").save(out, format="JPEG", quality=88, optimize=True)

if __name__ == "__main__":
    OUT.mkdir(parents=True, exist_ok=True)
    LIST.parent.mkdir(parents=True, exist_ok=True)
    for i in range(20):
        bake(i)
    LIST.write_text(
        "# One background image filename per line. Images live in the backgrounds directory.\n"
        + "\n".join(f"world_{i + 1:02d}.jpg" for i in range(20)) + "\n",
        encoding="utf-8",
    )
    print("baked 20 example backgrounds")
