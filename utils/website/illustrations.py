"""Small illustrations for chapter links and diagrams, rendered inline in the static HTML."""

from .content import FEATURES, LABELS, READING, SHOTS
from .icons import icon

# Flat shapes from the same folder and paper vocabulary as the cover.
FOLDER = '''<path fill="#1853df" d="M7 56V18q0-6 7-6h15q3 0 8 7h30q7 0 7 6v31Z"/>
<rect fill="#d0e6ff" x="14" y="23" width="54" height="28" rx="3"/>
<path fill="#4a93ff" d="M7 57 4 34q-1-6 6-6h62q6 0 5 6l-4 23q-1 5-7 5H14q-6 0-7-5"/>'''
ART = {
    "red": FOLDER + '''<circle cx="56" cy="45" r="20" fill="#cc2852"/>
<path d="m49 38 14 14m0-14L49 52" stroke="white" fill="none" stroke-width="5"/>''',
    "green": FOLDER + '''<circle cx="56" cy="45" r="20" fill="#04796a"/>
<path d="m46 45 7 7 13-15" stroke="white" fill="none" stroke-width="5"/>''',
    "suite": '''<rect x="17" y="3" width="56" height="53" rx="8" fill="#ad9df6" transform="rotate(8 45 30)"/>
<rect x="8" y="9" width="56" height="56" rx="8" fill="#6740d0"/>
<path d="M33 24h21M33 38h21M33 52h21" stroke="#dedaff" stroke-width="4"/>
<path d="m16 23 3 3 6-7m-9 21 3 3 6-7m-9 17 3 3 6-7" fill="none" stroke="white" stroke-width="3"/>''',
    "devices": '''<rect x="10" y="4" width="60" height="45" rx="5" fill="#193478"/>
<rect x="14" y="8" width="52" height="37" rx="3" fill="#8ebeff"/>
<g stroke="#193478" stroke-width="3"><rect x="3" y="24" width="21" height="41" rx="4" fill="#68eaca"/>
<rect x="55" y="24" width="22" height="41" rx="4" fill="#ffca72"/></g>
<path d="m31 26 6 6 11-13M9 45l3 3 6-8m43 5 3 3 7-8" stroke="#193478" stroke-width="3" fill="none"/>''',
    "delivery": '''<rect x="11" y="12" width="58" height="54" rx="14" fill="#2056dc"/>
<path d="M28 19v-3a12 12 0 0 1 24 0v3" fill="none" stroke="#78abff" stroke-width="5"/>
<path d="M40 28v21m-10-9 10 10 10-10M28 57h24" stroke="white" fill="none" stroke-width="4"/>''',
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


def film(p):
    """Three original planes. All share the same 16:9 aperture on both devices."""
    path = p.root + "media/site/"
    return (f'<img class="lake" src="{path}alpenglow.svg" width="1600" height="900" loading="lazy" alt="">'
            f'<img class="sail" src="{path}sail.svg" width="330" height="420" loading="lazy" alt="">'
            f'<img class="pines" src="{path}pines.svg" width="1600" height="900" loading="lazy" alt="">')


def television(p):
    t = p.t
    play = t("Abspielen", "Play")
    pause = t("Pause", "Pause")
    cast = t("Übertragung wiederholen", "Replay casting")
    return f'''<figure class="casting" data-cast>
<div class="room">
<div class="floor"></div><div class="spill"><i></i></div>
<div class="furniture">
<div class="console"><div></div><img src="{p.root}media/site/branches.svg" alt="" width="360" height="650" loading="lazy"></div>
<div class="tv"><div class="feature" role="img" aria-label="{t("Ein Segelboot auf einem Bergsee im Abendlicht", "A sailboat on an alpine lake at sunset")}">{film(p)}<i></i><span class="glow"></span></div>
<div class="osd" aria-hidden="true"></div></div></div>
<div class="beam"></div>
<div class="handset">
<div class="remote">
<button type="button" class="recast" aria-label="{cast}" title="{cast}"><svg viewBox="0 0 24 24" aria-hidden="true" fill="none" stroke="currentColor" stroke-width="2"><path d="M2 9V5h20v14h-8M2 12a9 9 0 0 1 9 9m-9-5a5 5 0 0 1 5 5m-5-1 1 1"/></svg>TV</button>
<input type="range" min="0" max="12" step=".1" value="0" aria-label="{t('Filmposition in Sekunden','Film position in seconds')}">
<button type="button" class="play" aria-label="{play}" data-play="{play}" data-pause="{pause}"><svg viewBox="0 0 24 24" aria-hidden="true"><path d="M7 3v18l14-9Z"/><path d="M4 3h6v18H4zM14 3h6v18h-6z"/></svg></button>
<label><svg viewBox="0 0 24 24" aria-hidden="true"><path d="M2 9h4l6-5v16l-6-5H2zm14-3q7 6 0 12l-1-2q5-4 0-8z"/></svg><input type="range" value="60" aria-label="{t('TV-Lautstärke','TV volume')}"></label>
</div>
<div class="mobile-film" aria-hidden="true">{film(p)}</div></div>
</div>
<figcaption><span class="still">{t("Derselbe Film auf deinem Handy und auf dem Fernseher.", "The same film on your phone and TV.")}</span>
<span class="interactive">{t("Stumme Demo. Steuere den Film mit dem Handy im Bild.", "Silent demo. Use the phone in the scene to control the film.")}</span></figcaption>
</figure>'''


def directory(p):
    t = p.t
    titles = {
        "gallery": t("Fotos bearbeiten", "Edit photos"),
        "music": t("Musik hören", "Play music"),
        "video": t("Videos abspielen", "Watch videos"),
        "ai": t("Mit KI sortieren", "Sort files with AI"),
        "vault": t("Tresor einrichten", "Set up a vault"),
        "media": t("Dateien und Medien verwalten", "Manage files and media"),
        "offline": t("Läuft Offline-KI auf meinem Handy?", "Can my phone run offline AI?"),
        "private": t("Datenschutz und Open Source", "Privacy and open source"),
        "alternative": t("Ordo oder Files by Google?", "Ordo or Files by Google?"),
    }
    details = {
        "media": t("Vom USB-Stick bis zum Heimserver", "From USB drives to home servers"),
        "offline": t("Prozessor, Speicher und Download", "Processor, memory and download size"),
        "private": t("Welche Daten das Gerät verlassen", "What leaves your phone and when"),
        "alternative": t("Funktionen vergleichen und wechseln", "Compare features and switch safely"),
    }

    def links(keys, heading, name):
        rows = []
        for k in keys:
            caption = f'<small>{details[k]}</small>' if k in details else ""
            rows.append(f'<li><a href="{p.href(k)}">{art(k)}<span>{titles[k]}{caption}</span>{icon("arrow")}</a></li>')
        return f'''<nav class="wrap directory {name}" aria-labelledby="{name}">
<h2 id="{name}">{heading}</h2><ul>{"".join(rows)}</ul></nav>'''

    return (links(FEATURES, t("Funktionen", "Features"), "features"),
            links(READING, t("Ratgeber", "Guides"), "guides"))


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
