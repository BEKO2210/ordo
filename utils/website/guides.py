"""German and English guides for Ordo."""

GUIDES = {
    "offline": {
        "de": {
            "title": "Ordo | Android-Dateimanager mit Offline-KI",
            "description": "Läuft Ordos Offline-KI auf deinem Handy? Prüfe Prozessor, RAM und freien Speicher. Erfahre, was Ordo herunterlädt und welche Daten auf dem Gerät bleiben.",
            "heading": "Läuft Ordos Offline-KI auf deinem Handy?",
            "intro": (
                "„Zeig mir die PDFs von letzter Woche.“ Nach einem einmaligen Download versteht Ordo solche "
                "Aufträge auch im Flugmodus. Deine Befehle und Dateinamen verarbeitet Ordo direkt auf dem Handy."
            ),
            "sections": [
                ("Was dein Handy braucht", [
                    "Für KI-Befehle brauchst du einen 64-Bit-Arm-Prozessor (arm64) mit Armv8.2-Dot-Product-Unterstützung, "
                    "mindestens 8 GB RAM und rund 3 bis 5,7 GB freien Speicher. Ordo prüft das bei der Einrichtung, "
                    "nennt dir die Zahlen für dein Handy und wählt das Sprachmodell, das hineinpasst.",
                    "Ordo selbst läuft ab Android 7.0. [Dateien, Bilder, Musik und Videos](media), Speicheranalyse, "
                    "Tresor und Sicherung kannst du auch ohne das Sprachmodell nutzen.",
                ]),
                ("Warum brauchst du mehr Platz als der Download?", [
                    "Die KI-Befehle sind anfangs ausgeschaltet. Wenn du sie einrichtest, lädt Android einmal rund "
                    "2,6 GB von Hugging Face, standardmäßig nur über WLAN. Ordo nutzt eine feste Version von "
                    "Qwen3.5-4B (4 Bit, Q4_0, Apache-2.0) und führt sie mit llama.cpp aus. Handys mit weniger als "
                    "10 GB RAM bekommen das kleinere Qwen3.5-2B mit Ordos eigenem Training, rund 1,2 GB.",
                    "Kurzzeitig liegen der Download und eine Kopie im privaten Speicher der App nebeneinander. "
                    "Ordo prüft die Kopie mit SHA-256 und entfernt die Download-Datei. Danach brauchst du für "
                    "das Modell samt Reserve noch rund 3,1 GB, für das kleinere rund 1,7 GB.",
                ]),
                ("Was der Anbieter beim Download sieht", [
                    "Hugging Face sieht deine IP-Adresse. Ordo gibt Androids Download-Dienst die feste Modelladresse, "
                    "den Titel „Ordo KI“, den Zielordner und deine Wahl für mobile Daten. Android ergänzt Verbindungsdaten. "
                    "Ordo schickt weder deine Dateien noch Dateinamen, Befehle oder Kontodaten mit.",
                    "Andere Verbindungen startest du selbst, etwa zu deinem Server, beim Einschalten des FTP-Servers, "
                    "bei der Suche im Heimnetz oder beim Abspielen auf dem Fernseher. Die [Datenschutzerklärung](privacy) "
                    "beschreibt alle Fälle.",
                ]),
                ("Welche Dateien Ordo ändern darf", [
                    "Tippe deinen Auftrag auf Deutsch oder Englisch oder diktiere ihn über die Tastatur. Ordo kann "
                    "Dateien finden und zeigen, verschieben, kopieren, in Unterordner sortieren oder in den Papierkorb legen. "
                    "Pfade wie `/Download/…`, `sdcard/…` und `Interner Speicher/…` beginnen im internen Speicher.",
                    "Bei unklaren Ordnernamen fragt Ordo nach. Systemordner sind geschützt, vorhandene Dateien "
                    "werden nicht überschrieben. Das Modell kann dich trotzdem falsch verstehen. Öffne vor dem "
                    "Bestätigen die vollständige Dateiliste in der Vorschau. Die [Anleitung zu KI-Befehlen](ai) "
                    "zeigt auch, wie du eine Änderung rückgängig machst.",
                ]),
                ("Eigene Modelle für Bilder und Videos", [
                    "Auf 64-Bit-Geräten kannst du im [Bildeditor](gallery) Motive freistellen, Objekte entfernen und "
                    "Bilder vierfach vergrößern. Ordo lädt das jeweilige Modell beim ersten Einsatz nach deiner "
                    "Bestätigung von Hugging Face. Deine Bilder bleiben auf dem Gerät.",
                    "Für „Dialog freistellen plus“ im [Videoplayer](video) lädst du einmal ein Stimmmodell von rund "
                    "8 MB. Erst wenn du „Laden“ antippst und bestätigst, geht die Anfrage an GitHub. GitHub sieht "
                    "deine IP-Adresse und kann die Anfrage weiterleiten. Android ergänzt unter anderem die "
                    "Android-Version und das Handymodell.",
                ]),
            ],
            "faq": [
                ("Funktionieren KI-Befehle ohne Internet?",
                 "Ja. Nach dem Download verarbeitet Ordo den eingegebenen Text offline. Ob du auch offline diktieren kannst, hängt von deiner Tastatur ab."),
                ("Kann die KI Dateien endgültig löschen?",
                 "Nein. Erst nach deiner Bestätigung legt Ordo die Dateien in den Papierkorb. Standardmäßig hast du 30 Tage zum Wiederherstellen. Die Frist kannst du ändern."),
                ("Wo ändere ich das Tempo?",
                 "Unter Einstellungen › KI-Assistent › Tempo wählst du zwischen Turbo, Ausgewogen und Sanft."),
                ("Wie bekomme ich den Speicherplatz zurück?",
                 "Du kannst das Sprachmodell jederzeit im Eingabefenster für KI-Befehle löschen. Die Bildmodelle entfernst du separat im KI-Werkzeug des Editors."),
            ],
        },
        "en": {
            "title": "Ordo | Android file manager with offline AI",
            "description": "Can your phone run Ordo’s offline AI? Check the processor, RAM and storage requirements, what you download and which data stays on your device.",
            "heading": "Can your phone run Ordo’s offline AI?",
            "intro": (
                "“Show me the PDFs from last week.” After a one-time download, Ordo can do that even in "
                "airplane mode. It processes your commands and file names on your phone."
            ),
            "sections": [
                ("Check your phone", [
                    "AI commands need a 64-bit Arm processor (arm64) with Armv8.2 dot-product support, at least "
                    "8 GB of RAM and about 3 to 5.7 GB of free storage. Ordo checks all three during setup, shows "
                    "you the numbers for your phone and picks the language model that fits.",
                    "Ordo itself runs on Android 7.0 and up. You can [manage files, edit photos and play music "
                    "and videos](media), check storage, use the vault and make backups without the language model.",
                ]),
                ("Why setup needs more space than the download", [
                    "AI commands start out switched off. When you set them up, Android downloads about 2.6 GB "
                    "from Hugging Face, over Wi-Fi by default. Ordo runs a fixed version of Qwen3.5-4B "
                    "(4-bit, Q4_0, Apache-2.0) with llama.cpp. Phones with less than 10 GB of RAM get the smaller "
                    "Qwen3.5-2B with Ordo’s own training, about 1.2 GB.",
                    "For a short time, your phone holds both the download and a copy in Ordo’s private storage. "
                    "Ordo checks the copy with SHA-256 and removes the temporary download. Allow about 3.1 GB "
                    "for the model and spare space after setup, or about 1.7 GB for the smaller one.",
                ]),
                ("What the download reveals", [
                    "Hugging Face sees your IP address. Ordo gives Android’s download service the model URL, "
                    "the title “Ordo KI”, the destination folder and your mobile data preference. Android adds "
                    "connection details. Ordo sends no files, file names, commands or account details.",
                    "You choose when to use other network features, such as connecting to your server, starting "
                    "the built-in FTP server, searching your home network or playing a film on a TV. The "
                    "[privacy policy](privacy) covers each case.",
                ]),
                ("Which files can Ordo change?", [
                    "Type a command in English or German, or dictate it with your keyboard. Ordo can find and show "
                    "files, move or copy them, sort them into subfolders or send them to the trash. Paths starting "
                    "with `/Download/…`, `sdcard/…` or `Internal storage/…` refer to internal storage.",
                    "Ordo asks when a folder name is unclear, protects system folders and never overwrites existing "
                    "files in an AI operation. The model can still misunderstand you. Open the full file list in "
                    "the preview before you confirm. The [guide to AI commands](ai) also shows how to undo a change.",
                ]),
                ("Separate models for photos and video", [
                    "On 64-bit devices, the [photo editor](gallery) can cut out a subject, remove objects or "
                    "upscale an image by 4×. The first time you use each tool, Ordo asks before downloading its "
                    "model from Hugging Face. Your pictures stay on your device.",
                    "Dialogue isolation plus in the [video player](video) uses a speech model of about 8 MB. "
                    "Tap Load and confirm to download it once from GitHub. GitHub sees your IP address and "
                    "may redirect the request. Android adds details including your Android version and phone model.",
                ]),
            ],
            "faq": [
                ("Do AI commands work without internet access?",
                 "Yes. Once you download the model, Ordo processes the text offline. Whether dictation works offline depends on your keyboard."),
                ("Can an AI command permanently delete files?",
                 "No. Once you confirm, Ordo moves them to the trash. You have 30 days to restore them by default. You can change that period."),
                ("Where can I adjust the speed?",
                 "Go to Settings › AI assistant › Speed and choose Turbo, Balanced or Gentle."),
                ("How do I free up the space again?",
                 "You can delete the language model from the AI command panel at any time. Remove the image models separately in the editor’s AI tool."),
            ],
        },
    },
    "private": {
        "de": {
            "title": "Ordo | Privater Open-Source-Dateimanager für Android",
            "description": "Warum braucht Ordo Zugriff auf alle Dateien? Prüfe Berechtigungen und Quelltext und erfahre, wann Ordo online geht und wie du den Tresor sicherst.",
            "heading": "Ein privater Dateimanager mit offenem Quelltext",
            "intro": (
                "Mit Ordo verwaltest du [Dateien und Medien](media) auf Android ohne Konto, Werbung oder "
                "Tracking. Die kostenlose App steht unter [GPL-3.0-or-later](https://github.com/BEKO2210/ordo/blob/main/LICENSE) "
                "und schickt deine Dateien nicht an den Entwickler."
            ),
            "sections": [
                ("Wozu braucht Ordo diese Berechtigungen?", [
                    "Um einen Ordner auf einen USB-Stick zu kopieren, braucht Ordo Zugriff auf deine Dateien. "
                    "Welche weiteren Rechte die App nutzt, hängt davon ab, was du mit ihr machst. Die "
                    "[Berechtigungsübersicht](https://github.com/BEKO2210/ordo/blob/main/docs/PLAY-BERECHTIGUNGEN.md) "
                    "nennt auch die technischen Details.",
                ]),
                ("Wer im Netzwerk welche Daten sieht", [
                    "Suchst du im WLAN nach Computern, fragt Ordo jede Adresse im Heimnetz nach freigegebenen "
                    "Ordnern. Dabei überträgt Ordo keine Dateien. Verbindest du dich über FTP, SFTP, SMB oder "
                    "WebDAV direkt mit einem Server, sieht der Betreiber deine IP-Adresse und die übertragenen "
                    "Dateien. FTP, WebDAV über HTTP und SMB können unverschlüsselt laufen.",
                    "Der eingebaute FTP-Server läuft nur, solange du ihn einschaltest. Standardmäßig ist er "
                    "passwortgeschützt und andere Geräte können Dateien nur lesen. Die Übertragung ist "
                    "unverschlüsselt. Nutze dafür ein vertrauenswürdiges Netz.",
                    "„Auf Fernseher abspielen“ sucht zuerst nach Geräten im WLAN. Erst nach deiner Auswahl bekommt "
                    "der Fernseher den Film samt Untertiteln oder das Lied samt Cover. Dazu kommen der Titel "
                    "oder Dateiname und bei Musik, sofern vorhanden, Interpret, Album und Titelnummer. "
                    "Die Datei bleibt im Heimnetz und wird unverschlüsselt übertragen.",
                ]),
                ("Wann andere Dienste ins Spiel kommen", [
                    "Beim Herunterladen der [optionalen KI-Modelle](offline) sieht Hugging Face oder GitHub deine "
                    "IP-Adresse. Android ergänzt Verbindungsdaten. Ordo fügt weder Dateinamen noch Befehle oder "
                    "Kontodaten hinzu.",
                    "Tippst du bei einem Foto oder Video auf „Adresse anzeigen“, fragt Ordo den Adressdienst "
                    "deines Geräts. Der schickt die Koordinaten meist an Google.",
                    "Auch eine geteilte Bilddatei kann den Aufnahmeort enthalten. Wenn du ein in Ordo "
                    "[bearbeitetes Foto teilst](gallery), wähle „Bearbeitet“ und schalte „Standort und Kameradaten "
                    "entfernen“ ein. Das gilt nur für die bearbeiteten Kopien. Unbearbeitete Bilder in derselben "
                    "Auswahl behalten ihre Daten.",
                    "Wählst du ein Cloud-Ziel für eine Sicherung, übernimmt die App des Anbieters den Upload. "
                    "Auch eine App, mit der du Dateien teilst, kann ihren eigenen Dienst nutzen. "
                    "Die [Datenschutzerklärung](privacy) beschreibt außerdem, welche Angaben ein Fehlerbericht enthält.",
                ]),
                ("Was bei einem Handywechsel passiert", [
                    "Einstellungen, Lesezeichen, Serverpasswörter und Tresordateien sind von Androids Cloud-Sicherung "
                    "und Geräteübertragung ausgeschlossen. Wenn du Ordo deinstallierst oder die App-Daten löschst, "
                    "gehen die Dateien im Tresor verloren. Hole sie vorher heraus oder [sichere den Tresor](vault).",
                    "Den Tresor öffnest du mit deiner Bildschirmsperre. Ordo verschlüsselt die Dateien mit "
                    "AES-256-GCM und legt sie im geschützten Speicher der App ab. Der Schlüssel bleibt im Android "
                    "Keystore auf deinem Gerät.",
                    "Die ZIP-Sicherung speicherst du zum Beispiel auf einem USB-Stick. Beim Tresor ist ein Passwort "
                    "Pflicht, bei normalen Ordnern freiwillig. Ordo speichert das Passwort nicht. Die Tresorsicherung "
                    "verbirgt die Dateinamen. Ordo stellt die Dateien im Tresor wieder her und überschreibt beim "
                    "Wiederherstellen keine vorhandenen Dateien.",
                ]),
                ("So prüfst du den Quelltext", [
                    "Ordo baut auf Material Files von Hai Zhang auf. Von dort stammen der Speicherzugriff sowie "
                    "die Unterstützung für Archive und Server. Musik, Video, Bildeditor, KI-Assistent, Speicheranalyse, "
                    "Tresor und Sicherung entstanden für Ordo.",
                    "Auf [GitHub](https://github.com/BEKO2210/ordo) findest du den vollständigen Quelltext. Vergleiche die "
                    "Berechtigungen im Android-Manifest mit dem Kotlin- und Java-Code. Die Gradle-Dateien zeigen, "
                    "welche Bibliotheken und nativen Komponenten Ordo nutzt.",
                    "Mit JDK 21 und dem Android SDK kannst du die App selbst bauen. Lade das Projekt mit "
                    "`git clone --recurse-submodules https://github.com/BEKO2210/ordo.git` und wechsle mit "
                    "`cd ordo` ins Projektverzeichnis. Führe dort `./gradlew assembleDebug` und für die Tests "
                    "`./gradlew testDebugUnitTest` aus.",
                    "Melde Sicherheitslücken bitte vertraulich über den [Kontakt für Sicherheitsfragen](https://github.com/BEKO2210/ordo/blob/main/SECURITY.md).",
                ]),
            ],
            "table": [
                ["Berechtigung", "Wofür Ordo sie nutzt"],
                ["Zugriff auf alle Dateien", "Dateien anzeigen, kopieren, verschieben, umbenennen, löschen und sichern."],
                ["Installierte Apps sehen", "Die App-Übersicht anzeigen und Dateien mit einer passenden App öffnen."],
                ["Apps installieren und entfernen", "Eine App installieren oder deinstallieren, wenn du das in Ordo startest."],
                ["Internet und WLAN-Status", "Server nutzen, im Heimnetz suchen, auf dem Fernseher abspielen und KI-Modelle herunterladen."],
                ["Benachrichtigungen und Hintergrunddienste", "Fortschritt anzeigen und längere Aufgaben, Musik, Videoton und den FTP-Server weiterlaufen lassen."],
                ["Audioeinstellungen", "Musik unverändert an ein USB-Audiogerät ausgeben."],
                ["Fingerabdruck oder Bildschirmsperre", "Den Tresor entsperren. Android prüft deine Identität und meldet Ordo nur das Ergebnis."],
                ["Verknüpfungen", "Eine Verknüpfung auf dem Startbildschirm anlegen, wenn du das auswählst."],
                ["Termux", "Einen Ordner auf deinen Wunsch im Terminal von Termux öffnen."],
            ],
            "faq": [
                ("Was kostet Ordo?",
                 "Ordo ist kostenlos und quelloffen. Auch die KI-Befehle kosten nichts. Es gibt weder In-App-Käufe noch ein Abo."),
                ("Erfasst Ordo, wie ich die App nutze?",
                 "Nein. Ordo enthält keine Werbung, Tracker oder Nutzungsanalyse."),
                ("Geht Ordo im Hintergrund online?",
                 "Ordo baut von sich aus keine Verbindung auf. Ein Download oder ein FTP-Server, den du selbst gestartet hast, kann im Hintergrund weiterlaufen."),
                ("Kann ich nach der Deinstallation auf den Tresor zugreifen?",
                 "Nein. Sichere die Dateien vor der Deinstallation oder verschiebe sie aus dem Tresor. Eine Tresorsicherung lässt sich mit ihrem Passwort wiederherstellen."),
                ("Setzt diese Website Cookies?",
                 "Nein. Die Seite lädt auch keine Inhalte von Dritten. GitHub Pages verarbeitet bei deinem Besuch technische Daten wie deine IP-Adresse, um die Seite auszuliefern."),
            ],
        },
        "en": {
            "title": "Ordo | Private, open-source file manager for Android",
            "description": "Why does Ordo need access to all files? Check its permissions and source code, see when it connects to the network and learn how to back up your vault.",
            "heading": "A private, open-source file manager for Android",
            "intro": (
                "Ordo lets you manage [files and media](media) without an account, ads or tracking. "
                "It’s free under [GPL-3.0-or-later](https://github.com/BEKO2210/ordo/blob/main/LICENSE) "
                "and never sends your files to the developer."
            ),
            "sections": [
                ("Why does Ordo need these permissions?", [
                    "To copy a folder to a USB drive, Ordo needs access to your files. The other permissions it "
                    "uses depend on what you do in the app. For the technical details, see the "
                    "[permission list](https://github.com/BEKO2210/ordo/blob/main/docs/en/PLAY-BERECHTIGUNGEN.md).",
                ]),
                ("Who sees what on your network", [
                    "When you look for computers on your Wi-Fi, Ordo checks each local address for shared folders. "
                    "That search sends no files. If you connect directly to an FTP, SFTP, SMB or WebDAV server, "
                    "its operator sees your IP address and the files you transfer. FTP, WebDAV over HTTP and SMB "
                    "can transfer files without encryption.",
                    "The built-in FTP server runs only while you leave it on. By default, other devices need "
                    "a password and have read-only access. Use a trusted network because FTP transfers are unencrypted.",
                    "Play on a TV first looks for devices on your Wi-Fi. Once you choose a TV, it receives the "
                    "video and subtitles or the song and cover art. It also gets the title or file name and, "
                    "for music, the artist, album and track number if present. The file transfer stays on your "
                    "home network and is unencrypted.",
                ]),
                ("When other services get involved", [
                    "When you download an [optional AI model](offline), Hugging Face or GitHub sees your IP address. "
                    "Android adds connection details. Ordo includes no file names, commands or account details.",
                    "When you tap Show address on a photo or video, Ordo asks your device’s address service, "
                    "which usually sends the coordinates to Google.",
                    "A photo you share can also reveal where you took it. When you [share a photo you’ve "
                    "edited in Ordo](gallery), choose Edited and turn on “Remove location and camera details”. "
                    "This applies only to the edited copies. Unedited photos in the same selection keep their details.",
                    "If you choose cloud storage for a backup, the provider’s app uploads it. An app you share "
                    "files with may use its own service too. The [privacy policy](privacy) also explains what "
                    "a crash report contains.",
                ]),
                ("What happens when you change phones", [
                    "Android cloud backups and device transfers skip your settings, bookmarks, server passwords "
                    "and vault files. Uninstalling Ordo or clearing its app data deletes the files in the vault. "
                    "Take them out or [back up the vault](vault) first.",
                    "You open the vault with your screen lock. Ordo encrypts the files with AES-256-GCM and keeps "
                    "them in protected app storage. The key stays in Android Keystore on your device.",
                    "Save a ZIP backup to a USB drive or another location you choose. A password is required for "
                    "the vault and optional for ordinary folders. Ordo never saves it. Vault backups hide file "
                    "names and restore files directly into the vault. Restoring a backup leaves existing files intact.",
                ]),
                ("How to check the source code", [
                    "Ordo builds on Material Files by Hai Zhang, which provides storage access, archives and servers. "
                    "The music and video players, photo editor, AI assistant, storage analysis, vault and backups "
                    "were developed for Ordo.",
                    "The complete source is on [GitHub](https://github.com/BEKO2210/ordo). Compare the permissions "
                    "in the Android manifest with the Kotlin and Java code. The Gradle files list the libraries "
                    "and native components Ordo uses.",
                    "To build Ordo, install JDK 21 and the Android SDK. Run "
                    "`git clone --recurse-submodules https://github.com/BEKO2210/ordo.git`, then `cd ordo`. "
                    "Build with `./gradlew assembleDebug` and run the tests with `./gradlew testDebugUnitTest`.",
                    "Please [report security issues privately](https://github.com/BEKO2210/ordo/blob/main/SECURITY.md).",
                ]),
            ],
            "table": [
                ["Permission", "How Ordo uses it"],
                ["All files access", "Show, copy, move, rename, delete and back up files."],
                ["See installed apps", "List your apps and open files with an appropriate one."],
                ["Install and remove apps", "Install or uninstall an app when you start the action in Ordo."],
                ["Internet and Wi-Fi status", "Use servers, search the local network, play media on a TV and download AI models."],
                ["Notifications and background services", "Show progress and keep long jobs, music, video sound and the FTP server running."],
                ["Audio settings", "Send music unchanged to a USB audio device."],
                ["Fingerprint or screen lock", "Unlock the vault. Android checks your identity and only tells Ordo whether the check succeeded."],
                ["Shortcuts", "Add a shortcut to your home screen when you ask for one."],
                ["Termux", "Open a folder in the Termux terminal when you choose that option."],
            ],
            "faq": [
                ("How much does Ordo cost?",
                 "Ordo is free and open source. AI commands are free too. There are no in-app purchases or subscriptions."),
                ("Does Ordo track how I use the app?",
                 "No. Ordo has no ads, trackers or usage analytics."),
                ("Does Ordo go online in the background?",
                 "Ordo never starts a connection on its own. A download or FTP server you started can keep running in the background."),
                ("Can I access the vault after uninstalling Ordo?",
                 "No. Back up your files or move them out of the vault before uninstalling. You can restore a vault backup with its password."),
                ("Does this website use cookies?",
                 "No. It also loads no third-party content. GitHub Pages processes technical data such as your IP address to deliver the site."),
            ],
        },
    },
    "alternative": {
        "de": {
            "title": "Ordo als Alternative zu Files by Google für Android",
            "description": "Vergleiche Ordo und Files by Google bei Tresor, Sicherung, Medien und KI. So probierst du beide Apps aus und übernimmst Dateien aus dem sicheren Ordner.",
            "heading": "Ordo oder Files by Google?",
            "intro": (
                "Du möchtest Filme vom eigenen Server abspielen oder private Dateien auf einem USB-Stick sichern? "
                "Dafür ist Ordo eine kostenlose Alternative zu Files by Google."
            ),
            "sections": [
                ("Die beiden Dateimanager im Vergleich", [
                    "Dieser Vergleich stammt vom Ordo-Projekt. Die Angaben zu Files by Google beruhen auf "
                    "[Google Play](https://play.google.com/store/apps/details?id=com.google.android.apps.nbu.files) "
                    "und der [Google-Hilfe](https://support.google.com/files/?hl=de) vom 28. Dezember 2026. "
                    "Die Funktionen können sich ändern.",
                    "Files by Google ist eine Marke von Google LLC. Ordo ist unabhängig von Google.",
                ]),
                ("Welche App passt zu dir?", [
                    "Mit Ordo kannst du [Fotos bearbeiten, Musik hören und Videos abspielen](media), ohne die App "
                    "zu wechseln. Das Originalfoto bleibt erhalten. Beim Teilen wählst du zwischen "
                    "der bearbeiteten Fassung und dem Original. Den [Quelltext](private) "
                    "kannst du prüfen und die App selbst bauen.",
                    "Scannst du häufig Dokumente oder machst [Notizen in PDFs](https://support.google.com/files/answer/15949407?hl=de), "
                    "kannst du dafür Files by Google behalten. Ordo öffnet PDFs zum Lesen. Seine KI hilft beim "
                    "Ordnen von Dateien. In Files by Google beantwortet Gemini "
                    "[Fragen zu einem PDF](https://support.google.com/files/answer/15880481).",
                ]),
                ("So probierst du Ordo neben Files by Google aus", [
                    "Installiere Ordo über Google Play und erlaube den Dateizugriff. Öffne einen vertrauten Ordner, "
                    "suche nach einem Namen oder Text in einer Datei und probiere die Galerie und die Player aus. "
                    "Prüfe auch den Zugriff auf deine SD-Karte, deinen USB-Stick oder deinen Server.",
                    "Für die Einrichtung der [Offline-KI](offline) brauchst du rund 3 bis 5,7 GB freien Speicher. Darin "
                    "ist der einmalige Download des Sprachmodells (1,2 bis 2,6 GB) enthalten. Lade das Modell über WLAN "
                    "und probiere einen [Befehl mit Vorschau und Rückgängig](ai) an einer Kopie aus.",
                ]),
                ("Dateien aus dem sicheren Ordner übernehmen", [
                    "Andere Apps können die Dateien im [sicheren Ordner von Files by Google](https://support.google.com/files/answer/9935264?hl=de) "
                    "nicht öffnen. Wähle im Dreipunkt-Menü „Aus sicherem Ordner entfernen“ und bleib im Ordner, "
                    "bis die Übertragung abgeschlossen ist. "
                    "Am ursprünglichen Speicherort liegen sie wieder außerhalb des geschützten Ordners.",
                    "Verschiebe die Dateien nun in [Ordos Tresor](vault). Für die ZIP-Sicherung wählst du ein "
                    "Passwort und ein Ziel, etwa einen USB-Stick. Probiere das Wiederherstellen aus. Ordo lässt "
                    "vorhandene Dateien unangetastet.",
                    "Sichere auch alles, wovon du sonst keine Kopie hast. Entferne die bisherige App erst, "
                    "wenn du deine Dateien und Sicherungen geprüft hast.",
                ]),
            ],
            "table": [
                ["Bereich", "Ordo", "Files by Google"],
                ["Dateien", "Suche nach Namen und Inhalten, Speicheranalyse, Papierkorb, SD-Karten und USB-Sticks.",
                 "Suche, Aufräumvorschläge, Papierkorb, Kopieren und Verschieben in Ordner oder auf SD-Karten."],
                ["Archive und Dokumente", "ZIP, TAR und 7z erstellen und entpacken. In Ordo PDF suchen und Text kopieren. Notizen in Ordo Text schreiben.",
                 "Dateien komprimieren und entpacken, Dokumente scannen und PDFs mit Anmerkungen versehen."],
                ["Medien", "Galerie mit Fotoeditor, Playlists für Musik und Videos. Videos auch als Musik abspielen.",
                 "Musik und Videos offline abspielen."],
                ["Kosten", "Kostenlos, ohne Werbung, In-App-Käufe oder Abo. KI-Befehle inklusive.",
                 "Kostenlos und laut Google Play ohne Werbung."],
                ["Konto und Daten", "Lokale Dateien und Medien ohne Konto, Tracking oder Nutzungsanalyse.",
                 "Google-Konto für [Sicherungen in Google Drive](https://support.google.com/files/answer/9849042?hl=de). Laut Google Play kann die App unter anderem personenbezogene Daten und App-Aktivitäten erfassen."],
                ["KI", "Deutsche und englische Befehle tippen oder diktieren. Dateien offline finden, anzeigen, kopieren, verschieben, sortieren oder in den Papierkorb legen.",
                 "Fragen zu PDFs mit Gemini Advanced ab Android 15 laut Google-Hilfe."],
                ["Private Dateien", "Tresor mit AES-256-GCM und Bildschirmsperre. ZIP-Sicherung mit Passwort an einem Ort deiner Wahl.",
                 "Sicherer Ordner mit eigener PIN oder eigenem Muster. Für seinen Inhalt ist die Sicherung in Google Drive gesperrt."],
                ["Netzwerk und TV", "FTP, SFTP, SMB und WebDAV, eingebauter FTP-Server, Chromecast und Google TV.",
                 "Quick Share für Android-Geräte und Chromebooks in der Nähe. FTP, SFTP, SMB und WebDAV werden auf den geprüften Seiten nicht erwähnt."],
                ["Voraussetzungen", "Ab Android 7.0. Nur für KI-Befehle brauchst du arm64 mit Armv8.2-Dot-Product und mindestens 8 GB RAM.",
                 "[Ab Android 8.0](https://support.google.com/files/answer/9848742?hl=de)."],
                ["Sprachen", "Deutsch, Englisch, Chinesisch (vereinfacht und traditionell), Bengalisch, Französisch, Hindi, Indonesisch, Japanisch, Portugiesisch, Russisch und Spanisch.",
                 "Auf den geprüften Seiten fehlt eine vollständige Sprachliste."],
                ["Quelltext", "Auf GitHub unter GPL-3.0-or-later. Basiert auf Material Files von Hai Zhang.",
                 "Auf den geprüften Seiten ist kein Quelltext verlinkt."],
            ],
            "faq": [
                ("Muss ich mich für eine App entscheiden?",
                 "Nein. Du kannst beide Apps behalten und für jede Aufgabe die passende öffnen."),
                ("Brauche ich für Ordo ein Cloud-Konto?",
                 "Nein. Ordo bietet keinen eigenen Cloud-Speicher an. Wählst du ein Cloud-Ziel für eine Sicherung, übernimmt die App des Anbieters den Upload nach dessen Regeln."),
                ("Was passiert mit dem Tresor, wenn ich Ordo wieder entferne?",
                 "Beim Deinstallieren oder Löschen der App-Daten gehen die Dateien im Tresor verloren. Hole sie vorher heraus oder sichere sie mit einem Passwort."),
                ("Funktioniert Ordo auch ohne KI?",
                 "Ja. Du kannst ab Android 7.0 Dateien verwalten, Medien abspielen und Sicherungen erstellen, auch wenn dein Handy die KI-Befehle nicht unterstützt."),
            ],
        },
        "en": {
            "title": "Ordo, an alternative to Files by Google for Android",
            "description": "Compare Ordo and Files by Google for private files, backups, media and AI. Try both apps side by side and learn how to move files out of Safe folder.",
            "heading": "Ordo or Files by Google?",
            "intro": (
                "Want to play a film from your own server or back up private files to a USB drive? "
                "Ordo is a free alternative to Files by Google for both tasks."
            ),
            "sections": [
                ("The two file managers side by side", [
                    "The Ordo project wrote this comparison. The Files by Google column draws on "
                    "[Google Play](https://play.google.com/store/apps/details?id=com.google.android.apps.nbu.files) "
                    "and [Google’s help centre](https://support.google.com/files/?hl=en), checked on 28 December 2026. "
                    "Features can change.",
                    "Files by Google is a trademark of Google LLC. Ordo is independent of Google.",
                ]),
                ("Which app fits the way you work?", [
                    "With Ordo you can [edit photos, listen to music and play videos](media) in your file manager. "
                    "The photo editor keeps the original intact. Share the edited version or send the original. "
                    "You can also [inspect the source code](private) "
                    "and build the app yourself.",
                    "If you often scan documents or [annotate PDFs](https://support.google.com/files/answer/15949407?hl=en), "
                    "you may want to keep Files by Google for those tasks. Ordo opens PDFs for reading. Its AI helps "
                    "you organise files. In Files by Google, Gemini can [answer questions about a PDF](https://support.google.com/files/answer/15880481?hl=en).",
                ]),
                ("Try Ordo alongside Files by Google", [
                    "Install Ordo from Google Play and grant file access. Open a familiar folder, search for a name "
                    "or some text inside a file and try the gallery and media players. Check your SD card, USB drive "
                    "or server too if you use one regularly.",
                    "For [offline AI](offline), allow about 3 to 5.7 GB of free storage for setup, including the one-time "
                    "language model download (1.2 to 2.6 GB). Download over Wi-Fi and use a copy of a file to "
                    "[preview and undo a command](ai).",
                ]),
                ("Move your files out of Safe folder", [
                    "Other apps can’t open items in [Safe folder in Files by Google](https://support.google.com/files/answer/9935264?hl=en). "
                    "Choose Move out of Safe folder and stay in the folder until the transfer finishes. The files are now back in "
                    "their original location, outside the protected folder.",
                    "Move them into [Ordo’s vault](vault). Choose a password for the ZIP backup and save it somewhere "
                    "like a USB drive. Try restoring the backup. Ordo leaves existing files intact.",
                    "Back up anything else you have only one copy of. Check your files and backups before removing "
                    "your previous app.",
                ]),
            ],
            "table": [
                ["Feature", "Ordo", "Files by Google"],
                ["Files", "Search names and contents, analyse storage, use the trash, SD cards and USB drives.",
                 "Search, cleanup suggestions, trash and the option to copy or move files to folders or an SD card."],
                ["Archives and documents", "Create and extract ZIP, TAR and 7z archives. Search and copy text in Ordo PDF. Write notes in Ordo Text.",
                 "Compress and unzip files, scan documents and annotate PDFs."],
                ["Media", "Photo gallery and editor, music and video playlists. Play videos as music.",
                 "Offline music and video playback."],
                ["Cost", "Free, including AI commands. No ads, in-app purchases or subscriptions.",
                 "Free. Google Play lists the app as ad-free."],
                ["Account and data", "Local files and media without an account, tracking or analytics.",
                 "[Google Drive backups](https://support.google.com/files/answer/9849042?hl=en) require a Google Account. Google Play lists personal information and app activity among the data the app may collect."],
                ["AI", "Type or dictate commands in English or German to find, show, copy, move, sort or trash files offline.",
                 "Ask questions about PDFs with Gemini Advanced on Android 15 and up, according to Google Help."],
                ["Private files", "AES-256-GCM vault with your screen lock. Save a password-protected ZIP backup to a destination you choose.",
                 "Safe folder has its own PIN or pattern. You can’t back up its contents to Google Drive."],
                ["Network and TV", "FTP, SFTP, SMB and WebDAV, a built-in FTP server, Chromecast and Google TV.",
                 "Quick Share with nearby Android devices and Chromebooks. The pages reviewed don’t mention FTP, SFTP, SMB or WebDAV."],
                ["Requirements", "Android 7.0 and up. AI commands need arm64 with Armv8.2 dot-product support and at least 8 GB of RAM.",
                 "[Android 8.0 and up](https://support.google.com/files/answer/9848742?hl=en)."],
                ["Languages", "English, German, Chinese (Simplified and Traditional), Bengali, French, Hindi, Indonesian, Japanese, Portuguese, Russian and Spanish.",
                 "The pages reviewed don’t list all supported languages."],
                ["Source code", "On GitHub under GPL-3.0-or-later. Based on Material Files by Hai Zhang.",
                 "The pages reviewed don’t link to the app’s source code."],
            ],
            "faq": [
                ("Do I have to choose one app?",
                 "No. Keep both file managers and open whichever suits the task."),
                ("Do I need a cloud account for Ordo?",
                 "No. Ordo has no cloud storage service of its own. If you choose a cloud backup destination, the provider’s app uploads the file under its own privacy policy."),
                ("What happens to the vault if I remove Ordo?",
                 "Uninstalling Ordo or clearing its app data deletes the files in the vault. Move them out or make a password-protected backup first."),
                ("Can I use Ordo without AI?",
                 "Yes. You can manage files, play media and make backups on Android 7.0 and up even if your phone can’t run AI commands."),
            ],
        },
    },
    "media": {
        "de": {
            "title": "Ordo | Dateimanager für Fotos, Musik und Videos auf Android",
            "description": "Öffne Dateien von SD-Karte, USB-Stick oder Server. Lies PDFs, schreibe Notizen in Ordo Text, bearbeite Fotos und spiele Musik und Videos ab.",
            "heading": "Dateien, Fotos, Musik und Videos in einer App",
            "intro": (
                "Kopiere die Urlaubsfotos von der SD-Karte, bearbeite eine ganze Serie und spiel abends den "
                "Film vom Heimserver ab. Ordo für Android ist kostenlos und kommt ohne Werbung und Tracking aus."
            ),
            "sections": [
                ("Vom USB-Stick aufs Handy und zurück", [
                    "Auf der Startseite siehst du die Kategorien und wie viel Platz auf dem Handy, der SD-Karte "
                    "und dem USB-Stick belegt ist. Kopiere in beide Richtungen oder nutze den Stick für eine "
                    "[Sicherung](vault). Bei langen Übertragungen siehst du Tempo und Restzeit.",
                    "Im neuen Design siehst du unter „Zuletzt verwendet“ größere Vorschaubilder. Halte eine "
                    "Datei gedrückt und wähle „Im Ordner zeigen“. Ordo öffnet den Ordner, scrollt sanft zur "
                    "Datei und lässt sie zweimal aufleuchten. Bei ausgeschalteten Animationen bleibt sie kurz "
                    "farbig hinterlegt.",
                    "Mit einem Tipp auf das Haus neben dem Ordnerpfad kommst du direkt zur Startseite. "
                    "Auch in der Galerie und den Mediatheken findest du „Startseite“ im Menü.",
                    "Über „+“ und „Verweis“ legst du eine kleine Datei an, die einen anderen Ordner oder eine Datei öffnet. "
                    "Neue Verknüpfungen auf dem Startbildschirm öffnen ab Android 8 die App, die du für den Dateityp gewählt hast.",
                    "Suche nach Dateinamen oder Text in Dateien, auf Wunsch mit regulären Ausdrücken. Du kannst "
                    "die Treffer verschieben, teilen oder mehrere auf einmal nach einem Muster umbenennen. "
                    "In der App-Übersicht sicherst du APKs und deinstallierst Apps.",
                    "Die Speicheranalyse zeigt, welche Ordner und Dateitypen viel Platz brauchen. Prüfe große "
                    "Dateien, Duplikate, alte APKs und lange ungenutzte Dateien, bevor du etwas entfernst. "
                    "Was du in den Papierkorb legst, kannst du standardmäßig 30 Tage lang zurückholen.",
                ]),
                ("Eine ganze Fotoserie bearbeiten", [
                    "In [Ordo Bilder](gallery) findest du deine Aufnahmen nach Name, Datum oder Ordner. "
                    "Jeder Bildordner hat ein Album. "
                    "Du kannst mehrere Fotos zum Teilen oder Löschen markieren.",
                    "Im neuen Design zeigt die Zeitleiste große und kleine Kacheln. Ziehe beim Zuschneiden an "
                    "den Ecken oder Kanten des Rahmens. Ziehe in der Mitte, um den Ausschnitt zu verschieben.",
                    "Entferne Flecken und passe Licht, Farben, Kurven und HSL an. Mit Verlauf "
                    "und Pinsel bearbeitest du einzelne Bereiche. Probiere Looks und Effekte aus, übertrage "
                    "die Einstellungen auf die ganze Serie und exportiere Kopien.",
                    "Ist beim Teilen ein in Ordo bearbeitetes Bild dabei, wählst du „Bearbeitet“ oder „Original“. "
                    "Das geht auch bei mehreren Fotos. Die Originaldateien bleiben erhalten.",
                    "Auf 64-Bit-Geräten kannst du per [Offline-KI](offline) Motive freistellen, Objekte entfernen "
                    "oder Bilder vierfach vergrößern. Beim ersten Einsatz bestätigst du den jeweiligen Modell-Download. "
                    "Ordo speichert das Ergebnis als neue Datei.",
                ]),
                ("Musik hören und beim Hörbuch weitermachen", [
                    "[Ordo Musik](music) sortiert nach Titeln, Alben, Interpreten und Ordnern. Markiere mehrere Titel "
                    "und tippe auf „Abspielen“, um nur diese Auswahl zu hören. Der Player übernimmt die Farben des "
                    "Covers. Liedtexte mit Zeitangaben laufen aus der Musikdatei oder einer .lrc-Datei im Takt mit.",
                    "Bei Hörbüchern und Podcasts merkt sich Ordo, wo du aufgehört hast. Ändere das Tempo bei "
                    "gleicher Tonhöhe oder lass den Ton nach 15, 30, 45 oder 60 Minuten oder am Titelende "
                    "sanft ausblenden.",
                    "Ziehe die Kurve im 10-Band-Equalizer oder wähle eine Voreinstellung. ReplayGain und R128 "
                    "gleichen Lautstärkeunterschiede aus. Dazu kommen Mono, Balance ab Android 9, Hall, Raumklang, "
                    "Korrekturprofile für 500 Kopfhörermodelle und virtueller Raumklang für 5.1- und 7.1-Ton.",
                    "Höre über Bluetooth, ein Cast-Gerät oder den Fernseher. Für Hi-Res-Audio über einen "
                    "kompatiblen USB-DAC brauchst du Android 14 oder neuer.",
                ]),
                ("Den Film vom Heimserver ansehen", [
                    "Öffne ein Video vom Handy, von der SD-Karte, vom USB-Stick oder einer Netzwerkfreigabe. "
                    "[Ordo Video](video) merkt sich die Position, erkennt Serienfolgen am Dateinamen und markiert "
                    "gesehene Folgen. Du kannst Filme auch an Chromecast oder Google TV senden.",
                    "Spiele mehrere Videos nacheinander ab und wiederhole eines oder alle. Für später kannst du "
                    "lokale Videos in einer Wiedergabeliste speichern. Mit „Als Musik abspielen“ hörst "
                    "du den Ton eines Konzertvideos oder einer ganzen Liste in Ordo Musik.",
                    "Wähle die Tonspur und passe Stil und Verzögerung der Untertitel an. Sie können im Film stecken "
                    "oder als Datei danebenliegen. Wische für Helligkeit, Lautstärke und Spulen. Springe zu Kapiteln, "
                    "ändere das Tempo oder wiederhole eine Szene mit der A-B-Schleife. "
                    "Dazu gibt es Bild-in-Bild und einen Schlaf-Timer.",
                    "„Detail plus“ schärft kleine Videos, wenn dein Gerät schnell genug ist. Für klarere Stimmen "
                    "tippe bei „Dialog freistellen plus“ auf „Laden“ und bestätige den einmaligen Download des "
                    "rund 8 MB großen Modells.",
                ]),
                ("PDFs lesen und Notizen schreiben", [
                    "Tippe auf eine PDF-Datei. Im Betrachter Ordo PDF kannst du nach einem Wort suchen, Links "
                    "folgen und das Inhaltsverzeichnis öffnen, falls es eines gibt. Ein Tipp auf die Seite blendet "
                    "die Leiste aus. Bei geschützten Dateien fragt Ordo nach dem Passwort.",
                    "Halte ein Wort gedrückt, ziehe die Griffe bis zum Ende der gewünschten Stelle und kopiere den Text. "
                    "Bei gescannten Seiten ohne Text geht das nicht. Du kannst dunkle Seiten einschalten und zu einer "
                    "Seite springen. Bei PDFs aus einem normalen Ordner merkt sich Ordo die letzte Seite.",
                    "Öffne Ordo Text im Seitenmenü und füge die Stelle in eine Notiz ein. Die eigene App für Notizen, "
                    "Listen und Code sichert Entwürfe beim Tippen. Auch nach einem Absturz findest du sie unter „Nicht gespeichert“.",
                    "Bei Markdown wechselst du zwischen „Text“ und „Formatiert“. Im Code hebt Ordo einzelne Teile farbig hervor und markiert Fehler.",
                ]),
                ("Welche Formate Ordo öffnet", [
                    "Neben JPEG und PNG zeigt Ordo HEIC und HEIF, AVIF, JPEG XL, Ultra HDR und RAW-Vorschauen. "
                    "Für DivX, MPEG-2, VC-1 und 10-Bit-HEVC hat Ordo eigene Software-Decoder. HDR-Filme lassen "
                    "sich für normale Bildschirme umrechnen.",
                    "Du kannst ZIP-, TAR- und 7z-Archive erstellen und entpacken.",
                    "Tippst du auf eine ZIP-Datei, wählst du, ob du hineinschauen oder die Dateien in einen Ordner entpacken möchtest.",
                ]),
            ],
            "faq": [
                ("Wie finde ich Dateien auf meinem Server?",
                 "Verbinde Ordo über FTP, SFTP, SMB oder WebDAV mit dem Server. Umgekehrt können andere Geräte über Ordos eigenen FTP-Server auf Dateien zugreifen, solange du ihn eingeschaltet lässt."),
                ("Kann ich eine MP3 direkt im Musikplayer öffnen?",
                 "Ja. Du kannst Ordo Musik auch ein eigenes App-Symbol geben. Das geht ebenso für Ordo Bilder, Ordo Video und Ordo Text."),
                ("Kann ich ein Video aus dem Tresor ansehen?",
                 "Ja. Entsperre den Tresor und öffne das Video. Der Player liest die verschlüsselte Datei direkt. Bild-in-Bild und Hintergrundton bleiben für Tresorvideos ausgeschaltet."),
                ("Kann ich die 30 Tage im Papierkorb ändern?",
                 "Ja. In den Einstellungen legst du fest, wie lange Ordo die Dateien im Papierkorb aufbewahrt."),
            ],
        },
        "en": {
            "title": "Ordo | Android file manager for photos, music and video",
            "description": "Open files from an SD card, USB drive or server. Read PDFs, take notes in Ordo Text, edit photos and play music and videos on Android.",
            "heading": "Files, photos, music and video in one app",
            "intro": (
                "Copy your holiday photos from an SD card, edit the whole set and watch a film from your "
                "home server that evening. Ordo for Android is free, with no ads or tracking."
            ),
            "sections": [
                ("From USB drive to phone and back", [
                    "Home shows categories and how much space you’ve used on your phone, SD card and USB drive. "
                    "Copy files in either direction or use the drive for a [backup](vault). For long transfers "
                    "you can check the speed and time remaining.",
                    "In the New design, you’ll see larger previews under Recent files. Press and hold a file and choose "
                    "Show in folder. Ordo opens the folder, scrolls gently to the file and highlights it twice. "
                    "With motion off, you’ll see a brief, steady highlight.",
                    "Tap the house next to the folder path to go straight back to Home. You’ll also find Home "
                    "in the menus of the gallery and the music and video libraries.",
                    "Tap the plus button and choose Link to create a small file that opens another file or folder. "
                    "On Android 8 and later, new home screen shortcuts open files in the app you chose for that file type.",
                    "Search file names or text inside files, with optional regular expressions. Move or share "
                    "the results, or rename a batch of files using a pattern. Open the list of installed apps "
                    "to save APKs or uninstall apps.",
                    "Storage analysis shows which folders and file types take up the most space. Review large "
                    "files, duplicates, old APKs and files you haven’t used in a while before you remove anything. "
                    "By default you have 30 days to restore items from the trash.",
                ]),
                ("Edit a whole set of photos", [
                    "In [Ordo Images](gallery), find photos by name, date or folder. Each folder has its own album. "
                    "Select several photos to share or delete them together.",
                    "In the New design, the timeline mixes large and small tiles. Drag a corner or edge "
                    "to resize the crop frame, or drag inside it to move it.",
                    "Remove spots and adjust light, colour, curves and HSL. Use a gradient or brush to edit just part of the "
                    "picture. Try looks and effects, apply the same settings to the whole set and export copies.",
                    "If you’ve edited any of the photos in Ordo, choose Edited or Original when you share them. "
                    "This works for one photo or several. The original files stay intact.",
                    "On 64-bit devices, [offline AI](offline) can cut out a subject, remove objects or upscale "
                    "a photo by 4×. Each tool asks before downloading its model on first use and saves the "
                    "result as a new file.",
                ]),
                ("Play music and pick up an audiobook where you left off", [
                    "Browse [Ordo Music](music) by song, album, artist or folder. Select several songs and tap Play "
                    "to hear just those tracks. The player takes its colours from the cover. Timed lyrics scroll "
                    "along with the music, either from the track itself or from a separate .lrc file.",
                    "Ordo remembers your place in audiobooks and podcasts. Change the speed without changing the "
                    "pitch, or set the sleep timer to fade out after 15, 30, 45 or 60 minutes or at the end of the track.",
                    "Adjust the 10-band equalizer curve or choose a preset. ReplayGain and R128 even out volume "
                    "differences. You also get mono, balance on Android 9 and up, reverb, room sound, correction "
                    "profiles for 500 headphone models and virtual surround for 5.1 and 7.1 audio.",
                    "Listen over Bluetooth, on a cast device or on a TV. Hi-res audio through a compatible USB "
                    "DAC requires Android 14 or later.",
                ]),
                ("Watch a film from your home server", [
                    "Play a video from your phone, SD card, USB drive or network share. [Ordo Video](video) "
                    "remembers where you stopped, recognises episodes from file names and marks the ones you’ve "
                    "watched. You can also cast films to Chromecast or Google TV.",
                    "Play several videos in a row and repeat one or all of them. Save videos from your device "
                    "in a playlist for later. Choose Play as music to listen to a "
                    "concert video or a whole playlist in Ordo Music.",
                    "Choose an audio track and adjust subtitle timing and style. Subtitles can be embedded in "
                    "the film or stored in a file alongside it. Swipe to adjust brightness, change the volume "
                    "or seek. Jump to a chapter, change playback speed or repeat a scene with an A–B loop. "
                    "There’s also picture-in-picture and a sleep timer.",
                    "Detail plus sharpens low-resolution videos on devices fast enough to run it. For clearer "
                    "voices, tap Load under Dialogue isolation plus and confirm the one-time download. "
                    "The model is about 8 MB.",
                ]),
                ("Read PDFs and write notes", [
                    "Tap a PDF file to open it in the Ordo PDF viewer. Search for a word, follow links or open "
                    "the table of contents if the document has one. Tap the page to hide the toolbar. "
                    "Ordo asks for a password if the file needs one.",
                    "Press and hold a word, drag the handles to select a passage and copy it. This works on pages "
                    "with text, including scans with a text layer. You can turn on dark pages and jump to a page. "
                    "For PDFs in regular folders, Ordo remembers the last page you read.",
                    "Open Ordo Text from the side menu and paste the passage into a note. Ordo Text is a separate app "
                    "for notes, lists and code. It saves drafts as you type. Even after a crash, you’ll find them under “Not saved”.",
                    "For Markdown, switch between Text and Formatted to preview your writing. When you edit code, "
                    "Ordo highlights the syntax and marks errors.",
                ]),
                ("Which formats Ordo opens", [
                    "Alongside JPEG and PNG, Ordo displays HEIC and HEIF, AVIF, JPEG XL, Ultra HDR and RAW "
                    "previews. Software video decoders include DivX, MPEG-2, VC-1 and 10-bit HEVC. Ordo can "
                    "convert HDR films for standard displays.",
                    "You can create and extract ZIP, TAR and 7z archives.",
                    "Tap a ZIP file to choose whether to look inside or extract the files to a folder.",
                ]),
            ],
            "faq": [
                ("How do I access files on my server?",
                 "Connect to it over FTP, SFTP, SMB or WebDAV. You can also let another device access files on your phone by switching on Ordo’s FTP server. It runs only while you leave it on."),
                ("Can I open an MP3 in the music player?",
                 "Yes. You can give Ordo Music its own launcher icon, just like Ordo Images, Ordo Video and Ordo Text."),
                ("Can I watch a video from the vault?",
                 "Yes. Unlock the vault and open the video. The player reads the encrypted file directly. Picture-in-picture and background audio are disabled for vault videos."),
                ("Can I change how long files stay in the trash?",
                 "Yes. The default is 30 days. You can change that period in Settings."),
            ],
        },
    },
}
