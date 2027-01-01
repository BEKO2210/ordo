#!/usr/bin/env python3
# Copyright (c) 2026 Ordo contributors
# SPDX-License-Identifier: GPL-3.0-or-later
"""Verify the published Ordo pages offline. Run python3 utils/website/check.py [docs]."""

import argparse
import json
import re
import sys
import xml.etree.ElementTree as ET
from datetime import date
from html.parser import HTMLParser
from pathlib import Path
from urllib.parse import unquote, urljoin, urlsplit


DOCS = Path(__file__).resolve().parents[2] / "docs"
BASE = "https://beko2210.github.io/ordo/"
SITE = urlsplit(BASE)
NS = {"s": "http://www.sitemaps.org/schemas/sitemap/0.9", "x": "http://www.w3.org/1999/xhtml"}
# Keep these public URLs independent of the generator, even if a whole pair is dropped.
PUBLISHED = (
    ("", "en/"),
    ("datenschutz.html", "privacy.html"),
    ("impressum.html", "imprint.html"),
    ("neu.html", "en/whats-new.html"),
    ("offline-ai-file-manager.html", "en/offline-ai-file-manager.html"),
    ("private-open-source-file-manager.html", "en/private-open-source-file-manager.html"),
    ("files-by-google-alternative.html", "en/files-by-google-alternative.html"),
    ("file-and-media-manager.html", "en/file-and-media-manager.html"),
    ("bilder.html", "en/photos.html"),
    ("musik.html", "en/music.html"),
    ("video.html", "en/video.html"),
    ("ki-befehle.html", "en/ai-commands.html"),
    ("tresor.html", "en/vault.html"),
    ("tests.html", "en/tests.html"),
    ("ueber.html", "en/about.html"),
    ("graph.html", "en/graph.html"),
)


def public_url(root, path):
    name = path.relative_to(root).as_posix()
    return BASE + (name.removesuffix("index.html") if path.name == "index.html" else name)


def css_urls(css):
    css = re.sub(r"/\*.*?\*/", "", css, flags=re.S)
    pattern = r"""(?:url\(\s*|@import\s*(?=['"]))(?:"([^"]*)"|'([^']*)'|([^\s)]+))"""
    for match in re.finditer(pattern, css, re.I):
        yield next(value for value in match.groups() if value is not None)


def script_urls(js):
    """Literal requests only. A browser run is needed to catch constructed URLs."""
    pattern = r"""(?:\b(?:fetch|sendBeacon|WebSocket|Worker|EventSource|import)\s*\(|\.src\s*=|\.open\(\s*['"]\w+['"],|\bimport\b(?=\s*['"])|\b(?:import|export)\b[^'"`;()]*?\bfrom)"""
    for match in re.finditer(pattern + r"""\s*['"`]((?:https?:|wss?:)?//[^'"`]+)""", js):
        yield match[1]


def srcset_urls(value):
    # A data URI may contain commas. The descriptor ends at the next comma.
    while parts := value.lstrip(" \t\r\n\f,").split(None, 1):
        url = parts[0]
        yield url.rstrip(",")
        value = parts[1] if len(parts) == 2 else ""
        if not url.endswith(","):
            value = value.partition(",")[2]


def json_urls(node):
    """Check local photos and page references. JSON-LD node IDs aren't HTML anchors."""
    if isinstance(node, dict):
        for key, value in node.items():
            if key != "@id":
                yield from json_urls(value)
    elif isinstance(node, list):
        for item in node:
            yield from json_urls(item)
    elif isinstance(node, str) and node.startswith(BASE):
        yield node


class Page(HTMLParser):
    def __init__(self, path):
        super().__init__()
        self.lang = ""
        self.indexable = True
        self.ids = set()
        self.h1 = 0
        self.titles = []
        self.descriptions = []
        self.canonicals = []
        self.alternates = []
        self.links = set()
        self.assets = set()
        self.styles = []
        self.scripts = []
        self.structured = []
        self.speculation = []
        self.errors = []
        self.capture = None
        self.inline = None
        self.in_head = False
        self.feed(path.read_text(encoding="utf-8"))
        self.close()
        for block in self.speculation:
            # This site prefetches on intent only. Reject broader or unrecognised
            # rules, including URL lists pointing off the project origin.
            try:
                allowed = {"source": "document", "eagerness": "moderate",
                           "where": {"and": [{"href_matches": SITE.path + "*"},
                                             {"not": {"selector_matches": "[href^='#']"}}]}}
                if json.loads(block) != {"prefetch": [allowed]}:
                    self.errors.append("expected local-only prefetch rules")
            except ValueError as exc:
                self.errors.append(f"invalid speculation rules ({exc})")
        for block in self.structured:
            try:
                data = json.loads(block)
                if not isinstance(data, (dict, list)):
                    raise ValueError("expected an object or array")
                self.assets.update(json_urls(data))
            except ValueError as exc:
                self.errors.append(f"invalid JSON-LD ({exc})")

    def handle_starttag(self, tag, attrs):
        a = {key: value or "" for key, value in attrs}
        if "id" in a:
            if a["id"] in self.ids:
                self.errors.append(f"duplicate id #{a['id']}")
            self.ids.add(a["id"])
        if tag == "html":
            self.lang = a.get("lang", "")
        elif tag == "head":
            self.in_head = True
        elif tag == "title" and self.in_head:
            self.capture = self.titles
            self.titles.append("")
        elif tag == "h1":
            self.h1 += 1
        elif tag == "meta":
            name = a.get("name", a.get("property", "")).lower()
            content = a.get("content", "")
            if name == "description":
                self.descriptions.append(content)
            elif name in {"og:image", "twitter:image", "og:video"}:
                self.assets.add(content)
            elif name in {"robots", "googlebot"} and re.search(r"\b(noindex|none)\b", content, re.I):
                self.indexable = False
        elif tag == "link":
            rel = a.get("rel", "").lower().split()
            href = a.get("href", "")
            if "canonical" in rel:
                self.canonicals.append(href)
            if "alternate" in rel:
                self.alternates.append((a.get("hreflang"), href))
            if "stylesheet" in rel:
                self.styles.append(href)
        elif tag == "script":
            if a.get("type") == "application/ld+json":
                self.capture = self.structured
                self.structured.append("")
            elif a.get("type") == "speculationrules":
                self.capture = self.speculation
                self.speculation.append("")
            elif "src" in a:
                self.scripts.append(a["src"])
            else:
                self.inline = script_urls
        elif tag == "style":
            self.inline = css_urls
        elif tag == "video":
            if not {"muted", "playsinline", "controls", "poster", "src"} <= a.keys():
                self.errors.append("video needs a local source, poster, inline muted playback and controls")
            if "autoplay" in a or a.get("preload") != "none":
                self.errors.append("video must wait for playback before loading")
        elif tag == "img":
            if not all(re.fullmatch(r"[1-9][0-9]*", a.get(k, "")) for k in ("width", "height")):
                self.errors.append(f"img needs width and height ({a.get('src')})")
            if "src" not in a:
                self.errors.append("img missing src")
        elif tag == "base":
            self.errors.append("base changes link resolution")

        if tag == "a" and "name" in a:
            self.ids.add(a["name"])
        if "href" in a:
            target = self.links if tag in {"a", "area"} else self.assets
            target.add(a["href"])
        for attr in ("src", "poster", "xlink:href", "data-src", "action", "formaction"):
            if attr in a:
                self.assets.add(a[attr])
        if tag == "object" and "data" in a:
            self.assets.add(a["data"])
        self.assets.update(a.get("ping", "").split())
        for attr in ("srcset", "imagesrcset", "data-srcset"):
            if attr in a:
                self.assets.update(srcset_urls(a[attr]))
        if "style" in a:
            self.assets.update(css_urls(a["style"]))

    def handle_data(self, data):
        if self.capture is not None:
            self.capture[-1] += data
        elif self.inline is not None:
            self.assets.update(self.inline(data))

    def handle_endtag(self, tag):
        if tag == "head":
            self.in_head = False
        if tag in {"title", "script"}:
            self.capture = None
        if tag in {"style", "script"}:
            self.inline = None


def check_metadata(pages, errors):
    seen = {}
    bundles = {}
    for de, en in PUBLISHED:
        for lang, path in (("de", de), ("en", en)):
            page = pages.get(BASE + path)
            if not page or page.lang != lang:
                errors.append(f"missing published {lang} page {BASE + path}")
            elif dict(page.alternates).get("en") != BASE + en:
                errors.append(f"{BASE + path} changed published language pair")

    for url, page in pages.items():
        if page.h1 != 1:
            errors.append(f"{url} expected one h1, got {page.h1}")
        if not page.structured:
            errors.append(f"{url} missing JSON-LD")
        if len(page.styles) != 1 or len(page.scripts) != 1:
            errors.append(f"{url} expected one stylesheet and one script")
        else:
            for suffix, asset in ((".css", page.styles[0]), (".js", page.scripts[0])):
                try:
                    name = urlsplit(urljoin(url, asset)).path
                except ValueError:
                    continue  # check_links reports invalid URLs
                if not name.endswith(suffix) or bundles.setdefault(suffix, name) != name:
                    errors.append(f"{url} expected shared {suffix} file, got {asset!r}")
        for name, values, limit in (("title", page.titles, 60), ("description", page.descriptions, 155)):
            if len(values) != 1 or not values[0].strip():
                errors.append(f"{url} expected one nonempty {name}")
                continue
            value = " ".join(values[0].split())
            if len(value) > limit:
                errors.append(f"{url} {name} has {len(value)} characters, limit {limit}")
            owner = seen.setdefault((name, value), url)
            if owner != url:
                errors.append(f"{url} duplicates {name} on {owner}")
        if page.canonicals != [url]:
            errors.append(f"{url} expected self canonical, got {page.canonicals}")
        targets = dict(page.alternates)
        if (len(page.alternates) != 3 or targets.keys() != {"de", "en", "x-default"}
                or targets.get(page.lang) != url or targets.get("x-default") != targets.get("en")):
            errors.append(f"{url} invalid hreflang set {page.alternates}")
        for lang in ("de", "en"):
            other = pages.get(targets.get(lang))
            if not other or other.lang != lang or dict(other.alternates) != targets:
                errors.append(f"{url} missing reciprocal {lang} alternate")


def check_sitemap(path, pages, errors):
    try:
        root = ET.parse(path).getroot()
    except (OSError, ET.ParseError) as exc:
        errors.append(f"sitemap.xml {exc}")
        return
    if root.tag != "{" + NS["s"] + "}urlset":
        errors.append("sitemap.xml expected a sitemap urlset")
    listed = set()
    for entry in root.findall("s:url", NS):
        loc = entry.findtext("s:loc", "", NS)
        if loc in listed or len(entry.findall("s:loc", NS)) != 1:
            errors.append(f"sitemap.xml duplicate or missing loc {loc}")
        listed.add(loc)
        lastmod = entry.findtext("s:lastmod", "", NS)
        try:
            if date.fromisoformat(lastmod).isoformat() != lastmod or len(entry.findall("s:lastmod", NS)) != 1:
                raise ValueError
        except ValueError:
            errors.append(f"sitemap.xml invalid lastmod for {loc}")
        links = [(el.get("hreflang"), el.get("href")) for el in entry.findall("x:link[@rel='alternate']", NS)]
        if loc in pages and (len(links) != 3 or dict(links) != dict(pages[loc].alternates)):
            errors.append(f"sitemap.xml alternates differ from {loc}")
    for url in sorted(listed ^ pages.keys()):
        errors.append(f"sitemap.xml {'unexpected' if url in listed else 'missing'} URL {url}")


def check_links(root, pages, errors):
    graph = {url: set() for url in pages}
    checked_files = set()

    def resolve(source, ref, anchor=False):
        try:
            target = urlsplit(urljoin(source, ref))
        except ValueError:
            errors.append(f"{source} invalid URL {ref!r}")
            return
        if target.scheme == "data" and not anchor:
            return
        if target.netloc != SITE.netloc or target.scheme != SITE.scheme:
            if anchor and (target.scheme in {"mailto", "tel"} or
                           (target.scheme in {"http", "https"} and target.netloc and target.netloc != SITE.netloc)):
                return
            errors.append(f"{source} external request {ref!r}")
            return
        name = unquote(target.path).removeprefix(SITE.path)
        if not ref.strip() or not target.path.startswith(SITE.path) or ".." in Path(name).parts or name.startswith("/"):
            errors.append(f"{source} invalid local URL {ref!r}")
            return
        path = root / name
        if name.endswith("/") or path.is_dir():
            path /= "index.html"
        if not path.is_file() or not path.resolve().is_relative_to(root):
            errors.append(f"{source} missing target {ref!r}")
            return
        url = public_url(root, path)
        if url in pages:
            if anchor:
                graph[source].add(url)
            fragment = unquote(target.fragment)
            if fragment and fragment not in pages[url].ids:
                errors.append(f"{source} missing anchor {ref!r}")
        if path.suffix in {".css", ".js"} and path not in checked_files:
            checked_files.add(path)
            urls = css_urls if path.suffix == ".css" else script_urls
            for asset in urls(path.read_text(encoding="utf-8")):
                resolve(url, asset)

    for url, page in pages.items():
        for link in sorted(page.links):
            resolve(url, link, anchor=True)
        for asset in sorted(page.assets):
            resolve(url, asset)
    reachable = set()
    pending = {BASE}
    while pending:
        url = pending.pop()
        reachable.add(url)
        pending.update(graph.get(url, set()) - reachable)
    for url, page in pages.items():
        if page.indexable and url not in reachable:
            errors.append(f"{url} orphan page unreachable from {BASE}")


def check_site(root=DOCS, *, verbose=False):
    root = Path(root).resolve()
    pages = {}
    errors = []
    for path in sorted(root.rglob("*.html")):
        if path.parent == root and re.fullmatch(r"google[0-9a-f]+\.html", path.name):
            continue  # Google verification token, not a document.
        page = Page(path)
        if path == root / "cast" / "index.html" and not page.indexable:
            continue  # The separate TV receiver loads the Cast SDK.
        url = public_url(root, path)
        pages[url] = page
        errors.extend(f"{url} {message}" for message in page.errors)
    indexed = {url: page for url, page in pages.items() if page.indexable}
    check_metadata(indexed, errors)
    check_sitemap(root / "sitemap.xml", indexed, errors)
    check_links(root, pages, errors)
    if verbose and not errors:
        print(f"{len(indexed)} indexable pages, {2 * len(PUBLISHED)} existing URLs preserved.")
        print("Canonical URLs, reciprocal alternates, sitemap and lastmod OK.")
        print("Unique titles and descriptions, one h1 per page, image dimensions and JSON-LD OK.")
        print("Internal links, fragments, reachability, assets and shared CSS/JS OK.")
        print("No external resource requests found in static checks.")
    return errors


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("docs", type=Path, default=DOCS, nargs="?")
    errors = check_site(parser.parse_args().docs, verbose=True)
    if errors:
        print(*errors, sep="\n", file=sys.stderr)
        return 1
    print("Website checks passed.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
