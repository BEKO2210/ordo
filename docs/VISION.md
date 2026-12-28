# Ordo – Vision

Ordo wird die eine App für alles, was einem gehört: Dateien, Dokumente, Bilder, Musik, Videos und Sicherungen. Sicher, ohne Werbung, ohne
Tracking, Open Source (GPL-3.0). Was auf dem Gerät geht, bleibt auf dem Gerät; Cloud nur, wenn man sie für eine Aktion
ausdrücklich wählt.

Der laufende Stand steht in der [Roadmap](ROADMAP.md), die automatisch aus den GitHub-Meilensteinen entsteht. Hier
steht nur das Ziel. Die Recherche zu jedem Modul steht im [Index der Modulpläne](research/README.md).

## Versionsplan

- **1.0.x** – Fehler beheben und härten.
- **Jede Minor-Version ist ein eigenes großes Projekt.** Es dauert so lange, wie es dauert (auch einen Monat), und
  kommt erst, wenn es auf dem Niveau der besten Apps seiner Art ist. Bestehende Open-Source-Bausteine mit passender
  Lizenz werden genutzt, wo sie die beste Lösung sind.
- **Jedes Modul ist gleich ehrgeizig.** Kein Modul gilt als klein: Jede Zeile der Tabelle verlangt das Niveau der
  besten Apps ihrer Art, mit demselben Maßstab für Tests und Messung.
- **2.0.0** – alles auf 100 %: jede Logik vollständig getestet, alle Geräte- und Formatprüfungen über Wochen grün,
  keine offenen Fehler. Danach wird die Optik weiterentwickelt; mit ihr erscheint Ordo 2.0.

| Version | Projekt | Anspruch |
|---|---|---|
| 1.1.0 | **[Ordo Bilder](research/1.1-bilder.md)** | Fotostudio auf Augenhöhe mit Lightroom Mobile, Snapseed und der Samsung-Galerie: Galerie, Alben, Zeitleiste, Suche, RAW, HEIC, AVIF und JPEG XL, nicht-destruktive Bearbeitung, KI auf dem Gerät |
| 1.2.0–1.3.9 | **Musik, Video, Klang, Server, Datensicherheit** | veröffentlicht, siehe [Roadmap](ROADMAP.md) |
| 1.4.0 | **Neues Design** | zweites Design für die ganze App, umschaltbar; Klassisch bleibt |
| 1.5.0 | **[Ordo PDF](research/1.2-pdf.md) mit [Scanner](research/1.4-scanner.md) und Texterkennung** | so ruhig wie ReadEra, so viel wie Acrobat und Xodo, ohne Abo: lesen, suchen, markieren, Formulare, Unterschrift, Seiten ordnen und zusammenfügen; später Komprimieren, Umwandeln, vorhandenen Text ändern |
| 1.6.0 | **[Ordo Bridge (MCP)](research/1.7-bridge.md) und Ordo Share** | KI-Agenten am PC lesen freigegebene Ordner über WLAN, sicherer als jede Fernsteuerung, siehe unten; auf derselben Kopplung per QR-Code: Dateien zwischen Handy und PC ohne Konto und Cloud |
| 1.7.0 | **Suche in allem** | Dateinamen, Dokumente, PDF-Text, Text in Bildern, Musik, Video, Archive; Index nur auf dem Gerät, gebaut in Ruhe am Ladekabel, mit einem Tipp löschbar, der Tresor bleibt draußen |
| 1.8.0 | **Dokumente verstehen** | Rechnungen, Verträge und Fristen finden, sortieren und zusammenrechnen, lokal und mit Vorschau; dazu die **Landkarte**: was zusammengehört (gleiche Firma, Person oder Reise, Rechnung und Vertrag, ältere und neuere Fassung) |
| 1.9.0 | **Verlauf und Automationen** | jede Dateiaktion nachvollziehbar und, wo es geht, umkehrbar; darauf einfache Regeln („Wenn eine Rechnung kommt, dann …“) |
| 1.10.0 | **KI-Chat** | freies Gespräch mit dem Sprachmodell auf dem Gerät, offline und ohne Konto, auch über eigene Dateien: Er fragt den Index und die Landkarte, nennt die Datei und öffnet sie. Er lernt seinen Menschen kennen: Lieblingsordner, wie jemand Dinge nennt und ordnet, was wichtig ist. Das alles bleibt auf dem Gerät, ist als lesbare Liste einsehbar, einzeln löschbar und ganz abschaltbar; der Tresor bleibt außen vor |
| später | **[Notizen & Editor](research/1.3-notizen-editor.md)**, **[Rekorder](research/1.5-rekorder.md)**, **[Ordo Desktop](research/1.8-desktop.md)** | gleicher Anspruch, noch ohne Termin |
| 2.0.0 | **Alles auf 100 % + neue Optik** | |
| 3.0.0 | **[Ordo Schutz](research/3.0-schutz.md)** | Schutz für Eltern und Menschen, die neu mit dem Handy sind: Malware- und APK-Scanner, Stalkerware-Erkennung, Betrugs- und Phishing-Warnungen, Berechtigungsprüfung, Raumcheck auf versteckte Kameras, einfacher Modus, Familienhilfe über die Bridge |

**Reihenfolge und Maß:** Ein neues Projekt beginnt erst, wenn das vorige mit der besten Spezial-App mithält.

**Bewusst nicht in Ordo:** Browser, E-Mail, Passwortmanager, Wetter, Navigation, Taschenlampe und ein „Shredder“, der auf
Flash-Speicher nicht halten kann, was er verspricht. Sie machen Ordo größer, aber nicht besser, und ein Dateimanager muss
als Dateimanager erkennbar bleiben.

## KI überall, wo sie hilft

KI kommt in jedes Modul, wo sie einem Menschen konkret hilft: Freistellen, Texterkennung, Zusammenfassung, Mitschrift,
Schutzwarnungen. Die Modelle laufen auf dem Gerät, werden erst bei Bedarf geladen und teilen sich Laufzeiten, wo
Module dasselbe brauchen. Cloud-KI gibt es nur für eine Aktion, die man ausdrücklich wählt und vorher sieht. Die
gemeinsamen Modelle, Ladewege und Messregeln stehen im [KI-Gesamtplan](research/ki-gesamtplan.md).

## Sicherheit der Bridge

Kein Agent bekommt „alles“:

1. Kopplung nur mit einem Code, der auf dem Handy angezeigt wird.
2. Erst nur lesen (auflisten, suchen, ansehen).
3. Jede Änderung braucht eine Bestätigung auf dem Handy.
4. Löschen geht nur in den Papierkorb und ist umkehrbar.
5. Jede Aktion steht in einem sichtbaren Protokoll.
6. Ein Tipp trennt die Verbindung.
