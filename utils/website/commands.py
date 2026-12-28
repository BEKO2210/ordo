# SPDX-License-Identifier: GPL-3.0-or-later
"""The command sheet, based on CommandSheetFragment and media/edit/ai-sheet-{de,en}.png."""

from html import escape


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
<linearGradient id="cmd-cover" x2=".15" y2="1"><stop stop-color="#6fbaff"/><stop offset="1" stop-color="#2360fb"/></linearGradient>
<g id="cmd-back"><path fill="#285de1" d="M197 28q0-7 7-7h20l9 8h39q7 0 7 7v38h-82Z"/>
<path fill="#b0daff" d="M202 36h72v34h-72Z"/>
<path d="M130 51h34m-8-8 8 8-8 8" stroke="#afbfe1" stroke-width="2.6" stroke-linecap="round" fill="none"/></g>
<path id="cmd-front" fill="url(#cmd-cover)" stroke="#94c2ff" d="M192 52q-1-7 6-7h80q7 0 6 7l-6 28q-1 6-7 6h-66q-6 0-7-6Z"/>
<g id="cmd-jpg"><rect x="-16" y="-13" width="32" height="26" rx="3" fill="white"/>
<path fill="currentColor" d="M-14-11h28V9h-28Z"/><circle cx="7" cy="-5" r="3" fill="#ffda79"/>
<path fill="#1d5975" d="m-14 3 8-9 10 11 5-6 5 5v5h-28Z"/></g>
<g id="cmd-mp3"><rect x="-18" y="-18" width="36" height="36" rx="6" fill="currentColor"/>
<path fill="#352558" d="M-5-8 10-11V6c0 5-9 6-9 1q0-4 6-4v-8l-9 2V9c0 5-9 6-9 1q0-4 6-4Z"/></g>
<g id="cmd-pdf"><path fill="#fff5ed" d="M-16-21H5l10 10v32h-31Z"/><path fill="#ff9681" d="M5-21v10h10Z"/>
<path stroke="#d44f48" stroke-width="3" d="M-10-3H9m-19 6H9m-19 6H2"/></g>
</defs></svg>'''


def transfer(ext, count):
    # Each file starts on its own tile. The same CSS transitions run backwards on undo.
    colors = ("#8ad6ff", "#ffae91", "#70daca")
    tiles = []
    for i in range(count):
        x = i % 3 - 1
        y = i // 3 - (1 if count == 9 else 0)
        angle = x * 6 + y * 3
        tiles.append(f'<use href="#cmd-{ext}" color="{colors[(i + y) % 3]}" '
                     f'transform="translate({x * 35} {y * 27}) rotate({angle})"/>')
    cards = "".join(tiles)
    originals = cards if ext == "pdf" else ""
    return f'''<svg class="cmd-flight" viewBox="0 0 292 102" aria-hidden="true">
<use href="#cmd-back"/><g transform="translate(59 51)">{originals}
<g class="cmd-files"><g>{cards}</g></g></g><use class="cmd-lip" href="#cmd-front"/></svg>'''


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
              '<path fill="white" d="M2 4h8l2 2h10v14H2Z"/><path stroke="#3864c7" stroke-width="2" fill="none" d="M8 13h7m-3-3 3 3-3 3"/>')
    return f'''<div class="cmd-case cmd-{ext}">
<div class="cmd-sentence"><span>{sentence}</span></div>
<div class="cmd-plan">
<div class="cmd-route"><svg viewBox="0 0 24 24" aria-hidden="true">{symbol}</svg>
<div><b>{verb}</b>{route}</div></div>
<span class="cmd-kind">{kind}</span>
<div class="cmd-info" aria-live="polite"><span>{summary}</span><span>{done}</span></div>
<div class="cmd-list">{"<br>".join(files[:5])}</div>
<button type="button" popovertarget="cmd-{ext}-list">{show}</button>
<div class="cmd-dialog" id="cmd-{ext}-list" popover>
<b><span>{source}</span><span>{target}</span> · {summary}</b><div>{"<br>".join(files)}</div>
<button type="button" popovertarget="cmd-{ext}-list" popovertargetaction="hide">{"Close" if en else "Schließen"}</button></div>
{transfer(ext, count)}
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
