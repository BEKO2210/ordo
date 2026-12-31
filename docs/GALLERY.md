<sub>Deutsch · [English](en/GALLERY.md) · [简体中文](zh-CN/GALLERY.md) · [繁體中文](zh-TW/GALLERY.md)</sub>

# Bilder-Galerie

**Mehr** öffnet die Gruppen **Bibliothek**, **Aussehen** und **Ordo Bilder**. Die Bildkarten bestimmen, ob die Galerie mit der Zeitleiste, den Alben oder wie zuletzt startet und wie groß die Bilder in der Zeitleiste sind. Die zeitliche Reihenfolge bleibt gleich. Unter **Aussehen** wählst du Farbe und Symbol. Die Farbe folgt zunächst Ordo. Eine eigene Farbe gilt für die Galerie und die Bedienelemente des Betrachters. Die Bilder und der Editor bleiben unverändert. Am Ende stehen **Einstellungen** und **Ordo öffnen**.

Im Betrachter bündelt **Mehr** unter **Werkzeuge** die verfügbaren Aktionen zum Bearbeiten sowie zum Kopieren und Einfügen von Einstellungen. **Datei** enthält Details, Teilen und Löschen. Unter **Öffnen** erreichst du den Ordner, wenn Ordo die Datei zuordnen kann. Bei Bildern im Tresor bietet das Blatt nur **Details**.

Die Kachel **Bilder** auf der Startseite öffnet eine eigene Galerie mit den Bereichen **Zeitleiste** und **Alben**. Sie liest Bilder aus der gemeinsamen
MediaStore-Ansicht für alle eingebundenen Speicher, zeigt die neuesten zuerst und lädt die Vorschaubilder über
Ordos vorhandene Coil-Konfiguration. Gespeicherte Bildbearbeitungsrezepte werden auf die Vorschaubilder angewandt;
bearbeitete Bilder tragen in der Zeitleiste das zugängliche Symbol **Bearbeitet**. Ohne lokale Datei-Auflösung
(etwa bei einem Content-URI ohne MediaStore-Dateipfad) bleibt das Vorschaubild unverändert. Während ein Vorschaubild
lädt, bleibt die Kachel eine ruhige Oberfläche; schlägt das Laden fehl (fehlende, unlesbare oder beschädigte Datei),
zeigt dieselbe abgerundete Kachel ein zentriertes `broken_image`-Symbol in `onSurfaceVariant`, mit TalkBack-Hinweis
**Vorschau nicht verfügbar**, ohne Dateinamen-Text in der Kachel.

Verschiebst du ein Bild in den Tresor, schließt Ordo alle Bildansichten, die es enthalten, auch wenn du dabei das Gerät drehst. Das gilt auch, wenn du das Bild in den Details oder in der Dateiliste umbenannt und ihm anschließend wieder seinen ursprünglichen Namen gegeben hast.

Öffnest du direkt nach dem Umbenennen ein anderes Bild unter dem alten Namen, bleibt dessen neues Fenster beim Verschieben des Originals offen. Benennst du das zweite Bild um und verschiebst es in den Tresor, schließt sich sein Fenster. Kann ein älteres Fenster noch das Original anzeigen oder das zweite Bild unter dem alten Namen nachladen, schließt Ordo es in beiden Fällen.

## Zeitachse

- Maßgeblich ist `DATE_TAKEN`. Fehlt der Wert oder ist er `0`, verwendet die Galerie
  `DATE_MODIFIED * 1000`.
- Die Tagesgrenzen richten sich nach der aktuellen Zeitzone des Geräts.
- Heute und gestern haben kurze Überschriften. Die folgenden 30 Tage werden nach Tag mit Wochentag und Datum
  gegliedert; ältere Bilder stehen unter Monatsüberschriften.
- Die Reihenfolge ist absteigend nach dem ermittelten Zeitpunkt. Bei gleichem Zeitpunkt bleibt die Reihenfolge
  aus MediaStore stabil.

Die Spaltenzahl folgt der verfügbaren Breite. Der vorhandene Schnellscrollbalken zeigt beim Ziehen den Monat des
sichtbaren Abschnitts. Ein Bild öffnet den eingebauten Bildbetrachter; dessen Wischliste hat dieselbe Reihenfolge.
Wie in der normalen Dateiliste wird die an den Betrachter übergebene Liste auf ein Fenster von 200 Bildern um das
gewählte Bild begrenzt, damit Androids Größenlimit für Activity-Daten nicht überschritten wird.

## Alben

Jeder von MediaStore gemeldete Bildordner ist ein Album. Die Identität besteht aus `BUCKET_ID`, Speicher und – ab
Android 10 – `RELATIVE_PATH`; gleich benannte Ordner an verschiedenen Pfaden bleiben dadurch getrennt. Eine Karte
zeigt das neueste Bild, den Ordnernamen und die Bildzahl. Camera/DCIM steht zuerst, danach Screenshots, anschließend
folgen die übrigen Alben nach dem Zeitpunkt ihres neuesten Bildes. Ein Album verwendet dieselbe datierte Ansicht
wie die Zeitleiste. Der Betrachter wischt nur durch die Bilder dieses Albums.

Die Startseite zeigt zusätzlich eine Kachel **Screenshots**, wenn `DCIM/Screenshots` oder `Pictures/Screenshots`
vorhanden ist. Sie öffnet den ersten vorhandenen Ordner; `DCIM/Screenshots` hat Vorrang.

## Im neuen Design

Mit **Einstellungen > Aussehen > Design > Neu** reichen die Bilder der Zeitleiste von Rand zu Rand: Das erste Bild eines Tages
steht groß (2 × 2 Felder), die übrigen füllen die Spalten daneben und darunter, jede Reihe ist voll. Zwei Bilder stehen als
gleiches Paar, eines allein bekommt die Zeile für sich. Die Überschrift nennt Tag, Datum und Bildzahl und bleibt oben stehen,
bis der nächste Tag sie wegschiebt. **Zeitleiste | Alben** schwebt unter den Bildern, auf breiten Bildschirmen steht es in der
Kopfzeile. Alben sind Karten mit Name und Bildzahl auf dem Bild; groß ist nur das erste, Kamera oder sonst das neueste.

**Mehr** › **Auswählen** startet die Auswahl ohne langen Druck. Danach steht in der Kopfzeile **Alles auswählen**, und das **X** links
beendet sie. Unten liegen **Teilen**, **Im Ordner zeigen** (bei einem Bild), **Einstellungen einfügen** (mit kopiertem Rezept)
und am Ende **Löschen**.

Über „Heute“ steht **Erinnerungen**, wenn es Bilder von diesem Tag aus früheren Jahren gibt: eine Karte je Jahr, ein Tipp
öffnet ihre Bilder im Bildbetrachter. Es zählt nur `DATE_TAKEN`; Bildschirmfotos bleiben außen vor.

Der Bildbetrachter zeigt das Bild auf Schwarz, darüber Aufnahmetag und Uhrzeit statt des Dateinamens (der steht unter
**Details**), darunter **Bearbeiten**, **Teilen**, **Details** und **Löschen** und einen Filmstreifen der Nachbarbilder. Den
Filmstreifen gibt es nur für Dateien auf dem Gerät und nicht im Querformat des Telefons; ein Tipp blendet alles aus. Das
klassische Design zeigt weiterhin das gleichmäßige Raster und den Dateinamen.

## Suche

Die Suche im Werkzeugbalken filtert ohne Beachtung von Großschreibung und Akzenten nach einem Teil des Dateinamens.
Erkannte Datumsangaben werden stattdessen als lokaler Zeitraum in der aktuellen Gerätezeitzone ausgewertet:

- Tag: `10.12.2026`, `10. Dezember`, `heute`, `gestern` sowie die englischen Wörter
- Monat: `Dezember 2026` oder `12/2026`
- Jahr: `2025`
- Bereich: `1.12.–10.12.2026`

Deutsche und englische Monatsnamen werden erkannt; numerische Formen funktionieren unabhängig von der Sprache.
Ungültige Datumsangaben bleiben eine normale Namenssuche. Treffer erscheinen in derselben datierten Ansicht und
bilden zugleich die Wischliste des Betrachters.

## Mehrfachauswahl

Langer Druck auf ein Bild startet die Auswahl. Die gemeinsame Aktionsleiste der Dateiliste zeigt in der Galerie
**Teilen**, **Löschen**, **Einstellungen einfügen** (nur mit kopiertem Rezept) und **Abbrechen**, in dieser Reihenfolge.
Die beschrifteten Schaltflächen verwenden den vorhandenen Stil mit mindestens 64 dp Höhe und vollständigen
TalkBack-Beschriftungen. Einstellungen einfügen darf zweizeilig sein. Ausgewählt ist nur, was das Raster zeigt: Eine
Suche behält nur die Treffer ausgewählt, der Wechsel zu den Alben beendet die Auswahl. Drehen behält sie.

Teilen verwendet den Teilen-Helfer der Dateiliste: ein Bild mit `ACTION_SEND`, mehrere mit `ACTION_SEND_MULTIPLE`,
jeweils mit allen ausgewählten Originalen, `ClipData`, ausdrücklicher Lesefreigabe und Android-Auswahldialog.
Lokale Dateien erhalten Ordo-Provider-URIs; Bilder ohne Dateipfad werden über ihre MediaStore-URI geteilt.

Löschen fragt wie die Dateiliste nach und läuft über `FileJobService.delete`. Bei eingeschaltetem Papierkorb gehen
geeignete lokale Dateien in Ordos Papierkorb. `TrashUndo` bietet **Rückgängig**; eine sichtbare Auswahlleiste wird
beim Anzeigen der Snackbar als Anker verwendet. Nach der Bestätigung ist die Auswahl leer. Laufende Löschungen
werden sofort aus Raster, Datumsgruppen und Alben ausgeblendet. Nach Abschluss wird neu gelesen, sodass
übersprungene oder fehlgeschlagene Löschungen wieder erscheinen. Wiederherstellungen lösen ebenfalls eine
Aktualisierung aus; veraltete Leseergebnisse vor dem Auftragsende werden verworfen.

Ohne lokalen Dateipfad verwendet Löschen denselben Content-Pfad wie der Bildbetrachter. Solche Bilder können
nicht in Ordos Papierkorb verschoben werden: Die Bestätigung nennt ausdrücklich die Anzahl der endgültig zu
löschenden Bilder und dass dies nicht rückgängig gemacht werden kann. Bei gemischter Auswahl nennt sie die
Papierkorb- und die endgültige Teilmenge getrennt; die lokalen Bilder bleiben wiederherstellbar. Fehlende
Löschrechte werden über die vorhandenen FileJob-Fehlerdialoge gemeldet. Auch bei ausgeschaltetem Papierkorb
wird endgültiges Löschen ausdrücklich bestätigt. Die Einstellung für die zusätzliche Aktion **Endgültig löschen**
wird für vollständig papierkorbfähige Auswahlen übernommen.

Der manuelle Regressionstest steht in [e2e/gallery-selection-review.md](../e2e/gallery-selection-review.md).

## Formate

Die Galerie und die Dateiliste verwenden denselben Coil-Loader. Für HEIC/HEIF, AVIF und JPEG XL prüft er den
Dateiinhalt statt nur Endung oder MIME-Typ. Androids Plattformdecoder bleibt der erste Weg; nur wenn eine kleine
Probe nicht dekodiert werden kann, greift der native Fallback. Der Bildbetrachter schickt diese Formate nicht an
den Kacheldecoder, der sie nicht unterstützt, und begrenzt die Fallback-Dekodierung auf 4096 Pixel je Kante.

Beim Laden dieser Formate prüft der Ersatzdecoder zwischen Lesevorgängen und vor der nativen Dekodierung, ob die Anfrage abgebrochen wurde. Ein bereits laufender nativer Aufruf kann noch zu Ende laufen.

## Aktualisierung und Zugriff

Solange die Galerie sichtbar ist, beobachtet sie MediaStore Images. Viele Meldungen beim Kopieren oder Löschen
werden mit derselben gedrosselten Aktualisierung wie auf der Startseite zusammengefasst. Ohne Speicherzugriff
erscheint statt der Galerie die bekannte Freigabe-Aktion. **Mehr** › **Als Liste anzeigen** öffnet weiterhin
die bisherige Bilder-Dateiliste.

Die Oberfläche verwendet die gemeinsamen Theme-Attribute und Insets-Helfer. Damit folgt sie hellem, dunklem und
schwarzem Modus sowie sowohl der Material-Components- als auch der Material-3-Theme-Familie.

## Einstellungen

Das Menü der Galerie öffnet unter **Einstellungen** die Seite von Ordo Bilder (`settings_pictures.xml`), wie bei Ordo Musik und
Ordo Video. Die Suche in Ordos Einstellungen findet jede ihrer Zeilen.

- **Starten mit** Zeitleiste (Vorgabe), Alben oder **Wie zuletzt** gilt für jeden Weg in die Galerie: Startbildschirm-Symbol,
  Seitenmenü und die Kachel **Bilder**. Im neuen Design führt „Zurück“ erst zu diesem Bereich und dann hinaus; bei „Wie zuletzt“
  verlässt es die Galerie sofort, sonst wäre der zuletzt gezeigte Bereich nie die Alben. Wer ein bestimmtes Bild öffnet, bekommt es.
- **Größe der Bilder:** „Normal“ ist die Spaltenzahl, die die Breite vorgibt; „Klein“ hat ein Drittel Spalten mehr, „Groß“ ein
  Drittel weniger (Telefon: 4, 3 oder 2). Geändert wird nur die Anordnung, die Stelle in der Zeitleiste bleibt.
- **Ausgeblendete Alben:** „Alben ausblenden“ zeigt jedes Album mit Titelbild und Bildzahl; angehakte fehlen in Zeitleiste,
  Erinnerungen und Albenliste. Fehlt der Zugriff, zeigt der Dialog denselben Hinweis und dieselbe Freigabe-Aktion wie die
  Galerie und lädt nach der Freigabe ohne erneutes Öffnen. Gespeicherte ausgeblendete Alben bleiben auch ohne Zugriff gelistet.
  Die Seite nennt ihre Zahl und listet sie auf, ein Tipp zeigt eines wieder, auch wenn sein Ordner
  gerade leer oder die Speicherkarte nicht eingelegt ist. Die Suche der Galerie findet ihre Bilder weiterhin. Gemerkt wird
  nur in Ordo Bilder (`GALLERY_HIDDEN_ALBUMS`, `gallery/GallerySettings.kt`): Dateimanager, Suche, Speicheranalyse und Sicherung
  lesen es nicht, an den Dateien ändert sich nichts. Das ist kein Schutz vor fremden Blicken, dafür gibt es den Tresor.
- **Exportierte Kopien:** Format, Größe und „Standort und Kameradaten entfernen“ sind dieselben Einstellungen wie im
  Exportdialog (`IMAGE_EXPORT_*`): Was hier steht, ist dort vorausgewählt, und was du dort wählst, steht danach hier.
