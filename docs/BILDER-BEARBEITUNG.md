# Bildbearbeitung: nicht-destruktiver Kern

Stand: 12.12.2026. Dieses Dokument beschreibt den implementierten Kern aus Phase 2 des Modulplans. Eine Oberfläche gibt es noch nicht.

## Rezept und Ablage

Ein Rezept ist kompaktes UTF-8-JSON mit festem Wurzelaufbau:

```json
{"version":1,"operations":[{"type":"exposure","ev":1.0}]}
```

`operations` wird in der gespeicherten Reihenfolge ausgeführt. Version 1 kennt `crop`, `rotate`, `flip`, `exposure`, `contrast`, `white_balance`, `levels`, `curves`, `hsl` und `vibrance_saturation`. Der Schreiber ordnet die Felder kanonisch (`type` zuerst, danach alphabetisch) und schreibt keine Leerzeichen. Dadurch ist Speichern, Laden und erneutes Speichern bytegleich. Ein unbekannter Operationstyp bleibt mit allen JSON-Werten erhalten, wird über `LoadedRecipe.unknownOperationTypes` gemeldet und beim Rendern übersprungen. Eine unbekannte Rezeptversion wird abgelehnt, weil ihre Wurzelbedeutung nicht sicher vorausgesetzt werden kann.

Für eine beschreibbare lokale Datei `bild.jpg` liegt das Rezept als `bild.jpg.ordo-edit.json` im selben Ordner. Das Original wird weder beim Speichern eines Rezepts noch beim Rendern verändert. Ist der Elternordner nicht beschreibbar, liegt das Rezept unter `<SHA-256-des-Dateiinhalts>.ordo-edit.json` in einem vom Aufrufer übergebenen app-privaten Ordner; die spätere Einbindung soll dafür `noBackupFilesDir/image-edit-recipes` verwenden. Der Inhalts-Hash macht den Schlüssel unabhängig von privaten Pfaden und Dateinamen. Schreiben ersetzt die Sidecar-Datei atomar, soweit das Dateisystem atomare Verschiebungen unterstützt.

## Pixel- und Operationsmodell

Der plattformunabhängige Kern verwendet zeilenweise, nicht vormultiplizierte RGBA-Werte in `FloatArray`. RGB liegt in linearem Licht, Alpha linear im Bereich 0 bis 1. Werte außerhalb 0 bis 1 bleiben während der Rechnung erhalten und werden erst bei der Bitmap-Ausgabe begrenzt. Bitmap-Ein- und Ausgabe wandeln mit der sRGB-Transferfunktion.

- Zuschnitt verwendet ein normiertes Rechteck und ganzzahlige Pixelgrenzen.
- Drehung unterstützt Vierteldrehungen sowie einen freien Winkel. Vierteldrehungen sind exakte Umordnungen; freie Drehungen und Größenänderungen verwenden bilineare Abtastung. `crop_to_fit` wählt das größte achsenparallele Rechteck ohne transparente Ecken, andernfalls wird die gesamte gedrehte Fläche ausgegeben.
- Spiegelung kann horizontal und vertikal erfolgen.
- Belichtung wird in EV gerechnet (`+1 EV` verdoppelt lineare RGB-Werte). Kontrast arbeitet um lineares Mittelgrau 0,18. Weißabgleich hat getrennte Temperatur- und Tint-Multiplikatoren.
- Tonwerte haben Schwarzpunkt, Weißpunkt und Gamma getrennt für Rot, Grün und Blau.
- Kurven bestehen aus monoton steigenden Kontrollpunkten für Master, Rot, Grün und Blau. Die Interpolation ist eine monotone kubische Hermite-Interpolation; Master wird vor dem Kanal angewandt.
- HSL hat acht Bereiche mit Mittelpunkten bei 0°, 45°, …, 315° und linear überlappender Gewichtung. HSL sowie Dynamik/Sättigung wandeln für die Wahrnehmungsoperation lokal von linear RGB nach sRGB und danach zurück. Alle anderen Farboperationen rechnen linear.

Jede Operation ist eine reine Funktion von `PixelBuffer` nach `PixelBuffer`; Alpha bleibt bei Farboperationen unverändert.

## Renderer und Export

`RecipeRenderer` ist ein deterministischer CPU-Renderer. Er wertet die geordnete Pipeline über Koordinatenabbildungen aus und liefert feste Zeilenkacheln an einen Sink. Die Android-Anbindung hält deshalb neben Eingabe- und Ausgabe-Bitmap nur eine Float-Kachel, nicht eine vollständige Float-Zwischenkopie pro Operation. Die Kachelhöhe beeinflusst das Ergebnis nicht. Für Vorschauen kann der Aufrufer eine genaue Zielgröße angeben; ohne Zielgröße entsteht die volle Rezeptgröße.

`BitmapRecipeRenderer` exportiert JPEG mit wählbarer Qualität oder PNG. Vor dem Rezept wird die EXIF-Orientierung als Spiegelung/Drehung eingerechnet; im Export steht Orientierung anschließend auf `NORMAL`. Die bereits vorhandene Abhängigkeit AndroidX ExifInterface 1.4.2 kopiert die üblichen Aufnahme-, Kamera-, Objektiv-, Belichtungs-, Urheber- und GPS-Felder. Bildabmessungen werden nicht aus dem Original übernommen. Vollständiges herstellerspezifisches MakerNote- oder XMP-Round-Tripping gehört noch nicht zu diesem Kern.

Es gibt keinen Zufall und keine parallele Reduktion. Reihenfolge, Float-Rechnung, bilineare Nachbarschaft und JSON-Feldfolge sind fest. Die JVM-Tests vergleichen Rendering mit unterschiedlichen Kachelhöhen sowie zwei Läufe byteweise.

## Noch offen für die Oberfläche

Die spätere UI muss den app-privaten Rezeptordner anbinden, unbekannte Operationen sichtbar melden und vor einem Export Ziel, Format und JPEG-Qualität abfragen. Geräte-Messungen für Laufzeit und Peak-Speicher sowie Format-/EXIF-Gerätetests sind vor einer Freigabe weiterhin erforderlich; für diesen reinen Kern wurden keine Gerätewerte behauptet.
