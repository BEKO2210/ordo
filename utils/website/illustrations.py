"""Small illustrations for chapter links and diagrams, rendered inline in the static HTML."""

from .content import FEATURES, LABELS, READING, SHOTS
from .icons import icon

# Flat shapes from the same folder and paper vocabulary as the cover.
FOLDER = '''<path fill="#1853df" d="M7 56V18q0-6 7-6h15q3 0 8 7h30q7 0 7 6v31Z"/>
<rect fill="#d0e6ff" x="14" y="23" width="54" height="28" rx="3"/>
<path fill="#4a93ff" d="M7 57 4 34q-1-6 6-6h62q6 0 5 6l-4 23q-1 5-7 5H14q-6 0-7-5"/>'''
ART = {
    "globe": '''<circle cx="40" cy="35" r="31" fill="#2259e6"/>
<g fill="none" stroke="#c1e1ff" stroke-width="3"><ellipse cx="40" cy="35" rx="14" ry="30"/>
<path d="M11 35h58M15 19h50M15 51h50"/></g>''',
    "edit": '''<path d="m13 49-4 16 17-4Z" fill="#ed943b"/><path d="M13 49 55 6l13 13-42 42Z" fill="#7754ec"/>
<path d="M50 11 63 24" stroke="white" stroke-width="4"/>''',
    "gallery": '''<rect x="7" y="6" width="62" height="48" rx="6" fill="#33b68c" transform="rotate(-8 38 30)"/>
<rect x="13" y="15" width="62" height="48" rx="6" fill="#94efdb"/>
<circle cx="31" cy="30" r="6" fill="#08786e"/><path d="m18 57 16-14 6 6 13-21 17 29Z" fill="#08786e"/>''',
    "music": '''<path fill="#f6971f" d="M24 50V16q0-5 5-6l36-6q5-1 5 5v36c0 16-29 17-28 3q1-10 18-11V23l-26 5v24C34 69 5 69 6 56q1-9 18-10Z"/>''',
    "video": '''<rect x="5" y="11" width="70" height="48" rx="10" fill="#bf366a"/>
<path d="M34 22v26l21-13Z" fill="#fff"/><path d="M14 21v28m52 0V21" stroke="#f59cc0" stroke-dasharray="4 8" stroke-width="4"/>''',
    "media": FOLDER + '<path d="M24 39h21m-21 8h32" stroke="white" stroke-width="4"/>',
    "offline": '''<path d="M29 5v60M41 5v60M53 5v60M10 22h62M10 35h62M10 48h62" stroke="#9e8eef" stroke-width="5"/>
<rect x="15" y="9" width="52" height="52" rx="12" fill="#6241d3"/><path fill="#dfd5ff" d="M41 16Q44 32 59 35 44 38 41 54 38 38 23 35 38 32 41 16"/>''',
    "private": '''<path d="M40 3Q51 10 69 11 69 54 40 66 11 54 11 11 29 10 40 3" fill="#4bd8af"/>
<path d="M40 10Q52 16 62 17 61 48 40 58 19 48 18 17 28 16 40 10" fill="#057a70"/>
<path d="m28 33 8 8 16-17" stroke="white" stroke-width="5" fill="none"/>''',
    "alternative": '''<rect x="4" y="8" width="44" height="44" rx="11" fill="#ffc656"/>
<path d="M13 24h24l-8-8m8 8-8 8" stroke="#64380b" stroke-width="4" fill="none"/>
<rect x="32" y="24" width="44" height="42" rx="11" fill="#2259e6"/>
<path d="M66 46H43l8-8m-8 8 8 8" stroke="white" stroke-width="4" fill="none"/>''',
    "ai": '''<path d="m12 60 41-41" stroke="#7754ec" stroke-width="13"/><path d="m49 23 5-5" stroke="#dedaff" stroke-width="8"/>
<path fill="#f3a528" d="M21 2q2 15 16 17-14 3-16 17Q19 22 5 19 19 17 21 2m37 31q2 12 16 15-14 3-16 16-3-13-16-16 13-3 16-15"/>''',
    "vault": '''<rect x="8" y="6" width="64" height="58" rx="10" fill="#55cbb2"/>
<rect x="15" y="13" width="50" height="44" rx="5" fill="#08786e"/>
<circle cx="40" cy="35" r="13" stroke="white" fill="none" stroke-width="4"/>
<path d="m40 34 10-13m-10 13-15-1m15 1 7 14" stroke="white" stroke-width="4"/>''',
    "phone": '''<rect x="20" y="2" width="40" height="66" rx="9" fill="#193478"/>
<rect x="24" y="6" width="32" height="58" rx="6" fill="#7faeff"/>
<path d="M35 10h10m-15 26 7 7 13-16" stroke="#142d6f" fill="none" stroke-width="4"/>''',
    "usb": '''<path fill="#9aafd8" d="M25 4h30v24H25Z"/><path d="M34 11v4m12-4v4" stroke="#203666" stroke-width="5"/>
<rect x="19" y="20" width="42" height="46" rx="8" fill="#2c66e4"/><path d="M35 56h10" stroke="white" stroke-width="5"/>''',
}


def art(key):
    return f'<svg class="art" viewBox="0 0 80 70" width="80" height="70" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">{ART[key]}</svg>'


def film(p, decorative=False):
    alt = "" if decorative else p.t("Szene aus Tears of Steel auf dem Fernseher", "A scene from Tears of Steel on TV")
    path = p.root + "media/site/film-"
    sizes = "96px" if decorative else "(min-width: 760px) 540px, 85vw"
    return f'<img src="{path}380.webp" srcset="{path}252.webp 252w, {path}380.webp 380w" sizes="{sizes}" width="380" height="174" loading="lazy" decoding="async" alt="{alt}">'


def television(p):
    return f'''<div class="casting"><div class="tv">{film(p)}</div>
<div class="handset">{film(p, decorative=True)}</div></div>'''


def thumbnail(p, key):
    if key not in ("gallery", "music", "video"):
        return art(key)
    if key == "video":
        picture = film(p, decorative=True)
    else:
        picture = p.shot(SHOTS[key], decorative=True)
    return f'<span class="print {key}" aria-hidden="true">{picture}</span>'


def directory(p):
    t = p.t
    titles = {
        "media": t("Dateien und Medien verwalten", "Manage files and media"),
        "offline": t("Läuft Offline-KI auf meinem Handy?", "Can my phone run offline AI?"),
        "private": t("Datenschutz und Open Source", "Privacy and open source"),
        "alternative": t("Ordo oder Files by Google?", "Ordo or Files by Google?"),
        "gallery": t("Fotos finden und bearbeiten", "Find and edit photos"),
        "music": t("Musik und Hörbücher hören", "Listen to music and audiobooks"),
        "video": t("Videos auf Handy und TV abspielen", "Watch videos on your phone or TV"),
        "ai": t("Dateien mit KI-Befehlen sortieren", "Sort files with AI commands"),
        "vault": t("Tresor und Sicherung einrichten", "Set up the vault and backups"),
    }
    details = {
        "media": t("Vom USB-Stick bis zum Heimserver", "From USB drives to home servers"),
        "offline": t("Prozessor, Speicher und Download", "Processor, memory and download size"),
        "private": t("Welche Daten das Gerät verlassen", "What leaves your phone and when"),
        "alternative": t("Funktionen vergleichen und wechseln", "Compare features and switch safely"),
    }

    def column(keys, heading):
        rows = []
        for k in keys:
            caption = f'<small>{details[k]}</small>' if k in details else ""
            rows.append(f'<a href="{p.href(k)}">{thumbnail(p, k)}<span>{titles[k]}{caption}</span>{icon("arrow")}</a>')
        return f'<section><h2>{heading}</h2>{"".join(rows)}</section>'

    return f'''<nav class="wrap directory" aria-label="{t("Ordo entdecken","Explore Ordo")}">
{column(READING, t("Ratgeber", "Guides"))}
{column(FEATURES, t("Funktionen", "Features"))}</nav>'''


# The headline describes why the particular destination follows from this page.
NEXT = {
    "gallery": ("vault", "Private Fotos vor dem Handywechsel sichern", "Back up private photos before switching phones"),
    "music": ("video", "Konzertvideos als Musik hören", "Listen to a concert video as music"),
    "video": ("music", "Den Klang für deine Kopfhörer einstellen", "Tune the sound for your headphones"),
    "ai": ("offline", "Was braucht dein Handy für die Offline-KI?", "What does your phone need for offline AI?"),
    "vault": ("private", "Welche Daten verlassen dein Handy?", "What data leaves your phone?"),
    "media": ("gallery", "Eine ganze Fotoserie bearbeiten", "Apply edits to a whole set of photos"),
    "offline": ("ai", "Probiere deinen ersten KI-Befehl aus", "Try your first AI command"),
    "private": ("vault", "Den Tresor einrichten und sichern", "Set up and back up your vault"),
    "alternative": ("media", "Deine Dateien in Ordo wiederfinden", "Find your files in Ordo"),
}


def read_next(p):
    target, de, en = NEXT[p.key]
    if p.key == "music" and p.preview:
        de, en = "Konzertvideos auf dem Fernseher ansehen", "Watch concert videos on your TV"
    label = p.t("KI-Anforderungen", "AI requirements") if target == "offline" else LABELS[target][p.i]
    return f'''<aside class="onward {target}" aria-label="{p.t("Weiterlesen", "Read next")}">
<a class="wrap" href="{p.href(target)}"><div><h2>{p.t(de, en)}</h2>
<span class="more">{label}{icon("arrow")}</span></div>
<div class="sample">{p.shot(SHOTS[target], decorative=True)}{p.design_label(SHOTS[target])}</div></a></aside>'''
