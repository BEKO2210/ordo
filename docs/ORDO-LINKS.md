# Verweise auf Ordner und Dateien (`.ordolink`)

„+“ › **Verweis** legt eine kleine Datei an, die beim Antippen in Ordo einen anderen Ordner oder eine andere Datei öffnet (#617). Das Ziel wählst du durch Blättern: eine Datei durch Antippen, einen Ordner über die Leiste unten. Echte symbolische Links erlaubt Android im gemeinsamen Speicher nicht; andere Apps sehen darum nur eine kleine Textdatei. „Verknüpfung erstellen“ im Menü einer Datei ist etwas anderes: ein Symbol auf dem Startbildschirm.

- Kopieren, Verschieben, Löschen, Teilen, Archive, Sicherung, Suche und Speicheranalyse behandeln den Verweis als die Datei, die er ist, nie sein Ziel.
- Ein verlinkter Ordner öffnet sich als eigener Bildschirm; Zurück führt zum Ordner des Verweises.
- Fehlt das Ziel oder antwortet der Server nicht, sagt Ordo das; bei Verweisen auf diesem Gerät kannst du ein neues Ziel wählen. Ersetzt wird nur eine Datei, die noch ein gültiger Verweis ist.
- Auch „Zuletzt verwendet“ und die Speicheranalyse folgen dem Verweis. Ab Android 8 prüfen angeheftete Verknüpfungen das Ziel wie die Dateiliste. Andere Apps können dem Verweis nicht über Ordo folgen.
- Angelegt werden Verweise nur im Dateisystem dieses Geräts, nicht auf Servern, in freigegebenen Dokumentordnern oder in Archiven. Sie dürfen aber auf eingerichtete Server zeigen.

**Bekannte Grenze:** Ändert eine andere App den Verweis, während du ein neues Ziel wählst, bricht Ordo ab und lässt die Datei stehen. Auf Karten und USB-Sticks mit FAT oder exFAT erkennt Ordo das nicht, wenn die neue Datei gleich groß ist und dieselbe Änderungszeit hat; sie wird dann ersetzt.

**Format:** Text in UTF-8, höchstens 4 KiB: erste Zeile `ordo-link 1`, zweite Zeile die Adresse des Ziels (`file:///…` oder die Adresse eines Servers, ohne Passwort). `.lnk`, `.url` und `.desktop` legt Ordo nicht aus.

**Sicherheit:** Ein Verweis kann von Fremden stammen. Bevor Ordo am Ziel etwas liest, prüft es (`OrdoLink.isAllowed`): nie Ordos eigene Dateien, `/proc`, `/sys`, `/dev`, der Papierkorb, `Android/data|obb|media`, der Tresor, Dokumente anderer Apps, Web- oder App-Adressen und keine Pfadteile `.` oder `..`; ein Archiv nur, wo seine Datei erlaubt wäre; ein Server nur, wenn Protokoll, Adresse, Port, Benutzer und Modus genau einem eingerichteten entsprechen. Ginge das Ziel an eine andere App oder an das Installationsprogramm, nennt Ordo vorher Datei und Ort und fragt; die andere App darf die Datei dann nur lesen. Was Ordo selbst anzeigt, öffnet sich ohne Frage. Verweise auf Verweise folgt Ordo höchstens achtmal.

**Tests:** `OrdoLinkTest`, `FileListFragmentTest`, `ContentSearchTest`, `StorageAnalysisTest`; Gerät: `e2e/link-files.sh`.
