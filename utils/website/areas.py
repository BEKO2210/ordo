"""German and English feature pages for Ordo."""

from .content import NewIn140

AREAS = {
    "gallery": {
        "de": {
            "title": "Ordo Bilder | Galerie und Fotoeditor für Android",
            "description": "Finde Fotos nach Datum, schneide sie zu und übertrage den Look auf eine Serie. Beim Teilen wählst du die bearbeitete Fassung oder das Original.",
            "heading": "Fotos bearbeiten und die Originale behalten",
            "intro": (
                "Auf den Urlaubsfotos stimmt das Licht am Strand, doch die Gesichter liegen im Schatten. "
                "In Ordo Bilder kannst du gezielt aufhellen, was zu dunkel ist."
            ),
            "sections": [
                ("Die Fotos vom Urlaub wiederfinden", [
                    "Öffne auf der Startseite „Bilder“ und suche nach „Juli 2025“ oder „1.7.–10.7.2025“. "
                    "Die Zeitleiste richtet sich nach dem Aufnahmedatum. Fehlt es, zählt die letzte Änderung der Datei.",
                    NewIn140(
                        "Im neuen Design stehen große und kleine Bilder nebeneinander. Ein Hochformat kann über "
                        "mehrere Zeilen reichen, ein Panorama über die ganze Breite. Beim Scrollen bleibt das Datum oben sichtbar."),
                    "Du kannst auch einen Teil des Dateinamens eingeben. Weißt du noch, in welchem Ordner die "
                    "Bilder liegen? Unter „Alben“ hat jeder Bildordner sein eigenes Album.",
                    NewIn140("Wenn du in der Zeitleiste keine Screenshots sehen möchtest, blende das Album in den Galerieeinstellungen aus."),
                    "Private Bilder kannst du im [verschlüsselten Tresor](vault) ablegen.",
                ]),
                ("Das Foto zuschneiden und ein Gesicht aufhellen", [
                    NewIn140(
                        "Öffne ein Foto und tippe auf „Bearbeiten“. Unter „Zuschnitt“ ziehst du an einer Ecke "
                        "oder Kante, um den Rahmen zu vergrößern oder zu verkleinern. Ziehe in der Mitte, um den "
                        "Rahmen zu verschieben. Wählst du 1:1, bleibt der Ausschnitt quadratisch.",
                        "Öffne ein Foto und tippe auf „Bearbeiten“. Unter „Zuschnitt“ legst du den Bildausschnitt "
                        "fest, indem du an den Ecken ziehst."),
                    NewIn140(
                        "Wähle im neuen Design „Nur ein Teil“ und dann „Kreis“. Lege den Kreis über das Gesicht "
                        "und erhöhe die Belichtung. Halte „Vorher“ gedrückt, um das Original zu sehen.",
                        "Wähle unter „Bereich“ die Option „Radialer Verlauf“. Lege den Verlauf über das Gesicht "
                        "und erhöhe die Belichtung."),
                    "Für einen hellen Himmel eignet sich ein Verlauf. Mit dem Pinsel kannst du den Umriss selbst "
                    "zeichnen. Über Kurven und HSL stimmst du Kontrast und einzelne Farben im ganzen Bild ab.",
                ]),
                ("Einen Look auf mehrere Bilder übertragen", [
                    "Wenn die Farben stimmen, wähle im Menü „Einstellungen kopieren“. Halte in der Galerie ein "
                    "Bild gedrückt, markiere die übrigen Aufnahmen und tippe auf „Einstellungen einfügen“.",
                    "Zuschnitt und Drehung übernimmst du auf Wunsch. Die Stellen, die du mit dem Heilpinsel "
                    "retuschiert hast, bleiben auf das erste Foto beschränkt.",
                ]),
                ("Bearbeitet oder im Original teilen", [
                    "Markiere die Fotos und tippe auf „Teilen“. Ist ein in Ordo bearbeitetes Bild dabei, erscheint "
                    "die Frage „Welche Fassung teilen?“ einmal für die ganze Auswahl. Das gilt in der Galerie, "
                    "in der Dateiliste, unter „Zuletzt verwendet“ und im Bildbetrachter.",
                    "Mit „Bearbeitet“ teilst du zum Beispiel nur den gewählten Ausschnitt. Wähle das Dateiformat "
                    "und schalte bei Bedarf „Standort und Kameradaten entfernen“ ein. Ordo erstellt zum Teilen "
                    "vorübergehende Kopien der bearbeiteten Fotos. Unbearbeitete Bilder gehen unverändert mit.",
                    "Mit „Original“ teilst du das vollständige Foto, auch die weggeschnittenen Teile. "
                    "Ordo speichert deine Änderungen getrennt vom Original.",
                    NewIn140(
                        "Willst du die bearbeitete Fassung als eigene Datei behalten? Wähle im neuen Editor "
                        "„Kopie speichern“ oder beim Einfügen der Einstellungen „Auch als Kopien exportieren“.",
                        "Willst du die bearbeitete Fassung als eigene Datei behalten? Wähle im Editor „Als Kopie exportieren“."),
                ]),
            ],
            "faq": [
                ("Kann ich HEIC-Fotos als JPEG speichern?",
                 "Ja. Ordo öffnet unter anderem HEIC und HEIF, AVIF und JPEG XL. Für die Kopie kannst du JPEG, PNG oder WebP wählen. Enthält das Bild transparente Bereiche, wechselt Ordo von JPEG zu PNG, damit diese erhalten bleiben."),
                ("Kann ich ein Foto direkt auf meinem Server bearbeiten?",
                 "Kopiere das Bild zuerst auf dein Gerät. Der Editor öffnet lokale Bilder. Das gilt auch für Fotos, die du aus einem Archiv entpackst."),
                ("Wie entferne ich den Hintergrund?",
                 NewIn140(
                     "Wähle im neuen Editor unter „KI“ die Option „Hintergrund entfernen“. Tippe auf „Freisteller speichern“, um ein PNG mit transparentem Hintergrund zu erhalten. Du brauchst ein 64-Bit-Gerät und beim ersten Mal einen Modell-Download.",
                     "Wähle im Editor unter „KI“ die Option „Motiv finden“. Tippe auf „Freisteller speichern“, um ein PNG mit transparentem Hintergrund zu erhalten. Du brauchst ein 64-Bit-Gerät und beim ersten Mal einen Modell-Download.")),
                ("Sind ausgeblendete Alben privat?",
                 NewIn140("Die Galeriesuche findet die Fotos weiterhin. Auch im Dateimanager bleiben sie sichtbar. Für private Bilder gibt es den verschlüsselten Tresor.")),
            ],
        },
        "en": {
            "title": "Ordo Images | Photo gallery and editor for Android",
            "description": "Find photos by date, crop a picture and apply your edits to a whole set. When you share, choose between the edited photos and the originals.",
            "heading": "Edit your photos and keep the originals",
            "intro": (
                "The beach looks just right in your holiday photos, but everyone’s face is in shadow. "
                "With Ordo Images you can brighten just the faces and leave the beach as it is."
            ),
            "sections": [
                ("Find the photos from your trip", [
                    "Open Images on the home screen and search for “July 2025” or “1.7.–10.7.2025” for the "
                    "first ten days of July. The timeline uses the date you took each photo. If that’s missing, "
                    "it uses the date the file last changed.",
                    NewIn140(
                        "In the New design, the timeline mixes large and small tiles. A portrait can span several "
                        "rows and a panorama can fill the width of the screen. The date stays at the top as you scroll."),
                    "You can also search for part of a file name. If you remember the folder, open Albums. "
                    "Each folder of pictures has its own album.",
                    NewIn140("To keep screenshots out of your timeline, hide their album in the gallery settings."),
                    "You can move private photos to the [encrypted vault](vault).",
                ]),
                ("Crop the photo and brighten a backlit face", [
                    NewIn140(
                        "Open a photo, tap Edit and choose Crop. Drag any corner or edge to resize the frame. "
                        "Drag inside it to move the whole frame. For a square crop, choose 1:1 and the frame "
                        "will stay square as you resize it.",
                        "Open a photo, tap Edit and choose Crop. Drag the corners to frame the shot."),
                    NewIn140(
                        "In the New design, choose “Only a part”, then Circle. "
                        "Position the circle over the face and raise the exposure. Press and hold Before to see the original.",
                        "Under Local, choose Radial gradient. Place it over the face and raise the exposure."),
                    "Try a gradient to tone down a bright sky, or paint a more precise outline with the brush. "
                    "Curves and HSL let you fine-tune contrast and individual colours across the whole photo.",
                ]),
                ("Give a set of photos the same look", [
                    "Once the colours look right, choose Copy settings from the menu. Back in the gallery, "
                    "press and hold one photo, select the others and tap Paste settings.",
                    "You can include the crop and rotation if you like. Ordo leaves out any touch-ups you made "
                    "with the healing brush.",
                ]),
                ("Share edited photos or originals", [
                    "Select your photos and tap Share. If you’ve edited any of them in Ordo, it asks “Share "
                    "which version?” once for the whole selection. You get the same choice in the gallery, "
                    "the file list, Recent files and the image viewer.",
                    "Choose Edited to send the photo as you cropped it. Pick a file format and "
                    "turn on “Remove location and camera details” if you like. Ordo makes temporary copies "
                    "of the edited pictures for sharing. Unedited photos go through unchanged.",
                    "Choose Original to send the full photo, including anything you cropped out. "
                    "Ordo saves your edits separately from the original.",
                    NewIn140(
                        "Want to keep the edited version as a separate file? Choose Save a copy in the new editor "
                        "or “Also export as copies” when pasting settings onto a group of photos.",
                        "Want to keep the edited version as a separate file? Choose Export a copy in the editor."),
                ]),
            ],
            "faq": [
                ("Can I save an HEIC photo as a JPEG?",
                 "Yes. Ordo opens HEIC and HEIF, AVIF and JPEG XL, among other formats. Export a copy as JPEG, PNG or WebP. If you choose JPEG for a transparent image, Ordo saves a PNG to preserve the transparency."),
                ("Can I edit a photo on my server?",
                 "Copy the picture to your device first. The editor works with local files. If the photo is inside an archive, extract it first."),
                ("How do I remove the background?",
                 NewIn140(
                     "In the new editor, open AI and choose Remove background. Tap Save cut-out to create a PNG with a transparent background. You’ll need a 64-bit device and a one-time model download.",
                     "In the editor, open AI and choose Find subject. Tap Save cut-out to create a PNG with a transparent background. You’ll need a 64-bit device and a one-time model download.")),
                ("Are hidden albums private?",
                 NewIn140("The pictures still appear in gallery searches and in the file manager. Use the encrypted vault for private photos.")),
            ],
        },
    },
    "music": {
        "de": {
            "title": "Ordo Musik | Offline-Musikplayer für Android",
            "description": "Höre MP3 und FLAC offline, erstelle Playlists und lies Songtexte im Takt. So stellst du den Equalizer ein und setzt Hörbücher an derselben Stelle fort.",
            "heading": "Musik und Hörbücher offline hören",
            "intro": (
                "Auf dem Heimweg läuft ein Album, abends noch ein Kapitel. Ordo Musik merkt sich deine Stelle "
                "im Hörbuch, auch wenn du zwischendurch Musik hörst."
            ),
            "sections": [
                ("Die eigene Musiksammlung öffnen", [
                    "Stöbere durch Alben und Interpreten oder öffne unter „Ordner“ die Sammlung, wie du sie "
                    "auf dem Handy oder der SD-Karte abgelegt hast. Du kannst direkt aus dem Dateimanager "
                    "einen Titel starten. Die übrigen Titel im Ordner kommen in der angezeigten Reihenfolge "
                    "in die Warteschlange.",
                    "Fehlt ein Ordner mit Aufnahmen? Öffne in Ordo Musik „Einstellungen“ und wähle "
                    "„Zusätzliche Musikordner“. Über „Ordner hinzufügen“ beziehst du auch die Unterordner ein.",
                ]),
                ("Eine Playlist für unterwegs anlegen", [
                    "Halte einen Titel gedrückt und wähle weitere aus. Tippe auf „Zur Wiedergabeliste …“ "
                    "und dann auf „Neue Wiedergabeliste“. Ordo speichert die Liste als M3U8 in Music/Playlists.",
                    "Die Liste enthält die Pfade zu deinen Liedern. Löschst du die Liste, bleiben die Lieder "
                    "erhalten. Willst du beides mitnehmen, [sichere den Ordner mit den Listen und die Musikdateien](vault).",
                    NewIn140(
                        "Auch ein Konzertvideo kann auf die Liste. Markiere es in [Ordo Video](video) und wähle "
                        "„Zur Musikliste hinzufügen…“. Ordo Musik spielt den Ton direkt aus der Videodatei ab."),
                ]),
                ("Mit dem Liedtext zum Refrain springen", [
                    "Lege neben Abend.mp3 eine Datei namens Abend.lrc mit Zeitmarken. Tippe im Player auf "
                    "„Liedtext“. Die aktuelle Zeile hebt sich beim Abspielen ab. Halte die erste Zeile des "
                    "Refrains gedrückt, um direkt dorthin zu springen.",
                    "Ordo liest auch eingebettete Liedtexte. Ohne Zeitmarken kannst du den Text in Ruhe mitlesen.",
                ]),
                ("Den Klang fürs nächste Album einstellen", [
                    "Öffne „Klang“ im Player. Wähle eine Voreinstellung oder passe die Kurve des "
                    "10-Band-Equalizers an. Wenn deine Titel ReplayGain-Werte enthalten, kann Ordo damit "
                    "Lautstärkesprünge zwischen den Liedern ausgleichen.",
                    "Zum Einschlafen kannst du eine Dauer oder das Ende des laufenden Titels wählen. "
                    "Der Einschlaf-Timer blendet den Ton vor der Pause langsam aus.",
                ]),
            ],
            "faq": [
                ("Welche Audioformate spielt Ordo ab?",
                 "Dazu gehören MP3, FLAC, AAC, M4A, Ogg Vorbis, Opus und WAV. Für Dateien auf dem Handy und der SD-Karte brauchst du weder ein Konto noch Internet."),
                ("Wann merkt sich Ordo die Stelle im Hörbuch?",
                 "Bei Dateien, die Android als Hörbuch oder Podcast erkennt, und bei Titeln ab 20 Minuten. Tippe einen angefangenen Titel an, um weiterzuhören. Mit „Von vorn“ setzt du die Stelle zurück."),
                ("Kann ich Cover und Songinfos ändern?",
                 "Ja. Öffne ab Android 8 im Menü des Titels „Infos bearbeiten“. Du kannst unter anderem MP3-, FLAC-, Ogg-Vorbis- und M4A-Dateien bearbeiten. Bei Opus und WAV kannst du die Angaben nur lesen."),
                ("Wirkt der Equalizer auch beim Streamen über Chromecast?",
                 "Nein. Wenn du einen Cast-Lautsprecher oder Fernseher auswählst, spielt dieses Gerät die Datei ab. Der Equalizer und ReplayGain wirken bei der Wiedergabe auf dem Handy."),
            ],
        },
        "en": {
            "title": "Ordo Music | Offline music player for Android",
            "description": "Play MP3 and FLAC files offline, build playlists and follow synced lyrics. Adjust the equalizer and pick up where you left off in an audiobook.",
            "heading": "Listen to music and audiobooks offline",
            "intro": (
                "An album on the way home, one more chapter before bed. Ordo Music remembers your place in "
                "each audiobook, even when you listen to music in between."
            ),
            "sections": [
                ("Browse the music you own", [
                    "Browse by album or artist, or open Folders to see your music the way you arranged it on "
                    "your phone or SD card. Play a song from the file manager and Ordo queues the tracks in "
                    "that folder in the order you see them.",
                    "Missing a folder of recordings? In Ordo Music, open Settings and choose Additional music "
                    "folders. Tap Add folder to include it and its subfolders in your library.",
                ]),
                ("Make a playlist for the road", [
                    "Press and hold a song, then select the others. Tap “Add to playlist…” and choose "
                    "New playlist. Ordo saves an M3U8 file in Music/Playlists.",
                    "The playlist stores the paths to your songs. Deleting the list leaves the songs in place. "
                    "To take both with you, [back up the playlist folder and the music files](vault).",
                    NewIn140(
                        "You can include a concert video too. Select it in [Ordo Video](video) and choose "
                        "“Add to music playlist…”. Ordo Music plays the audio directly from the video file."),
                ]),
                ("Jump to the chorus from the lyrics", [
                    "Put a file of timed lyrics called Evening.lrc in the same folder as Evening.mp3. Tap Lyrics "
                    "in the player. Ordo highlights each line as it plays. Press and hold the first line of the "
                    "chorus to jump straight to it.",
                    "Ordo can also read lyrics embedded in the song. If there are no timestamps, you can still "
                    "read along at your own pace.",
                ]),
                ("Tune the sound for your next album", [
                    "Open Sound in the player. Pick a preset or adjust the curve on the 10-band equalizer. "
                    "If your tracks have ReplayGain tags, Ordo can use them to even out volume changes between songs.",
                    "At bedtime, set the sleep timer for a particular duration or the end of the current track. "
                    "The sound fades out before playback pauses.",
                ]),
            ],
            "faq": [
                ("Which audio formats can I play?",
                 "Ordo plays MP3, FLAC, AAC, M4A, Ogg Vorbis, Opus and WAV, among others. You can listen to files on your phone or SD card without an account or internet access."),
                ("When does Ordo remember my place in an audiobook?",
                 "Ordo saves your place in files Android recognises as audiobooks or podcasts, and in tracks at least 20 minutes long. Tap a track to resume or choose “From the beginning” to start over."),
                ("Can I change cover art and song details?",
                 "Yes. On Android 8 and later, open the song’s menu and choose Edit info. You can edit MP3, FLAC, Ogg Vorbis and M4A files, among others. Details for Opus and WAV are read-only."),
                ("Does the equalizer work with Chromecast?",
                 "No. When you cast, the speaker or TV plays the file. The equalizer and ReplayGain apply when your phone handles playback."),
            ],
        },
    },
    "video": {
        "de": {
            "title": "Ordo Video | Android-Videoplayer mit Untertiteln und Cast",
            "description": NewIn140(
                "Erstelle Video-Playlists, höre Konzertvideos als Musik und sieh Filme vom Handy oder NAS mit Untertiteln auf Chromecast oder Google TV.",
                "Spiele Filme vom Handy oder NAS auf Chromecast oder Google TV ab. Passe Untertitel an, wechsle die Tonspur und schau Serien weiter."),
            "new_sections": (4,),
            "heading": "Videos vom Handy auf den Fernseher",
            "intro": (
                "Fang unterwegs eine Folge auf dem Handy an und schau sie zu Hause auf dem Fernseher zu Ende. "
                "Ordo Video übergibt den Film an der aktuellen Stelle und macht dein Handy zur Fernbedienung."
            ),
            "sections": [
                ("Filme vom Handy oder NAS abspielen", [
                    "Öffne eine Videodatei im internen Speicher, auf der SD-Karte oder direkt auf deinem "
                    "Server. Für die Wiedergabe im Netzwerk unterstützt Ordo SMB, SFTP, WebDAV und FTP.",
                    "Lege für den Filmordner auf deinem NAS ein Lesezeichen im [Dateimanager](media) an. Jetzt erscheint "
                    "in Ordo Video „Netzwerk“. Erst wenn du darauf tippst, liest Ordo den Ordner und die "
                    "direkt darunterliegenden Unterordner ein.",
                ]),
                ("Serien nach Staffel und Folge ordnen", [
                    "Benenne deine Dateien zum Beispiel Alpen S01E01.mkv und Alpen S01E02.mkv. Ab zwei "
                    "erkannten Folgen fasst Ordo sie als Serie zusammen. Für die Zuordnung zählen auch "
                    "Ordnernamen wie „Staffel 1“.",
                    "Tippe unter „Weiterschauen“ auf eine angefangene Folge, um an der letzten Stelle "
                    "einzusteigen. Nach einer abgeschlossenen Folge kann dort die nächste erscheinen.",
                    NewIn140("Auf dem Handy kannst du das Tempo von halber bis dreifacher Geschwindigkeit einstellen.",
                             "Auf dem Handy kannst du das Tempo von halber bis doppelter Geschwindigkeit einstellen."),
                ]),
                ("Untertitel hinzufügen und die Tonspur wechseln", [
                    "Lege Film.de.srt neben Film.mkv und öffne „Untertitel“ im Player. Dort findest du "
                    "auch die Spuren im Film. Hat die Datei einen anderen Namen, wähle „Untertitel laden…“.",
                    "Kommt der Text zu früh oder zu spät, passe die „Verzögerung“ an. Mit der Lese-Hilfe "
                    "können Zeilen aus Untertiteldateien länger stehen bleiben, wenn bis zur nächsten Zeile "
                    "Zeit ist. Bei mehrsprachigen Filmen wechselst du über „Tonspur“ die Sprache.",
                ]),
                ("Auf Chromecast oder Google TV weiterschauen", [
                    "Verbinde Handy und Fernseher mit demselben WLAN. Tippe im Player auf „Auf Fernseher "
                    "abspielen“ und wähle dein Gerät. Auf dem Handy kannst du pausieren, spulen und die "
                    "Lautstärke regeln.",
                    "Mit „Auf diesem Handy weiterschauen“ holst du den Film an der aktuellen Stelle zurück. "
                    "Er bleibt pausiert, bis du wieder auf Wiedergabe tippst.",
                ]),
                ("Eine Video-Playlist anlegen oder nur den Ton hören", [
                    "Halte in der Videobibliothek ein lokales Video gedrückt und markiere weitere. "
                    "Wähle im Menü „Zur Wiedergabeliste …“ und dann „Neue Wiedergabeliste“. Gib der Liste "
                    "einen Namen. Ordo speichert sie als M3U8-Datei in Movies/Playlists.",
                    "Öffne unter „Wiedergabelisten“ deine Liste und wähle „Wiedergabeliste sortieren“. Ziehe "
                    "die Einträge in die gewünschte Reihenfolge und tippe auf „Speichern“. Mit „Zufällig“ "
                    "mischt Ordo die Videos beim Abspielen.",
                    "Du möchtest unterwegs nur den Ton eines Konzertvideos hören? Wähle für die markierten Videos oder die "
                    "ganze Liste „Als Musik abspielen“. [Ordo Musik](music) spielt den Ton direkt aus den Videos. "
                    "Mit „Zur Musikliste hinzufügen…“ kannst du sie auch zusammen mit deinen Liedern hören.",
                ]),
            ],
            "faq": [
                ("Warum läuft ein Video auf dem Handy, aber nicht auf dem Fernseher?",
                 "Ordo kann MP4, M4V, MOV, WebM und MKV an den Fernseher senden. Der Fernseher muss auch die Bild- und Tonformate in der Datei unterstützen. Auf dem Handy hat Ordo eigene Decoder, etwa für DivX, MPEG-2, VC-1 und 10-Bit-HEVC."),
                ("Welche Untertiteldateien kann ich verwenden?",
                 "Auf dem Handy liest Ordo SRT, WebVTT, ASS, SSA und TTML. Beim Übertragen auf den Fernseher eignen sich SRT- und VTT-Dateien im Ordner des Films."),
                ("Wie höre ich leise Dialoge besser?",
                 "Öffne im Player „Klang“ und probiere den Dialog-Verstärker. Auf geeigneten 64-Bit-Geräten gibt es zusätzlich „Dialog freistellen plus“ für Ton mit 48 kHz. Das optionale Modell lädt Ordo einmalig nach deiner Bestätigung herunter und nutzt es dann offline."),
                ("Kann ich verhindern, dass Ordo meine Abspielposition speichert?",
                 "Ja. Öffne über das Zahnrad die Einstellungen von Ordo Video. Unter „Datenschutz“ kannst du „Keine Stellen merken“ einschalten und die bisherigen Einträge in „Weiterschauen“ löschen."),
            ],
        },
        "en": {
            "title": "Ordo Video | Android video player with subtitles and Cast",
            "description": NewIn140(
                "Build video playlists, listen to concert videos as music and watch films from your phone or NAS with subtitles on Chromecast or Google TV.",
                "Watch films from your phone or NAS on Chromecast or Google TV. Adjust subtitles, change audio tracks and pick up a series where you left off."),
            "new_sections": (4,),
            "heading": "Play videos from your phone on TV",
            "intro": (
                "Start an episode on the train and finish it on the sofa. Ordo Video picks up at the same "
                "point on your TV, and your phone becomes the remote."
            ),
            "sections": [
                ("Play a film from your phone or NAS", [
                    "Open a video in internal storage, on your SD card or directly on your server. "
                    "Ordo supports network playback over SMB, SFTP, WebDAV and FTP.",
                    "Bookmark the film folder on your NAS in the [file manager](media). Network will appear in Ordo Video. "
                    "When you tap it, Ordo checks the bookmarked folder and one level of subfolders for videos.",
                ]),
                ("Group a series by season and episode", [
                    "Try file names such as Alps S01E01.mkv and Alps S01E02.mkv. Once Ordo recognises at least "
                    "two episodes, it groups them into a series. It also picks up season numbers from folder "
                    "names such as “Season 1”.",
                    "Tap an unfinished episode under Continue watching to go straight to where you left off. "
                    "When you finish an episode, Ordo can suggest the next one there.",
                    NewIn140("On your phone, you can adjust playback speed from 0.5× to 3×.",
                             "On your phone, you can adjust playback speed from 0.5× to 2×."),
                ]),
                ("Add subtitles and switch audio tracks", [
                    "Put Film.en.srt alongside Film.mkv, then open Subtitles in the player. You’ll also see "
                    "any subtitle tracks built into the film. If the file has a different name, choose "
                    "“Load subtitles…”.",
                    "Use Delay if the text appears too early or too late. For separate subtitle files, "
                    "Reading aid can keep a line on screen longer if there’s time before the next one. "
                    "To change the spoken language, open Audio track and pick one of the available tracks.",
                ]),
                ("Keep watching on Chromecast or Google TV", [
                    "Connect your phone and TV to the same Wi-Fi network. Tap “Play on a TV” in the player "
                    "and select your device. Use your phone to pause, skip ahead or adjust the volume.",
                    "Choose “Watch on this phone” to bring the film back to your phone at the same point. "
                    "It stays paused until you tap Play.",
                ]),
                ("Make a video playlist or listen to the audio", [
                    "In Ordo Video, press and hold a video stored on your device, then select the others. "
                    "Open the menu, choose “Add to playlist…” and tap New playlist. Give it a name. "
                    "Ordo saves it as an M3U8 file in Movies/Playlists.",
                    "Find your list under Playlists and choose Reorder playlist. Drag the videos into the "
                    "order you want and tap Save. To play them in a random order, tap Shuffle.",
                    "Want to listen to a concert on the way home? Choose Play as music for the selected videos "
                    "or a whole playlist. [Ordo Music](music) plays the audio directly from the videos. "
                    "Choose “Add to music playlist…” to hear them alongside your songs.",
                ]),
            ],
            "faq": [
                ("Why does a video play on my phone but not on my TV?",
                 "Ordo can cast MP4, M4V, MOV, WebM and MKV files. Your TV also needs to support the video and audio codecs inside the file. On your phone, Ordo has its own decoders for formats such as DivX, MPEG-2, VC-1 and 10-bit HEVC."),
                ("Which subtitle files can I use?",
                 "On your phone, Ordo reads SRT, WebVTT, ASS, SSA and TTML. For casting, put an SRT or VTT file in the same folder as the film."),
                ("How can I make quiet dialogue easier to hear?",
                 "Open Sound in the player and try Clear dialogue. On supported 64-bit devices, Dialogue isolation plus also works with 48 kHz audio. It uses an optional model that runs offline after a one-time download you approve."),
                ("Can I stop Ordo from saving my place?",
                 "Yes. Tap the gear in Ordo Video to open Settings. Under Privacy, turn on “Don’t remember places”. You can also clear the entries in Continue watching."),
            ],
        },
    },
    "ai": {
        "de": {
            "title": "Ordo | Dateien mit KI-Befehlen finden und sortieren",
            "description": "Lerne an Beispielen, wie du mit Ordos KI-Befehlen PDFs findest, MP3s verschiebst und Downloads sortierst. Prüfe die Vorschau und nimm Änderungen zurück.",
            "heading": "Downloads mit KI-Befehlen aufräumen",
            "intro": (
                "„Verschiebe alle MP3s aus Download nach Musik.“ In diesem Satz steckt schon alles, was "
                "Ordo für den Auftrag braucht. Du siehst vorab, welche Dateien den Ordner wechseln würden."
            ),
            "sections": [
                ("Den ersten Befehl eingeben", [
                    "Tippe auf der Startseite auf den Zauberstab in der Suchleiste. Beim ersten Mal prüft "
                    "Ordo dein Gerät und bietet dir den Download des Sprachmodells an. Die [Voraussetzungen "
                    "für die Offline-KI](offline) kannst du vorab nachlesen.",
                    "Wähle ein Beispiel oder tippe deinen eigenen Satz ein. Auch über die Diktierfunktion "
                    "deiner Tastatur kannst du einen Befehl eingeben.",
                ]),
                ("Erst einmal nach Dateien suchen", [
                    "Probiere „Zeig mir die PDFs von letzter Woche“. Ordo öffnet eine Trefferliste, ohne "
                    "Dateien zu verändern. Für „letzte Woche“ zählt die letzte Änderung zwischen Montag und "
                    "Sonntag der Vorwoche.",
                    "Wenn du eine Rechnung suchst, hilft ein Wort aus dem Dateinamen. In reinen Textdateien "
                    "kann Ordo auch den Inhalt durchsuchen. Bei PDF- und Office-Dateien zählt nur der Name.",
                ]),
                ("Quelle, Ziel und Dateiart nennen", [
                    "Mit „Kopiere die PDFs aus Download nach Dokumente“ behältst du die Dateien auch in "
                    "Download. Sollen sie nur noch im Zielordner liegen, beginne mit „Verschiebe“. Bei "
                    "mehrdeutigen Ordnernamen fragt Ordo nach.",
                    "Willst du den Ordner selbst ordnen, probiere „Räum Download nach Art auf“. Ordo schlägt "
                    "Unterordner für die verschiedenen Dateiarten vor. Die Suche erfasst auch Unterordner, "
                    "Änderungen betreffen nur Dateien direkt im genannten Ordner.",
                ]),
                ("Die Vorschau prüfen und bestätigen", [
                    "Das Modell kann sich irren. Prüfe Aktion, Ordner, Anzahl und Größe. Bei neun Treffern "
                    "öffnet „Alle 9 Dateien anzeigen“ die vollständige Liste mit Namen, Ordnern und Größen. "
                    "Mit „Ändern“ kannst du den Auftrag korrigieren.",
                    "Erst wenn du bestätigst, führt Ordo den Plan aus. Über „Rückgängig“ im Ergebnis kannst du "
                    "die Änderung zurücknehmen. Eine inzwischen veränderte oder ersetzte Datei lässt Ordo dabei aus.",
                ]),
            ],
            "faq": [
                ("Welche Sprachen versteht der KI-Assistent?",
                 "Schreibe Befehle auf Deutsch oder Englisch. Das gilt für alle zwölf Sprachvarianten der App, auch wenn du die Oberfläche zum Beispiel auf Französisch eingestellt hast."),
                ("Was passiert, wenn der Zielordner schon eine Datei gleichen Namens enthält?",
                 "Ordo überspringt die Datei. Die vorhandene Datei bleibt unverändert."),
                ("Kann ich mit einem Befehl Dateien endgültig löschen?",
                 "Nein. Ein Löschbefehl verschiebt Dateien nach deiner Bestätigung in den Papierkorb. Ist er ausgeschaltet, lehnt Ordo den Auftrag ab. Bei mehr als 50 Dateien fragt Ordo ein zweites Mal nach."),
                ("Kann ich mit „Verschiebe sie“ auf eine frühere Suche verweisen?",
                 "Ordo merkt sich frühere Aufträge nicht. Nenne die Dateien und Ordner im neuen Befehl erneut oder markiere die Treffer direkt in der Dateiliste."),
                ("Welches Gerät brauche ich für KI-Befehle?",
                 "Ordo prüft, ob dein Gerät einen 64-Bit-Arm-Prozessor mit Armv8.2-Dot-Product-Unterstützung und mindestens 8 GB RAM (ab Ordo 1.5.1, vorher 10 GB) hat. Für die Einrichtung brauchst du je nach Arbeitsspeicher rund 3 bis 5,7 GB freien Speicher. Nach dem einmaligen Download von 1,2 bis 2,6 GB laufen die Befehle offline."),
            ],
        },
        "en": {
            "title": "Ordo | How to find and sort files with AI commands",
            "description": "Try AI commands to find PDFs, move MP3s and sort downloads on Android. Learn how to check the file list before you confirm and undo a change afterwards.",
            "heading": "Tidy up your downloads with AI commands",
            "intro": (
                "“Move all MP3s from Download to Music.” That’s enough for Ordo to suggest a move. "
                "You get to see exactly which files would change folders before you decide."
            ),
            "sections": [
                ("Enter your first command", [
                    "On the home screen, tap the wand in the search bar. The first time you do this, Ordo "
                    "checks your device and offers to download the language model. You can [check the offline "
                    "AI requirements](offline) in advance.",
                    "Pick an example or type a command in your own words. You can also use your keyboard’s "
                    "dictation feature.",
                ]),
                ("Start with a search", [
                    "Try “Show me last week’s PDFs”. Ordo opens a list of results without changing any files. "
                    "It looks for files last modified between Monday and Sunday of the previous week.",
                    "Looking for an invoice? Include a word from the file name. Ordo can look inside plain "
                    "text files too. For PDF and Office documents, it searches names only.",
                ]),
                ("Name the files and both folders", [
                    "“Copy the PDFs from Download to Documents” leaves the originals in Download. "
                    "Start with “Move” if you only want them in the destination folder. If several folders "
                    "have the same name, Ordo asks which one you mean.",
                    "To organise files in place, try “Tidy up Download by type”. Ordo suggests subfolders "
                    "for different file types. Searches include subfolders, but changes apply only to files "
                    "directly inside the folder you name.",
                ]),
                ("Review the plan and confirm", [
                    "The model can make mistakes. Check the action, folders, file count and total size. "
                    "For nine matches, tap “Show all 9 files” to see each file’s name, folder and size. "
                    "Tap Change to revise the command.",
                    "Ordo waits for your confirmation before carrying out the plan. Tap Undo on the results "
                    "screen to reverse the change. Ordo skips files that have since been changed or replaced.",
                ]),
            ],
            "faq": [
                ("Which languages does the AI assistant understand?",
                 "Ordo understands commands in English and German, whichever of the 12 language options you choose for the interface."),
                ("What if a file with the same name is already in the destination folder?",
                 "Ordo skips that file and leaves the existing one untouched."),
                ("Can an AI command permanently delete files?",
                 "No. A delete command moves files to the trash after you confirm. If the trash is off, Ordo declines the request. For more than 50 files, Ordo asks you to confirm a second time."),
                ("Can I say “Move them” after a search?",
                 "Ordo doesn’t remember earlier requests. Name the files and folders again in the new command or select the results directly in the file list."),
                ("What kind of phone do I need for AI commands?",
                 "Ordo checks for a 64-bit Arm processor with Armv8.2 dot-product support and at least 8 GB of RAM (from Ordo 1.5.1 on, before that 10 GB). You’ll need about 3 to 5.7 GB of free storage during setup, depending on your memory. After a one-time download of 1.2 to 2.6 GB, commands work offline."),
            ],
        },
    },
    "vault": {
        "de": {
            "title": "Ordo | Verschlüsselter Tresor und USB-Backup für Android",
            "description": "Verschiebe private Dateien in den Tresor, sichere sie als ZIP mit Passwort auf einem USB-Stick und stelle sie beim Handywechsel wieder her.",
            "heading": "Den Tresor aufs neue Handy mitnehmen",
            "intro": (
                "Dein Tresor gehört zu diesem Gerät. Damit deine privaten Dateien beim Handywechsel mitkommen, "
                "sichere sie vorher mit einem eigenen Passwort."
            ),
            "sections": [
                ("Private Dateien in den Tresor verschieben", [
                    "Richte eine Bildschirmsperre ein. Markiere im Dateimanager zum Beispiel einen Scan "
                    "oder ein Foto, tippe auf „In den Tresor“ und bestätige. Ordo verschlüsselt die Datei "
                    "mit AES-256-GCM und entfernt sie aus ihrem bisherigen Ordner.",
                    "Bei einem [bearbeiteten Foto](gallery) nimmt Ordo die gespeicherten Einstellungen mit. "
                    "Im Tresor siehst du das Original. Holst du das Bild zurück in seinen Ordner, siehst du "
                    "auch deine Bearbeitung wieder.",
                    "Du öffnest den Tresor mit deiner Bildschirmsperre oder deinem Fingerabdruck. Der Schlüssel "
                    "im Android Keystore bleibt auf dem Gerät. Wenn du Ordo deinstallierst oder die App-Daten "
                    "löschst, gehen ungesicherte Tresordateien verloren.",
                ]),
                ("Ein ZIP-Backup auf einen USB-Stick schreiben", [
                    "Schließe den Stick an und öffne „Sicherung“. Wähle „USB-Stick“ und prüfe unter "
                    "„Was sichern?“, ob der Tresor und alle gewünschten Ordner angehakt sind. "
                    "Über „Ordner hinzufügen“ kannst du weitere Ordner auswählen.",
                    "Für eine Sicherung mit Tresor brauchst du ein Passwort mit mindestens 12 Zeichen. "
                    "Gib es zweimal ein und tippe auf „Jetzt sichern“. Entsperre den Tresor und wähle den "
                    "Stick in der Android-Speicherauswahl.",
                    "Lass den Stick angeschlossen, bis die Sicherung fertig ist. Prüfe in der Abschlussmeldung, "
                    "ob Ordo Dateien ausgelassen hat.",
                ]),
                ("Die Sicherung auf dem neuen Gerät einspielen", [
                    "Richte auf dem neuen Gerät eine Bildschirmsperre ein und schließe den Stick an. "
                    "Öffne in Ordo „Sicherung“ und tippe auf "
                    "„ZIP-Sicherung auswählen“. Gib das Passwort der Sicherung ein. Ordo prüft das Archiv "
                    "und zeigt dir eine Vorschau.",
                    "Prüfe die Anzahl der Dateien und tippe auf „Jetzt wiederherstellen“. Entsperre den "
                    "Tresor auf dem neuen Gerät. Die privaten Dateien landen wieder im Tresor, die übrigen "
                    "in ihren Ordnern. Prüfe das Ergebnis, bevor du das alte Handy zurücksetzt.",
                ]),
            ],
            "faq": [
                ("Brauche ich für jedes Backup ein Passwort?",
                 "Bei normalen Ordnern ist es optional. Schaltest du „Mit Passwort verschlüsseln“ ein, brauchst du mindestens 8 Zeichen. Sobald der Tresor dabei ist, verlangt Ordo mindestens 12 Zeichen."),
                ("Welche Dateinamen sieht man im ZIP?",
                 "Tresordateien tragen Nummern. Ihre Namen und Pfade stehen in einem verschlüsselten Verzeichnis im Archiv. Bei gewöhnlichen Ordnern bleiben die Dateinamen auch mit Passwort lesbar."),
                ("Kann ich das Backup mit meiner Bildschirmsperre öffnen?",
                 "Nein. Für das verschlüsselte ZIP brauchst du das Passwort der Sicherung. Wenn du es vergessen hast und den Tresor noch öffnen kannst, erstelle mit einem neuen Passwort eine neue Sicherung."),
                ("Überschreibt Ordo beim Wiederherstellen vorhandene Dateien?",
                 "Nein. Liegt im Zielordner eine gleichnamige Datei mit demselben Inhalt, überspringt Ordo sie. Bei anderem Inhalt bleiben beide erhalten. Die wiederhergestellte Datei heißt dann zum Beispiel „Rechnung (restored).pdf“."),
                ("Kann ich ohne USB-Stick sichern?",
                 "Ja. Du kannst eine SD-Karte oder einen anderen Ort in Androids Speicherauswahl wählen. Wählst du einen Cloud-Dienst, kann dieser das Archiv hochladen."),
            ],
        },
        "en": {
            "title": "Ordo | Encrypted file vault and USB backup for Android",
            "description": "Move private files into an encrypted vault, back them up to a USB drive as a password-protected ZIP and restore them when you switch phones.",
            "heading": "Take your vault to a new phone",
            "intro": (
                "Your vault is tied to this device. Before you switch phones, make a backup with its own "
                "password so you can take your private files with you."
            ),
            "sections": [
                ("Move private files into the vault", [
                    "Set up a screen lock. In the file manager, select a scan or photo, tap Move to vault "
                    "and confirm. Ordo encrypts the file with AES-256-GCM and removes it from its original folder.",
                    "When you move a photo you’ve [edited in Ordo](gallery), the saved settings go with it. "
                    "You’ll see the original in the vault. Move the photo back to its folder and your edits "
                    "will show up again.",
                    "Unlock the vault with your screen lock or fingerprint. The key in Android Keystore stays "
                    "on the device. If you uninstall Ordo or clear its app data, you’ll lose any vault files "
                    "you haven’t backed up.",
                ]),
                ("Save a ZIP backup to a USB drive", [
                    "Plug in the drive and open Backup. Choose USB drive. Under “What to back up?”, check "
                    "that the vault and all the folders you want are selected. Tap Add folder to include others.",
                    "A backup that includes your vault needs a password of at least 12 characters. Enter it "
                    "twice and tap Back up now. Unlock your vault and select the drive in Android’s file picker.",
                    "Leave the drive connected until the backup finishes. Check the summary for any files "
                    "Ordo skipped.",
                ]),
                ("Restore your backup on the new phone", [
                    "Set up a screen lock on the new phone and connect the drive. Open Backup in Ordo and tap "
                    "Choose backup ZIP. "
                    "Enter your backup password. Ordo checks the archive and shows you a preview.",
                    "Check the file count and tap Restore now. Unlock the vault on the new device. Your "
                    "private files go back into the vault and the rest return to their folders. Check the "
                    "restored files before you reset your old phone.",
                ]),
            ],
            "faq": [
                ("Does every backup need a password?",
                 "For ordinary folders it’s optional. If you choose Encrypt with a password, use at least 8 characters. When you include the vault, Ordo requires at least 12 characters."),
                ("Can someone see file names inside the ZIP?",
                 "Ordo numbers the vault files and stores their names and paths in an encrypted index. File names from ordinary folders remain visible even if you set a password."),
                ("Can I use my screen lock to open the backup?",
                 "No. You need the backup password to open the encrypted ZIP. If you’ve forgotten it and can still unlock your vault, make a fresh backup with a new password."),
                ("Will restoring a backup overwrite existing files?",
                 "No. If the destination folder already contains a file with the same name and contents, Ordo skips it. If the contents differ, you keep both. The restored copy gets a name such as “Invoice (restored).pdf”."),
                ("Can I back up without a USB drive?",
                 "Yes. Choose an SD card or another location in Android’s file picker. If you choose a cloud service, it may upload the archive."),
            ],
        },
    },
}
