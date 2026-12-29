# SPDX-License-Identifier: GPL-3.0-or-later
"""The command sheet, based on CommandSheetFragment and media/edit/ai-sheet-{de,en}.png."""

from html import escape


# Crops of the holiday grid in screenshots/de/new/files.png. The English
# sheet also lists Harbour, the little boat in the same gallery.png.
PHOTOS = {
    "Cabin": "cabin", "Dinner by the lake": "dinner", "Evening market": "market",
    "Harbour": "harbour", "Morning cafe": "cafe", "Mountain lake": "lake",
    "Old town": "town", "Pier": "pier", "Trail": "trail",
    "Abendessen am See": "dinner", "Altstadt": "town", "Bergsee": "lake",
    "Café am Morgen": "cafe", "Ferienhaus": "cabin", "Herbstwald": "woods",
    "Markt am Abend": "market", "Steg": "pier", "Wanderweg": "trail",
}


def examples(en):
    # First five names and total size as shown in the 1.4.0 command sheet.
    # The remaining sentences are in the app's ai_examples.
    photos = ("Cabin", "Dinner by the lake", "Evening market", "Harbour",
              "Morning cafe", "Mountain lake", "Old town", "Pier", "Trail") if en else (
              "Abendessen am See", "Altstadt", "Bergsee", "Café am Morgen", "Ferienhaus",
              "Herbstwald", "Markt am Abend", "Steg", "Wanderweg")
    songs = ("First Light", "Glacier Glow", "Silent Fjord")
    papers = ("Cookbook", "December invoice", "Italy itinerary") if en else (
              "Kochbuch", "Rechnung Dezember", "Reiseplan Italien")
    return (
        ("Photos" if en else "Fotos", "jpg", photos, "Holiday 2026" if en else "Urlaub 2026", "Pictures",
         "Move all photos from Holiday 2026 to Pictures" if en else
         "Verschiebe alle Fotos aus Urlaub 2026 nach Pictures"),
        ("MP3s", "mp3", songs, "Download", "Music",
         "Move all MP3s from Download to Music" if en else "Verschiebe alle MP3s aus Download nach Musik"),
        ("PDFs", "pdf", papers, "Download", "Documents",
         "Copy the PDFs from Download to Documents" if en else "Kopiere die PDFs aus Download nach Dokumente"),
    )


# The folder has a back and a lip so the separate files actually tuck inside.
SYMBOLS = '''<svg width="0" height="0" aria-hidden="true"><defs>
<linearGradient id="cmd-cover" x2=".15" y2="1"><stop stop-color="#8bcaff"/><stop offset=".18" stop-color="#5ca4ff"/><stop offset="1" stop-color="#235df5"/></linearGradient>
<g id="cmd-back"><path fill="#285de1" d="M25 14q0-7 7-7h18q3 0 5 2l6 6h39q7 0 7 7v38H25Z"/>
<rect x="29" y="21" width="74" height="43" rx="5" fill="#aedbff"/></g>
<path id="cmd-front" fill="url(#cmd-cover)" stroke="#94c2ff" d="M20 38q-1-7 6-7h80q7 0 6 7l-6 28q-1 6-7 6H33q-6 0-7-6Z"/>
<g id="cmd-mp3"><rect x="-18" y="-18" width="36" height="36" rx="6" fill="currentColor"/>
<path fill="#352558" d="M-5-8 10-11V6c0 5-9 6-9 1q0-4 6-4v-8l-9 2V9c0 5-9 6-9 1q0-4 6-4Z"/></g>
<g id="cmd-pdf"><path fill="#fff5ed" d="M-16-21H5l10 10v32h-31Z"/><path fill="#ff9681" d="M5-21v10h10Z"/>
<path stroke="#d44f48" stroke-width="3" d="M-10-3H9m-19 6H9m-19 6H2"/></g>
</defs></svg>'''


def transfer(en, ext, names):
    """Lift each file out of its own row, bank above the lip, then drop inside."""
    colors = ("#8ad6ff", "#ffae91", "#70daca")
    tiles = []
    for i, name in enumerate(names):
        row, col = divmod(i, 3)
        x = 22 + 44 * col
        y = 100 + 34 * row if ext == "jpg" else 138
        if ext == "jpg":
            src = ("../" if en else "") + f"media/site/command/{PHOTOS[name]}.webp"
            # HTML images support native lazy loading even inside the SVG.
            tile = ('<foreignObject x="-19" y="-14" width="38" height="28">'
                    f'<img src="{src}" alt="" loading="lazy" width="96" height="72"></foreignObject>')
        else:
            tile = f'<use href="#cmd-{ext}" color="{colors[col]}"/>'
        # The middle column banks alternately left and right.
        bank = col - 1 or (-1 if row % 2 else 1)
        # Leave a narrow edge of each previous row visible behind the next.
        dock = 66 + (col - 1) * (21 - 3 * row)
        depth = 32 + 3 * row
        path = (f"M{x} {y} C{x} {y - 30} {dock + bank * (45 + row * 5)} {-9 - row * 8} "
                f"{dock} 12 Q{dock - bank * 4} 17 {dock} {depth}")
        tiles.append(f'<g transform="translate({x} {y})" style="--curve:path(\'{path}\')">{tile}</g>')
    cards = "".join(tiles)
    originals = cards if ext == "pdf" else ""
    return f'''<svg class="cmd-flight" viewBox="0 0 132 184" aria-hidden="true">
<use class="cmd-back" href="#cmd-back"/>{originals}
<g class="cmd-files">{cards}</g><use class="cmd-lip" href="#cmd-front"/></svg>'''


def preview(en, ext, names, source, target, sentence):
    count = len(names)
    copy = ext == "pdf"
    if en:
        verb = "Copy" if copy else "Move"
        route, summary = f"From {source} to {target}", f"{count} files"
        done = f"{summary} copied" if copy else f"{summary} moved"
        show, undo = f"Show all {count} files", "Undo"
    else:
        verb = "Kopieren" if copy else "Verschieben"
        route, summary = f"Aus {source} nach {target}", f"{count} Dateien"
        done = f"{summary} kopiert" if copy else f"{summary} verschoben"
        show, undo = f"Alle {count} Dateien anzeigen", "Rückgängig"
    if ext == "jpg":
        summary += " · 0.94 MB" if en else " · 0,94 MB"
    kind = ("Pictures" if en else "Bilder") if ext == "jpg" else "." + ext
    files = [f"{escape(name)}.{ext}" for name in names]
    symbol = ('<path d="M7 3h12v14H7zM3 7v14h12" fill="none" stroke="white" stroke-width="2.5"/>' if copy else
              '<path fill="white" d="M4 4h5l2 2h9q2 0 2 2v10q0 2-2 2H4q-2 0-2-2V6q0-2 2-2"/><path stroke="#2755be" stroke-width="2" stroke-linecap="round" fill="none" d="M9 13h6m-2.5-2.5L15 13l-2.5 2.5"/>')
    return f'''<div class="cmd-case cmd-{ext}">
<div class="cmd-sentence"><span>{sentence}</span></div>
<div class="cmd-plan">
<div class="cmd-route"><svg viewBox="0 0 24 24" aria-hidden="true">{symbol}</svg>
<div><b>{verb}</b>{route}</div></div>
<div class="cmd-preview"><div>
<span class="cmd-kind">{kind}</span>
<div class="cmd-info" aria-live="polite"><span>{summary}</span><span>{done}</span></div>
<div class="cmd-list">{"<br>".join(files[:5])}</div></div>
{transfer(en, ext, names)}</div>
<button type="button" popovertarget="cmd-{ext}-list" aria-haspopup="dialog">{show}</button>
<div class="cmd-dialog" id="cmd-{ext}-list" popover role="dialog" aria-labelledby="cmd-{ext}-heading">
<b id="cmd-{ext}-heading"><span>{source}</span><span>{target}</span> · {summary}</b><div>{"<br>".join(files)}</div>
<button type="button" popovertarget="cmd-{ext}-list" popovertargetaction="hide">{"Close" if en else "Schließen"}</button></div>
<details><summary><span>{verb} ({count})</span><span>↶ {undo}</span></summary></details>
<a href="#demo">{"Change" if en else "Ändern"}</a>
</div></div>'''


def commands(en: bool) -> str:
    """One native radio group per page. The entire demo also works without script."""
    options, panels = [], []
    for i, (label, ext, names, source, target, sentence) in enumerate(examples(en)):
        checked = " checked" if not i else ""
        options.append(f'<label><input type="radio" name="command" value="{i}"{checked} '
                       f'aria-label="{label} – {sentence}"><span>{label}</span></label>')
        panels.append(preview(en, ext, names, source, target, sentence))
    title = "What should Ordo do?" if en else "Was soll Ordo tun?"
    hint = "e.g. MP3s from Download to Music" if en else "z. B. MP3s aus Download nach Musik"
    reading = "Reading your command…" if en else "Ordo liest deinen Befehl …"
    return f'''<div class="commands" data-commands>
<fieldset class="choices" id="demo" tabindex="-1"><legend>{"Demo with sample files" if en else "Demo mit Beispieldateien"}</legend>{"".join(options)}</fieldset>
<div class="cmd-sheet">{SYMBOLS}
<div class="cmd-title">{title}</div>
<div class="cmd-body" data-hint="{hint}" data-reading="{reading}"><svg class="cmd-up" viewBox="0 0 24 24" aria-hidden="true"><path stroke="currentColor" fill="none" stroke-width="2.5" d="M12 22V3m-8 8 8-8 8 8"/></svg>{"".join(panels)}</div>
</div></div>'''
