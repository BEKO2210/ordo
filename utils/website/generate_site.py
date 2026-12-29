#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Regenerate the static Ordo website or compare it with the checked-in output."""

import argparse
import json
import re
import sys
from html import escape
from pathlib import Path

HERE = Path(__file__).resolve().parent
DOCS = HERE.parents[1] / "docs"
if __package__ in (None, ""):
    sys.path.insert(0, str(HERE.parent))
    __package__ = "website"

from . import about, legal, pictures, quality
from .areas import AREAS
from .content import (ALT, BASE, FEATURES, FRAGMENTS, GITHUB, HOME_FAQ, LABELS,
                      LANGS, LASTMOD, NewIn140, PLAY, PORTRAIT_ALT, READING, ROUTES, SHORT, SHOTS, VERSION)
from .guides import GUIDES
from .home import home
from .commands import commands
from .scenes import portrait
from .edit_tools import edit_tools
from .illustrations import NEXT, read_next
from .examples import section_visual
from .icons import icon

ARTICLES = {**AREAS, **GUIDES}
# One short word for each page, as a folder's name in a path. A phone has room for about twelve letters.
PATH_NAMES = {
    "gallery": ("Fotos", "Photos"), "music": ("Musik", "Music"), "video": ("Video", "Video"),
    "ai": ("KI-Befehle", "AI commands"), "vault": ("Tresor", "Vault"), "media": ("Dateien", "Files"),
    "offline": ("Offline-KI", "Offline AI"), "private": ("Datenschutz", "Privacy"), "alternative": ("Vergleich", "Compare"),
    "privacy": ("Datenschutz", "Privacy"), "imprint": ("Impressum", "Legal"), "tests": ("Tests", "Tests"),
    "about": ("Über mich", "About me"), "news": ("Was ist neu?", "What’s new"), "proof": ("In Aktion", "In action"),
}
# Set to "1.4.0" when the update reaches Google Play.
RELEASED = "1.4.0"
# Both files must also exist for an entry to appear.
SHOW_PROOF_VIDEOS = True
NEW_CLIPS = {"crop", "show-in-folder", "home-from-anywhere", "gallery-bento", "video-playlist", "pdf"}


def available_videos(docs):
    if not SHOW_PROOF_VIDEOS:
        return []
    entries = json.loads((HERE / "proof.json").read_text(encoding="utf-8"))
    ready = []
    for entry in entries:
        slug = entry["slug"]
        if not re.fullmatch(r"[a-z0-9-]+", slug) or entry["area"] not in ARTICLES:
            raise ValueError(f"Bad proof entry: {slug}")
        paths = [docs / "media" / "proof" / (slug + ext) for ext in (".mp4", ".webp")]
        if all(path.is_file() and path.stat().st_size for path in paths):
            ready.append(entry)
    return ready


def url(key, lang):
    return BASE + ROUTES[key][LANGS.index(lang)]


def alternates(key):
    return {lang: url(key, lang if lang in LANGS else "en") for lang in (*LANGS, "x-default")}


def sitemap(keys):
    lines = ['<?xml version="1.0" encoding="UTF-8"?>',
             '<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9" xmlns:xhtml="http://www.w3.org/1999/xhtml">']
    for key in keys:
        for lang in LANGS:
            lines += ["  <url>", f"    <loc>{url(key, lang)}</loc>", f"    <lastmod>{LASTMOD}</lastmod>"]
            lines += [f'    <xhtml:link rel="alternate" hreflang="{locale}" href="{target}"/>'
                      for locale, target in alternates(key).items()]
            lines.append("  </url>")
    return "\n".join(lines + ["</urlset>", ""])


def llms(keys):
    intro = (HERE / "llms.md").read_text(encoding="utf-8").format(
        released=RELEASED, updates="New in" if RELEASED == VERSION else "Coming with")
    links = [f"- Google Play: {PLAY}", f"- GitHub: {GITHUB}"]
    for key in keys:
        for i, lang in enumerate(LANGS):
            links.append(f"- {LABELS[key][i]} ({lang}): {url(key, lang)}")
    return intro + "\n".join(links + [f"- Sitemap: {BASE}sitemap.xml", ""])


LINK = re.compile(r"\[([^\]]+)\]\(([^)]+)\)")


def plain(text):
    return LINK.sub(r"\1", text).replace("`", "")


class Page:
    def __init__(self, key, lang, videos, *, test_counts=None, films=None):
        self.test_counts = test_counts
        self.films = films if key == "tests" and films else {}
        self.released = RELEASED
        self.preview = self.released != VERSION
        self.key = key
        self.lang = lang
        self.i = LANGS.index(lang)
        self.path = ROUTES[key][self.i]
        self.root = "../" if self.path.startswith("en/") else ""
        self.canonical = url(key, lang)
        self.videos = [v for v in videos if key in ("proof", v["area"])]
        self.show_proof = bool(videos)
        self.faq = []
        if key in SHORT:
            self.title, self.desc, self.heading = SHORT[key][self.i]
            if key == "home":
                self.faq = HOME_FAQ[lang]
        else:
            article = ARTICLES[key][lang]
            self.title, self.desc, self.heading, self.faq = (
                article[k] for k in ("title", "description", "heading", "faq"))
        self.title = self.copy(self.title)
        self.desc = self.copy(self.desc)
        self.faq = [(q, answer) for q, a in self.faq if (answer := self.copy(a))]
        self.skip = "log" if key == "news" else self.t("inhalt", "content")

    def copy(self, value):
        if isinstance(value, NewIn140):
            return value.earlier if self.preview else value.text
        return value

    def release_note(self, design=False):
        if not self.preview:
            return ""
        feature = self.t(f"Mit {VERSION}", f"Coming with {VERSION}")
        return ("Design · " if design else "") + feature

    def release_label(self):
        return f'<small class="release-label">{self.release_note()}</small> ' if self.preview else ""

    def preview_design(self, shot):
        # These Home captures match v1.3.10, before the larger recent-file previews.
        return self.preview and shot not in ("home", "home-dark")

    def design_label(self, shot=None):
        if not self.preview_design(shot):
            return ""
        # Told once in the footer, never on a picture.
        self.shows_new_design = True
        return ""

    def t(self, de, en):
        return (de, en)[self.i]

    def href(self, key, other=False):
        if key.startswith(("https://", "mailto:", "#")):
            return key
        route = ROUTES[key][1 - self.i if other else self.i]
        if self.root and route.startswith("en/"):
            return route[3:] or "./"
        return self.root + route or "./"

    def link(self, key, title=None, style="", before="", after=""):
        current = ' aria-current="page"' if key == self.key else ""
        cls = f' class="{style}"' if style else ""
        text = escape(title or LABELS[key][self.i])
        return f'<a{cls} href="{escape(self.href(key))}"{current}>{before}{text}{after}</a>'

    def more(self, key, title=None):
        return self.link(key, title, "more", after=icon("arrow"))

    def inline(self, text):
        chunks = LINK.split(text)
        parts = []
        for i in range(0, len(chunks), 3):
            parts.append(re.sub(r"`([^`]+)`", r"<code>\1</code>", escape(chunks[i])))
            if i + 2 < len(chunks):
                parts.append(self.link(chunks[i+2], chunks[i+1]))
        return "".join(parts)

    def json_ld(self):
        crumbs = [("home", LABELS["home"][self.i])]
        if self.key != "home":
            crumbs.append((self.key, LABELS[self.key][self.i]))
        graph = [{"@type": "WebPage", "name": self.title, "description": self.desc,
                  "inLanguage": self.lang, "url": self.canonical},
                 {"@type": "BreadcrumbList", "itemListElement": [
                     {"@type": "ListItem", "position": i, "name": name, "item": url(k, self.lang)}
                     for i, (k, name) in enumerate(crumbs, 1)]}]
        if self.key == "about":
            graph[0].update({"@type": "AboutPage", "mainEntity": {
                "@type": "Person", "name": "Belkis Aslani", "url": self.canonical,
                "sameAs": "https://github.com/BEKO2210"}})
        if self.key == "home":
            graph.append({"@type": "SoftwareApplication", "name": "Ordo", "url": self.canonical,
                          "operatingSystem": "Android 7.0+", "applicationCategory": "UtilitiesApplication",
                          "softwareVersion": self.released, "downloadUrl": PLAY, "description": self.desc,
                          "license": GITHUB + "/blob/main/LICENSE",
                          "offers": {"@type": "Offer", "price": "0", "priceCurrency": "EUR", "url": PLAY}})
        if self.faq:
            graph.append({"@type": "FAQPage", "mainEntity": [
                {"@type": "Question", "name": plain(q),
                 "acceptedAnswer": {"@type": "Answer", "text": plain(a)}} for q, a in self.faq]})
        for video in self.videos:
            name, desc = video[self.lang]
            if self.preview:
                desc = self.release_note(design=video["slug"] not in NEW_CLIPS) + ". " + desc
            path = BASE + "media/proof/" + video["slug"]
            graph.append({"@type": "VideoObject", "name": name, "description": desc,
                          "thumbnailUrl": path + ".webp", "contentUrl": path + ".mp4",
                          "uploadDate": video.get("date", LASTMOD)})
        for slug, steps in self.films.items():
            path = BASE + "media/tests/" + slug
            name = self.heading + " – " + quality.DEVICES[slug]
            graph.append({"@type": "VideoObject", "name": name,
                          "description": " ".join(line[self.lang] for line in steps) or self.desc,
                          "thumbnailUrl": path + ".webp", "contentUrl": path + ".mp4", "uploadDate": LASTMOD})
        return json.dumps({"@context": "https://schema.org", "@graph": graph},
                          ensure_ascii=False, separators=(",", ":")).replace("<", r"\u003c")

    def image_data(self, shot, sizes=None):
        dims = pictures.outputs(self.lang, shot)
        prefix = f"{self.root}media/site/screens/{self.lang}-{shot}-"
        if sizes is None:
            if self.key != "home":
                sizes = "(min-width: 1000px) 288px, (min-width: 760px) 29vw, (min-width: 420px) 256px, 61vw"
            elif shot == "home-dark":
                sizes = "(min-width: 1380px) 253px, (min-width: 760px) 18.4vw, (min-width: 470px) 191px, 40.5vw"
            else:
                sizes = "(min-width: 1380px) 280px, (min-width: 760px) 20.3vw, 41vw"
        # Large layouts and phones requesting desktop mode use wider slots.
        # Eager images share the exact same candidate sizes as their preload.
        sizes = "(min-width: 1500px) 432px, (pointer: coarse) and (min-width: 760px) and (max-aspect-ratio: 11/20) 432px, " + sizes
        return pictures.candidates(prefix, dims, sizes)

    def shot(self, name, style="", eager=False, *, decorative=False):
        sizes = None
        if "inset" in style.split():
            sizes = "(min-width: 621px) 240px, (min-width: 377px) 288px, 77vw"
        src, candidates, sizes, w, h = self.image_data(name, sizes)
        if not eager:
            sizes = "auto, " + sizes
        alt = "" if decorative else escape(ALT[name][self.i])
        loading = 'fetchpriority="high"' if eager else 'loading="lazy" decoding="async"'
        label = self.design_label(name) if "inset" in style.split() else ""
        # Chromium may fetch lazy images thousands of pixels ahead on a tablet.
        postpone = self.key == "home" and not eager and not decorative
        placeholder = ('<source media="(scripting: enabled)" data-defer '
                       'srcset="data:image/gif;base64,R0lGODlhAQABAAD/ACwAAAAAAQABAAACADs=">') if postpone else ""
        ratio = f' style="aspect-ratio:{w}/{h}"' if postpone else ""
        native = pictures.outputs(self.lang, name)[-1][0]
        return (f'<span class="screen {style}" style="--native:{native}px"><picture>{placeholder}'
                f'<source type="image/avif" srcset="{candidates["avif"]}" sizes="{sizes}">'
                f'<img src="{src}.webp" srcset="{candidates["webp"]}" sizes="{sizes}" '
                f'width="{w}" height="{h}" alt="{alt}" {loading}{ratio}></picture>{label}</span>')

    def head(self):
        title = escape(self.title)
        desc = escape(self.desc)
        alt = "\n".join(f'<link rel="alternate" hreflang="{lang}" href="{target}">'
                        for lang, target in alternates(self.key).items())
        preview = f"{BASE}media/site/{self.lang}-{self.key}.jpg"
        # Social cards are separate artwork. Only the Home captures match v1.3.10.
        preview_alt = f"Ordo – {self.heading}"
        image = None
        if self.key == "about":
            preview_alt = PORTRAIT_ALT[self.i]
            image = about.image_data(self)
        elif self.key in SHOTS:
            if self.preview and self.key not in ("home", "alternative"):
                preview_alt += f" ({self.release_note(design=True)})"
            if self.key != "ai":
                image = self.image_data(SHOTS[self.key])
        preload = ""
        if image:
            src, candidates, sizes, _, _ = image
            preload = f'\n<link rel="preload" as="image" type="image/avif" href="{src}.avif" imagesrcset="{candidates["avif"]}" imagesizes="{sizes}" fetchpriority="high">'
        return f'''<!doctype html>
<html lang="{self.lang}">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<meta name="msvalidate.01" content="9EE5BAA098BF9E682F3870DECA601973">
<title>{title}</title>
<meta name="description" content="{desc}">
<link rel="canonical" href="{self.canonical}">
{alt}
<meta name="robots" content="index, follow, max-image-preview:large">
<meta name="color-scheme" content="light dark">
<meta property="og:type" content="website">
<meta property="og:site_name" content="Ordo">
<meta property="og:locale" content="{self.t("de_DE", "en_US")}">
<meta property="og:locale:alternate" content="{self.t("en_US", "de_DE")}">
<meta property="og:url" content="{self.canonical}">
<meta property="og:title" content="{title}">
<meta property="og:description" content="{desc}">
<meta property="og:image" content="{preview}">
<meta property="og:image:width" content="1200">
<meta property="og:image:height" content="630">
<meta property="og:image:alt" content="{escape(preview_alt)}">
<meta name="twitter:card" content="summary_large_image">
<link rel="icon" href="{self.root}icon/play-store-icon.png">
<link rel="apple-touch-icon" href="{self.root}icon/play-store-icon.png">
<link rel="preload" href="{self.root}fonts/geologica-latin.woff2" as="font" type="font/woff2" crossorigin>{preload}
<link rel="stylesheet" href="{self.root}site.css">
<script type="application/ld+json">{self.json_ld()}</script>
<script type="speculationrules">{{"prefetch":[{{"source":"document","where":{{"and":[{{"href_matches":"/ordo/*"}},{{"not":{{"selector_matches":"[href^='#']"}}}}]}},"eagerness":"moderate"}}]}}</script>
<script defer src="{self.root}site.js"></script>
</head>'''

    def path_names(self):
        """What the slim header names behind Ordo: the part of the home page in view, or the page itself."""
        t = self.t
        if self.key != "home":
            return {"": t(*PATH_NAMES[self.key])}
        return {
            t("analyse", "analysis"): t("Speicher", "Storage"),
            t("ki", "ai"): t("KI-Befehle", "AI commands"),
            t("bilder", "photos"): t("Fotos", "Photos"),
            t("musik", "music"): t("Musik", "Music"),
            "video": "Video",
            t("schutz", "protect"): t("Tresor", "Vault"),
            "tests": "Tests",
            t("datenschutz", "privacy"): t("Datenschutz", "Privacy"),
            "guides": t("Ratgeber", "Guides"),
            t("fragen", "faq"): t("Fragen", "FAQ"),
            t("laden", "get"): "",
        }

    def brand(self):
        return self.link("home", "Ordo", "brand", f'<img src="{self.root}icon/play-store-icon.png" alt="" width="44" height="44">')

    def lang_link(self):
        name = self.t("English", "Deutsch")
        lang = self.t("en", "de")
        return f'<a class="lang" href="{self.href(self.key, other=True)}" lang="{lang}" hreflang="{lang}" aria-label="{name}" title="{name}">{icon("globe")}{lang.upper()}</a>'

    def play(self):
        return self.link(PLAY, self.t("Bei Google Play", "Get it on Google Play"), "btn play-btn", icon("play"))

    def topics(self, keys, symbols=True):
        return "\n".join(self.link(k, before=icon(k) if symbols else "") for k in keys)

    def header(self):
        t = self.t
        features = t("Funktionen", "Features")
        guides = t("Ratgeber", "Guides")
        feature_links = self.link("media", t("Dateien & Speicher", "Files & storage"), before=icon("media")) + self.topics(FEATURES)
        guides_links = self.topics((*READING, "tests"))
        extra = self.link("news") + (self.link("proof") if self.show_proof else "")
        faq_target = "" if self.faq else self.href("home")
        faq = f'<a href="{faq_target}{t("#fragen", "#faq")}">{t("Fragen", "FAQ")}</a>'
        return f'''<a href="#{self.skip}" class="skip">{t("Zum Inhalt", "Skip to content")}</a>
<header data-here="{escape(json.dumps(self.path_names(), ensure_ascii=False))}"><div class="wrap bar">
{self.brand()}
<nav class="desktop" aria-label="{t("Hauptmenü", "Main menu")}">
<details name="menu"><summary>{features}{icon("down")}</summary><div class="tray">{feature_links}</div></details>
<details name="menu"><summary>{guides}{icon("down")}</summary><div class="tray">{guides_links}</div></details>
{extra}{faq}
</nav>
{self.lang_link()}
{self.link(PLAY, t("Herunterladen", "Get Ordo"), "btn top-btn", after=icon("out"))}
<details class="mobile"><summary aria-label="{t("Menü", "Menu")}">{icon("menu")}</summary>
<nav class="tray" aria-label="{t("Navigation", "Navigation")}"><strong>{features}</strong>{feature_links}
<strong>{guides}</strong>{guides_links}<div>{extra}{faq}{self.link("about")}</div></nav></details>
</div></header>'''

    def footer(self):
        t = self.t
        note = ""
        if getattr(self, "shows_new_design", False):
            note = t(f"Ein Teil der Bilder zeigt schon das neue Design aus Version {VERSION}. Sie erscheint in Kürze.",
                     f"Some pictures already show the new design of version {VERSION}, coming soon.")
            note = f'<p class="preview-note">{note}</p>'
        return f'''<footer><div class="wrap footer">
<div>{self.brand()}<p>{t("Von Belkis Aslani, auf Basis von Material Files von Hai Zhang.", "By Belkis Aslani, based on Material Files by Hai Zhang.")}</p>
{self.link(GITHUB + "/blob/main/docs/screenshots/CREDITS.md", t("Bild- und Filmnachweise", "Photo and film credits"), "credits")}{note}</div>
<nav aria-label="{t("Funktionen", "Features")}">{self.topics(FEATURES, False)}</nav>
<nav aria-label="{t("Ratgeber", "Guides")}">{self.topics((*READING, "tests"), False)}</nav>
<nav aria-label="Ordo">{self.link("news")}{self.link("proof") if self.show_proof else ""}{self.link("about")}{self.link(GITHUB + "/discussions", t("Fragen und Wünsche", "Questions and wishes"))}{self.link(GITHUB, "GitHub")}{self.link("privacy")}{self.link("imprint")}{self.lang_link()}</nav>
</div></footer>'''

    def download(self):
        return f'''<section class="download" id="{self.t("laden","get")}"><div class="wrap">
<div><h2>{self.t("Hol dir Ordo.", "Get Ordo.")}</h2><p>{self.t("Kostenlos ab Android 7.0. Ohne Werbung und Tracking.", "Free for Android 7.0 and up. No ads or tracking.")}</p></div>
{self.play()}</div></section>'''

    def questions(self):
        faq = "\n".join(f'<details><summary>{escape(q)}{icon("down")}</summary><p>{self.inline(a)}</p></details>'
                        for q, a in self.faq)
        return f'''<section id="{self.t("fragen","faq")}" class="faq wrap"><h2>{self.t("Häufige Fragen", "Common questions")}</h2><div>{faq}</div></section>'''

    def clips(self):
        if not self.videos:
            return ""
        heading = (f'<h1>{self.heading}</h1>' if self.key == "proof" else
                   f'<h2>{self.link("proof", after=icon("arrow"))}</h2>')
        clips = []
        for v in self.videos:
            title, desc = v[self.lang]
            label = self.release_label() if v["slug"] in NEW_CLIPS else self.design_label()
            base = f'{self.root}media/proof/{v["slug"]}'
            title_tag = "h2" if self.key == "proof" else "h3"
            link = self.more(v["area"]) if self.key == "proof" else ""
            clips.append(f'''<article id="{v["slug"]}"><video controls playsinline muted preload="none" width="540" height="1170" poster="{base}.webp" src="{base}.mp4" aria-label="{escape(title)}"></video>
<{title_tag}>{escape(title)}</{title_tag}>{label}<p>{escape(desc)}</p>{link}</article>''')
        return f'<section class="clips wrap">{heading}<div>{"".join(clips)}</div></section>'

    def comparison(self, rows):
        head = "".join(f'<th scope="col">{escape(h)}</th>' for h in rows[0])
        body = []
        for first, *rest in rows[1:]:
            cols = "".join(f'<td data-label="{escape(h)}">{self.inline(self.copy(text))}</td>'
                           for h, text in zip(rows[0][1:], rest))
            body.append(f'<tr><th scope="row">{self.inline(first)}</th>{cols}</tr>')
        return f'<table><thead><tr>{head}</tr></thead><tbody>{"".join(body)}</tbody></table>'

    def article(self):
        data = ARTICLES[self.key][self.lang]
        toc, blocks = [], []
        ids = FRAGMENTS.get(self.key, ("", ""))[self.i].split()
        for i, (title, paragraphs) in enumerate(data["sections"]):
            anchor = ids[i] if i < len(ids) else f"part-{i+1}"
            label = self.release_label() if i in data.get("new_sections", ()) else ""
            toc.append(self.link("#" + anchor, title, after=" " + label if label else ""))
            body = "\n".join(f"<p>{self.inline(text)}</p>" for p in paragraphs if (text := self.copy(p)))
            if i == 0 and data.get("table"):
                body += self.comparison(data["table"])
            if self.key == "alternative" and i == 1:
                body = f'<span id="{self.t("passt-nicht","not-fits")}"></span>' + body
            if self.key == "offline" and i == 3:
                body = f'<span id="{self.t("grenzen","limits")}"></span>' + body
            body = section_visual(self, i, body)
            blocks.append(f'<section id="{anchor}">{label}<h2>{escape(title)}</h2>\n{body}</section>')
        toc.append(self.link(self.t("#fragen", "#faq"), self.t("Häufige Fragen", "Common questions")))
        if self.key == "ai":
            hero = f'<div class="simulation">{commands(bool(self.i))}{self.design_label()}</div>'
        else:
            hero = (f'<div class="sample"><div class="phone-window">{self.shot(SHOTS[self.key], eager=True)}</div>'
                    f'{self.design_label(SHOTS[self.key])}</div>')
        studio = ""
        if self.key == "gallery":
            target = self.t("werkzeuge", "tools")
            heading = self.t("KI und Retusche auf dem Handy", "AI and touch-ups on your phone")
            studio = (portrait(self) + f'<section class="workbench wrap" id="{target}"><h2>{heading}</h2>'
                      f'{edit_tools(bool(self.i), self.preview)}</section>')
            toc.insert(0, self.link("#" + target, heading))
        next_keys = FEATURES if self.key in FEATURES else READING
        more = "".join(self.more(k) for k in next_keys if k not in (self.key, NEXT[self.key][0]))
        return f'''<section class="article-top {self.key}" id="{self.t("lizenz", "licence") if self.key=="private" else "intro"}"><div class="wrap">
<div><h1>{escape(self.heading)}</h1><p>{self.inline(data["intro"])}</p>{self.play()}</div>
{hero}</div></section>
{studio}
<div class="wrap reading"><nav aria-label="{self.t("Inhalt","Contents")}">{"".join(toc)}</nav>
<article class="prose">{"".join(blocks)}</article></div>
{self.clips()}
{read_next(self)}
{self.questions()}
<nav class="wrap related" aria-label="{self.t("Weiterlesen", "Read next")}">{more}</nav>'''

    def body(self):
        if self.key == "home":
            return home(self)
        if self.key == "about":
            return about.page(self)
        if self.key in ("privacy", "imprint"):
            return '<article class="wrap prose legal">' + legal.content(self.lang, self.key) + '</article>'
        if self.key == "tests":
            return quality.testing_page(self)
        if self.key == "proof":
            return self.clips()
        if self.key == "news":
            history = (HERE / f"releases-{self.lang}.html").read_text(encoding="utf-8")
            start, latest = history.split("<!-- 1.4.0 -->")
            latest, earlier = latest.split("<!-- 1.3.10 -->")
            if self.preview:
                lead = self.t("In Version 1.3.10 entscheidest du, ob du das bearbeitete Foto oder das Original teilst. Auch bei mehreren Bildern reicht eine Auswahl.",
                              "In version 1.3.10 you choose whether to share edited photos or originals. One choice covers the whole selection.")
            else:
                earlier = latest + earlier
                lead = self.t("Version 1.4.0 bringt größere Vorschaubilder, einen beweglichen Rahmen für den Zuschnitt und Video-Playlists. Das neue Design findest du unter Einstellungen › Aussehen › Design.",
                              "Version 1.4.0 adds larger previews, a crop frame you can move and video playlists. Switch to the new design in Settings › Appearance › Design.")
            history = start + earlier.replace("<li>", '<li class="now">', 1)
            return f'''<section class="article-top news"><div class="wrap">
<div><h1>{self.heading}</h1><p>{lead}</p>{self.more("gallery")}</div>
<div class="sample"><div class="phone-window">{self.shot("appearance", eager=True)}</div>{self.design_label()}</div></div></section>
<div class="wrap releases">{history}</div>'''
        return self.article()

    def render(self):
        return f'''{self.head()}
<body>
{self.header()}
<main id="{self.skip}">
{self.body()}
{"" if self.key in ("about", "privacy", "imprint") else self.download()}
</main>
{self.footer()}
</body>
</html>
'''


def outputs(docs, legal_only=False):
    videos = available_videos(docs)
    sizes = None if legal_only else quality.counts()
    films = {} if legal_only else quality.available_films(docs)
    keys = [k for k in ROUTES if videos or k != "proof"]
    files = {}
    for key in (("privacy", "imprint") if legal_only else keys):
        for lang in LANGS:
            page = Page(key, lang, videos, test_counts=sizes, films=films)
            path = page.path if page.path.endswith(".html") else page.path + "index.html"
            files[path] = page.render()
    if not legal_only:
        files["sitemap.xml"] = sitemap(keys)
        files["llms.txt"] = llms(keys)
        if not videos:
            for path in ROUTES["proof"]:
                files[path] = None  # Remove stale output when the last clip is withdrawn.
    return files


def write_site(check=False, legal_only=False, docs=DOCS):
    files = outputs(docs, legal_only)
    stale = []
    for name, result in files.items():
        path = docs / name
        old = path.read_bytes() if path.is_file() else None
        encoded = result.encode("utf-8") if result is not None else None
        if encoded == old:
            continue
        stale.append(name)
        if not check:
            if result is None:
                path.unlink()
            else:
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_bytes(encoded)
    if check and stale:
        print("Stale output: " + ", ".join(stale), file=sys.stderr)
        return 1
    count = sum(text is not None for text in files.values())
    print(f"{count} files current." if check else f"{len(stale)} files updated.")
    return 0


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true", help="fail without writing if generated files differ")
    args = parser.parse_args()
    if args.check and pictures.export(check=True):
        sys.exit(1)
    sys.exit(write_site(check=args.check))
