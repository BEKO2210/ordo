<p align="center">
  <img src="fastlane/metadata/android/de-DE/images/featureGraphic.png" width="100%" alt="Ordo — Dateien, Bilder, Musik und Videos in einer Android-App">
</p>

<h1 align="center">Ordo</h1>

<p align="center"><strong>Deine Dateien. Deine Medien. Dein Platz für Ordnung.</strong></p>

<p align="center">
  <a href="https://play.google.com/store/apps/details?id=com.beko2210.ordo"><img alt="Jetzt bei Google Play" height="44" src="https://img.shields.io/badge/Jetzt%20bei-Google%20Play-34A853?style=for-the-badge&logo=googleplay&logoColor=white"></a>
</p>

<p align="center">
<!-- AUTO:badges -->
  <a href="https://github.com/BEKO2210/ordo/releases"><img alt="Version 1.8.1" src="https://img.shields.io/badge/Version-1.8.1-2563EB"></a>
  <img alt="Android 7.0+" src="https://img.shields.io/badge/Android-7.0%2B-3DDC84">
  <a href="LICENSE"><img alt="Lizenz: GPL-3.0-or-later" src="https://img.shields.io/badge/Lizenz-GPL--3.0--or--later-blue"></a>
  <a href="https://github.com/BEKO2210/ordo/actions"><img alt="5.849 Tests" src="https://img.shields.io/badge/Tests-5.849-15803D"></a>
<!-- /AUTO:badges -->
  <img alt="Keine Werbung, kein Tracking" src="https://img.shields.io/badge/Werbung%20%26%20Tracking-keine-2563EB">
  <img alt="KI auf dem Gerät" src="https://img.shields.io/badge/KI-auf%20dem%20Ger%C3%A4t-0E7490">
  <a href="https://github.com/BEKO2210/ordo"><img alt="GitHub-Sterne" src="https://img.shields.io/github/stars/BEKO2210/ordo?style=flat&logo=github"></a>
</p>

<p align="center"><a href="README.md">English</a> · <b>Deutsch</b></p>

<p align="center"><a href="https://beko2210.github.io/ordo/neu.html">Was ist neu</a> · <a href="#was-ordo-kann">Funktionen</a> · <a href="#datenschutz">Datenschutz</a> · <a href="#ki-auf-dem-gerät">KI auf dem Gerät</a> · <a href="#installation">Installation</a> · <a href="#für-entwickler">Entwickler</a></p>

<!-- AUTO:new -->
> **Neu in 1.8.1**
> - Alle drei Symbolstile gibt es jetzt in allen acht Farben.
> - Ordo merkt sich die Verstärkung. In Ordo Video wischst du einfach über 100 % hinaus.
> - Behoben: Das Raster kürzt lange Dateinamen so, wie du es gewählt hast.
> - Behoben: Das Klang-Blatt in Ordo Video ist im hellen Design gut lesbar.
>
> [Alle Versionen und was sich jeweils geändert hat](https://beko2210.github.io/ordo/neu.html)
<!-- /AUTO:new -->

<!-- AUTO:screenshots -->
<p align="center">
  <img src="docs/screenshots/de/pairs/home.webp" width="49%" alt="Startseite im neuen und im klassischen Stil">
  <img src="docs/screenshots/de/pairs/home-dark.webp" width="49%" alt="Startseite im Dunkelmodus, neu und klassisch">
</p>
<!-- /AUTO:screenshots -->

<!-- AUTO:status -->
Aktuelle Version 1.8.1 · Vorgabe für `versionCode` 77 · [alle Releases](https://github.com/BEKO2210/ordo/releases) · ab Android 7.0 (minSdk 24, targetSdk 36 = Android 16) · [GPL-3.0-or-later](LICENSE)
<!-- /AUTO:status -->

<p align="center">
  <a href="https://www.youtube.com/watch?v=cghq3-D64fo"><img src="docs/media/film-de.webp" width="98%" alt="Den Ordo-Film ansehen (67 Sekunden, YouTube)"></a>
</p>

<!-- AUTO:quality -->
## Geprüft, bevor es zu dir kommt

Ein Dateimanager darf nie eine Datei verlieren. Ein großer Teil unserer Tests prüft genau das.

| | |
|---:|---|
| **5.849** | automatische Tests. [GitHub führt sie aus](https://github.com/BEKO2210/ordo/actions), bei jeder Änderung an der App |
| **119** | Testskripte, die Ordo wie ein Mensch bedienen: tippen, wischen, kopieren, abbrechen, drehen |
| **3** | echte Geräte in unserer eigenen Testrunde: Galaxy A15, Galaxy S21 und Galaxy Tab S9 |
| **3** | Arten echter Server für die Netzwerktests: SFTP, SMB und WebDAV |

Ein Test, der einen Fehler gefunden hat, bleibt. So fällt derselbe Fehler auf, falls er je zurückkommt. [Alle Tests beim Namen](#für-entwickler)
<!-- /AUTO:quality -->

## Was Ordo kann

### Alles an seinem Platz.

Letzte Dateien, Kategorien und Speicher bleiben griffbereit. Suche nach Namen oder Text in Dateien und kopiere, verschiebe, benenne um, teile oder archiviere deine Treffer. In einem normalen Ordner kannst du **Dateien und Ordner aus der Liste ausblenden**, ohne sie auf der Platte zu verändern; mit **Versteckte Dateien anzeigen** siehst du sie blass und kannst sie wieder einblenden ([Details](docs/HIDE-ITEMS.md)). Ordo öffnet außerdem PDFs und Texte, verwaltet installierte Apps und verbindet sich mit FTP-, SFTP-, SMB- und WebDAV-Servern. Einen hinzugefügten Server oder Ordner entfernst du mit langem Drücken im Seitenmenü oder über ⋮ in seiner Zeile unter **Einstellungen → Speicher**; auf dem Server wird nichts gelöscht ([Details](docs/STORAGE-REMOVE.md)).

Kürzt Ordo einen Dateinamen im Raster am Anfang oder in der Mitte, bleiben zusammengesetzte Zeichen und Emoji zusammen.

Auf unterstütztem lokalem Speicher kannst du [mehrere Dateien umbenennen](docs/BATCH-RENAME.md), in Listenreihenfolge nummerieren, Endungen ändern und Text ergänzen oder ersetzen. Wähle die Dateien vom Handyspeicher oder von einer einzigen Karte. Mit Ordnern oder Verknüpfungen muss die Auswahl aus demselben Ordner stammen. Die Vorschau aktualisiert sich beim Tippen und bricht lange Namen um. Nur bei einem Tausch oder einem längeren Kreis braucht Ordo kurz einen zusätzlichen, sichtbaren Namen. Fehlt die Speicherkarte, wartet Ordo mit der Prüfung dieses Namens, bis die Karte wieder lesbar ist. Einmal „Rückgängig“ gilt für die ganze Gruppe.

[Ordo PDF](docs/PDF.md) öffnest du im Seitenmenü, über eine eigene Kachel oder mit einem eigenen Symbol. Du kannst weiterlesen, PDFs anheften, nach Namen suchen und im Raster oder in der Liste die erste Seite als Vorschau sehen. Die Vorschau bleibt im Arbeitsspeicher. Verschiebst du eine PDF in den Tresor, entfernt Ordo ihre Vorschau und den Lesestand. Die Textsuche findet arabische, hebräische und persische Wörter auch dann, wenn die PDF ihre Buchstaben von links nach rechts liefert. Bei der PDF-Suche blendet die Tastatur die untere Leiste aus. Mit der Suchtaste schließt du die Tastatur und behältst die Treffer im Blick. Auf hellen und dunklen Seiten erkennst du den aktuellen Treffer am Rahmen.

In [Ordo Text](docs/ORDO-TEXT.md) bleiben Alle, Notizen, Code und Ordner beim Scrollen in einer Reihe sichtbar. Unter Code findest du auch Daten und Protokolle. Entwürfe ohne Dateinamen erkennst du an den ersten Worten. Ungespeicherte und zuletzt bearbeitete Texte stehen über der sortierbaren Dateiliste. Die Vorschau zeigt den Entwurf auch dann, wenn das Original fehlt. Beim Herunterscrollen verschwindet „Neu“, beim Hochscrollen erscheint es wieder. Mit TalkBack bleibt es sichtbar. Unter dem Dateinamen zeigt der Editor in beiden Designs, ob der Text gespeichert ist. Auf schmalen Bildschirmen kann der Hinweis im neuen Design auf zwei Zeilen stehen. Er übernimmt Ordos Design und Farbe. In Ordo Text kannst du auch eine eigene Farbe wählen. Die Dateiliste öffnet Code, Datendateien und Protokolle standardmäßig in Ordo Text. HTML-Seiten öffnet Android mit dem Browser oder fragt nach einer App. Über „Öffnen mit“ kannst du den Quelltext in Ordo Text lesen. Das geht auch bei Kalender- und Kontaktdateien.

Speicherst du eine Textdatei in einem zweiten Fenster, fragt Ordo im ersten Fenster vor dem Überschreiben nach. Ändert sich die Datei während der Rückfrage erneut, fragt Ordo noch einmal.

Während Ordo ein Bild ersetzt oder eine lokale Datei speichert, können der Ordner und seine übergeordneten Ordner in Benutzung sein. Beim Verschieben oder endgültigen Löschen kannst du es erneut versuchen, den belegten Ordner überspringen oder den Vorgang abbrechen.

Im neuen Design öffnet ein Tipp auf eine installierte App ein Aktionsblatt mit App-Symbol und Namen sowie Zeichen für Öffnen, App-Info, APK sichern und Deinstallieren. Öffnen erscheint nur bei startbaren Apps, Deinstallieren nur bei Nicht-System-Apps. Klassisch behält sein Textmenü.

Über **Im Terminal öffnen** im Ordnermenü startet Ordo Termux oder eine TermHere-kompatible App. Ordo fragt jedes Mal, solange du nicht in den Einstellungen oder im Auswahldialog ein Standardterminal festlegst. Wenn Termux den Befehl blockiert oder keinen Speicherzugriff hat, zeigt Ordo den passenden Einrichtungsbefehl an und kann ihn vor dem Öffnen von Termux kopieren.

<p align="center">
  <img src="docs/screenshots/de/pairs/files.webp" width="49%" alt="Ein Ordner mit Fotos, neu und klassisch">
  <img src="docs/screenshots/de/pairs/storage.webp" width="49%" alt="Speicher auf der Startseite, neu und klassisch">
</p>

### USB-Sticks und SD-Karten

Ordo zeigt internen Speicher, USB-Speicher und SD-Karten samt Belegung auf der Startseite. Öffne jeden Speicherort, kopiere Dateien in beide Richtungen oder wähle einen USB-Stick als Sicherungsziel. Auf Android 7 bis 10 fragt Android einmal nach, bevor Ordo auf einer SD-Karte oder einem USB-Stick etwas ändern darf; zum Lesen einer SD-Karte ist nichts weiter nötig, und Root braucht es nirgends.

<p align="center">
  <img src="docs/screenshots/de/usb.png" width="95%" alt="Interner Speicher, USB-Speicher und SD-Karte mit Belegung">
</p>

### Deine Bilder. Deine Bearbeitung. Dein Original.

**Ordo Bilder** verbindet eine durchsuchbare Zeitleiste und Ordneralben mit einem nichtdestruktiven Editor. Wähle mehrere Bilder zum Teilen oder Löschen aus; passe Licht, Farben, Kurven und HSL an; schneide zu, retuschiere und maskiere; übertrage dann den Look oder exportiere eine neue Datei. HEIC/HEIF, AVIF und JPEG XL funktionieren neben gängigen Formaten. In eigenen Einstellungen legst du fest, womit die Galerie startet, wie groß die Bilder sind und welche Alben sie weglässt.

<p align="center">
  <img src="docs/screenshots/de/pairs/gallery.webp" width="49%" alt="Zeitleiste in Ordo Bilder, neu und klassisch">
  <img src="docs/screenshots/de/pairs/gallery-selection.webp" width="49%" alt="Drei Bilder ausgewählt, neu und klassisch">
</p>
<p align="center">
  <img src="docs/screenshots/de/new/editor-light.png" width="30%" alt="Editor: Belichtung am Lineal">
  <img src="docs/screenshots/de/new/editor-curves.png" width="30%" alt="Editor: RGB-Kurven">
  <img src="docs/screenshots/de/new/editor-looks.png" width="30%" alt="Editor: Filter mit Stärke">
</p>
<p align="center">
  <img src="docs/screenshots/de/new/editor-local.png" width="30%" alt="Editor: nur ein Teil des Bildes, hier ein Kreis">
  <img src="docs/screenshots/de/new/editor-ai.png" width="30%" alt="Editor: KI-Werkzeuge auf dem Gerät">
</p>

[Galerieaktionen](docs/GALLERY.md) · [Bildbearbeitung](docs/BILDER-BEARBEITUNG.md) · [Demo zur Bearbeitung eines Gegenlichtporträts](https://beko2210.github.io/ordo/bilder.html#gegenlicht)

### Sehen, wo der Platz bleibt.

Die Speicheranalyse macht große Ordner und Dateitypen sichtbar. Prüfe große Dateien, Duplikate, APKs und seit sechs Monaten nicht geänderte Dateien, bevor du entscheidest, was weg kann.

Unter „Duplikate“ bleibt eine Kopie erhalten. Zuerst kommen eigene Ordner wie DCIM, dann App- und Messenger-Ordner, zuletzt Caches und Vorschaubilder. Innerhalb jeder Gruppe bevorzugt Ordo die älteste Kopie. Die Analyse blendet Bildbearbeitungsdateien und ihre Sicherungen aus, auch nummerierte Sicherungen. Die Duplikatsuche überspringt bearbeitete Bilder und prüft vor dem Entfernen erneut auf Bearbeitungen. „Überzählige auswählen“ lässt die erste Kopie jeder Gruppe und Dateien in `Android/media` aus. Die Löschfrage zeigt zuerst, welche Kopie wo bleibt. Bei mehr als drei Gruppen kannst du durch die Liste aller endgültig zu löschenden Dateien scrollen. Die Benachrichtigung zeigt die geprüfte Datenmenge. Dort kannst du die Prüfung abbrechen. Die letzte Kopie bleibt bis zur nächsten Analyse sichtbar. Antippen zeigt sie im Ordner. Wählst du dort alle bekannten Kopien aus, nennt die Löschfrage sie zuerst.

„Rückgängig“ erscheint kurz auf dem gerade geöffneten Ordo-Bildschirm und holt Dateien aus dem Papierkorb zurück. Bei endgültig gelöschten Duplikaten kann Ordo den Inhalt aus der unveränderten Kopie neu anlegen, wenn der alte Name frei ist. Dabei kommt nur der Dateiinhalt zurück. Entfernte Einträge in Wiedergabelisten und anderen Listen fehlen weiterhin. Die Wiederherstellung läuft auch dann weiter, wenn du die Analyse verlässt. „Rückgängig“ gilt für das jeweilige Ergebnis. Wird Ordo beendet, bevor das Ergebnis zu sehen war, prüfe die Ordner und den Papierkorb. Auch wenn der Platz für einen Hinweis beim nächsten Start fehlt, kann Ordo weiter aufräumen. Nach einem Prozessneustart ist „Rückgängig“ nicht mehr verfügbar.

Nur APKs mit gleicher oder neuerer installierter Version zählen zum sicheren Aufräumen. Sicherungen in `Download/Ordo APKs` sind ausgenommen. Dateien im Papierkorb belegen bis zum Leeren weiter Platz.

<p align="center">
  <img src="docs/screenshots/de/pairs/analysis.webp" width="49%" alt="Speicherbelegung nach Typ, neu und klassisch">
  <img src="docs/screenshots/de/pairs/cleanup.webp" width="49%" alt="Vorschläge zum Aufräumen, neu und klassisch">
</p>

### Jedes Album. Jeder Film.

Wähle in der Dateiliste Musiktitel oder Videos aus und tippe auf **Mehr › Abspielen**. Ordo spielt nur die markierten Dateien in der angezeigten Reihenfolge. Lokale WebM-Dateien mit reinem Ton öffnet Ordo Musik. Über **Öffnen mit** kannst du auch Ordos eigene Player wählen.

**Ordo Musik** ordnet Titel, Alben, Interpreten, Ordner, Playlists und Favoriten; Hörbücher und Podcasts merken sich deine Position. Tippst du bei mehr als 1000 ausgewählten Titeln auf „Abspielen“, weist Ordo darauf hin, dass nur die ersten 1000 laufen. Der Player übernimmt die Farben des Covers und hält Liedtexte und Warteschlange griffbereit, während 10-Band-Equalizer, Voreinstellungen, ReplayGain und Einschlaftimer den Klang prägen. Eine Tempo-Taste im Player zeigt die aktuelle Geschwindigkeit und öffnet die Auswahl; bei Bit-perfect-Wiedergabe steht sie gedimmt auf 1× und erklärt beim Antippen, warum. **Ordo Video** spielt lokale Dateien und Netzwerkfreigaben, merkt sich deine Position, gruppiert Serienfolgen und unterstützt Untertitel, mehrere Tonspuren, Bild-in-Bild, Chromecast und Google TV. Das erste richtungsbestimmende Zeichen jeder Untertitelzeile legt die Leserichtung fest, unabhängig von der App-Sprache.

Für leise Aufnahmen kannst du unter **Klang** die Verstärkung in Zehnerschritten auf bis zu 200 % erhöhen. Ein Tipp auf **Auf 100 %** setzt sie zurück. Auf dem eingebauten Lautsprecher bleibt der Wert gespeichert, und im Video geht die Wischgeste dort über 100 % hinaus. An anderen Ausgängen gilt er für Musik und Video getrennt, für den laufenden Titel oder auf Wunsch für die aktuelle Warteschlange. Am selben Ausgang bleibt die Einstellung auch nach einer Pause oder beim Spulen erhalten. Senkst du die Verstärkung am Lautsprecher, übernimmt der andere Player dort den niedrigeren Wert, falls er lauter spielt. Ein Ausgangswechsel beendet die laufende Lautstärkegeste. Solange der Ausgang unklar ist, bleibt die Verstärkung bei 100 %. Kann Ordo die Lautstärke eines Titels nicht ermitteln, wirkt unter **Lautstärke angleichen** die Vorverstärkung allein.

<p align="center">
  <img src="docs/screenshots/de/pairs/library-albums.webp" width="49%" alt="Musikbibliothek mit Albumcovern, neu und klassisch">
  <img src="docs/screenshots/de/pairs/player-dark.webp" width="49%" alt="Player in den Farben des Covers, neu und klassisch">
</p>
<p align="center">
  <img src="docs/screenshots/de/new/video-player.png" width="95%" alt="Ein Film im Querformat in Ordo Video">
</p>

[Musik und Audio](docs/AUDIO-PLAYER.md) · [Video-Player](docs/VIDEO-PLAYER.md) · [Wiedergabe über das Netzwerk](docs/VIDEO-NETWORK.md)

### Privates bleibt privat.

Der Tresor schützt Dateien mit **AES-256-GCM** und deiner Gerätesperre. Sichere Ordner und Tresordateien als ZIP auf USB oder an einem Ziel aus Androids Speicherauswahl. Tresorsicherungen brauchen ein Passwort, verbergen ursprüngliche Namen und stellen Dateien im Tresor wieder her; Sicherungen gewöhnlicher Ordner können ebenfalls ein Passwort nutzen, und vorhandene Dateien werden nie ersetzt.

Hat eine ausgewählte Datei ein beschädigtes Zeichen im Namen, bleibt die ganze Auswahl außerhalb des Tresors. Benenne die betroffene Datei um und starte den Auftrag erneut. Bis dahin zeigt Ordo bei Bildern das Original.

Beim Herausholen aus dem Tresor merkt sich Ordo, welche Teildateien es nach einem Abbruch entfernen muss. Kann Ordo diesen Eintrag nicht sicher speichern, bleibt die Kopie im Tresor.

<p align="center">
  <img src="docs/screenshots/de/pairs/vault.webp" width="49%" alt="Entsperrter Tresor, neu und klassisch">
  <img src="docs/screenshots/de/pairs/backup.webp" width="49%" alt="Quellen und Ziel einer Sicherung, neu und klassisch">
</p>

### So, wie es zu dir passt.

Ordo hat zwei Stile: **Neu**, farbig und klar, mit einer Million Farbwelten, und **Klassisch**, ruhig und schlicht. Beide gibt es hell, dunkel oder tiefschwarz. Du wählst einen beim ersten Start (vorgeschlagen ist **Neu**, nach einem Update bleibt dein Stil), in einer Tour aus fünf kurzen Schritten, die **Einstellungen › Aussehen › Tour ansehen** wieder öffnet. Dazu wählst du Akzentfarben und zehn Ordnerfarben (einschließlich Designfarbe und Limette), Animationen **Voll**, **Dezent** oder **Aus** und die Suchleiste **Oben** oder **Unten**. Musik, Video, Bilder, Text und PDF können eigene App-Symbole erhalten. Beim Wechsel zwischen Takt, Intarsien und Faltwerk bleibt die gespeicherte Farbe erhalten. Die Akzentfarben aller fünf Apps beginnen auch auf schmalen Bildschirmen am selben linken Rand.

Im neuen Design behalten kurze Kacheltitel auf der Startseite ihre einzeilige Höhe. Auf schmalen Bildschirmen können längere Beschriftungen auf den Startkacheln, in den Leisten und auf den Blättern unter **Mehr** eine zweite Zeile nutzen. Braucht ein Wort noch mehr Platz, kann Ordo die Schrift in der ganzen Reihe gemeinsam verkleinern.

Auf Ordos Startseite öffnet **Mehr** in beiden Designs ein Blatt. Dort kannst du die [Startseite anpassen](docs/HOME-SCHNELLZUGRIFF.md), den Schnellzugriff einblenden und für **Zuletzt verwendet** zwischen **Raster**, **Reihe** und **Aus** wählen. Tippe auf **+ Apps** am Schnellzugriff, um Ordo Musik, Video, Bilder, PDF oder Text neben deinen Lesezeichen abzulegen. Alle fünf sind zunächst aus.

In Ordo Bilder, Musik, Video, PDF und Text öffnet **Mehr** auf der Startseite dasselbe Blatt. Zuerst kommen die Aktionen der Bibliothek, dann Farbe und Symbol unter **Aussehen**. Am Ende findest du die Einstellungen der jeweiligen App und **Ordo öffnen**. In Ordo Bilder zeigen Bildkarten, wie die Galerie startet und wie groß die Bilder in der Zeitleiste sind. Im Betrachter stehen unter **Mehr** zuerst die verfügbaren Bearbeitungswerkzeuge. Im Tresor bleibt dort nur **Details**. Im Musikplayer öffnet **Mehr** die Warteschlange und, wenn vorhanden, den Liedtext. Die verfügbaren Dateiaktionen folgen darunter, Löschen steht zuletzt. Auch in Ordos Einstellungsübersicht findest du **Ordo öffnen** unter **Mehr** neben der Suche.

In beiden Designs stehen Zurück und das ⋮-Menü auf einer Höhe mit den Aktionen daneben, auch wenn unter einem Symbol ein Wort steht. Im neuen Design stehen Dateiname und Seitenzahl im PDF-Leser nebeneinander. Unten findest du Seite, Suchen, Dunkel und Mehr. Beim Weiterlesen verschwindet diese Leiste. Im klassischen Design bleiben die Werkzeuge oben. Beim Auswählen von Titeln in Ordo Musik bleibt „Abspielen“ auch mit Warteschlange direkt sichtbar. Bei wenig Platz zeigt die Leiste nur die Zahl der ausgewählten Titel.

<p align="center">
  <img src="docs/screenshots/de/pairs/settings.webp" width="49%" alt="Einstellungen, neu und klassisch">
  <img src="docs/screenshots/de/pairs/appearance.webp" width="49%" alt="Einstellungen für das Aussehen, neu und klassisch">
</p>
<p align="center">
  <img src="docs/screenshots/de/new/colour-world.png" width="30%" alt="Eine von einer Million Farbwelten">
  <img src="docs/screenshots/de/new/icon-colours.png" width="30%" alt="Farben der App-Symbole">
  <img src="docs/screenshots/de/new/sound.png" width="30%" alt="Klang: Bass, Stimmen, Höhen und Voreinstellungen">
</p>

### Mehr Bildschirm. Mehr Überblick.

Auf breiten Bildschirmen nutzt Ordo großzügigere Raster und eine zweispaltige Speicheranalyse, damit mehr auf einmal sichtbar bleibt.

<p align="center">
  <img src="docs/screenshots/de/pairs/tablet-home.webp" width="49%" alt="Startseite auf einem Tablet, neu und klassisch">
  <img src="docs/screenshots/de/pairs/tablet-analysis.webp" width="49%" alt="Speicheranalyse auf einem Tablet, neu und klassisch">
</p>

<details>
<summary>Vollständige Funktionsliste aus der Play-Beschreibung</summary>

<!-- AUTO:features -->
Aus dem Play-Eintrag, `fastlane/metadata/android/de-DE/full_description.txt`.

**Dateien**

- Suche nach Dateinamen oder nach Wörtern in Dateien. Benenne mehrere Dateien auf einmal um und gib Ordnern eigene Farben.
- Erstelle und entpacke ZIP-, TAR.XZ- und 7z-Archive. In der App-Verwaltung kannst du die APK einer installierten App sichern.
- Die Speicheranalyse zeigt große Dateien, Duplikate, APKs und Dateien, die sich seit Monaten nicht geändert haben. Hole versehentlich gelöschte Dateien aus dem Papierkorb zurück.
- Öffne Ordner auf SD-Karten und USB-Speichern. Verbinde dich mit Servern über SMB, SFTP, FTP oder WebDAV.

**Ordo PDF**

- Öffne das PDF auf Wunsch in einem eigenen Fenster. So kannst du zwischen der Rechnung und deiner Notiz wechseln.
- An der ersten Seite erkennst du das richtige Dokument. Hefte es an und lies dort weiter, wo du aufgehört hast.
- Suche im Text, kopiere eine Passage oder wechsle zu dunklen Seiten.

**Ordo Text**

- Schreibe Notizen, Listen und Code. Die Startseite zeigt den Anfang deiner Entwürfe. Ein Tipp bringt dich zurück zu der Zeile, an der du zuletzt geschrieben hast.
- Wähle Papierfarbe, Schriftgröße und Zeilenabstand.

**Ordo Bilder**

- Finde Fotos nach Datum oder Album. Schneide sie zu, passe Licht und Farben mit Kurven und HSL an oder probiere Looks und Effekte aus.
- Bearbeite einzelne Bereiche mit Pinsel oder Verlauf. Male über ein störendes Objekt, um es zu entfernen. Dafür brauchst du ein 64-Bit-Gerät und lädst beim ersten Mal ein Modell herunter.
- Übertrage die Einstellungen auf mehrere Fotos und exportiere Kopien. Die Originale bleiben erhalten.

**Ordo Musik**

- Erstelle Playlists, lies Liedtexte mit und bearbeite Titelinfos und Cover. Bei Hörbüchern merkt sich Ordo deine Stelle. Mit dem Einschlaftimer endet die Wiedergabe nach der gewählten Zeit.
- Stelle den Klang mit dem 10-Band-Equalizer ein. ReplayGain gleicht Lautstärkeunterschiede aus. Für 500 Kopfhörermodelle gibt es Korrekturprofile.
- Ab Android 14 kannst du Musik in hoher Auflösung über einen passenden USB-DAC hören.

**Ordo Video**

- Schau mit Untertiteln oder im Bild-in-Bild-Modus weiter. Beim Spulen zeigt ein Ring die Zielposition.
- Fehlt dem Gerät ein Decoder, kann Ordo DivX, MPEG-2, VC-1 und 10-Bit-HEVC selbst abspielen. Für Bildschirme ohne HDR kann Ordo HDR-Videos umrechnen.
- „Dialog freistellen plus“ hebt Stimmen hervor (optionaler Download, 8 MB).
- Streame Videos von Netzwerkfreigaben oder spiele sie auf dem Fernseher ab.

**Tresor und Sicherung**

- Öffne den verschlüsselten Tresor mit deiner Bildschirmsperre. Für eine ZIP-Sicherung des Tresors brauchst du ein Passwort.

**Optionale KI-Befehle**

- Schreibe auf Deutsch oder Englisch, welche Dateien Ordo verschieben, kopieren, in Unterordner sortieren oder in den Papierkorb legen soll.
- Prüfe den Vorschlag, bevor du bestätigst. Ein Tipp macht den Schritt rückgängig. Bei KI-Befehlen heißt Löschen immer Papierkorb.
- Die KI läuft auf dem Gerät. Sie braucht einen 64-Bit-Arm-Prozessor mit Armv8.2 und Dot Product, mindestens 8 GB RAM und je nach Modell rund 3 bis 5,7 GB freien Speicher für die Einrichtung. Der Download ist 1,2 bis 2,6 GB groß.

**Für Profis**

- Nutze den eingebauten FTP-Server, Root oder Shizuku. Ändere Linux-Rechte und erstelle symbolische Links.
<!-- /AUTO:features -->

</details>

## Datenschutz

**Keine Werbung, kein Tracking, keine Nutzungsanalyse.** Ordo schickt deine Dateien nicht an den Entwickler. Für lokale Dateiverwaltung und Medienwiedergabe brauchst du kein Cloud-Konto.

Netzwerkzugriffe gehören zu den Funktionen, die du auswählst: eigene Server, FTP-Server, Suche im lokalen Netz, TV-Wiedergabe und optionale KI-Modell-Downloads. Ein Sicherungsziel oder eine App, mit der du Dateien teilst, kann diese über ihren eigenen Dienst übertragen. „Adresse anzeigen“ fragt den Adressdienst deines Geräts nach den Koordinaten eines Fotos oder Videos. Beim Modell-Download sieht der Anbieter deine IP-Adresse; die Verarbeitung findet anschließend auf dem Gerät statt.

Tresorschlüssel bleiben im Android Keystore. App-Daten sind von Androids Cloud-Sicherung und Geräteübertragung ausgeschlossen. Der eingebaute FTP-Server startet mit Passwortschutz und rein lesendem Zugriff; FTP überträgt unverschlüsselt, nutze deshalb ein vertrauenswürdiges Netz.

Öffnest du eine Datei vom Gerät oder einem Server in einer anderen App, kann diese Änderungen am Original speichern, sofern der Speicher das zulässt. Temporäre Kopien, auch aus Archiven, kann die andere App nur lesen. Freistellen, Entfernen von Objekten und Vergrößern sind Schritte derselben Bearbeitung. Beim Speichern einer Kopie verwendet Ordo deine aktuelle Einstellung für Standort und Kameradaten. Sperrst du den Tresor, schließen sich seine Betrachter. Eine bereits gestartete Wiederherstellung läuft weiter. Wo Android es unterstützt, aktualisiert Ordo angeheftete Verknüpfungen auf die wiederhergestellten Dateien. Für eine Sicherung mit Tresor musst du dich vor der Zielauswahl ausweisen.

Beim Verschieben in den Tresor bereinigt Ordo Verlauf, Wiedergabelisten und Vorschauen nach jeweils 20 verschobenen Dateien und bei längeren Vorgängen auch zwischendurch. Bei Abschluss oder Abbruch räumt Ordo die restlichen Einträge der bereits verschobenen Dateien auf. Wird Ordo beim Verschieben in den Tresor beendet, entfernt es beim nächsten Start noch ausstehende Einträge aus dem Wiedergabeverlauf, aus Wiedergabelisten und aus dem Speicher für Vorschaubilder.

Wenn du eine Untertiteldatei in den Tresor verschiebst oder endgültig löschst, hebt Ordo die Auswahl auch im laufenden Video auf.

Ordo verschlüsselt gespeicherte FTP-Passwörter mit dem Android Keystore und kennzeichnet kopierte Passwörter als vertraulich. Wenn du Absturzberichte abschaltest, verwirft Ordo ausstehende Berichte und speichert keine neuen.

[Datenschutzerklärung](https://beko2210.github.io/ordo/datenschutz.html) · [Impressum](https://beko2210.github.io/ordo/impressum.html) · [Berechtigungen](docs/PLAY-BERECHTIGUNGEN.md) · [Sicherheitsproblem melden](SECURITY.md)

## KI auf dem Gerät

### Auftrag schreiben. Vorschau prüfen. Bestätigen.

Schreibe einen Auftrag auf Deutsch oder Englisch, etwa **„Verschiebe alle MP3s aus Download nach Music.“** Ordo kann Dateien **verschieben**, **kopieren**, in Unterordner **aufräumen** oder in den **Papierkorb** legen. Es kann Dateien auch **finden und zeigen** („Zeig mir die PDFs von letzter Woche“) und fragt nach, wenn ein Auftrag unklar ist. Es prüft die vorgeschlagene Aktion und zeigt eine Vorschau, bevor du bestätigst. Du kannst die vollständige Dateiliste ansehen und die Aktion anschließend rückgängig machen.

<!-- generated:interface-languages -->
Ordo bietet 36 Sprachvarianten. Befehle kannst du auf Deutsch oder Englisch schreiben. In den maschinell übersetzten Oberflächen bleiben die Beispielbefehle auf Englisch.

Das Sprachmodell läuft lokal mit [llama.cpp](https://github.com/ggml-org/llama.cpp). Befehle und Dateinamen werden auf dem Gerät verarbeitet. Vorhandene Dateien werden nicht überschrieben; geschützte Ordner werden geprüft, und bei unklaren Ordnernamen fragt Ordo nach. Im Befehl genannte Unterordnerpfade, auch `/Download/…`, `sdcard/…` und `Interner Speicher/…`, werden unterhalb des internen Speichers aufgelöst. Prüfe die Vorschau: Das Modell kann sich irren.

Bei gleichnamigen Ordnern hat der oberste Vorrang. In „Fotos aus Reisefotos“ ist `Reisefotos` der Ordner. Auch Bilder ohne „Reise“ im Namen werden ausgewählt.

<p align="center">
  <img src="docs/screenshots/de/pairs/ai.webp" width="49%" alt="Lokaler KI-Befehl zur Prüfung bereit, neu und klassisch">
  <img src="docs/media/clips/de-new-ai-command.webp" width="24%" alt="Befehl, Vorschau, Verschieben und Rückgängig als kurzer Film">
</p>

| KI-Befehle einrichten | Voraussetzung |
| --- | --- |
| Modell | Qwen3.5-4B, 4 Bit (Q4_0), Apache-2.0; auf Handys mit weniger als 10 GB RAM Qwen3.5-2B mit Ordos eigenem Training, Apache-2.0 |
| Download | rund 2,6 GB, beim kleineren Modell rund 1,2 GB, bei der Einrichtung; feste Modellrevision und SHA-256-Prüfung |
| Gerät | 64-Bit-Arm mit Armv8.2-Dot-Product-Unterstützung; mindestens 8 GB RAM, wie auf der Verpackung |
| Platz bei der Einrichtung | rund 5,7 GB (kleineres Modell: 3,0 GB) für Download, geprüfte private Kopie und Reserve |
| Nach der Einrichtung | Modell plus Reserve: rund 3,1 GB freier Speicher als Platzbedarf (kleineres Modell: 1,7 GB); der vorübergehende Download wird entfernt |
| Tempo | **Turbo**, **Ausgewogen** oder **Sanft** unter Einstellungen › KI-Assistent |

KI-Befehle sind optional und funktionieren nach der Einrichtung offline. Im KI-Blatt brechen lange Befehle vor dem Sendepfeil um. Du kannst das Modell dort auch wieder entfernen. [Befehle, Voraussetzungen und Tests im Detail](docs/KI-BEFEHLE.md).

Auch der Bildeditor bietet lokale KI: Motiv freistellen, Objekte entfernen und ×4 hochskalieren auf 64-Bit-Geräten. Diese Werkzeuge laden beim ersten Einsatz eigene Modelle. Beim Wechsel der Auswahlwerkzeuge bleibt das Foto gleich groß. Mit − und + stellst du den Pinsel ein. Im klassischen Editor findest du Qualität und Modellverwaltung über die Info-Taste. Auch bei KI-Befehlen öffnet sie die ausführliche Erklärung. Nach einem KI-Schritt erstellt „Speichern“ sofort eine Kopie und zeigt Vorschau, Name und Ordner. Du kannst die Kopie teilen, zur bisherigen Stelle in der Liste zurückkehren oder die Kopie ansehen. [Details zur Bild-KI](docs/BILDER-BEARBEITUNG.md).

## Installation

Ordo gibt es bei **[Google Play](https://play.google.com/store/apps/details?id=com.beko2210.ordo)**. Die Versionshistorie steht in den [GitHub-Releases](https://github.com/BEKO2210/ordo/releases).

Die App unterstützt **Android 7.0 und neuer**. Die höheren Hardwareanforderungen oben gelten für KI-Befehle. Erlaube bei der Einrichtung den Dateizugriff, damit Ordo den gemeinsamen Speicher verwalten kann; weitere Speicherorte wählst du bei Bedarf aus.

## Fragen, Wünsche, Ideen

Frag, schlag etwas vor oder zeig, wie du Ordo benutzt: in den [Diskussionen](https://github.com/BEKO2210/ordo/discussions). Technikwissen brauchst du nicht, und du kannst gern auf Deutsch schreiben. Was noch offen ist, steht [in einer Liste](https://github.com/BEKO2210/ordo/discussions/612). Fehler gehören in die [Issues](https://github.com/BEKO2210/ordo/issues).

## Was in Ordo neu ist

Ordo begann am 14. November 2026 als Fork von [Material Files](https://github.com/zhanghai/MaterialFiles) von Hai Zhang. Dessen Server-, Archiv- und Speicherzugriff trägt die App bis heute. Musik, Video, Bild-Editor, KI-Assistent, Speicheranalyse, Tresor und Sicherung entstanden für Ordo.

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/media/origin-de-dark.svg">
  <img src="docs/media/origin-de-light.svg" width="680" alt="Anteil neuer Code je Bereich: KI-Assistent, Musik und Video 98 %, Bilder 95 %, Start, Analyse und Apps 94 %, Tresor, Sicherung und Papierkorb 91 %, Einstellungen 47 %, Dateien 33 %, Grundlagen 29 %, Server, Archive und Speicher 10 %">
</picture>

<sub>App-Code in Kotlin und Java, Zeile für Zeile mit `git blame` gemessen; verschobene und kopierte Zeilen zählen als Original, geänderte als neu ([Skript](utils/readme/origin.py)).</sub>

## Für Entwickler

[Der Quellcode als Graph](https://beko2210.github.io/ordo/graph.html), jeden Tag geprüft.

Ordo baut auf [Material Files](https://github.com/zhanghai/MaterialFiles) auf. Einstiegspunkte sind die [Architektur](docs/ARCHITECTURE.md), [Beitragsregeln](AGENTS.md) und die [generierte Roadmap](docs/ROADMAP.md). Die Roadmap beschreibt zukünftige Arbeit getrennt von den hier verfügbaren Funktionen.

Zum Bauen brauchst du **JDK 21** und das **Android SDK**. Die nativen Bibliotheken nutzen die in Gradle festgelegten NDK- und CMake-Versionen; llama.cpp ist ein Git-Submodul.

```sh
git clone --recurse-submodules https://github.com/BEKO2210/ordo.git
cd ordo
./gradlew assembleDebug
./gradlew testDebugUnitTest
```

Die APKs liegen unter `app/build/outputs/apk/`. `versionName` und der Standard-`versionCode` stehen in [`app/build.gradle`](app/build.gradle); die Play-CI kann `versionCodeOverride` übergeben ([Release-Ablauf](docs/PLAY-AUTO-UPLOAD.md)).

Änderungen am App-Verhalten aktualisieren auch README und passende Dokumentation. Neue Logik bekommt Unit-Tests; `DocsConsistencyTest` gleicht dokumentiertes Modell, Voraussetzungen, Aktionen, Einstellungen, Bilder und Version mit dem Code ab. Gerätetests sind in [e2e/README.md](e2e/README.md) dokumentiert.

<details>
<summary>Generiertes Testverzeichnis</summary>

<!-- AUTO:tests -->
Gerätetests: 119 Skripte in [`e2e/`](e2e/README.md), gestartet mit `e2e/run.sh`: 18 nur lesend (`first-run`, `smoke`, `settings-visual`, `settings-search`, `category-search`, `back-navigation`, `bars-replay`, `home-header`, `header-position`, `home-pull`, `drawer`, `selection-more`, `tablet-landscape`, `analysis`, `ai-show-guard`, `ai-sheet-handle`, `documents-provider`, `a11y-scan`) und 101 weitere mit `--write` (`stress-delete`, `backup-restore`, `copy-unreadable`, `home-auto-refresh`, `recent-delete`, `audio-player`, `cast`, `klang`, `volume-boost`, `klang-landscape`, `klang-stress`, `music-formats`, `image-formats`, `music-library`, `mini-player-home`, `play-selection`, `launcher-icons`, `icon-colors`, `ai-show`, `pick-file`, `no-midword-breaks`, `player-seek`, `player-stage2`, `video-player`, `video-network`, `video-sound`, `video-dialog-isolate`, `video-subtitles`, `video-background`, `video-library`, `video-seek`, `video-picture`, `video-picture-adjust`, `video-detailplus`, `video-menus`, `sheets-polish`, `copy-replace`, `ftp-server-fd`, `ftp-doze`, `ftp-aborted-move`, `video-notification`, `ftp-server-defaults`, `backup-self-include`, `vault-secure-flag`, `text-editor-atomic-save`, `back-from-quick-access`, `trash-alias`, `delete-permanent-setting`, `trash-empty`, `trash-retention`, `delete-permanent-list`, `extract-open-with`, `folder-color`, `hide-items`, `storage-remove`, `image-viewer`, `vault-no-plaintext`, `video-crawl`, `music-audiobook-position`, `video-back-window`, `move-cut-paste`, `move-to-picker`, `move-folder-tree`, `move-conflict`, `move-cancel`, `rename-file`, `rename-batch`, `keep-place`, `create-new`, `link-files`, `sort-view`, `grid-name-ellipsis`, `vault-roundtrip`, `archive-roundtrip`, `archive-extract-full`, `copy-full`, `restore-full`, `player-delete`, `apps-overview`, `open-apk-file`, `file-properties`, `text-editor-foreign-path`, `text-editor-new`, `provider-confinement`, `share-open-with`, `trash-double-tap`, `archive-name`, `file-row-overflow`, `visual-tour`, `file-list-toolbar`, `analysis-menu`, `edit-travels`, `settings-files`, `image-editor`, `image-viewer-actions`, `pdf-viewer`, `gallery-app`, `text-app`, `audio-controls`, `video-controls`, `video-media-keys`). Unit-Tests: 5849 Tests in 770 Testklassen in `app/src/test`.
<!-- /AUTO:tests -->

</details>

### Danksagung und Lizenz

Fotos und Filme in den Bildern dieser Seite: [Nachweise](docs/screenshots/CREDITS.md).

Danke an Hai Zhang und die Mitwirkenden von [Material Files](https://github.com/zhanghai/MaterialFiles) für die Grundlage bei Dateisystemen, Archiven und Servern. Ordo verwendet außerdem [llama.cpp](https://github.com/ggml-org/llama.cpp), [Qwen3.5](https://huggingface.co/Qwen), [DeepFilterNet](https://github.com/Rikorose/DeepFilterNet), [PDFium](https://pdfium.googlesource.com/pdfium/), [Tink](https://github.com/tink-crypto/tink-java), [BlurView](https://github.com/Dimezis/BlurView) und Googles [Material Symbols](https://github.com/google/material-design-icons).

**[GPL-3.0-or-later](LICENSE)** · Copyright © 2018 Hai Zhang · Copyright © 2026 Belkis Aslani.

[Wer Ordo macht](https://beko2210.github.io/ordo/ueber.html)

## Star History

<a href="https://star-history.com/#BEKO2210/ordo&Date"><picture><source media="(prefers-color-scheme: dark)" srcset="https://api.star-history.com/svg?repos=BEKO2210/ordo&type=Date&theme=dark"><img alt="Star History Chart" src="https://api.star-history.com/svg?repos=BEKO2210/ordo&type=Date"></picture></a>

Wenn Ordo dir hilft, gib dem Repository einen Stern — so finden es auch andere leichter.
