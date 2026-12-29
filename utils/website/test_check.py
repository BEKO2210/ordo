#!/usr/bin/env python3
# Copyright (c) 2026 Ordo contributors
# SPDX-License-Identifier: GPL-3.0-or-later
"""Offline tests for check.py. Run python3 utils/website/test_check.py."""

import tempfile
import unittest
from pathlib import Path

if __package__:
    from . import check
else:
    import check


class CheckTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name)
        for directory in ("en", "css", "img"):
            (self.root / directory).mkdir()
        self.write("img/a.webp", "")
        self.write("img/b.webp", "")
        self.write("app.js", "")
        self.write("css/app.css", "/* url(ignored) */ p {background:url('../img/a.webp')}")
        self.write("google123.html", "google-site-verification: google123.html")
        self.write("proof.html", '<meta name="robots" content="noindex, nofollow">')
        self.generate(check.PUBLISHED)

    def write(self, name, content):
        (self.root / name).write_text(content, encoding="utf-8")

    def replace(self, name, original, new):
        content = (self.root / name).read_text(encoding="utf-8")
        self.assertIn(original, content)
        self.write(name, content.replace(original, new, 1))

    def generate(self, pairs):
        xml = [f'<urlset xmlns="{check.NS["s"]}" xmlns:xhtml="{check.NS["x"]}">']
        for de, en in pairs:
            paths = {"de": de, "en": en}
            alternate = "".join(
                f'<link rel="alternate" hreflang="{lang}" href="{check.BASE}{path}"/>'
                for lang, path in {**paths, "x-default": en}.items())
            for lang, path in paths.items():
                filename = path + "index.html" if path in {"", "en/"} else path
                prefix = "../" if path.startswith("en/") else ""
                links = "".join(f'<a href="{check.BASE}{p}#gr%C3%BCn">Go</a>' for pair in pairs for p in pair)
                self.write(filename, f"""<html lang="{lang}"><head>
                    <title>{filename}</title><meta name="description" content="Read {filename}">
                    <link rel="canonical" href="{check.BASE}{path}">{alternate}
                    <script type="application/ld+json">{{"@id":"{check.BASE}#site"}}</script>
                    <script src="{prefix}app.js"></script><link rel="stylesheet" href="{prefix}css/app.css">
                    </head><body><h1 id="grün">Hello</h1>{links}
                    <a href="https://example.org/">External</a><a href="mailto:test@example.org">Email</a>
                    <picture><source srcset="{prefix}img/a.webp 1x, {prefix}img/b.webp 2x">
                    <img width="10" height="20" src="{prefix}img/a.webp?x=1"></picture></body></html>""")
                xml.append(f'<url><loc>{check.BASE}{path}</loc><lastmod>2026-12-28</lastmod>'
                           + alternate.replace("<link", "<xhtml:link") + "</url>")
        self.write("sitemap.xml", "".join(xml) + "</urlset>")

    def assert_errors(self, *expected):
        messages = "\n".join(check.check_site(self.root))
        for phrase in expected:
            self.assertIn(phrase, messages)

    def test_valid_site(self):
        self.assertEqual([], check.check_site(self.root))

    def test_asset_syntax(self):
        candidates = "data:image/png;base64,abc 1x, img/a.webp\t2x, img/b.webp"
        self.assertEqual(["data:image/png;base64,abc", "img/a.webp", "img/b.webp"],
                         list(check.srcset_urls(candidates)))
        self.assertEqual(["print.css", "bg.webp"],
                         list(check.css_urls('@import url("print.css");div{background:url(bg.webp)}')))

    def test_removed_pair_even_if_generator_and_sitemap_agree(self):
        for path in check.PUBLISHED[-1]:
            (self.root / path).unlink()
        self.generate(check.PUBLISHED[:-1])
        self.assert_errors("missing published de page", "missing published en page")

    def test_bad_metadata(self):
        self.replace("en/index.html", "<title>en/index.html", "<title>index.html")
        self.replace("index.html", 'content="Read index.html"', 'content="' + "x" * 156 + '"')
        self.replace("index.html", "<h1", "<h1>Another</h1><h1")
        self.replace("index.html", '"@id":', '"@id",')
        self.replace("index.html", 'rel="canonical"', 'rel="broken"')
        self.replace("en/index.html", 'hreflang="de"', 'hreflang="en"')
        self.assert_errors("duplicates title", "limit 155", "one h1", "invalid JSON-LD",
                           "self canonical", "reciprocal en", "invalid hreflang")

    def test_broken_targets(self):
        self.replace("index.html", 'height="20"', "")
        self.replace("index.html", "img/b.webp", "img/missing.webp")
        self.replace("en/index.html", "en/#gr%C3%BCn", "en/#gone")
        self.replace("index.html", "</body>", '<a href="lost.html">Lost</a></body>')
        self.write("css/app.css", '@import "extra.css";')
        self.write("css/extra.css", '@font-face{src:url(../missing.woff2)}')
        self.assert_errors("width and height", "img/missing.webp", "missing anchor", "lost.html", "missing.woff2")

    def test_speculation_and_workers_stay_local(self):
        self.replace("index.html", "</head>", """<script type="speculationrules">
          {"prefetch":[{"urls":["https://elsewhere.test/"]}]}</script>
          <script type="speculationrules">broken</script></head>""")
        self.write("app.js", "new Worker('https://elsewhere.test/worker.js')")
        self.assert_errors("local-only prefetch", "invalid speculation rules", "elsewhere.test/worker.js")

    def test_recordings_have_native_fallbacks_and_never_autoplay_in_markup(self):
        self.replace("tests.html", "</body>", '<video autoplay src="img/a.webp"></video></body>')
        self.assert_errors("video needs", "video must wait")

    def test_external_requests(self):
        self.replace("en/index.html", "../app.js", "//cdn.example.org/app.js")
        self.write("css/app.css", '@import "https://example.org/style.css";')
        self.write("app.js", "fetch('https://api.example.org/data')")
        self.replace("index.html", "</head>", """<style>p{background:url(//images.example.org/p.webp)}</style>
                     <script>navigator.sendBeacon('https://logs.example.org/event')</script></head>""")
        self.assert_errors("external request '//cdn.example.org", "external request 'https://example.org",
                           "api.example.org", "images.example.org", "logs.example.org")

    def test_shared_files_and_metadata_references(self):
        self.write("another.css", "")
        self.replace("en/index.html", "../css/app.css", "../another.css")
        self.replace("index.html", '"@id":', f'"image":"{check.BASE}lost.png","@id":')
        self.replace("index.html", "</head>", '<meta property="og:image" content="social.png"></head>')
        self.assert_errors("shared .css", "lost.png", "social.png")

    def test_isolated_pages_linking_to_each_other(self):
        for de, en in check.PUBLISHED:
            for path in (de, en):
                if path in {"privacy.html", "datenschutz.html"}:
                    continue
                for orphan in ("privacy.html", "datenschutz.html"):
                    self.replace(path + "index.html" if path in {"", "en/"} else path,
                                 orphan + "#gr%C3%BCn", "#gr%C3%BCn")
        self.assert_errors("privacy.html orphan", "datenschutz.html orphan")

    def test_sitemap(self):
        (self.root / "more").mkdir()
        self.write("more/index.html", '<html lang="en"><h1>Another page</h1></html>')
        self.replace("sitemap.xml", "2026-12-28", "2026-02-31")
        self.replace("sitemap.xml", 'hreflang="en"', 'hreflang="fr"')
        self.replace("sitemap.xml", "privacy.html</loc>", "ghost.html</loc>")
        self.assert_errors("invalid lastmod", "alternates differ", "missing URL", "unexpected URL",
                           "missing URL " + check.BASE + "more/")

    def test_static_imports_are_requests(self):
        for js in ('import "https://elsewhere.test/a.js";', "import {a, b} from 'https://elsewhere.test/a.js'", 'export * from "//elsewhere.test/a.js"'):
            self.assertEqual(1, len(list(check.script_urls(js))), js)
        for js in ('import "./a.js"', 'const text = "imported from https://elsewhere.test"'):
            self.assertEqual([], list(check.script_urls(js)), js)


if __name__ == "__main__":
    unittest.main()
