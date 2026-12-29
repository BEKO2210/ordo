# Ordo im Web

Die statischen Seiten in [docs](../../docs) funktionieren direkt auf GitHub Pages unter [beko2210.github.io/ordo/](https://beko2210.github.io/ordo/). Der Webserver braucht weder Python noch einen Build. Der Generator dient der Pflege der ausgelieferten Dateien.

## Entwurf

Ein blauer Ordner rahmt die echte Android-Startseite ein und greift das Ordo-Logo auf.
Neben dem Bild steht, dass Ordo deine Dateien kostenlos und ohne Werbung verwaltet, und ein Tipp führt zu Google Play.
Neun bebilderte Einstiege führen direkt zu den Funktionen und Ratgebern.
Am Meer wächst ein Foto aus der Galerie, die Sonne erreicht die Wange und zuletzt leuchten die Augen auf.
Jede weitere Bewegung folgt einer Handlung in Ordo, während die Anleitung an ihrem Platz bleibt.

## Stand vom 29. Dezember 2026

**Die erzeugten Seiten beschreiben die Play-Version 1.3.10.** Grundlage ist der vorgegebene Veröffentlichungsstand. Die App auf diesem Branch steht in [app/build.gradle](../../app/build.gradle) auf 1.4.0. Abgeglichen wurde mit dem Code von v1.3.10 (`cbc3cf9e7`). Der bestehende Home-Screenshot zeigt bereits das dort verfügbare neue Design mit den kleineren Vorschauen. Die zwölf App-Sprachen ergeben sich aus den Ressourcen und [Übersetzungstests](../translations/README.md). KI-Befehle verstehen Deutsch und Englisch. Sie setzen mindestens 10 GB RAM, einen 64-Bit-Arm-Prozessor mit Dot Product und einen einmaligen Download von etwa 2,6 GB voraus.

### Änderungen an den bestehenden Seiten

- **Startseite** behält den schnellen Download, die fünf Bereiche und die vier Ratgeber direkt nach dem Einstieg. Die Speicheranalyse sortiert Beispieldateien nach Typ. Jeder Stapel zeigt auf Wunsch die drei größten Dateien. Neue Abschnitte zeigen den Weg vom Satz zum Dateiplan und die Bearbeitung eines Gegenlichtporträts. Links führen direkt zu den Werkzeugen und den Systemanforderungen.
- **Galerie und Bildeditor** zeigen dasselbe Porträt in voller Abschnittsbreite mit fünf Arbeitsschritten. Unter dem Foto lassen sich sechs Werkzeuge auf einer gemeinsamen Fläche ausprobieren oder nachlesen. Jedes nennt den Download und erklärt, was auf dem Handy passiert. Beim Teilen eines oder mehrerer bearbeiteter Bilder gilt die Wahl zwischen bearbeiteter Fassung und Original für die ganze Auswahl. Das gilt seit 1.3.10 für Galerie, Dateiliste, zuletzt verwendete Dateien und Bildbetrachter.
- **KI-Befehle** ersetzen die frühere Abbildung und den Testclip durch eine ausdrücklich gekennzeichnete Demo. Auf der Startseite und in der Anleitung kannst du Fotos oder MP3-Dateien verschieben und PDFs kopieren. Der Plan zeigt die Dateinamen vor der Bestätigung. Neun echte Vorschaubilder landen nacheinander im Ordner. Beim Kopieren bleiben die Originale liegen. Rückgängig führt die Bewegung zurück. Die Vorschaubilder für geteilte Links zur Demo und zum Offline-Ratgeber sind ebenfalls aktualisiert.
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
node utils/website/test_motion.mjs
```

[content.py](content.py) enthält Pfade, Beschriftungen, Alternativtexte, Zielversion und Änderungsdatum. Bei Inhaltsänderungen `LASTMOD` auf das tatsächliche Änderungsdatum setzen. Neue Versionshinweise stehen in [releases-de.html](releases-de.html) und [releases-en.html](releases-en.html). Dazu [llms.md](llms.md) abgleichen. [home.py](home.py), [areas.py](areas.py) und [guides.py](guides.py) verwenden Querverweise wie `[Wortlaut](gallery)`. [examples.py](examples.py) ordnet Abschnitten über Seitenschlüssel und Position eine Abbildung zu. Nach Umstellungen beide Sprachen kontrollieren.

Der Generator schreibt HTML, Sitemap und Linkliste. Bei `--check` beendet er sich mit Fehlerstatus, sobald eine Ausgabe fehlt oder abweicht. [check.py](check.py) führt die 26 bestehenden Adressen unabhängig vom Generator. Die Tests prüfen unter anderem beide Versionsstände, die neun Einstiege, die Verweise zum Weiterlesen, die Klangkurven, die Befehlssätze und die Größen der KI-Modelle gegen den App-Code. Sie prüfen Bildmaße, verfügbare Ausgabebreiten und unvollständige Medienpaare.

### Bilder und Bedienung

Die App-Aufnahmen liegen in [de/new](../../docs/screenshots/de/new) und [en/new](../../docs/screenshots/en/new). Zum Ersetzen die neuen PNGs unter den gleichen Namen ablegen, `python3 utils/website/pictures.py` ausführen und danach die Seiten wie oben erzeugen und prüfen. [pictures.py](pictures.py) liest die tatsächlichen PNG-Maße, erhält das Seitenverhältnis und begrenzt die Breite auf höchstens 1080 Pixel. FFmpeg skaliert mit Lanczos und erzeugt AVIF mit Farbauflösung 4:4:4 sowie WebP in [media/site/screens](../../docs/media/site/screens). `--force` erneuert alle Varianten. [pictures.json](pictures.json) enthält die Prüfsummen von Originalen und Ausgaben. `generate_site.py --check` prüft beides ohne FFmpeg. Das Titelbild ist mit passendem `imagesrcset` vorgeladen.

Die Ausgangsbilder der Fotowerkzeuge sind generiert, alle abgebildeten Personen erfunden. Die Ergebnisse stammen aus Ordo 1.4.0 auf einem Handy. [MATERIAL.md](MATERIAL.md) dokumentiert die Schritte und Abmessungen. Die Website zeigt nur die gelieferten Aufnahmen und daraus erzeugte WebP-Dateien. Kein CSS-Filter erzeugt ein Bearbeitungsergebnis. [Bildnachweise](../../docs/screenshots/CREDITS.md)

- [scenes.py](scenes.py) prüft das Porträtpaar und die WebP-Größen 360, 720 und 1086 Pixel. Für den Vergleich das Bild gedrückt halten, auf der Tastatur die Leertaste oder Eingabetaste. Die Skala unter dem Foto unterstützt Ziehen, Tippen, Pfeiltasten, Bild auf und ab, Pos1 und Ende. Der Wert zeigt die Belichtung des ersten Kreises. Das fertige Bild enthält alle fünf Arbeitsschritte. Die Skala vergleicht die gelieferten Fassungen und rechnet keine neuen Belichtungen aus. Ohne JavaScript, mit reduzierter Bewegung oder bei weniger als 540 Pixeln Fensterhöhe stehen beide Fassungen nebeneinander mit Kreis auf dem Ergebnis.
- [edit_tools.py](edit_tools.py) erkennt vollständige Paare unter `docs/media/edit/`. Beim Hund kannst du zwischen Sand, Petrol und Transparenz wechseln. Am Strand gibt der Pinsel innerhalb von `object-mask.png` das echte Ergebnis frei. Die Lupe zeigt links das glatt vergrößerte kleine Foto und rechts Ordos vierfach vergrößerten Eisvogel. Im Himmel lassen sich sechs gesetzte Flecken antippen. Die Pfeiltasten bewegen Pinsel und Lupe. Die Leertaste wendet den Pinsel an oder zentriert die Lupe. Ohne Bildpaar bleiben Anleitung und Zeichnung.
- [commands.py](commands.py) folgt den Referenzen `docs/media/edit/ai-sheet-de.png` und `ai-sheet-en.png`. Für die Demo kommen die Dateivorschau und der Zielordner hinzu. Die Systemschrift kann vom Android-Original abweichen. Ohne JavaScript funktionieren in aktuellen Browsern die Wahl des Beispiels, der Plan, die Bestätigung, Rückgängig, die Speicherstapel, Klangkurven und Fotoumschaltung. Fernseher und Tresor bleiben als beschriftete Illustrationen sichtbar.

### Bewegung und Ladezeit

Die [Entwürfe pro Szene](MOTION.md) halten Zweck und entscheidenden Moment fest. Aus der [Scroll-Recherche](research/scroll.md) stammen der natürliche Seitenlauf, `touch-action: pan-y` auf dem Porträt, die zusätzliche Möglichkeit zum Gedrückthalten und die Konzentration auf ein bewegtes Motiv. Die Recherche bleibt außerhalb der Website.

- [site.css](../../docs/site.css) koppelt Ordner, Speicher, Werkzeugvorschau, KI-Dialog und Tresor über `view()` und benannte Zeitachsen an die Sichtbarkeit. Bei Cast steuert eine `ViewTimeline` den Lichtwechsel. Ohne diese API lässt er sich über die Wiederholung starten. Dokumentübergreifende View Transitions verbinden die sichtbare Kopfzeile und das Handy. Bei verdecktem Titelbild kann die Vorschau des nächsten Themas den Übergang übernehmen.
- Das mittlere Foto im Galeriestreifen wächst selbst zum großen Porträt. Der Ausschnitt der Galerie ist aus den gelieferten Bildern zusammengestellt. Das Festhalten per `sticky` dauert 84 Prozent einer kleinen Fensterhöhe, mit der Einfahrt rund 1,24 Fensterhöhen. Ein- und Auslauf fügen sich in den Abendhimmel ein. Die Höhe orientiert sich an `svh`, damit die mobile Adressleiste den Weg nicht neu einteilt. Eine kritisch gedämpfte Feder folgt der Scrollposition in beide Richtungen. Bei einer Pause kehrt die frühe Einfahrt zur Galerie zurück. Ab einem Fünftel des Weges läuft die Szene sanft bis zum hellen Bild. Wer die Skala selbst einstellt, behält die gewählte Belichtung.
- [site.js](../../docs/site.js) aktiviert die Szenen kurz vor dem sichtbaren Bereich. Dieselbe Datei berechnet in einem Worker per WebGL2 zwei weiche Masken für die Belichtung und eine Tiefenebene. Die Reihenfolge folgt Helligkeit, Abstand zur Sonne, Bilddifferenz und der Form von Wange, Nase, Stirn und Augen. Die Masken steuern nur den Anteil der echten Nachher-Aufnahme am jeweiligen Bildpunkt. Nur vorhandene Reflexe in Haaren und Wasser bewegen sich kurz mit der Tiefenebene. Der Anfang und das ruhende Ergebnis sind die echten WebP-Dateien. Fehlen WebGL2, Worker oder Cache, überblenden die beiden Fotos direkt.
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

Bis neue Dateien vorliegen, begrenzt CSS diese Aufnahmen bei DPR 2 auf 270 × 600, bei DPR 3 auf 180 × 400 CSS-Pixel. Die Begrenzung folgt der tatsächlichen Auflösung. Der Konverter kann die Farbstufen der alten PNGs nicht zurückholen. Beim Porträt sind maximal 540 beziehungsweise 362 CSS-Pixel Breite vorgesehen. Die kleinen Fotos der KI-Demo bleiben auch beim Abheben innerhalb der gelieferten 96 × 72 Pixel.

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
Ran 48 tests in 12.201s
OK
$ python3 -m unittest discover -s utils/readme
Ran 15 tests in 2.326s
OK
$ node --check docs/site.js
$ node utils/website/test_motion.mjs
tests 5
pass 5
fail 0
$ git diff --check
```

In einer temporären Kopie mit den lokalen Medien wurden 1.3.10, 1.4.0 und nochmals 1.3.10 erzeugt. Alle drei Durchläufe bestanden die Aktualitäts- und Websiteprüfung. Die letzte Ausgabe stimmte byteweise mit den 28 Dateien im Projekt überein. Alle Titel in der Tabelle wurden mit dem Generator verglichen. Die vier Rechtstexte wurden zusätzlich ab `<body>` mit dem Git-Ausgangsstand verglichen.

### Bildkritik und Bedienung

Die Messungen stammen vom 29. Dezember 2026 aus Chromium Headless 158.0.8127.18 mit Software-WebGL auf einem HP ZBook 15 G3 unter Linux x86_64. Die Seite lief über lokales HTTP unter `/ordo/`. Für die Browserprüfung kam Playwright getrennt von den Prüfskripten mit reiner Standardbibliothek zum Einsatz.

- **Erste Runde.** Der Mittelstrich, die Aufschrift und die beiden Tasten verdeckten das Porträt. Sie entfielen. Der erste Fingertipp sah wie eine graue Taste aus. Ein kleiner, durchscheinender Ring deutet die Berührung jetzt nur kurz an. Beim Fernseher blitzte vor dem Übertragen das fertige Bild auf. Beide Geräte zeigen jetzt für den Wechsel denselben Ausgangszeitpunkt. Die Speicherblöcke überlappten sich beim Fallen. Sie landen jetzt Schicht für Schicht.
- **Zweite Runde.** Beim Zurückscrollen sprang die Belichtung nach einer Pause. Die Rückfahrt beginnt jetzt am tatsächlichen Haltepunkt. Eine feste Fläche für den nächsten Satz verhindert, dass die Skala springt. Der harte Rand des Lichtkegels am TV verschwand. Der Hund schien beim Freistellen doppelt vorhanden zu sein. Die Aufnahmen liegen jetzt deckungsgleich, bis der Wald zurücktritt. Auf dem Tablet brachen Dateinamen im KI-Dialog zu früh um. Die Vorschauspalte wurde schmaler.
- **Dritte Runde und Nachprüfung.** Das Dekodieren der beiden großen Bilder auf dem Hauptthread blockierte einzelne Bilder. Der Worker liest sie jetzt selbst aus dem lokalen Browsercache. Die Lupe zeigte bei später Dekodierung eine leere Hälfte. Jetzt wartet sie auf beide Fotos und bewegt dieselben Bilder unter einem festen Glasrand. Eine teilweise sichtbare Handyspitze konnte bei einem Seitenwechsel über den Text fliegen. Nur ausreichend sichtbare Titelbilder nehmen jetzt am gemeinsamen Übergang teil.

Die Bildfolgen umfassen 390, 820 und 1440 Pixel Breite. Beim Porträt wurden zusätzlich bei 390 × 844 mit DPR 3 und bei 1440 × 900 mit DPR 1 beide Richtungen mit 4,8 s, 2,4 s und 0,5 s für den Weg kontrolliert. Der Abstand auf der Animationsuhr betrug 100 ms. Die Stopps in Schritten von 5 Prozent wurden nach je zwei Sekunden betrachtet. Übrig blieben der dunkle Galerieabzug am Anfang oder die vollständig helle Aufnahme, jeweils ohne Zeiger und Kreis. In den geprüften Bildern war keine senkrechte Trennung oder harte Aufhellungskante zu sehen. Weitere Folgen für das Porträt und die übrigen Szenen verwendeten Schritte von 80 ms. Dafür wurden unter anderem die Browseruhr und die Positionswerte der Animationen gesteuert. Das Speichern der Bilder dauerte teils erheblich länger. Die Aufnahmen liegen außerhalb der Website unter `/tmp/ordo-face/`, `/tmp/ordo-cast-review/`, `/tmp/ordo-files-review/` und `/tmp/ordo-tools/`.

Der letzte Pixelvergleich zeigte bei ruhendem Anfang und Ende innerhalb der abgerundeten Ecken exakt dieselben Bildpunkte wie die direkt dargestellten WebP-Dateien. Die erste WebGL-Fassung hatte in Zwischenbildern feine Haare anders gerastert als der Browser. Deshalb bleiben die Bilddateien in voller Auflösung im Browser. WebGL berechnet die Reihenfolge der Aufhellung. Beim Abgleich der Zwischenstufen mit den Farbgrenzen der beiden Bildschirmaufnahmen gab es an einzelnen Kanten weiterhin Abweichungen durch die Darstellung. Beim Vergleich von 25, 50 und 75 Prozent lag die mittlere Abweichung außerhalb dieses Bereichs pro Farbkanal unter 0,27 von 255 Stufen, die größte einzelne Abweichung bei 51 Stufen. Nach dieser Korrektur wurden die normalen Bewegungsfolgen bei allen drei Breiten in beide Richtungen erneut angesehen.

Die Layoutprüfung umfasste alle 26 Seiten in Hell und Dunkel bei 320, 360, 390, 620, 759, 760, 820, 999, 1000, 1131, 1440 und 2560 Pixeln Breite. Geprüft wurden horizontaler Überlauf und 44 × 44 Pixel für eigenständige Bedienelemente wie Menüs, Tasten und Auswahlfelder. Links im Fließtext folgen der Zeilenhöhe. Bei der Stichprobe der Textfarben auf einfarbigen Flächen der deutschen Seiten lag der kleinste errechnete Kontrast bei 5,24 zu 1 in Hell und 5,55 zu 1 in Dunkel. Das ist keine vollständige Prüfung aller Bildhintergründe und Interaktionszustände.

```text
layout 624 overflow [] 0 touch []
external set() errors [] 0
```

Die Bedienprüfungen umfassten beide Sprachen, Maus, Tastatur, simulierte Berührung, reduzierte Bewegung und ausgeschaltetes JavaScript. Geprüft wurden auch die vertikale Wischgeste über dem Porträt, die Rückkehr zur vorher gewählten Belichtung, der Verlauf bei fehlendem Worker, die Umkehr mitten im Flug der Fotos, die Fernbedienung und der Wechsel von der Startseite zu Fotos und weiter zum Tresor. Der Strand nimmt Pinselstriche im mittleren Bereich auf. Himmel und Vordergrund bleiben für vertikales Scrollen frei.

### Erste Ansicht der Startseite

Übertragene Bytes laut Resource Timing inklusive HTML und lokaler Ressourcen bei leerem Cache und ohne HTTP-Kompression. Keine der 16 Ansichten lud die Porträtdateien. Die JavaScript-Datei hat 43 037 Bytes und lokal mit gzip 13 846 Bytes.

| Fenster | DPR | Deutsch | Englisch |
| --- | ---: | ---: | ---: |
| 320 × 640 | 2 | 269 493 | 267 778 |
| 390 × 844 | 1 | 274 539 | 272 789 |
| 390 × 844 | 3 | 320 830 | 322 881 |
| 820 × 1050 | 1 | 279 957 | 277 687 |
| 820 × 1050 | 3 | 326 248 | 322 881 |
| 1440 × 900 | 1 | 285 919 | 283 262 |
| 1440 × 900 | 3 | 326 248 | 322 881 |
| 2560 × 1440 | 3 | 326 248 | 322 881 |

Der Layout Shift betrug in diesen 16 Läufen und in den letzten Bewegungsmessungen null. Bei einem separaten Sprung zum Porträt auf der englischen Startseite mit 820 Pixeln und reduzierter Bewegung wurde einmal 0,00144 gemessen.

### Bewegung und Reaktionszeit

Bei 390 × 844 Pixeln und vierfacher CPU-Drosselung wurde pro Szene über 1450 Pixel in 2,1 Sekunden gescrollt, beim Porträt über 1750 Pixel. Pinsel und Lupe erhielten während derselben Dauer eine bewegte Zeigerposition. Die Werte stammen aus dem letzten Durchlauf ohne Bildschirmaufnahmen. Fehlende Intervalle sind eine Schätzung aus den Abständen zwischen `requestAnimationFrame`-Zeitstempeln bei 60 Hz. Die Spalten nennen Bilder pro Sekunde, fehlende Intervalle und Anzahl der Aufgaben ab 50 ms.

| Szene | DPR 2 | DPR 3 |
| --- | ---: | ---: |
| Speicher | 45,9 / 30 / 4 | 58,1 / 4 / 0 |
| KI-Befehle | 37,1 / 50 / 7 | 52,9 / 15 / 0 |
| Porträt erstmals | 50,1 / 21 / 2 | 55,3 / 10 / 0 |
| Porträt wiederholt | 49,1 / 23 / 1 | 60,0 / 0 / 0 |
| Klang | 58,1 / 4 / 1 | 57,2 / 6 / 0 |
| Übertragung zum TV | 50,6 / 20 / 1 | 51,0 / 19 / 0 |
| Tresor | 55,2 / 10 / 1 | 58,6 / 3 / 0 |
| Pinsel | 60,0 / 0 / 0 | nicht gemessen |
| Lupe | 60,0 / 0 / 0 | nicht gemessen |

**Durchgehende 60 Bilder pro Sekunde und Reaktionen unter 200 ms wurden nicht in allen Läufen erreicht.** Die Ergebnisse schwankten unter wechselnder Rechnerlast. Im letzten Lauf betrug die längste Aufgabe beim Kaltstart 130 ms, beim Scrollen 104 ms und bei der Bedienung 116 ms. Der größte Abstand zwischen zwei Bildern lag bei 116,7 ms in der Speicheranalyse. Der höchste Event-Timing-Wert bei Eingaben an Skala, Porträt, KI-Plan und Equalizer betrug 280 ms bei DPR 2 und 224 ms bei DPR 3. Im vorigen Durchlauf vor dem Wechsel zu zwei Masken waren es 128 und 208 ms. Diese Labormessung erlaubt keine Aussage zum INP echter Besuche oder zur Bildrate auf einem Mittelklasse-Handy.

### Grenzen der Prüfung

Firefox konnte mit der vorhandenen Snap-Laufzeit nicht starten. Safari, Screenreader, echte Touchgeräte, ein- und ausfahrende Browserleisten sowie fertige MP4-Aufnahmen wurden nicht geprüft. Die neuen Echtfarben-Aufnahmen und das Bildpaar für „Antippen“ lagen bei der letzten Kontrolle noch nicht vor. Keine Veröffentlichung oder Prüfung der Live-Auslieferung, der Google-Indexierung oder der aktuellen Play-Freigabe. Der getrennte Cast-Empfänger blieb unverändert. Keine Android-Geräte, kein ADB, kein mDNS, kein Gradle, kein Commit.
