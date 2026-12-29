# SPDX-License-Identifier: GPL-3.0-or-later
"""Verify the TV and sound illustrations as delivered before JavaScript runs."""

import re
import sys
import unittest
import xml.etree.ElementTree as ET
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from website import examples, generate_site as site, illustrations


class MediaTest(unittest.TestCase):
    def test_phone_and_tv_share_the_same_original_planes(self):
        for lang in site.LANGS:
            page = site.Page("video", lang, [])
            scene = illustrations.television(page)
            planes = illustrations.film(page)
            self.assertEqual(2, scene.count(planes))
            self.assertIn('class="still"', scene)
            self.assertIn('class="interactive"', scene)
            base = site.DOCS / ("en" if lang == "en" else "")
            images = re.findall(r'<img [^>]*src="([^"]+)"[^>]*width="(\d+)" height="(\d+)"', scene)
            self.assertEqual(7, len(images))
            for path, width, height in images:
                root = ET.parse(base / path).getroot()
                self.assertEqual(f"0 0 {width} {height}", root.get("viewBox"))
                self.assertIsNone(root.find(".//{*}image"))

    def test_static_waves_fit_and_treble_adds_more_detail_than_bass(self):
        paths, variation = [], {}
        for name, gains in examples.PRESETS.items():
            path = examples.wave(gains)
            paths.append(path)
            samples = list(map(int, path[1:].split()))
            self.assertEqual(list(range(0, 553, 3)), samples[::2])
            heights = samples[1::2]
            self.assertTrue(all(0 < y < 100 for y in heights))
            self.assertEqual(heights[0], heights[-1])
            variation[name] = sum(abs(a - b) for a, b in zip(heights, heights[1:]))
        self.assertGreater(variation["TREBLE"], variation["BASS"])
        for lang in site.LANGS:
            scene = examples.equalizer(site.Page("music", lang, []))
            self.assertEqual(paths, re.findall(r'<path d="(M0 [^"]+)"/>', scene))


if __name__ == "__main__":
    unittest.main()
