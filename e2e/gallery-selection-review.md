# Galerie: Teilen, Löschen und Rückgängig

Status: nicht ausgeführt. Regression für den S21-Befund: Die Mehrfachauswahl zeigte nur Einstellungen einfügen
und Abbrechen. Geräteprüfung ausschließlich durch Claude; dieser Auftrag führt keine Gerätezugriffe aus.
Nur eigens angelegte Testbilder verwenden. Ergebnis, Datum und Gerät nach der Prüfung hier festhalten.

1. Zwei Testbilder in einem eigenen Album öffnen. Ohne kopiertes Rezept ein Bild lange drücken, das zweite
   antippen. Reihenfolge: Teilen, Löschen, Abbrechen. Abbrechen und System-Zurück beenden die Auswahl.
   Mit kopiertem Rezept erscheint Einstellungen einfügen zwischen Löschen und Abbrechen. Bestehenden
   Rezept-Einfügeablauf weiter prüfen. Deutsch/Englisch, Hell/Dunkel, große Schrift und TalkBack prüfen:
   verständliche vollständige Aktionsnamen, erreichbare Schaltflächen, kein Verdecken der letzten Rasterzeile.
2. Ein Bild auswählen und Teilen antippen. Android-Auswahl erscheint; eine empfangende Anwendung kann das
   Bild lesen. Dasselbe mit beiden Bildern und gemischten Formaten wiederholen: Beide Originale kommen an.
   Abbrechen des Teilen-Dialogs lässt die Auswahl bestehen.
3. Papierkorb aktivieren. Beide Bilder auswählen, Löschen und In den Papierkorb bestätigen. Auswahl endet;
   Bilder verschwinden ohne Ziehen zum Aktualisieren. Albumzahl, Titelbild und Datumsgruppen stimmen ebenfalls.
   Rückgängig antippen: Beide Bilder erscheinen wieder. Auch Albumansicht und Suchergebnisse prüfen.
4. Ein Bild löschen und vor Abschluss eine andere Auswahl starten. Die Rückgängig-Snackbar muss oberhalb der
   Auswahlleiste liegen und bedienbar sein. Während sichtbarer Snackbar drehen, dann Rückgängig: genau einmal
   wiederhergestellt. Zwei aufeinanderfolgende Löschaktionen prüfen; Undo betrifft nur die angezeigte Aktion.
5. Eine Löschung abbrechen oder bei einem fehlgeschlagenen Verschieben Überspringen wählen. Die Datei wird
   wieder angezeigt und nicht im Undo-Zähler mitgezählt. Nach einem Namenskonflikt bei Rückgängig bleiben
   vorhandene Inhalte erhalten; die wiederhergestellte Kopie erscheint unter ihrem Ersatznamen.
6. Mit einer Testquelle, deren MediaStore-Zeile keinen lesbaren Dateipfad liefert, eine reine URI-Auswahl sowie
   eine gemischte lokale/URI-Auswahl prüfen. Keine URI wird still ausgelassen. Die Bestätigung nennt endgültiges
   Löschen und fehlendes Undo; bei gemischter Auswahl nennt sie beide Teilmengen. Abbrechen lässt alle Bilder
   unangetastet. Bestätigen legt geeignete lokale Bilder in Ordos Papierkorb und löscht URI-Bilder endgültig,
   sofern der Provider dies erlaubt. Bei fehlenden Rechten erscheint ein FileJob-Fehlerdialog, das Bild kehrt
   nach Überspringen/Abbruch ins Raster zurück. Undo stellt nur die Papierkorb-Teilmenge wieder her.
7. Mit ausgeschaltetem Papierkorb wird ausdrücklich endgültiges Löschen angeboten; es entsteht kein neues Undo.
   Bei aktivem Papierkorb die Einstellung zur zusätzlichen Aktion Endgültig löschen aus- und einschalten:
   Eine rein lokale Auswahl bietet diese Zusatzaktion nur entsprechend der Einstellung an.

Danach eigene Testbilder und Papierkorb-Einträge entfernen und Einstellungen zurücksetzen.
