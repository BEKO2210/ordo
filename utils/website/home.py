"""Ordo home, German and English. All copy remains readable without JavaScript."""

from .content import ABOUT_INTRO, GITHUB
from .icons import icon
from .quality import test_field
from .commands import commands
from .scenes import portrait, storage, vault
from .examples import equalizer
from .illustrations import directory, television


def stage(p):
    # The folder tab echoes the silhouette of the app icon. No simulated app UI.
    return f'''<div class="stage">
<svg class="folio" viewBox="0 0 600 460" fill="none" aria-hidden="true">
<defs>
<linearGradient id="spine" x1="0" x2="0.85" y1="0" y2="1"><stop stop-color="#6daaff"/><stop offset="1" stop-color="#1737c2"/></linearGradient>
<linearGradient id="cover" x1="0.1" x2="0.8" y1="0.15" y2="0.9"><stop stop-color="#498eff"/><stop offset=".52" stop-color="#2360fb"/><stop offset="1" stop-color="#1744dc"/></linearGradient>
</defs>
<path fill="url(#spine)" d="M22 58Q22 12 68 12H124C159 12 166 62 202 62H524Q570 62 570 109V405Q570 448 527 448H65Q22 448 22 405Z"/>
<rect width="476" height="180" rx="22" x="63" y="70" transform="rotate(1 63 70)" fill="#b5d7ff"/>
<rect width="479" height="172" rx="22" x="70" y="96" transform="rotate(-2 70 96)" fill="#f3f8ff"/>
<path fill="url(#cover)" stroke="#ffffff" stroke-opacity=".3" stroke-width="2" d="M9 158Q6 110 56 110H548Q598 110 589 158L556 408Q550 448 510 448H78Q35 448 31 406Z"/>
</svg>
<div class="phone-window">{p.shot("home-dark", "device", True)}</div>
<div class="snap" aria-hidden="true"><img src="{p.root}media/site/hills-small.webp" width="177" height="147" alt="" srcset="{p.root}media/site/hills-small.webp 177w, {p.root}media/site/hills.webp 354w" sizes="(min-width: 475px) 118px, 25vw"></div>
<svg class="note" viewBox="0 0 120 120" aria-hidden="true">
<defs>
<linearGradient id="tone" x1="0.15" y1="0" x2=".8" y2="1"><stop stop-color="#ffdc68"/><stop offset=".62" stop-color="#ffae15"/><stop offset="1" stop-color="#ff8307"/></linearGradient>
<path id="quavers" d="M107 74C107 85 97 91 86 91 64 91 63 65 88 63L93 62V35L48 46V91C48 101 38 108 26 108 5 108 3 82 28 80L34 79V34Q34 25 43 23L98 9Q107 7 107 16Z"/>
</defs>
<use href="#quavers" transform="translate(2 5)" fill="#e67608"/>
<use href="#quavers" fill="url(#tone)" stroke="#ffcd5f" stroke-width="1.5"/>
</svg>
</div>'''


def home(p):
    t = p.t
    features, guides = directory(p)
    first, second = p.heading.split(". ", 1)
    lead = t("Ordo ist dein kostenloser Dateimanager für Android mit Fotoeditor, Musik- und Videoplayer. Open Source, ohne Werbung und Tracking.",
             "Ordo is a free file manager for Android. Organize files, edit photos and play music and videos in one open-source app. No ads or tracking.")
    return f'''<section class="hero"><div class="wrap duo">
<div class="pitch">
<h1>{first}.<br><span>{second}</span></h1>
<p>{lead}</p>
<div class="actions">{p.play()}{p.link(GITHUB, "GitHub", "btn outline", before=icon("github"))}</div>
{p.link("news", t(f"Neu in Version {p.released}", f"What’s new in version {p.released}"), "fresh", after=icon("arrow"))}
</div>
{stage(p)}
</div></section>
{features}
<section id="{t("analyse","analysis")}" class="wrap duo space storage">
{storage(p)}
<div class="copy">
<h2>{t("Was nimmt so viel Platz weg?", "Where did all that space go?")}</h2>
<p>{t("Schau nach, welche Ordner den Speicher füllen. Ordo findet doppelte Dateien, große Videos und alte Downloads auf dem Handy, der SD-Karte oder dem USB-Stick.", "See which folders take up the most room. Find duplicate files, large videos and old downloads on your phone, SD card or USB drive.")}</p>
<p>{t("Mit einem Tipp aufs Haus kommst du aus jedem Ordner zurück zur Startseite. Dort erkennst du deine letzten Dateien an den größeren Vorschaubildern im neuen Design.", "Tap the house in any folder to get back home. The new design gives you larger previews of your recent files.")}</p>
{p.more("media", t("Dateien suchen und sortieren", "Find and organize files"))}
</div></section>
<section class="trust" id="pdf-text"><div class="wrap space">
<div><h2>Ordo PDF</h2>
<p>{t("Tippe auf eine PDF-Datei, um sie im Betrachter zu öffnen. Suche eine Adresse, halte ein Wort gedrückt und kopiere die ganze Zeile. Zum Lesen im Vollbild tippst du auf die Seite.", "Tap a PDF to open it in the viewer. Search for an address, press and hold a word, then select and copy the whole line. Tap the page to read in full screen.")}</p>
<a class="more" href="{p.href('media')}#{t('dokumente','documents')}">{t("PDFs lesen und Notizen schreiben", "Read PDFs and write notes")}{icon("arrow")}</a></div>
<div><h2>Ordo Text</h2>
<p>{t("Füge die Adresse in deine Reisenotizen ein. Ordo Text ist eine eigene App für Notizen, Listen und Code. Sie sichert deinen Entwurf beim Tippen. Auch nach einem Absturz findest du ihn unter „Nicht gespeichert“.", "Paste the address into your travel notes. Ordo Text is a separate app for notes, lists and code. It saves your draft as you type. Even after a crash, you’ll find it under “Not saved”.")}</p></div>
</div></section>
<section class="ink" id="{t("ki","ai")}"><div class="wrap duo space command">
<div class="copy">
<h2>{t("Ein Satz für neun Fotos.", "Move nine photos in one sentence.")}</h2>
<p>{t("Tippe oder diktiere einen Satz. Ordos KI zeigt dir die passenden Dateien. Prüfe die Liste und bestätige erst dann. Du kannst den Schritt rückgängig machen.", "Type a sentence or dictate it. Ordo’s AI shows you which files it found. Check the list before you confirm. You can undo the move.")}</p>
{p.more("ai", t("So funktionieren KI-Befehle", "How AI commands work"))}
<p class="small">{t("Optional. Du brauchst ein 64-Bit-Arm-Handy, mindestens 8 GB RAM und einmal 1,2 bis 2,6 GB für den Download. Danach läuft die KI offline.", "Optional. You’ll need a 64-bit Arm phone, at least 8 GB of RAM and a one-time download of 1.2 to 2.6 GB. After that, commands work offline.")} {p.link("offline", t("Alle Voraussetzungen", "Check phone requirements"))}</p>
</div><div class="simulation">{commands(bool(p.i))}</div>
</div></section>
<section class="wrap space photos" id="{t("bilder","photos")}">
<div class="copy">
<h2>{t("Das Original bleibt deins.", "Keep the original.")}</h2>
<p>{t("Finde den Urlaubstag in der Zeitleiste. Schneide ein Foto zu, helle den Vordergrund auf und übertrage den Look auf die ganze Serie.", "Find a day from your trip in the timeline. Crop one shot, brighten the foreground and apply the look to the whole set.")}</p>
<p>{t("Ordo speichert Änderungen getrennt vom Bild. Beim Teilen wählst du die bearbeitete Fassung oder das Original. Das geht auch bei mehreren Fotos.", "Ordo keeps your edits separate. Share the edited photos or send the originals, even when you select several pictures at once.")}</p>
{p.more("gallery")}
<a class="more" href="{p.href('gallery')}#{t('werkzeuge','tools')}">{t("Was die KI mit Fotos macht", "See what AI can do with photos")}{icon("arrow")}</a>
</div>
<div class="pair">{p.shot("gallery")}{p.shot("editor-curves")}</div>
</section>
{portrait(p)}
<div class="theatre"><div class="wrap space">
<section class="sound" id="{t("musik","music")}">
{equalizer(p)}
<div class="copy">
<h2>{t("Vom ersten Takt bis zum letzten Kapitel.", "From the first beat to the last chapter.")}</h2>
<p>{t("Markiere deine Lieblingslieder und tippe auf „Abspielen“. Ordo spielt nur die ausgewählten Titel. Lies den Liedtext im Takt mit oder passe den Klang an deine Kopfhörer an. Beim Hörbuch merkt sich Ordo deine Stelle.", "Select your favourite songs and tap Play. Ordo plays just those tracks. Follow the lyrics in time or tune the sound for your headphones. For audiobooks, Ordo remembers where you left off.")}</p>
{p.more("music", t("Ordo Musik entdecken", "Explore Ordo Music"))}
</div></section>
<section class="cinema" id="video">
<div class="copy">
<h2>{t("Auf dem Handy anfangen. Am TV weiterschauen.", "Start on your phone. Finish on your TV.")}</h2>
<p>{t("Öffne einen Film vom Handy oder Heimserver. Wähle die Tonspur, passe Untertitel an und schau über Chromecast oder Google TV an derselben Stelle weiter.", "Play a film from your phone or home server. Pick a soundtrack, adjust subtitles and carry on where you left off on Chromecast or Google TV.")}</p>
<p>{t("Wähle mehrere Videos aus und spiele sie nacheinander ab. Du kannst ein Video oder die ganze Auswahl wiederholen.", "Select several videos to play them in a row. Repeat one video or the whole selection.")}</p>
{p.more("video", t("Videos auf den TV bringen", "Play and cast videos"))}
</div>{television(p)}</section>
</div></div>
<section class="wrap duo space safe" id="{t("schutz","protect")}">
<div class="copy">
<h2>{t("Unter Verschluss. Auch beim Umzug.", "A vault you can take with you.")}</h2>
<p>{t("Der Tresor verschlüsselt private Dateien. Du öffnest ihn mit deiner Bildschirmsperre. Vor einem Handywechsel sicherst du ihn mit Passwort, zum Beispiel auf einem USB-Stick.", "Ordo encrypts files in the vault. Open it with your screen lock. Before switching phones, make a password-protected backup somewhere safe, like a USB drive.")}</p>
<p>{t("Sichere deine Dateien, bevor du Ordo deinstallierst oder die App-Daten löschst. Sonst gehen die Dateien im Tresor verloren.", "Uninstalling Ordo or clearing its app data deletes the files in the vault. Back them up first.")}</p>
{p.more("vault")}
</div>{vault(p)}</section>
{test_field(p)}
<section class="trust"><div class="wrap space">
<div><h2 id="{t("datenschutz","privacy")}">{t("Deine Dateien bleiben bei dir.", "Your files stay with you.")}</h2>
<p>{t("Für lokale Dateien brauchst du kein Konto. Ordo sammelt keine Nutzungsdaten. Verbindungen entstehen, wenn du zum Beispiel deinen Server öffnest, einen Film überträgst oder ein KI-Modell lädst.", "You don’t need an account to work with local files. Ordo collects no usage data. You choose when to connect, for example to access a server, cast a film or download an AI model.")}</p>
{p.more("private")}</div>
<div><h2 id="open-source">{t("Der Code ist offen.", "Open source.")}</h2>
<p>{t("Ordo baut auf Material Files von Hai Zhang auf. Unter der freien Lizenz GPL-3.0 oder neuer kannst du den Code lesen, ändern und weitergeben.", "Ordo builds on Material Files by Hai Zhang. The GPL licence, version 3 or later, lets you read, change and share the code.")}</p>
{p.more(GITHUB, t("Quellcode auf GitHub", "Read the code on GitHub"))}
{p.more("graph", t("Der Code als Graph", "See the code as a graph"))}
{p.more("alternative")}</div>
<div class="maker">
<div><h2>{t("Ein Mensch, eine App.", "One person, one app.")}</h2>
<p>{ABOUT_INTRO[p.i]}</p></div>
{p.more("about", t("Mehr über mich", "More about me"))}
</div>
</div></section>
{guides}
{p.questions()}'''
