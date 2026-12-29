# SPDX-License-Identifier: GPL-3.0-or-later
"""Check the inventory, the actual SVG geometry, and the optional recordings."""
import io
import json
import math
import re
import sys
import tempfile
import unittest
import xml.etree.ElementTree as ET
from contextlib import redirect_stderr, redirect_stdout
from pathlib import Path
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from website import generate_site as site, quality
from website.test_site import RenderedPage


class QualityTest(unittest.TestCase):
    def test_inventory_and_static_arcs(self):
        sizes = quality.counts()
        self.assertIn(len(sizes), range(6, 9))
        total = quality.test_numbers(quality.ROOT)[-1]
        self.assertEqual(total, sum(sizes))
        for lang in site.LANGS:
            for key in ("home", "tests"):
                page = site.Page(key, lang, [], test_counts=sizes)
                html = page.body()
                field = html.split('id="tests">')[1].split('</section>')[0]
                self.assertEqual(len(sizes), field.count('type="radio"'))
                digits = lambda s: int(re.sub(r"\D", "", s))
                self.assertEqual(total, digits(re.search('<strong>(.*?)</strong>', field)[1]))
                self.assertEqual(sizes, [digits(n) for n in re.findall('<b>(.*?)</b>', field)])
                svg = ET.fromstring(re.search(r'<svg .*?</svg>', field, re.S)[0])
                self.assertEqual(len(sizes), len(svg))
                for i, group in enumerate(svg):
                    # Infer dash counts from the drawn circular arcs alone,
                    # independently of the JS timing data or visible labels.
                    dots, hit = group
                    pitch = sum(map(float, dots.get("stroke-dasharray").split()))
                    self.assertGreater(pitch, float(svg.get("stroke-width")))
                    rows = []
                    for cmd in dots.get("d").split("M0-")[1:]:
                        r, arc = cmd.split("A")
                        _, _, _, large, _, x, y = map(float, arc.split())
                        angle = math.atan2(x, -y) % math.tau
                        self.assertEqual(angle > math.pi, bool(large))
                        rows.append(math.ceil(angle * int(r) / pitch))
                    self.assertEqual(sizes[i], sum(rows))
                    self.assertEqual(rows, list(map(int, group.get("data-rows").split())))
                    self.assertEqual("sector", hit.get("class"))
                    self.assertIn(f'aria-describedby="guard-{i}"', field)
                    self.assertIn(f'id="guard-{i}"', field)
                if key == "home":
                    self.assertIn('href="tests.html"', field)
                else:
                    self.assertEqual(5, html.split('<ol>')[1].split('</ol>')[0].count('class="art"'))
                    self.assertIn(site.GITHUB + "/issues", html)

    def test_duplicate_unassigned_and_wrong_total_fail(self):
        with patch.object(quality, "GROUPS", quality.GROUPS + quality.GROUPS[:1]):
            with self.assertRaisesRegex(ValueError, "Duplicate"):
                quality.counts()
        with patch.object(quality, "GROUPS", quality.GROUPS[1:]):
            with self.assertRaisesRegex(ValueError, "Unassigned"):
                quality.counts()

        original = quality.test_numbers

        def drift(*args, **kwargs):
            ro, w, files, count = original(*args, **kwargs)
            return ro, w, files, count + 1

        with patch.object(quality, "test_numbers", drift):
            with self.assertRaisesRegex(ValueError, "do not cover"):
                quality.counts()

    def test_stale_count_fails_check_on_all_four_pages(self):
        with tempfile.TemporaryDirectory() as tmp, redirect_stdout(io.StringIO()), redirect_stderr(io.StringIO()) as err:
            docs = Path(tmp)
            sizes = quality.counts()
            sizes[-1] += 1
            with patch.object(quality, "counts", return_value=sizes):
                site.write_site(docs=docs)
            self.assertEqual(1, site.write_site(check=True, docs=docs))
            for path in ("index.html", "en/index.html", "tests.html", "en/tests.html"):
                self.assertIn(path, err.getvalue())

    def test_all_six_assets_required_and_localised_cues(self):
        with tempfile.TemporaryDirectory() as tmp:
            docs = Path(tmp)
            media = docs / "media/tests"
            media.mkdir(parents=True)
            files = [media / (slug + ext) for slug in ("a15", "s21", "tab") for ext in (".webp", ".mp4")]
            for f in files:
                f.write_bytes(b"fixture")
            for f in files:
                f.unlink()
                self.assertFalse(quality.available_films(docs))
                f.touch()
                self.assertFalse(quality.available_films(docs))
                f.write_bytes(b"fixture")
            self.assertEqual(3, len(quality.available_films(docs)))
            manifest = docs / "test-films.json"
            line = dict(start=1.25, de="Öffnen & prüfen", en="Open & check")
            manifest.write_text(json.dumps({slug: [line] for slug in quality.DEVICES}))
            films = quality.available_films(docs, manifest)
            with patch.object(quality, "available_films", return_value=films), redirect_stdout(io.StringIO()):
                site.write_site(docs=docs)
            for lang, name in zip(site.LANGS, site.ROUTES["tests"]):
                page = RenderedPage(docs / name)
                self.assertEqual(3, len(page.clips))
                videos = [n for n in json.loads(page.structured[0])["@graph"] if n["@type"] == "VideoObject"]
                self.assertEqual(3, len(videos))
                self.assertEqual(3, page.text.count(line[lang]))
                for slug, clip, obj in zip(quality.DEVICES, page.clips, videos):
                    self.assertTrue({"controls", "muted", "playsinline"} <= clip.keys())
                    self.assertNotIn("autoplay", clip)
                    self.assertEqual("none", clip["preload"])
                    base = "media/tests/" + slug
                    self.assertEqual(site.BASE + base + ".mp4", obj["contentUrl"])
                    self.assertEqual(site.BASE + base + ".webp", obj["thumbnailUrl"])
                    self.assertEqual(line[lang], obj["description"])
                self.assertEqual(3, (docs / name).read_text().count('data-start="1.25"'))
            line["start"] = -1
            manifest.write_text(json.dumps({slug: [line] for slug in quality.DEVICES}))
            with self.assertRaisesRegex(ValueError, "Invalid"):
                quality.available_films(docs, manifest)
            files[0].unlink()
            for name, html in site.outputs(docs).items():
                if html:
                    self.assertNotIn("media/tests/", html, name)
