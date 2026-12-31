# Ordo – Maßsystem: der Goldene Schnitt

Stand: 17.11.2026, Vorgabe von Belkis: „Der goldene Schnitt soll sich über alles ziehen – ganz Ordo.“

Ordo misst alle eigenen Abstände, Größen, Proportionen und Rundungen mit dem Goldenen Schnitt φ ≈ 1,618. Praktisch
heißt das: die Fibonacci-Reihe in dp, in der jeder Schritt etwa das φ-fache des vorigen ist. Die Werte stehen als
Ressourcen in `app/src/main/res/values/dimens_phi.xml`; Layouts nutzen nur diese, keine freien Zahlen.

## Die Reihe

| Ressource | dp | Rolle |
|---|---|---|
| `phi_3` | 3 | Haarabstände (Indikator unter einem Knopf) |
| `phi_5` / `space_related` | 5 | Zusammengehöriges: Symbol und Beschriftung, Titel und Info-Text |
| `phi_8` / `space_item` | 8 | Zeilen und Bedienelemente einer Gruppe |
| `phi_13` / `space_card_v` | 13 | Innenabstand von Karten senkrecht |
| `phi_21` / `space_card_h`, `space_gutter` | 21 | Innenabstand waagrecht, Abstand zwischen Karten, Bildschirmrand im neuen Design |
| `classic_gutter` | 16 | Bildschirmrand im klassischen Design; Layouts nehmen `?ordoGutter`, das den des gewählten Designs liefert |
| `phi_34` / `space_section` | 34 | Abstand zwischen Abschnitten; Symbolfeld einer Zeile |
| `phi_55` | 55 | Mindesthöhe einer Zeile, Kachelhöhe |
| `phi_89` | 89 | Kachelbreite, Mindesthöhe einer Karte |
| `phi_144` … `phi_987` | 144–987 | große Flächen; `phi_610` = Inhaltsbreite auf großen Bildschirmen (377 × φ), `phi_987` = größte Breite des Klang-Blatts auf Tablets |

Rundungen: 8 · 13 · 21 · 34 dp (klein, mittel, groß, sehr groß).

## Proportionen

- Kacheln, Vorschaubilder und Bühnen (z. B. die Equalizer-Bühne) haben das Seitenverhältnis φ : 1.
- Zweispaltige Ansichten auf Tablets teilen 61,8 % : 38,2 % (Hauptinhalt : Nebeninhalt), nicht 50 : 50.
- Eine Karte, die neben einer zweiten steht, ist entweder gleich breit (Raster) oder φ-mal so breit – nie beliebig.

## Schrift

Die Schriftgrößen bleiben die von Material 3 (12, 14, 16, 22, 24, 28 sp …): Nutzer stellen sie in Android größer,
und die Barrierefreiheit hängt an diesen Stufen. Ihr Verhältnis zueinander liegt nahe √φ ≈ 1,27 (12 → 16 → 22 → 28).
In jeder Zeile gibt es genau zwei Ebenen: Titel 16 sp (bodyLarge), Info-Text 12 sp (bodySmall, gedämpfte Farbe)
direkt darunter, höchstens zwei Zeilen, nie unter einem Bedienelement. Silbentrennung ist aus; ein Wort wird nie geteilt.

Beim ersten Umbruch berücksichtigt `MultilineTextInputLayout` die gemessene Breite des Endsymbols.
Das gilt für den Sendepfeil im KI-Blatt, die Dateiauswahl beim privaten SFTP-Schlüssel und den
Auswahlpfeil bei schreibgeschützten Feldern wie dem Lesezeichenpfad.

Kurze Anleitungen stehen bei normaler Schrift in einer Zeile. Bei größerer Schrift dürfen sie umbrechen.
Im klassischen Bildeditor, bei KI-Befehlen, beim Anpassen der Startseite und bei der Wahl anderer Apps öffnet
die Info-Taste zusätzliche Erklärungen. TalkBack kann diese direkt am Hinweis vorlesen. Unter kurzen Listen mit
Speicherorten oder Lesezeichen steht im neuen Design eine Kurzfassung. Leere Listen behalten ihre Beispiele.
Warnungen vor Datenverlust und Hinweise zum Datenschutz stehen weiterhin bei der jeweiligen Entscheidung.

## Titelleisten in beiden Designs

Zurück und das ⋮-Menü haben denselben Abstand zum jeweiligen Rand wie in der Dateiliste.
Der Toolbar-Stil zentriert die Aktionen im Bereich unter der Statusleiste. Bei beschrifteten
Auswahlknöpfen zählt die Mitte von Symbol und Wort zusammen. Die Tippfläche bleibt dabei stehen.
Im neuen Design teilen sich beschriftete Aktionen eine deckende Fläche. Das Symbol steht neben dem Wort.
Im PDF-Leser stehen Zurück, Dateiname und Seitenangabe auf einer Linie. Die vier Werkzeuge unten haben
gleich viel Platz. Ihre Wörter stehen mittig unter den Symbolen auf einer gemeinsamen Grundlinie.
Im klassischen Design bleibt die Seitenangabe unter dem Namen. Ein Tipp auf die Seitenangabe öffnet
die Seitenauswahl. TalkBack liest die vollständige Angabe vor.

`ToolbarGeometryTest` prüft die gezeichneten Inhalte, die Tippflächen und die Ränder in beiden
Designs mit Robolectric. Er gleicht die gemessenen Leisten mit den XML-Layouts ab und prüft, welche
Aktionen auf der Leiste selbst sichtbar sind.

### Direkt erreichbare Aktionen in 1.5.1 und 1.6.0

Vergleich vom 30.12.2026 mit `ToolbarGeometryTest` und Robolectric (native Grafik, Deutsch).
Die Leisten und Menüs aus `0b4762a48` wurden zum Vergleich mit demselben Messverfahren geladen.
Geprüft wurden beide Designs bei **360 × 740 dp**, **412 × 915 dp** und auf dem
**Tablet mit 1280 × 800 dp**, jeweils mit 100 und 130 Prozent Schriftgröße.
Die Tabelle gilt für beide Versionen und alle drei Breiten, soweit nichts anderes angegeben ist.
Zurück, Schließen und das allgemeine ⋮ sind nicht einzeln aufgeführt. Die Einträge bezeichnen
die vorhandenen Knöpfe, auch wenn sie erst nach einer Änderung aktiv werden.

| Leiste oder Zustand | Klassisch | Neues Design |
| --- | --- | --- |
| Startseite | Seitenmenü, Assistent, Mehr | ebenso |
| Dateiliste | Suche, Anzeigen und Sortieren | Suche |
| Dateiauswahl oben | keine weitere Aktion | Alle auswählen |
| Dateiauswahl unten | Verschieben, Kopieren, Teilen, Löschen, Mehr | ebenso |
| Dateidialog und Einfügen | je nach Auftrag Auswählen, Speichern oder Hierher verschieben | ebenso |
| Apps | Suche | ebenso |
| Einstellungen | Suche und Mehr mit „Ordo öffnen“, bei PDF und Text nur Suche | ebenso |
| Startseite von Ordo PDF und Ordo Text | Suche, Mehr | ebenso |
| Speicheranalyse | im Ordner Öffnen, bei Auswahl Löschen | ebenso |
| Papierkorb mit Inhalt | keine weitere Aktion | Auswählen |
| Entsperrter Tresor | Tresor sperren | ebenso |
| Auswahl im Papierkorb oder Tresor | Wiederherstellen, Endgültig löschen | ebenso |
| Galerie | Suche, Mehr | ebenso, Auswählen steht unter Mehr |
| Bildbetrachter oben | Mehr | ebenso |
| Galerieauswahl oben | Suche | Alle auswählen |
| Galerieauswahl unten | Teilen, Löschen, Mehr | Teilen, Verschieben, Löschen |
| Bildbetrachter unten | Teilen, Löschen | Teilen, Info, Löschen |
| Bildeditor | Rückgängig, Wiederholen, Als Kopie exportieren, Speichern. Bei 412 dp und auf dem Tablet auch Vergleichen | Rückgängig, Wiederholen, Speichern, Mehr |
| Bildwerkzeuge | auf dem Handy zwölf Werkzeuge in der verschiebbaren Reihe | ebenso, im geöffneten Werkzeug Abbrechen, Fertig und Mehr |
| PDF | Suche, Dunkel, Mehr | Seite, Suchen, Dunkel, Mehr |
| Texteditor bei bearbeitbarer Datei | Speichern | Speichern bei Änderungen |
| Textsuche und ab 1.6.0 PDF-Suche | voriger Treffer, nächster Treffer, Schließen | ebenso |
| Musikbibliothek | Suche, Mehr, auf Albumseiten zusätzlich Alle bearbeiten, bei eigenen Wiedergabelisten Liste löschen | ebenso |
| Musikauswahl ohne Warteschlange | Zur Wiedergabeliste, ab 1.6.0 zusätzlich Abspielen | ebenso |
| Musikauswahl mit Warteschlange | Als Nächstes spielen, Zur Warteschlange, Zur Wiedergabeliste, ab 1.6.0 zusätzlich Abspielen | ebenso |
| Musikinformationen | Speichern | ebenso |
| Musikplayer | Fernseher, Ausgabegerät, Klang, bei lokaler Datei auch Favorit, Mehr | oben Mehr, unten Klang, Warteschlange, Fernseher |
| Videobibliothek | Suche, Mehr | ebenso |
| Videoauswahl | Abspielen, Teilen, auf dem Tablet zusätzlich Papierkorb | ebenso |
| Videoplayer oben | Fernseher, Untertitel, Mehr | ebenso |
| Videowerkzeuge | Tempo, Bildgröße, Wiederholen, Sperren, auf dem Handy Drehen, außerdem Zurück und Weiter | Tempo, Bildgröße, Wiederholen, Sperren, auf dem Handy Drehen |

Ohne weitere Direktaktion blieben in den untersuchten Zuständen die Kopfzeilen von Info,
Sicherung, Lesezeichen, Standardordnern, Speicherorten, Serversuche und Serverformularen
(SMB, WebDAV, FTP, SFTP), FTP-Server, Rechtlichem und Bildbetrachter sowie dem gesperrten Tresor.
Für Markdown ersetzt in Ordo Text der Umschalter „Text | Formatiert“ die bisherige Vorschau.
Er steht auf dem Handy unter dem Titel und auf dem Tablet daneben.

Die Musikauswahl verwendet den Platz zwischen Schließen und ⋮. Bei Platzmangel steht dort
nur die Anzahl, TalkBack liest weiterhin „2 ausgewählt“ vor. Im neuen Design bei 320 dp
und vorhandener Warteschlange bleibt „Zur Wiedergabeliste“ über ⋮ erreichbar.

## Das neue Design (1.3.0)

Umschaltbar unter Einstellungen > Aussehen > Design; „Klassisch“ bleibt schlicht und so angeordnet wie bis 1.2.3: Rand
16 dp, Namen ab 72 dp unter dem Titel, Ordner flach in der Akzentfarbe (hintere Lasche voll, Front 75 %). Neuer Code fragt `Settings.isNewDesign` und lässt den klassischen Weg unberührt. Bausteine in `design/`:

- **Gleich groß und symmetrisch.** Kacheln einer Gruppe haben eine Größe, jede Reihe ist voll (`homeGoldenColumns`),
  der Inhalt steht auf der Mittelachse, links und rechts bleibt gleich viel Rand.
- **Farbe je Dateiart** (`Kind`): ein heller Ton oben fließt in einen tiefen, auf dem weiße Schrift 4,5 : 1 hat
  (`KindTileTest`). Dieselbe Farbe auf der Startseite, in der Dateiliste und im Speicherbalken.
- **Farbwelten** (`ColourWorld`): eine Nummer aus dem Katalog von Combo Studio (`ComboCatalogue`, dieselben Paare wie auf
  der Webseite) gibt fünf Töne und den Akzent. Helligkeit und Sättigung setzt Ordo selbst, die Farbtöne meiden Oliv und
  Senf (`ColourWorldTest`). Neue Regeln dort immer an einem Bogen mit vielen Nummern ansehen.
- **Titelschrift** `font/ordo_display`: Roboto Flex, breit und fett, OFL 1.1, nur für Titel.
- **Blätter von unten** statt Klappmenüs (`FileActionSheet`, `ViewSortSheet`), gebaut aus den vorhandenen Menüs, damit
  keine Aktion fehlt.
  Auch die Apps-Liste nutzt `FileActionSheet`: oben App-Symbol, Name und Paketname, darunter Öffnen, App-Info,
  APK sichern und Deinstallieren mit vorhandenen Symbolen. Öffnen bleibt ohne Start-Intent verborgen, Deinstallieren
  bei System-Apps. Beide Designs verwenden denselben Aktionshandler; das klassische Textmenü bleibt unverändert.
  Nur die Symbolzuordnung ist für Apps austauschbar (`actionIcon`); Anordnung und Symbole des Dateimenüs bleiben gleich.
  Die gemeinsamen Zeilen haben laut XML mindestens 51 dp Höhe, Text als zugänglichen Namen und dekorative Symbole;
  Farben folgen dem hellen oder dunklen Theme. Wie das Dateiblatt schließt sich das App-Blatt beim Zerstören der
  Activity, auch beim Drehen, und lässt sich auf der neuen Seite wieder öffnen.
- **Cover aus dem Titel** (`TitleCoverDrawable`) für Musik ohne Bild.
- **Seiten aus Zeilen und Karten** (`design/Page.kt`, `values/design_pages.xml`): Einstellungen, Speicheranalyse, Papierkorb,
  Tresor, Sicherung, Apps, Server und die kleinen Seiten sind eine `PageActivity`. Sie stehen auf einem neutralen Grund
  (hell #F2F3F6, dunkel #0E0F11, Nachtmodus „schwarz“ bleibt schwarz), Karten liegen eine Stufe darüber, ohne Rahmen und
  Schatten. `dressPage` setzt die Überschrift, die runden Knöpfe und die weichen Kanten oben und unten.
  - Titel, Überschriften und Karten beginnen auf einer Linie: `page_margin`, 16 dp, ab 600 dp Breite 24 dp.
  - `CardGroups` legt zusammengehörige Zeilen einer Liste auf eine Karte, feine Linien beginnen dort, wo der Text beginnt.
    `dressForm` tut dasselbe für Seiten, die im XML aus Karten bestehen, `dressRow` für Datei-Zeilen.
  - Eine Zeile: Titel 16 sp, Wert oder Erklärung 14 sp gedämpft. Bunte runde Zeichen (`setOrbSign`) nur, wo die Farbe die Sache
    benennt (Einstellungsbereiche, Dateiarten); sonst einfarbige Symbole.
  - Leisten über einer Liste (`floatingBar`) sind deckend, nichts scheint durch.
- **Tablets** (ab 600 dp kleinster Breite, `values-sw600dp`): alles eine Stufe größer statt eines Handys in der Mitte. Zeilen 18/16 sp,
  Überschriften 22 sp, Zeichen 48 dp, Dateibilder und Kacheln 1,25-fach, Videokarten ab 280 dp. Karten stehen ab 840 dp zu zweit, ab 1200 dp
  zu dritt nebeneinander (`pageColumns`), und jede Reihe ist voll (`pageCardSpan`). Hat eine Seite der Einstellungen mehrere Abschnitte,
  stehen diese als ganze Karten nebeneinander (`SectionColumns`).
  Bedienelemente bleiben beisammen (Mini-Player 640 dp, Videoleiste höchstens 960 dp und nie breiter als der Film).
- **Auswählen**: Kästchen stehen in Listen (Papierkorb, Tresor) nur beim Auswählen. „Auswählen“, langes Drücken oder im Papierkorb ein Tipp
  beginnt damit; Zurück beendet zuerst die Auswahl.
- **Seitenmenü**: über jeder Gruppe steht klein, was sie ist (`NavigationItem.groupTitleRes`), statt einer Linie.
- **Ordo Text** (der Texteditor): Suchen und Ersetzen steht oben auf dem Blatt, ab 600 dp Breite in halb so vielen Zeilen; unten eine Leiste mit
  Rückgängig, Wiederholen, Einrücken und Zeichen, die auf der Tastatur fehlen (Tasten 48 dp). Unter 480 dp Höhe entfällt sie, Rückgängig und Wiederholen
  stehen dann unter den drei Punkten. Auf breiten Schirmen steht die Leiste mittig und zeigt nur ganze Tasten. Das Blatt nimmt die ganze Breite ein;
  Text und Knöpfe beginnen erst hinter dem Bereich der Zurück-Geste (`systemGestures`, Text plus 13 dp), nur die Zeilennummern liegen darin.
  Bei Markdown steht ein Auge für die Vorschau in der Kopfleiste (dort ein Stift zurück zum Text; unter 360 dp Breite unter den drei Punkten); ab 600 dp Breite gibt es unter den drei Punkten
  beides nebeneinander. Fett, Überschrift, Liste, Aufgabe, Link und Tabelle stehen dann vorn in der Leiste. In der Vorschau hakt ein Tipp auf die Zeile
  eine Aufgabe ab (48 dp hoch).
  Code hat sechs Farben (Schlüsselwort, Zeichenkette, Zahl, Kommentar, Art, Name), zur Akzentfarbe hin gezogen und so weit aufgehellt oder
  abgedunkelt, dass sie auf dem Papier mindestens 4,5:1 erreichen (`CodeColors.kt`).
  Der Text liegt auf einem Blatt, unter dem Dateinamen steht „Gespeichert“ oder „Nicht gespeichert“, „Speichern“ steht als
  gefülltes Wort daneben, sobald es etwas zu speichern gibt, sonst unter den drei Punkten.
- **Fenster** (`ThemeOverlay.Ordo.NewDesign.Windows`): Dialoge, Blätter und Menüs liegen überall auf derselben neutralen Fläche.
  Die Hauptaktion ist eine Pille, der Ausweg steht als Text daneben; Löschen für immer ist rot.
- **Neutraler Grund unter Fotos** (`design/FloatingGlass.kt`): `neutralBackdrop` für die Fläche, eine Stufe heller Leisten, noch
  eine Stufe Knöpfe und das Gewählte einer Leiste. Farbe trägt nur einen Zustand: Violett für Ausgewähltes, Rot fürs Löschen.
- **Schwebendes Glas** (`floatAsGlass`): Schalter und Aktionsleisten liegen als runde Leiste über dem Inhalt, dahinter blendet
  er weich aus. Jede Aktion trägt ein Wort; nur Zurück, Suche, Mehr und Schließen kommen ohne aus.
- **Ordo Bilder als Mosaik** (`gallery/GalleryLayout.kt`): Bilder von Rand zu Rand mit 2 dp Fuge, das erste eines Tages groß, jede
  Reihe voll; der Tag bleibt als Überschrift oben stehen.
- **Erster Start** (`home/tour`): fünf Schritte in beiden Stilen. `TourFlow` legt die Reihenfolge fest, die Szenen der Bühne
  (`StageScene`) sind Funktionen der Zeit und zeigen ohne Animationen ihr Endbild, die Vorschau (`HomePreview`) besteht aus
  den Layouts der Startseite. Die Fotos darin malt `Scenery`; die App liefert keine Bilder mit.
- **Der Ordner** (`FolderDrawable`) ist Ordos Zeichen: hinteres Blatt mit Reiter, vorderes Blatt etwas tiefer, Licht von oben,
  feine Kante, weicher Schatten innerhalb der eigenen Fläche. Gezeichnet aus Pfaden (100 Einheiten breit), kein Bild, daher
  in jeder Größe scharf; alle Ordner einer Farbe teilen sich die Farben (`FolderLook`). Grundfarbe ist ein ruhiges Blauviolett
  (`FolderLook.ORDO`); die eigene Ordnerfarbe, eine Farbwelt oder ein selbst gewählter Akzent färben ihn. Ordner, die jedes
  Handy hat (Download, DCIM, Music …), tragen ab 32 dp Breite ein geprägtes Zeichen (`folderSign`). Liste, Raster, Startseite,
  Analyse, Sicherung, Papierkorb, Lesezeichen und Auswahlfenster nehmen ihn alle über `bindFolderIcon`.
- **Bilder im Ordner**: Aus lokalen Ordnern schauen bis zu drei Bilder (unter 64 dp Breite eines), Videos oder Song-Cover heraus (`FolderContents`,
  `FolderPeekFetcher`). Gelesen wird im Hintergrund, zwei Ordner zugleich, einmal je Änderung des Ordners; verlässt die Zeile den
  Schirm, hört das Laden auf. Nie für Ordner mit `.nomedia`, versteckte Dateien, Server, Archive und Ordos eigene Daten.
- **Dateien ohne Bild** sind Seiten mit umgeknickter Ecke in der Farbe ihrer Art und mit ihrer kurzen Endung
  (`FilePageDrawable`), ab 44 dp auf einer ruhigen Kachel, so groß wie ein Foto; ohne kurze Endung steht dort das Zeichen der
  Art.
- **Akzent**: Solange niemand eine andere Farbe wählt, ist das Blauviolett der Ordner der Akzent des neuen Designs
  (`ThemeOverlay.Ordo.Accent.Folder` statt Aurora, `AccentContrastTest`).

## Grenzen

- Fremde Bausteine (Android-Systemdialoge, Material-Standardzeilen der Einstellungen) behalten ihre Maße, solange sie
  nicht durch eigene ersetzt werden.
- Edge-to-edge: Kopfzeilen wachsen um den oberen Statusleisten-/Ausschnitt-Inset. Scrollende Inhalte behalten ihren
  vorhandenen unteren Innenabstand und addieren den Navigationsleisten-Inset bei `clipToPadding=false`; schwebende
  Aktionen addieren denselben Inset zu ihrem vorhandenen unteren Rand. Flächige Inhalte wie PDF-Seiten bleiben an
  den seitlichen Bildschirmkanten und bekommen dort keinen pauschalen Root-Inset.
- Tippflächen bleiben mindestens 48 dp, auch wenn das sichtbare Element auf der Reihe 34 dp groß ist. `TouchTargetTest`
  prüft jedes Layout: Taste, Schalter, Häkchen, Chip oder klickbare Ansicht unter 48 dp braucht `minWidth`/`minHeight`
  von 48 dp (0 dp mit Gewicht ausgenommen).
- Nie nur Text: Aktionstasten tragen ein Material-Symbol (Rounded, `utils/material-symbols.py`), z. B. „Ansehen“ (Auge),
  „Löschen“ (Papierkorb), „Zugriff erlauben“ (offenes Schloss), „Zurücksetzen“ (Pfeil im Kreis).
- Zuletzt verwendete Dateien: Name einzeilig; ist er länger, endet er mit „…“, nie mitten im Wort
  umbrochen. Langes Drücken (auch als benannte TalkBack-Aktion) öffnet das Dateimenü mit „Im Ordner zeigen“,
  Öffnen mit, Teilen, Kopieren, Verschieben, Umbenennen, der vorhandenen Löschbestätigung und Eigenschaften.
  „Im Ordner zeigen“ öffnet die normale Dateiliste, scrollt zur Datei und wählt sie aus.

## Umstellung, Bildschirm für Bildschirm

1. Musik-Player und Klang-Blatt
2. Startseite
3. Einstellungen (eigene Zeilen, Auswahl-Dialoge)
4. KI-Blatt
5. Dateiliste und Seitenmenü
6. Speicheranalyse, Tresor, Sicherung

Jeder Schritt: Abstände auf die Reihe umstellen, auf Telefon (412 dp) und Tablet hochkant und quer messen
(Symbol-Text-Versatz, Kanten), die automatischen Prüfungen laufen lassen, Bilder vorher/nachher.

### Startseite (umgestellt)

- **Mehr** steht neben den Punkten, wenn der Suchhinweis und das Wort zusammen Platz haben. Der Knopf öffnet
  in beiden Designs das gemeinsame Blatt (`LibrarySheet`). Die Gruppen heißen **Startseite**, **Zuletzt verwendet**,
  **Aussehen** und **Ordo**. Die beiden Schalter wirken sofort. Die Bildkarten zeigen die gewählte Ansicht mit
  einem Häkchen. Im neuen Design zeigt eine Miniatur unter **Aussehen** die aktuelle Farbwelt.
  `HomeSheetTest` vergleicht die verfügbaren Aktionen mit dem früheren Menü samt Untermenü.
- Abstände, Größen und Rundungen der Startseite nehmen nur noch die φ-Reihe: Bildschirmrand 21 dp, klassisch 16 dp (Listenrand
  `?ordoCardListGutter` + Kartenrand `phi_8`), Abschnitte 34 dp, Karteninnenrand 13/21 dp, Kacheln 8 dp.
- Kategorie-, Schnellzugriff- und „Zuletzt“-Kacheln sind φ : 1 breit zu hoch (`PhiTileCardView`, `PhiImageView`); braucht
  der Inhalt mehr Höhe (große Schrift, schmales Telefon), wächst die Kachel mit, statt etwas abzuschneiden.
- Speicherkarte: Beschriftung zu Prozentwert 61,8 : 38,2; „Öffnen“ und „Analysieren“ bleiben gleich breit.
- Zwei-Tasten-Zeilen (Speicherkarte, „Abspielen“/„Zufällig“ in Ordo Musik): eine Zeile, Schrift 14 → 12 sp; passt ein Wort
  dann noch nicht, entfallen die Symbole, danach stehen die Tasten untereinander. Nie ein Umbruch im Wort (`ActionRowFit`).
- Rundungen: Karten und Kacheln 13 dp, Suchleiste 21 dp (Höhe 48 dp bleibt). Keine Silbentrennung auf der Startseite.
- Kategorien bleiben auf Handys dreispaltig. Ab 600 dp bestimmt eine Mindestbreite von 148 dp die Spaltenzahl, höchstens
  sechs Spalten: 924 dp ergeben fünf, 1480 dp sechs. Dadurch stehen die neun Kategorien auf Tablets in mehreren ruhigen
  Reihen und zeigen wie auf dem Handy immer Name sowie Anzahl und Größe.
- „Zuletzt verwendet“ nutzt auf Tablets dieselbe Mindestbreite (höchstens acht Spalten) und bis zu zwei Namenszeilen;
  auf Handys bleiben vier Spalten und eine Namenszeile.
- „Zuletzt verwendet“ im Raster: zwei Zeilen, unter 480 dp Höhe (Handy quer) eine, damit Kategorien auf dem Schirm bleiben.
- In engen Bibliotheksköpfen rücken „Suchen“ und „Mehr“ zunächst zusammen. Die Schrift der beiden
  Aktionen wird erst kleiner, wenn der Titel den zusätzlichen Platz noch braucht.
- Kacheltitel beginnen bei 14 sp. Im neuen Design bleibt die Titelzeile 21 sp hoch, wenn alle Titel der
  Reihe einzeilig passen. Lange Beschriftungen dürfen zwischen Wörtern auf zwei Zeilen umbrechen.
  Reicht das nicht, bestimmt das längste Wort die Schriftgröße für die ganze Reihe. Titel und Unterzeilen
  bilden jeweils eine eigene Gruppe. Dasselbe Verfahren nutzt Ordo für die Werkzeugleisten und die
  Auswahlreihen unter „Mehr“ (`fitWordsTogether`). Die gemeinsame Verkleinerung endet bei 11 dp
  bei normaler Schrift und bei 13 dp bei Schriftfaktor 1,3. Video zeigt für das Bildformat eine
  kurze Beschriftung (`video_look_format`), TalkBack liest den vollständigen Text (`video_player_resize`).
  `LongWordsTest` prüft die Zeilenenden, Auslassungen und den verfügbaren Platz in beiden Designs.

### Einstellungen (umgestellt)

- „Kacheln der Startseite“ hat ein eigenes Raster (`design_grid_icon_24dp`), „Startseite anpassen“ behält das Haus.
  Weitere bisher doppelte Symbole innerhalb einer Seite, alle durch vorhandene Drawables getrennt:

  - Musik: Akzentfarbe / Symbolfarben → Symbolfarben mit `apps_icon_white_24dp` statt der Palette.
  - Video: Bild-in-Bild / Zurück zu Bild-in-Bild → Zurück mit `design_back_icon_24dp`.
  - Video: Helligkeitsgeste / Helligkeit merken → Merken mit `save_icon_control_normal_24dp`.
  - Video: Akzentfarbe / Sprecherfarben der Untertitel → Sprecher mit `people_icon_control_normal_24dp`.

  `SettingsIconsTest` prüft alle `res/xml/settings_*.xml` auf doppelte Icon-Referenzen innerhalb einer Seite;
  derzeit sind keine Ausnahmen nötig.
- Alle Einstellungsseiten und ihre Suchergebnisse sind auf großen Fenstern als zentrierte, höchstens 840 dp breite
  Spalte gesetzt. Dazu gehören „Eingebaute Apps“, Standardordner und Lesezeichenordner; auch Trennlinien enden an der
  Spaltenkante. Unter 840 dp füllt die Spalte wie bisher die Fensterbreite.
- Gilt nur für Ordos eigene Zeilen: Kopf „Akzentfarbe“, Kategoriezeilen der Übersicht, Auswahl-Dialoge mit Bildern.
  Die Standardzeilen von AndroidX behalten ihre Maße.
- Akzent- und Ordnerfarben: sichtbarer Kreis 40 dp in einem 55-dp-Feld, Auswahlring 3 dp stark im Abstand von 3 dp zum
  Kreis. Die Reihen füllen die ganze Breite, jede von Rand zu Rand und gleichmäßig (zwölf Akzente als 6 + 6, zehn
  Ordnerfarben einschließlich Designfarbe als 5 + 5 mit genau gleichen Spalten, bei genug Platz alle in einer Reihe).
  Die App-Farbpaletten richten die sichtbaren Kreise am linken Inhaltsrand aus. Auf schmalen Telefonen verteilen sie die Farben gleichmäßig auf die Reihen, ab 360 dp bleiben die Spalten auch in der letzten Reihe ausgerichtet.
  Der Kreis „Designfarbe“ zeigt in den Einstellungen und im Ordnerdialog die Grundfarbe der Vorschau. Im neuen Design
  berechnet `FolderLook` daraus Licht und Schatten, im klassischen Design trägt die Lasche genau diese Farbe. Limette
  schließt den Farbkreis von Grün zurück zu Gelb; gespeichert wird `lime`, alle bisherigen Werte bleiben gleich.
  Mindestens 50 dp von Farbe zu Farbe (`SwatchRowsLayout`, `AccentPageTest`); Farbvorschau 110 × 68 dp (φ : 1) rechts im Kopf der Zeile, bei großer Schrift darunter, für Akzent und Ordnerfarbe. Abstände 8 / 13 / 21 dp.
- Auswahl-Dialoge: Bildfläche 89 × 55 dp (φ : 1, Rundung 13 dp), Zeilenrand 21 dp waagrecht und 13 dp senkrecht,
  Auswahlrahmen 3 dp mit Rundung 21 dp.
- Kategoriezeilen: Symbolfeld 34 dp, Zeilenrand 21/13 dp, Mindesthöhe 55 dp, Titel 16 sp, Info-Text 12 sp (Caption).
- Ausrichtung: die Symbolspalte des Akzent-Kopfes bleibt 56 dp breit wie `icon_frame` der AndroidX-Zeilen, damit
  Symbole und Textkante mit den Standardzeilen fluchten. Der erste Farbkreis beginnt am Zeilenrand unter dem
  Symbol, der letzte endet am anderen Rand (die Reihe ragt dafür (55 − 40) / 2 = 7,5 dp über beide hinaus), die Vorschau
  des klassischen Designs steht bei 56 dp auf der Textkante.
- Keine Silbentrennung, höchstens zwei Ebenen (Titel, Info-Text). Nicht gemessen: noch kein Lauf von
  `e2e/settings-visual.sh` und kein Versatz-Messwert nach der Umstellung.

### Papierkorb

- Der leere Zustand besteht aus einem 96-dp-Tonkreis in `colorSurfaceContainerHigh` mit 40-dp-Symbol, dem Titel in
  Title Large und einem höchstens 360 dp breiten Hinweis in Body Medium. 21 dp trennen Symbol und Titel, 13 dp Titel
  und Hinweis. Der Hinweis nennt die gewählte Aufbewahrung (7, 30 oder 90 Tage) oder „Nie“.

### KI-Blatt (umgestellt)

- Blattrand 21 dp, unten 34 dp; Karten 21/13 dp, Abstände 5/8/13/21 dp. Kugeln: Kopf 55, Denken 89, Einrichtung 144 dp
  (unter 480 dp Höhe 55 dp, ohne die drei Prüfzeilen, damit der Download auf dem Schirm bleibt).
- Symbole 34 dp (Innenrand 5 dp); Tasten und Prüfzeilen mindestens 55 dp hoch, Eingabefeld und Tasten mit Rundung 34 dp.
- Info-Texte (Untertitel, Route, Nachricht, Dateiliste, Notiz) 12 sp in der zweiten Textfarbe; keine Silbentrennung
  (auch im TextSwitcher aus `CommandSheetFragment`).
- `ai_glass_card` hat jetzt Rundung 21 dp; die Karte teilen sich Einführung und Startseitenkarten (`Widget.Ordo.*`).
- Nicht gemessen: kein Lauf auf einem Gerät; Unschärferadius (28) und Haarlinien der Chips bleiben.

### Dateiliste und Seitenmenü (umgestellt)

- Listenzeile: mindestens 55 dp (wächst bei zwei Zeilen), Symbolfeld 55 dp (Tippfläche) mit sichtbarem Symbol 34 dp,
  Info-Text 12 sp, Menü-Taste 48 dp. Auswahl- und Häkchen-Darstellung unverändert.
- Raster: Vorschaubild φ : 1 (1,618; bisher 1,78), Rundung 8 dp, Rand 21/13 dp; kompaktes Raster bleibt quadratisch.
  Namenszeile mindestens 55 dp. Größen `FileItemSize`: 55/34, 68/34, 89/34 dp Zeile/Symbol, Spalten 89/120/180 dp
  (vier/drei/zwei Spalten bei 411 dp bleiben).
- Seitenmenü: Zeile 55 dp, Symbol **24 dp sichtbar in einem 34-dp-Feld**, Auswahl-/Ziehfläche Rundung 34 dp
  (`phi_radius_xl`), Kopf mit 34-dp-Symbol, Textkante des Kopfes fluchtet mit den Einträgen.
- `ordo_row_ripple` hat Rundung 21 dp (gilt auch für Einstellungs- und Analysezeilen). Keine Silbentrennung.
- Nicht gemessen: Symbol-Text-Versatz im Menü, Zeilenhöhen auf dem Gerät.

Im neuen Design (27.12.2026):

- Zeilen 55 / 69 / 93 dp mit Bildern von 34 / 48 / 72 dp, Rundung 8 dp, keine Trennlinien. Name 16 sp mittel, darunter eine
  Zeile: wie viel, dann wann („12 Elemente · 3. Dez.“). Bilder, Chips und Pfad beginnen auf derselben Linie, 21 dp vom Rand.
- Raster (`file_item_grid_design.xml`): die Fläche hat das Seitenverhältnis des Ordners (1,16), damit Ordner und Fotos sie
  gleich füllen; Name darunter, dann Anzahl oder Größe.
- Beim Auswählen steht am Ende jeder Zeile statt der drei Punkte ein Kreis, im Raster oben links auf dem Bild; ausgewählt trägt
  er einen Haken auf der Akzentfarbe, die Zeile ist getönt. Oben stehen Anzahl, Namen und „Alles auswählen“.
- Versteckte und ausgeschnittene Dateien: nur das Bild ist blasser, der Name bleibt gut lesbar.
- Unten läuft die Liste in die Grundfarbe aus, über den Systemtasten und der Auswahlleiste; dahinter scheint nichts durch.
- Auswahlleiste deckend, Symbole als Linien (`fileActionIcon`), „Löschen“ abgesetzt am Ende und rot; ein Ausweg, das X oben.
- Ein Ordner öffnet sich aus der angetippten Zeile heraus, zurück schließt er sich dorthin (`FolderMotion`, `ordoSpring`);
  ohne Bewegung oder mit ausgeschalteter Listenanimation wechselt die Liste einfach.

### Speicheranalyse, Tresor, Sicherung (umgestellt)

- Karten der Analyse: Rand 21/13 dp, Abstand 21 dp, Rundung 21 dp; Titel und Untertitel (12 sp, zweite Textfarbe) in
  zwei Ebenen, keine Silbentrennung. Ring, Karte und Wachstum 233 dp; Ringstärke 21 dp; Treemap-Rundung 8 dp.
- Zeilen: mindestens 55 dp, Symbolfeld 34 dp (Innenrand 5), Name zu Größe 61,8 : 38,2, Fortschrittsbalken 5 dp.
- Zwei Spalten breiter Bildschirme bleiben **gleich breit**: die Ordnerkarte braucht die „daneben“-Breite.
- Tresor: Hinweis mit 34-dp-Symbolfeld, Sperrbild 89 dp; Sicherung: Zeilen mindestens 55 dp, Symbolfeld 34 dp,
  Ränder 21/13 dp, Info-Texte 12 sp.
- Unverändert: Zeichenlogik der Diagramme, `ScanProgressView` (Ringstärke 16 dp), Diagramm-Festformate (Breite im XML
  unbekannt, daher kein φ : 1). Nicht gemessen: kein Gerätelauf, kein `e2e/`-Lauf.

### Dialoge, Formulare und Rest (umgestellt)

- Die übrigen 25 Layouts (Dialoge wie Ordner anlegen, Umbenennen, Archiv, Rechte; Server-Formulare SMB/SFTP/FTP/WebDAV;
  Begrüßung, Brotkrumen, Auswahlleiste, Texteditor, Rechtliches) nehmen die Reihe nach Rolle: 4/6 → 5, 12 → 13,
  16 → 13 senkrecht und 21 waagrecht, 20/24 → 21, 28/32 → 34.
- Damit stand bei der Umstellung in `res/layout/` kein Abstand mehr außerhalb der Reihe.

### Musik-Player und Klang-Blatt (auf die gemeinsamen Ressourcen umgestellt)

- Die `klang_*`-Maße verweisen jetzt auf `phi_*` aus `dimens_phi.xml` (26 von 41 Werten), statt eigene Zahlen zu führen.
- Bewusst außerhalb der Reihe bleiben abgeleitete Werte: halbe und negative Rasterabstände (10,5 / −21 dp),
  Symbole 24 dp (Material-Raster) und 20 dp (Symbol der −/+-Tasten), Tippfläche 48 dp, Innenrand der −/+-Tasten 7 dp
  ((48 − 34) / 2), die Textkante 42 dp (34 dp Symbolspalte + 8 dp), der halbe Kartenabstand 17 dp (34 / 2), die
  Mindestbreite einer Spalte 320 dp und die Kurvenhöhe 160–300 dp, die der Code nach der Bühne φ : 1 begrenzt.
- Telefonbreite (S21 Ultra, 17.11.2026): Zeilentitel dürfen zwei Zeilen haben statt abgeschnitten zu werden
  („Vorverstärkung“, „Beim Verbinden von Kopfhörern fortsetzen“). Der Einschlaf-Timer steht in zwei gleich breiten
  Reihen zu je drei Knöpfen, damit „Titelende“ nie hinter dem Rand verschwindet.
