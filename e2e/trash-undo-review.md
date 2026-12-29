# Papierkorb-Undo (#452)

Status: nicht ausgeführt. Manueller Regressionstest für das A15; keine automatische Geräteausführung durch diese
Änderung. Nur eigens angelegte Testdateien verwenden. Ergebnisse und Auffälligkeiten beim Gerätetest festhalten.

1. In einem eigenen Testordner drei Dateien und einen Unterordner mit einer Datei anlegen. Eine weitere Datei
   vorab in den Papierkorb legen, damit dort ein unabhängiger älterer Eintrag liegt.
2. Die drei Dateien und den Unterordner in der Dateiliste auswählen und „In den Papierkorb“ bestätigen.
   Die Snackbar muss vier Elemente melden. „Rückgängig“ antippen: Alle vier Elemente samt Unterordnerinhalt stehen
   wieder am ursprünglichen Ort und erscheinen ohne manuelles Aktualisieren. Der ältere Eintrag bleibt im Papierkorb.
3. Ein Element erneut in den Papierkorb legen. Während die Snackbar sichtbar ist, das Gerät drehen und anschließend
   „Rückgängig“ antippen. Es wird genau einmal wiederhergestellt. Den Ablauf mit zwei schnell folgenden Löschaktionen
   wiederholen: Die sichtbare Snackbar nimmt nur die zugehörige Aktion zurück.
4. Vor „Rückgängig“ am Originalpfad eine andere Datei gleichen Namens bereitstellen. Deren Inhalt bleibt erhalten;
   das gelöschte Original wird unter einem freien nummerierten Namen wiederhergestellt, in der Liste angezeigt und
   die Namensänderung gemeldet.
5. Zwei Testbilder im Bildbetrachter öffnen, eines löschen und Undo antippen. Das wiederhergestellte Bild ist wieder
   in der offenen Bilderliste. Danach nur ein Testbild öffnen und löschen: Der leere Betrachter bleibt für Undo
   offen, Dateiaktionen sind ausgeblendet. Drehen und Undo antippen: Das Bild wird wieder angezeigt.
6. Beim letzten Bild die Snackbar ablaufen lassen: Der Betrachter schließt und das Bild bleibt im Papierkorb.
   Auch einen Namenskonflikt beim letzten Bild prüfen; Undo muss das unter Ersatznamen wiederhergestellte Bild zeigen.
7. Mit der ausdrücklich gewählten Aktion „Endgültig löschen“ sowie mit ausgeschaltetem Papierkorb löschen:
   Es erscheint keine neue Undo-Snackbar. Bei fehlgeschlagenem Verschieben in den Papierkorb „Überspringen“ bzw.
   „Endgültig löschen“ wählen: Diese Elemente dürfen nicht als wiederherstellbar gezählt werden.
8. Deutsch und Englisch sowie vereinfachtes und traditionelles Chinesisch prüfen. Mit großer Schrift, TalkBack,
   Gestennavigation und Drei-Tasten-Navigation müssen Snackbar und Aktion lesbar und erreichbar sein. Nach
   Hintergrund/Vordergrund-Wechsel darf die Aktion keinen verschwundenen Bildschirm ansprechen.

9. In der Speicheranalyse zwei identische Testdateien namens `OrdoFall.apk` in `Download` und
   `Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Documents` verwenden. Nur mit freien Testnamen
   arbeiten. Die Kopie in WhatsApp von Hand auswählen. Die Frage „Kopie endgültig löschen?“ zeigt
   „Bleibt“ mit Download vor „Weg“ mit WhatsApp › Dokumente. TalkBack liest jede Zeile zusammenhängend.
   Bestätigen und gleich „Rückgängig“ wählen. Beide Dateien müssen danach am ursprünglichen Ort
   denselben Inhalt wie vor der Löschung haben. Es darf keine Teildatei übrig bleiben.
   Dies prüft den auf dem Galaxy A15 mit Android 16 beobachteten Abbruch bei nachträglich geänderter ctime.
10. Mit vier oder mehr Testgruppen und gemischter Auswahl kontrollieren, dass die Frage alle endgültig
    zu löschenden Dateien nennt. Bis ans Ende scrollen, dann abbrechen. Alle Dateien bleiben erhalten.

Anschließend die eigenen Testdateien einschließlich der zugehörigen Papierkorb-Einträge entfernen und geänderte
Einstellungen zurücksetzen. Ausschneiden/Einfügen ist hier nicht implementiert und bietet keine neue Undo-Snackbar.
