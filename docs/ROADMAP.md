# Ordo – Roadmap

> Der laufende Stand steht in der [lebenden Roadmap](ROADMAP-LIVE.md): Ziele mit Prüfbefehl, erzeugt von
> `utils/roadmap.sh`. Dieses Dokument bleibt als Plan und Vorgeschichte.
>
> Stand 29.11.2026: **v0.19.3** ist der Release-Kandidat für 1.0.0 (Zuletzt verwendet mit Menü,
> Zusatzordner, Hörbücher und Podcasts in Ordo Musik, Chinesisch vollständig; Issues #169 #206 #209).
> Geräte-Tests, Monkey, Pre-Launch-Bericht und TalkBack grün. Für **1.0.0** fehlt nur der
> Produktionszugang bei Google Play, geplant um den 01.12.2026. Danach Ordo Bilder.

Ziel: kostenloser Dateimanager im Play Store, alles von Samsung „Eigene Dateien" plus mehr. Open Source (GPL-3.0),
keine Werbung, kein Tracking. Basis: MaterialFiles (Kotlin, Views/ViewBinding, LiveData, NIO2-Provider).

Regeln für alle Bauaufträge: bestehende Muster von MaterialFiles nutzen (ViewModel + LiveData, `java8.nio.file.Path`,
`FileJob` für Dateioperationen, Settings über `Settings.kt`). Neue Strings in `values/strings.xml` (Englisch) und
`values-de/strings.xml` (Deutsch). Kein neues UI-Framework. Jeder Schritt baut mit `~/ordo-team/build.sh`.

## Schon vorhanden (MaterialFiles)
Ordner-Navigation mit Brotkrumen, Lesezeichen, Root + Shizuku, ZIP/TAR/7z (lesen, entpacken, erstellen),
FTP/SFTP/SMB/WebDAV, FTP-Server inkl. Schnellkachel, SAF-Ordner, Suche nach Namen, Sortierung, Liste/Raster,
versteckte Dateien, Homescreen-Verknüpfungen, Bildbetrachter, Texteditor, APK-Infos, Eigenschaften, Rechte/Symlinks,
Themes inkl. Schwarz.

## Phase 1 – Samsung-Gleichstand
- [x] P1.1 Startseite: Kategorien (Bilder, Videos, Audio, Dokumente, Downloads, APKs, Archive) über MediaStore mit
      Anzahl und Größe, „Zuletzt verwendet", Speicher-Übersicht je Laufwerk, Schnellzugriff auf Lesezeichen.
- [x] P1.2 Papierkorb: Löschen verschiebt in `.Trash` des Laufwerks (eigene Metadaten), Wiederherstellen,
      endgültig löschen, automatisch leeren nach 30 Tagen, Einstellung zum Abschalten.
- [x] P1.3 Speicheranalyse: große Dateien, Duplikate (Größe → Hash), lange ungenutzte Dateien, alte APKs,
      Vorschaubilder-Cache (`.thumbnails`), leere Ordner; Auswahl und Löschen in den Papierkorb.

## Phase 2 – Mehr als Samsung
- [ ] P2.1 Tabs + Zwei-Spalten-Ansicht (Tablet/Querformat) mit Kopieren/Verschieben zwischen den Spalten.
- [x] P2.2 Inhaltssuche (Text in Dateien, Regex), Filter nach Typ/Größe/Datum.
- [x] P2.3 Tresor: AES-256-GCM-Verschlüsselung von Dateien (Tink), Entsperren per Fingerabdruck/Bildschirmsperre.
      Offen: App-Sperre, Schlüssel an Entsperrung binden (braucht erst Sicherung/Export).
- [x] P2.4 App-Manager: installierte Apps, APK sichern, Split-APK/XAPK installieren, Deinstallieren, App-Infos.
- [x] P2.5 Kopiertempo + Restzeit (Ordnergrößen stehen in der Speicheranalyse).
- [ ] P2.6 Medien: eingebauter Audio-/Video-Player und PDF-Ansicht (Plattform-APIs, keine großen Bibliotheken).

## Phase 2b – aus dem Wettbewerbsvergleich (docs/WETTBEWERB.md)
- [x] Beschriftete Auswahlleiste unten, „Kopieren/Verschieben nach…", Umbenennen in der Auswahl.
- [x] Leere Systemordner im Schnellzugriff ausblenden.
- [x] Mehrere Dateien umbenennen (Muster mit Nummer).
- [x] PDF-Ansicht eingebaut (PdfRenderer).
- [x] Startseite: Suchfeld, Speicherkarte mit Prozent, Glas-Leiste oben; Auswahlleiste als Glas (BlurView).
- [x] Sicherung auf USB-Stick oder anderen Ort (Drive über die Systemauswahl) als ZIP, optional AES-256,
      inkl. Tresor; normale Dateien per Knopf sicher wiederherstellen. Offen: automatische Sicherung nach Zeitplan.
- [x] Anzeigegröße wählbar: Liste und Raster je in Klein/Mittel/Groß (Menü „Anzeigen und Sortieren"), mit 5.000
      Audiodateien geprüft. Offen: eigene Einstellung je Kategorie.
- [x] Impressum & Datenschutz in der App (Menü, Seitenleiste, Über) und als Webseite (`docs/`, GitHub Pages).
- [x] Piktogramme aus einem Satz (Material Symbols Rounded, gefüllt; erzeugt von `utils/material-symbols.py`),
      App-Icon in der sicheren Zone des Launchers; abgesichert durch `IconResourcesTest`.
- [x] Suchfeld der Startseite bleibt beim Scrollen in der Glas-Leiste stehen; alle Ladezustände nutzen eine
      Animation (`LoadingIndicator` aus Material 3 Expressive); abgesichert durch `LayoutResourcesTest`.
- [x] Startseite mit einer schlanken Glas-Leiste (Seitenmenü, Suche, KI-Befehl, Mehr in einer Zeile, 64 dp hoch);
      das Seitenmenü der Dateiliste auch auf der Startseite, neu gestaltet (Seitenton, Akzent-Pille,
      Haarlinien, Kopf mit App-Icon); abgesichert durch `LayoutResourcesTest`.
- [x] Suchleiste der Startseite wahlweise unten (Einstellungen › Aussehen), über der Navigationsleiste in
      Daumennähe, wechselt ohne Neustart; abgesichert durch `HomeLayoutTest` und `e2e/header-position.sh`.
- [x] Durchgängige Bewegung: Menüs und Dialoge mit Fensteranimation, neun animierte Piktogramme in der
      Einstellungsübersicht, lebendige Farbauswahl sowie visuelle Auswahlfenster für Nachtmodus, Animationen und
      Position der Startseiten-Suchleiste. Alles folgt Einstellungen › Aussehen › Animationen und zusätzlich der
      Android-Systemeinstellung „Animationen entfernen“; Geräteablauf in `e2e/settings-visual.sh`.
- [ ] Datenmüll: leere Ordner, Thumbnail-Caches, Restdateien in der Speicheranalyse.
- [ ] Ungenutzte Apps (Nutzungsdaten-Erlaubnis), Erinnerung „Speicher fast voll".
- [ ] Teilen in der Nähe (Quick Share über Android-Teilen).
- [ ] Cloud (Drive/OneDrive) – braucht eigene OAuth-Zugänge (Belkis).

## Phase 3 – Play Store
- [ ] P3.1 Name final. Erledigt: eigenes Icon, Farben, About-Seite mit Dank an MaterialFiles, README.
- [ ] P3.2 Store-Texte DE/EN, Screenshots, Feature-Grafik. Erledigt: Datenschutzerklärung mit öffentlichem Link
      <https://beko2210.github.io/ordo/datenschutz.html>.
- [ ] P3.3 Begründungen für `MANAGE_EXTERNAL_STORAGE`, `QUERY_ALL_PACKAGES`, `REQUEST_INSTALL_PACKAGES`,
      Vordergrunddienste: Dateiaufträge `dataSync`, FTP-Server `specialUse` (docs/PLAY-BERECHTIGUNGEN.md).
- [ ] P3.4 Release-Signatur, `bundleRelease`, 16-KB-Seiten-Prüfung der nativen Bibliothek, CI nur bei PR.
- [ ] P3.5 Geschlossener Test (12 Tester, 14 Tage) – Belkis; danach Produktion. Repo ist öffentlich (GPL).
