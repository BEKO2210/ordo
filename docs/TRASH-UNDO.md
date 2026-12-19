# Papierkorb-Undo

Nach bestätigtem Löschen in der Dateiliste oder im Bildbetrachter zeigt eine Material-Snackbar die Anzahl der
tatsächlich in den Papierkorb verschobenen Elemente und die Aktion „Rückgängig“. Texte sind auf Englisch,
Deutsch sowie in vereinfachtem und traditionellem Chinesisch hinterlegt. Die Snackbar verwendet `LENGTH_LONG`;
Material berücksichtigt dabei die Bedienungshilfen-Einstellungen des Systems.

`Trash.moveToTrashEntry()` liefert den beim Verschieben angelegten Eintrag einschließlich des ursprünglichen,
gegebenenfalls aufgelösten Alias-Pfades. `DeleteFileJob` sammelt diese Einträge im vorhandenen
`CommandRunner.Journal`; die Abschlussmeldung enthält auch Teilerfolge vor einem Abbruch. Fehlgeschlagene,
übersprungene und endgültig gelöschte Dateien erhalten keinen Undo-Eintrag. Der Bildbetrachter verwendet denselben
Journaltyp. Es gibt keinen zusätzlichen persistenten Undo-Speicher.

Die Snackbar übergibt genau diese Einträge an `RestoreTrashJob`. Ein inzwischen belegter Originalpfad wird nicht
überschrieben: Die bestehende Wiederherstellung wählt einen freien nummerierten Namen und meldet die Umbenennung.
Der Restore-Job liefert seine tatsächlich wiederhergestellten Pfade zurück. Die Dateiliste beobachtet Änderungen
bereits über `PathObserver` und lädt nach Snackbar-Undo zusätzlich neu. Der Bildbetrachter fügt die erfolgreich
wiederhergestellten Pfade wieder seiner offenen Liste hinzu, auch wenn ein Ersatzname nötig war.

Das Snackbar-Journal liegt im ViewModel und bleibt bei Rotation erhalten. Beim letzten Bild bleibt der leere
Betrachter mit ausgeblendeten Dateiaktionen offen, bis die Snackbar verschwindet oder die Wiederherstellung endet.
Ohne Undo schließt er anschließend. Nach Prozessende ist die Snackbar nicht wiederherstellbar; die Einträge bleiben
über den normalen Papierkorb zugänglich.

## Noch offen: Verschieben

`MoveFileJob` meldet bislang keine vollständigen Quelle-Ziel-Paare. Für Undo nach Ausschneiden/Einfügen muss er die
tatsächlich erfolgreichen atomaren und rekursiven Verschiebungen erfassen, einschließlich umbenannter Ziele,
zusammengeführter Ordner, übersprungener Dateien und Teilerfolge bei Abbruch. Die Rücknahme muss vorhandene
Zielinhalte sowie inzwischen geänderte Dateien schützen und die jeweiligen Dateisystem-Provider verwenden.
Das vorhandene Journal kann dafür weiterverwendet werden; aus der ursprünglichen Auswahl allein lässt sich eine
korrekte Rücknahme nicht ableiten. Diese Änderung ergänzt daher ausschließlich Papierkorb-Undo.

## Prüfung

Fokussierte Robolectric-Tests ergänzen `trash/TrashUndoTest`, `filelist/FileListFragmentTest` und
`viewer/image/ImageViewerScreenTest`; vorhandene Restore-Job-Tests verwenden die neue Eintragsrückgabe.
Abgedeckt werden genaue Aktionszuordnung, Ordner, Namenskonflikte, Teilabbruch, endgültiges Löschen, Rotation,
erneutes Anzeigen in der Liste und Undo beim letzten Bild. Die Tests wurden für diese Änderung nicht ausgeführt;
Gradle- und Geräteausführung waren ausgeschlossen. Der ausstehende Geräteablauf steht in
[`e2e/trash-undo-review.md`](../e2e/trash-undo-review.md).
