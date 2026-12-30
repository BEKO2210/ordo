# Aus der Liste ausblenden (#616)

In einer normalen Dateiliste (nicht Archiv, Papierkorb, Tresor, Kategorie oder KI-Ergebnis) kannst du einen Ordner oder eine Datei per Menü oder Mehrfachauswahl **ausblenden**. Ordo ändert nichts auf der Platte: kein Umbenennen, kein Verschieben, kein Löschen.

Die Pfade liegen pro Speicherort in einer Merkliste mit höchstens 5.000 Einträgen (`HiddenFromView`, dieselbe `_path`-Preferences-Datei wie Ordnerfarben). Umbenennen und Verschieben in Ordo zieht den Eintrag mit; Löschen entfernt ihn. Ist die Liste voll, meldet Ordo das und blendet nichts weiter aus. Legt etwas anderes **außerhalb** von Ordo denselben Pfad wieder an, bleibt er ausgeblendet, bis du ihn unter „Versteckte Dateien anzeigen“ wieder einblendest.

**Filter:** Wie bei Punkt-Dateien greift die Ausblendung nur in der Dateiliste und bei der Namenssuche, nicht in Speicheranalyse, Sicherung oder KI-Befehlen.

**„Versteckte Dateien anzeigen“:** Ausgeblendete Einträge erscheinen blass; dort steht **Wieder einblenden**. Der Zähler „versteckte Einträge“ und ein leerer Ordner verhalten sich wie bei nur versteckten Punkt-Dateien.

**Tests:** `HiddenFromViewMapTest`, `FileListHiddenFromViewTest`, bestehende Listen-/Papierkorb-Tests; Gerät: `e2e/hide-items.sh`.