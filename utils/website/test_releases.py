# SPDX-License-Identifier: GPL-3.0-or-later
"""The build may be ahead of Play. Only the selected release may reach docs."""
import json
import re
import shutil
import sys
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from website import generate_site as site, releases
from website.test_site import RenderedPage


class ReleaseTest(unittest.TestCase):
    def test_build_has_both_entries_and_matches_fastlane(self):
        version = releases.app_version()
        for lang in site.LANGS:
            with self.subTest(lang=lang, version=version):
                _, notes, _ = releases.news(lang, version)
                self.assertEqual(releases.play_notes(lang, version), notes,
                                 f"Update releases-{lang}.html from the Play changelog")

    def assert_site_version(self, docs, version):
        llms = (docs / "llms.txt").read_text(encoding="utf-8")
        self.assertIn(f"## Ordo {version} on Google Play", llms)
        self.assertIn(f"## New in {version}", llms)
        self.assertNotIn("Coming with", llms)
        for note in releases.news("en", version)[1]:
            self.assertIn(f"- {note}\n", llms)
        for i, lang in enumerate(site.LANGS):
            home = docs / site.ROUTES["home"][i] / "index.html"
            news = docs / site.ROUTES["news"][i]
            page = RenderedPage(home)
            graph = json.loads(page.structured[0])["@graph"]
            app, = [v for v in graph if v["@type"] == "SoftwareApplication"]
            self.assertEqual(version, app["softwareVersion"])
            self.assertIn(version, page.descriptions[0])
            self.assertIn(("Version ", "version ")[i] + version, home.read_text(encoding="utf-8"))
            page = RenderedPage(news)
            self.assertIn(version, page.titles[0])
            self.assertIn(version, page.descriptions[0])
            html = news.read_text(encoding="utf-8")
            self.assertEqual(1, html.count('<li class="now">'))
            self.assertNotIn("<!-- date -->", html)
            versions = re.findall(r'<h3 class="num">([^<]+)</h3>', html)
            self.assertEqual(version, versions[0])
            start = versions.index("1.6.0")
            self.assertEqual(["1.6.0", "1.5.1", "1.5.0", "1.4.0", "1.3.10", "1.3.9"],
                             versions[start:start + 6])

    def test_checked_in_pages_follow_publication(self):
        self.assert_site_version(site.DOCS, releases.publication()["version"])

    def test_languages_and_launcher_icons_follow_the_public_version(self):
        for version, count in (("1.6.1", 12), ("1.7.0", 36)):
            with self.subTest(version=version):
                publication = {"version": version, "lastmod": "2026-12-31"}
                llms = site.llms([], version)
                self.assertIn(f"{count} interface options", llms)
                for phrase in ("Images, Text and PDF", "Pulse", "Inlay and Fold"):
                    self.assertEqual(count == 36, phrase in llms)
                for lang, number in (("de", "zwölf" if count == 12 else "36"),
                                     ("en", "twelve" if count == 12 else "36")):
                    home = site.Page("home", lang, [], publication=publication)
                    ai = site.Page("ai", lang, [], publication=publication)
                    self.assertIn(number, home.faq[-1][1])
                    self.assertIn(number if lang == "de" else str(count), ai.faq[0][1])

    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)
        for path in [releases.PUBLISHED, *(releases.archive(lang) for lang in site.LANGS)]:
            shutil.copyfile(path, self.root / path.name)

    def test_prepare_is_private_then_publish_changes_both_languages_together(self):
        with patch.multiple(releases, HERE=self.root, PUBLISHED=self.root / "published.json", ROOT=self.root), \
                patch.object(releases, "app_version", return_value="99.10.0"):
            for lang, locale in releases.LOCALES.items():
                path = self.root / "fastlane/metadata/android" / locale / "changelogs/default.txt"
                path.parent.mkdir(parents=True)
                path.write_text(f"Ordo 99.10.0:\n• {lang} <example> & notes\n", encoding="utf-8")
            with self.assertRaisesRegex(ValueError, "releases-de.html"):
                releases.news("de", "99.10.0")
            before = site.outputs(self.root)
            releases.prepare(["Kurz & knapp.", "Short & sweet."])
            self.assertEqual(before, site.outputs(self.root))
            releases.publish("99.10.0")
            site.write_site(docs=self.root)
            self.assert_site_version(self.root, "99.10.0")
            for lang, path in zip(site.LANGS, site.ROUTES["news"]):
                html = (self.root / path).read_text(encoding="utf-8")
                self.assertIn(f"{lang} &lt;example&gt; &amp; notes", html)
                self.assertNotIn("<example>", html)

    def test_missing_translation_cannot_change_public_version(self):
        with patch.multiple(releases, HERE=self.root, PUBLISHED=self.root / "published.json"):
            before = releases.publication()
            version = releases.app_version()
            releases.PUBLISHED.write_text(json.dumps({**before, "version": "1.5.1"}), encoding="utf-8")
            de = releases.archive("de").read_bytes()
            en = releases.archive("en")
            en.write_text(en.read_text(encoding="utf-8").replace(f'>{version}</h3>', '>missing</h3>'), encoding="utf-8")
            with self.assertRaisesRegex(ValueError, "releases-en.html"):
                releases.publish(version)
            self.assertEqual("1.5.1", releases.publication()["version"])
            self.assertEqual(de, releases.archive("de").read_bytes())


if __name__ == "__main__":
    unittest.main()
