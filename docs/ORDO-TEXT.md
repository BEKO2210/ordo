# Ordo Text als eigene App

Ordo Text zeigt alle Texte des Geräts und öffnet jeden auf einer eigenen Karte. Es sind immer die normalen Dateien; Ordo legt keine eigene Sammlung an. Wie der
Editor selbst arbeitet, steht in [TEXT-EDITOR-SECURITY.md](TEXT-EDITOR-SECURITY.md).

**Wege hinein:** das eigene Symbol (Einstellungen › „Eingebaute Apps“, acht Farben, ab Werk aus), das Seitenmenü und die Kachel „Ordo Text“ auf der Startseite
(ab Werk ausgeblendet). Bauweise wie bei Ordo Bilder: `launcher.TextAlias` und sieben Farben, Ziel `viewer.text.home.TextLauncherActivity`, nicht exportiert.

**Startseite, von oben nach unten:**

- **Nicht gespeichert:** Texte, deren Editor ohne Speichern verlassen wurde, auch wenn ihre Karte weggewischt wurde. Ein Tipp holt sie samt Zeile zurück, langes
  Drücken bietet „Verwerfen“. Haben mehrere Fenster in dieselbe Datei geschrieben, steht jeder Text für sich da; keins ersetzt oder löscht den eines anderen.
  Hat sich die Datei seitdem geändert oder ist nicht sicher, zu welcher Datei ein Text gehört, fragt Ordo; beide bleiben. Gesichert wird auch während des Schreibens:
  drei Sekunden nach dem letzten Buchstaben, spätestens etwa alle 15 Sekunden.
- **Zuletzt bearbeitet:** bis zu acht Texte, in die etwas geschrieben wurde, mit der Zeile, in der man war. Abschaltbar in den Einstellungen von Ordo Text;
  Abschalten löscht die Liste.
- **Alle Texte**, neueste zuerst, nach Notizen, Code und Daten, Protokollen oder nach Ordnern.

Die Suche schaut zuerst in die Namen, dann in den Inhalt (`ContentSearch`, dieselbe wie in der Dateiliste, Dateien bis 20 MB). Das Plus fragt über Ordos
Dateiliste nach Ordner und Namen; eine vorhandene Datei wird nur geöffnet, nie ersetzt.

**Woher die Liste kommt:** aus dem Verzeichnis, das Android ohnehin führt (MediaStore), in einem Durchgang wie bei der Startseite (`HomeRepository.loadFiles`).
Ordo läuft dafür nicht noch einmal durch alle Ordner. Gelesen wird im Hintergrund.

**Keine Spuren:** „Zuletzt bearbeitet“ nennt keine Dateien im Tresor, keine versteckten, fremden und keine auf Servern oder in Archiven (`mayRemember`). Nicht
gespeicherter Text wird dagegen bei jeder Datei außerhalb des Tresors aufgehoben, ohne Frist, bis er gespeichert oder verworfen ist. Zieht eine
Datei in den Tresor, verschwindet ihr Eintrag; gibt es nicht gespeicherten Text, der zu ihr gehört oder gehören könnte, fragt Ordo vorher und führt zu dem Text. Umbenennen,
Verschieben, Papierkorb und Wiederherstellen in Ordo nehmen beides mit, auch offene Fenster. Endgültiges Löschen löscht den Eintrag; der nicht gespeicherte Text bleibt unter „Nicht gespeichert“. Was die Dateiliste nicht zeigt, zeigt auch Ordo Text nicht
(`TextLibrary.isShown`).

**Größe:** Ordo Text öffnet und speichert Texte bis 1 MB und warnt vorher. Ein größerer wird nicht gekürzt, sondern bleibt unter „Nicht gespeichert“.

**Mehrere Texte:** Jeder Text aus Ordo Text bekommt eine eigene Karte in der App-Übersicht; derselbe Text kommt auf seine Karte zurück. „Zurück“ führt zur
Startseite von Ordo Text, „Startseite“ im Menü zu Ordo.

**Tests:** `TextLibraryTest`, `UnsavedTextTest`, `TextHomeLookTest`, `TextEditorPageTest`, `BuiltInAppTest`; Gerät: `e2e/text-app.sh`, `e2e/launcher-icons.sh`.
