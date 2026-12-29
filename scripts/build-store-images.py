#!/usr/bin/env python3
"""Turn localized captures into App Store screenshots and one banner per language.

  scripts/build-store-images.py screenshots <captures-dir> [<captures-dir> ...]
  scripts/build-store-images.py banners [language ...]

`screenshots` reads the PNGs written by capture-localized-screens.sh and
capture-localized-mac.sh and writes opaque JPEGs to appstore/screenshots/<lang>/. It refuses
a capture whose size App Store Connect would reject. `banners` composes 1920x1080 artwork from
those JPEGs, the app icon and the store subtitle, rendered with headless Chrome.

Vision Pro shots 02 and 05 (Cinema mode) come from an immersive capture and are never replaced.
Sign-in captures are never exported: Debug builds prefill a development server.
"""

from __future__ import annotations

import html
import os
import subprocess
import sys
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SHOTS = ROOT / "appstore/screenshots"
BANNERS = ROOT / "appstore/banners"
ICON = ROOT / "Labstream/Shared/Resources/Assets.xcassets/CinefinMobileAppIcon.appiconset/Cinefin-Mobile-1024.png"
CHROME = os.environ.get("CHROME", "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome")

LANGUAGES = {"en": "en-US", "pt-BR": "pt-BR", "de": "de-DE", "es": "es-ES", "fr": "fr-FR", "it": "it"}
FOUR = {"01-home": "01", "02-movie": "02", "03-season": "03", "04-movie2": "04"}
PLATFORMS = {
    "iphone": ("iphone69", (1320, 2868), FOUR),
    "ipad": ("ipad13", (2064, 2752), FOUR),
    "mac": ("mac", (2560, 1600), FOUR),
    "visionos": ("visionpro", (3840, 2160), {"01-home": "01", "02-movie": "03", "03-season": "04"}),
}


def size(path: Path) -> tuple[int, int]:
    out = subprocess.run(["magick", "identify", "-format", "%w %h", str(path)],
                         check=True, capture_output=True, text=True).stdout
    width, height = out.split()
    return int(width), int(height)


def export_screenshots(sources: list[Path]) -> int:
    problems, written = [], 0
    for source in sources:
        for platform, (prefix, expected, names) in PLATFORMS.items():
            if not any(source.glob(f"{platform}-*.png")):
                continue
            for language in LANGUAGES:
                for name, number in names.items():
                    capture = source / f"{platform}-{language}-{name}.png"
                    if not capture.exists():
                        problems.append(f"missing {capture.name}")
                        continue
                    if size(capture) != expected:
                        problems.append(f"{capture.name} is {size(capture)}, expected {expected}")
                        continue
                    target = SHOTS / language / f"{prefix}-{number}.jpg"
                    target.parent.mkdir(parents=True, exist_ok=True)
                    subprocess.run(["magick", str(capture), "-background", "#101012", "-alpha", "remove",
                                    "-alpha", "off", "-colorspace", "sRGB", "-strip", "-quality", "90",
                                    str(target)], check=True, stderr=subprocess.DEVNULL)
                    written += 1
    for problem in problems:
        print(problem, file=sys.stderr)
    print(f"{written} screenshots written")
    return 1 if problems or not written else 0


PAGE = """<!doctype html><meta charset="utf-8"><style>
*{{margin:0;box-sizing:border-box}}
body{{width:1920px;height:1080px;overflow:hidden;position:relative;color:#fff3df;
 font-family:-apple-system,"SF Pro Display","Helvetica Neue",sans-serif;
 background:radial-gradient(900px 760px at 68% 46%,#7a2a2f 0,#3b1219 45%,transparent 75%),
 repeating-linear-gradient(90deg,#14060a 0,#2d0c14 70px,#4a141d 104px,#1c080d 150px),#0b0406}}
body:after{{content:"";position:absolute;inset:0;pointer-events:none;
 background:linear-gradient(90deg,rgba(9,3,5,.93) 0,rgba(9,3,5,.72) 34%,transparent 58%),
 linear-gradient(0deg,rgba(9,3,5,.85) 0,transparent 26%)}}
.copy{{position:absolute;left:112px;top:0;width:690px;height:1080px;z-index:3;
 display:flex;flex-direction:column;justify-content:center}}
.brand{{display:flex;align-items:center;gap:26px;font-size:50px;font-weight:600}}
.brand img{{width:104px;height:104px;border-radius:24px;box-shadow:0 12px 36px #000a}}
h1{{font-size:92px;line-height:1.02;letter-spacing:-.025em;font-weight:700;margin:52px 0 40px;text-wrap:balance}}
p{{font-size:32px;line-height:1.35;color:#f3c793}}
.shot{{position:absolute;overflow:hidden;background:#000;box-shadow:0 40px 90px #000c,0 0 110px #ffcf9133}}
.shot img{{display:block;width:100%}}
.mac{{left:850px;top:190px;width:1160px;border-radius:18px;z-index:1}}
.pad{{left:1270px;top:392px;width:456px;border:12px solid #101012;border-radius:34px;z-index:4}}
.phone{{left:1042px;top:470px;width:262px;border:9px solid #101012;border-radius:46px;z-index:5}}
</style><div class="copy"><div class="brand"><img src="{icon}">Cinelume</div>
<h1>{tagline}</h1><p>iPhone · iPad · Mac<br>Apple Vision Pro</p></div>
<div class="shot mac"><img src="{mac}"></div><div class="shot pad"><img src="{pad}"></div>
<div class="shot phone"><img src="{phone}"></div>"""


def build_banners(only: list[str]) -> int:
    BANNERS.mkdir(parents=True, exist_ok=True)
    for language, store in LANGUAGES.items():
        if only and language not in only:
            continue
        shots = SHOTS / language
        tagline = (ROOT / f"appstore/metadata/app/{store}/subtitle.txt").read_text().strip()
        page = PAGE.format(icon=ICON.as_uri(), tagline=html.escape(tagline),
                           mac=(shots / "mac-02.jpg").as_uri(), pad=(shots / "ipad13-01.jpg").as_uri(),
                           phone=(shots / "iphone69-04.jpg").as_uri())
        with tempfile.TemporaryDirectory() as tmp:
            source, png = Path(tmp) / "banner.html", Path(tmp) / "banner.png"
            source.write_text(page)
            subprocess.run([CHROME, "--headless=new", "--disable-gpu", "--hide-scrollbars",
                            "--allow-file-access-from-files", f"--user-data-dir={tmp}/profile",
                            "--window-size=1920,1080", "--force-device-scale-factor=1",
                            "--virtual-time-budget=3000", f"--screenshot={png}", source.as_uri()],
                           check=True, capture_output=True, timeout=90)
            target = BANNERS / f"cinelume-banner-{language}.jpg"
            subprocess.run(["magick", str(png), "-alpha", "off", "-strip", "-quality", "92", str(target)], check=True)
            if size(target) != (1920, 1080):
                print(f"{target.name} has the wrong size", file=sys.stderr)
                return 1
        print(target.relative_to(ROOT))
    return 0


if __name__ == "__main__":
    if len(sys.argv) > 2 and sys.argv[1] == "screenshots":
        sys.exit(export_screenshots([Path(argument) for argument in sys.argv[2:]]))
    if sys.argv[1:2] == ["banners"] and set(sys.argv[2:]) <= set(LANGUAGES):
        sys.exit(build_banners(sys.argv[2:]))
    sys.exit(__doc__)
