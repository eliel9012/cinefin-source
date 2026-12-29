#!/usr/bin/env python3
"""Fail when text shown by the app has no translation in the string catalog.

Two sources are compared with Localizable.xcstrings:
  * the Swift sources (always), for literals passed to localizing APIs;
  * the compiler's .stringsdata files (with --derived-data), which is exhaustive
    for the app targets.
PMSKit resolves its text through the app bundle, so its keys belong here too.
"""
import argparse
import json
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
CATALOG = ROOT / "Labstream/Shared/Resources/Localizable.xcstrings"
LANGUAGES = ("de", "es", "fr", "it", "pt-BR")
# Test-only surfaces that never ship in a Release build.
DEBUG_FILES = re.compile(r"Fixture|/Debug/|Probe|Preview")
PLACEHOLDER = re.compile(r"%(?:\d+\$)?(?:\.\d+)?(?:lld|llu|ld|lf|@|d|f|arg)")
STRING = r'"((?:[^"\\\n]|\\.)*)"'
LOCALIZING = re.compile(
    r"(?:String\(localized:\s*|(?<![A-Za-z])(?:Text|Label|Button|Toggle|Section|Picker|Menu|Link|"
    r"TextField|SecureField|LabeledContent|ProgressView|ContentUnavailableView|LocalizedStringKey)\(\s*|"
    r"\.(?:navigationTitle|help|accessibilityLabel|accessibilityValue|accessibilityHint|alert|"
    r"confirmationDialog)\(\s*)" + STRING)


def normalized(key):
    return PLACEHOLDER.sub("\N{REPLACEMENT CHARACTER}", key)


def swift_key(literal):
    """Turn a Swift literal into a catalog-comparable key."""
    out, i = [], 0
    while i < len(literal):
        if literal.startswith("\\(", i):
            depth, i = 1, i + 2
            while i < len(literal) and depth:
                depth += {"(": 1, ")": -1}.get(literal[i], 0)
                i += 1
            out.append("\N{REPLACEMENT CHARACTER}")
        elif literal.startswith("\\u{", i):
            end = literal.index("}", i)
            out.append(chr(int(literal[i + 3:end], 16)))
            i = end + 1
        elif literal[i] == "\\":
            out.append({"n": "\n", "t": "\t"}.get(literal[i + 1], literal[i + 1]))
            i += 2
        else:
            out.append(literal[i])
            i += 1
    return "".join(out).replace("%%", "%")


def source_keys(root=ROOT):
    for base in ("Labstream", "PMSKit/Sources"):
        for path in sorted((root / base).rglob("*.swift")):
            relative = path.relative_to(root).as_posix()
            if DEBUG_FILES.search(relative):
                continue
            text = "\n".join("" if line.lstrip().startswith("//") else line
                             for line in path.read_text().splitlines())
            # A quote inside an interpolation ends the simple match early; the compiler
            # pass covers those literals.
            for match in LOCALIZING.finditer(text):
                if match[1].count("(") != match[1].count(")") and "\\(" in match[1]:
                    continue
                yield swift_key(match[1]), relative


def compiler_keys(derived_data):
    for path in sorted(Path(derived_data).glob("Build/Intermediates.noindex/**/*.stringsdata")):
        data = json.loads(path.read_text())
        source = data.get("source", path.name)
        if DEBUG_FILES.search(source):
            continue
        for entry in data.get("tables", {}).get("Localizable", []):
            yield entry["key"], Path(source).name


def problems(derived_data=(), catalog_path=CATALOG, root=ROOT):
    catalog = json.loads(Path(catalog_path).read_text())["strings"]
    known = {normalized(key).replace("%%", "%") for key in catalog}
    found = set()
    sources = list(source_keys(root))
    for directory in derived_data:
        keys = list(compiler_keys(directory))
        if not keys:
            found.add(f"no compiler string data in {directory}")
        sources += keys
    for key, where in sources:
        comparable = normalized(key).replace("%%", "%")
        if re.search(r"[^\W\d_]", comparable.replace("\N{REPLACEMENT CHARACTER}", "")) \
                and comparable not in known:
            found.add(f"missing key {key!r} ({where})")
    for key, entry in catalog.items():
        if entry.get("shouldTranslate") is False or not re.search(r"[^\W\d_]", PLACEHOLDER.sub("", key)):
            continue
        for language in LANGUAGES:
            local = entry.get("localizations", {}).get(language, {})
            values = re.findall(r'"value": "', json.dumps(local))
            if not values or '"value": ""' in json.dumps(local):
                found.add(f"missing {language} for {key!r}")
    return sorted(found)


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--derived-data", action="append", default=[], metavar="DIR")
    found = problems(parser.parse_args(argv).derived_data)
    print("\n".join(found) if found else "localization ok")
    return 1 if found else 0


if __name__ == "__main__":
    sys.exit(main())
