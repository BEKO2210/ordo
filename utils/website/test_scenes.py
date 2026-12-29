# SPDX-License-Identifier: GPL-3.0-or-later
"""Check that the demo uses complete Ordo inputs and the app's sample commands."""

import re
import sys
import tempfile
import unittest
import xml.etree.ElementTree as ET
from pathlib import Path
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from website import commands, generate_site as site, scenes
from website.test_examples import webp_size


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
            for path in images:
                larger = path.replace(".webp", "-144.webp")
                self.assertIn(f'srcset="{path} 96w, {larger} 144w"', html)
                self.assertEqual((96, 72), webp_size(root / path))
                self.assertEqual((144, 108), webp_size(root / larger))
            curves = re.findall(r"--x:(\d+);--y:(\d+);--apex:(\d+);--dock:(\d+);--depth:(\d+)", html)
            self.assertEqual(len(names), len(curves))
            self.assertEqual(len(names), len({(x, y) for x, y, *_ in curves}))
            self.assertEqual(len(names), len({(dock, depth) for *_, dock, depth in curves}))
            lip = re.search(r'class="cmd-lip" viewBox="0 0 276 159"><use x="(\d+)" y="(\d+)"', html)
            left, top = map(int, lip.groups())
            for coords in curves:
                x, y, apex, dock, depth = map(int, coords)
                self.assertLess(x + 20, left)
                self.assertLess(apex, min(y, top))
                self.assertGreaterEqual(dock - x, 80)
                self.assertTrue(left + 26 < dock < left + 106)
                self.assertTrue(top + 31 < depth < top + 72)

    def test_command_copy_keeps_the_three_originals(self):
        for _, ext, names, *_ in commands.examples(False):
            html = commands.transfer(False, ext, names)
            originals, moving = html.split('<div class="cmd-files">')
            self.assertEqual(3 if ext == "pdf" else 0, originals.count('<span style="--x:'))
            self.assertEqual(len(names), moving.count('<span style="--x:'))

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
        slabs = re.findall(r'<svg viewBox="0 150 120 70" aria-hidden="true" '
                           r'style="margin-top:([\d.]+)%;--fall:(-[\d.]+)%;--step:(\d+)%"><use href="#slab"/></svg>', chart)
        self.assertEqual(len(slabs), chart.count('href="#slab"'))
        self.assertEqual(len(slabs), len({step for _, _, step in slabs}))
        order = sorted((int(step), float(y), float(fall)) for y, fall, step in slabs)
        self.assertEqual([125 - 17.5*i for i in range(8)], sorted({y for _, y, _ in order}, reverse=True))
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

    def test_portrait_has_three_steps_one_hint_and_the_actual_edit_values(self):
        for release in ("1.3.10", "1.4.0"):
            for i, lang in enumerate(site.LANGS):
                with patch.object(site, "RELEASED", release):
                    page = scenes.portrait(site.Page("gallery", lang, []))
                    self.assertEqual(page, scenes.portrait(site.Page("home", lang, [])))
                steps, details = page.split("<details>")
                self.assertEqual(steps.count("<li>"), 3)
                self.assertEqual(steps.count('class="compare-hint"'), 1)
                self.assertNotIn('class="cue"', page)
                self.assertIn(("Hals, Hemd und Haare", "neck, shirt and hair")[i], steps)
                self.assertIn(("+1,6", "+1.6")[i], steps.split("<ol>")[1])
                for n in ("+0.75", "+0.95", "+0.55"):
                    self.assertIn(n if i else n.replace(".", ","), details)
                preview = release == "1.3.10"
                self.assertEqual(preview, ("Radialer Verlauf", "Radial gradient")[i] in steps)
                self.assertIn(("Nur ein Teil", "Only a part")[i], details if preview else steps)
                self.assertEqual(preview, ("Mit 1.4.0", "Coming with 1.4.0")[i] in details)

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
