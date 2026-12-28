"""Ordo demonstrations. Keep the source photos, even without motion or scripting."""

from pathlib import Path

from .icons import icon


MEDIA = Path(__file__).resolve().parents[2] / "docs" / "media"
WIDTHS = (360, 720, 1086)


def portrait(p, media=MEDIA):
    t = p.t
    for side in ("before", "after"):
        files = [media / "edit" / f"face-{side}.jpg"]
        files.extend(media / "site" / f"face-{side}-{w}.webp" for w in WIDTHS)
        if not all(f.is_file() and f.stat().st_size for f in files):
            return ""

    def image(side, alt):
        path = f"{p.root}media/site/face-{side}-"
        candidates = ", ".join(f"{path}{w}.webp {w}w" for w in WIDTHS)
        # Browsers may fetch lazy images several screens ahead. Only defer
        # the source in script-capable browsers, preserving a native fallback.
        return ('<picture><source media="(scripting: enabled)" '
                'srcset="data:image/gif;base64,R0lGODlhAQABAAD/ACwAAAAAAQABAAACADs=">'
                f'<img class="{side}" src="{path}360.webp" srcset="{candidates}" '
                f'sizes="(min-width: 1440px) 750px, (min-width: 760px) 52vw, 100vw" '
                f'width="360" height="480" loading="lazy" decoding="async" draggable="false" alt="{alt}"></picture>')

    heading = t("Mehr Licht fürs Gesicht.", "Sun behind her. Light on her face.")
    steps = [
        t("Wähle „Nur ein Teil“ und dann „Kreis“.",
          "Open Only a part and choose Circle."),
        t("Lege den Kreis über das Gesicht und tippe auf „Weiter“.",
          "Fit the circle around the face and tap Next."),
        t("Stelle die Belichtung auf +1,6 und gib etwas Wärme dazu.",
          "Set exposure to +1.6 and add a little warmth."),
        t("Füge über „Weiteren Bereich“ einen zweiten Kreis mit +0,75 hinzu.",
          "Choose Another area and add a second circle at +0.75."),
        t("Helle mit dem Pinsel Hals und Hemd um +0,95 auf, dann die Haare um +0,55.",
          "Brush over the neck and shirt at +0.95, then the hair at +0.55."),
    ]
    label, more = p.design_label(), ""
    if p.key == "home":
        # What one does, in words of both designs; the photo page has every value.
        steps = [
            t("Leg einen Kreis über das Gesicht.", "Put a circle on her face."),
            t("Dreh das Licht hoch. Himmel und Meer bleiben, wie sie sind.", "Turn up the light. Sky and sea stay as they are."),
            t("Geh mit dem Pinsel über Hals und Haare.", "Brush a little light over her neck and hair."),
        ]
        label = ""
        more = (f'<a class="more" href="{p.href("gallery")}#{t("gegenlicht", "backlight")}">'
                f'{t("Alle Schritte ansehen", "See every step")}{icon("arrow")}</a>')
    return f'''<section class="portrait" id="{t('gegenlicht','backlight')}"><div class="exposure">
<div class="lightbox" data-portrait>
<div class="frame" data-label="{t("Anteil des bearbeiteten Fotos", "Amount of edited photo visible")}">
{image("before", t("Porträt am Meer mit dem Gesicht im Schatten", "A seaside portrait with the face in shadow"))}
{image("after", t("Dasselbe Porträt mit aufgehelltem Gesicht", "The same portrait with the face brightened"))}
<svg class="selection" viewBox="0 0 1086 1448" aria-hidden="true">
<g transform="translate(592 434) rotate(-4)" fill="none" stroke="white" stroke-width="3">
<ellipse rx="255" ry="413" pathLength="1"/>
<ellipse rx="102" ry="165" stroke-dasharray="7 7"/>
<path d="M0 413V0H255"/>
<g fill="white"><circle r="8"/><circle cx="255" r="10"/><circle cy="413" r="10"/></g>
</g></svg>
<span class="divider" aria-hidden="true">{icon("alternative")}</span>
</div>
<div class="contrast"><button type="button" class="hold" title="{t("Gedrückt halten", "Press and hold")}">{t("Vorher gedrückt halten","Hold for before")}</button>
<button type="button" class="split" hidden>{t("Vergleichen","Compare")}</button></div>
</div>
<div class="recipe">
{label}
<h2>{heading}</h2>
<ol>{''.join(f"<li>{s}</li>" for s in steps)}</ol>
<p>{t("Fiktives Porträt. In Ordo von Hand bearbeitet, ohne KI.", "Fictional portrait. Edited by hand in Ordo, without AI.")}</p>
{more}
</div></div></section>'''


def storage(p):
    """A fixed example, with four stacks that sort by size. No estimate of savings."""
    t = p.t
    groups = (("video", "Videos", 8), ("gallery", t("Bilder", "Photos"), 5),
              ("music", t("Musik", "Music"), 3), ("text", t("Texte", "Text"), 1))
    stacks = []
    count = 0
    for i, (kind, label, size) in enumerate(groups):
        # Start interleaved, then group 1 GB slabs by file type.
        slabs = []
        for j in range(size):
            x = (count % 4 - i) * 120
            y = (j - count // 4) * 22
            slabs.append(f'<use href="#slab" y="{-22*j}" style="--x:{x}px;--y:{y}px"/>')
            count += 1
        stacks.append(f'''<div class="tower {kind}">
<svg viewBox="0 0 120 242" aria-hidden="true">{"".join(slabs)}</svg>
<b>{size} GB</b><span>{label}</span></div>''')
    return f'''<figure class="map">
<svg width="0" height="0" aria-hidden="true"><defs><g id="slab">
<path fill="currentColor" d="M5 178 59 155 115 178V197L59 220 5 197Z"/>
<path fill="#fff" opacity=".27" d="M5 178 59 155 115 178 59 201Z"/>
<path fill="#081133" opacity=".2" d="M59 201 115 178V197L59 220Z"/>
</g></defs></svg>
<div>{"".join(stacks)}</div>
<figcaption>{t("Beispiel für die Speicherbelegung nach Dateityp", "Example of space used by file type")}</figcaption></figure>'''


def vault(p):
    t = p.t
    names = (t("Reisepass.pdf", "Passport.pdf"), t("Familie.jpg", "Family.jpg"), t("Notizen.txt", "Notes.txt"))
    rows = ''.join(f'<span><b>{name}</b><s aria-hidden="true">{encoded}</s></span>'
                   for name, encoded in zip(names, ("gB9#rKy4mU6z", "r8nJ2v!XqeS", "wK7iX3%aUQ")))
    return f'''<figure class="lockbox">
<div><div class="documents">{rows}</div>
<svg viewBox="0 0 120 142" aria-hidden="true">
<path d="M27 81V42a33 33 0 0 1 66 0v39" stroke="#88f1d8" stroke-width="13" fill="none"/>
<rect x="4" y="56" width="112" height="82" rx="18" fill="#24c69f"/>
<path d="M4 74q0-18 18-18h76q18 0 18 18v4H4" fill="#65e5c7"/>
<circle cx="60" cy="94" r="10" fill="#073b42"/>
<path d="M60 92v20" stroke="#073b42" stroke-width="9" stroke-linecap="round"/>
</svg></div>
<figcaption>{t("Im gesperrten Tresor sind Namen und Inhalte verschlüsselt.", "When the vault is locked, file names and contents are encrypted.")}</figcaption>
</figure>'''
