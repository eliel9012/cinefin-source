import json
import tempfile
import unittest
from pathlib import Path

from _script_loader import load_script

REPO = Path(__file__).resolve().parents[2]
CHECK = load_script("check_localization", REPO / "scripts/check-localization.py")


class LocalizationCheckTests(unittest.TestCase):
    def check(self, swift, strings):
        root = Path(tempfile.mkdtemp())
        (root / "Labstream").mkdir()
        (root / "Labstream/View.swift").write_text(swift)
        catalog = root / "catalog.json"
        catalog.write_text(json.dumps({"strings": strings}))
        return CHECK.problems(catalog_path=catalog, root=root)

    @staticmethod
    def entry(*languages):
        return {"localizations": {language: {"stringUnit": {"state": "translated", "value": "x"}}
                                  for language in languages}}

    def test_repository_text_is_fully_translated(self):
        self.assertEqual(CHECK.problems(), [])

    def test_reports_text_missing_from_the_catalog(self):
        found = self.check('Text("Sign in")\nText(verbatim: "Cinelume")', {})
        self.assertEqual(found, ["missing key 'Sign in' (Labstream/View.swift)"])

    def test_reports_a_missing_language(self):
        found = self.check('Text("Sign in")', {"Sign in": self.entry("de", "es", "fr", "it")})
        self.assertEqual(found, ["missing pt-BR for 'Sign in'"])

    def test_matches_interpolated_text(self):
        found = self.check('String(localized: "Skip \\(count) seconds")',
                           {"Skip %lld seconds": self.entry(*CHECK.LANGUAGES)})
        self.assertEqual(found, [])


if __name__ == "__main__":
    unittest.main()
