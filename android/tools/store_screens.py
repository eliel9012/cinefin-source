#!/usr/bin/env python3
"""Store screenshots from an emulator already signed in to store_catalog.py.

  python3 tools/store_screens.py SERIAL PACKAGE phone|tablet OUT_DIR [lang ...]     langs: en de es fr it pt
"""
import json, pathlib, re, subprocess, sys, time, urllib.request
import xml.etree.ElementTree as ET
sys.argv, args = [sys.argv[0], "."], sys.argv[1:]
import store_catalog as cat
D, PKG, DEVICE, OUT = args[0], args[1], args[2], pathlib.Path(args[3]); LANGS = args[4:] or cat.ORDER
RES = cat.mock.HERE.parent / "app/src/main/res"
PLAY = dict(en="en-US", de="de-DE", es="es-ES", fr="fr-FR", it="it-IT", pt="pt-BR")

def adb(*a, out=False): return subprocess.run(["adb", "-s", D, *a], capture_output=True, stdin=subprocess.DEVNULL, timeout=60).stdout
def sh(*a): return adb("shell", *a).decode(errors="replace")
def string(name, lang):
    for f in (RES / ("values" if lang == "en" else f"values-{lang}")).glob("strings*.xml"):
        for s in ET.parse(f).getroot():
            if s.get("name") == name: return s.text.replace("\\'", "'")
def nodes():
    sh("rm", "-f", "/sdcard/u.xml"); sh("uiautomator", "dump", "/sdcard/u.xml"); x = sh("cat", "/sdcard/u.xml")
    return list(ET.fromstring(x).iter("node")) if x.startswith("<?xml") else []
def tap(text, last=False, tries=6):
    for _ in range(tries):
        hit = [n for n in nodes() if text in (n.get("text"), n.get("content-desc"))]
        if hit:
            b = list(map(int, re.findall(r"\d+", hit[-1 if last else 0].get("bounds")))); sh("input", "tap", str((b[0] + b[2]) // 2), str((b[1] + b[3]) // 2)); time.sleep(2.5); return
        time.sleep(1)
    raise SystemExit(f"not found: {text} | " + "|".join(n.get("text") or n.get("content-desc") for n in nodes() if n.get("text") or n.get("content-desc"))[:700])
def shot(lang, i):
    p = OUT / PLAY[lang] / f"{DEVICE}-0{i}.png"; p.parent.mkdir(parents=True, exist_ok=True); p.write_bytes(adb("exec-out", "screencap", "-p"))
    jpg = p.with_suffix(".jpg"); subprocess.run(["magick", str(p), "-quality", "93", str(jpg)], check=True); p.unlink(); print(jpg, flush=True)

for lang in LANGS:
    n = cat.ORDER.index(lang); title = lambda slug: next(s["title"][n] for s in cat.MOVIES + cat.SHOWS if s["slug"] == slug); T = lambda k: string(k, lang)
    urllib.request.urlopen(f"http://127.0.0.1:8098/mock/lang/{lang}").read()
    sh("am", "force-stop", PKG); sh("cmd", "locale", "set-app-locales", PKG, "--user", "0", "--locales", PLAY[lang] if lang == "pt" else lang)
    sh("am", "start", "-W", "-n", f"{PKG}/meulab.cinelume.MainActivity"); time.sleep(7); shot(lang, 1)
    tap(title("orbit")); time.sleep(2); shot(lang, 2)
    tap(T("common_libraries")); tap(cat.W["shows"][n]); tap(title("atlas")); time.sleep(2); shot(lang, 3)
    tap(T("common_libraries")); tap(cat.W["movies"][n], last=True); time.sleep(2); shot(lang, 4)
    tap(T("common_music")); time.sleep(2); shot(lang, 5)
    tap(cat.ALBUMS[5][0][n]); tap(T("common_play")); time.sleep(2); tap(cat.TRACKS[5][0][n], last=True); time.sleep(3); shot(lang, 6)
