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

## Duplikate in der Speicheranalyse

Eine Kopie bleibt immer. Die Liste zeigt zuerst Dateien in eigenen Ordnern, danach App-Kopien etwa aus
`Android/media`, WhatsApp und Telegram. Caches und Vorschaubilder stehen ganz hinten.
Innerhalb jeder Gruppe steht die älteste Datei zuerst.
Bei gleicher Zeit hat der kürzere Name Vorrang. „Bleibt“ markiert die erste nicht ausgewählte Datei.
Die Schnellauswahl lässt die erste Datei jeder Gruppe und alle Dateien in `Android/media` stehen.
Für eine andere Wahl zuerst einen Haken entfernen.
Auch unter APKs, großen Dateien, alten Dateien und Dateitypen gilt der Schutz der erkannten Gruppen.
Zum Löschen aller Kopien den jeweiligen Ordner öffnen. Wenn die Auswahl alle bekannten Kopien oder die
letzte bekannte Kopie enthält, nennt die Löschfrage diese Dateien zuerst. Außerhalb der Ordnerseite
kannst du eine solche Auswahl nur abbrechen. Beim Verlassen der Analyse schließt Ordo die offene Frage.

Die Analyse blendet `.ordo-edit.json`, `.ordo-edit.json.bak` und nummerierte Sicherungen wie
`.ordo-edit.json.bak.1` und `.ordo-edit-<UUID>.bak.1` aus, auch wenn das Bild fehlt. Bearbeitete Bilder zählen nicht als Duplikate. Kommt nach der Analyse
eine Bearbeitung hinzu, kann Ordo das Bild weder entfernen noch als Beleg für eine identische Kopie verwenden.
Bei einer normalen Löschung über eine andere Seite gehören die Bearbeitungen zum Bild.

Lässt sich ein Dateiname nicht verlustfrei lesen, fehlt für die Wiederherstellung ein sicherer Zielpfad. Benenne die Datei zuerst um, wenn du sie in den Papierkorb legen möchtest. Beim endgültigen Löschen und beim Leeren des Papierkorbs verwendet Ordo auf lokalem Speicher die ursprünglichen Namensbytes. Eine gleich aussehende Datei mit anderem Namen bleibt unberührt.

„Überzählige auswählen“ wählt die zusätzlichen Kopien aus. Die Löschfrage zeigt für bis zu drei Gruppen
zuerst die mit „Bleibt“ markierte Kopie und danach die ausgewählten Dateien, jeweils mit Name und Ort.
Bei gemischter Auswahl steht an der Zeile, was endgültig gelöscht wird und was in den Papierkorb kommt.
Ordo zählt weitere Gruppen und nennt auch daraus jede endgültig zu löschende Datei in der scrollbaren Liste.
Nach einer Löschung nennt die Meldung die geprüfte verbleibende Kopie und ihren Ort, bei mehreren die Anzahl.
Vor dem Entfernen prüft
Ordo alle ausgewählten Dateien und sucht in der Gruppe die erste passende, nicht ausgewählte Kopie.
Größe und vollständiger SHA-256-Wert müssen dem Scan entsprechen.
Ändert sich während des Lesens nur die Statusänderungszeit (ctime), liest Ordo die Datei bis zu fünfmal erneut.
Eine vollständige Prüfung muss bei unveränderten Dateidaten gelingen. Das gilt auch beim Wiederherstellen.
Scheitert das Neuanlegen, protokolliert Ordo den Grund ohne Dateinamen. Die aktuellen Paare aus Gerät und Inode
müssen verschieden sein. Fehlt eine ausgewählte Datei oder eine verlässliche Kopie zum Behalten,
überspringt Ordo die Gruppe. Eine fehlende weitere Kopie stört die Prüfung nicht.
Die Benachrichtigung zeigt die gelesene Datenmenge und bietet „Abbrechen“ an. Bereits abgeschlossene
Schritte bleiben dabei erhalten.
Die letzte Kopie bleibt bis zur nächsten Analyse sichtbar. Antippen zeigt sie im Ordner.

„Rückgängig“ stellt die tatsächlich verschobenen Papierkorbeinträge wieder her. Ohne Papierkorb, etwa unter
`Android/media`, kann Ordo den Inhalt aus der verbleibenden Kopie neu anlegen, solange diese unverändert und der
alte Name frei ist. Die Meldung mit „Rückgängig“ erscheint kurz auf dem aktuellen Ordo-Bildschirm.
Jede Meldung stellt nur die Dateien des zugehörigen Auftrags wieder her.
Der Wiederherstellungsauftrag läuft beim Verlassen der Analyse weiter. Ordo prüft den vollständigen
Inhalt der neuen Kopie vor der Umbenennung. Die neu angelegte Datei kann andere Metadaten haben.
Beim endgültigen Löschen entfernt Ordo auch Einträge aus Wiedergabelisten und anderen Listen.
„Rückgängig“ stellt in diesem Fall nur den Dateiinhalt wieder her. Die entfernten Einträge fehlen weiterhin.

Vor einer endgültigen Löschung versucht Ordo zu vermerken, dass ein Ergebnis aussteht.
Auch ohne Platz für den Vermerk kann Ordo weiter aufräumen. Endet Ordo vor der Ergebnisanzeige,
kann der Vermerk beim nächsten Start an die Prüfung der Ordner und des Papierkorbs erinnern.
Die Löschung kann zu diesem Zeitpunkt bereits abgeschlossen sein.
Der Eintrag enthält keine Dateinamen. Er verrät weder, welche Dateien entfernt wurden, noch wie viele.
„Rückgängig“ ist nach dem Neustart nicht mehr verfügbar. Vorhandene Papierkorbeinträge lassen sich
weiterhin im Papierkorb wiederherstellen.

## Weitere Listen der Speicheranalyse

„Alle auswählen“ erfasst nur angezeigte Einträge und lässt `Android/media` aus. Chat-Sicherungen mit Namen
wie `msgstore` oder der Endung `.crypt*` dort erscheinen weder bei großen noch bei alten Dateien.
„Seit 6 Monaten nicht geändert“ richtet sich nach dem letzten Änderungsdatum. Für APKs prüft Ordo beim Scan,
ob im aktuellen Profil dieselbe oder eine neuere Version installiert ist. Nur dann zählt die Datei zum sicheren
Aufräumen. Sicherungen in `Download/Ordo APKs` und APKs in `Android/media` bleiben davon ausgenommen.

Erst nach dem Auftrag verschwinden erfolgreich entfernte Einträge. Übersprungene und fehlgeschlagene
Einträge bleiben mit einem Hinweis sichtbar. Für leere Ordner prüft Ordo vor dem Löschen erneut, ob sie leer
sind. „Rückgängig“ holt nur die tatsächlich in den Papierkorb verschobenen Einträge zurück. Dort belegen sie
weiter Platz. Öffne „Aufräum-Potenzial › Papierkorb“ und wähle „Papierkorb leeren“, um Platz freizugeben.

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
