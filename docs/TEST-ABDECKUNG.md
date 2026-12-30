# Testabdeckung

Kover misst die JVM-Zeilendeckung der lokalen Debug-Unit-Tests (`./gradlew :app:koverXmlReportDebug`). Der
Android-CI-Workflow prüft danach im `test`-Job mit `python3 utils/coverage-check.py` die Untergrenzen je Paket
(Unterpakete zählen mit); unterschreitet ein Paket seine Untergrenze, schlägt der Job fehl. Geräte- und
End-to-End-Tests fließen nicht in diese Messung ein.

Die Untergrenzen stehen im Skript und nicht als Kover-Regeln: Kover 0.9.11 kennt je Berichtsvariante nur einen
Filter, Paketfilter in mehreren Regeln überschreiben einander (der Bericht enthielt dann nur das letzte Paket).

Von der Instrumentierung ausgenommen sind `org.apache.ftpserver.*`, `org.apache.mina.*`,
`me.zhanghai.android.files.ftpserver.*`, `provider.root.*` und `provider.linux.*` (Begründung in `app/build.gradle`).

Messung vom 17.12.2026 (Branch integrate/1.1.3, ganze Suite, 2765 Tests, OpenJDK 21). Untergrenze =
`floor(Messwert) - 2` zum Zeitpunkt der Anhebung. `ai`, `player`, `trash`, `provider.common` und `filejob`: CI-Messung vom
22.12.2026 (PR #482).

| Paket | Zeilenabdeckung | Untergrenze |
| --- | ---: | ---: |
| `launcher` | 99,31 % | 97 % |
| `documents` | 93,63 % | 91 % |
| `provider.archive` | 92,86 % | 91 % |
| `backup` | 91,23 % | 89 % |
| `vault` | 90,14 % | 88 % |
| `ai` | 89,03 % | 87 % |
| `provider.common` | 86,00 % | 84 % |
| `trash` | 94,87 % | 92 % |
| `player` | 85,41 % | 83 % |
| `filejob` | 84,65 % | 82 % |
| `viewer` | 80,11 % | 78 % |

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
bleiben Laden und Antworten des Modells sowie die Zeichenansichten (Teile von AiOrbView) Gerätetests.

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
  die fehlenden gut 37 %. Zwei gefundene Fehler stehen als `@Ignore`-Tests im Code: Ein im Konfliktdialog
  umbenannter Ordner bleibt leer, sein Inhalt landet im alten Ordner (`ConflictFileJobTest`), und
  `Path.createDirectories()` scheitert, sobald mehr als eine Ordnerebene fehlt (`RestoreFileJobTest`).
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
| SD-Karte oder USB-Stick wird beim Verschieben gezogen | Die Quelle bleibt ganz, solange die Kopie nicht ganz angekommen ist. | `KilledAtEveryStepTest` und `KilledForeignTest` („pulled out“: der Ordner der Karte ist ab einem Schritt weg und später wieder da); `TargetFailsMidWriteTest`; `PartFileJournalTest.cleanUpKeepsTheRecordOfAnUnreachablePath` | Das Ziehen selbst: nur von Hand am Gerät. |
| SD-Karte auf Android 7 bis 10, die nur über das System beschreibbar ist | Ohne Erlaubnis ändert sich nichts, auch die Quelle eines Verschiebens bleibt. Mit Erlaubnis bleibt eine Datei, die ersetzt wird, ganz, bis die neue vollständig ist. Endet Ordo vor oder nach irgendeinem Schritt des Systems (Ersetzen, Verschieben, Beide behalten, Ordner löschen, Wiederherstellen), fehlt nach dem nächsten Start keine Datei und keine hat einen fremden Namen. Eine Karte, die gerade fehlt, gilt nie als leer. | `SdCardFileJobTest` (Android 7, 9 und 10), `DocumentMoveTest` | `e2e/sd-card-old-android.sh` auf Emulatoren mit Android 7, 8, 9 und 10; das Ende mitten im Schritt nur im Unit-Test |
| Prozess endet zwischen Datei- und Metadaten-Änderung | Teil-Dateien und halbe Sicherungen sind nach dem nächsten Start weg, ein abgeschnittenes Ersetzen ist zurückgestellt, Tresor und Papierkorb listen keine halben Einträge. | `PartFileJournalTest`, `ForeignCopyMoveReplaceTest`, `BackupRestoreJobTest`, `VaultStoreTest`, `VaultRobolectricTest`, `TrashStorageTest`; auf dem Gerät `e2e/filejob-safety.sh` (Nachtlauf), `e2e/copy-replace.sh` | Endet der Prozess, nachdem ein ersetztes Netz- oder App-Ordner-Ziel schon neu ist, bleibt die alte Fassung ganz als versteckte `.…ordo-bak` liegen. Wo keine Datei daneben angelegt werden darf (`writeInPlace`, `content://` aus anderen Apps), hinterlässt ein Abbruch mitten im Speichern eine halbe Datei. Eine abgebrochene APK-Sicherung lässt einen versteckten Ordner liegen. |
| Wiederherstellen auf ein Ziel, das voll läuft | Fertige Dateien bleiben, keine halbe oder temporäre Datei bleibt liegen, vorhandene Dateien sind unverändert, und der Bildschirm sagt, dass Dateien fehlen. | Auf dem Gerät `e2e/restore-full.sh`; Abbruch und beschädigte Sicherung mitten im Wiederherstellen: `ArchiveBackupRestoreTest`, `BackupRestoreSafetyTest`; jeder Schreibfehler einzeln: `KilledArchiveTest` | – |

### Jeder Schritt jedes Vorgangs

`testing/DiskSteps` meldet jede Änderung, die ein Vorgang auf der Platte macht, unmittelbar bevor sie geschieht (Anlegen,
Schreiben, Umbenennen, Löschen, Sync; `DiskHooks` hängt dafür in java.io und java.nio, der Linux-Anbieter läuft über
`ShadowSyscall`). `KillTestBase` führt jeden Vorgang damit durch alle Fehler:

- **Kill**: Jeder Zwischenstand der Platte wird zurückgelegt, Ordo startet darauf (`putBackReplacedFiles`,
  `cleanUpLeftOverPartFiles`, `Trash.purgeExpired`, `Vault.cleanUp`).
- **Stromausfall**: Dasselbe, aber jede Datei, deren Inhalt noch kein Sync geschrieben hat, ist leer. Leere neue Dateien
  zählen als Fehler; erlaubt sind sie nur beim Kopieren und Entpacken, wo die Quelle bleibt und nicht jede Datei einzeln
  gesichert wird.
- **Voll / Laufwerk tot / Zugriff entzogen / Lesefehler / Karte gezogen / Abbruch**: Der Vorgang läuft einmal je Schritt;
  genau dieser Schritt (oder alles ab ihm) scheitert.

Danach muss jede Datei an einem Ort, den der Nutzer sieht, ganz sein (Ordner, Papierkorb, Tresor), kein echter Name darf
eine halbe Datei tragen, und keine Teil-Datei bleibt liegen. `theHarnessNoticesHalfAFileAndALostOne` belegt, dass das
Verfahren sorgloses Kopieren erkennt. Am 27.12.2026 waren das gut 7000 Läufe.

| Vorgang | Test | Fehler |
|---|---|---|
| Kopieren, Verschieben im Laufwerk und auf ein anderes (beide Richtungen), Ersetzen, Zusammenführen, Löschen, Umbenennen, Papierkorb hin und zurück, Tresor hinein (auch der allererste) und heraus, Speichern im Texteditor | `KilledAtEveryStepTest` | alle |
| Kopieren, Verschieben und Ersetzen über `ForeignCopyMove` (Netz, Ordner anderer Apps), Speichern dort | `KilledForeignTest` | alle |
| Archiv erstellen, entpacken, Sicherung zurückspielen (mit Tresor) | `KilledArchiveTest` | alle; libarchive ist hier java.util.zip |
| Wiedergabeliste, Bildbearbeitung, Tags, exportiertes Bild, Bearbeitung aus dem Tresor | `KilledWhileSavingTest` | Kill, Stromausfall |
| Zwei Vorgänge an denselben Dateien, Dateien, die sich beim Verschieben ändern | `TwoAtOnceTest` | der zweite läuft bei jedem Schritt des ersten ganz durch |
| Sehr viele kleine Dateien (10.000, mit `ORDO_MANY_FILES` mehr) | `ManyFilesTest` | – |

**Bekannte Lücke:** In Ordnern, die über die Auswahl des Systems geöffnet sind (Storage Access Framework), schreibt eine Kopie
innerhalb dieser Ordner sofort unter dem echten Namen. Ein Kill mittendrin lässt dort eine halbe Datei. Der Weg über eine
Teil-Datei ist auf `quality/saf-parts` zweimal gescheitert; was ein dritter Versuch beantworten muss, steht dort.

Ein exportiertes Bild belegt seinen Namen erst, wenn es ganz ist. Ein Kill genau zwischen Belegen und Umbenennen lässt eine leere
Datei; das ist der einzige Schritt, den `KilledWhileSavingTest` durchgehen lässt, weil sonst das Bild einer anderen App ersetzt
werden könnte.

Nicht darin: das Sichern selbst (`BackupJob`) je Schritt, Dateien über 4 GiB, echtes libarchive und echte Server (dafür
`RealServerFileJobTest`), und das Fenster zwischen dem letzten Blick auf eine Quelle und ihrem Löschen: Was eine andere App
genau dann hineinschreibt, ist ohne Sperre nicht zu bemerken.

Namen nach einem Stromausfall: Das Verfahren verliert nur Inhalte, keine Umbenennungen. Dass Archiv, Wiederherstellung,
Verschieben auf ein anderes Laufwerk und der Weg aus dem Tresor am Ende den Ordner der neuen Dateien schreiben, prüft
`KillTestBase.assertNamesAreSynced`.

**Bekannte Lücke:** Einfaches Kopieren und Entpacken auf das Telefon schreiben neue Dateien nicht sofort fest auf die
Platte, weder Inhalt noch Namen (wie in 1.3.8). Wer von einer Karte kopiert, dort gleich danach die Originale löscht und
binnen etwa einer Minute einen Stromausfall hat, kann beides verlieren. Dasselbe gilt für Ordner, die nur mit Root-Rechten
zu öffnen sind: Dort schreibt Ordo auch ein neues Archiv und aus dem Netz verschobene Dateien nicht sofort fest.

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
