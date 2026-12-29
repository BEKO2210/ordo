# SPDX-License-Identifier: GPL-3.0-or-later
"""One picture-editor workbench. Only complete exports from Ordo get a comparison."""

from pathlib import Path

MEDIA = Path(__file__).resolve().parents[2] / "docs/media/edit"

# utils/website/MATERIAL.md. Tap selection needs a separate export from automatic selection.
FILES = {
    "subject": ("subject-before.jpg", "subject-after.webp"),
    "cutout": ("cutout-before.jpg", "cutout-after.webp"),
    "object": ("object-before.jpg", "object-after.jpg", "object-mask.png"),
    "detail": ("detail-small.jpg", "detail-x4.jpg"),
    "auto": ("auto-before.jpg", "auto-after.jpg"),
    "spots": ("spots-before.jpg", "spots-after.jpg"),
}

# A single drawing annotated six ways. It never stands in for an edited photo.
BIRD = '''<svg width="0" height="0" aria-hidden="true"><defs>
<g id="edit-bird">
<path fill="#d2ebff" d="M0 0h400v204H0z"/>
<circle cx="308" cy="72" r="37" fill="#ffb965"/>
<path fill="#8bcabd" d="M0 93 86 41l97 68 66-29 65 21 86-47v90H0z"/>
<path fill="#43999a" d="M0 88q51-4 127 36l108-27 79 16 86-27v68H0z"/>
<path fill="#9ce3d6" d="M0 126h400v78H0z"/>
<path stroke="#e0fff8" stroke-width="4" d="M22 145h34m235-6h73m-49 14h21m-67 30h43m-192 6h50"/>
<path fill="#193659" d="m0 178 297-35-52 12L0 201Zm64 4-55-64 71 60"/>
<path fill="#126c64" d="M36 149Q6 146 0 124q27 3 36 25m11 10q-8-27 10-53 10 29-10 53"/>
<path stroke="#bd481a" stroke-width="5" d="m185 141-6 19m21-20-4 18"/>
<path fill="#17345f" d="m159 104-59 70 95-55 40-57 55 6-67 8Z"/>
<path fill="#ff923e" d="M154 107q15 58 54 35 26-19 4-73Z"/>
<path fill="#1153b2" d="M128 121q26-44 37-52c0-37 47-49 76-5l-33 20-40 24Z"/>
<path fill="#15b9cc" d="M129 114q33-54 70-32l-29 24-61 43Z"/>
<path fill="#1164c6" d="m108 149 64-33 27-34-62 40Z"/>
<path fill="white" d="m189 68 31 16-15 13Z"/>
<path fill="#17345f" d="m184 60 34-10 22 14-50 9Z"/>
<circle cx="210" cy="60" r="7" fill="white"/><circle cx="211" cy="60" r="4"/>
</g></defs></svg>'''

MARKS = {
    "subject": '<path stroke-dasharray="6 6" d="M92 180 106 151 100 149 158 66Q178 0 244 55L298 68 226 83Q245 134 206 151L202 164H170L174 146 164 138Z"/>',
    "cutout": '<g fill="#2056dc" stroke="white"><circle cx="152" cy="111" r="11"/><circle cx="209" cy="62" r="11"/></g><circle cx="209" cy="62" r="19"/>',
    "object": '<path stroke="#ef356e" stroke-width="35" opacity=".8" d="m120 152 77-100-14 66 40-58-18 65"/><circle cx="205" cy="125" r="18" stroke="white"/>',
    "detail": '''<circle cx="206" cy="66" r="52" fill="#1591c3"/>
<path fill="#17345f" stroke="none" d="M159 45h87v28h-17v13h-42V73h-28Z"/>
<path stroke="white" stroke-width="14" stroke-linecap="butt" d="M187 52h14m14 0h14m-42 14h14m14 0h14m-28 14h14"/>
<path stroke="#193659" stroke-width="12" d="m245 105 53 53"/><circle cx="206" cy="66" r="52" stroke="white" stroke-width="6"/>''',
    "auto": '''<path d="M308 19v7m0 92v7m-53-53h7m92 0h7m-90-37 5 5m64 64 5 5m0-74-5 5m-64 64-5 5"/>
<path stroke="white" stroke-width="7" d="M268 156h95m-95 20h95"/><circle fill="#fff" cx="327" cy="156" r="7"/><circle fill="#fff" cx="290" cy="176" r="7"/>''',
    "spots": '''<g fill="#17345f"><circle cx="92" cy="27" r="3"/><circle cx="48" cy="66" r="4"/><circle cx="262" cy="35" r="3"/></g>
<circle cx="48" cy="66" r="14" stroke="white"/><circle cx="48" cy="66" r="22"/>''',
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
    decoding = "sync" if path.name == "subject-after.webp" else "async"
    return (f'<img loading="lazy" decoding="{decoding}" width="{width}" height="{height}" '
            f'src="{src}"{attributes} alt="{alt}">')


def example(tool, en, caption, action, hint):
    """If even the mask is missing, show only the instructions and the drawing."""
    def t(de, english):
        return english if en else de

    paths = [MEDIA / name for name in FILES[tool]]
    if not all(p.is_file() and p.stat().st_size for p in paths):
        return ""
    size = jpeg_size(paths[0])
    if not size or not all(size):
        return ""
    w, h = size
    scale = 4 if tool == "detail" else 1
    if paths[1].suffix == ".jpg" and jpeg_size(paths[1]) != (scale * w, scale * h):
        return ""

    root = ("../" if en else "") + "media/"
    before = t("Vorher", "Before")
    after = t("Nachher", "After")
    original, edited = caption
    image = photo(paths[0], root, w, h, f"{original} ({before})")
    result = photo(paths[1], root, w * scale, h * scale, f"{edited} ({after})")
    control = ""
    options = ""
    photo_tag, target, switch = "div", "", ""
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
         "33 MB", t(("Vollständiges Bild", "Ausgeschnittenes Motiv"), ("Full picture", "Selected cut-out")),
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
         "", t(("Originalfoto", "Foto mit angepasstem Licht und Kontrast"),
               ("Original photo", "Photo with light and contrast adjusted")),
         t("Verbessern", "Improve"), ""),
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
    drawings = False
    for tool, name, text, size, caption, action, hint in tools:
        visual = example(tool, en, caption, action, hint)
        if not visual:
            drawings = True
            visual = f'''<svg class="edit-sketch" viewBox="0 0 400 204" aria-hidden="true"><use href="#edit-bird"/>
<g fill="none" stroke="#17345f" stroke-width="3" stroke-linecap="round" stroke-linejoin="round">{MARKS[tool]}</g></svg>'''
        download = t("Ohne Download", "No download")
        if size:
            download = t("Einmaliger Download von rund ", "One-time download of about ") + size
        panels.append(f'''<label><input type="radio" name="edit-tool" value="{tool}" aria-describedby="about-{tool}"{" checked" if not panels else ""}><span>{name}</span></label>
<div class="edit-panel">{visual}<div id="about-{tool}"><p>{text}</p><small>{download}</small></div></div>''')
    return f'''<div class="edit-tools" data-tools><p>{intro}</p>
{BIRD if drawings else ""}<fieldset><legend>{t("Werkzeug wählen", "Choose a tool")}</legend>
{"".join(panels)}</fieldset></div>'''
