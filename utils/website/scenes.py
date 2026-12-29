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
                f'sizes="(min-width: 760px) 1086px, 94vw" '
                f'width="360" height="480" loading="lazy" decoding="async" draggable="false" alt="{alt}"></picture>')

    heading = t("Mehr Licht fürs Gesicht.", "Light up her face.")
    steps = [
        t("Wähle „Bereich“ und dann „Radialer Verlauf“.", "Under Local, choose Radial gradient.") if p.preview else
        t("Öffne „Nur ein Teil“ und wähle „Kreis“.", "Open “Only a part” and choose Circle."),
        t("Zieh den Kreis um das Gesicht.", "Draw a circle around her face.") if p.preview else
        t("Zieh den Kreis um das Gesicht und tippe auf „Weiter“.", "Fit the circle around her face and tap Next."),
        t("Erhöhe die Belichtung auf +1,6 und gib etwas Wärme dazu.", "Raise the exposure to +1.6 and add a touch of warmth."),
    ]
    brush = t("Mit dem Pinsel bekommen auch Hals, Hemd und Haare etwas Licht.",
              "A few brush strokes brighten her neck, shirt and hair too.")
    settings = t("Ein zweiter Kreis hellt das Gesicht um weitere +0,75 auf. Der Pinsel steht für Hals und Hemd auf +0,95, für die Haare auf +0,55.",
                 "A second circle adds another +0.75 to the face. The brush adds +0.95 to the neck and shirt and +0.55 to the hair.")
    preview = ""
    if p.preview:
        tool = t(
            "Im neuen Design findest du den Kreis unter „Nur ein Teil“.",
            "In the new design, look for Circle under “Only a part”.")
        preview = f"<p>{p.release_label()}{tool}</p>"
    exposure = t("Belichtung", "Exposure")
    return f'''<section class="portrait" data-portrait id="{t('gegenlicht','backlight')}"><div class="exposure">
<div class="lightbox">
<div class="album-strip" aria-hidden="true"></div>
<div class="frame" data-label="{t("Gedrückt halten für das Original", "Hold to see the original")}">
{image("before", t("Porträt am Meer mit dem Gesicht im Schatten", "A seaside portrait with the face in shadow"))}
{image("after", t("Dasselbe Porträt mit aufgehelltem Gesicht", "The same portrait with the face brightened"))}
<svg class="selection" viewBox="0 0 1086 1448" aria-hidden="true">
<g transform="translate(592 434) rotate(-4)" fill="none" stroke="#fff9ed" stroke-width="3">
<ellipse rx="255" ry="413"/><ellipse rx="102" ry="165" stroke-dasharray="6 10" opacity=".42"/>
</g></svg>
</div>
<div class="meter">
<div class="ruler" role="slider" aria-label="{exposure}" aria-valuemin="0" aria-valuemax="1.6" aria-valuenow="1.6" tabindex="0">
<span>{exposure}</span><b>{t("+1,6","+1.6")}</b>
<div aria-hidden="true"><i></i></div></div>
<p class="compare-hint">{t("Skala ziehen · Foto zum Vergleich halten", "Drag the scale · Hold the photo to compare")}</p>
</div>
<i class="touchpoint" aria-hidden="true"></i>
</div>
<div class="recipe">
<h2>{heading}</h2>
<ol>{''.join(f"<li>{s}</li>" for s in steps)}</ol>
<p>{brush}</p>
<details><summary>{t("Alle Einstellungen", "Edit details")}{icon("down")}</summary>
<p>{settings}</p>{preview}
<p>{t("Fiktives Porträt. In Ordo von Hand bearbeitet, ohne KI.", "Fictional portrait. Edited by hand in Ordo, without AI.")}</p></details>
</div></div></section>'''


def storage(p):
    """Illustrative totals and the three largest files of each kind, in MB."""
    t = p.t
    groups = (
        ("video", "Videos", 8, [
            (760, t("Feuerwerk.mp4", "Fireworks.mp4")), (3200, t("Hochzeit.mp4", "Wedding.mp4")),
            (1500, t("Radtour.mp4", "Bike ride.mp4"))]),
        ("gallery", t("Bilder", "Photos"), 5, [
            (82, "Panorama.dng"), (41, t("Alpen.dng", "Alps.dng")), (16, t("Gipfel.jpg", "Summit.jpg"))]),
        ("music", t("Musik", "Music"), 3, [
            (124, t("Konzert.flac", "Concert.flac")), (68, t("Zugabe.flac", "Encore.flac")),
            (32, t("Probe.mp3", "Rehearsal.mp3"))]),
        ("text", t("Texte", "Text"), 1, [
            (61, "Atlas.pdf"), (45, t("Reiseführer.pdf", "Travel guide.pdf")),
            (24, t("Fahrplan.pdf", "Timetable.pdf"))]),
    )

    def amount(mb):
        if mb < 1000:
            return f"{mb} MB"
        return f"{mb / 1000:g} GB".replace(".", t(",", "."))

    stacks = []
    for i, (kind, label, size, files) in enumerate(groups):
        # Move small SVGs independently so a falling slab never repaints the
        # whole tower. Vertical margins are relative to the 120-unit width,
        # translations to each slab's own 70-unit height.
        dx = (30, -15, 15, -30)[i]
        slabs = []
        for j in range(size):
            top = (150 - 21*j) * 100 / 120
            fall = (19*j - 168) * 100 / 70
            slabs.append(f'<svg viewBox="0 150 120 70" aria-hidden="true" '
                         f'style="margin-top:{top:g}%;--fall:{fall:.2f}%;--step:{len(groups)*j+i}%"><use href="#slab"/></svg>')
        items = "".join(f'<li>{name} <span>{amount(mb)}</span></li>' for mb, name in sorted(files, reverse=True))
        stacks.append(f'''<input type="radio" name="stack" id="stack-{kind}" aria-describedby="top-{kind}"{" checked" if not i else ""}>
<label class="tower {kind}" for="stack-{kind}" style="--x:{dx}%">
<svg viewBox="0 0 120 242" aria-hidden="true" style="--step:{i}%">
<path d="M3 199 58 176 117 199 61 227Z" fill="#060d2d" filter="url(#ground)"/></svg>
{"".join(slabs)}
<b>{size} GB</b><span>{label}</span></label>
<ol id="top-{kind}" aria-label="{label}">{items}</ol>''')
    return f'''<figure class="map">
<svg width="0" height="0" aria-hidden="true"><defs>
<filter id="ground" y="-50%" height="200%"><feGaussianBlur stdDeviation="5"/></filter>
<linearGradient id="glaze" x2=".8" y2="1"><stop stop-color="#fff" stop-opacity=".85"/><stop offset="1" stop-color="#fff" stop-opacity=".08"/></linearGradient>
<linearGradient id="edge"><stop stop-color="#fff" stop-opacity=".37"/><stop offset=".46" stop-color="#fff" stop-opacity="0"/>
<stop offset=".5" stop-color="#fff" stop-opacity=".25"/><stop offset=".56" stop-color="#130c34" stop-opacity=".12"/><stop offset="1" stop-color="#100a30" stop-opacity=".45"/></linearGradient>
<g id="slab" fill="currentColor">
<path id="block" d="M5 178Q5 175 10 173L53 155Q60 152 67 155L110 173Q115 175 115 178V193Q115 197 110 199L67 217Q60 220 53 217L10 199Q5 197 5 193Z"/>
<use href="#block" fill="url(#edge)"/>
<path fill="url(#glaze)" stroke="#fff" stroke-opacity=".54" d="M10 173 53 155Q60 152 67 155L110 173Q120 177 110 181L67 199Q60 202 53 199L10 181Q0 177 10 173Z"/>
<path fill="#060d2d" opacity=".2" d="M10 196 53 214Q60 217 67 214L110 196V199L67 217Q60 220 53 217L10 199Z"/>
</g></defs></svg>
<div>{"".join(stacks)}</div>
<figcaption>{t("Wähle einen Stapel für die drei größten Beispieldateien.", "Select a stack to see its three largest sample files.")}</figcaption></figure>'''


def vault(p):
    t = p.t
    names = (t("Reisepass.pdf", "Passport.pdf"), t("Familie.jpg", "Family.jpg"), t("Notizen.txt", "Notes.txt"))
    # Equal-width stand-ins for the illustration, never a biometric request.
    rows = ''.join(f'<span style="--chars:{len(name)}"><b>{name}</b><s aria-hidden="true">{code[:len(name)]}</s></span>'
                   for name, code in zip(names, ("gB9#rKy4mU6zA", "r8nJ2v!XqeS", "wK7iX3%aUQ3")))
    return f'''<figure class="lockbox" data-vault>
<div><div class="documents" id="documents" aria-hidden="true">{rows}</div>
<button type="button" class="fingerprint" disabled aria-expanded="false" aria-controls="documents" aria-labelledby="vault-action">
<span class="door" aria-hidden="true">
<svg viewBox="0 0 64 64" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round">
<circle cx="32" cy="32" r="30" pathLength="1"/>
<path d="M18 22a17 17 0 0 1 28-1M15 34a17 17 0 0 1 .7-7M49 27q1 7-2 14M19 41q2-4 2-10a11 11 0 1 1 22 0q0 10-5 17M23 45q4-6 4-14a5 5 0 0 1 10 0M37 36q-1 8-6 14M32 31q0 10-5 17"/>
</svg></span></button></div>
<figcaption><strong id="vault-action"><span>{t("Zum Öffnen Fingerabdruck gedrückt halten", "Hold the fingerprint to open")}</span><span>{t("Tresor schließen", "Close the vault")}</span></strong>
{t("Ordo verschlüsselt auch die Dateinamen. Die Demo erfasst keine Fingerabdrücke.", "Ordo encrypts file names too. This demo collects no fingerprints.")}</figcaption>
</figure>'''
