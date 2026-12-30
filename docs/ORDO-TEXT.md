# Ordo Text als eigene App

Ordo Text zeigt alle Texte des Geräts und öffnet jeden auf einer eigenen Karte. Es sind immer die normalen Dateien; Ordo legt keine eigene Sammlung an. Wie der
Editor selbst arbeitet, steht in [TEXT-EDITOR-SECURITY.md](TEXT-EDITOR-SECURITY.md).

**Wege hinein:** das eigene Symbol (Einstellungen › „Eingebaute Apps“, acht Farben, ab Werk aus), das Seitenmenü und die Kachel „Ordo Text“ auf der Startseite
(ab Werk ausgeblendet). Bauweise wie bei Ordo Bilder: `launcher.TextAlias` und sieben Farben, Ziel `viewer.text.home.TextLauncherActivity`, nicht exportiert.

**Startseite, von oben nach unten:**

- **Nicht gespeichert:** Texte, deren Editor ohne Speichern verlassen wurde, auch wenn ihre Karte weggewischt wurde. Ein Tipp holt sie samt Zeile zurück, langes
  Drücken bietet „Verwerfen“.
- **Zuletzt bearbeitet:** bis zu acht Texte, in die etwas geschrieben wurde, mit der Zeile, in der man war. Abschaltbar in den Einstellungen von Ordo Text;
  Abschalten löscht die Liste.
- **Alle Texte**, neueste zuerst, nach Notizen, Code und Daten, Protokollen oder nach Ordnern.

Die Suche schaut zuerst in die Namen, dann in den Inhalt (`ContentSearch`, dieselbe wie in der Dateiliste, Dateien bis 20 MB). Das Plus fragt über Ordos
Dateiliste nach Ordner und Namen; eine vorhandene Datei wird nur geöffnet, nie ersetzt.

**Woher die Liste kommt:** aus dem Verzeichnis, das Android ohnehin führt (MediaStore), in einem Durchgang wie bei der Startseite (`HomeRepository.loadFiles`).
Ordo läuft dafür nicht noch einmal durch alle Ordner. Gelesen wird im Hintergrund.

**Keine Spuren:** Dateien im Tresor, versteckte, fremde und solche auf Servern oder in Archiven merkt sich Ordo Text nicht (`mayRemember`). Zieht eine Datei in den
Tresor, verschwindet ihr Eintrag; mit nicht gespeichertem Text wird sie dort nicht aufgenommen, und Ordo sagt, warum. Umbenennen, Verschieben, Papierkorb und
Wiederherstellen in Ordo nehmen beides mit; endgültiges Löschen löscht beides. Nicht gespeicherter Text wird ohne Frist aufgehoben, bis er gespeichert, verworfen
oder seine Datei gelöscht ist. Was die Dateiliste nicht zeigt, zeigt auch Ordo Text nicht
(`TextLibrary.isShown`).

**Mehrere Texte:** Jeder Text aus Ordo Text bekommt eine eigene Karte in der App-Übersicht; derselbe Text kommt auf seine Karte zurück. „Zurück“ führt zur
Startseite von Ordo Text, „Startseite“ im Menü zu Ordo.

**Tests:** `TextLibraryTest`, `TextHomeLookTest`, `TextEditorPageTest`, `BuiltInAppTest`; Gerät: `e2e/text-app.sh`, `e2e/launcher-icons.sh`.
