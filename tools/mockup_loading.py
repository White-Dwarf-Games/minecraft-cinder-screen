"""Mockup for the Cinder world/server loading screen (1280x720).

Composes a placeholder world background from the vanilla panorama with the real
Cinder wordmark SDF, a placeholder hint on the left, and the loading bar +
Minecraft loading message in the bottom-right corner.

Usage: python tools/mockup_loading.py
Output: tools/preview/loading_mockup.png
"""
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFilter, ImageFont

ROOT = Path(__file__).resolve().parent.parent
PREVIEW = ROOT / "tools/preview"
SDF = ROOT / "src/main/resources/assets/cinder_screen/textures/gui/cinder/cinder_sdf.png"
PANORAMA = PREVIEW / "panorama_0.png"
FONT_SHEET = PREVIEW / "ascii_font.png"
OUT = PREVIEW / "loading_mockup.png"

W, H = 1280, 720
MARGIN = 44

EMBER = (255, 138, 46)
EMBER_BRIGHT = (255, 190, 104)
EMBER_DEEP = (214, 74, 22)


def smoothstep(e0, e1, x):
    t = np.clip((x - e0) / (e1 - e0), 0.0, 1.0)
    return t * t * (3.0 - 2.0 * t)


def make_background() -> Image.Image:
    src = Image.open(PANORAMA).convert("RGB")
    # centre 16:9 crop of the square panorama face
    cw = src.width
    ch = int(round(cw * H / W))
    top = (src.height - ch) // 2 - 30
    crop = src.crop((0, top, cw, top + ch)).resize((W, H), Image.Resampling.LANCZOS)

    a = np.asarray(crop).astype(np.float32) / 255.0
    # gentle cinematic grade: warm highlights, cool-ish shadows, richer contrast
    a = np.clip((a - 0.5) * 1.12 + 0.5, 0.0, 1.0)
    a[..., 0] *= 1.06
    a[..., 1] *= 1.01
    a[..., 2] *= 0.96

    y = np.linspace(0.0, 1.0, H)[:, None]
    x = np.linspace(0.0, 1.0, W)[None, :]
    # vignette
    r = np.sqrt(((x - 0.5) * 1.15) ** 2 + ((y - 0.5) * 1.05) ** 2)
    a *= (1.0 - 0.38 * smoothstep(0.38, 0.86, r))[..., None]
    # bottom fade so the corners read clearly
    a *= (1.0 - 0.52 * smoothstep(0.62, 1.0, y))[..., None]
    # left edge shade behind the hint
    a *= (1.0 - 0.30 * smoothstep(0.55, 0.0, x) * smoothstep(0.25, 0.75, y))[..., None]
    a = np.clip(a, 0.0, 1.0)
    return Image.fromarray((a * 255).astype(np.uint8), "RGB").convert("RGBA")


def make_wordmark(target_height: int) -> Image.Image:
    sdf = np.asarray(Image.open(SDF).convert("RGBA"))
    r = sdf[..., 0].astype(np.float32) / 255.0
    # contour is at 0.5; half range = 32 texture pixels
    alpha = np.clip((r - 0.5) * 64.0 + 0.5, 0.0, 1.0)
    mask = Image.fromarray((alpha * 255).astype(np.uint8), "L")
    bbox = mask.getbbox()
    mask = mask.crop(bbox)

    scale = target_height / mask.height
    tw = int(round(mask.width * scale))
    ink = mask.resize((tw, target_height), Image.Resampling.LANCZOS)

    pad = 32
    w, h = tw + pad * 2, target_height + pad * 2

    # tight outer ember glow (kept subtle so the serif edges stay crisp)
    glow = Image.new("L", (w, h), 0)
    glow.paste(ink, (pad, pad))
    glow = glow.filter(ImageFilter.GaussianBlur(4.5))
    glow_arr = np.asarray(glow).astype(np.float32) / 255.0
    glow_layer = np.zeros((h, w, 4), dtype=np.float32)
    glow_layer[..., 0] = 255
    glow_layer[..., 1] = 92
    glow_layer[..., 2] = 28
    glow_layer[..., 3] = np.clip(glow_arr * 1.2, 0.0, 1.0) * 0.30

    # soft dark drop shadow for separation
    shadow = Image.new("L", (w, h), 0)
    shadow.paste(ink, (pad + 2, pad + 3))
    shadow = shadow.filter(ImageFilter.GaussianBlur(3))
    sh_arr = np.asarray(shadow).astype(np.float32) / 255.0
    shadow_layer = np.zeros((h, w, 4), dtype=np.float32)
    shadow_layer[..., 0:3] = (10, 4, 2)
    shadow_layer[..., 3] = np.clip(sh_arr * 1.2, 0.0, 1.0) * 0.65

    # ink: warm white gradient, slightly creamier at the bottom
    ink_arr = np.asarray(ink).astype(np.float32) / 255.0
    ink_layer = np.zeros((h, w, 4), dtype=np.float32)
    ink_layer[pad:pad + target_height, pad:pad + tw, 0] = 1.0
    ink_layer[pad:pad + target_height, pad:pad + tw, 1] = 0.965
    ink_layer[pad:pad + target_height, pad:pad + tw, 2] = 0.915
    ink_layer[pad:pad + target_height, pad:pad + tw, 3] = ink_arr
    # warm rim inside the edges
    rim_src = Image.new("L", (w, h), 0)
    rim_src.paste(ink, (pad, pad))
    blurred = np.asarray(rim_src.filter(ImageFilter.GaussianBlur(3))).astype(np.float32) / 255.0
    blurred = blurred[pad:pad + target_height, pad:pad + tw]
    rim = np.clip(ink_arr - blurred * 0.55, 0.0, 1.0) * ink_arr
    ink_layer[pad:pad + target_height, pad:pad + tw, 0] = np.clip(
        ink_layer[pad:pad + target_height, pad:pad + tw, 0] + rim * 0.0, 0, 1)
    ink_layer[pad:pad + target_height, pad:pad + tw, 1] = np.clip(
        ink_layer[pad:pad + target_height, pad:pad + tw, 1] - rim * 0.18, 0, 1)
    ink_layer[pad:pad + target_height, pad:pad + tw, 2] = np.clip(
        ink_layer[pad:pad + target_height, pad:pad + tw, 2] - rim * 0.38, 0, 1)

    out = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    for layer in (shadow_layer, glow_layer, ink_layer):
        li = Image.fromarray((np.clip(layer, 0, 1) * 255).astype(np.uint8), "RGBA")
        out = Image.alpha_composite(out, li)
    return out, pad


class MinecraftFont:
    def __init__(self):
        self.sheet = np.asarray(Image.open(FONT_SHEET).convert("RGBA"))
        self.adv = {}

    def glyph(self, ch):
        code = ord(ch) - 32
        if code < 0 or code >= 256:
            code = 0
        # the sheet has two blank rows before the 96 printable ASCII glyphs
        col, row = code % 16, 2 + code // 16
        cell = self.sheet[row * 8:(row + 1) * 8, col * 8:(col + 1) * 8]
        alpha = cell[..., 3]
        cols = np.where(alpha.any(axis=0))[0]
        if len(cols) == 0:
            return alpha, 4
        width = int(cols.max() + 1)
        return alpha[:, :width], width

    def text_width(self, text, scale):
        total = 0
        for ch in text:
            _, w = self.glyph(ch)
            total += (w + 1) * scale
        return max(0, total - scale)

    def draw(self, img, text, x, y, scale=2, color=(255, 255, 255),
             shadow=True, shadow_color=(18, 10, 8, 190), align="left"):
        if align == "right":
            x = x - self.text_width(text, scale)
        elif align == "center":
            x = x - self.text_width(text, scale) // 2
        layer = Image.new("RGBA", img.size, (0, 0, 0, 0))
        px = np.zeros((img.height, img.width, 4), dtype=np.uint8)
        cur = x
        for ch in text:
            alpha, w = self.glyph(ch)
            if alpha.any():
                for oy in range(alpha.shape[0]):
                    for ox in range(w):
                        a = int(alpha[oy, ox])
                        if a == 0:
                            continue
                        bx, by = cur + ox * scale, y + oy * scale
                        if bx < 0 or by < 0 or bx + scale > img.width or by + scale > img.height:
                            continue
                        px[by:by + scale, bx:bx + scale] = (*color, a)
            cur += (w + 1) * scale
        layer = Image.fromarray(px, "RGBA")
        if shadow:
            sh = Image.new("RGBA", img.size, (0, 0, 0, 0))
            sh_arr = np.zeros((img.height, img.width, 4), dtype=np.uint8)
            a = px[..., 3]
            o = scale
            sh_arr[o:, o:, 0] = shadow_color[0]
            sh_arr[o:, o:, 1] = shadow_color[1]
            sh_arr[o:, o:, 2] = shadow_color[2]
            sh_arr[o:, o:, 3] = (a[:-o, :-o].astype(np.float32) * shadow_color[3] / 255.0).astype(np.uint8)
            sh = Image.fromarray(sh_arr, "RGBA")
            img = Image.alpha_composite(img, sh)
        return Image.alpha_composite(img, layer)


def draw_hint(img: Image.Image, font: MinecraftFont) -> Image.Image:
    x = MARGIN
    center_y = int(H * 0.60)
    lines = ["The world is yours", "to shape."]

    line_h = 8 * 2 + 10
    block_h = len(lines) * line_h - 6
    top = center_y - block_h // 2

    ty = top
    for line in lines:
        img = font.draw(img, line, x, ty, scale=2, color=(248, 242, 232))
        ty += line_h
    return img


def draw_loading(img: Image.Image, font: MinecraftFont) -> Image.Image:
    bar_w, bar_h = 330, 10
    bar_x = W - MARGIN - bar_w
    bar_y = H - MARGIN - 10
    msg = "Generating world"
    progress = 0.64

    # message right-aligned above the bar
    img = font.draw(img, msg, bar_x + bar_w, bar_y - 24, scale=2,
                    color=(250, 246, 240), align="right")

    # track with soft shadow
    track = Image.new("RGBA", img.size, (0, 0, 0, 0))
    d = ImageDraw.Draw(track)
    d.rounded_rectangle([bar_x, bar_y, bar_x + bar_w, bar_y + bar_h], radius=bar_h // 2,
                        fill=(10, 7, 6, 185), outline=(255, 255, 255, 34), width=1)
    shadow = track.filter(ImageFilter.GaussianBlur(4))
    img = Image.alpha_composite(img, shadow)
    img = Image.alpha_composite(img, track)

    # ember progress fill with gradient + glow
    fill_w = int(round((bar_w - 4) * progress))
    fill = Image.new("RGBA", (fill_w, bar_h - 4), (0, 0, 0, 0))
    fa = np.zeros((bar_h - 4, fill_w, 4), dtype=np.float32)
    t = np.linspace(0.0, 1.0, fill_w)[None, :]
    for c in range(3):
        fa[..., c] = (EMBER_DEEP[c] * (1 - t) + EMBER_BRIGHT[c] * t) / 255.0
    fa[..., 3] = 1.0
    # rounded ends via mask
    mask = Image.new("L", (fill_w, bar_h - 4), 0)
    ImageDraw.Draw(mask).rounded_rectangle(
        [0, 0, fill_w - 1, bar_h - 5], radius=(bar_h - 4) // 2, fill=255)
    fill = Image.fromarray((np.clip(fa, 0, 1) * 255).astype(np.uint8), "RGBA")
    fill.putalpha(mask)
    fill_layer = Image.new("RGBA", img.size, (0, 0, 0, 0))
    fill_layer.paste(fill, (bar_x + 2, bar_y + 2))
    glow = fill_layer.filter(ImageFilter.GaussianBlur(6))
    glow_a = np.asarray(glow).astype(np.float32)
    glow_a[..., 3] *= 0.55
    img = Image.alpha_composite(img, Image.fromarray(np.clip(glow_a, 0, 255).astype(np.uint8), "RGBA"))
    img = Image.alpha_composite(img, fill_layer)

    # small bright leading edge at the tip of the fill
    tip = Image.new("RGBA", img.size, (0, 0, 0, 0))
    td = ImageDraw.Draw(tip)
    tx = bar_x + 2 + fill_w
    td.ellipse([tx - 4, bar_y + 4, tx + 4, bar_y + bar_h - 4], fill=(*EMBER_BRIGHT, 230))
    tip = tip.filter(ImageFilter.GaussianBlur(1.2))
    img = Image.alpha_composite(img, tip)
    return img


def main():
    img = make_background()
    font = MinecraftFont()
    img = draw_hint(img, font)
    img = draw_loading(img, font)

    wordmark, pad = make_wordmark(40)
    wx = MARGIN - pad
    wy = H - MARGIN - 40 - pad + 2
    img.alpha_composite(wordmark, (wx, wy))

    img.convert("RGB").save(OUT)
    print("saved", OUT)


if __name__ == "__main__":
    main()
