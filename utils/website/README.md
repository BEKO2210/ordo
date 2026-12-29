# Ordo im Web

Die statischen Seiten in [docs](../../docs) funktionieren direkt auf GitHub Pages unter [beko2210.github.io/ordo/](https://beko2210.github.io/ordo/). Der Webserver braucht weder Python noch einen Build. Der Generator dient der Pflege der ausgelieferten Dateien.

## Entwurf

Ein blauer Ordner rahmt die echte Android-Startseite ein und greift das Ordo-Logo auf.
Neben dem Bild steht, dass Ordo deine Dateien kostenlos und ohne Werbung verwaltet, und ein Tipp führt zu Google Play.
Fünf bebilderte Links führen zu den Funktionen, die vier Ratgeber folgen weiter unten.
Am Meer wächst ein Foto aus der Galerie, die Sonne erreicht die Wange und zuletzt leuchten die Augen auf.
Jede weitere Bewegung folgt einer Handlung in Ordo, während die Anleitung an ihrem Platz bleibt.

## Stand vom 29. Dezember 2026

**Die erzeugten Seiten beschreiben die Play-Version 1.3.10.** Grundlage ist der vorgegebene Veröffentlichungsstand. Die App auf diesem Branch steht in [app/build.gradle](../../app/build.gradle) auf 1.4.0. Abgeglichen wurde mit dem Code von v1.3.10 (`cbc3cf9e7`). Der bestehende Home-Screenshot zeigt bereits das dort verfügbare neue Design mit den kleineren Vorschauen. Die zwölf App-Sprachen ergeben sich aus den Ressourcen und [Übersetzungstests](../translations/README.md). KI-Befehle verstehen Deutsch und Englisch. Sie setzen mindestens 10 GB RAM, einen 64-Bit-Arm-Prozessor mit Dot Product und einen einmaligen Download von etwa 2,6 GB voraus.

### Änderungen an den bestehenden Seiten

- **Startseite** bietet direkt nach dem Download eine kurze Liste der fünf Bereiche. Die vier Ratgeber stehen zwischen Datenschutz und häufigen Fragen. Die Speicheranalyse sortiert Beispieldateien nach Typ. Jeder Stapel zeigt auf Wunsch die drei größten Dateien. Neue Abschnitte zeigen den Weg vom Satz zum Dateiplan und die Bearbeitung eines Gegenlichtporträts. Links führen direkt zu den Werkzeugen und den Systemanforderungen.
- **Galerie und Bildeditor** zeigen dasselbe Porträt in voller Abschnittsbreite mit drei kurzen Schritten ohne Nummern. Ein Satz erklärt die Pinselstriche. Die genauen Werte und der abweichende Name des Werkzeugs stehen unter „Alle Einstellungen“. Unter dem Foto lassen sich sechs Werkzeuge auf einer gemeinsamen Fläche ausprobieren oder nachlesen. Jedes nennt den Download und erklärt, was auf dem Handy passiert. Beim Teilen eines oder mehrerer bearbeiteter Bilder gilt die Wahl zwischen bearbeiteter Fassung und Original für die ganze Auswahl. Das gilt seit 1.3.10 für Galerie, Dateiliste, zuletzt verwendete Dateien und Bildbetrachter.
- **KI-Befehle** ersetzen die frühere Abbildung und den Testclip durch eine ausdrücklich gekennzeichnete Demo. Auf der Startseite und in der Anleitung kannst du Fotos oder MP3-Dateien verschieben und PDFs kopieren. Der Plan zeigt die Dateinamen vor der Bestätigung. Neun Fotos stehen in drei Reihen neben dem Ordner. Jedes Bild hebt für 790 ms ab und fliegt auf einer eigenen Kurve hinter die Ordnerklappe. Der ganze Ablauf dauert 3,61 Sekunden. Beim Kopieren bleiben die Originale liegen. Rückgängig führt die Bewegung zurück. Die Vorschaubilder für geteilte Links zur Demo und zum Offline-Ratgeber sind ebenfalls aktualisiert.
- **Musik** verbindet drei echte Equalizer-Kurven aus `AudioSettings.kt` mit einem veränderbaren Zehn-Band-Equalizer. Die Welle betont tiefe oder hohe Anteile desselben Signals. Die Hörprobe entsteht mit Web Audio erst auf Wunsch.
- **Video** führt das Licht vom Handy auf den Fernseher im Abendzimmer. Ein selbst gezeichneter, stummer Film läuft auf mehreren Ebenen. Das Handy wird zur Fernbedienung. Wiedergabe und Position ändern den Film, die Lautstärke erscheint auf dem Bildschirm. Die Video-Playlists und „Als Musik abspielen“ sind für 1.4.0 gekennzeichnet.
- **Tresor und Sicherung** zeigen beim Schließen der Tür, wie die Namen Buchstabe für Buchstabe unlesbar werden. Zum Öffnen hältst du das Fingerabdruckfeld kurz gedrückt. Die Demo misst nur die Dauer. Die Anleitung führt von der Sicherung mit Passwort auf USB bis zur Wiederherstellung.
- **Vier Ratgeber** behalten ihre acht Adressen. Die Datei- und Medienübersicht zeigt Speicheranalyse, Bildauswahl, Klang, TV und Archivinhalt. Der Offline-KI-Ratgeber behandelt Geräteprüfung, Speicherbedarf und Download. Der Datenschutzratgeber zeigt, wer je nach Aktion den Aufnahmeort eines Fotos erhält. Der Vergleich mit Files by Google behält Quellen, Prüftag und Einschränkungen. Alle neun Anleitungen empfehlen vor den Fragen ein nächstes Thema mit Bild und konkreter Aufgabe.
- **Versionsgeschichte** beginnt mit 1.3.10 und erklärt die Auswahl der Bildfassung und die Korrektur bei gedrehten und zugeschnittenen Fotos. Der eigene Eintrag für 1.4.0 erscheint mit dem Versionswechsel. Die älteren Einträge bleiben erhalten.
- **Rechtstexte** kommen weiterhin aus den Android-Ressourcen über [legal-pages.py](../legal-pages.py) und [legal.py](legal.py). In allen vier Dateien ist der gesamte Inhalt ab `<body>` bytegleich mit dem Ausgangsstand. In dieser Runde blieben die vier Dateien insgesamt unverändert.
- **Suche und Vorschauen** behalten alle 26 Adressen. Titel, Beschreibungen, Vorschaubilder, kanonische URLs und wechselseitige Sprachverweise gehören jeweils zur Seite. Englisch bleibt `x-default`. Die Sitemap und `llms.txt` verwenden dieselbe Seitenliste. Die Verifikationsdateien, Microsoft-Metadaten, das Logo und der Cast-Empfänger bleiben erhalten.

Das Verhalten der App lässt sich unter [files](../../app/src/main/java/me/zhanghai/android/files) nachlesen. Für Startseite und Dateisuche sind das `home/HomeLayout.kt`, `home/HomeNavigation.kt`, `filelist/BreadcrumbLayout.kt` und `filelist/FileListReveal.kt`. Für Fotos sind es `gallery/GalleryLayout.kt`, `editor/image/EditorVisualViews.kt` und `viewer/image/EditedShareViewModel.kt`. Für Wiedergabelisten und Klang sind es `viewer/video/VideoLauncherActivity.kt`, `viewer/audio/Playlists.kt` und `player/AudioSettings.kt`.

## Seiten und Suchziele

Alle Pfade beziehen sich auf `https://beko2210.github.io/ordo/`. Die Suchphrasen beschreiben das redaktionelle Ziel. Es liegen keine Messwerte zu Suchvolumen oder Positionen vor.

| Pfad | Seitentitel | Beispielsuche |
| --- | --- | --- |
| `./` | Ordo – Kostenloser Dateimanager für Android ohne Werbung | kostenloser Dateimanager Android ohne Werbung |
| `en/` | Ordo – Free Android file manager without ads | free Android file manager without ads |
| `bilder.html` | Ordo Bilder \| Galerie und Fotoeditor für Android | Fotos bearbeiten ohne Original zu ändern Android |
| `en/photos.html` | Ordo Images \| Photo gallery and editor for Android | Android photo editor keep original picture |
| `musik.html` | Ordo Musik \| Offline-Musikplayer für Android | Offline Musikplayer mit Equalizer und Songtexten |
| `en/music.html` | Ordo Music \| Offline music player for Android | offline music player with synced lyrics Android |
| `video.html` | Ordo Video \| Android-Videoplayer mit Untertiteln und Cast | Android Videos mit Untertiteln auf Fernseher übertragen |
| `en/video.html` | Ordo Video \| Android video player with subtitles and Cast | Android video player with subtitles and Chromecast |
| `ki-befehle.html` | Ordo \| Dateien mit KI-Befehlen finden und sortieren | Downloads mit KI-Befehlen sortieren Android |
| `en/ai-commands.html` | Ordo \| How to find and sort files with AI commands | sort downloads with AI commands on Android |
| `tresor.html` | Ordo \| Verschlüsselter Tresor und USB-Backup für Android | Android Tresor sichern und auf neues Handy übertragen |
| `en/vault.html` | Ordo \| Encrypted file vault and USB backup for Android | back up encrypted Android vault to USB |
| `file-and-media-manager.html` | Ordo \| Dateimanager für Fotos, Musik und Videos auf Android | Dateimanager mit Galerie Musik und Videoplayer |
| `en/file-and-media-manager.html` | Ordo \| Android file manager for photos, music and video | file manager with gallery music and video player |
| `offline-ai-file-manager.html` | Ordo \| Android-Dateimanager mit Offline-KI | Dateimanager mit Offline-KI Speicherbedarf RAM |
| `en/offline-ai-file-manager.html` | Ordo \| Android file manager with offline AI | offline AI file manager Android RAM requirements |
| `private-open-source-file-manager.html` | Ordo \| Privater Open-Source-Dateimanager für Android | Open-Source-Dateimanager ohne Tracking Berechtigungen |
| `en/private-open-source-file-manager.html` | Ordo \| Private, open-source file manager for Android | private open source Android file manager permissions |
| `files-by-google-alternative.html` | Ordo als Alternative zu Files by Google für Android | Alternative zu Files by Google |
| `en/files-by-google-alternative.html` | Ordo, an alternative to Files by Google for Android | Files by Google alternative |
| `neu.html` | Ordo – Was ist neu? Alle Versionen bis 1.3.10 | Ordo 1.3.10 Neuerungen |
| `en/whats-new.html` | What’s new in Ordo – Android releases through 1.3.10 | Ordo 1.3.10 release notes |
| `datenschutz.html` | Datenschutzerklärung für Ordo auf Android | Ordo Datenschutzerklärung |
| `privacy.html` | Ordo privacy policy for Android | Ordo privacy policy |
| `impressum.html` | Impressum – Ordo für Android | Ordo Impressum Kontakt |
| `imprint.html` | Ordo for Android – Legal notice and contact information | Ordo developer contact |

Diese beiden Seiten entstehen erst mit der ersten vollständigen Aufnahme.

| Pfad | Seitentitel | Beispielsuche |
| --- | --- | --- |
| `in-aktion.html` | Ordo in Aktion – Kurze Videos zum Android-Dateimanager | Ordo Bildschirmaufnahmen Android |
| `en/in-action.html` | Ordo in action – Android file manager videos | Ordo Android video tutorials |

## Pflege

**Zum Start von 1.4.0** in [generate_site.py](generate_site.py) einzig `RELEASED = "1.3.10"` auf `RELEASED = "1.4.0"` setzen und die Befehle unten ausführen. Bis dahin bleiben neue Funktionen und Ansichten ausgeblendet oder tragen „Mit 1.4.0“ bzw. „Coming with 1.4.0“. Der Schalter steuert auch Werkzeugnamen, Versionsgeschichte, Navigation, Metadaten, FAQ, SoftwareApplication, Videoangaben und `llms.txt`. Bei der Freigabe verschwinden die Hinweise. Die Versionsnummer der App in den Projekt-READMEs folgt weiterhin dem Android-Code.

Generator, Prüfer und Python-Tests brauchen nur die Standardbibliothek. Die Bewegungstests verwenden die in Node.js enthaltenen Module. Alle Befehle laufen vom Projektstamm aus. Nur zum Konvertieren neuer PNG-Dateien wird zusätzlich FFmpeg benötigt.

```sh
python3 utils/website/generate_site.py
python3 utils/website/generate_site.py --check
python3 utils/website/check.py
python3 -m unittest discover -s utils/website
python3 -m unittest discover -s utils/readme
node --check docs/site.js
node --test --test-isolation=none utils/website/test_*.mjs
```

[content.py](content.py) enthält Pfade, Beschriftungen, Alternativtexte, Zielversion und Änderungsdatum. Bei Inhaltsänderungen `LASTMOD` auf das tatsächliche Änderungsdatum setzen. Neue Versionshinweise stehen in [releases-de.html](releases-de.html) und [releases-en.html](releases-en.html). Dazu [llms.md](llms.md) abgleichen. [home.py](home.py), [areas.py](areas.py) und [guides.py](guides.py) verwenden Querverweise wie `[Wortlaut](gallery)`. [examples.py](examples.py) ordnet Abschnitten über Seitenschlüssel und Position eine Abbildung zu. Nach Umstellungen beide Sprachen kontrollieren.

Der Generator schreibt HTML, Sitemap und Linkliste. Bei `--check` beendet er sich mit Fehlerstatus, sobald eine Ausgabe fehlt oder abweicht. [check.py](check.py) führt die 26 bestehenden Adressen unabhängig vom Generator. Die Tests prüfen unter anderem beide Versionsstände, die neun Einstiege, die Verweise zum Weiterlesen, die Klangkurven, die Befehlssätze und die Größen der KI-Modelle gegen den App-Code. Sie prüfen Bildmaße, verfügbare Ausgabebreiten und unvollständige Medienpaare.

### Bilder und Bedienung

Die App-Aufnahmen liegen in [de/new](../../docs/screenshots/de/new) und [en/new](../../docs/screenshots/en/new). Zum Ersetzen die neuen PNGs unter den gleichen Namen ablegen, `python3 utils/website/pictures.py` ausführen und danach die Seiten wie oben erzeugen und prüfen. [pictures.py](pictures.py) liest die tatsächlichen PNG-Maße, erhält das Seitenverhältnis und begrenzt die Breite auf höchstens 1080 Pixel. FFmpeg skaliert mit Lanczos und erzeugt AVIF mit Farbauflösung 4:4:4 sowie WebP in [media/site/screens](../../docs/media/site/screens). `--force` erneuert alle Varianten. [pictures.json](pictures.json) enthält die Prüfsummen von Originalen und Ausgaben. `generate_site.py --check` prüft beides ohne FFmpeg. Das Titelbild ist mit passendem `imagesrcset` vorgeladen.

Die Ausgangsbilder der Fotowerkzeuge sind generiert, alle abgebildeten Personen erfunden. Die Ergebnisse stammen aus Ordo 1.4.0 auf einem Handy. [MATERIAL.md](MATERIAL.md) dokumentiert die Schritte und Abmessungen. Die Website zeigt nur die gelieferten Aufnahmen und daraus erzeugte WebP-Dateien. Kein CSS-Filter erzeugt ein Bearbeitungsergebnis. [Bildnachweise](../../docs/screenshots/CREDITS.md)

- [scenes.py](scenes.py) prüft das Porträtpaar und die WebP-Größen 360, 720 und 1086 Pixel. Für den Vergleich das Bild gedrückt halten, auf der Tastatur die Leertaste oder Eingabetaste. Die Skala unter dem Foto unterstützt Ziehen, Tippen, Pfeiltasten, Bild auf und ab, Pos1 und Ende. Der Wert zeigt die Belichtung des ersten Kreises. Im fertigen Bild stecken beide Kreise (+1,6 mit etwas Wärme und +0,75) und der Pinsel für Hals und Hemd (+0,95) sowie Haare (+0,55). In 1.3.10 heißen die Werkzeuge „Bereich“ und „Radialer Verlauf“. Mit 1.4.0 wechseln die Anweisungen zu „Nur ein Teil“ und „Kreis“. Die Skala vergleicht die gelieferten Fassungen und rechnet keine neuen Belichtungen aus. Ohne JavaScript, mit reduzierter Bewegung oder bei weniger als 540 Pixeln Fensterhöhe stehen beide Fassungen nebeneinander mit Kreis auf dem Ergebnis.
- [edit_tools.py](edit_tools.py) erkennt vollständige Paare unter `docs/media/edit/`. Beim Hund kannst du zwischen Sand, Petrol und Transparenz wechseln. Am Strand gibt der Pinsel innerhalb von `object-mask.png` das echte Ergebnis frei. Die Lupe zeigt links das glatt vergrößerte kleine Foto und rechts Ordos vierfach vergrößerten Eisvogel. Im Himmel lassen sich sechs gesetzte Flecken antippen. Die Pfeiltasten bewegen Pinsel und Lupe. Die Leertaste wendet den Pinsel an oder zentriert die Lupe. Ohne Bildpaar bleiben Anleitung und Zeichnung.
- [commands.py](commands.py) folgt den Referenzen `docs/media/edit/ai-sheet-de.png` und `ai-sheet-en.png`. Für die Demo kommen die Dateivorschau und der Zielordner hinzu. Die Systemschrift kann vom Android-Original abweichen. Ohne JavaScript funktionieren in aktuellen Browsern die Wahl des Beispiels, der Plan, die Bestätigung, Rückgängig, die Speicherstapel, Klangkurven und Fotoumschaltung. Fernseher und Tresor bleiben als beschriftete Illustrationen sichtbar.

### Bewegung und Ladezeit

Die [Entwürfe pro Szene](MOTION.md) halten Zweck und entscheidenden Moment fest. Aus der [Scroll-Recherche](research/scroll.md) stammen der natürliche Seitenlauf, `touch-action: pan-y` auf dem Porträt, die zusätzliche Möglichkeit zum Gedrückthalten und die Konzentration auf ein bewegtes Motiv. Die Recherche bleibt außerhalb der Website.

- [site.css](../../docs/site.css) koppelt Ordner, Speicher, Werkzeugvorschau, KI-Dialog und Tresor über `view()` und benannte Zeitachsen an die Sichtbarkeit. Bei Cast steuert eine `ViewTimeline` den Lichtwechsel. Ohne diese API lässt er sich über die Wiederholung starten. Dokumentübergreifende View Transitions verbinden die sichtbare Kopfzeile und das Handy. Bei verdecktem Titelbild kann die Vorschau des nächsten Themas den Übergang übernehmen.
- Das mittlere Foto im Galeriestreifen wächst selbst zum großen Porträt. Der Ausschnitt der Galerie ist aus den gelieferten Bildern zusammengestellt. Das Festhalten per `sticky` dauert 84 Prozent einer kleinen Fensterhöhe, mit der Einfahrt rund 1,24 Fensterhöhen. Ein- und Auslauf fügen sich in den Abendhimmel ein. Die Höhe orientiert sich an `svh`, damit die mobile Adressleiste den Weg nicht neu einteilt. Eine kritisch gedämpfte Feder folgt der Scrollposition in beide Richtungen. Nach 140 ms Pause öffnet sich ein wachsendes Foto vollständig. Bei der nächsten Bewegung nach unten bleibt es groß. Erst beim Hochscrollen kann es wieder kleiner werden. Ab einem Fünftel des Weges führt eine Pause beim Herunterscrollen zum hellen Bild. Das Licht steigt von 40 bis 94 Prozent des Gesamtwegs, also über rund 79 Prozent des fixierten Abschnitts. Eine Geschwindigkeitsgrenze von 1,84 Sekunden für die volle Belichtung sichert auch zwischen den gerundeten Skalenwerten +0,1 und +1,6 mindestens 1,6 Sekunden. Wer die Skala selbst einstellt, behält die gewählte Belichtung bis zur Rückkehr in die Galerie.
- [site.js](../../docs/site.js) bereitet die Szenen ab 320 Pixeln Entfernung vor, das Porträt ab 900 Pixeln. Die Zeitachsen für Ordner und Stapel ruhen außerhalb dieses Bereichs. Dieselbe Datei berechnet in einem Worker per WebGL2 zwei weiche Masken für die Belichtung und eine Tiefenebene. Die WebGL-Fläche ist auf zwei Bildpunkte pro CSS-Pixel begrenzt. Die Reihenfolge folgt Helligkeit, Abstand zur Sonne, Bilddifferenz und der Form von Wange, Nase, Stirn und Augen. Die Masken steuern nur den Anteil der echten Nachher-Aufnahme am jeweiligen Bildpunkt. Nur vorhandene Reflexe in Haaren und Wasser bewegen sich kurz mit der Tiefenebene. Der Anfang und das ruhende Ergebnis sind die echten WebP-Dateien. Fehlen WebGL2, Worker oder Cache, überblenden die beiden Fotos direkt.
- Die Szenen laufen nur bei Sichtkontakt. Der Tabwechsel unterbricht die Wiedergabe. Die Fernbedienung steuert einen stummen, zwölf Sekunden langen Vektorfilm. Die Vorschau aus dem bisherigen Video mit 380 Pixeln Breite wurde im großen Fernseher unscharf. Zeichnungen von See, Boot, Wald und Zweigen lassen sich ohne diese Grenze vergrößern.
- Auf erzwungenes Einrasten und Abfangen vertikaler Wischgesten verzichtet die Seite zugunsten der normalen Bedienung. Lange Bildfolgen, WebGPU und eine 3D-Bibliothek würden für diese Szenen zusätzliche Daten oder Geräteanforderungen mitbringen. Moderate Speculation Rules laden nur interne Ziele unter `/ordo/` bei erkennbarer Navigationsabsicht vor. Ganzseitiges Vorrendern würde Daten für unbesuchte Seiten verbrauchen. `content-visibility: auto` mit reserviertem Platz bleibt auf die lange Versionsgeschichte beschränkt, damit sich die Zeitachsen der Szenen nicht verschieben.

## Eine Aufnahme veröffentlichen

In [proof.json](proof.json) sind alle 15 gewünschten Slugs samt Bereich, Titel und Satz in beiden Sprachen vorbereitet. Für einen neuen Ablauf genügt ein weiterer Eintrag im selben Format. Die Angaben immer mit der fertigen Aufnahme und der auf der Website beschriebenen Version abgleichen.

1. Im Verzeichnis `docs/media/proof/` das stumme H.264-Video als `<slug>.mp4` und sein erstes Bild als `<slug>.webp` ablegen. Beide sind 540 × 1170 Pixel groß. Die Laufzeit beträgt 5 bis 30 Sekunden.
2. Im betreffenden JSON-Eintrag das tatsächliche Erstveröffentlichungsdatum als `"date": "JJJJ-MM-TT"` angeben. Ohne diese Angabe verwendet der Generator das Änderungsdatum der Website. Den Bereich über `area` wählen. Für Dateiabläufe ist das `media`.
3. Der einzige Schalter ist `SHOW_PROOF_VIDEOS` in [generate_site.py](generate_site.py). Er steht auf `True`. Solange kein vollständiges, nicht leeres Paar vorliegt, entstehen weder Videoseiten noch Verweise, Sitemap-Einträge oder VideoObject-Daten. Mit dem ersten Paar erscheinen beide Seiten, die Navigation, die Einträge in Sitemap und llms.txt sowie das Video auf der jeweiligen Bereichsseite. `False` blendet alles aus. Entfernt man die letzte Aufnahme, räumt der Generator auch die beiden HTML-Ausgaben auf.
4. Die Befehle unter „Pflege“ ausführen. Die Tests simulieren fehlende, leere und vollständige Paare in einem temporären Verzeichnis. Sie prüfen keine Codecs oder Bildinhalte. Videos laden erst beim Abspielen. Das Poster ist vorher sichtbar.

## Gewünschte Bilder für Claude

Die Funktionen sind in 1.4.0 enthalten. Einige vorhandene Aufnahmen zeigen die genaue Bedienung noch nicht. Für jedes Motiv ist je ein PNG mit **1080 × 2340 Pixeln in Echtfarbe** und Beispieldaten unter `docs/screenshots/de/new/` und `docs/screenshots/en/new/` vorgesehen.

| Dateiname | Was zu sehen sein soll | Aktuell |
| --- | --- | --- |
| `gallery-bento.png` | Zeitleiste mit Datum, Panorama, Hochformat und mehreren unterschiedlich großen Kacheln. Darunter beginnt ein weiterer Tag. | `gallery.png` zeigt einen Tag. |
| `home-recents-dark.png` | Dunkle Startseite mit Suchleiste, vergrößerten Vorschaubildern unter „Zuletzt verwendet“, den ersten Kategorien und gut lesbaren Dateinamen. | `home-dark.png` |
| `editor-crop.png` | Bildeditor im Zuschnitt mit versetztem Rahmen, gut erkennbaren Kanten und Eckgriffen, Raster, abgedunkeltem Außenbereich und gewähltem Seitenverhältnis. | `editor-curves.png` und `editor-local.png` |
| `share-edited.png` | Versionsauswahl „Bearbeitet“ oder „Original“ nach dem Teilen mehrerer Fotos, darunter mindestens ein zugeschnittenes. | `gallery-selection.png` und gezeichneter Ablauf |
| `video-playlist.png` | Geöffnete lokale Video-Wiedergabeliste mit Namen, Reihenfolge und mindestens drei unterscheidbaren Vorschaubildern. | `video-library.png` |
| `video-as-music.png` | Aktionsmenü für ausgewählte Konzertvideos mit sichtbarer Aktion „Als Musik abspielen“. | Gezeichneter Ablauf auf der Videoseite |
| `appearance-accents.png` | Einstellungen für die Akzentfarbe, alle zwölf Farbmuster gleichzeitig, Auswahlmarkierung und Vorschau. | `appearance.png` |

### Schärfe bei zwei und drei Bildpunkten pro CSS-Pixel

Die 28 eingebundenen App-Aufnahmen liegen jeweils mit 540 × 1200 Pixeln vor. Für die Vollbreite vor der Begrenzung wurden am 29. Dezember 2026 in Chromium auf dem unten genannten Rechner folgende maximalen Abmessungen ermittelt. Beide Sprachen benötigen dieselben Motive. Bitte auch hier dieselben Namen unter `docs/screenshots/{de,en}/new/` für neue Echtfarben-PNGs mit 1080 × 2340 Pixeln verwenden.

| PNG-Dateien | Größtes bisheriges Layout | Bedarf bei DPR 2 | Bedarf bei DPR 3 |
| --- | ---: | ---: | ---: |
| `gallery.png`, `gallery-selection.png`, `backup.png`, `files.png`, `home.png`, `editor-local.png`, `home-dark.png`, `player-dark.png`, `album.png`, `video-library.png`, `appearance.png`, `editor-ai.png`, `vault.png` | 288 × 640 | 576 × 1280 | 864 × 1920 |
| `editor-curves.png` | 279 × 621 | 558 × 1242 | 837 × 1863 |

Bis neue Dateien vorliegen, begrenzt CSS diese Aufnahmen bei DPR 2 auf 270 × 600, bei DPR 3 auf 180 × 400 CSS-Pixel. Die Begrenzung folgt der tatsächlichen Auflösung. Der Konverter kann die Farbstufen der alten PNGs nicht zurückholen. Beim Porträt sind maximal 540 beziehungsweise 362 CSS-Pixel Breite vorgesehen. Für die Fotos der KI-Demo gibt es zusätzlich zu 96 × 72 größere Ausschnitte mit 144 × 108 Pixeln. Beim Abheben brauchen sie maximal 54,3 × 40,7 CSS-Pixel bei DPR 2 und 48 × 36 bei DPR 3.

Die bewusste Ausnahme ist die Vergrößerungsdemo mit `detail-small.jpg` (362 × 272). Dort zeigt schon die Fläche außerhalb der Lupe das hochskalierte Original. Für eine scharfe Darstellung in dieser Größe wären bei DPR 2 bis zu 1193 × 896 und bei DPR 3 bis zu 1446 × 1087 Pixel nötig. In der Lupe werden die Ausschnitte beider Bilder ausdrücklich vierfach vergrößert. Die rechte Seite nutzt den vollständigen Ordo-Export mit 1448 × 1088 Pixeln.

Für „Antippen“ fehlt ein eigener Export. Gewünscht sind `docs/media/edit/cutout-before.jpg` und `docs/media/edit/cutout-after.webp` mit je **1086 × 1448 Pixeln**, gleicher Ausrichtung und Größe. Ein Motiv neben einem zweiten Objekt soll per Fingertipp ausgewählt sein. Im Ergebnis bleibt nur die Auswahl vor transparentem Hintergrund. Beide Dateien ablegen und neu erzeugen. Für „Auto“ ist laut Materialliste kein Vorher-Nachher-Vergleich vorgesehen.

## Prüfung am 29. Dezember 2026

### Ausgabe der Projektprüfungen

```text
$ python3 utils/website/pictures.py --check
28 sources, 184 AVIF/WebP files checked.
$ python3 utils/website/generate_site.py
0 files updated.
$ python3 utils/website/generate_site.py --check
28 sources, 184 AVIF/WebP files checked.
28 files current.
$ python3 utils/legal-pages.py
0 files updated.
$ python3 utils/website/check.py
26 indexable pages, 26 existing URLs preserved.
Canonical URLs, reciprocal alternates, sitemap and lastmod OK.
Unique titles and descriptions, one h1 per page, image dimensions and JSON-LD OK.
Internal links, fragments, reachability, assets and shared CSS/JS OK.
No external resource requests found in static checks.
Website checks passed.
$ python3 -m unittest discover -s utils/website
Ran 49 tests in 15.287s
OK
$ python3 -m unittest discover -s utils/readme
Ran 15 tests in 2.532s
OK
$ node --check docs/site.js
$ node --test --test-isolation=none utils/website/test_*.mjs
tests 13
pass 13
fail 0
$ git diff --check
```

In einer temporären Kopie mit den lokalen Medien wurden 1.3.10, 1.4.0 und nochmals 1.3.10 erzeugt. Alle drei Durchläufe bestanden die Aktualitäts- und Websiteprüfung. Die letzte Ausgabe stimmte byteweise mit den 28 Dateien im Projekt überein. Alle Titel in der Tabelle wurden mit dem Generator verglichen. Die vier Rechtstexte wurden zusätzlich ab `<body>` mit dem Git-Ausgangsstand verglichen.

### Bildkritik und Bedienung

Die Messungen stammen vom 29. Dezember 2026 aus Chromium Headless 158.0.8127.18 mit Software-WebGL auf einem HP ZBook 15 G3 unter Linux x86_64. Die Seite lief über lokales HTTP unter `/ordo/`. Für die Browserprüfung kam Playwright getrennt von den Prüfskripten mit reiner Standardbibliothek zum Einsatz.

1. **Einfahrt.** Bei 390 Pixeln Breite fiel der Galerieabzug in einer frühen Pause von rund 223 auf 141 Pixel zurück. Die alte Regel wählte das nächstgelegene Ende. Die neue Regel berücksichtigt die Richtung. Der Rückweg beginnt bei der tatsächlich sichtbaren Größe. Die ersten fünf Links der Startseite brauchen zusammen mit ihrer Überschrift jetzt 371 statt 965 Pixel für die beiden bisherigen Listen. Die Ratgeber folgen weiter unten.
2. **Licht und Lesbarkeit.** Das erste Bild zeigte den angeschnittenen Anfang der Anleitung am unteren Rand. Ein größerer Abstand lässt das Foto jetzt für sich stehen. Die Fingerkuppe wandert bis zu den Strichen der Skala. Der wechselnde Hinweis und die fünf nummerierten Zeilen entfielen. Der einzige Bedienhinweis bleibt unverändert. Drei Sätze erklären Auswahl, Kreis und Licht. Die Pinselstriche stehen getrennt darunter.
3. **Bedienung und Bildrate.** Beim Hochscrollen nach einer manuellen Einstellung konnte das angebrochene Bild in die dunkle Fassung springen. Die Rückfahrt übernimmt nun den eingestellten Lichtwert. Die alte Reihe winziger KI-Vorschaubilder und ein Versuch mit mehr Grafikebenen wurden verworfen. Bei der SVG-Fassung errechnete Chromium fast in jedem Bild das Layout neu. Die Fotos liegen nun in einem eigenen Raster. Auf 390 Pixeln Breite misst ein Foto rund 39 × 29 CSS-Pixel, im Flug 47 × 35. Die Bahn steigt zuerst steiler an, damit die Bilder an den Nachbarn vorbeikommen. Die Ordnerklappe gibt bei jeder Landung nach. Eine Bestätigung erscheint erst am Ende.

Die drei Durchgänge umfassten 390, 820 und 1440 Pixel Breite. Für das Porträt wurden bei 390 × 844 mit DPR 3 und bei 1440 × 900 mit DPR 1 beide Richtungen mit 4,8 s, 2,4 s und 0,5 s für den Weg kontrolliert. Auf der Browseruhr lagen 100 ms zwischen zwei Bildern. Von der ersten Anzeige +0,1 bis +1,6 vergingen beim langsamen Scrollen 2,4 Sekunden, beim normalen und schnellen Scrollen jeweils 1,7 Sekunden. Auf dem Tablet waren es beim normalen Scrollen ebenfalls 1,7 Sekunden. Die Tests spielen zusätzlich Bildintervalle von 8, 16 und 33 ms durch.

Bei den 84 Pausen in 5-Prozent-Schritten in beiden Richtungen war nach vier Sekunden nur noch die helle oder die dunkle Fassung ohne Zeiger und Kreis zu sehen. Keine sichtbare Trennlinie oder harte Maskenkante im Gesicht. Der Pixelvergleich im Bildinneren zeigte in beiden Ruhezuständen dieselben Bildpunkte wie die direkt gerenderten WebP-Dateien. Die Zwischenschritte bei 25, 50 und 75 Prozent wurden kanalweise gegen die Grenzen dieser zwei Bildschirmaufnahmen verglichen. An feinen Kanten gab es dabei geringe Abweichungen durch die Rasterung. Der Mittelwert je Kanal lag unter 0,26 von 255 Stufen, der größte Einzelwert bei 9.

Für KI-Befehle, Speicher, TV, Klang, Tresor und Fotowerkzeuge wurden bei 390 und 1440 Pixeln Bildfolgen mit 80-ms-Schritten geprüft. Die Animationen wurden dafür auf Zeitpunkte gesetzt, Scroll- und Zeigergesten in Schritten abgetastet. Diese Bildfolgen zeigen die Bewegung. Die tatsächliche Bildrate wurde getrennt gemessen. Bildschirmfotos und Messprotokolle liegen nur lokal unter `/tmp/ordo-five/`, `/tmp/ordo-navigation-5/`, `/tmp/ordo-flight.4XI1/` und `/tmp/ordo5-scenes/`.

Die Layoutprüfung umfasste alle 26 Seiten in Hell und Dunkel bei 320, 360, 390, 620, 759, 760, 820, 999, 1000, 1131, 1440 und 2560 Pixeln Breite. Geprüft wurden horizontaler Überlauf und 44 × 44 Pixel für eigenständige Bedienelemente wie Menüs, Tasten und Auswahlfelder. Links im Fließtext folgen der Zeilenhöhe. Bei der Stichprobe der Textfarben auf einfarbigen Flächen der deutschen Seiten lag der kleinste errechnete Kontrast bei 5,24 zu 1 in Hell und 5,55 zu 1 in Dunkel. Das ist keine vollständige Prüfung aller Bildhintergründe und Interaktionszustände.

```text
layout 624 overflow [] 0 touch []
external set() errors [] 0
```

Die Bedienprüfungen umfassten beide Sprachen, Maus, Tastatur, simulierte Berührung, reduzierte Bewegung und ausgeschaltetes JavaScript. Geprüft wurden auch die vertikale Wischgeste über dem Porträt, die Rückkehr zur vorher gewählten Belichtung, der Verlauf bei fehlendem Worker, die Umkehr mitten im Flug der Fotos, die Fernbedienung und der Wechsel von der Startseite zu Fotos und weiter zum Tresor. Der Strand nimmt Pinselstriche im mittleren Bereich auf. Himmel und Vordergrund bleiben für vertikales Scrollen frei.

### Erste Ansicht der Startseite

Übertragene Bytes laut Resource Timing inklusive HTML und lokaler Ressourcen bei leerem Cache und ohne HTTP-Kompression. Keine der 16 Ansichten lud die Porträtdateien. Die JavaScript-Datei hat 48 804 Bytes und lokal mit gzip 15 676 Bytes.

| Fenster | DPR | Deutsch | Englisch |
| --- | ---: | ---: | ---: |
| 320 × 640 | 2 | 257 702 | 256 435 |
| 390 × 844 | 1 | 251 740 | 250 860 |
| 390 × 844 | 3 | 283 715 | 282 231 |
| 820 × 1050 | 1 | 268 166 | 266 344 |
| 820 × 1050 | 3 | 322 915 | 318 909 |
| 1440 × 900 | 1 | 257 702 | 256 435 |
| 1440 × 900 | 3 | 283 715 | 282 231 |
| 2560 × 1440 | 3 | 283 715 | 282 231 |

Die 16 Aufrufe ergaben einen kumulierten Layout Shift von null. Auch in der letzten Porträtserie war der Wert null. In einer früheren Tablet-Aufnahme gab es einmal eine geringe Verschiebung unter 0,0001.

### Bewegung und Reaktionszeit

Bei 390 × 844 Pixeln mit vierfacher CPU-Drosselung wurde der sichtbare Bereich auf der Startseite in 2,1 Sekunden um 1450 CSS-Pixel verschoben, beim Porträt um 1750. Die Werte beruhen auf den Zeitstempeln von `requestAnimationFrame`. Die zweite Zahl je Spalte schätzt die ausgelassenen Intervalle gegenüber 60 Hz. Die erste und zweite Durchfahrt stehen getrennt. Das Verschieben und Zurückholen der Fotos wurde jeweils über 3,57 Sekunden gemessen.

| Szene | DPR 2, Bilder/s und Ausfälle | DPR 3, Bilder/s und Ausfälle |
| --- | ---: | ---: |
| Speicher | 58,6 / 3 | 50,8 / 20 |
| Speicher erneut | 59,5 / 1 | 51,1 / 19 |
| KI-Befehl beim Scrollen | 54,8 / 11 | 54,8 / 11 |
| Neun Fotos verschieben | 47,4 / 45 | 53,9 / 22 |
| Neun Fotos zurückholen | 56,9 / 11 | 54,1 / 21 |
| Porträt | 59,1 / 2 | 60,0 / 0 |
| Porträt erneut | 59,5 / 1 | 59,5 / 1 |
| Equalizer | 58,1 / 4 | 60,0 / 0 |
| Fernseher | 51,0 / 19 | 58,6 / 3 |
| Tresor | 53,3 / 14 | 59,5 / 1 |
| Pinsel auf dem Strandfoto | 50,1 / 21 | nicht gemessen |
| Lupe über dem Eisvogel | 59,1 / 2 | nicht gemessen |

**Das Ziel von durchgehend mindestens 55 Bildern pro Sekunde ist im Labor nicht für alle Szenen erreicht.** Die Rechnerlast schwankte stark. Bei vierfacher Drosselung kam selbst eine leere Vergleichsseite in einer Kontrollmessung auf 55,7 Bilder pro Sekunde. Eine frühere Durchfahrt mit hoher Last ergab für das Porträt beim ersten Aufruf 38,4 und beim zweiten 57,2 Bilder pro Sekunde bei DPR 2. Die Tabelle zeigt den abschließenden Scrolltest. Damit lässt sich keine Mindestbildrate auf einem Galaxy S21 garantieren.

Beim Kaltstart dauerte die längste Aufgabe im abschließenden Scrolltest 97 ms, beim Scrollen 81 ms und bei der Bedienung 111 ms. Im Porträtabschnitt gab es bei keinem der vier Durchläufe Aufgaben ab 50 ms. Die längsten Reaktionszeiten laut Event Timing für das Halten des Fotos, die Skala, die KI-Demo und den Klang lagen bei 152 ms bei DPR 2 und 128 ms bei DPR 3. Der INP echter Besuche wurde nicht gemessen.

Für Pinsel und Lupe wurden Zeigerbewegungen über je 2,1 Sekunden simuliert. Die längste Aufgabe im letzten Versuch dauerte beim Pinsel 86 ms und beim Verschieben der Fotos 93 ms. In einem weiteren Lauf mit hoher Rechnerlast fielen Pinsel und Lupe auf 37,8 und 28,1 Bilder pro Sekunde. Die Messwerte schließen die Konkurrenz mit anderen Prozessen auf dem Rechner ein.

- **Porträt.** Bei 390 × 844 und DPR 3 wurde die WebGL-Fläche für den Tiefeneffekt von 1086 × 1448 auf 724 × 965 Pixel reduziert. Die eigentlichen Fotos bleiben bei 1086 × 1448 Pixeln. Die Masken werden einmalig berechnet. Während der Belichtung bleiben Größe, Position und die bereits fertige Galerie unverändert. Die Zahl wird nur bei einer anderen Zehntelstufe geschrieben.
- **Speicher und Ordner.** Bewegungen innerhalb einer großen SVG erforderten wiederholte Layoutberechnungen. Jeder Speicherblock erhält eine eigene kleine SVG. Die Zeitachsen ruhen, wenn die Szene weit außerhalb des Fensters liegt. Beim KI-Befehl werden die Zeilen einmal vermessen und anschließend aufgedeckt. Die Fotos und beide Ordnerseiten bewegen sich unabhängig. Bei DPR 3 sank die Zahl der Layoutberechnungen pro Bild während des Hinflugs von 0,99 auf 0,01.
- **Klang, TV und Tresor.** Die Klangkurve nutzt vorberechnete Wellen und reagiert nur bei einer echten Änderung. Die Anzeige hat ihren eigenen festen Platz. Am Fernseher sind Licht und Bild getrennt, der Platz für die Bildunterschrift ist reserviert. Beim Tresor enden die zeitversetzten Zeichenwechsel mit der Türbewegung. Die Messung beim Scrollen umfasst den Eintritt in diese Szenen.
- **Fotowerkzeuge.** Der Pinsel zeichnet nur im betroffenen Ausschnitt und beendet ausstehende Striche beim Verlassen. Das Glanzlicht auf der Lupe hat eine eigene Ebene, damit eine Drehung die Bildhälften nicht zur Neuberechnung zwingt.

### Grenzen der Prüfung

Firefox, Safari, Screenreader, echte Touchgeräte, ein- und ausfahrende Browserleisten sowie fertige MP4-Aufnahmen wurden nicht geprüft. Die neuen Echtfarben-Aufnahmen und das Bildpaar für „Antippen“ lagen bei der letzten Kontrolle noch nicht vor. Keine Veröffentlichung oder Prüfung der Live-Auslieferung, der Google-Indexierung oder der aktuellen Play-Freigabe. Der getrennte Cast-Empfänger blieb unverändert. Keine Android-Geräte, kein ADB, kein mDNS, kein Gradle, kein Commit.
