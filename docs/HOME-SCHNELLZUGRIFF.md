# Schnellzugriff auf der Startseite

Der Abschnitt **Schnellzugriff** zeigt eingeschaltete **Standardordner** (Einstellungen → Speicher →
**Standardordner**) und **Lesezeichen** (dieselbe Liste wie im Seitenmenü).

- **Tippen** öffnet den Ordner in der Dateiliste.
- **Gedrückt halten** (oder die TalkBack-Aktion „Langedruck“) öffnet ein Menü:
  - Lesezeichen: Öffnen, Umbenennen (wie in den Einstellungen), **Aus Schnellzugriff entfernen**.
  - Standardordner: Öffnen, **Aus Schnellzugriff entfernen** (schaltet den Ordner auf der Seite **Standardordner** aus).
- **Entfernen** löscht weder Ordner noch Dateien. Eine Snackbar mit **Rückgängig** stellt die Kachel an derselben Stelle
  mit demselben Namen wieder her; Seitenmenü und Startseite lesen dieselben Einstellungen. Entfernt man eine zweite Kachel,
  gilt die Snackbar der zweiten; endet sie, erscheint wieder die der ersten.
- Ein ausgeschalteter Standardordner lässt sich jederzeit unter Einstellungen → Speicher → **Standardordner** wieder
  einschalten.

Regression: `QuickAccessRemovalTest`, `HomeQuickAccessMenuTest`.