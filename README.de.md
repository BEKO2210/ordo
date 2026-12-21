<h1 align="center">Ordo</h1>

<p align="center"><a href="README.md">English</a> · <b>Deutsch</b></p>

<p align="center"><strong>Deine Dateien. Deine Medien. Dein Platz für Ordnung.</strong><br>Ein freier Android-Dateimanager mit Bildbearbeitung, Musik, Video und optionaler KI auf dem Gerät.</p>

<p align="center">
  <a href="https://play.google.com/store/apps/details?id=com.beko2210.ordo"><img alt="Jetzt bei Google Play" height="44" src="https://img.shields.io/badge/Jetzt%20bei-Google%20Play-34A853?style=for-the-badge&logo=googleplay&logoColor=white"></a>
</p>

<p align="center">
<!-- AUTO:badges -->
  <a href="https://github.com/BEKO2210/ordo/releases/tag/v1.1.9"><img alt="Version 1.1.9" src="https://img.shields.io/badge/Version-1.1.9-2563EB"></a>
  <img alt="Android 7.0+" src="https://img.shields.io/badge/Android-7.0%2B-3DDC84">
  <a href="LICENSE"><img alt="Lizenz: GPL-3.0-or-later" src="https://img.shields.io/badge/Lizenz-GPL--3.0--or--later-blue"></a>
<!-- /AUTO:badges -->
  <img alt="Keine Werbung, kein Tracking" src="https://img.shields.io/badge/Werbung%20%26%20Tracking-keine-2563EB">
  <img alt="KI auf dem Gerät" src="https://img.shields.io/badge/KI-auf%20dem%20Ger%C3%A4t-0E7490">
  <a href="https://play.google.com/store/apps/details?id=com.beko2210.ordo"><img alt="Google Play: verfügbar" src="https://img.shields.io/badge/Google%20Play-verf%C3%BCgbar-34A853"></a>
  <a href="https://beko2210.github.io/ordo/datenschutz.html"><img alt="Datenschutz" src="https://img.shields.io/badge/Datenschutz-Erkl%C3%A4rung-555"></a>
</p>

<p align="center"><a href="#was-ordo-kann">Funktionen</a> · <a href="#datenschutz">Datenschutz</a> · <a href="#ki-auf-dem-gerät">KI auf dem Gerät</a> · <a href="#installation">Installation</a> · <a href="#für-entwickler">Entwickler</a></p>

<!-- AUTO:screenshots -->
<p align="center">
  <img src="docs/screenshots/de/home.png" width="30%" alt="Startseite mit Kategorien und zuletzt verwendeten Dateien">
  <img src="docs/screenshots/de/analysis.png" width="30%" alt="Speicheranalyse nach Dateityp">
  <img src="docs/screenshots/de/player-dark.png" width="30%" alt="Musik-Player im dunklen Design">
</p>
<!-- /AUTO:screenshots -->

<!-- AUTO:status -->
Aktuelle Version 1.1.9 · [Release v1.1.9](https://github.com/BEKO2210/ordo/releases/tag/v1.1.9) · ab Android 7.0 (minSdk 24, targetSdk 36 = Android 16) · [GPL-3.0-or-later](LICENSE)
<!-- /AUTO:status -->

<!-- AUTO:new -->
> **Neu in 1.1.9**
> - Galerie: mehrere Fotos auf einmal teilen oder löschen, mit Rückgängig
> - Große Schrift und Bildschirmzoom: Bildansicht, Editor und Start bleiben vollständig
> - Backup stellt Tresordateien wieder im Tresor her; ihre Namen bleiben im Backup verborgen
> - Start: Kacheln immer symmetrisch, Screenshots mit Anzahl und Größe
> - Galerie lädt schneller
> - Abstürze im Bildeditor und Texteditor behoben, kein Hängen bei langsamen Speichern
<!-- /AUTO:new -->

## Was Ordo kann

### Dateien finden. Ordnung schaffen.

Zuletzt verwendete Dateien, Kategorien und Speicher auf einen Blick: Hier beginnt Ordo. Durchsuche internen Speicher, SD-Karten und USB-Laufwerke oder verbinde deine eigenen FTP-, SFTP-, SMB- und WebDAV-Server.

- Suche nach Namen oder Text in Dateien; wähle zwischen Liste und Raster.
- Kopiere, verschiebe, benenne um und teile; benenne mehrere Dateien gemeinsam um oder arbeite mit Archiven.
- Stelle geeignete gelöschte Dateien 30 Tage lang aus dem Papierkorb wieder her. Endgültiges Löschen verlangt eine Bestätigung.
- Öffne PDFs und Texte, verwalte installierte Apps oder wähle über Androids Dateiauswahl eine Datei für eine andere App.

<p align="center">
  <img src="docs/screenshots/de/home-dark.png" width="30%" alt="Startseite im dunklen Design">
  <img src="docs/screenshots/de/storage.png" width="30%" alt="Speicherorte und Belegung">
</p>

### Bilder durchsehen. Originale behalten.

**Ordo Bilder** zeigt deine Fotos in einer Zeitleiste und in Ordneralben, mit Suche nach Namen oder Datum. Halte ein Bild gedrückt, um mehrere auszuwählen und gemeinsam zu teilen oder zu löschen. Geeignete lokale Dateien landen bei eingeschaltetem Papierkorb dort, mit Rückgängig; bei Bildern, die nur über eine Content-URI verfügbar sind, wird endgültiges Löschen ausdrücklich bestätigt.

Passe Licht, Farben, Kurven und HSL an, schneide zu, wende Looks an, heile kleine Stellen oder nutze Pinsel- und Verlaufsmasken. Die Bearbeitung wird getrennt vom Original gespeichert. Übertrage Einstellungen auf andere Bilder und exportiere eine Kopie mit wählbarem Format, Größe und Metadaten. Neben gängigen Bildformaten werden HEIC/HEIF, AVIF und JPEG XL unterstützt.

<p align="center">
  <img src="docs/screenshots/de/gallery.png" width="30%" alt="Zeitleiste in Ordo Bilder">
  <img src="docs/screenshots/de/gallery-selection.png" width="30%" alt="Drei Bilder ausgewählt mit Teilen, Löschen und Abbrechen">
  <img src="docs/screenshots/de/editor-light.png" width="30%" alt="Editor: Belichtung mit Histogramm">
</p>
<p align="center">
  <img src="docs/screenshots/de/editor-curves.png" width="30%" alt="Editor: RGB-Kurven">
  <img src="docs/screenshots/de/editor-local.png" width="30%" alt="Editor: radialer Verlauf als Maske">
  <img src="docs/screenshots/de/editor-looks.png" width="30%" alt="Editor: Looks mit Stärke">
</p>

[Galerieaktionen](docs/GALLERY.md) · [Bildbearbeitung](docs/BILDER-BEARBEITUNG.md)

### Sehen, was Platz braucht.

Die Speicheranalyse ordnet Dateien nach Typ und zeigt, in welchen Ordnern der Platz steckt. Prüfe große Dateien, Duplikate, alte APKs und lange ungenutzte Dateien, bevor du entscheidest, was weg kann.

<p align="center">
  <img src="docs/screenshots/de/analysis.png" width="30%" alt="Speicherbelegung nach Typ">
  <img src="docs/screenshots/de/cleanup.png" width="30%" alt="Vorschläge zum Aufräumen">
</p>

### Musik für Alben, Playlists und lange Hörabende.

**Ordo Musik** ordnet Titel, Alben, Interpreten, Ordner, Playlists und Favoriten. Der Player übernimmt die Farben des Covers, zeigt synchronisierte Liedtexte und hält die Warteschlange griffbereit. Hörbücher und Podcasts merken sich, wo du aufgehört hast.

Passe den Klang mit einem 10-Band-Equalizer, Voreinstellungen und ReplayGain an oder nutze den sanft ausblendenden Einschlaftimer. Die Wiedergabe läuft im Hintergrund weiter und lässt sich auf dem Sperrbildschirm steuern.

<p align="center">
  <img src="docs/screenshots/de/library-albums.png" width="30%" alt="Musikbibliothek mit Albumcovern">
  <img src="docs/screenshots/de/player.png" width="30%" alt="Player mit Cover und Wiedergabesteuerung">
</p>

[Musik und Audio](docs/AUDIO-PLAYER.md)

### Videos dort fortsetzen, wo du aufgehört hast.

**Ordo Video** spielt lokale Dateien und Netzwerkfreigaben, merkt sich die Position und gruppiert Serienfolgen. Wähle Untertitel und Tonspuren, ändere das Tempo, nutze Bild-in-Bild oder spiele einen Film auf Chromecast oder Google TV ab. Videos aus dem Tresor werden direkt aus der verschlüsselten Datei abgespielt.

<p align="center">
  <img src="docs/media/shots/de-video.webp" width="90%" alt="Ordo Video spielt einen Film mit Untertiteln ab">
</p>

[Video-Player](docs/VIDEO-PLAYER.md) · [Wiedergabe über das Netzwerk](docs/VIDEO-NETWORK.md)

### Privates im Tresor. Sicherungen zum Wiederherstellen.

Der Tresor schützt Dateien mit **AES-256-GCM** und öffnet sich mit deiner Gerätesperre. Sichere Ordner und Tresordateien als ZIP auf einem USB-Laufwerk oder an einem Ziel aus Androids Speicherauswahl, auch bei Google Drive, wenn dessen App es dort anbietet.

**Sicherungen mit Tresordateien brauchen ein Passwort.** Ihre ursprünglichen Dateinamen bleiben im Archiv verborgen, und beim Wiederherstellen kommen die Dateien zurück in den Tresor. Bei Sicherungen gewöhnlicher Ordner ist der Passwortschutz optional. Bereits vorhandene Dateien werden beim Wiederherstellen nicht ersetzt.

<p align="center">
  <img src="docs/screenshots/de/vault.png" width="30%" alt="Entsperrter Tresor mit Beispieldokumenten">
  <img src="docs/screenshots/de/backup.png" width="30%" alt="Quellen und Ziel einer Sicherung">
</p>
<p align="center"><sub>Vorhandene Tresor- und Sicherungsansichten; aktuelle Passwort- und Wiederherstellungsansichten stehen auf der <a href="docs/README-SHOTS-TODO.md">Screenshot-Liste</a>.</sub></p>

### So, wie du gerne arbeitest.

Wähle helles, dunkles oder tiefschwarzes Design, Akzentfarben und Ordnerfarben. Stelle Animationen auf **Voll**, **Dezent** oder **Aus** und die Suchleiste der Startseite auf **Oben** oder **Unten**. Breite Bildschirme bekommen großzügigere Raster und eine zweispaltige Speicheranalyse. Musik, Video und Bilder können eigene App-Symbole erhalten.

<p align="center">
  <img src="docs/screenshots/de/appearance.png" width="30%" alt="Einstellungen für das Erscheinungsbild">
  <img src="docs/screenshots/de/icon-colours.png" width="30%" alt="Farben der App-Symbole">
</p>

<details>
<summary>Tablet-Ansicht ansehen</summary>

<p align="center">
  <img src="docs/screenshots/de/tablet-analysis.png" width="95%" alt="Speicheranalyse auf einem Tablet">
</p>

</details>

<details>
<summary>Vollständige Funktionsliste aus der Play-Beschreibung</summary>

<!-- AUTO:features -->
Aus dem Play-Eintrag, `fastlane/metadata/android/de-DE/full_description.txt`.

**Dateien**

- Startseite mit letzten Dateien, Kategorien und Speicher auf einen Blick
- Suche nach Namen oder Text in Dateien
- Ordner in eigenen Farben
- Kopieren, verschieben, teilen und umbenennen, auch viele auf einmal
- ZIP-, TAR- und 7z-Archive erstellen und entpacken; eingebaute Ansicht für PDF und Text
- Speicheranalyse: große Dateien, Duplikate, alte APKs, lange nicht genutzte Dateien
- Papierkorb: 30 Tage wiederherstellbar
- App-Verwaltung: APK sichern, deinstallieren

**Ordo Bilder**

- Galerie mit Zeitleiste und Alben, Suche nach Name oder Datum
- Bearbeiten: Licht, Farbe, Kurven, HSL, Looks, Effekte, Zuschnitt, Flecken entfernen, Verlauf und Pinsel für Teilbereiche
- Das Original bleibt unverändert; Einstellungen auf viele Bilder übertragen, Kopie exportieren

**Ordo Musik**

- Bibliothek nach Titeln, Alben, Interpreten, Ordnern, Playlists und Favoriten
- Player in den Farben des Covers, mit Warteschlange und Sperrbildschirm-Steuerung
- Songtexte im Takt, aus .lrc-Dateien oder dem Song
- Hörbücher merken sich, wo du aufgehört hast
- Klang: 10-Band-Equalizer auf der Kurve, Voreinstellungen, ReplayGain, Raumklang für Kopfhörer, Hall, Einschlaf-Timer
- Kopfhörer-Korrektur für 500 Modelle
- Hi-Res-Ausgabe an USB-DACs (ab Android 14)
- Songinfos und Cover bearbeiten; abspielen auf Bluetooth, Cast-Geräten oder Fernseher

**Ordo Video**

- Weiterschauen, Serien nach Folgen, Wischgesten für Helligkeit, Lautstärke und Spulen
- Software-Decoder für Formate, die dein Handy nicht kann, etwa DivX, MPEG-2, VC-1, HEVC 10 Bit
- HDR-Filme umgerechnet für normale Bildschirme
- Detail plus: kleine Videos schärfer hochskaliert, wo dein Gerät schnell genug ist
- Dialog freistellen: deutlichere Stimmen per KI auf dem Gerät (optional, 8 MB)
- Untertitel aus Dateien oder dem Video, mit Verzögerung, Lese-Hilfe und gut lesbarem Stil
- Bild-in-Bild, Einschlaf-Timer, A-B-Schleife, Wiedergabetempo
- Filme aus Netzwerkfreigaben streamen oder an den Fernseher senden

**In deinen eigenen Worten**

Tippe oder diktiere „Verschiebe alle MP3s aus Download nach Musik“. Ordo zeigt den Plan und handelt erst, wenn du bestätigst. Ein Tipp macht es rückgängig.

- Verschieben, kopieren, in Unterordner sortieren oder in den Papierkorb legen, auf Deutsch oder Englisch
- Die KI läuft nur auf deinem Handy; Befehle und Dateinamen verlassen es nicht.
- Löschen heißt immer Papierkorb. Systemordner sind geschützt.
- Die KI-Befehle brauchen ein arm64-Handy (Armv8.2, Dot-Product) mit mindestens 10 GB RAM (Handys mit 12 GB), einen einmaligen Download von rund 2,6 GB über WLAN und rund 5,7 GB frei; danach laufen sie offline, und alles andere läuft ab Android 7.

**Dateien schützen**

- Tresor: mit AES-256-GCM verschlüsselt, geöffnet mit deiner Bildschirmsperre
- Sicherung: Ordner und Tresor als ZIP auf USB oder andere Speicher; Passwort für Tresordateien Pflicht, sonst optional
- Wiederherstellen, ohne vorhandene Dateien zu ersetzen

**Für Profis**

- FTP, SFTP, SMB, WebDAV und ein eingebauter FTP-Server
- Root- und Shizuku-Zugriff, Linux-Rechte, symbolische Links und SELinux-Kontext
<!-- /AUTO:features -->

</details>

## Datenschutz

**Keine Werbung, kein Tracking, keine Nutzungsanalyse.** Ordo schickt deine Dateien nicht an die Entwicklerin. Für lokale Dateiverwaltung und Medienwiedergabe brauchst du kein Cloud-Konto.

Netzwerkzugriffe gehören zu den Funktionen, die du auswählst: eigene Server, FTP-Server, Suche im lokalen Netz, TV-Wiedergabe und optionale KI-Modell-Downloads. Ein Sicherungsziel oder eine App, mit der du Dateien teilst, kann diese über ihren eigenen Dienst übertragen. „Adresse anzeigen“ fragt den Adressdienst deines Geräts nach den Koordinaten eines Fotos oder Videos. Beim Modell-Download sieht der Anbieter deine IP-Adresse; die Verarbeitung findet anschließend auf dem Gerät statt.

Tresorschlüssel bleiben im Android Keystore. App-Daten sind von Androids Cloud-Sicherung und Geräteübertragung ausgeschlossen. Der eingebaute FTP-Server startet mit Passwortschutz und rein lesendem Zugriff; FTP überträgt unverschlüsselt, nutze deshalb ein vertrauenswürdiges Netz.

[Datenschutzerklärung](https://beko2210.github.io/ordo/datenschutz.html) · [Impressum](https://beko2210.github.io/ordo/impressum.html) · [Berechtigungen](docs/PLAY-BERECHTIGUNGEN.md) · [Sicherheitsproblem melden](SECURITY.md)

## KI auf dem Gerät

### Auftrag schreiben. Vorschau prüfen. Bestätigen.

Schreibe einen Auftrag auf Deutsch oder Englisch, etwa **„Verschiebe alle MP3s aus Download nach Music.“** Ordo kann Dateien **verschieben**, **kopieren**, in Unterordner **aufräumen** oder in den **Papierkorb** legen. Es prüft die vorgeschlagene Aktion und zeigt eine Vorschau, bevor du bestätigst. Du kannst die vollständige Dateiliste ansehen und die Aktion anschließend rückgängig machen.

Das Sprachmodell läuft lokal mit [llama.cpp](https://github.com/ggml-org/llama.cpp). Befehle und Dateinamen werden auf dem Gerät verarbeitet. Vorhandene Dateien werden nicht überschrieben; geschützte Ordner werden geprüft, und bei unklaren Ordnernamen fragt Ordo nach. Prüfe die Vorschau: Das Modell kann sich irren.

<p align="center">
  <img src="docs/media/clips/de-ai-command.webp" width="36%" alt="KI-Demo: Verschieben in der Vorschau prüfen, bestätigen und rückgängig machen">
</p>
<p align="center"><sub>Emulator-Aufnahme mit fester Modellantwort in einem Debug-Build. Vorschau, Prüfungen, Verschieben und Rückgängig verwenden den echten App-Ablauf.</sub></p>

| KI-Befehle einrichten | Voraussetzung |
| --- | --- |
| Modell | Qwen3.5-4B, 4 Bit (Q4_0), Apache-2.0 |
| Download | rund 2,6 GB bei der Einrichtung; feste Modellrevision und SHA-256-Prüfung |
| Gerät | 64-Bit-Arm mit Armv8.2-Dot-Product-Unterstützung; mindestens 10,0 GB RAM |
| Platz bei der Einrichtung | rund 5,7 GB für Download, geprüfte private Kopie und Reserve |
| Nach der Einrichtung | Modell plus Reserve: rund 3,1 GB freier Speicher als Platzbedarf; der vorübergehende Download wird entfernt |
| Tempo | **Turbo**, **Ausgewogen** oder **Sanft** unter Einstellungen › KI-Assistent |

KI-Befehle sind optional und funktionieren nach der Einrichtung offline. Du kannst das Modell im KI-Blatt wieder entfernen. **Neue Befehle ausprobieren** ist eine experimentelle Einstellung und zunächst ausgeschaltet. [Befehle, Voraussetzungen und Tests im Detail](docs/KI-BEFEHLE.md).

Auch der Bildeditor bietet lokale KI: Motiv freistellen, Objekte entfernen und ×4 hochskalieren auf 64-Bit-Geräten. Diese Werkzeuge laden beim ersten Einsatz eigene Modelle und speichern Ergebnisse als neue Kopien. [Details zur Bild-KI](docs/BILDER-BEARBEITUNG.md).

## Installation

Ordo gibt es bei **[Google Play](https://play.google.com/store/apps/details?id=com.beko2210.ordo)**. Die Versionshistorie steht in den [GitHub-Releases](https://github.com/BEKO2210/ordo/releases).

Die App unterstützt **Android 7.0 und neuer**. Die höheren Hardwareanforderungen oben gelten für KI-Befehle. Erlaube bei der Einrichtung den Dateizugriff, damit Ordo den gemeinsamen Speicher verwalten kann; weitere Speicherorte wählst du bei Bedarf aus.

## Für Entwickler

Ordo baut auf [Material Files](https://github.com/zhanghai/MaterialFiles) auf. Einstiegspunkte sind die [Architektur](docs/ARCHITECTURE.md), [Beitragsregeln](AGENTS.md) und die [generierte Roadmap](docs/ROADMAP.md). Die Roadmap beschreibt zukünftige Arbeit getrennt von den hier verfügbaren Funktionen.

Zum Bauen brauchst du **JDK 21** und das **Android SDK**. Die nativen Bibliotheken nutzen die in Gradle festgelegten NDK- und CMake-Versionen; llama.cpp ist ein Git-Submodul.

```sh
git clone --recurse-submodules https://github.com/BEKO2210/ordo.git
cd ordo
./gradlew assembleDebug
./gradlew testDebugUnitTest
```

Die APKs liegen unter `app/build/outputs/apk/`. Dieser Quellstand legt `versionName 1.1.9` und als Standard `versionCode 51` fest; die Play-CI kann `versionCodeOverride` übergeben ([Release-Ablauf](docs/PLAY-AUTO-UPLOAD.md)).

Änderungen am App-Verhalten aktualisieren auch README und passende Dokumentation. Neue Logik bekommt Unit-Tests; `DocsConsistencyTest` gleicht dokumentiertes Modell, Voraussetzungen, Aktionen, Einstellungen, Bilder und Version mit dem Code ab. Gerätetests sind in [e2e/README.md](e2e/README.md) dokumentiert.

<details>
<summary>Generiertes Testverzeichnis</summary>

<!-- AUTO:tests -->
Gerätetests: 107 Skripte in [`e2e/`](e2e/README.md), gestartet mit `e2e/run.sh`: 18 nur lesend (`first-run`, `smoke`, `settings-visual`, `settings-search`, `category-search`, `back-navigation`, `bars-replay`, `home-header`, `header-position`, `home-pull`, `drawer`, `selection-more`, `tablet-landscape`, `analysis`, `ai-show-guard`, `ai-sheet-handle`, `documents-provider`, `a11y-scan`) und 89 weitere mit `--write` (`stress-delete`, `backup-restore`, `copy-unreadable`, `home-auto-refresh`, `recent-delete`, `audio-player`, `cast`, `klang`, `klang-landscape`, `klang-stress`, `music-formats`, `image-formats`, `music-library`, `mini-player-home`, `launcher-icons`, `icon-colors`, `ai-show`, `pick-file`, `no-midword-breaks`, `player-seek`, `player-stage2`, `video-player`, `video-network`, `video-sound`, `video-dialog-isolate`, `video-subtitles`, `video-background`, `video-library`, `video-seek`, `video-picture`, `video-picture-adjust`, `video-detailplus`, `video-menus`, `sheets-polish`, `copy-replace`, `ftp-server-fd`, `ftp-doze`, `video-notification`, `ftp-server-defaults`, `backup-self-include`, `vault-secure-flag`, `text-editor-atomic-save`, `back-from-quick-access`, `trash-alias`, `delete-permanent-setting`, `trash-empty`, `trash-retention`, `delete-permanent-list`, `extract-open-with`, `folder-color`, `ai-preview-setting`, `image-viewer`, `vault-no-plaintext`, `video-crawl`, `music-audiobook-position`, `video-back-window`, `move-cut-paste`, `move-to-picker`, `move-folder-tree`, `move-conflict`, `move-cancel`, `rename-file`, `rename-batch`, `create-new`, `sort-view`, `vault-roundtrip`, `archive-roundtrip`, `archive-extract-full`, `player-delete`, `apps-overview`, `open-apk-file`, `file-properties`, `text-editor-foreign-path`, `provider-confinement`, `share-open-with`, `trash-double-tap`, `archive-name`, `file-row-overflow`, `visual-tour`, `file-list-toolbar`, `analysis-menu`, `settings-files`, `image-editor`, `image-viewer-actions`, `pdf-viewer`, `gallery-app`, `audio-controls`, `video-controls`, `video-media-keys`). Unit-Tests: 3176 Tests in 551 Testklassen in `app/src/test`.
<!-- /AUTO:tests -->

</details>

Die vorhandenen README-Screenshots verwenden Beispieldaten. [Fehlende Screenshots und Aufnahmehinweise](docs/README-SHOTS-TODO.md) halten die für 1.1.9 noch benötigten Ansichten fest.

### Danksagung und Lizenz

Danke an Hai Zhang und die Mitwirkenden von [Material Files](https://github.com/zhanghai/MaterialFiles) für die Grundlage bei Dateisystemen, Archiven und Servern. Ordo verwendet außerdem [llama.cpp](https://github.com/ggml-org/llama.cpp), [Qwen3.5](https://huggingface.co/Qwen), [DeepFilterNet](https://github.com/Rikorose/DeepFilterNet), [Tink](https://github.com/tink-crypto/tink-java), [BlurView](https://github.com/Dimezis/BlurView) und Googles [Material Symbols](https://github.com/google/material-design-icons).

**[GPL-3.0-or-later](LICENSE)** · Copyright © 2018 Hai Zhang · Copyright © 2026 Belkis Aslani.
