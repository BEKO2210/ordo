# Testabdeckung

Kover misst die JVM-Zeilendeckung der lokalen Debug-Unit-Tests (`./gradlew :app:koverXmlReportDebug`). Der
Android-CI-Workflow prüft danach im `test`-Job mit `python3 utils/coverage-check.py` die Untergrenzen je Paket
(Unterpakete zählen mit); unterschreitet ein Paket seine Untergrenze, schlägt der Job fehl. Geräte- und
End-to-End-Tests fließen nicht in diese Messung ein.

Die Untergrenzen stehen im Skript und nicht als Kover-Regeln: Kover 0.9.11 kennt je Berichtsvariante nur einen
Filter, Paketfilter in mehreren Regeln überschreiben einander (der Bericht enthielt dann nur das letzte Paket).

Von der Instrumentierung ausgenommen sind `org.apache.ftpserver.*`, `org.apache.mina.*`,
`me.zhanghai.android.files.ftpserver.*`, `provider.root.*` und `provider.linux.*` (Begründung in `app/build.gradle`).

Messung vom 03.12.2026 (main nach 1.0.1, OpenJDK 21). Untergrenze = `floor(Messwert) - 2`.

| Paket | Zeilenabdeckung | Untergrenze |
| --- | ---: | ---: |
| `ai` | 56,91 % | 54 % |
| `player` | 50,69 % | 48 % |
| `launcher` | 28,04 % | 26 % |
| `trash` | 24,48 % | 22 % |
| `viewer` | 20,13 % | 18 % |
| `vault` | 19,81 % | 17 % |
| `documents` | 18,83 % | 16 % |
| `backup` | 14,27 % | 12 % |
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
- `vault`: Verschlüsselter Speicher und Freigabe-Tokens sind unit-getestet; Activity, Fragment, ViewModel,
  Keystore-Anbindung und Provider-Lebenszyklus fehlen in der JVM-Messung.
- `backup`: Pfadvalidierung, Konfliktnamen und Quellstream-Fehler sind abgedeckt. Picker, UI und die in
  `FileJobs` liegenden vollständigen Sicherungs- und Wiederherstellungsabläufe fehlen.
- `ftpserver`: `ProviderFtpFile` läuft in Unit-Tests gegen ein echtes temporäres Dateisystem. Service,
  Benachrichtigung, Tile, Netzwerkadresse und laufender FTP-Listener brauchen Android-/Netzwerktests.
- `provider.common`: Die atomaren Fremdprovider-Helfer sind teilweise abgedeckt; Channels, Watch-Service,
  Pfadimplementierungen und providerabhängige Fehlerpfade sind weitgehend offen.

Der HTML-Bericht entsteht mit `./gradlew :app:koverHtmlReportDebug` unter
`app/build/reports/kover/debug/html`. Der XML-Bericht liegt unter
`app/build/reports/kover/debug/report.xml`.
