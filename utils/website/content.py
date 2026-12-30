"""Public routes (relative to /ordo/), navigation, screenshots and short page copy."""

from dataclasses import dataclass


@dataclass(frozen=True)
class NewIn140:
    """Use the earlier wording until launch, omitting the item if none is given."""
    text: str
    earlier: str = ""


BASE = "https://beko2210.github.io/ordo/"
PLAY = "https://play.google.com/store/apps/details?id=com.beko2210.ordo"
GITHUB = "https://github.com/BEKO2210/ordo"
PORTRAIT_ALT = ("Gezeichnetes Porträt von Belkis Aslani", "Drawn portrait of Belkis Aslani")
ABOUT_INTRO = ("Ich bin Belkis, Vater von drei Kindern, und baue Ordo in meiner freien Zeit.",
               "I’m Belkis, a father of three, and I build Ordo in my free time.")
VERSION = "1.4.0"  # App build. The published Play version is RELEASED in generate_site.py.
LASTMOD = "2026-12-29"
LANGS = ("de", "en")
ROUTES = {
    "home": ("", "en/"),
    "gallery": ("bilder.html", "en/photos.html"),
    "music": ("musik.html", "en/music.html"),
    "video": ("video.html", "en/video.html"),
    "ai": ("ki-befehle.html", "en/ai-commands.html"),
    "vault": ("tresor.html", "en/vault.html"),
    "media": ("file-and-media-manager.html", "en/file-and-media-manager.html"),
    "offline": ("offline-ai-file-manager.html", "en/offline-ai-file-manager.html"),
    "private": ("private-open-source-file-manager.html", "en/private-open-source-file-manager.html"),
    "alternative": ("files-by-google-alternative.html", "en/files-by-google-alternative.html"),
    "tests": ("tests.html", "en/tests.html"),
    "about": ("ueber.html", "en/about.html"),
    "news": ("neu.html", "en/whats-new.html"),
    "privacy": ("datenschutz.html", "privacy.html"),
    "imprint": ("impressum.html", "imprint.html"),
    "proof": ("in-aktion.html", "en/in-action.html"),
}
LABELS = {
    "home": ("Startseite", "Home"),
    "gallery": ("Galerie & Bildeditor", "Gallery & photo editor"),
    "music": ("Musik", "Music"),
    "video": ("Video & TV", "Video & TV"),
    "ai": ("KI-Befehle", "AI commands"),
    "vault": ("Tresor & Sicherung", "Vault & backup"),
    "media": ("Dateien und Medien in einer App", "Files and media in one app"),
    "offline": ("Offline-KI und Systemanforderungen", "Offline AI and phone requirements"),
    "private": ("Datenschutz und Open Source", "Privacy and open source"),
    "alternative": ("Alternative zu Files by Google", "Alternative to Files by Google"),
    "privacy": ("Datenschutz", "Privacy policy"),
    "imprint": ("Impressum", "Legal notice"),
    "tests": ("So prüfen wir Ordo", "How we test Ordo"),
    "about": ("Über mich", "About me"),
    "news": ("Was ist neu?", "What’s new"),
    "proof": ("Ordo in Aktion", "Ordo in action"),
}
FEATURES = ("gallery", "music", "video", "ai", "vault")
READING = ("media", "offline", "private", "alternative")
# The section IDs on the original landing pages also work as incoming links.
FRAGMENTS = {
    "offline": ("handys download datenschutz befehle modelle", "phones download privacy what models"),
    "private": ("berechtigungen netz dienste tresor quelltext", "permissions network services vault source"),
    "media": ("dateien bilder musik video formate", "files images music video formats"),
    "alternative": ("vergleich passt ausprobieren wechseln", "compare fits try switch"),
}
SHOTS = {
    "media": "files", "offline": "home-dark", "private": "vault", "alternative": "home",
    "ai": "files", "gallery": "gallery", "music": "player-dark", "video": "video-library",
    "vault": "backup", "news": "appearance", "home": "home-dark",
}
ALT = {
    "album": ("Album Aurora Drift mit Titelliste", "Track list for Aurora Drift"),
    "gallery-selection": ("Drei markierte Fotos in der Zeitleiste", "Three selected photos in the timeline"),
    "editor-ai": ("KI-Werkzeuge für ein Landschaftsfoto", "AI tools for a landscape photo"),
    "editor-local": ("Kreis zum Aufhellen eines Bildbereichs im Editor", "Circular mask over part of a landscape"),
    "home-dark": ("Ordos Startseite im dunklen Design mit Suche, letzten Dateien und Kategorien",
                  "Ordo Home in dark mode with search, recent files and categories"),
    "home": ("Kategorien und freier Speicher auf der Startseite", "Categories and free space on Home"),
    "gallery": ("Zeitleiste mit den Bildern eines Tages", "A day’s photos in the timeline"),
    "editor-curves": ("Gradationskurve unter der Vorschau eines Bergsees", "Adjusting curves below a lake photo"),
    "analysis": ("Speicheranalyse mit Belegung und Dateitypen", "Storage usage broken down by file type"),
    "files": ("Bilder im Ordner als Raster mit Dateinamen", "A folder of photos in grid view with file names"),
    "player-dark": ("Musikplayer mit Albumcover und Wellenform", "Music player with album artwork and waveform"),
    "library-albums": ("Alben in der Musikbibliothek", "Albums in the music library"),
    "video-library": ("Ordo Video mit den zuletzt hinzugefügten Filmen", "Ordo Video with recently added films"),
    "backup": ("Ziel und Ordner für eine Sicherung wählen", "Choosing a backup destination and folders"),
    "vault": ("Dateien im geöffneten Tresor", "Files in the unlocked vault"),
    "appearance": ("Design und Farben in den Einstellungen", "Design and colour settings"),
}
# Title, description and heading. Longer articles live in areas.py and guides.py.
SHORT = {
    "about": (
        ("Wer hinter Ordo steht – Belkis Aslani", ABOUT_INTRO[0], "Ich bin Belkis."),
        ("The person behind Ordo – Belkis Aslani", ABOUT_INTRO[1], "I’m Belkis.")),
    "tests": (
        ("So prüfen wir Ordo – Vom Fehler bis zu Google Play",
         "Jeder Punkt steht für einen Test. Sieh, was wir vor einem Update prüfen und welche Fehler auf den Handys und dem Tablet aufgefallen sind.",
         LABELS["tests"][0]),
        ("How we test Ordo – From a bug fix to Google Play",
         "Each dot stands for one test. See what we check before an update and which bugs we caught on real phones and a tablet.",
         LABELS["tests"][1])),
    "home": (
        ("Ordo – Kostenloser Dateimanager für Android ohne Werbung",
         "Ordo ordnet Dateien, bearbeitet Fotos und spielt Musik und Videos ab. Mit optionaler Offline-KI, Tresor und Sicherung. Open Source, ohne Tracking.",
         "Deine Dateien. Alles in Ordo."),
        ("Ordo – Free Android file manager without ads",
         "Organize files, edit photos and play music and videos on Android. Ordo is free and open source, with optional offline AI, a vault and backups. No tracking.",
         "Your files. All in Ordo.")),
    "news": (
        (NewIn140("Ordo – Was ist neu? Alle Versionen bis 1.4.0",
                  "Ordo – Was ist neu? Alle Versionen bis 1.3.10"),
         NewIn140("Entdecke die neue Fotozeitleiste und Video-Playlists in Ordo 1.4.0. Lies nach, was sich beim Teilen von Bildern in 1.3.10 geändert hat.",
                  "In Ordo 1.3.10 wählst du beim Teilen zwischen bearbeiteten Bildern und Originalen. Lies nach, was sich in den früheren Versionen geändert hat."),
         "Was ist neu in Ordo?"),
        (NewIn140("What’s new in Ordo – Android releases through 1.4.0",
                  "What’s new in Ordo – Android releases through 1.3.10"),
         NewIn140("Explore the new photo timeline and video playlists in Ordo 1.4.0. Read about photo sharing in 1.3.10 and browse notes back to the first test builds.",
                  "Ordo 1.3.10 lets you choose between sharing edited photos and originals. Browse earlier Android release notes back to the first test builds."),
         "What’s new in Ordo?")),
    "privacy": (
        ("Datenschutzerklärung für Ordo auf Android",
         "Welche Daten Ordo auf deinem Gerät verarbeitet, welche Berechtigungen die App nutzt und wann sie eine Netzwerkverbindung aufbaut.", "Datenschutzerklärung"),
        ("Ordo privacy policy for Android",
         "How Ordo handles files on your Android device, which permissions it uses and when a feature you choose connects to the network.", "Privacy policy")),
    "imprint": (
        ("Impressum – Ordo für Android",
         "Anbieter und Kontakt für Ordo, Verantwortlicher für die Inhalte, Open-Source-Lizenz, Haftung und Streitbeilegung.", "Impressum"),
        ("Ordo for Android – Legal notice and contact information",
         "Provider and contact details for Ordo, responsibility for content, open-source licence, liability and dispute resolution.", "Legal notice")),
    "proof": (
        ("Ordo in Aktion – Kurze Videos zum Android-Dateimanager",
         "Kurze Bildschirmaufnahmen zeigen dir Schritt für Schritt, wie du Ordo auf Android benutzt. Mit passenden Anleitungen zu jedem Video.", "Ordo in Aktion"),
        ("Ordo in action – Android file manager videos",
         "Watch short screen recordings of Ordo for Android. Follow the links to the full guide for each task.", "Ordo in action")),
}
HOME_FAQ = {
    "de": [
        ("Ist Ordo wirklich kostenlos?",
         "Ja. Ordo hat keine Werbung, keine In-App-Käufe und kein Abo. Auch die optionalen KI-Befehle sind kostenlos."),
        ("Läuft Ordo auf meinem Handy?",
         "Ordo läuft ab Android 7.0. Für die optionalen KI-Befehle brauchst du ein 64-Bit-Arm-Handy mit Armv8.2 und Dot Product, mindestens 8 GB RAM (ab Ordo 1.5.1, vorher 10 GB) und je nach Arbeitsspeicher rund 3 bis 5,7 GB freien Speicher für die Einrichtung. Der einmalige Download ist 1,2 bis 2,6 GB groß."),
        ("Brauche ich ein Konto oder Internet?",
         "Für Dateien, Fotos, Musik und Videos auf deinem Gerät brauchst du weder ein Konto noch Internet. Für eigene Server, die Wiedergabe am Fernseher und das Herunterladen von KI-Modellen nutzt Ordo eine Verbindung."),
        ("Kann ich gelöschte Dateien zurückholen?",
         "Öffne den Papierkorb und wähle die Dateien aus, die du wiederherstellen möchtest. Standardmäßig bleiben sie dort 30 Tage. Du kannst die Frist ändern."),
        ("In welchen Sprachen gibt es Ordo?",
         "Ordo hat zwölf Sprachversionen. Dazu gehören Deutsch, Englisch, Bengalisch, Französisch, Hindi, Indonesisch, Japanisch, Portugiesisch, Russisch, Spanisch sowie Chinesisch mit vereinfachten oder traditionellen Schriftzeichen. KI-Befehle verstehen Deutsch und Englisch."),
    ],
    "en": [
        ("Is Ordo completely free?",
         "Yes. There are no ads, subscriptions or in-app purchases. The optional AI commands are free too."),
        ("Will Ordo run on my phone?",
         "Ordo runs on Android 7.0 and up. Optional AI commands need a 64-bit Arm phone with Armv8.2 dot product support, at least 8 GB of RAM (from Ordo 1.5.1 on, before that 10 GB) and about 3 to 5.7 GB of free space during setup, depending on your memory. The one-time download is 1.2 to 2.6 GB."),
        ("Do I need an account or internet access?",
         "You can manage files, edit photos and play local music and videos offline without an account. Ordo uses a connection for tasks like accessing your server, casting to a TV or downloading AI models."),
        ("Can I recover deleted files?",
         "Open the trash and select the files you want to restore. Ordo keeps them there for 30 days by default. You can change that period in settings."),
        ("Which languages does Ordo support?",
         "Ordo has twelve language options. Choose from English, German, Bengali, French, Hindi, Indonesian, Japanese, Portuguese, Russian, Spanish, Simplified Chinese and Traditional Chinese. AI commands work in English and German."),
    ],
}
