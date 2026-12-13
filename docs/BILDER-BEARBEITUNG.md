# Bildbearbeitung

Stand: 12.12.2026. Dieses Dokument beschreibt den nicht-destruktiven Kern und seine Oberfläche.

## Oberfläche

„Bearbeiten“ im Bildbetrachter öffnet lokale Bilder im `ImageEditorActivity`. Archiv- und Netzwerkdateien bieten den Eintrag noch nicht an. Status- und Navigationsleiste verdecken weder Titel noch Bedienelemente. Auf dem Telefon liegen Bild, Werkzeugleiste und Bedienfeld untereinander; ab 600 dp Breite im Querformat steht das Bedienfeld rechts. Das Bild bleibt dabei die größte Fläche. Die sieben Werkzeuge sind Zuschneiden und Drehen, Licht, Farbe, Bereich, Kurven, HSL und Looks; die aktive Auswahl ist farblich markiert.

Zahlenwerte werden nicht mit einem Slider geändert. Unter einer festen Mittelmarke bewegt sich eine Skala erst nach 250 ms Gedrückthalten und bestätigt den Start sowie jeden Schritt haptisch. Die Mittelmarke ist akzentuiert, jede fünfte Teilung hervorgehoben. Minus und Plus ändern einen Schritt und wiederholen bei langem Drücken; ein Doppeltipp auf die Skala setzt den Wert auf neutral. Die Skala stellt TalkBack Bereich, Wert sowie Erhöhen/Verringern-Aktionen bereit. Bedienelemente haben mindestens 48 dp Berührungsfläche.

„Bereich“ verwaltet bis zu acht lokale Anpassungen mit linearem Verlauf, rundem Verlauf oder Pinselmaske. Belichtung, Kontrast, Temperatur, Tönung, Sättigung und Dynamik werden mit derselben Skala eingestellt. Verlaufsgriffe bewegen sich erst nach 250 ms Gedrückthalten. Ein Finger malt mit dem Pinsel; zwei Finger verschieben und vergrößern die Vorschau, ohne einen Strich zu erzeugen. Pinselgröße und Weichheit gelten für den nächsten Strich und werden ebenfalls mit der Skala gewählt. Aufeinanderfolgende Pinselpositionen mit weniger als 0,5 Prozent der kürzeren Bildseite Abstand werden nicht gespeichert. Sind insgesamt 20.000 Pinselpositionen erreicht, nimmt der Editor weder weitere Punkte noch neue Striche an und zeigt einen kurzen Hinweis. „Radierer“ erzeugt löschende Striche, „Maske zeigen“ schaltet die rote Bearbeitungsauflage um. Ein vollständiger Strich, eine Griffbewegung, ein Wertwechsel, Umkehren und Löschen sind jeweils rückgängig zu machen.

Zuschneiden legt Rahmen und Drittelraster auf die tatsächlich angezeigte Bildfläche; die Bereiche außerhalb des Zuschnitts werden abgedunkelt. Kurven erhalten ein quadratisches Diagramm mit dezentem Raster. HSL verwendet acht einzelne Farbfelder mit Auswahlring.

Looks zeigt eine horizontal rollbare Reihe 80 dp breiter Kacheln mit quadratischen, abgerundeten Vorschauen des aktuellen Bilds. Die Vorschauen entstehen außerhalb des Hauptthreads, werden je Look zwischengespeichert und nach Änderungen der übrigen Bearbeitung mit 150 ms Entprellung erneuert. „Ohne“ entfernt den Look; danach folgen Warm, Kühl, Verblasst, Kontrast+, Schwarzweiß und Film. Die Auswahl trägt einen Akzentring. Am Ende steht eine gleich große, umrandete Kachel mit Pluszeichen und „Importieren“; der System-Dateiauswahldialog nimmt Dateien mit der Endung `.cube` entgegen. Es ist immer höchstens ein Look ausgewählt; ein anderer ersetzt ihn. Seine Stärke von 0 bis 100 Prozent wird mit derselben Skala und denselben Minus-/Plus-Tasten wie andere Werte geändert.

Die Vorschau wird nach 30 ms Entprellung auf einem Hintergrund-Dispatcher höchstens in der Größe ihrer sichtbaren Fläche gerendert; ein neuer Stand bricht den alten ab. Ein leeres Rezept zeigt das bereits dekodierte Vorschaubild ohne Float-Renderdurchlauf. Gedrückthalten auf dem Bild zeigt das Original. Rückgängig und Wiederholen arbeiten pro bewusster Änderung, sodass viele Werte einer Skalenbewegung ein Schritt bleiben. „Alles zurücksetzen“ entfernt alle Änderungen.

„Speichern“ schreibt nur das Rezept. „Als Kopie exportieren“ rendert kachelweise und abbrechbar in voller Auflösung (HEIC, AVIF und JPEG XL höchstens 4096 Pixel je Kante) als `<name>-bearbeitet.jpg`, bei PNG als `<name>-bearbeitet.png`, neben das Original. Der Exportdialog nennt JPEG und die PNG-Ausnahme. Der Betrachter rendert ein gespeichertes Rezept in seiner angeforderten Größe, zeigt „Bearbeitet“ und zeigt beim Gedrückthalten das Original. Dateiliste und Galerie wenden das Rezept ebenfalls auf ihre Vorschaubilder an; Galerie-Kacheln mit einem gespeicherten Rezept tragen ein kompaktes „Bearbeitet“-Symbol.

„Einstellungen kopieren“ im Betrachter und im Editor legt das Rezept in einer app-internen Zwischenablage ab. Sie bleibt über einen Prozessneustart erhalten und verwendet nicht die Android-Zwischenablage. „Einstellungen einfügen“ übernimmt das Rezept für ein Bild oder eine Auswahl in Dateiliste und Galerie; in der Galerie startet langes Drücken die Mehrfachauswahl. Zuschnitt und Drehung werden nur auf Wunsch übernommen; bei einer Auswahl können zusätzlich bearbeitete Kopien exportiert werden. Der Datei-Auftrag zeigt Fortschritt und Abbruch in einer Benachrichtigung, verarbeitet Bilder einzeln, überspringt nicht unterstützte Dateien und meldet Fehler pro Bild.

## Rezept und Ablage

Ein Rezept ist kompaktes UTF-8-JSON mit festem Wurzelaufbau:

```json
{"version":1,"operations":[{"type":"exposure","ev":1.0}]}
```

`operations` wird in der gespeicherten Reihenfolge ausgeführt. Version 1 kennt `crop`, `rotate`, `flip`, `exposure`, `contrast`, `white_balance`, `levels`, `curves`, `hsl`, `vibrance_saturation`, `lut` und `local_adjustment`. `lut` speichert nur den SHA-256-Inhaltshash als `lut_id` und eine `strength` von 0 bis 1. Ein Rezept darf höchstens eine LUT-Operation und acht lokale Anpassungen enthalten. Der Schreiber ordnet die Felder kanonisch (`type` zuerst, danach alphabetisch) und schreibt keine Leerzeichen. Dadurch ist Speichern, Laden und erneutes Speichern bytegleich. Ein unbekannter Operationstyp bleibt mit allen JSON-Werten erhalten, wird über `LoadedRecipe.unknownOperationTypes` gemeldet und beim Rendern übersprungen. Eine unbekannte Rezeptversion wird abgelehnt, weil ihre Wurzelbedeutung nicht sicher vorausgesetzt werden kann.

`local_adjustment` enthält eine Maske und eine geordnete Liste aus höchstens vier unterschiedlichen Werten für Belichtung, Kontrast, Weißabgleich und Dynamik/Sättigung. Diese verschachtelten Werte zählen zur Grenze von 64 Operationen. Lineare Masken speichern Start (volle Wirkung) und Ende (keine Wirkung). Runde Masken speichern Mittelpunkt, X-/Y-Radius, Drehung, Weichheit und Umkehrung. Pinselmasken speichern höchstens 200 Striche mit jeweils höchstens 2000 Punkten, zusammen über alle Masken jedoch höchstens 20.000 Punkte, außerdem Durchmesser, Weichheit und ein Radierer-Kennzeichen. Sämtliche Koordinaten liegen normiert zwischen 0 und 1 und beziehen sich auf den Bildrahmen **nach** Zuschnitt und Drehung; die Oberfläche hält lokale Operationen deshalb hinter den Geometrieoperationen. Der Pinseldurchmesser bezieht sich auf die kürzere Rahmenseite. Alle Masken- und Anpassungszahlen werden beim Laden auf Endlichkeit und ihren erlaubten Bereich geprüft.

Importierte LUT-Dateien liegen in `noBackupFilesDir/image-edit-luts` unter ihrem SHA-256-Inhaltshash. Die sechs eingebauten 17³-LUTs werden beim ersten Gebrauch aus Code erzeugt und genauso abgelegt; es werden keine fremden LUT-Dateien mitgeliefert. Warm verstärkt Rot um Faktor 1,10 plus 0,02 und dämpft Blau mit 0,88, Kühl verwendet 0,90 für Rot und 1,12 plus 0,015 für Blau. Verblasst bildet jeden Kanal auf `0,09 + 0,82 × Wert` ab, Kontrast+ spreizt um 0,5 mit Faktor 1,28, Schwarzweiß verwendet die sRGB-Luminanzgewichte 0,2126/0,7152/0,0722. Film kombiniert eine auf 0,035 bis 0,975 begrenzte glatte S-Kurve mit Sättigung 0,82 und warmer Kanalgewichtung. Fehlt eine referenzierte LUT oder ist sie ungültig, wird dieser Schritt wie eine unbekannte Operation ausgelassen und der Oberfläche gemeldet.

Der reine Kotlin-Parser unterstützt 3D-`.cube`-Dateien mit `LUT_3D_SIZE` von 2 bis 65, optionalem `TITLE`, `DOMAIN_MIN`, `DOMAIN_MAX`, Kommentaren und Leerzeilen. Er lehnt 1D-LUTs, falsche Wertzahlen, nicht-endliche Zahlen und Dateien über 4 MiB ab. Die Abtastung ist trilinear. Da `.cube`-LUTs üblicherweise Anzeigewerte beschreiben, wandelt der Renderer lineares RGB vor der LUT nach sRGB, interpoliert und mischt dort entsprechend der Stärke und wandelt das Ergebnis zurück in lineares RGB.

Für eine beschreibbare lokale Datei `bild.jpg` liegt das Rezept als `bild.jpg.ordo-edit.json` im selben Ordner. Das Original wird weder beim Speichern eines Rezepts noch beim Rendern verändert. Ist der Elternordner nicht beschreibbar, liegt das Rezept unter `<SHA-256-des-Dateiinhalts>.ordo-edit.json` in einem vom Aufrufer übergebenen app-privaten Ordner; die spätere Einbindung soll dafür `noBackupFilesDir/image-edit-recipes` verwenden. Der Inhalts-Hash macht den Schlüssel unabhängig von privaten Pfaden und Dateinamen. Schreiben ersetzt die Sidecar-Datei atomar, soweit das Dateisystem atomare Verschiebungen unterstützt.

## Pixel- und Operationsmodell

Der plattformunabhängige Kern verwendet zeilenweise, nicht vormultiplizierte RGBA-Werte in `FloatArray`. RGB liegt in linearem Licht, Alpha linear im Bereich 0 bis 1. Werte außerhalb 0 bis 1 bleiben während der Rechnung erhalten und werden erst bei der Bitmap-Ausgabe begrenzt. Bitmap-Ein- und Ausgabe wandeln mit der sRGB-Transferfunktion.

- Zuschnitt verwendet ein normiertes Rechteck und ganzzahlige Pixelgrenzen.
- Drehung unterstützt Vierteldrehungen sowie einen freien Winkel. Vierteldrehungen sind exakte Umordnungen; freie Drehungen und Größenänderungen verwenden bilineare Abtastung. `crop_to_fit` wählt das größte achsenparallele Rechteck ohne transparente Ecken, andernfalls wird die gesamte gedrehte Fläche ausgegeben.
- Spiegelung kann horizontal und vertikal erfolgen.
- Belichtung wird in EV gerechnet (`+1 EV` verdoppelt lineare RGB-Werte). Kontrast arbeitet um lineares Mittelgrau 0,18. Weißabgleich hat getrennte Temperatur- und Tint-Multiplikatoren.
- Tonwerte haben Schwarzpunkt, Weißpunkt und Gamma getrennt für Rot, Grün und Blau.
- Kurven bestehen aus monoton steigenden Kontrollpunkten für Master, Rot, Grün und Blau. Die Interpolation ist eine monotone kubische Hermite-Interpolation; Master wird vor dem Kanal angewandt.
- HSL hat acht Bereiche mit Mittelpunkten bei 0°, 45°, …, 315° und linear überlappender Gewichtung. HSL, Dynamik/Sättigung und LUTs wandeln für die Wahrnehmungsoperation lokal von linear RGB nach sRGB und danach zurück. Alle anderen Farboperationen rechnen linear.

Jede Operation ist eine reine Funktion von `PixelBuffer` nach `PixelBuffer`; Alpha bleibt bei Farboperationen unverändert.

Lokale Anpassungen berechnen die vorhandenen Farboperationen zunächst für den Pixel und mischen das Ergebnis anschließend mit dem unveränderten Pixel nach dem Maskenwert 0 bis 1. Pinselstriche werden in ihrer Reihenfolge vereinigt beziehungsweise bei Radiererstrichen subtrahiert.

## Renderer und Export

`RecipeRenderer` ist ein deterministischer CPU-Renderer. Er wertet die geordnete Pipeline über Koordinatenabbildungen aus und liefert feste Zeilenkacheln an einen Sink. Die Android-Anbindung hält deshalb neben Eingabe- und Ausgabe-Bitmap nur eine Float-Kachel, nicht eine vollständige Float-Zwischenkopie pro Operation. Lineare und runde Verläufe bleiben analytisch. Jede Pinselmaske wird bei der Vorbereitung einmal mit derselben Abdeckungsfunktion und Strichreihenfolge wie das Rezept in ein Byte-Raster gezeichnet. Dessen längere Seite ist `min(Ausgabelänge, 2048)`, das Seitenverhältnis folgt der Ausgabe; damit belegt das gehaltene Raster höchstens 4 MiB pro Maske. Der Pixelpfad tastet es anschließend bilinear in konstanter Zeit ab. Die Abdeckung weicht auf kleinen Bildern durch Rundung auf 8 Bit höchstens um die im JVM-Test festgelegte Toleranz 0,002 ab; bei größeren Bildern kommt die bilineare Rasterabtastung hinzu. Die Kachelhöhe beeinflusst das Ergebnis nicht. Für Vorschauen kann der Aufrufer eine genaue Zielgröße angeben; ohne Zielgröße entsteht die volle Rezeptgröße.

`BitmapRecipeRenderer` liest Bitmap-Zeilen mit `getPixels` und schreibt fertige Kachelzeilen mit `setPixels`. Potenzen, Multiplikatoren und die 4096 Einträge je Tonwert- oder Kurven-LUT entstehen einmal pro Renderdurchlauf statt pro Pixel. Die LUT wird zwischen zwei Einträgen linear interpoliert; gegenüber der direkten Float-Auswertung ist die im JVM-Test dokumentierte Toleranz 0,000002.

Vorschau und Export dekodieren über den gemeinsamen Coil-Loader, sodass HEIC/HEIF, AVIF und JPEG XL dieselben Plattform- und Fallback-Decoder wie der Betrachter verwenden. Coil wendet die Orientierung beim Dekodieren einmal an; im Export steht Orientierung anschließend auf `NORMAL`. `BitmapRecipeRenderer` exportiert JPEG mit wählbarer Qualität oder PNG. Die bereits vorhandene Abhängigkeit AndroidX ExifInterface 1.4.2 kopiert, soweit das Quellformat lesbar ist, die üblichen Aufnahme-, Kamera-, Objektiv-, Belichtungs-, Urheber- und GPS-Felder. Bildabmessungen werden nicht aus dem Original übernommen. Vollständiges herstellerspezifisches MakerNote- oder XMP-Round-Tripping gehört noch nicht zu diesem Kern.

Es gibt keinen Zufall und keine parallele Reduktion. Reihenfolge, Float-Rechnung, bilineare Nachbarschaft und JSON-Feldfolge sind fest. Die JVM-Tests vergleichen Rendering mit unterschiedlichen Kachelhöhen sowie zwei Läufe byteweise.

## Noch offen für die Oberfläche

Die Oberfläche bindet den app-privaten Rezeptordner unter `noBackupFilesDir/image-edit-recipes` an und meldet unbekannte Operationen. Geräte-Messungen für Laufzeit und Peak-Speicher sowie Format-/EXIF-Gerätetests sind vor einer Freigabe weiterhin erforderlich; es werden hier keine Gerätewerte behauptet. SVG und animierte Bilder sind im Editor noch nicht als bearbeitbare Einzelbilder festgelegt.
