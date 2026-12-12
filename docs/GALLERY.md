# Bilder-Galerie

Die Kachel **Bilder** auf der Startseite öffnet eine eigene Zeitleiste. Sie liest Bilder aus der gemeinsamen
MediaStore-Ansicht für alle eingebundenen Speicher, zeigt die neuesten zuerst und lädt die Vorschaubilder über
Ordos vorhandene Coil-Konfiguration.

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

## Aktualisierung und Zugriff

Solange die Galerie sichtbar ist, beobachtet sie MediaStore Images. Viele Meldungen beim Kopieren oder Löschen
werden mit derselben gedrosselten Aktualisierung wie auf der Startseite zusammengefasst. Ohne Speicherzugriff
erscheint statt der Galerie die bekannte Freigabe-Aktion. Das Überlaufmenü **Als Liste anzeigen** öffnet weiterhin
die bisherige Bilder-Dateiliste.

Die Oberfläche verwendet die gemeinsamen Theme-Attribute und Insets-Helfer. Damit folgt sie hellem, dunklem und
schwarzem Modus sowie sowohl der Material-Components- als auch der Material-3-Theme-Familie.
