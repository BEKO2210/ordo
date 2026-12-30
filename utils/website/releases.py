# SPDX-License-Identifier: GPL-3.0-or-later
"""Keep Play notes when fastlane's default.txt moves on to the next build."""
import json
import re
from datetime import date
from html import escape, unescape
from pathlib import Path

if __package__ == "utils.website":
    from ..readme.generate import gradle
else:
    from readme.generate import gradle

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
PUBLISHED = HERE / "published.json"
LOCALES = {"de": "de-DE", "en": "en-US"}
ENTRY = re.compile(r'<li>\s*<div><h3 class="num">([0-9]+\.[0-9]+\.[0-9]+)</h3>')
SUMMARY = re.compile(r'<p class="sum">([^<]+)</p>')


def app_version():
    return gradle(ROOT)["v"]


def play_notes(lang, version):
    path = ROOT / "fastlane/metadata/android" / LOCALES[lang] / "changelogs/default.txt"
    header, _, text = path.read_text(encoding="utf-8").strip().partition("\n")
    lines = text.splitlines()
    if header.rstrip(":") != f"Ordo {version}" or not lines or not all(
            line.startswith("•") and line[1:].strip() for line in lines):
        raise ValueError(f"{path}: expected Ordo {version} and bullet points")
    return [line[1:].strip() for line in lines]


def archive(lang):
    return HERE / f"releases-{lang}.html"


def number(version):
    return tuple(map(int, version.split(".")))


def prepare(summaries):
    """Snapshot both Play texts before either is replaced by a newer build."""
    version = app_version()
    updates = {}
    for lang, summary in zip(LOCALES, summaries, strict=True):
        path = archive(lang)
        html = path.read_text(encoding="utf-8")
        first = ENTRY.search(html)
        if not first or number(version) <= number(first[1]):
            raise ValueError(f"{path.name}: expected a new version, got {version}")
        if not summary.strip() or len(summary) > 125:
            raise ValueError(f"{lang}: expected a short summary (1–125 characters)")
        bullets = "\n".join(f"        <li>{escape(note)}</li>" for note in play_notes(lang, version))
        entry = f'''<li>
      <div><h3 class="num">{version}</h3><!-- date --></div>
      <div><p class="sum">{escape(summary)}</p>
      <ul>
{bullets}
      </ul></div>
    </li>
    '''
        updates[path] = html[:first.start()] + entry + html[first.start():]
    for path, html in updates.items():
        path.write_text(html, encoding="utf-8")


def news(lang, version):
    """Start at the public entry. Earlier drafts in the file never reach docs."""
    path = archive(lang)
    html = path.read_text(encoding="utf-8")
    entries = list(ENTRY.finditer(html))
    versions = [m[1] for m in entries]
    if versions.count(version) != 1:
        raise ValueError(f"{path.name}: expected one entry for {version}")
    if versions != sorted(set(versions), key=number, reverse=True):
        raise ValueError(f"{path.name}: versions must be unique and newest first")
    index = versions.index(version)
    starts = [m.start() for m in entries] + [len(html)]
    current = html[starts[index]:starts[index + 1]]
    summary = SUMMARY.search(current)
    notes = re.findall(r"<li>([^<]+)</li>", current)
    if not summary or not notes:
        raise ValueError(f"{path.name}: missing summary or notes for {version}")
    # A test build may be skipped when a later version reaches production.
    older = [html[a:b] for a, b in zip(starts[index + 1:], starts[index + 2:])]
    history = html[:starts[0]] + current.replace('<li>', '<li class="now">', 1).replace(summary[0], "", 1)
    history += "".join(block for block in older if "<!-- date -->" not in block)
    return unescape(summary[1]), list(map(unescape, notes)), history


def publication():
    return json.loads(PUBLISHED.read_text(encoding="utf-8"))


def publish(version):
    current = publication()["version"]
    if version == current:
        return
    today = date.today()
    updates = {}
    for lang in LOCALES:
        path = archive(lang)
        _, notes, _ = news(lang, version)
        if number(version) < number(current):
            raise ValueError(f"{version} predates {current}")
        if version == app_version() and notes != play_notes(lang, version):
            raise ValueError(f"{path.name}: notes for {version} differ from Play")
        stamp = today.strftime("%d.%m.%Y") if lang == "de" else today.isoformat()
        heading = f'<h3 class="num">{version}</h3>'
        html = path.read_text(encoding="utf-8")
        updates[path] = html.replace(heading + "<!-- date -->", heading + f'<p class="when">{stamp}</p>')
    for path, html in updates.items():
        path.write_text(html, encoding="utf-8")
    data = {"version": version, "lastmod": today.isoformat()}
    PUBLISHED.write_text(json.dumps(data) + "\n", encoding="utf-8")
