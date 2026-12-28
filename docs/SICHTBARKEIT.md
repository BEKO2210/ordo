# Sichtbarkeit für Ordo

Stand: 28. Dezember 2026

Diese Datei ist die Arbeitsgrundlage für die öffentliche Auffindbarkeit von Ordo. Sie trennt klar zwischen dem, was auf der Website geändert wurde, und dem, was nur der Betreiber mit eigenen Konten oder Anträgen tun kann. Es gibt keine gekauften Bewertungen, keine bezahlten Beiträge, keine künstlichen Sterne und keine Bewertungsmanipulation. Auf Reddit wird in diesem Plan nicht gepostet: Das Betreiberkonto wird dort gefiltert. Wenn Reddit später eine Rolle spielt, darf das nur innerhalb der Regeln der jeweiligen Community und nicht über dieses Konto geschehen.

## Prüfung des Ausgangsstands

| Bereich | Vor dieser Änderung | Jetzt | Datei |
| --- | --- | --- | --- |
| Startseiten | Deutsch und Englisch hatten Titel, Beschreibung, Canonical, `hreflang` und JSON-LD mit `WebSite`, `MobileApplication` und `FAQPage`. Die MobileApplication nannte GitHub und Google Play als `sameAs`, aber keinen gemeinsamen Herausgeber. | Beide Startseiten haben denselben Personen-Herausgeber (`#publisher`), eine `WebPage`, die MobileApplication mit GitHub und Google Play als `sameAs` und eine FAQPage, die zur sichtbaren FAQ passt. Die vier Ratgeber stehen still im Footer. | `docs/index.html`, `docs/en/index.html` |
| Unterseiten | „Was ist neu“ hatte Canonical, `hreflang` und Open Graph, aber keine strukturierten Daten. Datenschutz und Impressum hatten nur Titel, Icon und CSS. | Alle sechs bestehenden Unterseiten haben `WebPage`, dieselbe Person als Herausgeber und eine `BreadcrumbList`. Datenschutz und Impressum haben zusätzlich Canonical, `hreflang`, Beschreibung und Robots-Angabe. | `docs/neu.html`, `docs/en/whats-new.html`, `docs/datenschutz.html`, `docs/privacy.html`, `docs/impressum.html`, `docs/imprint.html` |
| Themenseiten | Es gab keine Seiten zu Offline-KI, Datenschutz und Quelltext, Files by Google als Alternative oder Dateien und Medien. | Vier Themen je Sprache: `offline-ai-file-manager`, `private-open-source-file-manager`, `files-by-google-alternative`, `file-and-media-manager`. Jede hat eine direkte Antwort, belegte Funktionen, echte Screenshots mit Größenangabe, vier bis fünf sichtbare FAQ, passende FAQPage-Daten und Links zu Play und GitHub. | `docs/*.html`, `docs/en/*.html` |
| Vergleichstabelle | Keine Vergleichsseite. | Die Ordo-Spalte ist aus README und Website gefüllt. Die Spalte für Files by Google enthält ausschließlich `<!-- FACT: ... -->`-Kommentare. Es steht dort keine ungeprüfte Aussage über eine andere App. | `docs/files-by-google-alternative.html`, `docs/en/files-by-google-alternative.html` |
| Maschinenlesbare Übersicht | Es gab keine `llms.txt`. | `docs/llms.txt` beschreibt Ordo kurz, nennt Entwickler, Lizenz, Preis, Android-Version, veröffentlichte Funktionen, Datenschutz, Sprachen und Links. Geplante Themen stehen nur im getrennten Block „Planned, not in the app yet“. | `docs/llms.txt` |
| Sitemap | Acht URLs, ohne `lastmod`. | 16 URLs mit `lastmod` 2026-12-28 und vollständigen Alternates für Deutsch, Englisch und `x-default`. | `docs/sitemap.xml` |
| Technik und Datenschutz | Nur lokale Schrift und Stylesheets; keine externen Schriftdienste, Skripte oder Tracker. | Die neuen Seiten sind ohne JavaScript vollständig. Sie laden weiterhin nur lokale Dateien. Auf neuen Seiten wurden keine ausführbaren Skripte, Cookies oder externen Anfragen ergänzt. | `docs/landing.css` und die acht neuen HTML-Dateien |

### Offene Abweichung im Ausgangsbestand

Die Versionshistorien in `docs/neu.html` und `docs/en/whats-new.html` beginnen derzeit mit 1.3.8, während README und Badge 1.3.9 nennen. Diese Änderung hat die Versionshistorie nicht neu geschrieben. Vor einer größeren Verbreitungsaktion sollte der Betreiber den Eintrag für 1.3.9 aus den veröffentlichten Änderungen ergänzen. Bis dahin sollte keine Kampagne „aktuell 1.3.9“ mit einem Link auf eine Historienseite verbinden, die bei 1.3.8 beginnt.

## Was nur der Betreiber tun kann

Die folgenden Schritte brauchen ein Konto, eine Inhaberbestätigung oder eine Einreichung im Namen des Projekts. Sie können nicht aus dem Repository heraus erledigt werden:

1. **Google Search Console:** Inhaberschaft der Domain bestätigen, die Sitemap einreichen, wichtige URLs prüfen und die Seitenleistung beobachten.
2. **Bing Webmaster Tools:** Die bestätigte Search-Console-Property importieren und kontrollieren, ob Sitemap und Seiten übernommen wurden.
3. **F-Droid:** Aufnahme beantragen. F-Droid prüft unter anderem, dass keine Tracker enthalten sind und dass aus Quelltext gebaut wird, nicht aus vorgefertigten Binärdateien; Ausnahmen müssen nach der jeweils aktuellen F-Droid-Regel belegt sein. Wegen der nativen Bausteine und von llama.cpp muss der Betreiber die Bauwege und Abhängigkeiten zuerst selbst prüfen. Vorher darf nicht behauptet werden, Ordo erfülle die Aufnahmekriterien bereits.
4. **AlternativeTo:** Einen ehrlichen Eintrag anlegen oder beanspruchen. Keine Bewertungen, keine erfundenen Alternativen und keine Texte über andere Apps ohne offizielle Quelle.
5. **Product Hunt:** Einen Launch vorbereiten und genau einmal durchführen. Keine gekauften Stimmen, keine gefälschten Kommentare und keine erfundenen Nutzerzahlen.
6. **Hacker News „Show HN“:** Einmal posten, wenn die Seite und die App getestet sind. Grenzen und Einschränkungen nennen. Keine Abstimmungsmanipulation.
7. **XDA und Android-Blogs:** Persönlich anfragen und offen sagen, dass man der Entwickler ist. Keine bezahlte Platzierung, keine falschen Angaben und keine erfundenen Testberichte.
8. **YouTube:** Ein eigenes Demo-Video veröffentlichen und in die Beschreibung auf Website, Play und GitHub verlinken. Keine gekauften Aufrufe oder Kommentare.

## Acht-Wochen-Plan

Die Reihenfolge startet mit Dingen, die schnell messbar sind, und beginnt F-Droid früh, weil eine Aufnahme Zeit braucht. Jede Woche hat einen fertigen englischen Text. Der Betreiber sagt darin ausdrücklich, dass er der Entwickler von Ordo ist.

### Woche 1 – Google Search Console

**Aufgaben:** Property bestätigen, `https://beko2210.github.io/ordo/sitemap.xml` einreichen, die Startseiten und die acht Themenseiten per URL-Prüfung testen. In der Leistungsansicht nach Seiten und Ländern schauen. Noch keine Zahlen als Erfolg verkaufen.

**Fertiger englischer Text (falls eine Beschreibung oder Rückfrage einen Projekthintergrund braucht):**

```text
Hi Google Search Console team,

I’m Belkis Aslani, the developer of Ordo. Ordo is a free, open-source Android file manager under GPL-3.0-or-later, available on Google Play and documented at https://beko2210.github.io/ordo/. I am verifying https://beko2210.github.io/ordo/ so I can submit its sitemap and monitor indexing. The site has German and English pages, canonical URLs, hreflang alternates and JSON-LD structured data.

Thank you.
```

### Woche 2 – Bing Webmaster Tools per Import

**Aufgaben:** Die Google-Search-Console-Property in Bing Webmaster Tools importieren. Prüfen, ob die Sitemap und die 16 URLs vorhanden sind. Bing zeigt eigene Impressionen und Klicks; getrennt von Google notieren.

**Fertiger englischer Text (als Website-Beschreibung, falls Bing danach fragt):**

```text
Hi Bing Webmaster Tools team,

I’m Belkis Aslani, the developer of Ordo. Ordo is a free, open-source Android file manager with optional on-device AI, a picture editor, music and video players, storage analysis, a vault and backup. It supports Android 7.0 and later. There are no ads, tracking or analytics, and the source code is on GitHub.

The site is available in German at https://beko2210.github.io/ordo/ and in English at https://beko2210.github.io/ordo/en/. The sitemap is https://beko2210.github.io/ordo/sitemap.xml.
```

### Woche 3 – F-Droid prüfen und beantragen

**Aufgaben:** Vor dem Antrag die aktuelle F-Droid-Aufnahmerichtlinie lesen. Tracker-Scanner auf das eigene Repository anwenden und dokumentieren. Alle Abhängigkeiten und nativen Bausteine darauf prüfen, ob sie aus Quelltext gebaut werden können. Erst danach ein Issue mit Bauanleitung und Lizenz öffnen. Wenn eine Abhängigkeit die Regeln nicht erfüllt, ist „nicht bereit“ das ehrliche Ergebnis.

**Fertiger englischer Text für das F-Droid-Issue:**

```text
Hi F-Droid team,

I’m Belkis Aslani, the developer of Ordo. I would like to submit Ordo for F-Droid inclusion. Ordo is a free Android file manager licensed under GPL-3.0-or-later; the source code is at https://github.com/BEKO2210/ordo and the website is https://beko2210.github.io/ordo/.

I understand that F-Droid checks for trackers and requires builds from source rather than prebuilt binaries, except where its current policy allows a documented exception. I have not assumed that Ordo already meets every rule. I am checking the native components, dependencies and build instructions, including llama.cpp, and I can provide a reproducible build setup and the metadata you need. Please tell me the current requirements and the right place to open the inclusion request.

Thank you.
```

### Woche 4 – AlternativeTo

**Aufgaben:** Einen Eintrag für Ordo anlegen oder beanspruchen. Nur belegte Eigenschaften verwenden. Die Vergleichsseite darf verlinkt werden, solange die Spalte für Files by Google leer bleibt. Keine Bewertungen schreiben lassen und keine Bewertungen kaufen.

**Fertiger englischer Text für den Eintrag:**

```text
Hi AlternativeTo moderators,

I’m Belkis Aslani, the developer of Ordo. Please use this description for the Ordo listing:

Ordo is a free, open-source Android file manager licensed under GPL-3.0-or-later. It includes file management, storage analysis, ZIP/TAR/7z archives, FTP/SFTP/SMB/WebDAV, a 10-band-equalizer music player, a video player with subtitles and casting, a non-destructive picture editor, an AES-256-GCM vault and ZIP backups. Optional AI commands run on the phone after a one-time model download, but need a 64-bit Arm phone with Armv8.2 dot-product support and at least 10 GB RAM. Ordo supports Android 7.0 and later.

There are no ads, tracking, analytics or in-app purchases. The source is at https://github.com/BEKO2210/ordo and the app is on Google Play at https://play.google.com/store/apps/details?id=com.beko2210.ordo. Any listing text should stay factual; please do not add ratings or claims I have not verified.
```

### Woche 5 – YouTube-Demo

**Aufgaben:** Ein kurzes, ruhiges Bildschirmvideo aufnehmen: Datei suchen, Bild bearbeiten, Musik abspielen, Video mit Untertitel, Tresor und eine KI-Vorschau. Keine Messwerte einblenden, die nicht gemessen wurden. Video in Dienstags–Donnerstag-Fenstern veröffentlichen und in die eigenen Seiten einbinden, sobald es online ist.

**Fertiger englischer Text für Titel und Beschreibung:**

```text
Title: Ordo — free open-source Android file manager with on-device AI

I’m Belkis Aslani, the developer of Ordo. This demonstration shows the released Android app: folders and storage, Ordo Images and its non-destructive editor, Ordo Music, Ordo Video with subtitles, the encrypted vault and an AI command preview that waits for confirmation.

Ordo is free under GPL-3.0-or-later, with no ads, tracking or in-app purchases. It supports Android 7.0 and later. AI commands are optional and need a compatible 64-bit Arm phone with at least 10 GB RAM; the model takes a one-time download of about 2.6 GB and then runs on the phone.

Website: https://beko2210.github.io/ordo/en/
Google Play: https://play.google.com/store/apps/details?id=com.beko2210.ordo
Source: https://github.com/BEKO2210/ordo
```

### Woche 6 – Product Hunt

**Aufgaben:** Die Launch-Seite mit ehrlichen Screenshots, Grenzen und Lizenz vorbereiten. Am Launch-Tag Fragen im Kommentarbereich beantworten. Keine Menschen bitten, künstlich zu kommentieren oder abzustimmen. Wenn die Woche schlecht läuft, bleibt das ein Messwert und kein Grund für gekaufte Reichweite.

**Fertiger englischer Text als Maker-Kommentar:**

```text
Hi Product Hunt,

I’m Belkis Aslani, the developer of Ordo. Ordo is a local Android file manager that also handles pictures, music and video, without needing a cloud account, ads or tracking.

Ordo is free and open source under GPL-3.0-or-later. It includes file management, storage analysis, archives, FTP/SFTP/SMB/WebDAV, a 10-band-equalizer music player, a subtitle-capable video player with casting, a non-destructive picture editor, an AES-256-GCM vault and ZIP backups. AI commands are optional and run on the phone after a one-time model download; they need a compatible arm64 phone with at least 10 GB RAM. Everything else starts at Android 7.0.

No cloud account is required. Network features run only for actions the user chooses. The source is at https://github.com/BEKO2210/ordo and the app is on Google Play. I’m happy to answer questions about what works today and what does not.
```

### Woche 7 – Hacker News „Show HN“

**Aufgaben:** Einmal posten, nicht mehrfach mit wechselnden Titeln. Vorher prüfen, dass die Startseite auf dem Handy funktioniert. Auf technische Fragen direkt antworten, Fehler zugeben und keine Nutzerzahlen erfinden. Keine Freunde organisieren Abstimmungen.

**Fertiger englischer Show-HN-Beitrag:**

```text
Title: Show HN: Ordo – free, open-source Android file manager with on-device AI

Hi HN,

I’m Belkis Aslani, the developer of Ordo. Ordo is a free Android file manager under GPL-3.0-or-later. It started as a fork of Material Files by Hai Zhang. Music, video, the picture editor, AI assistant, storage analysis, vault and backups were written for Ordo.

Released features include ZIP/TAR/7z archives, FTP/SFTP/SMB/WebDAV, storage analysis, a 10-band-equalizer music player, a video player with subtitles and Chromecast, a non-destructive picture editor and an AES-256-GCM vault. Optional AI commands turn English or German requests into a file plan, show the file list, wait for confirmation and can be undone. The model runs locally after a one-time download of about 2.6 GB.

Limits: it is Android only, local files and media need no cloud account, and AI commands need a 64-bit Arm phone with Armv8.2 dot-product support and at least 10 GB RAM. Nothing is sent to the developer, and there are no ads or analytics.

Website: https://beko2210.github.io/ordo/en/
Source: https://github.com/BEKO2210/ordo
Google Play: https://play.google.com/store/apps/details?id=com.beko2210.ordo

Feedback on the source, the build and the public claims is welcome.
```

### Woche 8 – XDA und Android-Blogs

**Aufgaben:** Eine kleine, persönliche Liste von Redaktionen erstellen, die über Android-Dateimanager, Datenschutz oder lokale KI schreiben. Individuelle Mails senden, keine Massenkopie ohne Bezug. Keine bezahlten Artikel und keine zugesicherte Berichterstattung anbieten. Auf Rückfragen mit Quelltext, Screenshots und den Grenzen der App antworten.

**Fertiger englischer Text für eine Anfrage:**

```text
Subject: Developer pitch: Ordo, a free open-source Android file manager with on-device AI

Hi [name],

I’m Belkis Aslani, the developer of Ordo. I’m writing because [personal reason for this publication] and because Ordo may fit your Android or privacy coverage.

Ordo is a free, open-source Android file manager licensed under GPL-3.0-or-later. It combines local file management, storage analysis, archives, FTP/SFTP/SMB/WebDAV, a music player with a 10-band equalizer, a video player with subtitles and casting, a non-destructive picture editor, an AES-256-GCM vault and ZIP backups. Optional AI commands run on the phone after a one-time model download. Ordo supports Android 7.0 and later; AI commands need a 64-bit Arm phone with Armv8.2 dot-product support and at least 10 GB RAM.

There are no ads, tracking, analytics or in-app purchases. The source is at https://github.com/BEKO2210/ordo, the Google Play listing is https://play.google.com/store/apps/details?id=com.beko2210.ordo and the website is https://beko2210.github.io/ordo/en/. I can provide clean screenshots, a short demo video and answers about the limits. I am not asking for a paid placement or a guaranteed review.

Thank you for your time.
Belkis Aslani
Developer of Ordo
```

## Messwerte und wo sie stehen

Die Website hat weiterhin keine Besucherauswertung. Deshalb sind die AI-Verweise heute nicht messbar. Wer sie später erfassen möchte, braucht entweder Zugriff auf Server-Logs bei einem anderen Hosting oder einen datenschutzfreundlichen Statistikdienst mit Referrer-Auswertung. Das wäre eine eigene Betreiberentscheidung und müsste vorher in der Datenschutzerklärung stehen. In dieser Änderung wurde kein Tracker ergänzt.

| Kennzahl | Wofür sie hilft | Wo ablesen | Ausgangswert |
| --- | --- | --- | --- |
| Indexierte Seiten | Zeigt, ob Google die deutschen und englischen Seiten überhaupt aufnimmt. | Google Search Console → Indexierung → Seiten; zusätzlich Bing Webmaster Tools → Index Explorer. | Noch nicht eingetragen. |
| Impressionen | Zeigt, für welche Suchanfragen Ordo erscheint, auch ohne Klick. | Google Search Console → Leistung; Bing Webmaster Tools → Search Performance. | Noch nicht eingetragen. |
| Klicks | Zeigt, welche Seiten und Suchanfragen Menschen wirklich öffnen. | Google Search Console → Leistung; Bing Webmaster Tools → Search Performance. | Noch nicht eingetragen. |
| Besuche von `chatgpt.com` | Zeigt, ob ChatGPT Antworten auf die Website führen. | Heute nicht messbar: GitHub Pages bietet keine zugänglichen Zugriffs-Logs und die Seite hat keine Auswertung. Später nur in Server-Logs oder einem ausdrücklich ergänzten, datenschutzfreundlichen Referrer-Bericht. | Nicht verfügbar; keine Zahl erfinden. |
| Besuche von `perplexity.ai` | Zeigt, ob Perplexity Antworten auf die Website führen. | Gleiche Quelle wie oben: heute nicht messbar; später Referrer-Bericht nur mit passender Datenschutzgrundlage. | Nicht verfügbar; keine Zahl erfinden. |
| Besuche von `copilot` | Zeigt, ob Microsoft Copilot Ordo zitiert oder verlinkt. | Gleiche Quelle wie oben: heute nicht messbar; später Referrer-Bericht nur mit passender Datenschutzgrundlage. | Nicht verfügbar; keine Zahl erfinden. |
| Besuche von `gemini` | Zeigt, ob Gemini Ordo zitiert oder verlinkt. | Gleiche Quelle wie oben: heute nicht messbar; später Referrer-Bericht nur mit passender Datenschutzgrundlage. | Nicht verfügbar; keine Zahl erfinden. |
| Erwähnungen | Zeigt unabhängige Artikel, Videos und Diskussionen. | Manuelle Suche nach „Ordo Android“ und nach dem genauen Namen; geprüfte Links in einer Liste im Projekt festhalten. Keine automatische Behauptung über Reichweite. | Noch nicht eingetragen. |
| Store-Umwandlung | Zeigt, wie viele Besucher der Play-Seite installieren. | Google Play Console → Store-Analyse → Umwandlung von Store-Besuchen zu Installationen. | Noch nicht eingetragen. |
| Installationen | Zeigt die tatsächliche Verteilung über Google Play und, falls aufgenommen, F-Droid. | Google Play Console → Statistiken → Installationen; nach Aufnahme zusätzlich die F-Droid-Statistik. Google liefert dem Betreiber laut Datenschutzerklärung nur zusammengefasste Zahlen. | Noch nicht eingetragen. |
| Bindung | Zeigt, ob Menschen die App nach der Installation weiter nutzen. | Google Play Console → Statistiken → wiederkehrende bzw. erhaltene Installationen; Bezeichnungen können sich ändern. Keine In-App-Analyse ergänzen. | Noch nicht eingetragen. |

## Priorisierte Roadmap

1. **P0 – vor jeder Kampagne:** Die offene Versionslücke zwischen 1.3.9 im README und 1.3.8 in den Versionshistorien schließen. Google Search Console und Bing einrichten. F-Droid-Regeln für Tracker und vorgefertigte Binärdateien prüfen. Alle Aussagen über Files by Google bleiben leer, bis eine offizielle Quelle geprüft wurde.
2. **P1 – schnelle, ehrliche Sichtbarkeit:** YouTube-Demo aufnehmen und AlternativeTo-Eintrag anlegen. Beide verweisen auf die veröffentlichte App, nicht auf geplante Funktionen.
3. **P2 – zwei kontrollierte Starts:** Product Hunt und Hacker News nur mit getesteter Startseite, ehrlichen Grenzen und ohne Stimmenmanipulation. Nach jedem Start 48 Stunden für echte Rückfragen reservieren.
4. **P3 – Redaktion und Lernen:** XDA- und Android-Blog-Anfragen individuell versenden. Danach die Search-Console-Daten nach Seiten und Suchanfragen lesen und bestehende Seiten mit belegten Antworten verbessern, statt immer neue Seiten anzulegen.
5. **P4 – nur bei Bedarf:** Wenn AI-Verweise und organische Besuche wichtig werden, eine datenschutzfreundliche Messung mit Server-Logs prüfen und zuerst die Datenschutzerklärung anpassen. Keine externen Skripte, keine Tracker und keine gekauften Reichweiten.

## Grenzen dieser Änderung

- Die vier neuen Themen sind veröffentlichte Funktionen. Geplante Punkte stehen nur unter „Planned, not in the app yet“ beziehungsweise „Geplant, noch nicht in der App“ und nicht in Titeln, Beschreibungen, strukturierten Daten oder der Funktionsliste von `llms.txt`.
- Die Vergleichsseite behauptet nichts über Files by Google. Die acht leeren Tabellenzellen sind Kommentare für die spätere Prüfung.
- Es gibt keine erfundenen Zahlen, Bewertungen, Auszeichnungen, Nutzerzahlen oder Messwerte. Wo ein Wert nicht messbar ist, steht das ausdrücklich in der Tabelle.
- Die Website bleibt statisches HTML ohne externe Schriftquellen, ausführbare Skripte, Cookies oder Tracker. Die neuen Seiten funktionieren ohne JavaScript.
