<!-- Copyright (c) 2026 Ordo contributors · SPDX-License-Identifier: GPL-3.0-or-later -->

# README-Screenshots für Ordo 1.1.9

Stand: 21.12.2026. Die READMEs verwenden ausschließlich vorhandene Aufnahmen aus
`docs/screenshots/` und `docs/media/`; die bisherigen Badges bleiben erhalten. Am 21.12.2026 hat `utils/readme-shots.sh`
(Emulator, nur Beispieldaten) Startseite, Speicher, Dateien, Analyse, Backup, Tresor, Galerie (`gallery`,
`gallery-selection`) und Bildeditor (`editor-light`, `-color`, `-curves`, `-local`, `-looks`) neu aufgenommen.
Neue Aufnahmen und Gerätetests übernimmt ausschließlich Claude.

## Fehlende Aufnahmen

- [x] **Galerie mit Mehrfachauswahl** (ohne `gallery-undo`) — je eine deutsche und englische Aufnahme mit mehreren markierten
  Bildern, sichtbarer Auswahlzahl und den Aktionen Teilen, Löschen und Abbrechen. Eine ergänzende Aufnahme
  soll Rückgängig nach einer Papierkorb-Löschung zeigen. Das bisherige `files.png` zeigt nur das Dateiraster,
  nicht die Galerie; es bleibt in den READMEs entsprechend beschriftet. Vorgeschlagene Dateien:
  `docs/screenshots/{de,en}/gallery-selection.png` und `gallery-undo.png`.
  Grundlage: [Galerieaktionen](GALLERY.md#mehrfachauswahl); vorhandene Regression:
  [gallery-selection-review.md](../e2e/gallery-selection-review.md).
- [ ] **Startseite mit Papierkorb-Streifen** — je eine deutsche und englische Aufnahme der aktuellen
  Startseite mit sichtbarem Papierkorb-Bereich sowie symmetrischen Kategorien und der Screenshots-Kachel
  mit Anzahl und Größe. Den tatsächlich vorhandenen Quellstand aufnehmen: Im vorliegenden Code ist der
  Papierkorb noch als Kachel angelegt; einen neuen Streifen erst nach dessen Umsetzung zeigen und die
  Bildunterschrift daran anpassen. `home.png` und `home-dark.png` belegen diesen neuen Streifen nicht.
  Vorgeschlagene Dateien: `docs/screenshots/{de,en}/home-trash.png` und `home-trash-dark.png`.
  Grundlage: [HomeFragment.kt](../app/src/main/java/me/zhanghai/android/files/home/HomeFragment.kt)
  und [Papierkorb und Rückgängig](TRASH-UNDO.md).
- [ ] **Bildschirmzoom und große Schrift** — aktuelle Startseite, Bildbetrachter und Bildeditor mit
  erhöhter Android-Schrift- und Anzeigegröße, auf Deutsch und Englisch. Die Aufnahmen sollen die
  vollständigen Beschriftungen und erreichbaren Aktionen zeigen. Bestehende Tablet-Aufnahmen sind kein
  Nachweis für große Systemschrift. Vorgeschlagene Dateien: `docs/screenshots/{de,en}/home-large-text.png`,
  `viewer-large-text.png` und `editor-large-text.png`. Exakte Schrift- und Anzeigeeinstellungen zur Aufnahme
  notieren; keine pauschale Barrierefreiheitsgarantie daraus ableiten.
  Grundlage: [Bildbearbeitung](BILDER-BEARBEITUNG.md) und die 1.1.9-Änderungen in
  [changelogs/default.txt](../fastlane/metadata/android/de-DE/changelogs/default.txt).
- [ ] **Tresor-Backup und Wiederherstellung** — auf Deutsch und Englisch die Sicherung mit ausgewähltem
  Tresor und verpflichtendem Passwortschutz sowie die Wiederherstellungsvorschau mit Tresordateien.
  `backup.png` zeigt bereits die Quellenwahl, aber nicht die vollständige Passwort- und
  Wiederherstellungsansicht. Vorgeschlagene Dateien: `docs/screenshots/{de,en}/backup-vault-password.png`
  und `restore-vault-preview.png`. Keine echten Passwörter oder privaten Dokumente zeigen.
  Grundlage: [BackupFragment.kt](../app/src/main/java/me/zhanghai/android/files/backup/BackupFragment.kt)
  und [Restore.kt](../app/src/main/java/me/zhanghai/android/files/backup/Restore.kt).

## Aufnahmehinweise für Claude

Nur Beispieldaten verwenden, deutsche und englische Ansichten inhaltlich gleich halten und vorhandene
Aufnahmen erst ersetzen, wenn die neuen Bilder geprüft sind. Bei neuen Aufnahmen Datum, Gerät bzw.
Emulatorprofil, Android-Version, App-Version samt Build und Darstellungsoptionen festhalten.

Tresor und Sicherung blockieren Screenshots in Nicht-Debug-Builds über `FLAG_SECURE`. Falls diese Ansichten
für die Dokumentation in einem Debug-Build aufgenommen werden, dies in der Herkunftsangabe nennen;
den Schutz im Release-Build nicht ändern. Die vorhandenen KI-Clips zeigen eine feste Modellantwort in
einem Debug-Build. Diese Einschränkung bleibt in beiden READMEs sichtbar.

Dies ist eine Motivliste, kein Bericht über ausgeführte Gerätetests. Neue Prüfabläufe und Gerätefehler
gehören gemäß [AGENTS.md](../AGENTS.md) als Regression in `e2e/`.

## Pflege der READMEs

`utils/readme/generate.py` erhält alle sechs AUTO-Blöcke: `badges`, `new`, `status`, `screenshots`,
`features` und `tests`. Der Screenshot-Block erzeugt die drei vorhandenen Hero-Ansichten aus
`docs/screenshots/{de,en}/`; die weiteren Bilder sind bei den jeweiligen Funktionen eingebunden.
Die Funktionsliste kommt aus den beiden Play-Beschreibungen, damit auch die Passwortpflicht für
Tresorsicherungen beim Regenerieren erhalten bleibt.

```sh
python3 utils/readme/generate.py
python3 -m unittest discover -s utils/readme
```

Anschließend den `DocsConsistencyTest` ausführen. Maßgebliche Fakten für diese Überarbeitung:

| Angabe | Quelle |
| --- | --- |
| Version 1.1.9, Standard-versionCode 51, minSdk 24, targetSdk 36 | [app/build.gradle](../app/build.gradle) |
| KI-Modell, Downloadgröße, RAM und temporärer Platzbedarf für zwei Modellkopien | [CommandModel.kt](../app/src/main/java/me/zhanghai/android/files/ai/CommandModel.kt) |
| KI-Aktionen und Prüfung von Vorschlägen | [CommandCheck.kt](../app/src/main/java/me/zhanghai/android/files/ai/CommandCheck.kt) |
| Galerie, Bearbeitung, Musik und Video | [Galerie](GALLERY.md), [Bildbearbeitung](BILDER-BEARBEITUNG.md), [Audio](AUDIO-PLAYER.md), [Video](VIDEO-PLAYER.md) |
| Netzwerknutzung und Datenschutz | [Datenschutzerklärung](datenschutz.html), [Datenflüsse](PLAY-DATENSICHERHEIT.md) |

Die READMEs enthalten keine neuen Geschwindigkeits-, Genauigkeits- oder Geräte-Messwerte.
