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

    def test_command_photos_start_in_list_order_and_land_inside_the_folder(self):
        for en, order in enumerate(("dinner town lake cafe cabin woods market pier trail",
                                    "cabin dinner market harbour cafe lake town pier trail")):
            _, ext, names, *_ = commands.examples(en)[0]
            html = commands.transfer(en, ext, names)
            images = re.findall(r'<img src="([^"]+)" alt="" loading="lazy"', html)
            base = "../" if en else ""
            self.assertEqual(images, [f"{base}media/site/command/{name}.webp" for name in order.split()])
            root = site.DOCS / ("en" if en else "")
            self.assertTrue(all((root / path).stat().st_size for path in images))
            curves = re.findall(r"--curve:path\('M(\d+) (\d+) C.*? (\d+) (\d+)'\)", html)
            self.assertEqual(len(names), len(curves))
            self.assertEqual(len(names), len({(x, y) for x, y, _, _ in curves}))
            self.assertEqual(len(names), len({(dock, depth) for _, _, dock, depth in curves}))
            for x, y, dock, depth in curves:
                self.assertGreater(int(y), 72)
                self.assertTrue(26 < int(dock) < 106)
                self.assertTrue(31 < int(depth) < 72)

    def test_command_copy_keeps_the_three_originals(self):
        for _, ext, names, *_ in commands.examples(False):
            html = commands.transfer(False, ext, names)
            originals, moving = html.split('<g class="cmd-files">')
            self.assertEqual(3 if ext == "pdf" else 0, originals.count('<g transform='))
            self.assertEqual(len(names), moving.count('<g transform='))

    def test_each_storage_slab_represents_one_gb(self):
        for lang in site.LANGS:
            chart = scenes.storage(site.Page("home", lang, []))
            columns = chart.split('<label class="tower ')[1:]
            self.assertEqual(4, len(columns))
            for col in columns:
                gb = int(re.search(r"<b>(\d+) GB</b>", col)[1])
                self.assertEqual(gb, col.count('href="#slab"'))

    def test_storage_builds_from_the_base_one_layer_at_a_time(self):
        chart = scenes.storage(site.Page("home", "de", []))
        slabs = re.findall(r'<use href="#slab" y="(-?\d+)".*?--fall:(-?\d+)px;--step:(\d+)%', chart)
        self.assertEqual(len(slabs), chart.count('href="#slab"'))
        self.assertEqual(len(slabs), len({step for _, _, step in slabs}))
        order = sorted((int(step), int(y), int(fall)) for y, fall, step in slabs)
        self.assertTrue(all(fall < 0 for _, _, fall in order))
        for (_, y, fall), (_, next_y, next_fall) in zip(order, order[1:]):
            self.assertLessEqual(next_y, y)
            self.assertLessEqual(fall, next_fall)

    def test_stack_controls_point_to_their_three_largest_files(self):
        for lang in site.LANGS:
            page = scenes.storage(site.Page("media", lang, []))
            self.assertEqual(1, page.count(' checked'))
            for kind in ("video", "gallery", "music", "text"):
                self.assertIn(f'id="stack-{kind}" aria-describedby="top-{kind}"', page)
                self.assertIn(f'for="stack-{kind}"', page)
                files = page.split(f'<ol id="top-{kind}"')[1].split('</ol>')[0]
                sizes = re.findall(r'<span>([\d.,]+) (MB|GB)</span>', files)
                self.assertEqual(3, len(sizes))
                mb = [float(n.replace(",", ".")) * (1000 if unit == "GB" else 1) for n, unit in sizes]
                self.assertEqual(mb, sorted(mb, reverse=True))
            self.assertIn("3,2 GB" if lang == "de" else "3.2 GB", page)

    def test_locked_vault_has_one_substitute_per_character(self):
        for lang in site.LANGS:
            scene = scenes.vault(site.Page("vault", lang, []))
            self.assertIn('disabled aria-expanded="false" aria-controls="documents"', scene)
            self.assertIn('id="documents" aria-hidden="true"', scene)
            rows = re.findall(r'--chars:(\d+)"><b>([^<]+)</b><s aria-hidden="true">([^<]+)</s>', scene)
            self.assertEqual(3, len(rows))
            for steps, name, masked in rows:
                self.assertEqual(int(steps), len(name))
                self.assertEqual(len(name), len(masked))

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
            self.assertIn('Gedrückt halten für das Original' if lang == 'de' else 'Hold to see the original', page)
            frame = page.split('<div class="frame"', 1)[1].split('</div>', 1)[0]
            self.assertEqual(frame.count('<picture>'), 2)
            self.assertNotRegex(frame, r'<(button|input|path|line|text)\b|divider')
            self.assertIn('class="compare-hint"', page)
            self.assertLess(page.index('</svg>\n</div>\n<div class="meter">'), page.index('class="ruler"'))
            self.assertIn('name="edit-tool"', page)


if __name__ == "__main__":
    unittest.main()
