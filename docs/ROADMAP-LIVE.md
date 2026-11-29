# Ordo – lebende Roadmap

<!-- Erzeugt von utils/roadmap.sh. Nicht von Hand ändern: Ziele stehen im Skript, erledigt ist, was sein Prüfbefehl bestätigt. -->

Stand: 29.11.2026, letzte Version: v0.19.3. Als Nächstes: **PDF-Leser: suchen, markieren, Nachtmodus**

Jedes Ziel ist eine Zelle mit einem Prüfbefehl ([autopoiesis](https://github.com/BEKO2210/autopoiesis)).
Besteht der Befehl, ist das Ziel erledigt. Nach jeder veröffentlichten Version entstehen die Zellen
für die nächste – vor 1.0.0 und danach.

**v0.19.3** (28.11.2026) ist der Release-Kandidat für 1.0.0. Seit v0.18.1 kamen 0.19.0 bis 0.19.3:
Dateien unter „Zuletzt verwendet“ öffnen wieder, lange drücken zeigt ein Menü (#169, #206), Ordo Musik
durchsucht Zusatzordner und findet Hörbücher und Podcasts (#209), Chinesisch ist vollständig, dazu
Korrekturen aus dem Code-Review (#213, #217). Auf dem Galaxy Tab S9 Ultra liefen alle Geräte-Tests
grün, ebenso Monkey-Test, Pre-Launch-Bericht und TalkBack. Für **1.0.0** fehlt nur der
Produktionszugang bei Google Play (Antrag in der Play Console, geplant um den 01.12.2026); 1.0.0 wird
der Stand von v0.19.3. Danach kommt Ordo Bilder („Bildbetrachter auf Spitzenniveau“).

## Offen

- [ ] KI-Tempo auf echten Geräten gemessen
- [ ] Zwei Spalten auf Tablets
- [ ] Geschlossener Test bei Google Play bestanden
- [ ] Version 1.0.0 im Play Store
- [ ] KI-Vorschau mit eigenen Sätzen aus dem Alltag geprüft
- [ ] Streaming: Musik an Fernseher und Receiver per DLNA
- [ ] Streaming: Videos und Bilder an den Fernseher
- [ ] PDF-Leser: suchen, markieren, Nachtmodus
- [ ] Markdown lesen und schreiben
- [ ] Bildbetrachter auf Spitzenniveau
- [ ] PDF bearbeiten: markieren, kommentieren, Formulare, Seiten ordnen
- [ ] Jede gängige Datei öffnen, lesen und schreiben – und es sieht gut aus
- [ ] Goldener Schnitt als Maßsystem in ganz Ordo
- [ ] Dokumente bearbeiten: Entscheidung für Office-Formate
- [ ] KI: Musik per Satz abspielen (Datei-Manager und Ordo Musik)
- [ ] Eigenschaftstests: Dateijobs und KI-Löschprüfung
- [ ] Offline-Chatbot, verbunden mit allen eingebauten Apps
- [ ] Nach v0.19.3: nächste Version hat eine eigene Nummer
- [ ] Nach v0.19.3: beide READMEs nennen die neue Version
- [ ] Nach v0.19.3: neue Version veröffentlicht

## Erledigt

- [x] Analyse neu: Belegung, Rangliste, Seiten statt Reiter
- [x] Analyse: Diagramme zurück, fehlerfrei und antippbar
- [x] Analyse: Scan-Animation statt Ladekreisel
- [x] KI wählt das Modell passend zum Gerät
- [x] Datenmüll finden: leere Ordner und Vorschau-Caches
- [x] Sicherung wiederherstellen per Knopf
- [x] Name endgültig
- [x] Store-Texte Deutsch und Englisch
- [x] Store-Bilder im Repo
- [x] Berechtigungen für Google Play begründet
- [x] Vordergrunddienst-Typ für Dateiaufträge geklärt
- [x] Native Bibliothek für 16-KB-Seiten
- [x] KI: neue Befehle als Vorschau zum Einschalten
- [x] KI-Blatt lesbar ohne Unschärfe-Effekt
- [x] Einstellungen bildlich: Symbol an jedem Eintrag, Auswahl mit Bildern
- [x] Bewegung aus einem Guss: Menüs, Dialoge, Piktogramme
- [x] Dateien aus Zuletzt und Medienbibliotheken im Ordner zeigen
- [x] Stand der Technik für Medien belegt
- [x] Musik-Player: Audio direkt in Ordo abspielen
- [x] Klang: eigene Effekte mit lebenden Bildern
- [x] Musik-Player als eigenes App-Symbol zum Einschalten
- [x] Ordo Musik: eigene Musiksammlung mit Titeln, Alben, Interpreten und Ordnern
- [x] Ordo Musik: zusätzliche Ordner in die Bibliothek aufnehmen
- [x] Ordo Musik: Infos bearbeiten (Tag-Editor)
- [x] Ordo Musik: Auswahl, Wiedergabelisten und Favoriten
- [x] Video-Player: Filme direkt in Ordo ansehen
- [x] Abspielen auf: Bluetooth, Kabel und Cast-Geräte wählen
- [x] Streaming: Musik an Chromecast und Google TV
- [x] Eingebaute Apps entkoppeln: jede als eigenes App-Symbol, einzeln schaltbar
- [x] Icon-Farbe für Ordo und jede eingebaute App selbst wählen
- [x] Ordo als Ort in Androids Dateiauswahl (DocumentsProvider)
- [x] Zuletzt verwendet: öffnen und lange drücken
- [x] Ordo Musik: Zusatzordner, Hörbücher und Podcasts
- [x] Chinesisch vollständig (vereinfacht und traditionell)

## Graph

```mermaid
flowchart TD
  nc_eff4ee["Analyse neu: Belegung, Rangliste, Seiten statt Reiter [done]"]
  nc_c1797d["Analyse: Diagramme zurück, fehlerfrei und antippbar [done]"]
  nc_4036db["Analyse: Scan-Animation statt Ladekreisel [done]"]
  nc_3cf9ae["KI wählt das Modell passend zum Gerät [done]"]
  nc_caa489["KI-Tempo auf echten Geräten gemessen [active]"]
  nc_4bccd7["Datenmüll finden: leere Ordner und Vorschau-Caches [done]"]
  nc_95b9b9["Sicherung wiederherstellen per Knopf [done]"]
  nc_56481d["Zwei Spalten auf Tablets [active]"]
  nc_f952c4["Name endgültig [done]"]
  nc_8bed90["Store-Texte Deutsch und Englisch [done]"]
  nc_f47dfe["Store-Bilder im Repo [done]"]
  nc_9d43ce["Berechtigungen für Google Play begründet [done]"]
  nc_ec62be["Vordergrunddienst-Typ für Dateiaufträge geklärt [done]"]
  nc_6a3f00["Native Bibliothek für 16-KB-Seiten [done]"]
  nc_7578b0["Geschlossener Test bei Google Play bestanden [active]"]
  nc_83b7e8["Version 1.0.0 im Play Store [active]"]
  nc_ddf498["KI: neue Befehle als Vorschau zum Einschalten [done]"]
  nc_924fce["KI-Vorschau mit eigenen Sätzen aus dem Alltag geprüft [active]"]
  nc_dce191["KI-Blatt lesbar ohne Unschärfe-Effekt [done]"]
  nc_9941b3["Einstellungen bildlich: Symbol an jedem Eintrag, Auswahl mit Bildern [done]"]
  nc_8d287c["Bewegung aus einem Guss: Menüs, Dialoge, Piktogramme [done]"]
  nc_6add9b["Dateien aus Zuletzt und Medienbibliotheken im Ordner zeigen [done]"]
  nc_aa2946["Stand der Technik für Medien belegt [done]"]
  nc_8f1918["Musik-Player: Audio direkt in Ordo abspielen [done]"]
  nc_cb50ae["Klang: eigene Effekte mit lebenden Bildern [done]"]
  nc_e3453c["Musik-Player als eigenes App-Symbol zum Einschalten [done]"]
  nc_7378e7["Ordo Musik: eigene Musiksammlung mit Titeln, Alben, Interpreten und Ordnern [done]"]
  nc_8aab7d["Ordo Musik: zusätzliche Ordner in die Bibliothek aufnehmen [done]"]
  nc_623b76["Ordo Musik: Infos bearbeiten (Tag-Editor) [done]"]
  nc_0a3378["Ordo Musik: Auswahl, Wiedergabelisten und Favoriten [done]"]
  nc_0e7494["Video-Player: Filme direkt in Ordo ansehen [done]"]
  nc_8a64c7["Abspielen auf: Bluetooth, Kabel und Cast-Geräte wählen [done]"]
  nc_8559b2["Streaming: Musik an Chromecast und Google TV [done]"]
  nc_ca6310["Streaming: Musik an Fernseher und Receiver per DLNA [active]"]
  nc_77766c["Streaming: Videos und Bilder an den Fernseher [active]"]
  nc_b954ba["PDF-Leser: suchen, markieren, Nachtmodus [active]"]
  nc_3d6b15["Markdown lesen und schreiben [active]"]
  nc_9d9cd8["Bildbetrachter auf Spitzenniveau [active]"]
  nc_197610["PDF bearbeiten: markieren, kommentieren, Formulare, Seiten ordnen [active]"]
  nc_bdf22d["Jede gängige Datei öffnen, lesen und schreiben – und es sieht gut aus [active]"]
  nc_50d15c["Eingebaute Apps entkoppeln: jede als eigenes App-Symbol, einzeln schaltbar [done]"]
  nc_6140bc["Icon-Farbe für Ordo und jede eingebaute App selbst wählen [done]"]
  nc_71a819["Ordo als Ort in Androids Dateiauswahl (DocumentsProvider) [done]"]
  nc_272c87["Zuletzt verwendet: öffnen und lange drücken [done]"]
  nc_cc70a3["Ordo Musik: Zusatzordner, Hörbücher und Podcasts [done]"]
  nc_db9672["Chinesisch vollständig (vereinfacht und traditionell) [done]"]
  nc_5f8946["Goldener Schnitt als Maßsystem in ganz Ordo [active]"]
  nc_5436f6["Dokumente bearbeiten: Entscheidung für Office-Formate [active]"]
  nc_cdebe1["KI: Musik per Satz abspielen (Datei-Manager und Ordo Musik) [active]"]
  nc_c50350["Eigenschaftstests: Dateijobs und KI-Löschprüfung [active]"]
  nc_c63a50["Offline-Chatbot, verbunden mit allen eingebauten Apps [active]"]
  nc_04b485["Nach v0.19.3: nächste Version hat eine eigene Nummer [active]"]
  nc_dcfe61["Nach v0.19.3: beide READMEs nennen die neue Version [active]"]
  nc_eae6ae["Nach v0.19.3: neue Version veröffentlicht [active]"]
  nc_6a3f00 --> nc_7578b0
  nc_8bed90 --> nc_7578b0
  nc_9d43ce --> nc_7578b0
  nc_ec62be --> nc_7578b0
  nc_f47dfe --> nc_7578b0
  nc_7578b0 --> nc_83b7e8
  nc_f952c4 --> nc_83b7e8
  nc_ddf498 --> nc_924fce
  nc_aa2946 --> nc_8f1918
  nc_8f1918 --> nc_cb50ae
  nc_8f1918 --> nc_e3453c
  nc_e3453c --> nc_7378e7
  nc_7378e7 --> nc_8aab7d
  nc_7378e7 --> nc_623b76
  nc_7378e7 --> nc_0a3378
  nc_aa2946 --> nc_0e7494
  nc_e3453c --> nc_0e7494
  nc_8f1918 --> nc_8a64c7
  nc_8a64c7 --> nc_8559b2
  nc_8559b2 --> nc_ca6310
  nc_0e7494 --> nc_77766c
  nc_ca6310 --> nc_77766c
  nc_aa2946 --> nc_b954ba
  nc_aa2946 --> nc_3d6b15
  nc_aa2946 --> nc_9d9cd8
  nc_b954ba --> nc_197610
  nc_3d6b15 --> nc_bdf22d
  nc_0e7494 --> nc_50d15c
  nc_e3453c --> nc_50d15c
  nc_e3453c --> nc_6140bc
  nc_7378e7 --> nc_cc70a3
  nc_3d6b15 --> nc_5436f6
  nc_0a3378 --> nc_cdebe1
  nc_0e7494 --> nc_c63a50
  nc_197610 --> nc_c63a50
  nc_cdebe1 --> nc_c63a50
  nc_04b485 --> nc_dcfe61
  nc_dcfe61 --> nc_eae6ae
```
