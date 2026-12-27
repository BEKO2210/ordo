# Testabdeckung

Kover misst die JVM-Zeilen- und Zweigabdeckung der lokalen Debug-Unit-Tests (`./gradlew :app:koverXmlReportDebug`).
Der Android-CI-Workflow prüft danach im `test`-Job mit `python3 utils/coverage-check.py` die Untergrenzen für Zeilen
und Zweige, für die ganze App und je Paket (Unterpakete zählen mit); fällt ein Wert darunter, schlägt der Job fehl.
Darunter listet das Skript die 20 Dateien mit den meisten Zeilen, die kein Test erreicht: die nächste Arbeit. Geräte-
und End-to-End-Tests fließen nicht in diese Messung ein, auch nicht die Tests gegen echte Server (eigener CI-Job
`servers`, siehe `e2e/README.md`): Deshalb steht dort etwa `provider/smb/client/Client.kt` mit 340 von 377 Zeilen.

**Ganze App am 27.12.2026 (CI-Lauf 52116386605, 3729 Tests, davon 102 übersprungen): 67,60 % der Zeilen (52.646 von
77.882) und 55,16 % der Zweige.** Untergrenzen: 66 % und 54 %.

Die Untergrenzen stehen im Skript und nicht als Kover-Regeln: Kover 0.9.11 kennt je Berichtsvariante nur einen
Filter, Paketfilter in mehreren Regeln überschreiben einander (der Bericht enthielt dann nur das letzte Paket).

## Was nicht gemessen wird, und ob das noch stimmt

| Ausgenommen | Warum | Hinterfragt am 27.12.2026 |
|---|---|---|
| `ftpserver`, `provider.root`, `provider.linux` (dazu Apache FtpServer und MINA) | Seit dem 23.11.2026: Mit Instrumentierung erreichte `ProviderFtpFileTest` die nativen Provider. Die Klassen standen mit 0 % im Bericht, auch wo Tests sie prüfen. | **Aufgehoben.** Der Grund besteht nicht mehr: Alle Tests unter `ftpserver`, `provider`, `filejob` und `trash` laufen auch mit Instrumentierung. 598 geprüfte Zeilen zählen jetzt mit (`provider.linux` 334 von 1.278, `ftpserver` 223 von 433, `provider.root` 41 von 322). Das hebt den Gesamtwert um etwa 0,8 Punkte, ohne einen neuen Test. |
| Die Module `:llm` (eine Datei) und `:ffmpeg` (acht Dateien von Media3) | Kover misst nur `:app`. | Bleibt offen: Beide sind Hüllen um nativen Code. `:llm` hat einen Test, der nur auf einem Gerät läuft. |
| Neun angepasste Klassen fremder Bibliotheken in `app/src/main/java` (`androidx`, `com.google`, `com.hierynomus`, `net.schmizz`, `at.bitfire`) | Der Berichtsfilter nimmt nur `me.zhanghai.android.files`. | Bleibt offen und gehört gemessen: Es ist Code, den Ordo ausliefert, und die Klassen für SMB, SFTP und WebDAV fassen Dateien an. |
| Nativer Code (`syscall.c`, `hiddenapi.c`, `ordo_llm.cpp`, zusammen 1.975 Zeilen) | Kover sieht nur JVM-Klassen. | Bleibt: Nur Gerätetests erreichen ihn. `ShadowSyscall` ersetzt ihn in JVM-Tests durch java.nio; der Code darüber läuft echt. |

Mitgezählt, obwohl niemand ihn von Hand schreibt: erzeugter Code (`databinding` und die Java-Dateien aus AIDL) und die
Debug-Quellen. Das senkt den Wert eher; ausgenommen wird es nicht, damit die Zahl nicht durch einen Filter steigt.

## Mutationstest

Abdeckung sagt nur, dass eine Zeile lief. `./gradlew :app:mutationTest` (PIT 1.30.2) ändert den Bytecode an je einer
Stelle (Bedingung umgedreht, Grenze verschoben, Aufruf weggelassen, Rückgabewert ersetzt) und lässt die Tests laufen,
die diese Stelle erreichen. Merkt es keiner, prüft niemand diese Regel. `python3 utils/mutation-report.py` zeigt je
Datei den Anteil und jede unbemerkte Änderung. Die Klassen und ihre Tests stehen in `utils/mutation-targets.txt`;
`-Pmutate=PartFileJournal` nimmt nur diese Zeile. Robolectric-Tests laufen mit; ein Test mit `mockkStatic` auf eine
Android-Klasse nicht (`BackupRestoreJobTest`), seine Wirkung fehlt in der Zahl für `Backup.kt`.

Gemessen am 27.12.2026 (pop-os, OpenJDK 21, dieselben 1.304 Änderungen vorher und nachher, etwa drei Minuten):

| Datei | Vorher | Nachher |
|---|---:|---:|
| `backup/Backup.kt` (Sicherung, Namen, Ende einer ZIP) | 40 % | 63 % |
| `provider/common/PartFileJournal.kt` | 49 % | 82 % |
| `filejob/FileJobs.kt`, nur `CopyFileJob` (Namen für Kopien, Zip-Slip) | 70 % | 73 % |
| `vault/VaultStore.kt` (Format der Info-Datei) | 78 % | 84 % |
| `editor/image/EditRecipe.kt` | 79 % | 89 % |
| `trash/Trash.kt` | 80 % | 85 % |
| `viewer/audio/Playlists.kt` (M3U) | 89 % | 92 % |
| `backup/Restore.kt` (Verzeichnis des Tresors, Namen beim Wiederherstellen) | 92 % | 92 % |
| **Zusammen** | **75,8 %** | **85,4 %** |

Nicht mitgezählt sind nur die Nullprüfungen, die der Kotlin-Compiler von sich aus an Aufrufe von Java-Code hängt.
Mitgezählt sind Änderungen, die von außen nicht zu sehen sind (ein fehlendes `printStackTrace()`, ein nicht
geschlossener Datenstrom, eine Grenze, deren beide Seiten dasselbe ergeben): 100 % sind nicht erreichbar. Unbemerkt
bleibt weiterhin, wenn `fd.sync()` in Tresor und Papierkorb fehlt: Das zeigt nur ein Stromausfall.

## Je Paket

CI-Messung vom 27.12.2026 (Lauf 52116386605, OpenJDK 21). Untergrenze = `floor(Messwert) - 2`; sie steigt nur.

| Paket | Zeilen | Untergrenze | Zweige | Untergrenze |
| --- | ---: | ---: | ---: | ---: |
| `launcher` | 99,31 % | 97 % | 98,84 % | 96 % |
| `trash` | 94,90 % | 92 % | 85,34 % | 83 % |
| `documents` | 93,75 % | 91 % | 82,19 % | 80 % |
| `provider.archive` | 93,07 % | 91 % | 90,37 % | 88 % |
| `vault` | 93,07 % | 91 % | 81,76 % | 79 % |
| `backup` | 91,45 % | 89 % | 75,95 % | 73 % |
| `ai` | 91,02 % | 89 % | 80,98 % | 78 % |
| `provider.common` | 86,16 % | 84 % | 78,07 % | 76 % |
| `player` | 85,87 % | 83 % | 65,74 % | 63 % |
| `filejob` | 84,27 % | 82 % | 68,87 % | 66 % |
| `viewer` | 80,60 % | 78 % | 58,56 % | 56 % |

`filejob` gemessen am 09.12.2026 (Branch test/r107-filejob-jobs, ganze Suite). Robolectric-Tests lassen die Jobs
synchron auf echten temporären Ordnern laufen: Ein java.nio-Testdateisystem (`NioTestFileSystem`) ersetzt den
Linux-Provider mit nativem Code, und eine kleine Testnaht (`FileJob.prompts`, in der App immer `null`) beantwortet
die Konflikt- und Fehlerdialoge nach Skript. Der Testheap ist dafür auf 1 GB angehoben (`app/build.gradle`). Alle
übrigen Pakete liegen unter 15 % und sind überwiegend Oberfläche.

`viewer` gemessen am 17.12.2026 (Branch test/cov-viewer, ganze Suite). Robolectric-Tests öffnen den Videoplayer mit
echtem ExoPlayer (Ordner-Token, Tresor-Video, Tasten, Knöpfe, alle Sheets, Neuaufbau), die Musikbibliothek auf einem
MediaStore-Ersatz, den Musikplayer mit dem Klang-Sheet und die leere Videobibliothek. Dateiinhalte, Dateiinfos und
die Videoliste lesen über den Linux-Provider mit nativem Code und bleiben Gerätetests. Zweite Runde am selben Tag
(Branch test/cov-viewer2, ganze Suite, 2907 Tests): Bildbetrachter, Texteditor und Entpacken lesen echte Dateien über
`NioTestFileSystem`, der Tag-Editor schreibt die Fixture-Songs, Musikplayer, Warteschlange, Mini-Player und
Schlaf-Timer laufen gegen den echten `AudioPlaybackService` (über Robolectrics Bind-Service verbunden), dazu
Klang-Bilder, Equalizer-Kurve und Balance mit nativer Grafik, Video-Info und das Cast-Sheet. Dritte Runde am selben
Tag (Branch test/cov-viewer3, ganze Suite, 2993 Tests): Untertiteldateien auf echtem ExoPlayer (Zeichensatz,
Verzögerung, Geräuschbeschreibungen, Lesehilfe, Sheet), der Signalweg mit den Formaten, die Media3 meldet, und den
Messwerten, Profi-Spulen (Zoom, Einzelbild, A-B), Wischgesten und Fehlermeldungen des Videoplayers, Ton- und
Netzwerk-Sheet, die Videositzung über einen echten MediaController, der Videoplayer auf `NioTestFileSystem`-Dateien
(Weiterschauen, Video-Info, Löschen), Playlists der Musikbibliothek, Seekbar und Cover-Gesten des Musikplayers sowie
Zeichenansichten mit nativer Grafik. Offen bleiben die GL-Bildeffekte (`viewer/video/picture`, auch die
Pipeline-Entscheidung, die echte Videospuren braucht), Cast mit einem echten Empfänger, die Videobibliothek mit
Einträgen (sie liest Dateiinfos über den Linux-Provider), Löschen und Bearbeiten von Linux-Pfaden und der PDF-Renderer
(auf der JVM nicht verfügbar). Vierte Runde am 24.12.2026 (Branch test/viewer-coverage, CI, 3415 Tests,
80,11 %): die Videobibliothek mit Regalen und Weiterschauen, Cast-Quellen und Untertitel, Profi-Spulen, Entpacken, und
im Signalweg der Satz, welcher Hochskalierer läuft und warum.

`launcher` gemessen am 17.12.2026 (Branch test/cov-launcher, ganze Suite). Robolectric-Tests schalten die
Icon-Aliase über den echten Komponentenstatus, prüfen den verzögerten Farbwechsel von Ordos eigenem Icon bis zum
Hintergrund (ProcessLifecycleOwner), eine vom System verweigerte Umschaltung und die Long-Press-Einträge.

`ai` gemessen am 17.12.2026 (Branch test/cov-ai, ganze Suite). Robolectric-Tests öffnen das Befehls-Sheet auf einer
echten Activity: vorgegebene Pläne bis Vorschau, Ausführen und Rückgängig, Filter-Chips, Rückfragen, Ablehnungen und
die Ergebnisliste; Modellantworten kommen wie bei DebugAiActivity von außen. Der Download läuft gegen Robolectrics
DownloadManager, das fertige Modell ist eine Sparse-Datei mit gespeichertem Prüfstempel. Ohne llama.cpp auf der JVM
bleiben Laden und Antworten des Modells sowie die Zeichenansichten (AuroraView, Teile von AiOrbView) Gerätetests.

## Bekannte Lücken

- `ai`: Der lokale Modellaufruf (llama.cpp, gespeicherter Prompt-Zustand) und die Zeichenansichten brauchen
  weiterhin Gerätetests.
- `filejob`: Kopieren, Verschieben (auch auf ein zweites Volume, also Kopieren und Löschen), Löschen, Umbenennen,
  Anlegen, Speichern, Schreiben, Rechte, Besitzer, Gruppe, SELinux-Kontext, Tresor und Papierkorb (Zurücklegen,
  Löschen in den Papierkorb) laufen auf echten Dateien, mit jeder Antwort der Dialoge (Überspringen, Ersetzen,
  Umbenennen, Zusammenführen, „für alle“, Wiederholen, Abbrechen) und mit Abbruch mitten in einer Datei. Dazu
  kommen die beiden Dialoge selbst und der Service (Worker, Abbruch aus der Benachrichtigung, Zeitlimit) sowie die
  ausgelagerten Regeln (Duplikatnamen, Zip-Slip, Grenzen der Wiederherstellung, atomisches Schreiben). Offen
  bleiben Archive packen und entpacken, Sicherung und Wiederherstellung (libarchive ist nativ, `Os` braucht echte
  Dateideskriptoren), Öffnen und Teilen über den FileProvider und das Schreiben externer Textdateien; das sind
  die fehlenden gut 37 %.
- `trash`: Robolectric-Tests prüfen Liste, Ablauf-Bereinigung, Zusammenfassung und Bildschirm auf echten Dateien in
  einem temporären Ordner (mockk bildet ihn für `Trash.rootOf` auf `/storage/emulated/0` ab). `moveToTrash` und
  das Zurücklegen laufen über den Linux-Dateisystem-Provider mit nativem Code und bleiben Geräte-Tests.
- `vault`: Robolectric-Tests laufen mit dem echten Tink-Schlüsselbund; der Android Keystore ist durch einen
  In-Memory-Ersatz (`testing/RobolectricApp.kt`) vertreten. Offen: das erfolgreiche Öffnen über den
  Proxy-Dateideskriptor (Robolectric hat keine App-FUSE-Brücke), Biometrie-Erfolg und Video-Abspielen.
- `backup`: Formular, Prüfung, Picker-Ergebnisse und alle Status-Ansichten sind über Robolectric abgedeckt. Die in
  `FileJobs` liegenden vollständigen Sicherungs- und Wiederherstellungsabläufe sowie USB-/SD-Erkennung mit echten
  Laufwerken fehlen.
- `ftpserver`: `ProviderFtpFile` läuft in Unit-Tests gegen ein echtes temporäres Dateisystem. Service,
  Benachrichtigung, Tile, Netzwerkadresse und laufender FTP-Listener brauchen Android-/Netzwerktests.
- `provider.common`: Die atomaren Fremdprovider-Helfer sind teilweise abgedeckt; Channels, Watch-Service,
  Pfadimplementierungen und providerabhängige Fehlerpfade sind weitgehend offen.

### Unterbrochene Schreibvorgänge (#446)

Was nach einem Vorgang, der erst gelingt und dann scheitert, heil sein muss, und welcher Test die Dateien an Quelle
und Ziel danach prüft (nicht nur, dass ein Dialog zugeht):

| Fall | Danach muss gelten | Geprüft durch | Offen |
|---|---|---|---|
| Ziel läuft mitten in der Datei voll | Jede Datei steht ganz an genau einem Ort. Eine Datei, die ersetzt werden sollte, hat ihren alten Inhalt. Am Ziel liegt keine halbe Datei und keine Teil-Datei. | `TargetFailsMidWriteTest` (Verschieben, Kopieren, Ersetzen, „Wiederholen“, Abbrechen); `WriteForeignReplacingTest`, `WriteLocalReplacingTest` (Speichern); auf dem Gerät `e2e/copy-full.sh`, `e2e/archive-extract-full.sh`, `e2e/text-editor-atomic-save.sh` | – |
| Netzfreigabe reißt beim Ersetzen ab | Altes Ziel und Quelle bleiben, keine `.ordo-`-Datei bleibt liegen; ein Ersetzen, das zwischen seinen Umbenennungen endet, wird beim nächsten Start zurückgestellt. | `ForeignCopyMoveReplaceTest`, `AbortedTransferTest` (echter Socket, 426/451), `TargetFailsMidWriteTest` (derselbe providerneutrale Kopierweg), `DocumentMoveTest`; auf dem Gerät `e2e/ftp-aborted-move.sh` | Echte SMB-, SFTP- und WebDAV-Server, deren Verbindung mitten im Hochladen endet: nur von Hand. |
| SD-Karte oder USB-Stick wird beim Verschieben gezogen | Die Quelle bleibt ganz, solange die Kopie nicht ganz angekommen ist. | `TargetFailsMidWriteTest` als Ersatz (das Ziel nimmt mitten in der Datei nichts mehr an); `PartFileJournalTest.cleanUpKeepsTheRecordOfAnUnreachablePath` | Das Ziehen selbst: nur von Hand am Gerät. |
| Prozess endet zwischen Datei- und Metadaten-Änderung | Teil-Dateien und halbe Sicherungen sind nach dem nächsten Start weg, ein abgeschnittenes Ersetzen ist zurückgestellt, Tresor und Papierkorb listen keine halben Einträge. | `PartFileJournalTest`, `ForeignCopyMoveReplaceTest`, `BackupRestoreJobTest`, `VaultStoreTest`, `VaultRobolectricTest`, `TrashStorageTest`; auf dem Gerät `e2e/filejob-safety.sh` (Nachtlauf), `e2e/copy-replace.sh` | Die temporäre Datei beim Speichern eines Bildrezepts (`EditRecipeStore`) und einer Wiedergabeliste steht in keinem Journal; nach einem Abbruch räumt sie niemand weg. Das Ersetz-Journal des Linux-Anbieters hat keinen Test (nativer Code). |
| Wiederherstellen auf ein Ziel, das voll läuft | Fertige Dateien bleiben, keine halbe oder temporäre Datei bleibt liegen, vorhandene Dateien sind unverändert, und der Bildschirm sagt, dass Dateien fehlen. | Auf dem Gerät `e2e/restore-full.sh`; Abbruch und beschädigte Sicherung mitten im Wiederherstellen: `ArchiveBackupRestoreTest`, `BackupRestoreSafetyTest` | Ein JVM-Test für den Schreibfehler selbst: `RestoreEntrySink` schreibt über einen `FileOutputStream` ohne Einhängepunkt. |

`e2e/restore-full.sh` fand am 24.12.2026 einen Fehler: Nach einer Wiederherstellung, die sofort scheitert, fehlte
auf dem Bildschirm der Knopf „Fertig“, weil die noch laufende Überblendung des Zustands davor ihn am Ende wieder
ausblendete (`BackupFragment.updateStatus`). Der Test prüft den Knopf seither.

Der HTML-Bericht entsteht mit `./gradlew :app:koverHtmlReportDebug` unter
`app/build/reports/kover/debug/html`. Der XML-Bericht liegt unter
`app/build/reports/kover/debug/report.xml`.

`player` gemessen am 17.12.2026 (Branch test/cov-player, ganze Suite). Robolectric-Tests starten den
Wiedergabedienst und prüfen Warteschlange, Modi, Sleep-Timer, Hörbuch-Fortsetzung und welche Controller die
Warteschlange ändern dürfen; ein WAV über einen Content-Provider spielt dabei echt (Kopfhörer ab und wieder an,
Ausblenden beim Pausieren). Dazu Audiofokus, Plattform-Equalizer, das Kopfhörer-Sheet, Cast-Player und
Geräte-Suche. Offen bleiben vor allem der Cast-Verbindungsaufbau mit echter Geräteprüfung (`CastManager`),
`PathDataSource` über den Linux-Provider mit nativem Code und die Bit-perfekt-Ausgabe an einem USB-DAC.
