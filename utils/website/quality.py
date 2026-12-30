# SPDX-License-Identifier: GPL-3.0-or-later
"""One point per annotation in the same source files as the README."""
import json
import math
from html import escape
from pathlib import Path

if __package__ == "utils.website":
    from ..readme.generate import test_numbers
else:
    from readme.generate import test_numbers
from .content import GITHUB
from .illustrations import art

ROOT = Path(__file__).resolve().parents[2]
# Match whole package names. Only viewer is split by its immediate subfolder.
GROUPS = (
    ("file filejob fileproperties viewer/extract viewer/saveas viewer/text viewer/pdf",
     "#83baff", ("Dateien", "Files"),
     ("Wird der Platz beim Verschieben knapp, muss das Original erhalten bleiben.",
      "If you run out of space during a move, the original must stay put.")),
    ("analysis filelist home storage",
     "#58def5", ("Start & Ordner", "Home & folders"),
     ("Auch wenn du mehrmals aufs Haus tippst, darf sich die Startseite nur einmal öffnen.",
      "Tapping Home several times should still open just one home screen.")),
    ("backup trash vault",
     "#60efc4", ("Wiederherstellen", "Restoring files"),
     ("Holst du eine Datei zurück, muss eine gleichnamige Datei im Ordner erhalten bleiben.",
      "Restoring a file must leave any file with the same name intact.")),
    ("coil editor gallery viewer/image",
     "#c4ec83", ("Fotos", "Photos"),
     ("Wenn du mehrere Fotos teilst, muss die Reihenfolge stimmen.",
      "When you share several photos, they should stay in the order you chose.")),
    ("player viewer/audio viewer/video",
     "#ffca72", ("Musik & Video", "Music & video"),
     ("Wenn du im Film vorspulst, müssen die Untertitel wieder zum Bild passen.",
      "When you skip ahead in a film, the subtitles should match the picture.")),
    ("documents ftpserver provider",
     "#ff9985", ("Speicher & Netz", "Storage & servers"),
     ("Ist die Anmeldung am Server abgelaufen, darf Ordo sie nicht weiterverwenden.",
      "Once your sign-in expires, Ordo must stop using it to access the server.")),
    ("ai", "#ff9fce", ("KI-Befehle", "AI commands"),
     ("Ein leeres Eingabefeld darf nie als Befehl zum Löschen gelten.",
      "Ordo must never treat an empty message as a request to delete files.")),
    ("about app apps compat crash design docs launcher legal settings terminal testing theme ui util viewer",
     "#beacff", ("Bedienung", "Using Ordo"),
     ("Wir prüfen, ob du Einstellungen über die Suche findest.",
      "We check that you can find settings by searching for them.")),
)


def counts(root=ROOT):
    files = {}
    _, _, _, total = test_numbers(root, by_file=files)
    owners = {}
    for i, (packages, *_) in enumerate(GROUPS):
        for package in packages.split():
            if package in owners:
                raise ValueError(f"Duplicate test package: {package}")
            owners[package] = i
    sizes = [0] * len(GROUPS)
    for path, number in files.items():
        if not number:
            continue
        folder = path.parent.relative_to(root / "app/src/test")
        parts = folder.relative_to(Path(folder.parts[0]) / "me/zhanghai/android/files").parts
        key = "/".join(parts[:2] if parts[:1] == ("viewer",) else parts[:1])
        if key not in owners:
            raise ValueError(f"Unassigned test package: {folder}")
        sizes[owners[key]] += number
    if sum(sizes) != total or not all(sizes):
        raise ValueError(f"Test groups {sizes} do not cover {total} tests")
    return sizes


def arc(radius, angle):
    x, y = radius * math.sin(angle), -radius * math.cos(angle)
    return f"M0-{radius}A{radius} {radius} 0 {int(angle > math.pi)} 1 {x:.2f} {y:.2f}"


def sectors(sizes):
    # Reserve enough angle to tap even the smallest sector. Vary pitch, not
    # dot size. Across the concentric rows, round cumulative counts just once.
    total = sum(sizes)
    rows = range(30, 50)
    row_sum = sum(rows)
    start = 0
    for size, (_, colour, *_) in zip(sizes, GROUPS):
        span = 360 * (.6 * size / total + .4 / len(sizes))
        angle = math.radians(span - 3)
        pitch = round(angle * row_sum / size, 4)
        used = weight = 0
        paths, lengths = [], []
        for r in rows:
            weight += r
            n = round(size * weight / row_sum) - used
            used += n
            lengths.append(str(n))
            # Round line caps turn dashes into dots. End halfway to the
            # next dash, well away from rounding at either endpoint.
            if n:
                paths.append(arc(r, (n - .5) * pitch / r))
        yield (f'<g transform="rotate({start:.4f})" stroke="{colour}" data-rows="{" ".join(lengths)}">'
               f'<path stroke-dasharray=".01 {pitch - .01:.4f}" d="{"".join(paths)}"/>'
               f'<path class="sector" d="{arc(40, math.radians(span))}"/></g>')
        start += span


def test_field(p):
    t = p.t
    sizes = p.test_counts or counts()

    def fmt(n):
        return f"{n:,}".replace(",", t(".", ","))

    number = fmt(sum(sizes))
    home = p.key == "home"
    heading = t("Jeder Punkt ist ein Test.", "Each dot is one test.")
    title = f"<h2>{heading}</h2>" if home else f"<h1>{p.heading}</h1>"
    hint = t("Wähle einen Bereich und sieh, was wir bei jeder Änderung prüfen.",
             "Choose an area to see what we check with every change.")
    if not home:
        hint = heading + " " + hint
    labels = []
    for i, (n, (_, colour, name, guard)) in enumerate(zip(sizes, GROUPS)):
        label = escape(name[p.i])
        labels.append(f'''<label style="--dot:{colour}"><input type="radio" name="group" aria-describedby="guard-{i}"{" checked" if not i else ""}>
<span>{label}</span><b>{fmt(n)}</b></label>
<p id="guard-{i}"><strong aria-hidden="true">{label} · {fmt(n)}</strong> {guard[p.i]}</p>''')
    return f'''<section class="test-scene{" overview" if home else ""}" id="tests"><div class="wrap space">
<div class="test-heading">{title}<p>{hint}</p></div>
<div class="dial"><svg viewBox="-51 -51 102 102" fill="none" stroke-width=".66" stroke-linecap="round" aria-hidden="true">
{"".join(sectors(sizes))}</svg>
<div><strong>{number}</strong>{t("automatische Tests", "automated tests")}</div></div>
<div class="groups" role="radiogroup" aria-label="{t("Tests nach Bereich", "Tests by area")}">{"".join(labels)}</div>
{p.more("tests") if home else ""}
</div></section>'''


DEVICES = {"a15": "Galaxy A15", "s21": "Galaxy S21", "tab": "Galaxy Tab S9"}


def available_films(docs, manifest=Path(__file__).with_name("test-films.json")):
    paths = (docs / "media/tests" / (slug + ext) for slug in DEVICES for ext in (".mp4", ".webp"))
    if not all(path.is_file() and path.stat().st_size for path in paths):
        return {}
    data = json.loads(manifest.read_text(encoding="utf-8"))
    for slug in DEVICES:
        last = 0
        for line in data[slug]:
            start = line["start"]
            if not math.isfinite(start) or start < last or not all(line[k].strip() for k in ("de", "en")):
                raise ValueError(f"Invalid test film cue in {slug}: {line}")
            last = start
    return {slug: data[slug] for slug in DEVICES}


def films(p):
    if not p.films:
        return ""
    t = p.t
    clips = []
    for slug, steps in p.films.items():
        src = p.root + "media/tests/" + slug
        lines = "".join(f'<li data-start="{float(step["start"])}">{escape(step[p.lang])}</li>' for step in steps)
        clips.append(f'''<article><video controls playsinline muted preload="none" poster="{src}.webp" src="{src}.mp4" aria-label="{DEVICES[slug]}"></video>
<div><h3 id="film-{slug}">{DEVICES[slug]}</h3><ol>{lines}</ol>
<button type="button" hidden aria-describedby="film-{slug}" data-play="{t("Abspielen", "Play")}" data-pause="Pause"></button></div></article>''')
    return f'''<section class="wrap space test-films"><h2>{t("So sieht das aus", "What it looks like")}</h2>
<div>{"".join(clips)}</div></section>'''


def testing_page(p):
    t = p.t
    path = (
        ("red", t("Zuerst zeigt ein Test den Fehler. Er wird rot.",
                  "First a test shows the bug. It turns red.")),
        ("green", t("Wir beheben den Fehler. Derselbe Test wird grün.",
                    "We fix the bug. The same test turns green.")),
        ("suite", t("Bei jeder Änderung an der App laufen alle automatischen Tests auf GitHub.",
                    "GitHub runs all the automated tests for every change to the app.")),
        ("devices", t("Testskripte tippen und wischen auf dem Galaxy A15, dem Galaxy S21 und dem Galaxy Tab S9.",
                      "Test scripts tap and swipe on a Galaxy A15, a Galaxy S21 and a Galaxy Tab S9.")),
        ("delivery", t("Erst dann kommt das Update über Google Play zu dir.",
                       "Only then does the update reach you through Google Play.")),
    )
    steps = "".join(f'<li>{art(key)}<p>{sentence}</p></li>' for key, sentence in path)
    stories = (
        ("gallery", t("Nichts mehr zu vergleichen", "Nothing left to compare"),
         t("Nach „Alles zurücksetzen“ im Bildeditor blieb „Vergleichen“ aktiv. Dabei gab es nichts mehr zu vergleichen. Testskripte auf dem S21 und dem Tab S9 fanden den Fehler am 29. Dezember 2026. Wir haben ihn vor der Veröffentlichung behoben.",
           "After “Reset all” in the photo editor, “Compare” stayed active even though there was nothing left to compare. Test scripts on the S21 and Tab S9 caught it on 29 December 2026. We fixed it before release.")),
        ("media", t("Der falsche Ordner", "The wrong folder"),
         t("Eine andere App bat Ordo, einen Ordner zu zeigen. Ordo holte ein altes Fenster mit einem anderen Ordner nach vorn. Ein Testskript auf dem S21 entdeckte das am 29. Dezember 2026. Wir haben den Fehler vor der Veröffentlichung behoben.",
           "Another app asked Ordo to show a folder. Ordo brought an old window to the front with a different folder open. A script on the S21 caught this on 29 December 2026. We fixed it before release.")),
        ("globe", t("Absturz beim Öffnen", "A crash on opening"),
         t("Beim Öffnen von „LAN-Server hinzufügen“ stürzte Ordo im neuen Design ab. Seitdem öffnet ein Test jeden Bildschirm in beiden Designs.",
           "Opening “Add LAN server” in the new design made Ordo crash. We now have a test that opens every screen in both designs.")),
    )
    cases = "".join(f'<article>{art(key)}<h3>{title}</h3><p>{body}</p></article>' for key, title, body in stories)
    report = p.more(GITHUB + "/issues", t("Melde uns einen Fehler auf GitHub.", "Report a bug on GitHub."))
    return f'''{test_field(p)}
<section class="wrap space test-path"><h2>{t("Vom Fehler bis auf dein Handy", "From a bug fix to your phone")}</h2>
<ol>{steps}</ol></section>
{films(p)}
<section class="caught"><div class="wrap space"><h2>{t("Was die Tests entdeckt haben", "What the tests caught")}</h2>
<div>{cases}</div></div></section>
<section class="wrap space limits"><h2>{t("Was bleibt offen?", "What can tests miss?")}</h2>
<div><p>{t("Tests senken das Risiko, aber sie können nicht beweisen, dass es keine Fehler mehr gibt.", "Tests reduce the risk of bugs, but they can’t prove there are none.")}</p>{report}</div></section>'''
