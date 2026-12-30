#!/usr/bin/env python3
"""The 1024x500 Google Play feature graphic in six languages, from the store screenshots.

  python3 android/tools/store_feature_graphic.py FONT.ttf      (an open font with a Bold instance, such as Inter or Roboto)
"""
import math, pathlib, sys
from PIL import Image, ImageChops, ImageDraw, ImageFilter, ImageFont
ROOT = pathlib.Path(__file__).resolve().parents[2] / "playstore"
TEXT = {"en-US": ("Movies from", "your own server"), "de-DE": ("Filme vom", "eigenen Server"), "es-ES": ("Cine desde tu", "propio servidor"),
        "fr-FR": ("Vos films,", "votre serveur"), "it-IT": ("Film dal", "tuo server"), "pt-BR": ("Filmes do seu", "próprio servidor")}
S = 2; W, H = 1024 * S, 500 * S

def font(px, bold=True):
    f = ImageFont.truetype(sys.argv[1], px * S)
    try: f.set_variation_by_axes([{b"Weight": 700 if bold else 500}.get(a["name"], a["default"]) for a in f.get_variation_axes()])
    except OSError: pass
    return f
def curtain():
    row = Image.new("RGB", (W, 1))
    for x in range(W):
        u = x / W; fold = 0.5 + 0.5 * math.sin(u * 46 + 2.2 * math.sin(u * 9)); k = (0.10 + 0.42 * fold) * (0.35 + 0.75 * u)
        row.putpixel((x, 0), (int(12 + 120 * k), int(4 + 22 * k), int(8 + 34 * k)))
    im = row.resize((W, H)); shade = Image.linear_gradient("L").resize((W, H)).point(lambda v: 255 - int(v * 0.45))
    return ImageChops.multiply(im, Image.merge("RGB", [shade] * 3))
def device(im, path, box, radius):
    x, y, w = (v * S for v in box); shot = Image.open(path).convert("RGB"); h = round(shot.height * w / shot.width); b = 7 * S; r = radius * S
    glow = Image.new("RGBA", im.size); ImageDraw.Draw(glow).rounded_rectangle((x - b, y - b + 8 * S, x + w + b, y + h + b + 8 * S), r + b, fill=(0, 0, 0, 200))
    im.paste(glow.filter(ImageFilter.GaussianBlur(14 * S)), (0, 0), glow.filter(ImageFilter.GaussianBlur(14 * S)))
    ImageDraw.Draw(im).rounded_rectangle((x - b, y - b, x + w + b, y + h + b), r + b, fill=(18, 18, 20), outline=(70, 66, 68), width=S)
    m = Image.new("L", (w, h)); ImageDraw.Draw(m).rounded_rectangle((0, 0, w - 1, h - 1), r, fill=255); im.paste(shot.resize((w, h), Image.LANCZOS), (x, y), m)

for lang, lines in TEXT.items():
    im = curtain(); shots = ROOT / "screenshots" / lang; d = ImageDraw.Draw(im)
    device(im, shots / "tablet-01.jpg", (640, 44, 330), 14); device(im, shots / "phone-02.jpg", (516, 118, 196), 18)
    icon = Image.open(ROOT / "graphics/icon-512.png").convert("RGB").resize((60 * S, 60 * S), Image.LANCZOS); m = Image.new("L", icon.size); ImageDraw.Draw(m).rounded_rectangle((0, 0, 60 * S - 1, 60 * S - 1), 14 * S, fill=255)
    im.paste(icon, (52 * S, 118 * S), m); d.text((126 * S, 148 * S), "Cinelume", (255, 243, 224), font(30), anchor="lm")
    size = 52
    while max(d.textlength(t, font(size)) for t in lines) > 430 * S: size -= 1
    for i, t in enumerate(lines): d.text((52 * S, (246 + i * (size + 8)) * S), t, (255, 243, 224), font(size), anchor="lm")
    d.text((52 * S, 372 * S), "Android · Jellyfin", (255, 193, 104), font(22, False), anchor="lm")
    im.resize((1024, 500), Image.LANCZOS).save(ROOT / "graphics" / f"feature-{lang}.png")
