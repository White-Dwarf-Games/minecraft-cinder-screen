"""Compose tools/preview/frame_*.png into a labelled contact sheet."""
from pathlib import Path

from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parent.parent
PREV = ROOT / "tools/preview"
files = sorted(PREV.glob("frame_*.png"))
cols, tw, th = 3, 640, 360
rows = (len(files) + cols - 1) // cols
sheet = Image.new("RGB", (cols * tw, rows * th), (20, 20, 20))
d = ImageDraw.Draw(sheet)
for i, f in enumerate(files):
    im = Image.open(f).resize((tw, th), Image.Resampling.LANCZOS)
    x, y = (i % cols) * tw, (i // cols) * th
    sheet.paste(im, (x, y))
    d.text((x + 8, y + 6), f.stem.replace("frame_", "t="), fill=(255, 255, 0))
sheet.save(PREV / "_sheet.png")
print("sheet", sheet.size, len(files), "frames")
