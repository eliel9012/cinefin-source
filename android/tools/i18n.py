#!/usr/bin/env python3
"""Adds app strings in all six languages, reusing the Apple app's translations.

  i18n.py find "watch"                  list catalogue entries that contain the text
  i18n.py add home next_up "Next Up"    copy one entry into strings_home.xml, six languages
  i18n.py add home key --en ".." --pt ".." --es ".." --fr ".." --de ".." --it ".."
  i18n.py plural home key --en "one|other" --pt ".." --es ".." --fr ".." --de ".." --it ".."
  i18n.py check                         every key exists in every language, same placeholders

Resource name becomes <area>_<key>. Each area owns its own file, so areas never collide.
"""
import argparse, json, pathlib, re, sys
import xml.etree.ElementTree as ET
from xml.sax.saxutils import escape

ROOT = pathlib.Path(__file__).resolve().parents[2]
RES = ROOT / "android/app/src/main/res"
CAT = ROOT / "Labstream/Shared/Resources/Localizable.xcstrings"
LANGS = {"en": "values", "pt": "values-pt", "es": "values-es", "fr": "values-fr", "de": "values-de", "it": "values-it"}
APPLE = {"pt": "pt-BR"}

def android(text):
    n = [0]
    def ph(m):
        if m.group(0) == "%%": return "%%"
        n[0] += 1
        return f"%{m.group(1) or n[0]}${'s' if m.group(2) == '@' else 'd'}"
    return re.sub(r"%(?:(\d+)\$)?(@|lld|ld|d)|%%", ph, text)

def esc(t):
    return escape(t.replace("\\", "\\\\").replace("'", "\\'").replace('"', '\\"').replace("\n", "\\n"))

def unesc(t):
    return (t or "").replace("\\n", "\n").replace("\\'", "'").replace('\\"', '"').replace("\\\\", "\\")

def load(path):
    out = {}
    if path.exists():
        for e in ET.parse(path).getroot():
            out[e.get("name")] = unesc(e.text) if e.tag == "string" else {i.get("quantity"): unesc(i.text) for i in e}
    return out

def save(path, items):
    path.parent.mkdir(parents=True, exist_ok=True)
    rows = ['<?xml version="1.0" encoding="utf-8"?>', "<resources>"]
    for k in sorted(items):
        v = items[k]
        if isinstance(v, dict):
            rows += [f'    <plurals name="{k}">'] + [f'        <item quantity="{q}">{esc(t)}</item>' for q, t in v.items()] + ["    </plurals>"]
        else:
            rows.append(f'    <string name="{k}">{esc(v)}</string>')
    path.write_text("\n".join(rows + ["</resources>", ""]), encoding="utf-8")

def put(area, key, values):
    for lang, folder in LANGS.items():
        p = RES / folder / f"strings_{area}.xml"
        items = load(p); items[f"{area}_{key}"] = values[lang]; save(p, items)
    print(f"R.{'plurals' if isinstance(values['en'], dict) else 'string'}.{area}_{key}: {values['en']} | {values['pt']}")

def main():
    ap = argparse.ArgumentParser(); sub = ap.add_subparsers(dest="cmd", required=True)
    sub.add_parser("find").add_argument("text")
    for c in ("add", "plural"):
        p = sub.add_parser(c); p.add_argument("area"); p.add_argument("key")
        if c == "add": p.add_argument("source", nargs="?")
        for l in LANGS: p.add_argument(f"--{l}")
    sub.add_parser("check"); a = ap.parse_args()
    if a.cmd == "check": return check()
    cat = json.loads(CAT.read_text())["strings"]
    if a.cmd == "find":
        for k, e in cat.items():
            pt = e.get("localizations", {}).get("pt-BR", {}).get("stringUnit", {}).get("value", "")
            if a.text.lower() in (k + " " + pt).lower(): print(f"{k!r} -> {pt!r}")
        return
    given = {l: getattr(a, l) for l in LANGS}
    if a.cmd == "plural":
        if not all(given.values()): sys.exit("plural needs all six languages")
        return put(a.area, a.key, {l: dict(zip(("one", "other"), android2(v))) for l, v in given.items()})
    if a.source:
        if a.source not in cat: sys.exit(f"not in the catalogue: {a.source!r}; give all six languages instead")
        loc = cat[a.source].get("localizations", {})
        for l in LANGS:
            unit = loc.get(APPLE.get(l, l), {}).get("stringUnit", {}).get("value")
            given[l] = given[l] or unit or (a.source if l == "en" else None)
    missing = [l for l in LANGS if not given[l]]
    if missing: sys.exit(f"missing languages: {missing}")
    put(a.area, a.key, {l: android(v) for l, v in given.items()})

def android2(v):
    parts = v.split("|")
    if len(parts) != 2: sys.exit("plural values look like 'one|other'")
    return [android(p) for p in parts]

def check():
    bad = 0; tables = {}
    for l, folder in LANGS.items():
        t = {}
        for p in sorted((RES / folder).glob("strings*.xml")): t.update(load(p))
        tables[l] = t
    fixed = {"app_name"}
    ph = lambda v: sorted(re.findall(r"%\d+\$[sd]", v if isinstance(v, str) else v.get("other", "")))
    for l, t in tables.items():
        for k in (tables["en"].keys() ^ t.keys()) - fixed: print(f"{l}: key only on one side: {k}"); bad += 1
        for k in tables["en"].keys() & t.keys():
            if ph(tables["en"][k]) != ph(t[k]): print(f"{l}: placeholders differ: {k}"); bad += 1
    print(f"{len(tables['en'])} keys, {bad} problems"); sys.exit(1 if bad else 0)

main()
