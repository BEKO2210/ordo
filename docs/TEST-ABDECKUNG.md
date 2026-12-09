# Testabdeckung

Kover misst die JVM-Zeilendeckung der lokalen Debug-Unit-Tests (`./gradlew :app:koverXmlReportDebug`). Der
Android-CI-Workflow prüft danach im `test`-Job mit `python3 utils/coverage-check.py` die Untergrenzen je Paket
(Unterpakete zählen mit); unterschreitet ein Paket seine Untergrenze, schlägt der Job fehl. Geräte- und
End-to-End-Tests fließen nicht in diese Messung ein.

Die Untergrenzen stehen im Skript und nicht als Kover-Regeln: Kover 0.9.11 kennt je Berichtsvariante nur einen
Filter, Paketfilter in mehreren Regeln überschreiben einander (der Bericht enthielt dann nur das letzte Paket).

Von der Instrumentierung ausgenommen sind `org.apache.ftpserver.*`, `org.apache.mina.*`,
`me.zhanghai.android.files.ftpserver.*`, `provider.root.*` und `provider.linux.*` (Begründung in `app/build.gradle`).

Messung vom 03.12.2026 (main nach 1.0.1, OpenJDK 21); `trash`, `vault` und `backup` vom 09.12.2026 mit den
Robolectric-Tests (siehe unten). Untergrenze = `floor(Messwert) - 2`.

| Paket | Zeilenabdeckung | Untergrenze |
| --- | ---: | ---: |
| `backup` | 91,04 % | 89 % |
| `vault` | 90,38 % | 88 % |
| `trash` | 87,88 % | 85 % |
| `ai` | 56,91 % | 54 % |
| `player` | 50,69 % | 48 % |
| `launcher` | 28,04 % | 26 % |
| `viewer` | 20,13 % | 18 % |
| `documents` | 18,83 % | 16 % |
| `provider.common` | 14,77 % | 12 % |
| `filejob` | 6,41 % | 4 % |

`filejob` gemessen am 09.12.2026 (Branch test/r107-filejob); die Abläufe selbst hängen an Android und werden
auf Geräten geprüft (`e2e/filejob-safety.sh` und weitere). Alle übrigen Pakete liegen unter 15 % und sind
überwiegend Oberfläche.

## Bekannte Lücken

- `ai`: Android-Ansichten, Sheet-Lebenszyklus und der lokale Modellaufruf brauchen weiterhin Geräte- bzw.
  Integrationstests; die JVM-Suite deckt vor allem Planen, Prüfen, Zählen und Ausführen ab.
- `filejob`: Die großen, Android-gebundenen Jobabläufe und Benachrichtigungen dominieren das Paket. Unit-Tests
  decken die ausgelagerten Regeln für Konflikte, atomisches Schreiben, Cache-Bereinigung,
  Übertragungsschätzung, Duplikatnamen, Zip-Slip-Prüfung beim Entpacken, Grenzen der Wiederherstellung und das
  Schreibbar-Machen im Fehlerdialog ab. Kopieren, Verschieben, Löschen und Umbenennen selbst brauchen den
  `FileJobService` (Texte, Benachrichtigungen, Dialoge) und bleiben ohne Robolectric oder eine Testnaht offen.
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

Der HTML-Bericht entsteht mit `./gradlew :app:koverHtmlReportDebug` unter
`app/build/reports/kover/debug/html`. Der XML-Bericht liegt unter
`app/build/reports/kover/debug/report.xml`.
