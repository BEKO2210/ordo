# Bewegung auf der Ordo-Website

## Der Moment im Gegenlicht

Eine Wischbewegung gibt ein Ziel vor. Den Weg der Seite bestimmt der Browser. Während das Foto noch aus der Galerie wächst, zeigt die Hand auf die Wange. Das Licht setzt ein, bevor sich der Kreis schließt. Wer innehält, kann das fertige Bild in Ruhe betrachten. Wer weiterwischt, nimmt das Foto mit der Seite nach oben. Die Belichtung läuft auch außerhalb des Fensters bis +1,6 weiter.

Alle Zeiten stehen in [site.css](../../docs/site.css) unter `--tempo-*`. [site.js](../../docs/site.js) liest dieselbe Tabelle. Für jede Phase des Porträts gilt eine eigene kubische Kurve mit waagerechten Tangenten an beiden Enden.

| Filmzeit | Was zu sehen ist |
| --- | --- |
| 0 bis 1,20 s | Das Foto wächst von 70 auf 100 Prozent. Die beiden Nachbarbilder wandern 12 px nach oben und verschwinden schon während der ersten Hälfte. Der Hintergrund geht über breite Farbverläufe ins Dunkle über. |
| 0,66 bis 1,56 s | Nach 55 Prozent der Öffnungszeit setzen Fingerspitze und Kreis ein. Die Hand verschwindet, wenn der Kreis seine volle Größe erreicht. |
| 1,00 bis 3,20 s | In 2,20 s werden erst Wange und Stirn, dann die Augen hell. Die Skala erreicht +1,6. |
| 1,56 bis 2,66 s | Der geschlossene Kreis verblasst im Licht. |
| Anschließend | Wenn die Tiefenebene bereitsteht und das Bild noch sichtbar ist, klingt ein Reflex in 1,50 s aus. Das unbearbeitete und das fertige Bild entsprechen den beiden Exporten. |

Der Weg setzt die gewünschte Filmzeit. Der Nachlauf hat höchstens einfache Geschwindigkeit und braucht 75 ms vom Stillstand bis zur vollen Geschwindigkeit. Er bremst vor dem Ziel, auch bei Richtungswechseln. Pro Bild vergehen höchstens 34 ms Filmzeit. Ausgelassene Bilder verlängern dadurch die Vorführung. Die 250 ms unter `--tempo-breath` dienen nur dazu, eine Scrollpause zu erkennen. Bei einem frühen Halt öffnet sich das Foto ganz, ohne dass Hand oder Kreis stehen bleiben. Nach dem Einstieg in die Auswahl läuft die Belichtung bei einem Halt auf dem Weg nach unten zu Ende. Langsames Scrollen führt in beiden Richtungen. Die Skala und der Vergleich per Druck haben Vorrang.

Im Hochformat bis 539 px Breite bleibt das Foto für 350 Prozent der kleinen Fensterhöhe stehen, höchstens 2950 CSS-Pixel. Bei 390 × 844 verlängert sich der Weg damit von 1477 auf 2950 px. In den übrigen Formaten gelten weiterhin 175 Prozent, begrenzt auf 1100 bis 1950 px. Das Foto und die Anleitung haben getrennte Haltepunkte. Unter 540 px Höhe, mit reduzierter Bewegung und ohne JavaScript stehen beide Fassungen zum direkten Vergleich nebeneinander. Wenn der Grafiktreiber, der Cache oder der Worker keine Lichtmasken liefern, halten weiche Ausschnitte des Originals die Augen bis zuletzt im Schatten.

## Die anderen Szenen

- **Ankunft.** Eine Illustration bewegt sich einmalig 12 px in 850 ms. Die Seite prüft vor jeder Übergabe erneut, welche Illustration noch sichtbar ist. Der Einstieg, die Wegweiser und der Seitenwechsel bleiben ruhig. Die automatische Bewegung wiederholt sich beim Zurückscrollen nicht.
- **Speicher und Dateiplan.** Vier Stapel setzen nacheinander um je 14 px auf, jeder in 850 ms. Der Dateiplan ist sofort lesbar. Erst nach Bestätigung fliegen neun Fotos gemeinsam auf weiten Bögen zum Ordner. Der Flug dauert 2,50 s, die Klappe legt sich in den letzten 850 ms darüber. Rückgängig führt auf denselben Bahnen zurück.
- **Klang und Fernsehen.** Die Klangkurve folgt dem Finger. Bedienelemente reagieren direkt, Zustandswechsel dauern 75 ms. Das Licht des Handys erreicht den Fernseher und die Wand in 1,50 s. Der stumme Film von 12 s startet mit Wiedergabe oder nach einer ausdrücklich wiederholten Übertragung. Beim Verlassen pausiert er.
- **Tresor.** Tür und Dateinamen schließen gemeinsam in 1,25 s. Das Fingerabdruckfeld reagiert sofort und öffnet nach 700 ms Halten.
- **Tests.** Vom oberen Rand des Kreises läuft das Licht einmal in 3,4 Sekunden im Uhrzeigersinn durch die Gruppen. Die Mitte des weichen Übergangs bestimmt, welche Punkte schon zählen. Die SVG-Bögen bleiben stehen. Nur eine transparente Fläche von 128 × 128 Pixeln ändert ihre Deckkraft. Beim Verlassen des Fensters, ohne JavaScript oder bei reduzierter Bewegung steht sofort das Ergebnis da. Die Auswahl der Gruppen bleibt über die Beschriftung möglich. Jeder Gerätefilm folgt seiner eigenen Wiedergabezeit und pausiert außerhalb des sichtbaren Bereichs. Eine manuelle Pause bleibt erhalten. Bei reduzierter Bewegung beginnt ein Film nur auf Wunsch.
- **Fotowerkzeuge.** Beim ersten Tipp auf den Hund leuchtet der dem Tipp nähere Teil der tatsächlichen Alphakontur auf. Der weiche Übergang liegt zwischen den beiden gespeicherten Punkten. Diese Zwischenstufe ist eine Markierung der Website. Beim zweiten Tipp erscheint die ganze Kontur, dann hebt sich der unveränderte Ausschnitt um 10 px. Jeder Schritt dauert 900 ms. „Auto“ blendet in 1,60 s zwischen beiden Exporten über. Gedrückthalten zeigt sofort das Original. Die Lupe folgt dem Finger, der Pinsel zeigt die Auswahl sofort und lässt in 250 ms den Sand durchscheinen. Ein Tipp entfernt jeweils einen Fleck. [Herkunft der Fotos und Tippdaten](MATERIAL.md)

- **Kopfzeile.** Sie bleibt oben. Ihr leerer Rand schiebt sich auf den ersten Pixeln unter dem Finger hinaus, danach macht das Wort Ordo dem Pfad Platz: „Ordo › Fotos“. Der Name des Abschnitts rollt in 250 ms in Scrollrichtung weiter. Eine 2 px feine Linie zeigt, wie weit die Seite gelesen ist. Bei reduzierter Bewegung wechselt der Name ohne Rollen.

- **Offenes Menü am Handy.** Die Seite dahinter wird in 250 ms weich und steht still. Ein Tipp darauf schließt nur das Menü.

## Messverfahren am 29. Dezember 2026

Lokaler Linux-Rechner, Chromium Headless 158.0.8127.18, CSS-Pixel bei DPR 1, Ressourcen ausschließlich aus lokalen Dateien. Die Messung simuliert die Eingaben. Sie ist kein Lauf auf einem Galaxy. [motion.py](motion.py) verwendet denselben [Treiber](motion.js) mit dem gesicherten alten und dem neuen Stand. Die lokalen Dateien `.shots/motion-{before,after}-{390,1440}.json` enthalten die einzelnen Bilder und das auf 50 ms interpolierte Raster.

- **390 × 844 mit Touch.** 1000 px in 140 ms, danach exponentiell abnehmende Geschwindigkeit. Als Modell für den unbekannten Nachlauf dienen 120 ms Zeitkonstante bei gleicher Anfangsgeschwindigkeit. Insgesamt ergeben sich rund 1857 px pro Wisch. Der Treiber setzt die Dokumentposition jedes Bild. Für die Durchfahrt folgen drei Wischer im Abstand von 1,30 s. Die Oberkante des Porträtabschnitts liegt zu Beginn bei 88 Prozent der Fensterhöhe.
- **1440 × 900 mit Maus.** 17 Mausradimpulse über je 120 px mit je 85 ms Wartezeit, bei der Durchfahrt 38, am Seitenanfang acht. Der Browser verarbeitet die Impulse selbst. Die übrigen Szenen werden einzeln angefahren. Aktionen wie Bestätigen, die beiden Tipps im Abstand von 1,05 s und das Ziehen über zwölf Prozent der Bildbreite starten bei sichtbarem Werkzeug.
- **Auswertung.** Vier Ecken der umschließenden Rechtecke relativ zum Szenenrahmen, ohne den gemeinsamen Scrollweg oder das Anheften. Drehung und Größenänderung zählen mit. Bei den Geschwindigkeiten zählen nur Elemente, die in beiden Messpunkten mindestens 0,1 Prozent Deckkraft haben. Die Werte beschreiben die Geometrie, auch beim Auslaufen außerhalb des Fensters. Reine Helligkeitsänderungen, Pinselstriche innerhalb einer festen Zeichenfläche und Änderungen am Linienverlauf ergeben keinen Weg der Fläche. Die Lupe umfasst auch ihre vierfach vergrößerten Bilder.
- **Tabellen.** Links vom Pfeil steht der alte, rechts der neue Stand. Zeiten sind Sekunden ab Beginn der Eingabe, auf 50 ms abgelesen. Beim Porträt sind Wachstum, Auswahl und Belichtung getrennt. V50 und Δ50 sind Spitzenwert in px/s und größter Weg in px im 50-ms-Raster. V Bild und Δ Bild stammen aus direkt aufeinanderfolgenden `requestAnimationFrame`-Aufrufen. Die letzte Spalte zeigt deren mittlere Anzahl pro Sekunde nach dem Umbau. Das ist keine Messung der physischen Displayausgabe.

### Zwei Wischer mit Nachlauf bei 390 × 844

Der Test verfolgt die Mitte der Auswahl um das Gesicht und den Weg der Skala. 160 px entsprechen dem vollen Licht. Damit lässt sich die Belichtung vor der Rundung auf der Anzeige und unabhängig von den Lichtmasken prüfen. Die Prozentwerte beschreiben den Fortschritt der Belichtung, keine gemessene Leuchtdichte.

| Seit dem ersten Wisch | Beobachtung bei der Durchfahrt |
| --- | --- |
| 0,050 s | Erste Größenänderung des Fotos. |
| 1,083 s | Die Skala bewegt sich erstmals, 1,033 s nach dem ersten Wachstum. |
| 1,300 s | Der zweite Wisch beginnt. Das Licht liegt bei 3,0 Prozent. |
| 2,333 s | Das Licht überschreitet 60 Prozent. |
| 2,550 s | Nach zwei Wischern liegt das ganze Foto zwischen y = 34 und 517 px. Das Licht erreicht 74,8 Prozent. |
| 2,600 s | Der dritte Wisch beginnt bei 77,7 Prozent Licht. |
| 2,617 s | Letztes Bild mit sichtbarer Gesichtsmitte, bei y = 89 px und 78,7 Prozent Licht. Im nächsten Bild liegt die Mitte bei y = −30 px. |
| 2,700 s | Auch die Unterkante des Fotos hat das Fenster verlassen. |
| 3,300 s | Volles Licht außerhalb des Fensters. Seit der ersten Bewegung sind 3,25 s vergangen. |

[Der Test](motion.py) verlangt mindestens 60 Prozent Licht sowohl nach zwei Wischern bei 2,55 s als auch im letzten Bild mit sichtbarer Gesichtsmitte. Der dritte Wisch muss am Foto vorbeiführen. [Die Zeittests](test_motion.mjs) prüfen auch ungerundete Scrollpositionen. Bewegungen unter 0,1 CSS-Pixeln seit der letzten ausgewerteten Position verlängern die Wartezeit bis zum automatischen Abschluss nicht.

### 390 × 844

| Szene | Zeit vorher → danach (s) | V50 | Δ50 | V Bild | Δ Bild | Bilder/s |
| --- | --- | ---: | ---: | ---: | ---: | ---: |
| Einstieg | 0,00–0,25 → ruht | 407,1 → 0 | 20,35 → 0 | 768,1 → 0 | 25,58 → 0 | 59,2 |
| Speicher | 0,10–0,30 → 0,15–3,60 | 1731,3 → 44,5 | 86,56 → 2,22 | 2553,0 → 45,8 | 114,03 → 2,22 | 58,8 |
| Dateiplan | 0,15–1,85 → 0,25–1,10 | 696,9 → 38,0 | 34,85 → 1,9 | 2039,3 → 39,2 | 67,91 → 0,65 | 60,0 |
| Neun Fotos | 0–3,61 → 0–2,50 | 692,7 → 179,9 | 34,63 → 8,99 | 692,9 → 181,0 | 23,06 → 3,02 | 60,0 |
| Galerie | 0,30–0,35 → 0,45–1,30 | 391,8 → 38,0 | 19,59 → 1,9 | 585,8 → 39,2 | 19,51 → 0,66 | 60,0 |
| Porträt, Halt | 0,10–0,45 / 0,45–0,55 / 0,60–2,50 → 0,05–1,30 / 0,70–1,65 / 1,05–3,30 | 6168,0 → 180,8 | 308,4 → 9,04 | 6738,4 → 190,9 | 112,53 → 3,19 | 59,7 |
| Porträt, weiter | 0,15–0,40 / 0,40–0,50 / 0,60–1,50 abgebrochen → 0,05–1,30 / 0,70–1,65 / 1,05–3,30 | 5472,9 → 180,4 | 273,65 → 9,02 | 12819,9 → 181,0 | 214,09 → 3,02 | 60,0 |
| Klang | 0,00–0,25 → 0,00–0,10 | 0 → 0 | 0 → 0 | 0 → 0 | 0 → 0 | 60,0 |
| Fernseher | 0,10–0,45 → 0,25–1,75 | 780,8 → 0 | 39,04 → 0 | 4865,3 → 0 | 104,16 → 0 | 60,0 |
| Tresor | 0,15–1,20 → 0,35–1,50 | 1506,4 → 155,1 | 75,32 → 7,76 | 4510,1 → 155,9 | 75,32 → 2,6 | 60,0 |
| Motiv finden | 0,50–0,90 → 0,05–0,95 | 199,0 → 32,2 | 9,95 → 1,61 | 339,8 → 32,4 | 5,64 → 0,54 | 59,3 |
| Antippen | Zeichnung → 0,05–0,95 / 1,05–2,00 | – → 34,1 | – → 1,71 | – → 34,8 | – → 0,58 | 59,6 |
| Auto | Zeichnung → 0,00–1,60 | – → 0 | – → 0 | – → 0 | – → 0 | 60,0 |
| Artikelbild | 0,15–0,25 → 0,25–1,10 | 308,2 → 38,8 | 15,41 → 1,94 | 925,6 → 39,3 | 15,36 → 0,65 | 60,0 |
| Weiterlesen | 0,20–0,25 → 0,20–1,10 | 418,8 → 38,1 | 20,94 → 1,91 | 867,7 → 39,2 | 14,49 → 0,66 | 60,0 |
| Pinsel | 0,26 → 0,25 | 0 → 0 | 0 → 0 | 0 → 0 | 0 → 0 | 60,0 |
| Flecken | sofort → sofort | 0 → 0 | 0 → 0 | 0 → 0 | 0 → 0 | 60,0 |
| Lupe | 0–1,50 → 0–1,50 | 130,8 → 130,3 | 6,54 → 6,52 | 131,6 → 131,9 | 2,19 → 2,19 | 60,0 |
| Wegweiser | 0,20–0,30 → ruht | 18,0 → 0 | 0,9 → 0 | 53,8 → 0 | 0,9 → 0 | 60,0 |

### 1440 × 900

| Szene | Zeit vorher → danach (s) | V50 | Δ50 | V Bild | Δ Bild | Bilder/s |
| --- | --- | ---: | ---: | ---: | ---: | ---: |
| Einstieg | 0,00–0,65 → ruht | 189,3 → 0 | 9,46 → 0 | 570,1 → 0 | 9,52 → 0 | 60,0 |
| Speicher | 0,10–0,75 → 0,15–3,55 | 3804,0 → 45,2 | 190,2 → 2,26 | 11389,3 → 45,8 | 190,2 → 0,76 | 60,0 |
| Dateiplan | 0,70–2,50 → 1,25–2,15 | 1136,4 → 38,1 | 56,82 → 1,91 | 3402,5 → 39,2 | 56,82 → 0,66 | 60,0 |
| Neun Fotos | 0–3,61 → 0–2,50 | 798,4 → 191,3 | 39,92 → 9,56 | 798,6 → 192,4 | 21,42 → 3,21 | 60,0 |
| Galerie | 1,15–1,65 → 1,75–2,60 | 543,7 → 38,8 | 27,19 → 1,94 | 1637,7 → 39,2 | 27,19 → 0,65 | 60,0 |
| Porträt, Halt | 0,65–0,90 / 0,90–1,05 / 1,10–3,00 → 0,15–1,40 / 0,85–1,75 / 1,20–3,45 | 7750,3 → 392,9 | 387,52 → 19,65 | 8675,8 → 590,9 | 144,02 → 9,87 | 54,6 |
| Porträt, weiter | 0,70–1,00 / 1,00–1,15 / 1,20–2,95 abgebrochen → 0,15–1,45 / 0,85–1,80 / 1,20–3,45 | 6638,3 → 384,5 | 331,91 → 19,22 | 9151,6 → 592,6 | 152,83 → 9,84 | 57,0 |
| Klang | 0,00–0,25 → 0,00–0,15 | 0 → 0 | 0 → 0 | 0 → 0 | 0 → 0 | 54,7 |
| Fernseher | 1,40–2,35 → 1,45–2,90 | 13256,3 → 0 | 662,81 → 0 | 39928,5 → 0 | 666,81 → 0 | 50,0 |
| Tresor | 0,95–2,65 → 2,35–3,55 | 1634,5 → 253,6 | 81,72 → 12,68 | 2454,2 → 254,1 | 122,71 → 4,24 | 53,5 |
| Motiv finden | 0,40–0,80 → 0,10–1,05 | 354,1 → 37,9 | 17,7 → 1,89 | 453,2 → 38,2 | 7,57 → 0,64 | 53,3 |
| Antippen | Zeichnung → 0,05–0,95 / 1,05–2,00 | – → 34,3 | – → 1,72 | – → 34,8 | – → 0,58 | 57,4 |
| Auto | Zeichnung → 0,05–1,65 | – → 0 | – → 0 | – → 0 | – → 0 | 57,0 |
| Artikelbild | 1,50–1,75 → 1,55–2,40 | 292,9 → 38,0 | 14,64 → 1,9 | 882,2 → 39,2 | 14,64 → 0,66 | 56,0 |
| Weiterlesen | 1,20–1,35 → 1,50–2,35 | 509,7 → 38,8 | 25,49 → 1,94 | 1517,1 → 39,2 | 25,49 → 0,65 | 59,7 |
| Pinsel | 0,26 → 0,25 | 0 → 0 | 0 → 0 | 0 → 0 | 0 → 0 | 58,5 |
| Flecken | sofort → sofort | 0 → 0 | 0 → 0 | 0 → 0 | 0 → 0 | 60,0 |
| Lupe | 0–1,50 → 0–1,50 | 398,5 → 224,6 | 19,93 → 11,23 | 1112,7 → 225,2 | 18,58 → 3,75 | 59,4 |
| Wegweiser | 1,40–1,60 → ruht | 22,9 → 0 | 1,15 → 0 | 69,0 → 0 | 1,15 → 0 | 60,0 |

### Was die Zeiten zeigen

- Die vier Stapel beginnen im Raster nacheinander bei 0,15, 1,00, 1,85 und 2,70 s. Die Flugzeiten stammen aus den Animationsdaten. Früher starteten die neun Fotos im Abstand von 360 ms innerhalb einer Reihe und 880 ms zwischen Reihen, mit je 790 ms Flug. Heute fliegen alle gemeinsam auf eigenen Bahnen in 2,50 s. Der Haken erscheint in den letzten 400 ms. Pinselzeit und Dauer des Lupe-Ziehens sind Vorgaben im Code. Bei „Antippen“ misst das Raster die gesamte Bildänderung. Die erste Kontur baut sich beim ersten Tipp in 900 ms auf.
- Beim alten Porträt bezeichnet die mittlere Zeit den Aufbau des Kreises, beim neuen die gemeinsame Bewegung von Hand und Kreis. Die letzte Zeit folgt der Belichtungsskala. Rundung und der Wegfall sehr kleiner Änderungen an den weichen Enden können die Grenzen um einen Messpunkt verschieben. Beim alten Fernseher zählt der Sprung des Lichtkegels mit. Die Tabellen erfassen hier das automatische Einschalten. Der Film läuft heute erst nach einer Bedienung.
- Die höchste Porträtgeschwindigkeit im 50-ms-Raster betrug 392,9 px/s, zwischen Einzelbildern 592,6 px/s. Der größte Einzelschritt lag bei 9,87 px. Der Test bricht ab, sobald eine der beiden Geschwindigkeiten über 900 px/s liegt.
- Der Median zwischen zwei Bildern betrug beim Porträt in allen vier Fahrten 16,7 ms. Bei 390 × 844 waren es im Mittel 59,7 und 60,0 Bilder/s, bei 1440 × 900 waren es 54,6 und 57,0. Durchgehende 60 Bilder/s bleiben offen. Die Messung schließt Scrollen, Bildaufbereitung und die Abfrage der Rechtecke ein.

## Bildkritik und Korrekturen

Bei 390 × 844 wurden Anhalten und Weiterwischen mit einer simulierten Browseruhr von 0 bis 3,5 s alle 100 ms einzeln angesehen. Die lokalen Kontaktbögen `.shots/overlap-{hold,pass}-{0,18}.jpg` zeigen je Fahrt 36 Bilder. Der Finger setzt während des Wachstums ein. Die Wange wird heller, während der Kreis noch sichtbar ist. Nach dem zweiten Wisch ist das Gesicht vollständig sichtbar. Unter der Anleitung auf „Bilder“ und „Photos“ zeigt die echte Editoraufnahme `editor-local` die Bereichsauswahl über einem Bergsee.

In den lokalen Bildfolgen `.shots/take1-*.jpg` bis `take5-*.jpg` stehen Anfang, Wachstum, Hand, Kreis, ein Zwischenstand und volles Licht nebeneinander. `.shots/beats.jpg` zeigt Speicher, Fotoflug, Fernseher und Tresor.

1. An den seitlichen Fotos war ein harter Schnitt zu sehen. Die Ränder laufen jetzt weich aus. Die Schalter in der Desktopansicht des Telefons bekamen größere Beschriftungen.
2. Beim Öffnen blieb zu früh ein dunkler Streifen. Die Nachbarn füllen mehr Höhe und behalten ihr Seitenverhältnis. Die Augen bekommen auch ohne Grafiktreiber zuletzt Licht.
3. Anfangs berührten sich die Bildkanten. Die Abstände sind jetzt größer und die Nachbarbilder verschwinden früher. Die Hand bleibt länger erkennbar. Ein Griff an die Skala während des Öffnens lässt das Foto weiterwachsen.
4. Beim schnellen Wechsel vom Fernseher zum Tresor sprang die Tür einmal um rund 83 px. Die Ausgangslage steht jetzt vor der Ankunft fest. Der Tresor wartet bei Bedarf auf den Fernseher. Die fünf Filmebenen entstehen erst mit Wiedergabe oder Spulen. Nur die Nachbarfotos verwenden die breite Randmaske.
5. Beim langen Halten des Auto-Fotos konnte der Browser den gedrückten Zustand nach dem Loslassen beibehalten. Die Ansicht folgt nun direkt den Zeiger- und Tastaturereignissen. Der Vergleich funktioniert ohne Skript zusätzlich über den nativen gedrückten Zustand.
6. Die erste Größenänderung setzte anfangs erst nach 83 ms ein. Jetzt beginnt sie früher beim Eintritt des Fotos. Die Messung erfasst schon Bruchteile eines Pixels. Den Einfluss des auslaufenden Wischs auf die Ruhephase prüft der Zeittest.

## Größen und Bildaufteilung

[layout.py](layout.py) erfasst Deutsch und Englisch auf allen 26 Seiten. [layout.js](layout.js) prüft 978 Szenenpositionen in 442 Seitenansichten, dazu den Beginn der Vergrößerung. Die Kontaktbögen `.shots/layout-*.jpg` enthalten pro Größe alle Einstiege und Szenen. `.shots/gallery-*.jpg` zeigt die Fotoseiten separat. Die Namen geben CSS-Pixel an. Beide Ausrichtungen des Galaxy Tab S9 Ultra verwenden DPR 2. Die Desktopansicht des Telefons hat Touch.

Eine leere Zeile ist eine ganze horizontale Bildschirmzeile ohne sichtbaren Textblock, Bedienelement oder Bild. Nachbarabschnitte im Fenster zählen, reine Flächen, Farbverläufe und Abstandshalter bleiben leer. Gemessen wird also vertikaler Leerraum. Seitliche Ränder gehen in die Sichtprüfung ein. Die Höhe der fixierten Bildfläche wird getrennt von der daneben oder darunter stehenden Anleitung gemessen. Sie erreichte höchstens das 1,24-Fache ihrer Breite. Die Zeilenlänge schätzt der Test anhand des lokalen Artikeltexts in der tatsächlichen Schrift. Überschriften, Bedienelemente und kurze Restzeilen sind ausgenommen.

| Fenster in CSS-Pixeln | Größter Leerraum | Zeichen pro Zeile | Korrektur |
| --- | ---: | ---: | --- |
| 360 × 740, 390 × 844, 412 × 915, 430 × 932 | 29,2 % | 45–53 | Kompakterer Einstieg, Schrift im Fließtext ab 15 px, größere Galerie, Foto über der Skala, gleich hohe Werkzeugschalter. |
| 844 × 390 | 21,8 % | 63–74 | Niedrige Kopfleiste, Produkt neben dem Text, beide Porträts direkt sichtbar, keine Fixierung. |
| 600 × 960, 800 × 1280, 924 × 1480 | 34,7 % | 56–74 | Große Vergleiche und Fernsehbild über die Spaltenbreite, ab 760 px zweispaltiges Inhaltsverzeichnis. |
| 980 × 2121, Touch | 34,2 % | 46–66 | Das Porträt wächst auf rund 911 px Breite. Die Anleitung steht darunter, die Bedienelemente sind für Berührung vergrößert. |
| 1024 × 768, 1280 × 800, 1480 × 924 | 32,8 % | 69–75 | Skala und Anleitung rechts vom Foto, Dateiübersicht neben dem Flug, Werkzeugleiste neben der Vorschau. |
| 1366 × 768, 1440 × 900 | 31,3 % | 69–75 | Titel, beide Schaltflächen und Produkt passen ohne Scrollen ins erste Fenster. Der Fernseher nutzt die breitere rechte Spalte. |
| 1920 × 1080, 2560 × 1440, 3440 × 1440 | 31,3 % | 69–74 | Breiteres Raster, Grundschrift bis 24 px, größere Bildquellen, begrenzte Textbreite. |

[interactions.py](interactions.py) prüft in beiden Sprachen Auswahl, zweiten Tipp, Pfeiltasten, Auto, Halten und Loslassen. Getestet wurden 390 px mit Touch und 1440 px mit Maus, zusätzlich 390 px mit reduzierter Bewegung und 1440 px ohne JavaScript. Die Layoutprüfung öffnet die Navigation per Touch oder Maus und kontrolliert den Platz für die Menüs, die Artikelübersicht und die Eingabeflächen.

### Tempo bei unterschiedlicher Bildgröße

[scale.js](scale.js) setzt die Animationen in Chromium bildweise auf eine gemeinsame Uhr mit 60 Hz. So lässt sich der Einfluss der Bildgröße auf den Weg pro Sekunde getrennt von der Auslastung des Rechners prüfen. Der Test begrenzt die Bewegung auf 900 CSS-Pixel und auf eine Fensterhöhe pro Sekunde. Den höchsten relativen Wert erreichte der Fotoflug bei 844 × 390 mit rund 45 Prozent der Höhe pro Sekunde.

| Fenster | Porträt in px/s | Neun Fotos in px/s | Tresortür in px/s |
| --- | ---: | ---: | ---: |
| 360 × 740 | 166,5 | 167,1 | 143,9 |
| 390 × 844 | 180,6 | 181 | 155,9 |
| 412 × 915 | 190,6 | 184,4 | 164,8 |
| 430 × 932 | 198,9 | 184,4 | 171,9 |
| 844 × 390 | 0 | 174,3 | 160,2 |
| 600 × 960 | 238,8 | 208,4 | 201,3 |
| 800 × 1280 | 318,3 | 165,2 | 256,7 |
| 1280 × 800 | 262,7 | 178,3 | 235,3 |
| 924 × 1480 | 368,2 | 190,7 | 296,4 |
| 1480 × 924 | 303,4 | 192,4 | 254,1 |
| 980 × 2121 | 453,3 | 216,4 | 343,4 |
| 1024 × 768 | 246,2 | 142,8 | 188,3 |
| 1366 × 768 | 252,2 | 190,2 | 251,2 |
| 1440 × 900 | 295,5 | 192,4 | 254,1 |
| 1920 × 1080 | 354,5 | 216,4 | 315,2 |
| 2560 × 1440 | 472,7 | 216,4 | 370,1 |
| 3440 × 1440 | 472,7 | 216,4 | 404,4 |
