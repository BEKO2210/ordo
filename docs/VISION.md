# Ordo – Vision

Ordo wird die eine App für alles, was man auf dem Handy mit Dateien und Medien macht: sicher, ohne Werbung, ohne
Tracking, Open Source (GPL-3.0). Was auf dem Gerät geht, bleibt auf dem Gerät; Cloud nur, wenn man sie für eine Aktion
ausdrücklich wählt.

Der laufende Stand steht in der [Roadmap](ROADMAP.md), die automatisch aus den GitHub-Meilensteinen entsteht. Hier
steht nur das Ziel.

## Versionsplan

- **1.0.x** – Fehler beheben und härten.
- **Jede Minor-Version ist ein eigenes großes Projekt.** Es dauert so lange, wie es dauert (auch einen Monat), und
  kommt erst, wenn es auf dem Niveau der besten Apps seiner Art ist. Bestehende Open-Source-Bausteine mit passender
  Lizenz werden genutzt, wo sie die beste Lösung sind.
- **2.0.0** – alles auf 100 %: jede Logik vollständig getestet, alle Geräte- und Formatprüfungen über Wochen grün,
  keine offenen Fehler. Danach wird die Optik weiterentwickelt; mit ihr erscheint Ordo 2.0.

| Version | Projekt | Anspruch |
|---|---|---|
| 1.1.0 | **Ordo Bilder** | Fotostudio statt Betrachter: Galerie, Alben, Zeitleiste, Suche; RAW, HEIC, AVIF, JPEG XL, 16 Bit; nicht-destruktive Bearbeitung mit Kurven, Tonwerten, HSL, selektiven Korrekturen, Retusche, Filtern und LUTs, Ebenen und Masken, Stapelbearbeitung; KI auf dem Gerät (Freistellen, Hochskalieren, Objekte entfernen) |
| 1.2.0 | **PDF** | Lesen, suchen, markieren, Notizen, Formulare ausfüllen und unterschreiben, zusammenfügen, teilen, komprimieren, Passwort; KI-Zusammenfassung |
| 1.3.0 | **Notizen & Editor** | Markdown mit Vorschau, Notizen mit Listen und Anhängen, Code-Editor mit Hervorhebung, JSON/YAML/XML prüfen und formatieren, Vergleich, große Dateien; KI zum Schreiben, Erklären, Umwandeln |
| 1.4.0 | **Scanner** | Kanten, Perspektive, Säubern, mehrseitige PDFs, Texterkennung, QR- und Barcodes |
| 1.5.0 | **Rekorder** | Hochwertige Aufnahme, Marken, Schnitt, Mitschrift und Zusammenfassung auf dem Gerät |
| 1.6.0 | **Browser** | Privat, Tracker- und Werbeblocker, Lesemodus, Downloads direkt in Ordo, Medien in Ordos eigenen Betrachtern |
| 1.7.0 | **Ordo Bridge (MCP)** | KI-Agenten (Claude Code, Codex, andere) steuern das Handy über WLAN – sicher, siehe unten |
| 1.8.0 | **Ordo Desktop** | Programm für Windows (.exe), Linux und macOS: Dateien verwalten, Handy live sehen, über die Bridge |
| 2.0.0 | **Alles auf 100 % + neue Optik** | |

## Sicherheit der Bridge

Kein Agent bekommt „alles“:

1. Kopplung nur mit einem Code, der auf dem Handy angezeigt wird.
2. Erst nur lesen (auflisten, suchen, ansehen).
3. Jede Änderung braucht eine Bestätigung auf dem Handy.
4. Löschen geht nur in den Papierkorb und ist umkehrbar.
5. Jede Aktion steht in einem sichtbaren Protokoll.
6. Ein Tipp trennt die Verbindung.
