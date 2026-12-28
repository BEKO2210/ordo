# Ordo im Web

Die statischen Seiten in [docs](../../docs) funktionieren direkt auf GitHub Pages unter [beko2210.github.io/ordo/](https://beko2210.github.io/ordo/). Der Webserver braucht weder Python noch einen Build. Der Generator dient der Pflege der ausgelieferten Dateien.

## Entwurf

Der blaue Ordner aus dem Logo öffnet sich um eine echte Aufnahme der Android-Startseite.
Daneben stehen das Versprechen eines kostenlosen Dateimanagers ohne Werbung und der direkte Weg zu Google Play.
Neun bebilderte Einstiege führen zu den Funktionen und Ratgebern.
Am Meer zieht sich ein Kreis um das Gesicht im Schatten, und du kannst selbst prüfen, wie viel Licht die Bearbeitung zurückholt.
Auf dem Weg von den Dateien bis zum Tresor bewegt sich immer das, was die App gerade verändert, während die Anleitung stillsteht.

## Stand vom 28. Dezember 2026

**Die erzeugten Seiten beschreiben die Play-Version 1.3.10.** Grundlage ist der vorgegebene Veröffentlichungsstand. Die App auf diesem Branch steht in [app/build.gradle](../../app/build.gradle) auf 1.4.0. Abgeglichen wurde mit dem Code von v1.3.10 (`cbc3cf9e7`). Der bestehende Home-Screenshot zeigt bereits das dort verfügbare neue Design mit den kleineren Vorschauen. Die zwölf App-Sprachen ergeben sich aus den Ressourcen und [Übersetzungstests](../translations/README.md). KI-Befehle verstehen Deutsch und Englisch. Sie setzen mindestens 10 GB RAM, einen 64-Bit-Arm-Prozessor mit Dot Product und einen einmaligen Download von etwa 2,6 GB voraus.

### Änderungen an den bestehenden Seiten

- **Startseite** behält den schnellen Download, die fünf Bereiche und die vier Ratgeber direkt nach dem Einstieg. Eine Speicherlandschaft ordnet die Beispielwerte nach Dateityp. Neue Abschnitte zeigen den Weg vom Satz zum Dateiplan und die Bearbeitung eines Gegenlichtporträts. Links führen direkt zu den Werkzeugen und den Systemanforderungen.
- **Galerie und Bildeditor** zeigen dasselbe Porträt in voller Abschnittsbreite mit fünf Arbeitsschritten. Unter dem Foto lassen sich sechs Werkzeuge auf einer gemeinsamen Fläche ausprobieren oder nachlesen. Jedes nennt den Download und erklärt, was auf dem Handy passiert. Beim Teilen eines oder mehrerer bearbeiteter Bilder gilt die Wahl zwischen bearbeiteter Fassung und Original für die ganze Auswahl. Das gilt seit 1.3.10 für Galerie, Dateiliste, zuletzt verwendete Dateien und Bildbetrachter.
- **KI-Befehle** ersetzen die frühere Abbildung und den Testclip durch eine ausdrücklich gekennzeichnete Demo. Auf der Startseite und in der Anleitung kannst du Fotos oder MP3-Dateien verschieben und PDFs kopieren. Der Plan zeigt die Dateinamen vor der Bestätigung. Beim Kopieren bleiben die Originale liegen. Rückgängig führt die Bewegung zurück. Die Vorschaubilder für geteilte Links zur Demo und zum Offline-Ratgeber sind ebenfalls aktualisiert.
- **Musik** verbindet drei echte Equalizer-Kurven aus `AudioSettings.kt` mit einer gezeichneten Wellenform. Die Welle veranschaulicht die Einstellung. Es läuft kein Ton. **Video** führt dasselbe Bild aus *Tears of Steel* vom Handy auf den Fernseher. Die Video-Playlists und „Als Musik abspielen“ sind für 1.4.0 gekennzeichnet.
- **Tresor und Sicherung** zeigen beim Schließen des Schlosses, wie Dateinamen unlesbar werden. Die Zeichenfolge ist eine Illustration. Die Anleitung führt von der Sicherung mit Passwort auf USB bis zur Wiederherstellung.
- **Vier Ratgeber** behalten ihre acht Adressen. Die Datei- und Medienübersicht zeigt Speicheranalyse, Bildauswahl, Klang, TV und Archivinhalt. Der Offline-KI-Ratgeber behandelt Geräteprüfung, Speicherbedarf und Download. Der Datenschutzratgeber zeigt, wer je nach Aktion den Aufnahmeort eines Fotos erhält. Der Vergleich mit Files by Google behält Quellen, Prüftag und Einschränkungen. Alle neun Anleitungen empfehlen vor den Fragen ein nächstes Thema mit Bild und konkreter Aufgabe.
- **Versionsgeschichte** beginnt mit 1.3.10 und erklärt die Auswahl der Bildfassung und die Korrektur bei gedrehten und zugeschnittenen Fotos. Der eigene Eintrag für 1.4.0 erscheint mit dem Versionswechsel. Die älteren Einträge bleiben erhalten.
- **Rechtstexte** kommen weiterhin aus den Android-Ressourcen über [legal-pages.py](../legal-pages.py) und [legal.py](legal.py). In allen vier Dateien ist der gesamte Inhalt ab `<body>` bytegleich mit dem Ausgangsstand. Nur im Kopf sind Regeln zum Vorladen interner Links hinzugekommen.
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

Die Werkzeuge laufen mit der Python-Standardbibliothek. Getestet mit Python 3.12.3 aus dem Stammverzeichnis des Projekts.

```sh
python3 utils/website/generate_site.py
python3 utils/website/generate_site.py --check
python3 utils/website/check.py
python3 -m unittest discover -s utils/website
python3 -m unittest discover -s utils/readme
```

[content.py](content.py) enthält Pfade, Beschriftungen, Alternativtexte, Zielversion und Änderungsdatum. Bei Inhaltsänderungen `LASTMOD` auf das tatsächliche Änderungsdatum setzen. Neue Versionshinweise stehen in [releases-de.html](releases-de.html) und [releases-en.html](releases-en.html). Dazu [llms.md](llms.md) abgleichen. [home.py](home.py), [areas.py](areas.py) und [guides.py](guides.py) verwenden Querverweise wie `[Wortlaut](gallery)`. [examples.py](examples.py) ordnet Abschnitten über Seitenschlüssel und Position eine Abbildung zu. Nach Umstellungen beide Sprachen kontrollieren.

Der Generator schreibt HTML, Sitemap und Linkliste. Bei `--check` beendet er sich mit Fehlerstatus, sobald eine Ausgabe fehlt oder abweicht. [check.py](check.py) führt die 26 bestehenden Adressen unabhängig vom Generator. Die Tests prüfen unter anderem beide Versionsstände, die neun Einstiege, die Verweise zum Weiterlesen, die Klangkurven, die Befehlssätze und die Größen der KI-Modelle gegen den App-Code. Sie prüfen Bildmaße, verfügbare Ausgabebreiten und unvollständige Medienpaare.

### Bilder und Bedienung

Die App-Aufnahmen stammen aus [de/new](../../docs/screenshots/de/new) und [en/new](../../docs/screenshots/en/new). Die WebP-Ausgaben liegen in [media/site](../../docs/media/site). Das Titelbild ist mit passendem `imagesrcset` vorgeladen. Die Filmszene stammt aus `de/new/video-library.png` und liegt in 252 und 380 Pixeln Breite vor. [Bildnachweise](../../docs/screenshots/CREDITS.md)

Die Ausgangsbilder der Fotowerkzeuge sind generiert, alle abgebildeten Personen erfunden. Die Ergebnisse stammen aus Ordo 1.4.0 auf einem Handy. [MATERIAL.md](MATERIAL.md) dokumentiert die Schritte und Abmessungen. Die Website zeigt nur die gelieferten Aufnahmen und daraus verkleinerte WebP-Dateien. Kein CSS-Filter erzeugt ein Bearbeitungsergebnis.

- [scenes.py](scenes.py) verwendet für das Porträt beide Originale und je drei WebP-Größen mit 360, 720 und 1086 Pixeln Breite. Fehlt eine Datei, entfällt der Vergleich. Die Trennlinie lässt sich überall auf dem Bild ziehen. Vertikale Gesten scrollen die Seite. Pfeiltasten, Bild auf und ab, Pos1 und Ende bewegen die Linie. Die Taste „Vorher gedrückt halten“ zeigt das Original. „Vergleichen“ wechselt zwischen Mitte und Ergebnis.
- [edit_tools.py](edit_tools.py) erkennt vollständige Paare unter `docs/media/edit/` beim Erzeugen der Seiten. Der Hund zeigt den transparenten Hintergrund. Am Strand gibt der Pinsel innerhalb von `object-mask.png` das echte Ergebnis frei. Die Lupe zeigt links das glatt vergrößerte kleine Foto und rechts Ordos vierfach vergrößerten Eisvogel. Im Himmel lassen sich sechs absichtlich gesetzte Flecken antippen. Die Pfeiltasten bewegen Pinsel und Lupe, die Leertaste wendet den Pinsel an oder zentriert die Lupe. Bei fehlenden Ergebnissen stehen Anleitung und Zeichnung für sich.
- [commands.py](commands.py) bildet `docs/media/edit/ai-sheet-de.png` und `ai-sheet-en.png` mit HTML und SVG nach. Die Beispielbefehle stammen aus der App und dem Skript für die README-Aufnahmen. Ohne JavaScript funktionieren in aktuellen Browsern die Wahl des Beispiels, der Plan, die Bestätigung, Rückgängig, der Klangvergleich und die Umschaltung ganzer Fotos. Das Porträt zeigt beide Fassungen nebeneinander. Ältere Browser ohne `:has()` erhalten die Beispiele untereinander.

### Bewegung und Ladezeit

Aus der [Scroll-Recherche](research/scroll.md) stammen der natürliche Seitenlauf, `touch-action: pan-y` auf dem Porträt, die zusätzliche Vorher-Taste und die Konzentration auf ein bewegtes Objekt pro Szene. Die Recherche bleibt außerhalb der Website.

- [site.css](../../docs/site.css) koppelt Ordner, Fotokreis, Speicher, TV und Tresor über `view()` und benannte Zeitachsen an die Sichtbarkeit. Die Texte bleiben lesbar. Das typisierte `@property --edited` beschreibt die Position des Vergleichs. Bei reduzierter Bewegung oder ohne passende Zeitachsen steht das Ergebnis still. Dokumentübergreifende View Transitions verbinden die Kopfzeile und das sichtbare Handy. Ohne Unterstützung wechseln die Seiten direkt.
- [site.js](../../docs/site.js) aktiviert die Bedienelemente in der Nähe des sichtbaren Bereichs. Der Schreibeffekt endet beim Verlassen der Szene oder des Tabs. Ein Worker aus derselben Datei berechnet mit WebGL2 einmalig aus den beiden Fotos im Cache, dem gedrehten Kreis, seiner weichen Kante und der Pixeldifferenz eine transparente Ebene. Das Bild erscheint zuerst im Gesicht. Danach übernimmt der komplette Export. Ohne WebGL2 reicht die Überblendung der beiden Fotos aus.
- Die einmalige Berechnung erspart eine neue Maske pro Bild. Im ersten Versuch mit laufendem Rendering brach die Bildrate ein. Auf WebGPU, eine 3D-Bibliothek, das Durchsuchen langer Video- oder Bildsequenzen beim Scrollen und ein erzwungenes Einrasten wurde wegen Rechenaufwand, Datenmenge oder Eingriffen in die Bedienung verzichtet.
- Moderate Speculation Rules laden nur interne Ziele unter `/ordo/` bei erkennbarer Navigationsabsicht vor. Ganzseitiges Vorrendern würde Daten für unbesuchte Seiten verbrauchen. `content-visibility: auto` mit reserviertem Platz bleibt auf die lange Versionsgeschichte beschränkt, damit sich die Zeitachsen der Szenen nicht verschieben.

## Eine Aufnahme veröffentlichen

In [proof.json](proof.json) sind alle 15 gewünschten Slugs samt Bereich, Titel und Satz in beiden Sprachen vorbereitet. Für einen neuen Ablauf genügt ein weiterer Eintrag im selben Format. Die Angaben immer mit der fertigen Aufnahme und der auf der Website beschriebenen Version abgleichen.

1. Im Verzeichnis `docs/media/proof/` das stumme H.264-Video als `<slug>.mp4` und sein erstes Bild als `<slug>.webp` ablegen. Beide sind 540 × 1170 Pixel groß. Die Laufzeit beträgt 5 bis 30 Sekunden.
2. Im betreffenden JSON-Eintrag das tatsächliche Erstveröffentlichungsdatum als `"date": "JJJJ-MM-TT"` angeben. Ohne diese Angabe verwendet der Generator das Änderungsdatum der Website. Den Bereich über `area` wählen. Für Dateiabläufe ist das `media`.
3. Der einzige Schalter ist `SHOW_PROOF_VIDEOS` in [generate_site.py](generate_site.py). Er steht auf `True`. Solange kein vollständiges, nicht leeres Paar vorliegt, entstehen weder Videoseiten noch Verweise, Sitemap-Einträge oder VideoObject-Daten. Mit dem ersten Paar erscheinen beide Seiten, die Navigation, die Einträge in Sitemap und llms.txt sowie das Video auf der jeweiligen Bereichsseite. `False` blendet alles aus. Entfernt man die letzte Aufnahme, räumt der Generator auch die beiden HTML-Ausgaben auf.
4. Die fünf Befehle oben ausführen. Die Tests simulieren fehlende, leere und vollständige Paare in einem temporären Verzeichnis. Sie prüfen keine Codecs oder Bildinhalte. Videos laden erst beim Abspielen. Das Poster ist vorher sichtbar.

## Gewünschte Bilder für Claude

Die Funktionen sind in 1.4.0 enthalten. Einige vorhandene Aufnahmen zeigen die genaue Bedienung noch nicht. Für jedes Motiv ist je ein PNG mit **540 × 1200 Pixeln** und Beispieldaten unter `docs/screenshots/de/new/` und `docs/screenshots/en/new/` vorgesehen.

| Dateiname | Was zu sehen sein soll | Aktuell |
| --- | --- | --- |
| `gallery-bento.png` | Zeitleiste mit Datum, Panorama, Hochformat und mehreren unterschiedlich großen Kacheln. Darunter beginnt ein weiterer Tag. | `gallery.png` zeigt einen Tag. |
| `home-recents-dark.png` | Dunkle Startseite mit Suchleiste, vergrößerten Vorschaubildern unter „Zuletzt verwendet“, den ersten Kategorien und gut lesbaren Dateinamen. | `home-dark.png` |
| `editor-crop.png` | Bildeditor im Zuschnitt mit versetztem Rahmen, gut erkennbaren Kanten und Eckgriffen, Raster, abgedunkeltem Außenbereich und gewähltem Seitenverhältnis. | `editor-curves.png` und `editor-local.png` |
| `share-edited.png` | Versionsauswahl „Bearbeitet“ oder „Original“ nach dem Teilen mehrerer Fotos, darunter mindestens ein zugeschnittenes. | `gallery-selection.png` und gezeichneter Ablauf |
| `video-playlist.png` | Geöffnete lokale Video-Wiedergabeliste mit Namen, Reihenfolge und mindestens drei unterscheidbaren Vorschaubildern. | `video-library.png` |
| `video-as-music.png` | Aktionsmenü für ausgewählte Konzertvideos mit sichtbarer Aktion „Als Musik abspielen“. | Gezeichneter Ablauf auf der Videoseite |
| `appearance-accents.png` | Einstellungen für die Akzentfarbe, alle zwölf Farbmuster gleichzeitig, Auswahlmarkierung und Vorschau. | `appearance.png` |

Für den großen Fernseher wäre zusätzlich `docs/media/film-tears-of-steel.png` mit **1200 × 540 Pixeln** hilfreich. Gewünscht ist die Szene aus dem Vorschaubild der Videobibliothek in hoher Auflösung ohne Einblendungen, Vorspann oder Bedienelemente. Das aktuelle Motiv ist ein 380 Pixel breiter Ausschnitt der vorhandenen Aufnahme.

Für „Antippen“ fehlt ein eigener Export. Gewünscht sind `docs/media/edit/cutout-before.jpg` und `docs/media/edit/cutout-after.webp` mit je **1086 × 1448 Pixeln**, gleicher Ausrichtung und Größe. Ein Motiv neben einem zweiten Objekt soll per Fingertipp ausgewählt sein. Im Ergebnis bleibt nur die Auswahl vor transparentem Hintergrund. Beide Dateien ablegen und neu erzeugen. Für „Auto“ ist laut Materialliste kein Vorher-Nachher-Vergleich vorgesehen.

## Prüfung am 28. Dezember 2026

### Ausgabe der Projektprüfungen

```text
$ python3 utils/website/generate_site.py
0 files updated.
$ python3 utils/website/generate_site.py --check
28 files current.
$ python3 utils/website/check.py
26 indexable pages, 26 existing URLs preserved.
Canonical URLs, reciprocal alternates, sitemap and lastmod OK.
Unique titles and descriptions, one h1 per page, image dimensions and JSON-LD OK.
Internal links, fragments, reachability, assets and shared CSS/JS OK.
No external resource requests found in static checks.
Website checks passed.
$ python3 utils/legal-pages.py
0 files updated.
$ python3 -m unittest discover -s utils/website
Ran 34 tests
OK
$ python3 -m unittest discover -s utils/readme
Ran 15 tests
OK
$ node --check docs/site.js
$ git diff --check
```

In einer separaten Kopie mit den lokalen Medien wurden 1.3.10, 1.4.0 und nochmals 1.3.10 erzeugt. Alle drei Durchläufe bestanden die Aktualitäts- und Websiteprüfung. Die letzte Ausgabe stimmte byteweise mit den 28 Dateien im Projekt überein. Alle Titel in der Tabelle wurden mit dem Generator verglichen. Die vier Rechtstexte wurden zusätzlich ab `<body>` mit dem Git-Ausgangsstand verglichen.

### Browserprüfung

Die Messungen stammen vom 28. Dezember 2026 aus Chromium Headless 158.0.8127.18 auf einem HP ZBook 15 G3 unter Linux x86_64. Die Seite lief über lokales HTTP unter `/ordo/`. Für die Browserprüfung kam Playwright getrennt von den Prüfskripten mit reiner Standardbibliothek zum Einsatz.

Drei Bildrunden bei 390, 820 und 1440 Pixeln umfassten die Startseite, die Bereichsseiten und Bewegungssequenzen mit einem Zielabstand von 100 ms. Bei großen Fenstern dauerte die Bildaufnahme vereinzelt länger. In der ersten Runde wurden Überlagerungen der Speicherbeschriftungen und der Kontrast von Rückgängig korrigiert. Die zweite Runde führte zur einmaligen Berechnung der Maske im Worker und zum späteren Laden der Porträtfotos. In der dritten Runde wurden die Pinselmaske unter dem englischen Pfad und ein kleiner Sprung der Vorher-Taste bei 820 Pixeln korrigiert. Nach Eintreffen der neuen Referenzen wurde der KI-Dialog noch einmal in beiden Sprachen kontrolliert. Aufnahmen und Bewegungsfolgen liegen lokal unter `/tmp/ordo-review/`, außerhalb der veröffentlichten Dateien.

Die Layoutprüfung umfasste alle 26 Seiten in Hell und Dunkel bei 320, 360, 390, 620, 760, 820, 999, 1000, 1131, 1440 und 2560 Pixeln Breite. Geprüft wurden horizontaler Überlauf und 44 × 44 Pixel für eigenständige Bedienelemente wie Menüs, Tasten und Auswahlfelder. Links im Fließtext folgen der Zeilenhöhe. Bei der Stichprobe der Textfarben auf einfarbigen Flächen der deutschen Seiten lag der kleinste errechnete Kontrast bei 5,24 zu 1 in Hell und 5,55 zu 1 in Dunkel.

```text
layout 572 overflow [] 0 touch []
passed 1440 en True 12
external set() errors [] 0
```

Die zwölf Bedienläufe kombinierten beide Sprachen, drei Fenstergrößen und ein- oder ausgeschaltetes JavaScript. Geprüft wurden Vorher-Taste, Tastatursteuerung, Befehl bestätigen und rückgängig machen, Equalizer und reduzierte Bewegung. Bei 390 Pixeln scrollte die simulierte vertikale Geste über dem Porträt weiter, die horizontale bewegte die Trennlinie. Die Fotowerkzeuge wurden zusätzlich bei allen drei Größen mit Maus und Tastatur geprüft.

### Erste Ansicht der Startseite

Pro Kaltstart wurde nach Ende der Netzwerkaktivität vor dem ersten Scrollen die Summe von `transferSize` für Dokument und Ressourcen gemessen, mit leerem Cache und ohne HTTP-Kompression.

| Fenster | Pixeldichte | Deutsch in Byte | Englisch in Byte |
| --- | --- | ---: | ---: |
| 320 × 640 | 2 | 225 490 | 223 482 |
| 390 × 844 | 1 | 225 490 | 223 482 |
| 390 × 844 | 3 | 259 756 | 257 122 |
| 820 × 1050 | 1 | 234 956 | 232 756 |
| 820 × 1050 | 3 | 299 632 | 295 978 |
| 1440 × 940 | 1 | 225 490 | 223 482 |
| 1440 × 940 | 3 | 259 756 | 257 122 |
| 2560 × 1440 | 2 | 296 878 | 293 224 |

Alle 16 Kaltstarts blieben unter 350 000 Byte. Die kumulative Layoutverschiebung (CLS) betrug jeweils null. Keine der Startansichten forderte bereits die Porträtfotos an.

### Bewegungen und Reaktionszeit

Bei 390 × 844 Pixeln, doppelter Pixeldichte und vierfacher CPU-Drosselung in Chromium wurde pro Szene über 1450 Pixel in 2,1 Sekunden gescrollt. Die Messung erfasste Abstände zwischen `requestAnimationFrame`-Zeitstempeln. Ausgelassene Bilder sind die geschätzten fehlenden 60-Hz-Intervalle, jeweils aus dem gerundeten Verhältnis von Zeitabstand zu 16,67 ms abzüglich eins. Die Bildaufnahmen liefen getrennt von dieser Messung.

| Szene | Bilder/s | Fehlende Intervalle | Längster Abstand |
| --- | ---: | ---: | ---: |
| Speicher | 60,0 | 0 | 16,8 ms |
| KI-Befehle | 59,1 | 2 | 33,4 ms |
| Porträt | 60,0 | 0 | 16,8 ms |
| Klang | 60,0 | 0 | 16,8 ms |
| Übertragung zum TV | 60,0 | 0 | 16,8 ms |
| Tresor | 60,0 | 0 | 16,8 ms |

Beim Kaltstart meldete der PerformanceObserver eine lange Aufgabe von 101 ms. Während der gemessenen Scrollabläufe traten keine Aufgaben ab 50 ms auf. Beim Tippen und bei der Tastaturbedienung von Vergleich, KI-Plan, Rückgängig und Equalizer betrug der höchste gemessene Event-Timing-Wert 72 ms. Die Ergebnisse sind Labormessungen. Sie belegen weder einen INP aus echten Besuchen noch durchgehende 60 Bilder pro Sekunde auf einem Mittelklasse-Handy.

### Grenzen der Prüfung

Keine Veröffentlichung oder Prüfung der Live-Auslieferung, der Google-Indexierung oder der aktuellen Play-Freigabe. Firefox, Safari, Screenreader und echte MP4-Aufnahmen wurden nicht getestet. Keine Android-Geräte, kein ADB, kein mDNS, kein Gradle, kein Commit. Der getrennte Cast-Empfänger bleibt unverändert und ist von den Websiteprüfungen ausgenommen.
