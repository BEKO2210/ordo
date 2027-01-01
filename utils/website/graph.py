# SPDX-License-Identifier: GPL-3.0-or-later
"""The code graph. utils/graph/build.py redraws docs/graph/data.json every day, without regenerating this page."""

from .content import GITHUB

# Same order as AREAS in utils/graph/build.py.
AREAS = (("files", "Dateien", "Files"), ("home", "Startseite & Speicher", "Home & storage"),
         ("images", "Bilder", "Images"), ("music", "Musik & Ton", "Music & sound"), ("video", "Video", "Video"),
         ("documents", "PDF, Text & Archive", "PDF, text & archives"), ("vault", "Tresor", "Vault"),
         ("ai", "KI-Befehle", "AI commands"), ("servers", "Laufwerke & Server", "Drives & servers"),
         ("base", "Gemeinsame Grundlage", "Shared foundation"))


def page(p):
    t = p.t
    chips = "".join(f'<button type="button" aria-pressed="false" data-area="{i}"><i style="--dot:var(--g{i})"></i>'
                    f'{t(de, en).replace("&", "&amp;")}</button>' for i, (_, de, en) in enumerate(AREAS))
    source = GITHUB + "/blob/main/app/src/main/java/"
    return f'''<section class="wrap space code-graph" data-graph="{p.root}graph/data.json" data-source="{source}">
<h1>{p.heading}</h1>
<p class="lead">{t("Jeder Punkt ist eine Datei aus dem Quellcode der App. Eine Linie heißt: Die eine Datei benutzt die andere. Je größer der Punkt, desto mehr Verbindungen hat er.", "Each dot is a file from the app’s source code. A line means that one file uses the other. The bigger the dot, the more connections it has.")}</p>
<p class="graph-count" data-count="{t("{files} Dateien, {edges} Verbindungen. Zuletzt geändert am {date}.", "{files} files, {edges} connections. Last changed on {date}.")}"></p>
<div class="graph-areas" role="group" aria-label="{t("Bereich hervorheben", "Highlight an area")}">{chips}</div>
<form class="graph-search" role="search"><label for="graph-query">{t("Datei suchen", "Find a file")}</label>
<input id="graph-query" type="search" autocomplete="off" spellcheck="false" placeholder="FileListFragment"></form>
<div class="graph-stage">
<canvas role="img" aria-label="{t("Graph der Dateien in Ordo. Über die Suche darüber erreichst du jede Datei auch ohne das Bild.", "Graph of the files in Ordo. The search above reaches every file without the picture.")}"></canvas>
<div class="graph-zoom"><button type="button" data-zoom="1.6" aria-label="{t("Vergrößern", "Zoom in")}">+</button><button type="button" data-zoom="0.625" aria-label="{t("Verkleinern", "Zoom out")}">−</button><button type="button" data-zoom="0">{t("Alles", "All")}</button></div>
</div>
<div class="graph-info" aria-live="polite" data-hint="{t("Tippe auf einen Punkt, um die Datei und ihre Verbindungen zu sehen.", "Tap a dot to see the file and its connections.")}" data-links="{t("Verbunden mit {n} Dateien", "Connected to {n} files")}" data-none="{t("Keine Datei gefunden.", "No file found.")}" data-found="{t("{n} Dateien gefunden", "{n} files found")}" data-open="{t("Auf GitHub lesen", "Read on GitHub")}" data-error="{t("Der Graph konnte nicht geladen werden.", "The graph could not be loaded.")}"><noscript>{t("Für den Graphen braucht diese Seite JavaScript.", "This page needs JavaScript to draw the graph.")}</noscript></div>
<p class="graph-note">{t("Der Graph wird jeden Tag und nach jeder Änderung am Code geprüft und bei Bedarf neu gezeichnet. Er zeigt den Stand der Entwicklung, der schon weiter sein kann als die Version bei Google Play. Die Verbindungen findet", "The graph is checked every day and after every code change, and redrawn when needed. It shows the code in development, which can be ahead of the version on Google Play. Connections are found by")} {p.link("https://github.com/safishamsi/graphify", "Graphify")}{t(", ein freies Programm. Nur was der Quellcode bestätigt, wird gezeigt.", ", a free tool. Only what the source code confirms is shown.")}</p>
{p.more(GITHUB, t("Quellcode auf GitHub", "Read the code on GitHub"))}
</section>'''
