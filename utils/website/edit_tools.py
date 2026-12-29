# SPDX-License-Identifier: GPL-3.0-or-later
"""One picture-editor workbench. Only complete exports from Ordo get a comparison."""

import json
from math import atan2, degrees
from pathlib import Path

from .icons import icon

MEDIA = Path(__file__).resolve().parents[2] / "docs/media/edit"

# utils/website/MATERIAL.md. Tap selection needs a separate export from automatic selection.
FILES = {
    "subject": ("subject-before.jpg", "subject-after.webp"),
    "cutout": ("tap-original.jpg", "tap-cut.png", "tap-points.json"),
    "object": ("object-before.jpg", "object-after.jpg", "object-mask.png"),
    "detail": ("detail-small.jpg", "detail-x4.jpg"),
    "auto": ("auto-before.jpg", "auto-after.jpg"),
    "spots": ("spots-before.jpg", "spots-after.jpg"),
}


def jpeg_size(path):
    """Read the frame size, including for the variable-size ×4 example."""
    with path.open("rb") as f:
        if f.read(2) != b"\xff\xd8":
            return None
        while f.read(1) == b"\xff":
            marker = f.read(1)
            length = int.from_bytes(f.read(2), "big")
            if length < 2:
                break
            if marker in (b"\xc0", b"\xc1", b"\xc2"):
                frame = f.read(5)
                if len(frame) == 5:
                    return int.from_bytes(frame[3:], "big"), int.from_bytes(frame[1:3], "big")
                break
            f.seek(length - 2, 1)
    return None


def photo(path, root, width, height, alt):
    """Keep the kingfisher at native resolution on both sides of the loupe."""
    src = root + "edit/" + path.name
    attributes = ""
    if path.suffix == ".jpg":
        widths = (width,) if path.stem.startswith("detail-") else (
            (360, 720, width) if width < height else (480, 960, width))
        variants = [MEDIA.parent / "site" / f"{path.stem}-{w}.webp" for w in widths]
        if all(v.is_file() and v.stat().st_size for v in variants):
            src = root + "site/" + variants[0].name
            if len(widths) > 1:
                options = ", ".join(f"{root}site/{v.name} {w}w" for v, w in zip(variants, widths))
                sizes = "336px" if width < height else "(max-width: 678px) 88vw, 597px"
                attributes = f' srcset="{options}" sizes="auto, {sizes}" data-width="{width}"'
                height = round(height * widths[0] / width)
                width = widths[0]
    # Keep the outline in the same frame as the receding woodland photo.
    decoding = "sync" if path.name in ("subject-after.webp", "tap-cut.png") else "async"
    return (f'<img loading="lazy" decoding="{decoding}" width="{width}" height="{height}" '
            f'src="{src}"{attributes} alt="{alt}">')


def read_taps(paths, w, h):
    """Keep the original coordinates and alpha channel in the same frame."""
    with paths[1].open("rb") as png:
        header = png.read(26)
    if (header[:16] != b"\x89PNG\r\n\x1a\n\x00\x00\x00\rIHDR" or len(header) < 26
            or int.from_bytes(header[16:20], "big") != w or int.from_bytes(header[20:24], "big") != h
            or header[25] not in (4, 6)):
        return None
    try:
        data = json.loads(paths[2].read_text(encoding="utf-8"))
        if isinstance(data, dict):
            data = data.get("points", data.get("taps"))
        points = [(p["x"], p["y"]) if isinstance(p, dict) else tuple(p) for p in data]
        first, second = points
        if first == second or not all(type(v) in (float, int) and 0 <= v <= 1 for x, y in points for v in (x, y)):
            return None
    except (KeyError, ValueError, TypeError):
        return None
    return points


def pair_size(paths, scale=1):
    if not all(p.is_file() and p.stat().st_size for p in paths):
        return None
    size = jpeg_size(paths[0])
    if not size or not all(size):
        return None
    w, h = size
    if paths[1].suffix == ".jpg" and jpeg_size(paths[1]) != (scale * w, scale * h):
        return None
    return size


def tap_example(t, w, h, image, result, points):
    # Split the light between taps at their perpendicular bisector in photo
    # pixels. The alpha in Ordo's export supplies the entire subject contour.
    (x, y), (a, b) = points
    dx, dy = (a - x) * w, (b - y) * h
    angle = degrees(atan2(dx, -dy))
    middle = 50 + 50 * ((a + x - 1) * w * dx + (b + y - 1) * h * dy) / (w * abs(dx) + h * abs(dy))
    light = f"linear-gradient({angle:.3f}deg, black {middle - 5:.2f}%, transparent {middle + 5:.2f}%)"
    targets = "".join(
        f'<label class="tap-spot" for="tap-{i}" aria-hidden="true" style="left:{px:.4%};top:{py:.4%}"></label>'
        for i, (px, py) in enumerate(points, 1))
    steps = "".join(
        f'<label><input type="radio" name="tap-step" id="tap-{i}"{" checked" if not i else ""}><span>{label}</span></label>'
        for i, label in enumerate(("Original", t("1. Tipp", "First tap"), t("2. Tipp", "Second tap"))))
    return f'''<div class="edit-pair" data-edit="cutout">
<div class="edit-photos" style="--ratio:{w/h:.5f}">{image}{result}
<span class="tap-light" aria-hidden="true" style="--split:{light}">{result}</span>{targets}</div>
<div class="tap-steps" role="group" aria-label="{t("Auswahl", "Selection")}">{steps}</div>
<small>{t("Tippe nacheinander auf die beiden Markierungen.", "Tap the two markers in turn.")}</small></div>'''


def example(tool, en, caption, action, hint):
    """Render a complete comparison or leave the instructions on their own."""
    def t(de, english):
        return english if en else de

    names = FILES[tool]
    paths = [MEDIA / name for name in names]
    scale = 4 if tool == "detail" else 1
    size = pair_size(paths, scale)
    if not size:
        return ""
    w, h = size

    root = ("../" if en else "") + "media/"
    before = t("Vorher", "Before")
    after = t("Nachher", "After")
    original, edited = caption
    image = photo(paths[0], root, w, h, f"{original} ({before})")
    result = photo(paths[1], root, w * scale, h * scale, f"{edited} ({after})")
    control = ""
    options = ""
    photo_tag, target, switch = "div", "", ""
    if tool == "cutout":
        points = read_taps(paths, w, h)
        if not points:
            return ""
        return tap_example(t, w, h, image, result, points)
    if tool == "auto":
        hold = t("Foto gedrückt halten, um das Original zu sehen.", "Hold the photo to see the original.")
        control = f'<button type="button" class="edit-hold" aria-label="{hold}"></button>'
        options = f'<small>{hold}</small>'
    if tool == "subject":
        # A tap on the photo or on its caption operates the same native control.
        photo_tag, target, switch = "label", ' for="subject-switch"', ' id="subject-switch"'
        grounds = (("sand", "Sand"), ("sea", t("Petrol", "Teal")), ("clear", "Transparent"))
        choices = "".join(
            f'<label><input type="radio" name="ground" value="{value}"{" checked" if value == "sand" else ""}>'
            f'<span>{label}</span></label>' for value, label in grounds)
        options = f'''<small>{t("Probiere drei Hintergründe aus.", "Try three backgrounds.")}</small>
<div class="grounds" role="group" aria-label="{t("Hintergrund der Vorschau", "Preview background")}">{choices}</div>'''
    if hint:
        mask = f' style="mask-image:url({root}edit/{paths[2].name})"' if tool == "object" else ""
        keys = t("Pfeiltasten zum Bewegen, Leertaste zum Anwenden.", "Use arrow keys to move and Space to apply.")
        surface = f'<canvas aria-hidden="true"{mask}></canvas><span></span>'
        if tool == "detail":
            keys = t("Pfeiltasten zum Bewegen, Leertaste zum Zentrieren.", "Use arrow keys to move and Space to centre.")
            surface = '<span class="loupe" aria-hidden="true"></span>'
        control = f'<button hidden type="button" aria-label="{hint} {keys}">{surface}</button>'
    return f'''<div class="edit-pair" data-edit="{tool}">
<{photo_tag} class="edit-photos"{target} style="--ratio:{w/h:.5f}">{image}{result}{control}</{photo_tag}>
<label><input type="checkbox"{switch}><span>{action}</span><span>{t("Original zeigen", "Show original")}</span></label>{options}
{f'<small hidden>{hint}</small>' if hint else ""}</div>'''


def edit_tools(en: bool, preview: bool = False) -> str:
    def t(de, english):
        return english if en else de

    # Until 1.4.0, Auto belongs to Light and Heal is on the main toolbar.
    background = t("Motiv finden", "Find subject") if preview else t("Hintergrund entfernen", "Remove background")
    cutout = t("Antippen", "Tap to select") if preview else t("Ausschneiden", "Cut out")
    auto = "Auto" if preview else t("Automatisch verbessern", "Improve automatically")
    spots = t("Heilen", "Heal") if preview else t("Flecken weg", "Remove spots")
    light = t("Tippe unter „Licht“ auf „Auto“.", "Under Light, tap Auto.") if preview else t(
        "Tippe auf „Automatisch verbessern“.", "Tap Improve automatically.")
    heal = t("Male über einen Staubfleck.", "Paint over a speck of dust.") if preview else t(
        "Tippe auf einen Staubfleck.", "Tap a speck of dust.")

    # Decimal MB rounded from the files listed in ImageAiModel.kt.
    tools = [
        ("subject", background,
         t("Dein Handy erkennt das Hauptmotiv. Tippe auf „Freisteller speichern“ für ein PNG mit transparentem Hintergrund.",
           "Your phone finds the main subject. Tap Save cut-out for a PNG with a transparent background."),
         t("4,6 MB, ab 6 GB Arbeitsspeicher 183 MB", "4.6 MB, or 183 MB with 6 GB of RAM or more"),
         t(("Hund auf einem Waldweg", "Hund vor transparentem Hintergrund"),
           ("Dog on a woodland path", "Dog on a transparent background")),
         t("Hintergrund entfernen", "Remove background"), ""),
        ("cutout", cutout,
         t("Tippe an, was du ausschneiden willst. Mit jedem weiteren Tipp erweitert dein Handy die Auswahl.",
           "Tap what you want to cut out. Your phone adds to the selection with each tap."),
         "33 MB", t(("Hund auf einem Waldweg", "Hund nach den Tipps auf Kopf und Schwanz"),
                    ("Dog on a woodland path", "Dog after tapping its head and tail")),
         t("Ausschneiden", "Cut out"), ""),
        ("object", t("Objekt entfernen", "Remove object"),
         t("Male mit dem Finger über das Objekt und tippe auf „Entfernen“. Dein Handy füllt die Stelle passend zur Umgebung.",
           "Paint over the object with your finger and tap Remove. Your phone fills the gap to match its surroundings."),
         t("14 MB, für „Beste Qualität“ ab 8 GB Arbeitsspeicher 104 MB", "14 MB, or 104 MB for Best quality on phones with at least 8 GB of RAM"),
         t(("Strand mit orangefarbenem Kegel und blauer Tonne", "Strand ohne Kegel und Tonne"),
           ("Beach with an orange cone and blue bin", "Beach without the cone and bin")),
         t("Beides entfernen", "Remove both"),
         t("Übermale den Kegel, die Tonne und ihre Schatten.", "Paint over the cone, the bin and their shadows.")),
        ("detail", t("Vergrößern ×4", "Upscale ×4"),
         t("Wähle „Vergrößern ×4“. Dein Handy berechnet neue Pixel für eine Kopie mit vierfacher Breite und Höhe, bis zu 32 Megapixeln.",
           "Choose Upscale ×4. Your phone calculates new pixels for a copy four times as wide and tall, up to 32 megapixels."),
         t("2,5 MB", "2.5 MB"), t(("Eisvogel", "Vergrößerter Eisvogel"), ("Kingfisher", "Enlarged kingfisher")),
         t("Ganzes Ergebnis", "Full result"),
         t("Bewege die Lupe. Links siehst du das Original, rechts die Kopie.", "Move the lens. The original is on the left, the copy on the right.")),
        ("auto", auto,
         light + t(" Dein Handy misst die Helligkeit im Foto und passt Licht und Kontrast zusammen an.",
           " Your phone checks the brightness of your photo and adjusts light and contrast together."),
         "", t(("Eisvogel auf einem Ast", "Eisvogel nach der automatischen Korrektur von Licht und Kontrast"),
               ("Kingfisher on a branch", "Kingfisher after automatic light and contrast adjustment")),
         "Auto", ""),
        ("spots", spots,
         heal + t(" Dein Handy ersetzt ihn durch Farben und Strukturen aus der Umgebung.",
           " Your phone covers it with colours and textures from the surrounding area."),
         "", t(("Abendhimmel mit Staubflecken", "Abendhimmel ohne Flecken"),
               ("Evening sky with dust spots", "Evening sky without spots")),
         t("Alle entfernen", "Remove all"),
         t("Tippe auf die sechs Flecken im Himmel.", "Tap the six spots in the sky.")),
    ]
    intro = t("Dein Foto bleibt auf dem Handy. Die ersten vier Werkzeuge findest du im Bildeditor unter „KI“. Sie brauchen ein 64-Bit-Gerät und laufen nach dem einmaligen Download offline.",
              "Your photo stays on your phone. Find the first four tools under AI in the picture editor. They need a 64-bit device and work offline after a one-time download.")
    panels = []
    for tool, name, text, size, caption, action, hint in tools:
        visual = example(tool, en, caption, action, hint)
        download = t("Ohne Download", "No download")
        if size:
            download = t("Einmaliger Download von rund ", "One-time download of about ") + size
        panels.append(f'''<label><input type="radio" name="edit-tool" value="{tool}" aria-describedby="about-{tool}"{" checked" if not panels else ""}><span>{icon(tool)}{name}</span></label>
<div class="edit-panel">{visual}<div id="about-{tool}"><p>{text}</p><small>{download}</small></div></div>''')
    return f'''<div class="edit-tools" data-tools><p>{intro}</p>
<fieldset><legend>{t("Werkzeug wählen", "Choose a tool")}</legend>
{"".join(panels)}</fieldset></div>'''
