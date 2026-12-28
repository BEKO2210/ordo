# SPDX-License-Identifier: GPL-3.0-or-later
"""Check that the demo uses complete Ordo inputs and the app's sample commands."""

import re
import sys
import tempfile
import unittest
import xml.etree.ElementTree as ET
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from website import commands, generate_site as site, scenes


class SceneTest(unittest.TestCase):
    def test_incomplete_portrait_never_ships(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            files = [root / "edit" / f"face-{side}.jpg" for side in ("before", "after")]
            files += [root / "site" / f"face-{side}-{w}.webp"
                      for w in scenes.WIDTHS for side in ("before", "after")]
            for f in files:
                f.parent.mkdir(exist_ok=True)
                f.write_bytes(b"fixture")
            page = site.Page("home", "de", [])
            for f in files:
                f.write_bytes(b"")
                self.assertEqual("", scenes.portrait(page, root))
                f.unlink()
                self.assertEqual("", scenes.portrait(page, root))
                f.write_bytes(b"fixture")
            self.assertIn("data-portrait", scenes.portrait(page, root))

    def test_commands_in_both_languages_and_no_obsolete_ai_capture(self):
        repo = site.DOCS.parent
        for en, lang in enumerate(site.LANGS):
            res = "values" if en else "values-de"
            app = ET.parse(repo / "app/src/main/res" / res / "ai_strings.xml")
            supported = [item.text for item in app.findall(".//string-array[@name='ai_examples']/item")]
            supported.append((repo / "utils/readme-shots.sh").read_text())
            demo = commands.commands(en)
            for key in site.ROUTES:
                html = site.Page(key, lang, []).render()
                if key in ("home", "ai"):
                    self.assertIn(demo, html)
                self.assertNotRegex(html, r"(?:de|en)-ai-[0-9]+\.webp|/new/ai\.png")
                self.assertNotIn("-new-ai-command.webp", html)
            self.assertIn("0.94 MB" if en else "0,94 MB", demo)
            self.assertIn("Morning cafe.jpg" if en else "Ferienhaus.jpg", demo)
            self.assertEqual(demo.count('class="cmd-flight"'), 3)
            for _, ext, names, _, _, sentence in commands.examples(en):
                self.assertTrue(any(sentence in s for s in supported), sentence)
                self.assertIn(sentence, demo)
                for name in names:
                    self.assertIn(name + "." + ext, demo)
                self.assertIn(f'popovertarget="cmd-{ext}-list"', demo)
            self.assertEqual(3, demo.count("Undo" if en else "Rückgängig"))

    def test_each_storage_slab_represents_one_gb(self):
        for lang in site.LANGS:
            chart = scenes.storage(site.Page("home", lang, []))
            columns = chart.split('<div class="tower ')[1:]
            self.assertEqual(4, len(columns))
            for col in columns:
                gb = int(re.search(r"<b>(\d+) GB</b>", col)[1])
                self.assertEqual(gb, col.count('href="#slab"'))

    def test_masks_and_sliders_have_a_static_fallback(self):
        for lang in site.LANGS:
            page = site.Page("gallery", lang, []).body()
            for side in ("before", "after"):
                for w in scenes.WIDTHS:
                    self.assertIn(f"face-{side}-{w}.webp {w}w", page)
            self.assertEqual(page.count('media="(scripting: enabled)"'), 2)
            self.assertNotIn('type="range"', page)
            self.assertIn('translate(592 434) rotate(-4)', page)
            self.assertIn('rx="255" ry="413"', page)
            self.assertIn('class="hold"', page)
            self.assertIn('name="edit-tool"', page)


if __name__ == "__main__":
    unittest.main()
