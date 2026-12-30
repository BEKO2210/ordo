# Speicher entfernen (#620)

Selbst hinzugefügte Speicher (FTP, SFTP, SMB, WebDAV, Ordner über Android, Android/data und Android/obb) lassen sich an drei Stellen entfernen:

- **Einstellungen → Speicher:** ⋮ in der Zeile, dann **Entfernen**. Tippen auf die Zeile öffnet weiter das Bearbeiten, der Griff verschiebt sie.
- **Seitenmenü:** Eintrag lange drücken, dann **Entfernen**. TalkBack nennt die Aktion „Weitere Optionen“.
- **Bearbeiten-Ansicht:** Knopf **Entfernen**.

Root und interner Speicher gehören zum Gerät: Ihr Menü bietet **Ausblenden** oder **Anzeigen** statt Entfernen. Die Startseite zeigt nur Laufwerke des Geräts, keine Server.

**Rückfrage und Rückgängig:** Ordo fragt nach und sagt, dass auf dem Server nichts gelöscht wird. Danach steht 6 Sekunden **Rückgängig** da, auch nach dem Drehen; es endet, wenn du die Seite verlässt. Rückgängig setzt den Eintrag mit Zugangsdaten an dieselbe Stelle.

**Was mitgeht:** Adresse und Zugangsdaten verschwinden aus den gespeicherten Einstellungen (`StoragesSettingLiveData`). Den Zugriff auf einen Ordner gibt Ordo an Android zurück, sobald Rückgängig vorbei ist, denn zurückholen lässt er sich nicht. Offene Verbindungen werden geschlossen.

**Was bleibt:** Lesezeichen, Verknüpfungen und laufende Aufträge auf diesen Server. Sie melden „Dieser Server ist nicht mehr in Ordo. Füge ihn wieder hinzu, um ihn zu öffnen.“

**Tests:** `StorageRemovalTest`, `ConnectionPoolTest`, `FileJobMessagesTest`; Gerät: `e2e/storage-remove.sh`.
