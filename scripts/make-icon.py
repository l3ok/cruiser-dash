#!/usr/bin/env python3
"""Draws the launcher icon (white "LC" inside a full red ring on black) into app/src/main/res/mipmap-*.
Needs Pillow:  python3 scripts/make-icon.py"""
from PIL import Image, ImageDraw, ImageFont
import os, sys
ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..")
RES = os.path.join(ROOT, "app/src/main/res")
FONT = os.path.join(RES, "font/barlow_condensed_bold.ttf")
RED = (225, 6, 0, 255); WHITE = (255, 255, 255, 255); BG = (11, 11, 11, 255)

def icon(size, radius, width, text, bg=None, rounded=False):
    S = size * 4
    img = Image.new("RGBA", (S, S), (0, 0, 0, 0)); d = ImageDraw.Draw(img)
    if bg:
        if rounded: d.rounded_rectangle((0, 0, S - 1, S - 1), radius=int(S * 0.22), fill=bg)
        else: d.rectangle((0, 0, S, S), fill=bg)
    c = S / 2; r = S * radius; w = int(S * width)
    d.ellipse((c - r, c - r, c + r, c + r), outline=RED, width=w)          # the full red ring
    f = ImageFont.truetype(FONT, int(S * text))
    bb = d.textbbox((0, 0), "LC", font=f)
    d.text((c - (bb[2] - bb[0]) / 2 - bb[0], c - (bb[3] - bb[1]) / 2 - bb[1] + S * 0.008), "LC", font=f, fill=WHITE)
    return img.resize((size, size), Image.LANCZOS)

for name, m in {"mdpi": 1, "hdpi": 1.5, "xhdpi": 2, "xxhdpi": 3, "xxxhdpi": 4}.items():
    d = os.path.join(RES, f"mipmap-{name}"); os.makedirs(d, exist_ok=True)
    icon(int(108 * m), 0.27, 0.05, 0.34).save(os.path.join(d, "ic_launcher_foreground.png"))               # adaptive foreground (108 dp)
    icon(int(48 * m), 0.36, 0.085, 0.46, bg=BG, rounded=True).save(os.path.join(d, "ic_launcher.png"))      # legacy icon (48 dp)

if len(sys.argv) > 1:   # preview sheet
    sheet = Image.new("RGBA", (700, 300), (60, 60, 60, 255))
    sheet.alpha_composite(icon(256, 0.36, 0.085, 0.46, bg=BG, rounded=True), (20, 20))
    fg = icon(432, 0.27, 0.05, 0.34).resize((256, 256)); bg = Image.new("RGBA", (256, 256), BG); bg.alpha_composite(fg)
    m = Image.new("L", (256, 256), 0); ImageDraw.Draw(m).ellipse((0, 0, 255, 255), fill=255); sheet.paste(bg, (300, 20), m)
    sheet.alpha_composite(icon(96, 0.36, 0.085, 0.46, bg=BG, rounded=True), (580, 20)); sheet.alpha_composite(icon(48, 0.36, 0.085, 0.46, bg=BG, rounded=True), (580, 140))
    sheet.save(sys.argv[1])
