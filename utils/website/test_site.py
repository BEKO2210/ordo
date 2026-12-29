#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Exercise the actual generator in a private docs tree, without publishing any media."""

import io
import json
import re
import sys
import tempfile
import unittest
from contextlib import redirect_stderr, redirect_stdout
from pathlib import Path
from unittest.mock import patch
from urllib.parse import urljoin

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from website import check, generate_site as site, legal


class RenderedPage(check.Page):
    def __init__(self, path):
        self.clips = []
        self.related = {}
        self.article = None
        self.text = []
        self.images = []
        super().__init__(path)

    def handle_starttag(self, tag, attrs):
        super().handle_starttag(tag, attrs)
        a = dict(attrs)
        if tag == "video":
            self.clips.append(a)
        if tag == "img":
            self.images.append(a)
        if tag == "article":
            self.article = a.get("id", "")
        if tag == "a" and self.article:
            self.related.setdefault(self.article, set()).add(a["href"])

    def handle_endtag(self, tag):
        super().handle_endtag(tag)
        if tag == "article":
            self.article = None

    def handle_data(self, data):
        super().handle_data(data)
        if self.article is not None:
            self.text.append(data)


class SiteTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.docs = Path(tmp.name)
        self.media = self.docs / "media" / "proof"
        self.media.mkdir(parents=True)
        self.entries = json.loads((site.HERE / "proof.json").read_text(encoding="utf-8"))
        enabled = patch.object(site, "SHOW_PROOF_VIDEOS", True)
        enabled.start()
        self.addCleanup(enabled.stop)

    def generate(self, expected=0, **options):
        with redirect_stdout(io.StringIO()), redirect_stderr(io.StringIO()) as errors:
            status = site.write_site(docs=self.docs, **options)
        self.assertEqual(expected, status, errors.getvalue())
        return errors.getvalue()

    def install(self, entry):
        for ext in (".mp4", ".webp"):
            (self.media / (entry["slug"] + ext)).write_bytes(b"fixture")

    def assert_publication(self, videos):
        """Check both languages, including the English legal pages at the site root."""
        self.generate()
        self.generate(check=True)
        pages = {}
        llms = (self.docs / "llms.txt").read_text(encoding="utf-8").splitlines()
        for key, paths in site.ROUTES.items():
            for i, route in enumerate(paths):
                url = check.BASE + route
                path = self.docs / (route + "index.html" if not route or route.endswith("/") else route)
                published = key != "proof" or bool(videos)
                self.assertEqual(published, path.is_file(), route)
                self.assertEqual(published, any(line.endswith(" " + url) for line in llms), route)
                if not published:
                    continue
                pages[url] = page = RenderedPage(path)
                self.assertFalse(page.errors, (route, page.errors))
                self.assertEqual(site.LANGS[i], page.lang, route)
                self.assertEqual([url], page.canonicals)
                self.assertEqual(check.BASE + paths[1 - i], dict(page.alternates)[site.LANGS[1 - i]])
                html = path.read_text(encoding="utf-8")
                footer = html.split("<footer>", 1)[1]
                label = ("Über mich", "About me")[i]
                href, = re.findall(r'<a href="([^"]+)"[^>]*>' + label + '</a>', footer)
                self.assertEqual(check.BASE + ("ueber.html", "en/about.html")[i], urljoin(url, href))
                self.assertEqual(int(key == "about"), html.count("https://github.com/sponsors/BEKO2210"))
                proof = check.BASE + site.ROUTES["proof"][i]
                self.assertEqual(bool(videos), proof in {urljoin(url, link) for link in page.links}, route)
                expected = [v for v in videos if key in ("proof", v["area"])]
                self.assert_videos(page, url, expected)
        errors = []
        check.check_metadata(pages, errors)
        check.check_sitemap(self.docs / "sitemap.xml", pages, errors)
        self.assertEqual([], errors)

    def assert_videos(self, page, url, expected):
        objects = [node for data in page.structured for node in json.loads(data)["@graph"]
                   if node["@type"] == "VideoObject"]
        self.assertEqual(len(expected), len(page.clips), url)
        self.assertEqual(len(expected), len(objects), url)
        for entry, clip, obj in zip(expected, page.clips, objects):
            base = check.BASE + "media/proof/" + entry["slug"]
            self.assertEqual(base + ".mp4", urljoin(url, clip["src"]))
            self.assertEqual(base + ".webp", urljoin(url, clip["poster"]))
            self.assertIn("controls", clip)
            self.assertNotIn("autoplay", clip)
            self.assertEqual("none", clip["preload"])
            self.assertEqual(base + ".mp4", obj["contentUrl"])
            self.assertEqual(base + ".webp", obj["thumbnailUrl"])
            self.assertEqual(entry[page.lang], [obj["name"], obj["description"]])
            i = site.LANGS.index(page.lang)
            if url == check.BASE + site.ROUTES["proof"][i]:
                links = page.related[entry["slug"]]
                self.assertIn(check.BASE + site.ROUTES[entry["area"]][i],
                              {urljoin(url, href) for href in links})

    @patch.object(site, "RELEASED", "1.4.0")
    def test_all_clips_then_disable(self):
        for entry in self.entries:
            self.install(entry)
        self.assert_publication(self.entries)
        with patch.object(site, "SHOW_PROOF_VIDEOS", False):
            stale = self.generate(expected=1, check=True)
            for route in site.ROUTES["proof"]:
                self.assertIn(route, stale)
                self.assertTrue((self.docs / route).is_file())
            self.assert_publication([])
        self.assertEqual(self.entries, site.available_videos(self.docs))

    @patch.object(site, "RELEASED", "1.3.10")
    def test_clips_before_launch_label_the_feature_or_the_design(self):
        expected = []
        for entry in self.entries:
            self.install(entry)
            video = dict(entry)
            for lang, label in (("de", "Mit 1.4.0"), ("en", "Coming with 1.4.0")):
                title, desc = entry[lang]
                if entry["slug"] not in {"crop", "show-in-folder", "home-from-anywhere",
                                         "gallery-bento", "video-playlist", "pdf"}:
                    label = "Design · " + label
                video[lang] = [title, f"{label}. {desc}"]
            expected.append(video)
        self.assert_publication(expected)
        for i, lang in enumerate(site.LANGS):
            proof = (self.docs / site.ROUTES["proof"][i]).read_text(encoding="utf-8")
            for video in expected:
                clip = proof.split(f'<article id="{video["slug"]}">', 1)[1].split("</article>", 1)[0]
                label, description = video[lang][1].split(". ", 1)
                if label.startswith("Design"):
                    self.assertNotIn("release-label", clip)
                    self.assertIn("preview-note", proof)
                else:
                    self.assertIn(f">{label}</small>", clip)
                self.assertIn(f"<p>{description}</p>", clip)

    @patch.object(site, "RELEASED", "1.4.0")
    def test_only_complete_nonempty_pairs_then_withdraw_last_clip(self):
        ready, incomplete = self.entries[:2]
        self.install(ready)
        for ext in (".mp4", ".webp"):
            self.install(incomplete)
            path = self.media / (incomplete["slug"] + ext)
            path.unlink()
            self.assertEqual([ready], site.available_videos(self.docs))
            path.write_bytes(b"")
            self.assertEqual([ready], site.available_videos(self.docs))
        self.assert_publication([ready])
        (self.media / (ready["slug"] + ".webp")).unlink()
        self.assert_publication([])

    def test_switch_updates_pages_metadata_and_llms_together(self):
        for released in ("1.3.10", "1.4.0"):
            with self.subTest(released=released), patch.object(site, "RELEASED", released):
                self.assert_publication([])
                self.assert_release_summary(released)
                for i, lang in enumerate(site.LANGS):
                    with self.subTest(lang=lang):
                        self.assert_released_pages(released, i)

    def assert_release_summary(self, released):
        preview = released == "1.3.10"
        llms = (self.docs / "llms.txt").read_text(encoding="utf-8")
        self.assertIn(f"## Ordo {released} on Google Play", llms)
        heading = "## Coming with 1.4.0" if preview else "## New in 1.4.0"
        current, updates = llms.split(heading)
        self.assertIn("Edited or Original", current)
        for term in ("larger previews", "large and small tiles", "move it", "One tap on Home",
                     "scrolls gently", "video playlists", "Play as music", "dark pages", "3×"):
            self.assertNotIn(term, current)
            self.assertIn(term, updates)
        if not preview:
            self.assertNotIn("Coming with", llms)

    def assert_released_pages(self, released, i):
        preview = released == "1.3.10"
        label = ("Mit 1.4.0", "Coming with 1.4.0")[i]
        heads, bodies = {}, {}
        for key in site.ROUTES:
            if key == "proof":
                continue
            page = self.docs / site.ROUTES[key][i]
            if page.is_dir():
                page /= "index.html"
            html = page.read_text(encoding="utf-8")
            heads[key], bodies[key] = html.split("</head>", 1)
            self.assertNotIn("NewIn140(", html)
            if preview and key in ("home", "alternative", "privacy", "imprint", "tests", "about"):
                self.assertNotIn("1.4.0", heads[key])
            elif preview:
                self.assertRegex(heads[key], rf'<meta property="og:image:alt" content="[^"]*\(Design · {re.escape(label)}\)">')
                self.assertEqual(1, heads[key].count("1.4.0"))
            else:
                self.assertNotIn("release-label", html)
                self.assertNotIn(label, html)

        home = self.docs / site.ROUTES["home"][i] / "index.html"
        graph = json.loads(RenderedPage(home).structured[0])["@graph"]
        app, = [v for v in graph if v["@type"] == "SoftwareApplication"]
        self.assertEqual(released, app["softwareVersion"])
        self.assertIn(("Version ", "version ")[i] + released, bodies["home"])
        self.assertIn(released, heads["news"])
        self.assertEqual(released, re.search(r'<h3 class="num">([^<]+)', bodies["news"]).group(1))
        self.assertEqual(not preview, ("Video-Playlists", "video playlists")[i] in heads["video"])
        self.assertIn("Movies/Playlists", bodies["video"])
        if preview:
            for text in (("Mit einem Tipp aufs Haus", "Tap the house")[i],
                         ("Stell Konzertvideos", "Make a playlist of concert videos")[i]):
                self.assertIn(f'<small class="release-label">{label}</small> {text}', bodies["home"])
            self.assertIn('class="preview-note"', bodies["home"])
            self.assertNotIn('design-label', bodies["home"])
            self.assertIn(f'<section id="part-5"><small class="release-label">{label}</small>', bodies["video"])
            self.assertRegex(bodies["video"], f'<a href="#part-5">[^<]*<small class="release-label">{re.escape(label)}</small>\\s*</a>')

        self.assertEqual(preview, ("Radialer Verlauf", "Radial gradient")[i] in bodies["gallery"])
        for text in (heads["gallery"], bodies["gallery"]):
            self.assertEqual(not preview, ("ausgeblendete Alben", "hidden albums")[i] in text)
            self.assertEqual(preview, ("Motiv finden", "Find subject")[i] in text)
        self.assertIn(("Im Ordner zeigen", "Show in folder")[i], bodies["media"])
        for text in (("scrollt sanft", "scrolls gently"), ("große und kleine Kacheln", "large and small tiles"),
                     ("Kanten des Rahmens", "resize the crop frame"), ("Als Musik abspielen", "Play as music"),
                     ("dunkle Seiten", "dark pages")):
            self.assertEqual(not preview, text[i] in bodies["media"], text)
        self.assertEqual(not preview, ("Videos auch als Musik", "Play videos as music")[i] in bodies["alternative"])
        self.assertEqual(not preview, ("Zur Musikliste hinzufügen", "Add to music playlist")[i] in bodies["music"])

    def test_check_reports_stale_output_without_writing(self):
        self.generate()
        path = self.docs / "index.html"
        original = path.read_bytes()
        path.write_bytes(original + b"!")
        self.assertIn("index.html", self.generate(expected=1, check=True))
        self.assertEqual(original + b"!", path.read_bytes())
        self.generate()
        self.assertEqual(original, path.read_bytes())
        self.generate(check=True)

    def test_home_assets_fit_budget_even_before_lazy_loading(self):
        self.generate()
        for route in site.ROUTES["home"]:
            html = self.docs / route / "index.html"
            page = RenderedPage(html)
            assets = {"site.css", "site.js", "fonts/geologica-latin.woff2"}
            for image in page.images:
                # Count the fallback src across all chapters, deduplicating
                # the header/footer icon. The browser also tests srcset choices.
                src = image["src"]
                self.assertIn("alt", image)
                assets.add(urljoin(check.BASE + route, src).removeprefix(check.BASE))
                if image.get("srcset"):
                    self.assertIn(src, check.srcset_urls(image["srcset"]))
            size = html.stat().st_size + sum((site.DOCS / a).stat().st_size for a in assets)
            self.assertLess(size, 350_000, route)

    def test_about_links_and_portrait(self):
        self.generate()
        for i, lang in enumerate(site.LANGS):
            route = ("ueber.html", "en/about.html")[i]
            home = site.Page("home", lang, [])
            trust = home.body().split('id="open-source"')[1].split('</section>')[0]
            self.assertIn(("<h2>Ein Mensch, eine App.</h2>", "<h2>One person, one app.</h2>")[i], trust)
            self.assertIn(home.more("about", ("Mehr über mich", "More about me")[i]), trust)
            page = RenderedPage(self.docs / route)
            image, = [img for img in page.images if img["alt"]]
            self.assertEqual(("Gezeichnetes Porträt von Belkis Aslani", "Drawn portrait of Belkis Aslani")[i],
                             image["alt"])
            self.assertEqual("high", image["fetchpriority"])
            article = (self.docs / route).read_text().split("<article ")[1].split("</article>")[0]
            self.assertEqual(["https://github.com/sponsors/BEKO2210", site.PLAY, site.GITHUB + "/issues"],
                             re.findall(r'href="([^"]+)"', article))
            self.assertIn('class="btn outline"', article)
            self.assertEqual(3, article.count("<li>"))

    def test_structured_data_matches_page_content(self):
        self.generate()
        for key in site.ROUTES:
            if key == "proof":
                continue
            for lang in site.LANGS:
                source = site.Page(key, lang, [])
                graph = json.loads(source.json_ld())["@graph"]
                schemas = {node["@type"]: node for node in graph}
                self.assertIn("BreadcrumbList", schemas)
                self.assertEqual(key == "about", "AboutPage" in schemas)
                if key == "about":
                    self.assertEqual({"@type": "Person", "name": "Belkis Aslani", "url": source.canonical,
                                      "sameAs": "https://github.com/BEKO2210"},
                                     schemas["AboutPage"]["mainEntity"])
                self.assertEqual(key == "home", "SoftwareApplication" in schemas)
                self.assertEqual(bool(source.faq), "FAQPage" in schemas)
                if source.faq:
                    questions = schemas["FAQPage"]["mainEntity"]
                    self.assertEqual([(site.plain(q), site.plain(a)) for q, a in source.faq],
                                     [(q["name"], q["acceptedAnswer"]["text"]) for q in questions])
                    self.assertEqual(len(questions), source.questions().count("<summary>"))

    def test_legal_only_keeps_the_app_text(self):
        self.generate(legal_only=True)
        self.assertEqual({"impressum.html", "imprint.html", "datenschutz.html", "privacy.html"},
                         {p.name for p in self.docs.rglob("*") if p.is_file()})
        for i, directory in enumerate(("values-de", "values")):
            strings, arrays = legal.read(directory)
            for kind in ("imprint", "privacy"):
                page = RenderedPage(self.docs / site.ROUTES[kind][i])
                visible = " ".join(" ".join(page.text).split())
                parts = [strings[f"legal_{kind}_title"], *arrays[f"legal_{kind}_titles"],
                         *arrays[f"legal_{kind}_texts"]]
                for text in parts:
                    self.assertIn(" ".join(text.replace("• ", "").split()), visible)

    def test_every_page_has_a_short_name_for_the_path_in_the_header(self):
        for key in site.LABELS:
            if key != "home":
                for name in site.PATH_NAMES[key]:
                    self.assertLessEqual(len(name), 12, key)


if __name__ == "__main__":
    unittest.main()
