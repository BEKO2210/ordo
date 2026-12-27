# Barrierefreiheit: Kontrast der Akzentfarben

Ordo bietet zwölf Akzentfarben (Aurora, Azur, Blau, Violett, Fuchsia, Pink, Rubinrot, Orange, Bernstein, Limette, Minze,
Türkis). Jede muss im hellen und im dunklen Design
lesbar sein. `AccentContrastTest` (`app/src/test/java/me/zhanghai/android/files/theme/AccentContrastTest.kt`)
liest dazu die Farbwerte aus den Ressourcen-Dateien (`accent_overlays.xml`, `accent_colors.xml`, `ordo_m3_colors.xml`,
`colors.xml`, `ai_colors.xml`; `values-night` für dunkel), folgt den `@color`-Verweisen, rechnet nach der Formel
aus [WCAG 2.2](https://www.w3.org/TR/WCAG22/#dfn-contrast-ratio) und lässt den Build fehlschlagen, wenn ein Paar
unter dem Grenzwert liegt. Die Fehlermeldung nennt jedes geprüfte Paar mit seinem Verhältnis.

## Was automatisch geprüft wird

| Kriterium | Paar | Grenzwert |
| --- | --- | --- |
| 1.4.3 Kontrast (Text) | Akzent als Text (Prozentzahlen, Links, gewählte Zusammenfassungen) auf Seite und Karten | 4,5 : 1 |
| 1.4.3 Kontrast (Text) | `onPrimary` auf `primary` (gefüllte Knöpfe, „Zugriff erlauben“) | 4,5 : 1 |
| 1.4.3 Kontrast (Text) | `onPrimaryContainer` auf `primaryContainer` (getönte Knöpfe, „Analysieren“) | 4,5 : 1 |
| 1.4.3 Kontrast (Text) | Snackbar-Aktion (`primaryInverse`) auf der inversen Fläche | 4,5 : 1 |
| 1.4.11 Kontrast von Nicht-Text | Akzent als Balken, Schalter, Auswahlring, Symbol auf Seite und Karten | 3 : 1 |

Als Hintergründe gelten die echten Werte beider Theme-Familien: Material 3 (Seite, alle fünf Kartenstufen),
Material Components (`color_surface`), die Glaskarte der Analyse (halbtransparent über der Seite) und im dunklen
Design zusätzlich der reine Schwarz-Modus mit seinen Kartenstufen, dazu die Karte des klassischen Designs und die Flächen
des neuen (Seite, Karte, angehobene Fläche, Fenster, Blatt; die angehobene Fläche im Fenster trägt nur Symbole und Kurven
im Akzent und braucht 3 : 1). Ein weiterer Test stellt sicher, dass außerhalb
der KI-Identität (Aurora-Kugel, Befehlsblatt, Einführung) keine feste Markenfarbe mehr für den Akzent steht: Balken,
Ringe, Treemap, Prozentzahlen und Knöpfe folgen `?colorPrimary` des gewählten Themes.

## Gemessene Verhältnisse

Der Akzent als Text oder Element gegen den ungünstigsten Hintergrund: hell die Kartenstufe „container highest“
(`#E2E8F0`), dunkel die Karte des klassischen Designs (`#262A31`); auf der Seite selbst liegen die Werte
höher. Stand 27.12.2026: gerechnet aus den Werten im Repository (WCAG-2.2-Formel, abgerundet), nicht auf einem Gerät
gemessen.

| Design | Akzent | Primärfarbe | Akzent / ungünstigster Hintergrund | onPrimary / Primär | onContainer / Container | Snackbar-Aktion |
| --- | --- | --- | --- | --- | --- | --- |
| hell | Aurora | `#0B6680` | 5,27 | 6,50 | 11,96 | 10,09 |
| hell | Azur | `#0058A4` | 5,80 | 7,16 | 11,79 | 6,50 |
| hell | Blau | `#1D4ED8` | 5,43 | 6,70 | 12,04 | 4,90 |
| hell | Violett | `#7219F9` | 5,28 | 6,51 | 12,83 | 6,21 |
| hell | Fuchsia | `#AA03B9` | 4,97 | 6,13 | 13,11 | 4,69 |
| hell | Pink | `#CA075A` | 4,61 | 5,69 | 12,72 | 4,75 |
| hell | Rubinrot | `#CD072F` | 4,64 | 5,72 | 13,01 | 4,63 |
| hell | Orange | `#B83800` | 4,72 | 5,82 | 13,65 | 6,46 |
| hell | Bernstein | `#835A01` | 4,96 | 6,12 | 13,45 | 10,14 |
| hell | Limette | `#227108` | 4,96 | 6,11 | 12,91 | 9,57 |
| hell | Minze | `#03684B` | 5,52 | 6,80 | 13,36 | 9,59 |
| hell | Türkis | `#007073` | 4,77 | 5,89 | 12,69 | 11,27 |
| hell | Blauviolett der Ordner (Aurora im neuen Design) | `#4C59C7` | 4,78 | 5,89 | 12,35 | 8,41 |
| dunkel | Aurora | `#67E8F9` | 9,93 | 9,24 | 6,49 | 5,51 |
| dunkel | Azur | `#24B8FC` | 6,40 | 7,19 | 5,88 | 6,06 |
| dunkel | Blau | `#4896FC` | 4,83 | 6,01 | 8,48 | 5,67 |
| dunkel | Violett | `#B49CED` | 6,11 | 6,47 | 7,56 | 5,52 |
| dunkel | Fuchsia | `#E052F9` | 4,62 | 5,84 | 7,37 | 5,19 |
| dunkel | Pink | `#FF47B6` | 4,68 | 5,76 | 6,85 | 4,82 |
| dunkel | Rubinrot | `#FF5266` | 4,56 | 5,78 | 6,87 | 4,85 |
| dunkel | Orange | `#FB923C` | 6,36 | 6,91 | 6,37 | 4,93 |
| dunkel | Bernstein | `#FCD34D` | 9,98 | 10,38 | 6,36 | 5,19 |
| dunkel | Limette | `#79EB30` | 9,42 | 9,73 | 7,00 | 5,18 |
| dunkel | Minze | `#6EE7B7` | 9,44 | 9,94 | 6,77 | 5,76 |
| dunkel | Türkis | `#0AFDE4` | 11,10 | 10,94 | 6,72 | 4,99 |
| dunkel | Blauviolett der Ordner (Aurora im neuen Design) | `#B1BCFF` | 7,89 | 8,15 | 6,77 | 4,99 |

Im hellen Design ist jeder Akzent eine tiefe Stufe seines Farbtons mit weißem `onPrimary`, denn mehr Helligkeit lässt
4,5 : 1 auf der hellsten Kartenstufe nicht zu; im dunklen Design leuchtet er, mit dunklem `onPrimary`.

## Unterscheidbar auch bei Rot-Grün-Schwäche

`AccentContrastTest` vergleicht jedes Paar der zwölf Akzente (und das Blauviolett der Ordner) mit CIEDE2000, einmal für
normales Sehen und einmal so, wie jemand ganz ohne Rot- oder ganz ohne Grünzapfen sieht (Machado, Oliveira, Fernandes 2009,
der stärkste Fall). Grenzwerte: 8 für normales Sehen, 3 ohne Rot oder Grün; ab etwa 2,3 ist ein Unterschied im direkten
Vergleich sichtbar. Einzige Ausnahme beim normalen Sehen: das Blauviolett der Ordner neben Blau im hellen Design (5,0).
Dafür sind seit dem 27.12.2026 Violett (hell und dunkel), Bernstein (hell) und Blau (dunkel) etwas anders abgestimmt als vorher.
Namen und gespeicherte Werte sind gleich geblieben. TalkBack nennt jede Farbe mit Namen, der Name der gewählten steht unter
der Überschrift, und sie trägt Ring und Haken.

## Rot als Akzent und Rot für Fehler

Mit dem Akzent Rubinrot bekommen Fehler und Löschen einen anderen Ton (`ThemeOverlay.Ordo.ErrorBesideRed`): auf hellen
Themes ein tiefes Dunkelrot (`#7F1D1D` statt `#DC2626`), auf dunklen ein blasses Lachsrot (`#FFB4AB` statt `#F87171`). Der
Abstand zum Akzent ist mindestens 8 (CIEDE2000, auch ohne Rot oder Grün). Rot gefärbte Löschknöpfe tragen
außerdem immer ihr Wort.

## Eigene Farbe (ab Android 12)

Neben den zwölf Akzenten kann der Nutzer eine eigene Farbe wählen („Eigene Farbe“: 48 Farbpaare aus Combo Studio oder
ein Hex-Code; auch für Ordo Musik und Ordo Video). Ordo übernimmt die Farbe nicht roh: Material Components berechnet
daraus die Rollen (`SchemeContent`, derselbe Aufruf wie in `DynamicColors`), `CustomThemeHelper` nimmt davon nur die
Akzentrollen, Flächen und Schwarz-Modus bleiben die von Ordo. `AccentContrastTest` rechnet diese Rollen für alle 48
Paare und für schwierige Farben (reines Gelb, Weiß, Fast-Weiß, Schwarz, Fast-Schwarz, reines Blau, Rot, Grün,
Mittelgrau) gegen dieselben Hintergründe und Grenzwerte wie oben. Die knappsten Werte (gerechnet am 02.12.2026 mit
Material Components 1.14.0, nicht auf einem Gerät gemessen):

| Design | Akzent als Text / ungünstigster Hintergrund | onPrimary / Primär | onContainer / Container | Snackbar-Aktion |
| --- | --- | --- | --- | --- |
| hell | 5,21 (`#FEFEFE`) | 6,43 (`#FEFEFE`) | 4,52 (`#FF0000`) | 8,55 (`#C1C41D`) |
| dunkel, auch Schwarz-Modus | 8,77 (`#000000`) | 7,69 (`#C80D84`) | 4,51 (`#1BFEED`) | 5,45 (`#0775DE`) |

Die Farbe wird dafür in der Helligkeit angepasst: ein reines Gelb oder Orange wird im hellen Design dunkler (Richtung
Ocker oder Braun), im dunklen bleibt es leuchtend. Die Vorschau im Dialog zeigt die Farbe, die Ordo wirklich nimmt.
Vor Android 12 kann Material ein Theme nicht zur Laufzeit umfärben; dort gibt es die Zeile nicht.

## Was nicht automatisch geprüft wird

- **Tippflächen:** `TouchTargetTest` lässt den Build scheitern, wenn eine tippbare Ansicht in einem Layout unter 48 dp bleibt. `e2e/a11y-scan.sh` prüft dasselbe auf einem Gerät.
- **TalkBack:** dasselbe Skript scheitert, wenn ein klickbares Element weder Text noch `contentDescription` hat. Lesereihenfolge und Ansagen prüft weiterhin nichts automatisch.
- **Schriftgröße:** Verhalten bei großer Systemschrift und Anzeigegröße. Die Stufenwahl der Tastenzeilen (Schrift
  verkleinern, Symbole ausblenden, untereinander stellen) ist per Unit-Test geprüft, das Aussehen nicht.
  Zweizeilige Titelleisten (Dateiliste, Bildbetrachter, Analyse, PDF) wachsen mit der Schrift, und die Zahl der Dateien
  unter dem Ordnernamen folgt der Schriftgröße; Unit-Tests prüfen das bei der größten Schrift. Angesehen: Dateiliste am
  26.12.2026 auf dem Galaxy Tab S9 Ultra bei 1,0, 1,08 und 2,0.
- Kontrast von Text auf Fotos, Diagrammfarben der Dateitypen und der KI-Identität (feste Markenfarben).
- Zustände wie deaktiviert, gedrückt oder fokussiert.

Die Überlaufknöpfe jeder Datei in Listen- und Rasteransicht verwenden die vorhandene AppCompat-Beschreibung
„Weitere Optionen“ und behalten ihre 48-dp-Tippfläche. `LayoutResourcesTest` prüft die Ressourcen, und
`e2e/file-row-overflow.sh` öffnet beide Varianten über die ID `menuButton`, prüft die TalkBack-Beschreibung und
vergleicht danach den MD5 der Testdatei. Der Gerätelauf ist noch offen; die Angaben hier stammen aus Code und Test.

Empfehlung: vor jeder Veröffentlichung Googles **Accessibility Scanner** auf einem Gerät über die Hauptbildschirme
laufen lassen (Start, Dateiliste, Analyse, Einstellungen, KI-Blatt), in hell und dunkel und mit einem anderen Akzent
als Aurora, und mit TalkBack einmal den Weg von der Startseite zur Analyse durchgehen.
