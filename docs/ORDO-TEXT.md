# Ordo Text als eigene App

Ordo Text zeigt alle Texte des Geräts und öffnet jeden auf einer eigenen Karte. Es sind immer die normalen Dateien; Ordo legt keine eigene Sammlung an. Wie der
Editor selbst arbeitet, steht in [TEXT-EDITOR-SECURITY.md](TEXT-EDITOR-SECURITY.md).

**Wege hinein:** das eigene Symbol (Einstellungen › „Eingebaute Apps“, acht Farben, ab Werk aus), das Seitenmenü und die Kachel „Ordo Text“ auf der Startseite
(ab Werk ausgeblendet). Bauweise wie bei Ordo Bilder: `launcher.TextAlias` und sieben Farben, Ziel `viewer.text.home.TextLauncherActivity`, nicht exportiert.

Beim ersten Start kannst du das eigene Symbol direkt einschalten oder den Hinweis ausblenden. Später findest du den Schalter unter Einstellungen › Eingebaute Apps.

Die Dateiliste erkennt dieselben Textendungen wie Ordo Text, etwa `.kt`, `.csv` und `.log.3`. Deine Wahl unter „Mit anderen Apps öffnen“ hat Vorrang. Bei lokalen `.ts`-Dateien unterscheidet Ordo weiterhin Videos von TypeScript.

Bei einem Tipp auf eine Webseite (`.html`, `.htm`, `.xhtml`) in der Dateiliste öffnet Android den Browser oder fragt nach einer App. Wenn keine andere App die Datei öffnen kann, zeigt Ordo Text den Quelltext. Den siehst du auch, wenn du über „Öffnen mit“ Ordo Text wählst oder die Datei direkt in Ordo Text öffnest.

Unter „Code“ findest du auch E-Mails (`.eml`), Untertitel, Konfigurationsdateien, Kalender (`.ics`, `.ical`) und Kontakte (`.vcf`). Bei Kalendern und Kontakten überlässt die Dateiliste Android die App-Auswahl. Über „Öffnen mit“ kannst du Ordo Text wählen.

Ordo übernimmt beim Update ausdrücklich eingeschaltete Zeilennummern und Zeilenumbrüche, wenn sie sich vom früheren Standard unterscheiden lassen. Auch beim Umbenennen auf SD-Karten bleiben Ansicht und Zeile erhalten. Im Tresor erkennt Ordo Textdateien wie in der Dateiliste am Namen und am Dateityp. Für andere Apps fragt Ordo vor der App-Auswahl nach. Bei einem offenen Ersetzungsauftrag nimmt Ordo eindeutig zugeordnete Sicherungen als eigene Dateien in den Tresor mit. Bei unklarer Zuordnung stoppt der Vorgang.

Im klassischen Design steht „Speichern“ unter der Diskette, bei großer Schrift allein. Beides ist auf die Mitte der anderen Knöpfe ausgerichtet. Beide Designs zeigen bei bearbeitbaren Dateien unter dem Namen „Gespeichert“ oder „Nicht gespeichert“. Ist neben „Speichern“ wenig Platz, kann der Hinweis im neuen Design auf zwei Zeilen stehen. Der Umschalter „Text | Formatiert“ hat zwei gleich breite Hälften. Auf dem Handy steht er unter dem Titel, auf dem Tablet daneben. Beim Lesen bleibt er sichtbar. Bei reduzierter oder ausgeschalteter Bewegung wechselt die Markierung sofort.

**Startseite, von oben nach unten:**

„Alle“, „Notizen“, „Code“ und „Ordner“ bleiben beim Scrollen in einer Reihe unter dem Titel. „Code“ enthält auch Daten und Protokolle.

„Weiterschreiben“ zeigt den jüngsten Entwurf oder zuletzt bearbeiteten Text mit Dateiname, Zeile und Datum. Ein Tipp führt zur gemerkten Zeile. Nicht gespeicherte Änderungen sind gekennzeichnet. Die übrigen Entwürfe und zuletzt bearbeiteten Texte stehen darunter. „Alle anzeigen“ erweitert den jeweiligen Abschnitt.

Über „Mehr“ wechselst du zwischen Raster und Liste, wählst Dateien aus und sortierst sie. Halte eine Datei gedrückt, um sie anzuheften oder zu teilen. Die Stecknadel kennzeichnet angeheftete Dateien. Unter „Aussehen“ wählst du Farbe, Symbol und Papier. Neben den Musterblättern steht der Name der gewählten Papierfarbe. Beim ersten Start kannst du Ordo Text zum Startbildschirm hinzufügen.
„Alle Texte“ zählt die Dateien und lässt sich nach Name, Änderungsdatum, Typ oder Größe auf- und absteigend sortieren.

Die Karten zeigen Überschriften, Fettdruck und Aufgaben oder farbigen Code. Für sichtbare Karten liest Ordo im Hintergrund bis zu 4 KiB. Für versteckte Dateien, Papierkorb und Tresor gibt es keine Vorschau. Bei „Weiterschreiben“ und „Nicht gespeichert“ kommt die Vorschau aus dem Entwurf, auch wenn die ursprüngliche Datei fehlt oder unlesbar ist. Ohne lesbare Vorschau steht dort ein Symbol. Beim Wechsel in den Tresor verschwinden Vorschau, Pin und Verlaufseintrag.

„Neu“ bietet Notiz, Liste und Code. Die Liste beginnt mit einer leeren Markdown-Aufgabe. Beim Herunterscrollen verschwindet „Neu“, beim Hochscrollen erscheint der Knopf wieder. Mit TalkBack bleibt er sichtbar. Unter der letzten Karte ist dafür Platz.

Im Editor findest du unter „Mehr“ die Ansichten und Schalter zum Schreiben. Unter „Aussehen“ zeigt eine Musterseite sofort, wie Schriftgröße, Zeilenhöhe und Papier zusammenwirken. In der Gruppe „Datei“ öffnet „Bearbeiten“ unter anderem Zeichensatz und Neuladen. Unter „Öffnen“ führt „Text-Start“ zu Ordo Text und „Ordo öffnen“ zu Ordo. Im neuen Design stehen Zeilensprung und Suche unten. Beim Schreiben erscheint dort die Formatleiste. Sobald du etwas änderst, erscheint „Speichern“ neben dem Namen.

Ordo Text übernimmt Design und Farbe von Ordo. In den Einstellungen von Ordo Text lässt sich eine eigene Farbe wählen und mit „Wie Ordo“ zurücksetzen.
Die Farbe gilt auch für die Schreibmarke, die Auswahl und den Umschalter „Text | Formatiert“.

- **Nicht gespeichert:** Texte, deren Editor ohne Speichern verlassen wurde, auch wenn ihre Karte weggewischt wurde. Ein Tipp holt sie samt Zeile zurück, langes
  Drücken bietet „Verwerfen“. Haben mehrere Fenster in dieselbe Datei geschrieben, steht jeder Text für sich da; keins ersetzt oder löscht den eines anderen.
  Hat sich die Datei seitdem geändert oder ist nicht sicher, zu welcher Datei ein Text gehört, fragt Ordo; beide bleiben. Gesichert wird auch während des Schreibens:
  drei Sekunden nach dem letzten Buchstaben, spätestens etwa alle 15 Sekunden.
- **Zuletzt bearbeitet:** bis zu acht Texte, in die etwas geschrieben wurde, mit der Zeile, in der man war. Abschaltbar in den Einstellungen von Ordo Text;
  Abschalten löscht die Liste.
- **Alle Texte**, neueste zuerst, nach Notizen, Code oder Ordnern. Die Begleitdateien von Ordo selbst (`*.ordo-edit.json`,
  `*.ordolink`) stehen hier nicht, in der Dateiliste schon.

Die Suche schaut zuerst in die Namen, dann in den Inhalt (`ContentSearch`, dieselbe wie in der Dateiliste, Dateien bis 20 MB). Das Plus fragt über Ordos
Dateiliste nach Ordner und Namen; eine vorhandene Datei wird nur geöffnet, nie ersetzt.

**Der Editor, je nach Art der Datei** (`TextEditorKind`):

- **Notizen, Markdown, reiner Text:** ohne Zeilennummern, Zeilen brechen um, der Text beginnt auf der Linie des Titels.
- **Code, JSON, XML, YAML, CSV, Protokolle:** Schrift mit gleich breiten Zeichen, eine Zeile bleibt eine Zeile und wird waagerecht geschoben, die Nummern bleiben links stehen.
  Der Text beginnt außerhalb der Zurück-Geste. Feine senkrechte Linien zeigen die Einrückung, Enter rückt ein wie in der Sprache üblich. Ein Tabulator ist so breit, wie die Datei es
  anderen Editoren sagt (`vim: ts=8`, `tab-width: 2`), sonst 4 Zeichen.
- Nummern, Umbruch und Schriftgröße merkt sich Ordo für Notizen und für Code getrennt. Was vor dieser Trennung ausgeschaltet war, bleibt für beide aus. Die Größe ändern
  zwei Finger, „Größer“ und „Kleiner“ unter „Mehr“ oder das Menü.
- **„Text | Formatiert“** steht oben bei Dateien, die eine zweite Ansicht haben: Markdown gelesen, JSON und XML eingerückt und farbig, CSV und TSV als Tabelle. „Formatiert“ ändert
  die Datei nie; nur ein angetippter Haken in Markdown ist eine Änderung wie eine getippte. JSON und XML mit Fehlern erscheinen, wie sie sind. Von einer Tabelle stehen dort die ersten 2.000
  Zeilen. Bei zu vielen Tabellenzellen oder zu großen Einrückungen zeigt Ordo den Quelltext. Ordo merkt sich je Datei, was zuletzt offen war. Eine neue Markdown-Datei mit mehr als 1.500 Zeichen öffnet „Formatiert“: So lange Texte tippt man meist an, um sie zu lesen. Kurze
  Notizen, Code und Daten öffnen als Text.
- **Unten** erscheint beim Schreiben eine feste Leiste mit höchstens fünf Plätzen, jeder mit Zeichen und Wort (auf großen Bildschirmen dazu Rückgängig und Wiederholen). Alles Übrige öffnet „Mehr“ als
  Feld darüber.
- **Rote Wellenlinie und roter Punkt neben der Zeilennummer:** Hier kann die Schreibweise nicht stimmen. Ein Tipp sagt, was fehlt. Geprüft werden JSON, XML und, nur auf Klammern ohne
  Gegenstück, Java, JavaScript, Python, Go und CSS, nach einer Sekunde Pause und bis 300.000 Zeichen. Ordo prüft die Schreibweise, nicht, ob ein Programm läuft. Bei den übrigen Sprachen sagt
  es nichts: Dort hielt die Prüfung einzelne richtige Dateien für falsch.

**Woher die Liste kommt:** aus dem Verzeichnis, das Android ohnehin führt (MediaStore), in einem Durchgang wie bei der Startseite (`HomeRepository.loadFiles`).
Ordo läuft dafür nicht noch einmal durch alle Ordner. Gelesen wird im Hintergrund.

**Keine Spuren:** „Zuletzt bearbeitet“ und die gemerkte Ansicht nennen keine Dateien im Tresor, keine versteckten, fremden und keine auf Servern oder in Archiven (`mayRemember`). Nicht
gespeicherter Text wird dagegen bei jeder Datei außerhalb des Tresors aufgehoben, ohne Frist, bis er gespeichert oder verworfen ist. Zieht eine
Datei in den Tresor, verschwindet ihr Eintrag; gibt es nicht gespeicherten Text, der zu ihr gehört oder gehören könnte, fragt Ordo vorher und führt zu dem Text. Umbenennen,
Verschieben, Papierkorb und Wiederherstellen in Ordo nehmen beides mit, auch offene Fenster. Endgültiges Löschen löscht den Eintrag; der nicht gespeicherte Text bleibt unter „Nicht gespeichert“. Was die Dateiliste nicht zeigt, zeigt auch Ordo Text nicht
(`TextLibrary.isShown`).

**Größe:** Bis 1 MB kannst du Texte bearbeiten und speichern. Ordo warnt, wenn du dich dieser Grenze näherst. Wächst ein Entwurf darüber hinaus, bleibt er vollständig unter „Nicht gespeichert“.
Größere Dateien bis 16 MB öffnet Ordo zum Lesen. Du kannst durch den Text scrollen, im sichtbaren Abschnitt Text markieren und kopieren und mit **Suchen** in der ganzen Datei vor- und zurückspringen. Für lokale, sichtbare Dateien merkt sich Ordo die Lesestelle, wenn der Verlauf eingeschaltet ist.

**Mehrere Texte:** Jeder Text aus Ordo Text bekommt eine eigene Karte in der App-Übersicht; derselbe Text kommt auf seine Karte zurück. „Zurück“ führt zur
Startseite von Ordo Text. Dorthin führt auch „Text-Start“ im Editor. „Ordo öffnen“ führt im Editor und auf der Startseite von Ordo Text zu Ordo.

**Tests:** `TextLibraryTest`, `UnsavedTextTest`, `TextHomeLookTest`, `TextEditorPageTest`, `BuiltInAppTest`; Gerät: `e2e/text-app.sh`, `e2e/launcher-icons.sh`.
