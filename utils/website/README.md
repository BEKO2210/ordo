# Ordo im Web

Die statischen Seiten in [docs](../../docs) funktionieren direkt auf GitHub Pages unter [beko2210.github.io/ordo/](https://beko2210.github.io/ordo/). Der Webserver braucht weder Python noch einen Build. Der Generator dient der Pflege der ausgelieferten Dateien.

## Entwurf

Ein blauer Ordner rahmt die echte Android-Startseite ein und greift das Ordo-Logo auf.
Neben dem Bild steht, dass Ordo deine Dateien kostenlos und ohne Werbung verwaltet, und ein Tipp führt zu Google Play.
Fünf bebilderte Links führen zu den Funktionen, die vier Ratgeber folgen weiter unten.
Am Meer wächst ein Foto aus der Galerie, die Sonne erreicht die Wange und zuletzt leuchten die Augen auf.
Jede weitere Bewegung folgt einer Handlung in Ordo, während die Anleitung an ihrem Platz bleibt.

## Veröffentlichte Version

Die Website zeigt die bei Google Play für alle freigegebene Version aus [published.json](published.json).
Die App in [app/build.gradle](../../app/build.gradle) kann im offenen Test schon weiter sein.
Den Wechsel beschreibt [Pflege](#pflege).

In 1.6.0 und 1.6.1 bietet Ordo zwölf Sprachvarianten. Ab 1.7.0 sind es 36. Die Angaben auf der Startseite, bei den KI-Befehlen und in `llms.txt` richten sich nach der veröffentlichten Version. Dasselbe gilt in `llms.txt` für das eigene Symbol von Ordo PDF und die Symbolstile. Die Sprachen stehen in den Ressourcen und [Übersetzungstests](../translations/README.md).
KI-Befehle verstehen Deutsch und Englisch. Sie brauchen mindestens 8 GB RAM, einen 64-Bit-Arm-Prozessor mit Armv8.2 und Dot Product und einen einmaligen Download von etwa 1,2 bis 2,6 GB.

### Änderungen an den bestehenden Seiten

- **Startseite** bietet direkt nach dem Download eine kurze Liste der fünf Bereiche. Die vier Ratgeber stehen zwischen Datenschutz und häufigen Fragen. Die Speicheranalyse sortiert Beispieldateien nach Typ. Jeder Stapel zeigt auf Wunsch die drei größten Dateien. Neue Abschnitte zeigen den Weg vom Satz zum Dateiplan und die Bearbeitung eines Gegenlichtporträts. Links führen direkt zu den Werkzeugen und den Systemanforderungen.
- **Galerie und Bildeditor** zeigen das Porträt neben der Anleitung oder auf hohen Fenstern darüber. Ein Satz erklärt die Pinselstriche. Die genauen Werte stehen unter „Alle Einstellungen“. Unter dem Foto lassen sich sechs Werkzeuge auf einer gemeinsamen Fläche ausprobieren oder nachlesen. Jedes nennt den Download und erklärt, was auf dem Handy passiert. Beim Teilen eines oder mehrerer bearbeiteter Bilder gilt die Wahl zwischen bearbeiteter Fassung und Original für die ganze Auswahl. Das gilt seit 1.3.10 für Galerie, Dateiliste, zuletzt verwendete Dateien und Bildbetrachter.
- **KI-Befehle** ersetzen die frühere Abbildung und den Testclip durch eine ausdrücklich gekennzeichnete Demo. Auf der Startseite und in der Anleitung kannst du Fotos oder MP3-Dateien verschieben und PDFs kopieren. Der Plan zeigt die Dateinamen vor der Bestätigung. Neun Fotos stehen in drei Reihen neben dem Ordner. Sie fliegen gemeinsam auf neun Bögen in 2,5 Sekunden hinter die Ordnerklappe. Beim Kopieren bleiben die Originale liegen. Rückgängig führt die Bewegung zurück. Die Vorschaubilder für geteilte Links zur Demo und zum Offline-Ratgeber sind ebenfalls aktualisiert.
- **Dokumente** führt von der Textauswahl im Betrachter Ordo PDF zu einer Notiz in Ordo Text. Die Anleitung erklärt die Entwürfe und die formatierte Ansicht.
- **Musik** erklärt die Wiedergabe der ausgewählten Titel und das Leeren und Wiederherstellen der Warteschlange. Die Demo verbindet drei echte Equalizer-Kurven aus `AudioSettings.kt` mit einem veränderbaren Zehn-Band-Equalizer. Die Welle betont tiefe oder hohe Anteile desselben Signals. Die Hörprobe entsteht mit Web Audio erst auf Wunsch.
- **Video** führt das Licht vom Handy auf den Fernseher im Abendzimmer. Ein selbst gezeichneter, stummer Film läuft auf mehreren Ebenen. Das Handy wird zur Fernbedienung. Wiedergabe und Position ändern den Film, die Lautstärke erscheint auf dem Bildschirm. Die Anleitung zeigt, wie mehrere Videos nacheinander laufen, wie die Wiederholung funktioniert und wie du eine Playlist als Musik hörst.
- **Tresor und Sicherung** zeigen beim Schließen der Tür, wie die Namen gleichzeitig unlesbar werden. Zum Öffnen hältst du das Fingerabdruckfeld kurz gedrückt. Die Demo misst nur die Dauer. Die Anleitung führt von der Sicherung mit Passwort auf USB bis zur Wiederherstellung.
- **Vier Ratgeber** behalten ihre acht Adressen. Die Datei- und Medienübersicht zeigt Speicheranalyse, Bildauswahl, Klang, TV und Archivinhalt. Der Offline-KI-Ratgeber behandelt Geräteprüfung, Speicherbedarf und Download. Der Datenschutzratgeber zeigt, wer je nach Aktion den Aufnahmeort eines Fotos erhält. Der Vergleich mit Files by Google behält Quellen, Prüftag und Einschränkungen. Alle neun Anleitungen empfehlen vor den Fragen ein nächstes Thema mit Bild und konkreter Aufgabe.
- **Versionsgeschichte** beginnt mit der öffentlichen Version. Der kurze Vorspann erscheint auch in der Seitenbeschreibung. Die englischen Neuerungen stehen zusätzlich in `llms.txt`.
- **Rechtstexte** kommen weiterhin aus den Android-Ressourcen über [legal-pages.py](../legal-pages.py) und [legal.py](legal.py). Die Rechtstexte sind unverändert. Im Menü und in der Fußzeile der vier Seiten steht nun auch der Link zu den Tests.
- **Suche und Vorschauen** behalten die bisherigen Adressen und ergänzen die beiden Testseiten. Titel, Beschreibungen, Vorschaubilder, kanonische URLs und wechselseitige Sprachverweise gehören jeweils zur Seite. Englisch bleibt `x-default`. Die Sitemap und `llms.txt` verwenden dieselbe Seitenliste. Die Verifikationsdateien, Microsoft-Metadaten, das Logo und der Cast-Empfänger bleiben erhalten.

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
| `tests.html` | So prüfen wir Ordo – Vom Fehler bis zu Google Play | Wie wird Ordo getestet? |
| `en/tests.html` | How we test Ordo – From a bug fix to Google Play | How is Ordo tested? |
| `ueber.html` | Wer hinter Ordo steht – Belkis Aslani | Wer macht Ordo? |
| `en/about.html` | The person behind Ordo – Belkis Aslani | Who makes Ordo? |
| `graph.html` | Ordo als Graph – Der Quellcode als Karte | Wie ist Ordo aufgebaut? |
| `en/graph.html` | Ordo as a graph – A map of the source code | How is Ordo built? |
| `neu.html` | Was ist neu in Ordo {Version}? | Ordo Neuerungen |
| `en/whats-new.html` | What’s new in Ordo {version}? | Ordo release notes |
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

Sobald **1.6.1 für alle bei Google Play verfügbar ist**, aktualisierst du die Website mit diesem Befehl im Projektstamm.

```sh
python3 utils/website/generate_site.py --publish 1.6.1
```

Der Befehl prüft beide Einträge, trägt das Tagesdatum ein, setzt `version` und `lastmod` in [published.json](published.json) und erzeugt die Seiten in `docs/` einschließlich Metadaten, JSON-LD, Sitemap und `llms.txt`. Er ändert nur lokale Dateien. GitHub Pages zeigt die Änderung nach der Auslieferung von `docs/`.

**Weitere Versionen vorbereiten.** Sobald die neuen Play-Texte in [Fastlane](../../fastlane/metadata/android) stehen, vor dem nächsten Upload zwei kurze Sätze für den Vorspann angeben, je höchstens 125 Zeichen. Die Platzhalter durch die tatsächlichen Neuerungen ersetzen.

```sh
python3 utils/website/generate_site.py --prepare "Kurzer deutscher Vorspann." "Short English introduction."
```

[releases.py](releases.py) liest `versionName` aus dem App-Code und übernimmt die Aufzählungen aus `de-DE/changelogs/default.txt` und `en-US/changelogs/default.txt` in [releases-de.html](releases-de.html) und [releases-en.html](releases-en.html). Die Dateien bewahren die Texte auch nach dem nächsten Upload. Bereits vorhandene Einträge werden nicht überschrieben. Ändert sich der Play-Text noch, die Aufzählung im betreffenden Eintrag angleichen. [test_releases.py](test_releases.py) schlägt fehl, wenn eine Sprache für den App-Stand fehlt oder vom Play-Text abweicht.

Die normalen Generatorläufe lassen vorbereitete Einträge bis zur Freigabe aus. Nach der Freigabe `--publish` mit der entsprechenden Versionsnummer ausführen. Für 1.6.0 stammen die Play-Texte aus `1b8d1ecf1`, für 1.5.1 und 1.5.0 die Kurzfassungen aus `4047d5e21` und `62def5735`.

### Prüfen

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

[content.py](content.py) enthält Pfade, Beschriftungen und Alternativtexte. Bei Inhaltsänderungen ohne Versionswechsel `lastmod` in [published.json](published.json) auf das tatsächliche Änderungsdatum setzen. Die Funktionsübersicht in [llms.md](llms.md) bei Bedarf mitpflegen. [home.py](home.py), [areas.py](areas.py) und [guides.py](guides.py) verwenden Querverweise wie `[Wortlaut](gallery)`. [examples.py](examples.py) ordnet Abschnitten über Seitenschlüssel und Position eine Abbildung zu. Nach Umstellungen beide Sprachen kontrollieren.

Der Generator schreibt HTML, Sitemap und Linkliste. Bei `--check` beendet er sich mit Fehlerstatus, sobald eine Ausgabe fehlt oder abweicht. [check.py](check.py) führt die 32 bestehenden Adressen unabhängig vom Generator. Die Tests prüfen unter anderem beide Versionsstände, die neun Einstiege, die Verweise zum Weiterlesen, die Klangkurven, die Befehlssätze und die Größen der KI-Modelle gegen den App-Code. Sie prüfen Bildmaße, verfügbare Ausgabebreiten und unvollständige Medienpaare.

### Graph

[graph.py](graph.py) erzeugt die Seite, die Bedienung steht in [graph.js](../../docs/graph/graph.js) und wird nur dort geladen. Die Daten liegen getrennt davon in [data.json](../../docs/graph/data.json). Der Workflow [graph.yml](../../.github/workflows/graph.yml) prüft sie jeden Tag und nach jeder Änderung am App-Code und schreibt sie neu, wenn sich Dateien oder Verbindungen geändert haben. Dafür liest Graphify den Code ohne KI und [build.py](../graph/build.py) behält nur Verbindungen, die der Quelltext bestätigt. Von Hand:

```sh
python3 -m venv /tmp/graphify && /tmp/graphify/bin/pip install --require-hashes -r utils/graph/requirements.txt
mkdir -p /tmp/scan/app/src/main && cp -r app/src/main/java /tmp/scan/app/src/main/
(cd /tmp/scan && /tmp/graphify/bin/graphify update .)
/tmp/graphify/bin/python utils/graph/build.py /tmp/scan/graphify-out/graph.json
```

### Bilder und Bedienung

[about.py](about.py) zeigt das vollständige Porträt von Belkis neben dem Text oder auf schmalen und hohen Bildschirmen darüber. Beide Sprachen verwenden dieselben Dateien `media/site/belkis-<Breite>.avif` und `.webp`. Für den Export aus `belkis-portraet.jpg` dienen `variants(1200, 1500)` und `encode` aus [pictures.py](pictures.py). Die Vorschaukarten heißen `de-about.jpg` und `en-about.jpg`. Die Startseiten und Fußzeilen verweisen auf die Vorstellung. Nur dort führt ein Link zu GitHub Sponsors.

Die App-Aufnahmen liegen in [de/new](../../docs/screenshots/de/new) und [en/new](../../docs/screenshots/en/new). Zum Ersetzen die neuen PNGs unter den gleichen Namen ablegen, `python3 utils/website/pictures.py` ausführen und danach die Seiten wie oben erzeugen und prüfen. [pictures.py](pictures.py) liest die tatsächlichen PNG-Maße, erhält das Seitenverhältnis und begrenzt die Breite auf höchstens 1080 Pixel. FFmpeg skaliert mit Lanczos und erzeugt AVIF mit Farbauflösung 4:4:4 sowie WebP in [media/site/screens](../../docs/media/site/screens). `--force` erneuert alle Varianten. [pictures.json](pictures.json) enthält die Prüfsummen von Originalen und Ausgaben. `generate_site.py --check` prüft beides ohne FFmpeg. Das Titelbild ist mit passendem `imagesrcset` vorgeladen.

Die Ausgangsbilder der Fotowerkzeuge sind generiert, alle abgebildeten Personen erfunden. Die Ergebnisse stammen aus Ordo 1.4.0 auf einem Handy. [MATERIAL.md](MATERIAL.md) dokumentiert die Schritte und Abmessungen. Die Website zeigt nur die gelieferten Aufnahmen und daraus erzeugte WebP-Dateien. Kein CSS-Filter erzeugt ein Bearbeitungsergebnis. [Bildnachweise](../../docs/screenshots/CREDITS.md)

- [scenes.py](scenes.py) prüft das Porträtpaar und die WebP-Größen 180, 360, 720 und 1086 Pixel. Für den Vergleich das Bild gedrückt halten, auf der Tastatur die Leertaste oder Eingabetaste. Die Skala unterstützt Ziehen, Tippen, Pfeiltasten, Bild auf und ab, Pos1 und Ende. Der Wert zeigt die Belichtung des ersten Kreises. Im fertigen Bild stecken beide Kreise (+1,6 mit etwas Wärme und +0,75) und der Pinsel für Hals und Hemd (+0,95) sowie Haare (+0,55). Die Anleitung führt über „Nur ein Teil“ zu „Kreis“. Die Skala vergleicht die gelieferten Fassungen und rechnet keine neuen Belichtungen aus. Ohne JavaScript stehen beide Fassungen nebeneinander mit Kreis auf dem Ergebnis. Bei reduzierter Bewegung erscheint das fertige Bild mit „Abspielen“.
- [edit_tools.py](edit_tools.py) erkennt vollständige Paare unter `docs/media/edit/`. Beim Hund kannst du zwischen Sand, Petrol und Transparenz wechseln. Am Strand gibt der Pinsel innerhalb von `object-mask.png` das echte Ergebnis frei. Die Lupe zeigt links das glatt vergrößerte kleine Foto und rechts Ordos vierfach vergrößerten Eisvogel. Im Himmel lassen sich sechs gesetzte Flecken antippen. Die Pfeiltasten bewegen Pinsel und Lupe. Die Leertaste wendet den Pinsel an oder zentriert die Lupe. Bei „Antippen“ folgen die beiden Markierungen den in Ordo gespeicherten Tipps auf Kopf und Schwanz des Hundes. Das Licht nutzt den Alphakanal des freigestellten Bildes. „Auto“ zeigt das Ergebnis für den Eisvogel. Halten zeigt das Original. Jedes Werkzeug hat ein eigenes Symbol und eine farbig markierte Auswahl. Ohne vollständiges Bildpaar bleibt die Anleitung sichtbar.
- Neue Bildpaare für „Antippen“ und „Auto“ kommen in `utils/website/material/`. [import_edits.py](import_edits.py) prüft Maße, Dateiende und Tippdaten und übernimmt die Originaldateien nach `docs/media/edit/`. Danach die Seiten neu erzeugen. Die Dateinamen und die Herkunft der Aufnahmen stehen in [MATERIAL.md](MATERIAL.md).
- [commands.py](commands.py) folgt den Referenzen `docs/media/edit/ai-sheet-de.png` und `ai-sheet-en.png`. Für die Demo kommen die Dateivorschau und der Zielordner hinzu. Die Systemschrift kann vom Android-Original abweichen. Ohne JavaScript funktionieren in aktuellen Browsern die Wahl des Beispiels, der Plan, die Bestätigung, Rückgängig, die Speicherstapel, Klangkurven und Fotoumschaltung. Fernseher und Tresor bleiben als beschriftete Illustrationen sichtbar.

### Bewegung und Ladezeit

Die [Entwürfe pro Szene](MOTION.md) halten Zweck und entscheidenden Moment fest. Aus der [Scroll-Recherche](research/scroll.md) stammen der natürliche Seitenlauf, `touch-action: pan-y` auf dem Porträt, die zusätzliche Möglichkeit zum Gedrückthalten und die Konzentration auf ein bewegtes Motiv. Die Recherche bleibt außerhalb der Website.

- [site.css](../../docs/site.css) enthält alle Zeiten unter `--tempo-*`. [site.js](../../docs/site.js) liest dieselben Werte. Beim ersten Sichtkontakt bewegt sich neben dem Porträt höchstens eine weitere Illustration. Wenn mehrere ankommen, prüft die Seite vor dem nächsten Start erneut, welche noch im Fenster ist. Zurückscrollen wiederholt die Auftritte nicht.
- Sobald das halbe Foto sichtbar ist, läuft die Bearbeitung in einer Schleife von 13 Sekunden. Die Seite scrollt dabei frei. Außerhalb des Fensters und in einem versteckten Tab pausiert die Wiedergabe. „Anhalten“ und „Abspielen“ steuern sie per Klick oder Tastatur. Wer die Skala verstellt, pausiert die Wiedergabe am gewählten Wert.
- Der Browser bereitet die Fotos ab 900 Pixeln Entfernung vor. Im Worker berechnet WebGL2 zwei weiche Masken und eine Tiefenebene. Bilddifferenz, Sonnenabstand und Gesichtsform bestimmen, wann die bearbeiteten Pixel sichtbar werden. Fehlen WebGL2, Worker oder Cache, verzögern weiche Ausschnitte des Originals das Licht an den Augen. Beide Endbilder bleiben unverändert.
- Der Fernseher wird beim ersten Erscheinen hell. Der stumme Film startet über Wiedergabe oder die Wiederholung der Übertragung. Beim Verlassen pausiert er. Vertikale Wischgesten und das Mausrad gehören überall dem Browser. Nur der Pinsel auf dem mittleren Teil des Strandbilds braucht die Zeichenfläche für sich.

## So prüfen wir Ordo

[quality.py](quality.py) baut den Ring aus Punkten auf den Startseiten und auf beiden Testseiten aus derselben Zählung wie [die READMEs](../readme/generate.py). Jeder Punkt entspricht einer von `test_numbers` erfassten `@Test`-Annotation. Die Geräteskripte zählen separat. Die Zuordnung in `GROUPS` folgt den Paketordnern unter `me/zhanghai/android/files`, bei `viewer` auch dem nächsten Unterordner. Bei einem neuen Paket den passenden Eintrag ergänzen. Unbekannte oder doppelt zugeordnete Pakete und abweichende Summen stoppen den Generator. Bei geänderten Zahlen alle vier Seiten neu erzeugen.

Die drei stummen Aufnahmen kommen als `a15.mp4`, `s21.mp4` und `tab.mp4` mit jeweils gleichnamigem WebP-Startbild in `docs/media/tests/`. In [test-films.json](test-films.json) pro Gerät die tatsächlichen Schritte in zeitlicher Reihenfolge eintragen. Jeder Eintrag enthält `start` in Sekunden ab Filmbeginn sowie `de` und `en` für die Texte. Die Listen bleiben bis zur Aufnahme leer. Erst mit sechs vollständigen, nicht leeren Dateien erzeugt der Generator den Abschnitt und die VideoObject-Einträge. Dann auch `lastmod` in [published.json](published.json) auf das Veröffentlichungsdatum setzen. [test_quality.py](test_quality.py) prüft fehlende und leere Dateien sowie die Beschriftung mit Testdaten. [test_quality.mjs](test_quality.mjs) prüft die Wiedergabe und die Zeitmarken.

## Eine Aufnahme veröffentlichen

In [proof.json](proof.json) sind alle 15 gewünschten Slugs samt Bereich, Titel und Satz in beiden Sprachen vorbereitet. Für einen neuen Ablauf genügt ein weiterer Eintrag im selben Format. Die Angaben immer mit der fertigen Aufnahme und der auf der Website beschriebenen Version abgleichen.

1. Im Verzeichnis `docs/media/proof/` das stumme H.264-Video als `<slug>.mp4` und sein erstes Bild als `<slug>.webp` ablegen. Beide sind 540 × 1170 Pixel groß. Die Laufzeit beträgt 5 bis 30 Sekunden.
2. Im betreffenden JSON-Eintrag das tatsächliche Erstveröffentlichungsdatum als `"date": "JJJJ-MM-TT"` angeben. Ohne diese Angabe verwendet der Generator das Änderungsdatum der Website. Den Bereich über `area` wählen. Für Dateiabläufe ist das `media`.
3. Der einzige Schalter ist `SHOW_PROOF_VIDEOS` in [generate_site.py](generate_site.py). Er steht auf `True`. Solange kein vollständiges, nicht leeres Paar vorliegt, entstehen weder Videoseiten noch Verweise, Sitemap-Einträge oder VideoObject-Daten. Mit dem ersten Paar erscheinen beide Seiten, die Navigation, die Einträge in Sitemap und llms.txt sowie das Video auf der jeweiligen Bereichsseite. `False` blendet alles aus. Entfernt man die letzte Aufnahme, räumt der Generator auch die beiden HTML-Ausgaben auf.
4. Die Befehle unter „Prüfen“ ausführen. Die Tests simulieren fehlende, leere und vollständige Paare in einem temporären Verzeichnis. Sie prüfen keine Codecs oder Bildinhalte. Videos laden erst beim Abspielen. Das Poster ist vorher sichtbar.

## Gewünschte Bilder für Claude

Einige vorhandene Aufnahmen zeigen die genaue Bedienung noch nicht. Für jedes Motiv ist je ein PNG mit **1080 × 2340 Pixeln in Echtfarbe** und Beispieldaten unter `docs/screenshots/de/new/` und `docs/screenshots/en/new/` vorgesehen.

| Dateiname | Was zu sehen sein soll | Aktuell |
| --- | --- | --- |
| `gallery-bento.png` | Zeitleiste mit Datum, Panorama, Hochformat und mehreren unterschiedlich großen Kacheln. Darunter beginnt ein weiterer Tag. | `gallery.png` zeigt einen Tag. |
| `home-recents-dark.png` | Dunkle Startseite mit Suchleiste, vergrößerten Vorschaubildern unter „Zuletzt verwendet“, den ersten Kategorien und gut lesbaren Dateinamen. | `home-dark.png` |
| `editor-crop.png` | Bildeditor im Zuschnitt mit versetztem Rahmen, gut erkennbaren Kanten und Eckgriffen, Raster, abgedunkeltem Außenbereich und gewähltem Seitenverhältnis. | `editor-curves.png` und `editor-local.png` |
| `share-edited.png` | Versionsauswahl „Bearbeitet“ oder „Original“ nach dem Teilen mehrerer Fotos, darunter mindestens ein zugeschnittenes. | `gallery-selection.png` und gezeichneter Ablauf |
| `video-playlist.png` | Geöffnete lokale Video-Wiedergabeliste mit Namen, Reihenfolge und mindestens drei unterscheidbaren Vorschaubildern. | `video-library.png` |
| `video-as-music.png` | Aktionsmenü für ausgewählte Konzertvideos mit sichtbarer Aktion „Als Musik abspielen“. | Gezeichneter Ablauf auf der Videoseite |
| `appearance-accents.png` | Einstellungen für die Akzentfarbe, alle zwölf Farbmuster gleichzeitig, Auswahlmarkierung und Vorschau. | `appearance.png` |

### Schärfe und Bildgrößen

Die vorhandenen 540 × 1200 Pixel großen App-Aufnahmen werden in den verfügbaren Auflösungen ausgeliefert. Große Bildschirme und die Desktopansicht am Telefon erhalten auch beim Vorladen eine breitere Variante. Nachgeladene Bilder nutzen `sizes="auto, …"`. Den Porträtvergleich gibt es mit bis zu 1086 × 1448 Bildpunkten. Auf dichten Displays hat das Ausfüllen des verfügbaren Platzes beim Porträt Vorrang vor der pixelgenauen Wiedergabe. Die Lupe zeigt ausdrücklich das kleine Ausgangsfoto neben der vierfachen Vergrößerung.

## Offline-Prüfung der Website

Die [Messungen und Bildkritik](MOTION.md) dokumentieren den Durchgang am 29. Dezember 2026. Die folgenden Browserprüfungen benötigen zusätzlich Python-Playwright, ein lokal installiertes Chromium und für die Kontaktbögen Pillow. `CHROMIUM` kann auf eine vorhandene Browserdatei zeigen. [offline.py](offline.py) beantwortet Ressourcenanfragen direkt aus den lokalen Dateien. Es gibt keinen Server und keinen Gerätezugriff.

```sh
python3 utils/website/layout.py --sheets
python3 utils/website/motion.py
python3 utils/website/motion.py --sizes
python3 utils/website/interactions.py
```

[layout.py](layout.py) prüft alle 32 veröffentlichten Seiten in 17 Fenstergrößen. Mit `--width 390 980 1440` lässt sich eine Auswahl wiederholen. Die Kontaktbögen, Messwerte und Aufnahmen in `.shots/` bleiben lokal. Für den Vorher-Vergleich braucht [motion.py](motion.py) die damaligen HTML-Dateien samt `en/`, `site.js` und `site.css` unter `.shots/before/`. Mit `--before` verwendet es diesen Stand. `--scenes portrait pass` prüft einen Durchlauf bei ruhender Seite und das Weiterwischen am Foto vorbei.

`layout.py --gallery --sheets` wiederholt nur die beiden Fotoseiten mit allen sechs Werkzeugen. `motion.py --sizes` prüft die längsten Bewegungen in allen 17 Größen bei einer simulierten Bildfolge von 60 Hz. [interactions.py](interactions.py) prüft Antippen, Halten, Loslassen und Tastatur in beiden Sprachen, auch mit reduzierter Bewegung und ohne JavaScript. Auf den Testseiten prüft es zusätzlich die Auswahl am Kreis und mit den Pfeiltasten.

## Frühere Vergleichswerte vor der Überarbeitung

Die folgenden Messungen vom 29. Dezember 2026 stammen vom früheren Stand mit scrollgebundenen Zeitachsen, lokaler HTTP-Auslieferung und Chromium Headless 158.0.8127.18 auf einem HP ZBook 15 G3 unter Linux x86_64. [MOTION.md](MOTION.md) dokumentiert die aktuelle Zeiteinteilung und frühere Vergleichsmessungen.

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

### Grenzen der Prüfung

Die Browserprüfung simuliert Bildschirmgröße und Eingabe. Firefox, Safari, Screenreader, reale Browserleisten und Geräte sind darin nicht enthalten. Die Ergebnisse erlauben keine Aussage zur Live-Auslieferung, zur Google-Indexierung oder zur Play-Freigabe.
