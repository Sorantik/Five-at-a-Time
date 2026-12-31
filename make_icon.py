#!/usr/bin/env python3
"""Five at a Time icon: five glowing cartridges on a dark arcade shelf,
the middle one taller with a bold 5. Dark tile for OLED."""
import os
from PIL import Image, ImageDraw, ImageFont

HERE = os.path.dirname(os.path.abspath(__file__))
SS = 4
SIZE = 512 * SS
img = Image.new("RGBA", (SIZE, SIZE), (0, 0, 0, 0))
d = ImageDraw.Draw(img)

# Dark rounded tile with a faint arcade grid
d.rounded_rectangle([0, 0, SIZE, SIZE], radius=96 * SS, fill=(10, 10, 18, 255))
for x in range(64 * SS, SIZE, 64 * SS):
    d.line([(x, 0), (x, SIZE)], fill=(70, 60, 140, 40), width=2 * SS)
for y in range(64 * SS, SIZE, 64 * SS):
    d.line([(0, y), (SIZE, y)], fill=(70, 60, 140, 40), width=2 * SS)

colors = [(0, 200, 220), (255, 170, 0), (255, 70, 120), (120, 230, 90), (170, 110, 255)]
shelf_y = 420
# Five cartridges standing on the shelf
for i, c in enumerate(colors):
    cx = 76 + i * 90
    h = 300 if i == 2 else 240
    top = shelf_y - h
    # cartridge body
    d.rounded_rectangle([(cx - 36) * SS, top * SS, (cx + 36) * SS, shelf_y * SS],
                        radius=12 * SS, fill=c + (255,))
    # label
    d.rounded_rectangle([(cx - 26) * SS, (top + 26) * SS, (cx + 26) * SS, (top + 120) * SS],
                        radius=8 * SS, fill=(12, 12, 22, 255))
    # grip ridges
    for r in range(3):
        y = shelf_y - 34 - r * 18
        d.line([(cx - 24) * SS, y * SS, (cx + 24) * SS, y * SS],
               fill=(0, 0, 0, 90), width=6 * SS)

# Bold 5 on the middle cartridge label
try:
    font = ImageFont.truetype("/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf", 92 * SS)
except Exception:
    font = ImageFont.load_default()
d.text((256 * SS, (shelf_y - 300 + 73) * SS), "5", font=font,
       fill=(255, 255, 255, 255), anchor="mm")

# Shelf plank with warm under-glow
d.rounded_rectangle([36 * SS, shelf_y * SS, 476 * SS, (shelf_y + 26) * SS],
                    radius=10 * SS, fill=(120, 72, 30, 255))
d.line([(36 * SS, (shelf_y + 34) * SS), (476 * SS, (shelf_y + 34) * SS)],
       fill=(255, 170, 0, 160), width=5 * SS)

mask = Image.new("L", (SIZE, SIZE), 0)
md = ImageDraw.Draw(mask)
md.rounded_rectangle([0, 0, SIZE, SIZE], radius=96 * SS, fill=255)
img.putalpha(mask)

for folder, px in (("mipmap-xxhdpi", 144), ("mipmap-xxxhdpi", 192)):
    out_dir = os.path.join(HERE, "res", folder)
    os.makedirs(out_dir, exist_ok=True)
    out = os.path.join(out_dir, "ic_launcher.png")
    img.resize((px, px), Image.LANCZOS).save(out)
    print("wrote", out, px)
