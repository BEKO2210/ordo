# Schnellzugriff auf der Startseite

Tippe auf der Startseite auf **Mehr**. Unter **Startseite** kannst du mit **Anpassen** die Abschnitte ordnen,
mit **Aktualisieren** die Seite neu laden und **Schnellzugriff** sowie versteckte Dateien ein- oder ausblenden.
Die Schalter wirken sofort. Unter **Zuletzt verwendet** zeigt ein Häkchen, ob **Raster**, **Reihe** oder **Aus**
gewählt ist. **Aussehen** führt zur Wahl des Designs und im neuen Design zur **Farbwelt** mit einer kleinen
Vorschau. Unter **Ordo** findest du **Einstellungen** und **Rechtliches**.

Der Abschnitt **Schnellzugriff** zeigt eingeschaltete **Standardordner** (Einstellungen → Speicher →
**Standardordner**) und **Lesezeichen** (dieselbe Liste wie im Seitenmenü).

Tippe bei **Schnellzugriff** auf **+ Apps** oder unter **Startseite anpassen** auf **Apps zum Schnellzugriff hinzufügen**.
Schalte Ordo Musik, Video, Bilder, PDF oder Text ein und ordne sie mit den Pfeilen zwischen deinen Lesezeichen ein.
Anfangs ist keine App ausgewählt. Ein Tipp auf das App-Symbol öffnet dieselbe Startseite wie im Seitenmenü.
Halte es gedrückt, um es zu entfernen. **Rückgängig** bringt es an seinen Platz zurück. Auswahl und Reihenfolge
bleiben wie Lesezeichen lokal gespeichert. Die Dateisicherung enthält diese Einstellungen nicht.

- **Tippen** öffnet den Ordner in der Dateiliste.
- **Gedrückt halten** oder die entsprechende TalkBack-Aktion zeigt **Öffnen** und **In neuem Fenster öffnen**.
  Lesezeichen kannst du hier auch umbenennen. Bei beiden Ordnerarten gibt es **Aus Schnellzugriff entfernen**.
  Bei einem Standardordner schaltet das den Ordner unter **Standardordner** aus.
- **Entfernen** löscht weder Ordner noch Dateien. Eine Snackbar mit **Rückgängig** stellt die Kachel an derselben Stelle
  mit demselben Namen wieder her; Seitenmenü und Startseite lesen dieselben Einstellungen. Entfernt man eine zweite Kachel,
  gilt die Snackbar der zweiten; endet sie, erscheint wieder die der ersten.
- Ein ausgeschalteter Standardordner lässt sich jederzeit unter Einstellungen → Speicher → **Standardordner** wieder
  einschalten.

Im Seitenmenü öffnet langes Drücken auf einen Ordner ebenfalls ein Menü. Wähle **In neuem Fenster öffnen**,
um eine weitere Dateiliste zu öffnen. Zum Bearbeiten eines Lesezeichens tippst du jetzt im Menü auf **Bearbeiten**.
Bei einem Standardordner führt **Standardordner** zu den Einstellungen. Diese Aktionen sind immer verfügbar.

## Dateien in einem eigenen Fenster

**Einstellungen → Dateien & Ansicht → Dateien in eigenem Fenster öffnen** ist zunächst ausgeschaltet.
Schaltest du die Option ein, öffnet Ordo Bilder, Musik, Videos, Texte und PDFs aus der Dateiliste, der Suche,
**Zuletzt verwendet** auf der Startseite und der Galerie in einem eigenen Fenster. Der Ordner bleibt offen.
In Androids Übersicht der zuletzt verwendeten Apps erkennst du das Fenster am Dateinamen und am Symbol der
zugehörigen Ordo-App. Tippst du dieselbe Datei erneut an, kommt ihr Fenster nach vorn.
Mit **Zurück** gelangst du wieder zur Liste. Musik spielt weiter.

Dateien aus dem Tresor bekommen kein eigenes Fenster und keine eigene Karte in der Übersicht.
**Öffnen mit** und die Auswahl unter **Mit anderen Apps öffnen** funktionieren wie bisher.

Tests in `HomeSheetTest`, `QuickAccessRemovalTest`, `HomeQuickAccessMenuTest` und `OwnWindowTest`.
