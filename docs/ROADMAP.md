# Ordo – Roadmap

<!-- Automatisch von utils/roadmap.py aus GitHub-Daten und utils/coverage-check.py erzeugt. Nicht von Hand ändern. -->

Ordos Versionsplan: **1.0.x** bringt Fehlerbehebungen und Härtung. Jede Minor-Version hat ein großes Thema: **1.1.0 Ordo Bilder**, **1.2.0 PDF**, … **2.0.0** bedeutet 100 % Abdeckung in allen unten aufgeführten Paketen; danach erscheint die visuelle Überarbeitung als Ordo 2.0. Das Ziel hinter allen Versionen steht in der [Vision](VISION.md).

Stand der neuesten Quelldaten: **2026-12-11**.

## Aktuelle Version

[v1\.0\.6](https://github.com/BEKO2210/ordo/releases/tag/v1.0.6) – Ordo 1\.0\.6 (2026-12-09)

## Nächster Meilenstein: [1\.0\.7](https://github.com/BEKO2210/ordo/milestone/1)

Fortschritt: `▓▓▓▓▓ 3/3`

Fixes since 1.0.6; release blocker: opening files inside archives

Offene Issues:
- Keine.

## [1\.0\.8](https://github.com/BEKO2210/ordo/milestone/2)

Fortschritt: `▓▓▓▓░ 12/14`

Hardening: remaining bugs from the device and format tests, coverage

Issues:
- [\#294 Music: gapless FLAC and MP3 parts leave a gap with Klang off](https://github.com/BEKO2210/ordo/issues/294) · geschlossen
- [\#295 Klang: 5\.1 at 48 kHz with loudness levelling still runs the full true\-peak detection](https://github.com/BEKO2210/ordo/issues/295) · geschlossen
- [\#296 Trash: video thumbnails](https://github.com/BEKO2210/ordo/issues/296) · geschlossen
- [\#297 AI commands: two known rule errors in CommandRules](https://github.com/BEKO2210/ordo/issues/297) · geschlossen
- [\#301 Archive: WriteArchive\.DataOutputStream\.write\(Int\) drops the byte](https://github.com/BEKO2210/ordo/issues/301) · geschlossen
- [\#303 Video: media keys \(headset pause\) do not reach the playing video](https://github.com/BEKO2210/ordo/issues/303) · offen
- [\#307 Screenshots from the device tests feed README and roadmap automatically](https://github.com/BEKO2210/ordo/issues/307) · geschlossen
- [\#315 Home: let users hide categories they do not want to see](https://github.com/BEKO2210/ordo/issues/315) · geschlossen · `enhancement`
- [\#328 README pictures: the launcher shot shows other apps installed on the emulator](https://github.com/BEKO2210/ordo/issues/328) · offen

## [1\.1\.0 – Ordo Bilder](https://github.com/BEKO2210/ordo/milestone/3)

Fortschritt: `░░░░░ 0/0`

A full photo studio, not just a viewer: gallery with albums, timeline, map and search; fast viewer (RAW, HEIC, AVIF, JPEG XL, animated, 16-bit); non-destructive editor with crop/rotate/perspective, curves, levels, HSL, white balance, selective adjustments, healing, filters and LUTs, text and drawing, layers and masks, batch edits; on-device AI (background removal, upscaling, object eraser, auto-enhance). Reuse GPL-compatible open source wherever it is the best.

Issues:
- Keine.

## [1\.2\.0 – PDF](https://github.com/BEKO2210/ordo/milestone/4)

Fortschritt: `░░░░░ 0/0`

A complete PDF suite: fast reader with search, outline, night mode, reflow; highlights, notes, ink; fill and sign forms; merge, split, reorder, compress, password; images to PDF; on-device AI summary and questions about a document.

Issues:
- Keine.

## [1\.3\.0 – Notizen &amp; Editor](https://github.com/BEKO2210/ordo/milestone/6)

Fortschritt: `░░░░░ 0/0`

Notes and a real editor: Markdown with live preview, rich notes with checklists and attachments, code editor with syntax highlighting for common languages, JSON/YAML/XML validate-format-query, diff, large files; on-device AI to write, explain, fix and convert.

Issues:
- Keine.

## [1\.4\.0 – Scanner](https://github.com/BEKO2210/ordo/milestone/7)

Fortschritt: `░░░░░ 0/0`

Camera scanner at app-store level: edge detection, perspective, cleanup, multi-page to PDF, on-device OCR (searchable PDF, copy text), QR and barcode reading and creating, ID/receipt modes.

Issues:
- Keine.

## [1\.5\.0 – Rekorder](https://github.com/BEKO2210/ordo/milestone/8)

Fortschritt: `░░░░░ 0/0`

Voice recorder with high-quality formats, markers, trimming, background recording, on-device transcription and summaries, speaker labels where possible.

Issues:
- Keine.

## [1\.6\.0 – Browser](https://github.com/BEKO2210/ordo/milestone/9)

Fortschritt: `░░░░░ 0/0`

Private browser: tracker and ad blocking, reader mode, downloads straight into Ordo's folders, tabs, bookmarks, no telemetry; files and media from the web open in Ordo's own viewers.

Issues:
- Keine.

## [1\.7\.0 – Ordo Bridge \(MCP\)](https://github.com/BEKO2210/ordo/milestone/10)

Fortschritt: `░░░░░ 0/0`

Connect AI agents (Claude Code, Codex, others) to the phone over Wi-Fi via MCP: pairing code, read-only first, every change confirmed on the phone, delete only to the trash, visible audit log, one-tap disconnect.

Issues:
- Keine.

## [1\.8\.0 – Ordo Desktop](https://github.com/BEKO2210/ordo/milestone/11)

Fortschritt: `░░░░░ 0/0`

Desktop companion for Windows (.exe), Linux and macOS: manage the phone's files over the Bridge, live view of the phone screen, drag and drop, same confirmations and audit log.

Issues:
- Keine.

## [2\.0\.0](https://github.com/BEKO2210/ordo/milestone/5)

Fortschritt: `░░░░░ 0/1`

Everything at 100 %: all logic packages fully covered, every device and format suite green for weeks, no open bugs; then the visual overhaul ships as 2.0

Issues:
- [\#298 Hardening: logic packages to at least 80 % line coverage](https://github.com/BEKO2210/ordo/issues/298) · offen

## [3\.0\.0 – Ordo Schutz](https://github.com/BEKO2210/ordo/milestone/12)

Fortschritt: `░░░░░ 0/0`

Protection for people who are not tech-savvy (parents, grandparents): on-device malware/APK scanner, stalkerware and spy-app detection (Spyhound know-how), scam and phishing link warnings in browser and downloads, permission audit (camera, microphone, location, accessibility, device admin), room check for hidden cameras (camhound), a simple safe mode with confirmations, and remote help for family over Ordo Bridge. Nothing leaves the phone without consent.

Issues:
- Keine.

## Veröffentlichte Versionen

- [v1\.0\.6](https://github.com/BEKO2210/ordo/releases/tag/v1.0.6) (2026-12-09) – Ordo 1\.0\.6: \*\*Ordo 1\.0\.6\*\* – a stability update: crashes found by long random\-input runs fixed, plus visual polish\.
- [v1\.0\.5](https://github.com/BEKO2210/ordo/releases/tag/v1.0.5) (2026-12-08) – Ordo 1\.0\.5: \*\*Ordo 1\.0\.5\*\* – a careful round: every area walked on real devices, the faults found fixed\.
- [v1\.0\.4](https://github.com/BEKO2210/ordo/releases/tag/v1.0.4) (2026-12-06) – Ordo 1\.0\.4: \*\*Ordo 1\.0\.4\*\* – audiobooks, video and more protection\.
- [v1\.0\.3](https://github.com/BEKO2210/ordo/releases/tag/v1.0.3) (2026-12-04) – Ordo 1\.0\.3: \*\*Ordo 1\.0\.3\*\* – three wishes from the community \(\#264, \#241, \#230\)\.
- [v1\.0\.2](https://github.com/BEKO2210/ordo/releases/tag/v1.0.2) (2026-12-03) – Ordo 1\.0\.2: \*\*Ordo 1\.0\.2\*\* – two wishes from the community \(\#258, \#259\)\.
- [v1\.0\.1](https://github.com/BEKO2210/ordo/releases/tag/v1.0.1) (2026-12-03) – Ordo 1\.0\.1: \*\*Ordo 1\.0\.1\*\* – four wishes from the community \(\#245\), faster lists and deleting from the viewers\.
- [v1\.0\.0](https://github.com/BEKO2210/ordo/releases/tag/v1.0.0) (2026-12-01) – Ordo 1\.0\.0: \*\*Ordo 1\.0\.0 – the first public release\.\*\* Google approved Ordo for production on 1 December 2026\.
- [v0\.19\.3](https://github.com/BEKO2210/ordo/releases/tag/v0.19.3) (2026-11-28) – Ordo 0\.19\.3: \*\*Test build 0\.19\.3\*\* \(in Play closed testing\)
- [v0\.19\.2](https://github.com/BEKO2210/ordo/releases/tag/v0.19.2) (2026-11-28) – Ordo 0\.19\.2: \*\*Test build 0\.19\.2\*\* \(in Play closed testing\)
- [v0\.19\.1](https://github.com/BEKO2210/ordo/releases/tag/v0.19.1) (2026-11-27) – Ordo 0\.19\.1: \*\*Test build 0\.19\.1\*\* \(in Play closed testing\)
- [v0\.19\.0](https://github.com/BEKO2210/ordo/releases/tag/v0.19.0) (2026-11-26) – Ordo 0\.19\.0 – release candidate for 1\.0: \*\*Release candidate for Ordo 1\.0\*\* \(in Play closed testing\)
- [v0\.18\.3](https://github.com/BEKO2210/ordo/releases/tag/v0.18.3) (2026-11-25) – Ordo 0\.18\.3: \*\*Test build 0\.18\.3\*\* \(in Play closed testing\) – smoother and safer
- [v0\.18\.2](https://github.com/BEKO2210/ordo/releases/tag/v0.18.2) (2026-11-23) – Ordo 0\.18\.2: \*\*Test build 0\.18\.2\*\* \(in Play closed testing\) – reliability update
- [v0\.18\.1](https://github.com/BEKO2210/ordo/releases/tag/v0.18.1) (2026-11-22) – Ordo 0\.18\.1: \*\*Test build 0\.18\.1\*\* \(in Play closed testing\) – stability update before 1\.0\.0
- [v0\.18\.0](https://github.com/BEKO2210/ordo/releases/tag/v0.18.0) (2026-11-21) – Ordo 0\.18\.0: \*\*Test build 0\.18\.0\*\* \(in Play closed testing\)
- [v0\.17\.0](https://github.com/BEKO2210/ordo/releases/tag/v0.17.0) (2026-11-21) – Ordo 0\.17\.0: \*\*Test build 0\.17\.0\*\* \(in Play closed testing\)
- [v0\.16\.1](https://github.com/BEKO2210/ordo/releases/tag/v0.16.1) (2026-11-20) – Ordo 0\.16\.1: \*\*Fix release 0\.16\.1\*\* \(in Play closed testing\)
- [v0\.16\.0](https://github.com/BEKO2210/ordo/releases/tag/v0.16.0) (2026-11-20) – Ordo 0\.16\.0: \*\*Test build 0\.16\.0\*\* \(in Play closed testing\)
- [v0\.15\.0](https://github.com/BEKO2210/ordo/releases/tag/v0.15.0) (2026-11-19) – Ordo 0\.15\.0: \*\*Test build 0\.15\.0\*\* \(in Play closed testing\)
- [v0\.14\.4](https://github.com/BEKO2210/ordo/releases/tag/v0.14.4) (2026-11-19) – Ordo 0\.14\.4: \*\*Test build 0\.14\.4\*\* \(in Play closed testing\)
- [v0\.14\.2](https://github.com/BEKO2210/ordo/releases/tag/v0.14.2) (2026-11-18) – Ordo 0\.14\.2: \*\*Test build 0\.14\.2\*\* \(also in Play closed testing\)
- [v0\.14\.1](https://github.com/BEKO2210/ordo/releases/tag/v0.14.1) (2026-11-18) – Ordo 0\.14\.1: \*\*Test build 0\.14\.1\*\*
- [v0\.14\.0](https://github.com/BEKO2210/ordo/releases/tag/v0.14.0) (2026-11-18) – Ordo 0\.14\.0: \*\*Test build 0\.14\.0\*\* \(in Play closed testing\)
- [v0\.13\.3](https://github.com/BEKO2210/ordo/releases/tag/v0.13.3) (2026-11-17) – Ordo 0\.13\.3: \*\*Test build 0\.13\.3\*\*
- [v0\.13\.2](https://github.com/BEKO2210/ordo/releases/tag/v0.13.2) (2026-11-17) – Ordo 0\.13\.2: \*\*Test build 0\.13\.2\*\*
- [v0\.13\.1](https://github.com/BEKO2210/ordo/releases/tag/v0.13.1) (2026-11-17) – Ordo 0\.13\.1: Testversion – installiert sich über 0\.13\.0 und 0\.12\.0 \(APK aus GitHub\)\.
- [v0\.13\.0](https://github.com/BEKO2210/ordo/releases/tag/v0.13.0) (2026-11-17) – Ordo 0\.13\.0: Testversion – installiert sich über 0\.12\.0 \(APK aus GitHub\)\. Dieselbe Version geht in den geschlossenen Test auf Google Play\.
- [v0\.12\.0](https://github.com/BEKO2210/ordo/releases/tag/v0.12.0) (2026-11-16) – Ordo 0\.12\.0: Testversion – installiert sich über 0\.11\.1 \(APK aus GitHub\)\. Dieselbe Version liegt im geschlossenen Test auf Google Play\.
- [v0\.11\.1](https://github.com/BEKO2210/ordo/releases/tag/v0.11.1) (2026-11-16) – Ordo 0\.11\.1: Testversion – installiert sich über 0\.11\.0 \(APK aus GitHub\)\. Dieselbe Version liegt im geschlossenen Test auf Google Play\.
- [v0\.11\.0](https://github.com/BEKO2210/ordo/releases/tag/v0.11.0) (2026-11-16) – Ordo 0\.11\.0: Testversion – installiert sich über 0\.10\.0 \(APK aus GitHub\)\. Dieselbe Version liegt im geschlossenen Test auf Google Play\.
- [v0\.10\.0](https://github.com/BEKO2210/ordo/releases/tag/v0.10.0) (2026-11-16) – Ordo 0\.10\.0: Testversion – installiert sich über 0\.9\.1 \(APK aus GitHub\)\. Dieselbe Version geht automatisch in den geschlossenen Test auf Google Play\.
- [v0\.9\.1](https://github.com/BEKO2210/ordo/releases/tag/v0.9.1) (2026-11-16) – Ordo 0\.9\.1: Testversion – installiert sich über 0\.9\.0 \(APK aus GitHub\)\. Dieselbe Version geht automatisch in den geschlossenen Test auf Google Play\.
- [v0\.9\.0](https://github.com/BEKO2210/ordo/releases/tag/v0.9.0) (2026-11-16) – Ordo 0\.9\.0: Testversion – installiert sich über 0\.8\.1\. Dieselbe Version geht automatisch in den geschlossenen Test auf Google Play\.
- [play\-review\-videos](https://github.com/BEKO2210/ordo/releases/tag/play-review-videos) (2026-11-15) – Play review videos: Screen recordings for the Google Play permission declarations \(demo data\)\.
- [v0\.8\.1](https://github.com/BEKO2210/ordo/releases/tag/v0.8.1) (2026-11-15) – Ordo 0\.8\.1: Testversion – installiert sich über 0\.8\.0\. Dieselbe Version liegt im geschlossenen Test auf Google Play \(versionCode 18\)\.
- [v0\.8\.0](https://github.com/BEKO2210/ordo/releases/tag/v0.8.0) (2026-11-15) – Ordo 0\.8\.0: Testversion – installiert sich über 0\.7\.1\.
- [v0\.7\.1](https://github.com/BEKO2210/ordo/releases/tag/v0.7.1) (2026-11-15) – Ordo 0\.7\.1: Testversion – installiert sich über 0\.7\.0\.
- [v0\.7\.0](https://github.com/BEKO2210/ordo/releases/tag/v0.7.0) (2026-11-15) – Ordo 0\.7\.0: Testversion – installiert sich über 0\.6\.0\.
- [v0\.6\.0](https://github.com/BEKO2210/ordo/releases/tag/v0.6.0) (2026-11-15) – Ordo 0\.6\.0: Testversion – installiert sich über 0\.5\.0\.
- [v0\.5\.0](https://github.com/BEKO2210/ordo/releases/tag/v0.5.0) (2026-11-15) – Ordo 0\.5\.0 – neue Startseite mit Seitenmenü: Testversion – installiert sich über 0\.4\.3\.
- [v0\.4\.3](https://github.com/BEKO2210/ordo/releases/tag/v0.4.3) (2026-11-15) – Ordo 0\.4\.3: Testversion – installiert sich über 0\.4\.2\.
- [v0\.4\.2](https://github.com/BEKO2210/ordo/releases/tag/v0.4.2) (2026-11-15) – Ordo 0\.4\.2: Testversion \(Release\-Konfiguration, mit Test\-Schlüssel signiert\) – installiert sich über 0\.4\.1\.
- [v0\.4\.1](https://github.com/BEKO2210/ordo/releases/tag/v0.4.1) (2026-11-15) – Ordo 0\.4\.1: Testversion \(Release\-Konfiguration, mit Test\-Schlüssel signiert\) – installiert sich über 0\.4\.0\.
- [v0\.4\.0](https://github.com/BEKO2210/ordo/releases/tag/v0.4.0) (2026-11-15) – Ordo 0\.4\.0 – Analyse neu: Testversion \(Release\-Konfiguration, mit Test\-Schlüssel signiert\) – installiert sich über 0\.3\.4\.
- [v0\.3\.4](https://github.com/BEKO2210/ordo/releases/tag/v0.3.4) (2026-11-15) – Ordo 0\.3\.4: Testversion \(Release\-Konfiguration, mit Test\-Schlüssel signiert\) – installiert sich über 0\.3\.3\.
- [v0\.3\.3](https://github.com/BEKO2210/ordo/releases/tag/v0.3.3) (2026-11-15) – Ordo 0\.3\.3: Testversion \(Release\-Konfiguration, mit Test\-Schlüssel signiert\) – installiert sich über 0\.3\.2\.
- [v0\.3\.2](https://github.com/BEKO2210/ordo/releases/tag/v0.3.2) (2026-11-15) – Ordo 0\.3\.2: Testversion \(Release\-Konfiguration, mit Test\-Schlüssel signiert\) – installiert sich über 0\.3\.1\.
- [v0\.3\.1](https://github.com/BEKO2210/ordo/releases/tag/v0.3.1) (2026-11-15) – Ordo 0\.3\.1: Testversion \(Release\-Konfiguration, mit Test\-Schlüssel signiert\) – installiert sich über 0\.3\.0\.
- [v0\.3\.0](https://github.com/BEKO2210/ordo/releases/tag/v0.3.0) (2026-11-14) – Ordo 0\.3\.0: Testversion \(Release\-Konfiguration, mit Test\-Schlüssel signiert\) – installiert sich über 0\.2\.0 Beta 3\.
- [v0\.2\.0\-beta3](https://github.com/BEKO2210/ordo/releases/tag/v0.2.0-beta3) (2026-11-14) – Ordo 0\.2\.0 Beta 3 – Premium\-Feinschliff: Release\-Konfiguration \(R8, nicht debugbar\), mit Test\-Schlüssel signiert – installiert sich über Beta 2\.
- [v0\.2\.0\-beta2](https://github.com/BEKO2210/ordo/releases/tag/v0.2.0-beta2) (2026-11-14) – Ordo 0\.2\.0 Beta 2 – Einstellungen, Farben, Turbo: Release\-Konfiguration \(R8, nicht debugbar\), mit Test\-Schlüssel signiert – installiert sich über Beta 1\.
- [v0\.2\.0\-beta1](https://github.com/BEKO2210/ordo/releases/tag/v0.2.0-beta1) (2026-11-14) – Ordo 0\.2\.0 Beta 1: Release\-Konfiguration \(R8, nicht debugbar\), mit Test\-Schlüssel signiert – installiert sich über frühere Testversionen\.
- [v0\.1\.0\-test5](https://github.com/BEKO2210/ordo/releases/tag/v0.1.0-test5) (2026-11-14) – Ordo 0\.1\.0 Test 5 – KI auf dem Gerät, geprüft: Testbuild \(Debug\-Signatur\) von 4b1e7399\. Ersetzt Test 4\.
- [v0\.1\.0\-test4](https://github.com/BEKO2210/ordo/releases/tag/v0.1.0-test4) (2026-11-14) – Ordo 0\.1\.0 Test 4 – KI auf dem Gerät: Testbuild \(Debug\-Signatur\) von 5cae5386\.
- [v0\.1\.0\-test3](https://github.com/BEKO2210/ordo/releases/tag/v0.1.0-test3) (2026-11-14) – Ordo 0\.1\.0 Test 3: Test build \(debug\)\. Search field stays pinned on the home screen; one loading animation everywhere\. Installs over Test 2\.
- [v0\.1\.0\-test2](https://github.com/BEKO2210/ordo/releases/tag/v0.1.0-test2) (2026-11-14) – Ordo 0\.1\.0 test 2: Test build from \`02863112\`\. Not the Play Store version\.
- [v0\.1\.0\-test1](https://github.com/BEKO2210/ordo/releases/tag/v0.1.0-test1) (2026-11-14) – Ordo 0\.1\.0 – test build 1: Test build from \`dba90a63\`\. Not the Play Store version\.

## Änderungen seit v1\.0\.6

- [\#327 docs: refreshed README screenshots](https://github.com/BEKO2210/ordo/pull/327)
- [\#326 test\(e2e\): README screenshots refresh only when a picture really changed](https://github.com/BEKO2210/ordo/pull/326)
- [\#325 feat\(home\): hide home tiles the user does not want to see](https://github.com/BEKO2210/ordo/pull/325)
- [\#324 feat\(trash\): video thumbnails](https://github.com/BEKO2210/ordo/pull/324)
- [\#323 fix\(ai\): two rule errors in CommandRules](https://github.com/BEKO2210/ordo/pull/323)
- [\#322 fix\(archive\): single\-byte writes reach the archive](https://github.com/BEKO2210/ordo/pull/322)
- [\#316 ci: file new Google Play reviews as GitHub issues, daily](https://github.com/BEKO2210/ordo/pull/316)
- [\#314 test\(e2e\): gapless check measures audio time, not wall time \(\#294\)](https://github.com/BEKO2210/ordo/pull/314)
- [\#311 Ordo 1\.0\.7: version and release notes](https://github.com/BEKO2210/ordo/pull/311)
- [\#312 docs: Codex's second opinion on the AI plan](https://github.com/BEKO2210/ordo/pull/312)
- [\#309 fix\(archive\): files inside an archive open in Ordo's own viewers \(\#304\)](https://github.com/BEKO2210/ordo/pull/309)
- [\#308 docs: module plans 1\.1–1\.8 and 3\.0, AI plan, vision](https://github.com/BEKO2210/ordo/pull/308)
- [\#306 docs: vision and version plan](https://github.com/BEKO2210/ordo/pull/306)
- [\#305 docs: roadmap generated from GitHub milestones, releases and coverage](https://github.com/BEKO2210/ordo/pull/305)
- [\#302 test\(filejob\): raise coverage to 82\.8 % \(archive, backup, restore, open/share, prompts\)](https://github.com/BEKO2210/ordo/pull/302)
- [\#300 test: raise provider/archive coverage to 92 % \(\#298\)](https://github.com/BEKO2210/ordo/pull/300)
- [\#293 fix\(player\): Klang no longer stalls 96/192 kHz and 5\.1 after a seek \(\#272\)](https://github.com/BEKO2210/ordo/pull/293)
- [\#292 feat\(trash\): photo thumbnails and type icons \(\#277\)](https://github.com/BEKO2210/ordo/pull/292)
- [\#291 fix: watch key cancel, nested createDirectories, conflict rename of folders](https://github.com/BEKO2210/ordo/pull/291)
- [\#290 test\(monkey\): process\-death check honours the show\-home\-on\-start setting](https://github.com/BEKO2210/ordo/pull/290)
- [\#289 test\(maestro\): flows 08, 09 and 10 pass on a phone screen](https://github.com/BEKO2210/ordo/pull/289)
- [\#288 fix\(archive\): content search in an archive no longer aborts Ordo](https://github.com/BEKO2210/ordo/pull/288)
- [\#284 test\(provider\): JVM tests for provider/common and archive, 8 bugs pinned as @Ignore](https://github.com/BEKO2210/ordo/pull/284)
- [\#287 chore: contact email belkis\.aslani@gmail\.com](https://github.com/BEKO2210/ordo/pull/287)
- [\#283 test: measure line coverage of device runs and merge it with unit coverage](https://github.com/BEKO2210/ordo/pull/283)
- [\#281 test: filejob duplicate names, extract escape, restore limits](https://github.com/BEKO2210/ordo/pull/281)
- [\#280 test: Robolectric; trash, vault and backup above 87 % line coverage](https://github.com/BEKO2210/ordo/pull/280)
- [\#285 test\(filejob\): job\-run tests via prompt seam \(6 % → 63 %\), fix duplicate name of dot files](https://github.com/BEKO2210/ordo/pull/285)
- [\#286 test\(e2e\): Maestro flows pass on the tablet in landscape](https://github.com/BEKO2210/ordo/pull/286)
- [\#282 test\(maestro\): five flows pass on phone screens](https://github.com/BEKO2210/ordo/pull/282)

## Testabdeckung auf dem Weg zu 2.0

**5 von 11 Paketen bei ≥ 80 %.** Die Werte sind die Mindestgrenzen aus `utils/coverage-check.py`; das Ziel für 2.0 liegt überall bei 100 %.

| Paket | Mindestgrenze | Ziel 2.0 |
| --- | ---: | ---: |
| `ai` | 54 % | 100 % |
| `backup` | 89 % | 100 % |
| `documents` | 16 % | 100 % |
| `filejob` | 81 % | 100 % |
| `launcher` | 26 % | 100 % |
| `player` | 48 % | 100 % |
| `provider/archive` | 91 % | 100 % |
| `provider/common` | 78 % | 100 % |
| `trash` | 85 % | 100 % |
| `vault` | 88 % | 100 % |
| `viewer` | 18 % | 100 % |

## Noch nicht geplant

- [\#299 Launch: F\-Droid submission and awesome lists](https://github.com/BEKO2210/ordo/issues/299) · offen
