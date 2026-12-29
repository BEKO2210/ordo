# SPDX-License-Identifier: GPL-3.0-or-later
"""Check the published chapter links, editorial examples and their app sources."""

import re
import sys
import unittest
from pathlib import Path
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from website import examples, generate_site as site, illustrations
from website.test_site import RenderedPage


def webp_size(path):
    """Read the canvas dimensions of simple, lossless and extended WebP exports."""
    with path.open("rb") as f:
        header = f.read(30)
    if header[:4] == b"RIFF" and header[8:12] == b"WEBP":
        kind = header[12:16]
        if kind == b"VP8 ":
            return tuple(int.from_bytes(header[i:i+2], "little") & 0x3fff for i in (26, 28))
        if kind == b"VP8L":
            packed = int.from_bytes(header[21:25], "little")
            return (packed & 0x3fff) + 1, ((packed >> 14) & 0x3fff) + 1
        if kind == b"VP8X":
            return tuple(1 + int.from_bytes(header[i:i+3], "little") for i in (24, 27))
    raise ValueError(f"Unknown WebP header in {path}")


class WebsiteExamplesTest(unittest.TestCase):
    def test_published_webp_dimensions_and_srcset_widths(self):
        for routes in site.ROUTES.values():
            for route in routes:
                page = site.DOCS / route
                if page.is_dir():
                    page = page / "index.html"
                if route in site.ROUTES["proof"] and not page.exists():
                    continue
                for image in RenderedPage(page).images:
                    src = page.parent / image["src"]
                    if src.suffix != ".webp":
                        continue
                    expected = int(image["width"]), int(image["height"])
                    self.assertEqual(expected, webp_size(src), src)
                    for candidate in image.get("srcset", "").split(","):
                        if candidate.strip():
                            path, width = candidate.split()
                            actual = webp_size(page.parent / path)[0]
                            self.assertEqual(f"{actual}w", width, path)

    def test_home_features_precede_scenes_and_guides_follow_them(self):
        self.assertCountEqual(site.ARTICLES, site.FEATURES + site.READING)
        for lang in site.LANGS:
            p = site.Page("home", lang, [])
            html = p.body()
            features, guides = re.findall(r'<nav class="wrap directory .*?</nav>', html, re.S)
            self.assertLess(html.index('class="hero"'), html.index(features))
            self.assertLess(html.index(features), html.index("space storage"))
            self.assertLess(html.index("space safe"), html.index(guides))
            self.assertLess(html.index(guides), html.index(p.questions()))
            for directory, keys in ((features, site.FEATURES), (guides, site.READING)):
                links = re.findall(r'<a href="([^"]+)">(.*?)</a>', directory, flags=re.S)
                self.assertEqual([p.href(k) for k in keys], [url for url, _ in links])
                for url, label in links:
                    self.assertRegex(label, r'<img |<svg class="art"', url)
                    self.assertRegex(re.sub("<[^>]+>", "", label), r"\w{3}", url)

    def test_every_chapter_has_a_visual_and_an_illustrated_next_step(self):
        for key, article in site.ARTICLES.items():
            dest = illustrations.NEXT[key][0]
            self.assertIn(dest, site.ARTICLES)
            self.assertNotEqual(key, dest)
            for lang in site.LANGS:
                p = site.Page(key, lang, [])
                html = p.article()
                onward = illustrations.read_next(p)
                self.assertIn(f'href="{p.href(dest)}"', onward)
                self.assertIn("<img ", onward)
                self.assertLess(html.index(onward), html.index(p.questions()))
                chapters = html.split('<article class="prose">')[1].split('</article>')[0]
                sections = re.findall(r'<section .*?</section>', chapters, flags=re.S)
                self.assertEqual(len(article[lang]["sections"]), len(sections))
                for i, section in enumerate(sections):
                    self.assertRegex(section, r"<(svg|img|table|figure)\b", (key, lang, i))

    def test_gallery_uses_a_different_photo_for_the_editor_example(self):
        for lang in site.LANGS:
            page = site.Page("gallery", lang, [])
            html = page.article()
            self.assertEqual(html.count("data-portrait"), 1)
            article = html.split('<article class="prose">')[1].split('</article>')[0]
            self.assertNotIn("media/site/face-", article)
            self.assertIn(page.shot("editor-local", "inset inset-editor-local"), article)

    def test_real_equalizer_presets_and_drawing(self):
        settings = site.DOCS.parent / "app/src/main/java/me/zhanghai/android/files/player/AudioSettings.kt"
        source = settings.read_text(encoding="utf-8")
        curves = examples.equalizer(site.Page("music", "de", []))
        self.assertEqual(30, curves.count("<circle "))
        for name, gains in examples.PRESETS.items():
            self.assertIn(f'{name}(gains({", ".join(map(str, gains))}))', source)
            self.assertEqual(10, len(gains))
            points = " ".join(f"{24 + i*56},{105 - db*10}" for i, db in enumerate(gains))
            self.assertIn(f'points="{points}"', curves)

    def test_examples_are_present_without_script(self):
        for lang in site.LANGS:
            for key, name in (("ai", "command"), ("private", "location"), ("music", "preset")):
                html = site.Page(key, lang, []).article()
                self.assertEqual(3, html.count(f'type="radio" name="{name}"'))
                self.assertIn(f'name="{name}" value="0" checked', html)
                self.assertIn("<legend>", html)
            compare = site.portrait(site.Page("gallery", lang, []))
            self.assertEqual(2, compare.count("<img "))
            self.assertIn('class="frame" data-label=', compare)
            self.assertIn('class="ruler" role="slider"', compare)
            self.assertIn('aria-valuemin="0" aria-valuemax="1.6"', compare)
            self.assertIn('tabindex="0"', compare)
            self.assertNotRegex(compare, r'class="(divider|split|hold)"')
            self.assertIn('data-label=', compare)
            self.assertIn(compare, site.Page("gallery", lang, []).article())
            home = site.Page("home", lang, [])
            self.assertIn(site.portrait(home), home.body())
            self.assertEqual(compare.split('<div class="recipe">')[0],
                             site.portrait(home).split('<div class="recipe">')[0])

    def test_news_and_metadata_agree_with_the_build(self):
        build = (site.DOCS.parent / "app/build.gradle").read_text(encoding="utf-8")
        self.assertIn(f"versionName '{site.VERSION}'", build)
        for released in ("1.3.10", site.VERSION):
            with patch.object(site, "RELEASED", released):
                for lang in site.LANGS:
                    html = site.Page("news", lang, []).body()
                    versions = re.findall(r'<h3 class="num">([^<]+)</h3>', html)
                    self.assertEqual(released, versions[0])
                    self.assertEqual(1, html.count('<li class="now">'))
                    if released == site.VERSION:
                        self.assertLess(versions.index("1.4.0"), versions.index("1.3.10"))
                    else:
                        self.assertNotIn("1.4.0", versions)
                    self.assertLess(versions.index("1.3.10"), versions.index("1.3.9"))
                    gallery = site.Page("gallery", lang, []).article()
                    self.assertIn("einmal für die ganze Auswahl" if lang == "de" else "once for the whole selection", gallery)


if __name__ == "__main__":
    unittest.main()
