"""Illustrate the exact task in each section. Choices, diagrams and file pairs work offline."""

from html import escape
from math import sin, pi

from .icons import icon
from .illustrations import art, television
from .scenes import storage, vault

# Ten bands, from 31 Hz to 16 kHz, in player/AudioSettings.kt (EqualizerPreset).
PRESETS = {
    "BASS": (7, 6, 5, 3, 1, 0, 0, -1, -1, -1),
    "VOCAL": (-3, -2, -1, 1, 3, 5, 5, 3, 1, -1),
    "TREBLE": (-2, -2, -1, 0, 0, 1, 3, 5, 6, 7),
}


def choices(name, title, labels):
    options = "".join(
        f'<label><input type="radio" name="{name}" value="{i}"{" checked" if not i else ""}><span>{escape(label)}</span></label>'
        for i, label in enumerate(labels))
    return f'<fieldset class="choices"><legend>{escape(title)}</legend>{options}</fieldset>'


def wave(gains):
    """Same phases at every setting. Compress the octaves to fit the drawing."""
    samples = []
    for i in range(185):
        phase = i * 2 * pi / 184
        value = sum(10 ** (db / 20) * sin(freq * phase + j * j)
                    for j, (db, freq) in enumerate(zip(gains, (2, 3, 4, 6, 8, 11, 16, 23, 31, 40))))
        samples.append(f"{3*i} {round(50 - value * 5)}")
    return "M" + " ".join(samples)


def equalizer(p):
    t = p.t
    labels = ("Bass", t("Gesang", "Vocal"), t("Höhen", "Treble"))
    buttons = choices("preset", t("Klangkurven vergleichen", "Compare equalizer presets"), labels)
    curves, waves = [], []
    for name, gains in zip(labels, PRESETS.values()):
        points = [(24 + 56 * i, 105 - 10 * gain) for i, gain in enumerate(gains)]
        line = " ".join(f"{x},{y}" for x, y in points)
        dots = "".join(f'<circle cx="{x}" cy="{y}" r="8"/>' for x, y in points)
        values = ", ".join(map(str, gains))
        curves.append(f'<g class="curve" data-gains="{values}"><title>{name} (dB) {values}</title><polyline points="{line}" fill="none" stroke="currentColor" stroke-width="4"/>{dots}</g>')
        waves.append(f'<path d="{wave(gains)}"/>')
    grid = "".join(f'<path d="M{x} -15v240"/>' for x in range(24, 529, 56))
    play = t("Klangprobe", "Play sample")
    return f'''<div class="equalizer experiment" data-eq>{buttons}
<div class="adjust" data-label="{t("Band mit Links und Rechts wählen, Pegel mit Auf und Ab ändern", "Left and right select a band, up and down adjust its level")}">
<svg viewBox="0 -35 552 280" role="img" aria-label="{t("Zehn Frequenzbänder von tief bis hoch", "Ten frequency bands from low to high")}">
<g stroke="currentColor" opacity=".24">{grid}<path d="M8 105h536" stroke-width="2"/></g>{"".join(curves)}</svg>
</div>
<div class="scale"><span>31 Hz</span><span>1 kHz</span><span>16 kHz</span></div>
<svg class="waves" viewBox="0 0 552 100" aria-label="{t("Schematische Schallwelle", "Illustrative sound wave")}" role="img">{"".join(waves)}</svg>
<div class="audition"><output></output><button type="button" data-play="{play}" data-stop="{t('Stopp', 'Stop')}">{play}</button></div>
<small>{t("Zieh an einem Punkt oder nutze die Pfeiltasten.", "Drag a point or use the arrow keys.")}</small></div>'''


def privacy(p):
    t = p.t
    controls = choices("location", t("Wer sieht den Aufnahmeort?", "Who sees where you took a photo?"),
                       [t("Foto öffnen", "Open photo"), t("Adresse anzeigen", "Show address"),
                        t("Original teilen", "Share original")])
    cases = [
        ("phone", t("Beim Öffnen des lokalen Fotos bleiben die Koordinaten auf deinem Handy.",
                    "When you open a local photo, the coordinates stay on your phone.")),
        ("globe", t("Der Adressdienst erhält die Koordinaten, um den Ort zu ermitteln.",
                    "Your address lookup service gets the coordinates to find the place name.")),
        ("gallery", t("Steht der Ort in der Datei, bekommt ihn die empfangende App mit dem Original.",
                      "If the original file contains a location, the app you share it with gets that location too.")),
    ]
    outputs = "".join(f'<span>{art(symbol)}{note}</span>' for symbol, note in cases)
    return f'<div class="location experiment">{controls}<div class="result" aria-live="polite">{outputs}</div></div>'


def space(p):
    t = p.t
    bars = [(t("Download", "Download"), "2,6", "download-size"),
            (t("Modell und Reserve", "Model and reserve"), "3,1", "model-size"),
            (t("Während der Einrichtung", "During setup"), "5,7", "total-size")]
    return '<figure class="capacity">' + "".join(
        f'<div class="{cls}"><span>{label}</span><b>≈ {t(gb, gb.replace(",", "."))} GB</b></div>'
        for label, gb, cls in bars) + '</figure>'


def files(name, pairs):
    rows = "".join(f'<li>{icon(symbol)}<span>{filename}</span></li>' for symbol, filename in pairs)
    return f'<figure class="tree"><figcaption>{icon("media")}{name}</figcaption><ul>{rows}</ul></figure>'


def journey(steps):
    return '<ol class="journey">' + "".join(
        f'<li>{art(key)}<span>{escape(title)}</span>{icon("arrow") if i < len(steps)-1 else ""}</li>'
        for i, (key, title) in enumerate(steps)) + '</ol>'


def diagram(p, index):
    t = p.t
    # The small diagrams reuse real paths and labels from the adjacent instructions.
    diagrams = {
        ("ai", 3): [("gallery", t("Auswahl prüfen", "Review files")), ("media", t("Ziel prüfen", "Check destination")),
                    ("phone", t("Bestätigen", "Confirm"))],
        ("gallery", 3): [("gallery", t("Auswahl", "Selection")), ("edit", t("Bearbeitet", "Edited")),
                         ("private", t("Standort aus Kopie entfernen", "Remove location from copy"))],
        ("music", 1): [("music", t("Titel wählen", "Select tracks")), ("media", t("Neue Liste", "New playlist")),
                       ("usb", t("Mit Musik sichern", "Back up with tracks"))],
        ("video", 0): [("media", t("Filmordner", "Film folder")), ("phone", t("Lesezeichen", "Bookmark")),
                       ("video", t("Netzwerk", "Network"))],
        ("video", 4): [("video", t("Videos wählen", "Select videos")), ("media", t("Neue Liste", "New playlist")),
                       ("music", t("Als Musik abspielen", "Play as music"))],
        ("ai", 2): [("media", "Download"), ("ai", t("PDFs kopieren", "Copy PDFs")),
                    ("media", t("Dokumente", "Documents"))],
        ("vault", 1): [("vault", t("Tresor wählen", "Select vault")), ("private", t("Passwort setzen", "Set password")),
                       ("usb", t("Auf USB sichern", "Back up to USB"))],
        ("offline", 2): [("phone", "Android"), ("media", t("Modelldatei laden", "Download model")),
                         ("offline", t("Offline nutzen", "Work offline"))],
        ("alternative", 3): [("private", t("Sicherer Ordner", "Safe folder")), ("media", t("Ursprungsordner", "Original folder")),
                             ("vault", t("Ordos Tresor", "Ordo vault"))],
    }
    key = (p.key, index)
    if key in diagrams:
        return journey(diagrams[key])
    if key == ("music", 2):
        stem = t("Abend", "Evening")
        return files(t("Musik", "Music"), [("music", stem + ".mp3"), ("text", stem + ".lrc")])
    if key == ("video", 1):
        stem = t("Alpen", "Alps")
        # Break down the filename in the paragraph, keeping the example selectable.
        return (f'<figure class="episode"><div>{stem}<small>{t("Serie", "Series")}</small></div>'
                f'<div>S01<small>{t("Staffel", "Season")}</small></div>'
                f'<div>E02<small>{t("Folge", "Episode")}</small></div>'
                f'<div>.mkv<small>Format</small></div></figure>')
    if key == ("video", 2):
        return files(t("Filme", "Movies"), [("video", "Film.mkv"), ("text", f"Film.{p.lang}.srt")])
    if key == ("private", 4):
        return files("app/src/main", [("text", "AndroidManifest.xml"), ("media", "java/me/zhanghai/android/files")])
    if key == ("media", 4):
        return files(t("Fotos.zip", "Photos.zip"), [("gallery", t("Strand.jpg", "Beach.jpg")),
                    ("gallery", t("Bergsee.jpg", "Lake.jpg"))])
    if key == ("ai", 1):
        return files(t("Letzte Woche · Beispiel", "Last week · Example"), [
            ("text", t("Rechnung.pdf", "Invoice.pdf")), ("text", t("Fahrkarte.pdf", "Train ticket.pdf"))])
    return ""


# Photos are excerpts, leaving the nearby instructions in the normal reading flow.
INSETS = {
    ("gallery", 0): "gallery",
    ("music", 0): "album", ("gallery", 2): "gallery-selection",
    ("ai", 0): "home-dark", ("offline", 3): "files", ("offline", 4): "editor-ai",
    ("private", 3): "backup", ("alternative", 2): "files",
    ("alternative", 1): "editor-local", ("media", 1): "gallery-selection",
}

PANELS = {
    ("vault", 0): vault, ("private", 2): privacy,
    ("media", 0): storage, ("music", 3): equalizer,
    ("video", 3): television, ("private", 1): television,
    ("offline", 1): space, ("media", 2): equalizer, ("media", 3): television,
}


def circled_face(p):
    """The tool on the picture the text speaks of: Ordo's circle on a face, as in the backlight scene."""
    base = f"{p.root}media/site/face-after-"
    alt = p.t("Der Kreis liegt auf dem Gesicht und hellt es auf", "The circle lies on the face and brightens it")
    return (f'<span class="screen inset circled"><img src="{base}360.webp" srcset="{base}360.webp 360w, {base}720.webp 720w, {base}1086.webp 1086w" '
            f'sizes="(min-width: 760px) 300px, 64vw" width="360" height="480" alt="{alt}" loading="lazy" decoding="async">'
            '<svg viewBox="0 0 1086 1448" aria-hidden="true"><g transform="translate(592 434) rotate(-4)" fill="none" stroke="white" stroke-width="4">'
            '<ellipse rx="255" ry="413"/><ellipse rx="102" ry="165" stroke-dasharray="8 12" opacity=".42"/>'
            '</g></svg></span>')


def section_visual(p, index, body):
    key = (p.key, index)
    if key == ("gallery", 1):
        return circled_face(p) + body
    if key == ("vault", 2):
        return p.shot("backup", "inset inset-restore") + body
    if key == ("offline", 0):
        both = p.t("Mindestens 10 GB RAM", "At least 10 GB RAM")
        return body + f'<div class="chip">{art("offline")}<span>Arm64 · Armv8.2 Dot Product<br>{both}</span></div>'
    if key in INSETS:
        name = INSETS[key]
        return p.shot(name, f"inset inset-{name}") + body
    if key in PANELS:
        return body + PANELS[key](p)
    return body + diagram(p, index)
