<p align="center">
  <img src="fastlane/metadata/android/en-US/images/featureGraphic.png" width="100%" alt="Ordo — files, pictures, music and video in one Android app">
</p>

<h1 align="center">Ordo</h1>

<p align="center"><strong>Your files. Your media. Room for everything.</strong></p>

<p align="center">
  <a href="https://play.google.com/store/apps/details?id=com.beko2210.ordo"><img alt="Available on Google Play" height="44" src="https://img.shields.io/badge/Available%20on-Google%20Play-34A853?style=for-the-badge&logo=googleplay&logoColor=white"></a>
</p>

<p align="center">
<!-- AUTO:badges -->
  <a href="https://github.com/BEKO2210/ordo/releases"><img alt="release 1.8.1" src="https://img.shields.io/badge/release-1.8.1-2563EB"></a>
  <img alt="Android 7.0+" src="https://img.shields.io/badge/Android-7.0%2B-3DDC84">
  <a href="LICENSE"><img alt="License: GPL-3.0-or-later" src="https://img.shields.io/badge/license-GPL--3.0--or--later-blue"></a>
  <a href="https://github.com/BEKO2210/ordo/actions"><img alt="5,857 tests" src="https://img.shields.io/badge/tests-5,857-15803D"></a>
<!-- /AUTO:badges -->
  <img alt="No ads, no tracking" src="https://img.shields.io/badge/ads%20%26%20tracking-none-2563EB">
  <img alt="On-device AI" src="https://img.shields.io/badge/AI-on--device-0E7490">
  <a href="https://github.com/BEKO2210/ordo"><img alt="GitHub stars" src="https://img.shields.io/github/stars/BEKO2210/ordo?style=flat&logo=github"></a>
</p>

<p align="center"><b>English</b> · <a href="README.de.md">Deutsch</a></p>

<p align="center"><a href="https://beko2210.github.io/ordo/en/whats-new.html">What’s new</a> · <a href="#what-ordo-can-do">Features</a> · <a href="#privacy">Privacy</a> · <a href="#on-device-ai">On-device AI</a> · <a href="#installation">Install</a> · <a href="#for-developers">Developers</a></p>

<!-- AUTO:new -->
> **New in 1.8.1**
> - All three icon styles now come in all eight colors.
> - Ordo remembers the volume boost. In Ordo Video, keep swiping to go past 100%.
> - Fixed: the grid shortens long file names the way you chose.
> - Fixed: the Sound sheet in Ordo Video is easy to read in light mode.
>
> [All versions and what changed in each](https://beko2210.github.io/ordo/en/whats-new.html)
<!-- /AUTO:new -->

<!-- AUTO:screenshots -->
<p align="center">
  <img src="docs/screenshots/en/pairs/home.webp" width="49%" alt="Home in the new and the classic design">
  <img src="docs/screenshots/en/pairs/home-dark.webp" width="49%" alt="Home in dark mode, new and classic">
</p>
<!-- /AUTO:screenshots -->

<!-- AUTO:status -->
Current version 1.8.1 · default `versionCode` 77 · [all releases](https://github.com/BEKO2210/ordo/releases) · Android 7.0 and later (minSdk 24, targetSdk 36 = Android 16) · [GPL-3.0-or-later](LICENSE)
<!-- /AUTO:status -->

<p align="center">
  <a href="https://www.youtube.com/watch?v=eiEcN2aeTPs"><img src="docs/media/film-en.webp" width="98%" alt="Watch the Ordo film (67 seconds, YouTube)"></a>
</p>

<!-- AUTO:quality -->
## Tested before it reaches you

A file manager must never lose a file. A large part of our tests checks exactly that.

| | |
|---:|---|
| **5,857** | automated tests. [GitHub runs them](https://github.com/BEKO2210/ordo/actions) for every change to the app |
| **119** | test scripts that use Ordo like a person does: tap, swipe, copy, cancel, rotate |
| **3** | real devices in our own test round: Galaxy A15, Galaxy S21 and Galaxy Tab S9 |
| **3** | kinds of real servers for network tests: SFTP, SMB and WebDAV |

A test that found a bug stays, so the same bug is noticed if it ever comes back. [All tests by name](#for-developers)
<!-- /AUTO:quality -->

## What Ordo can do

### Everything has its place.

Recent files, categories and storage stay close. Search by name or by text inside files, then copy, move, rename, share or archive what you find. In a normal folder you can **hide files and folders from the list** without touching them on disk; turn on **Show hidden files** to see them faded and show them again ([details](docs/en/HIDE-ITEMS.md)). Ordo also opens PDFs and text, manages installed apps and connects to FTP, SFTP, SMB and WebDAV servers. A server or folder you added is removed with a long press in the side menu or from its ⋮ menu under **Settings → Storage**; nothing on the server is deleted ([details](docs/en/STORAGE-REMOVE.md)).

When Ordo shortens a file name at the start or in the middle of a grid label, it keeps combined characters and emoji together.

On supported local storage, [rename several files](docs/en/BATCH-RENAME.md) in the order shown, change extensions, add text or replace it. Select files from internal storage or from a single card. If you include folders or links, choose all items from the same folder. The preview updates as you type and wraps long names. Only swaps and longer cycles need a visible temporary name. If the card is missing, Ordo waits until it can read the card again to check that name. Undo the group in one step.

Open [Ordo PDF](docs/en/PDF.md) from the side menu, its tile or its own icon. Resume reading, pin documents, search by name and preview the first page in a grid or list. Previews stay in memory. Moving a PDF to the vault removes its preview and reading progress. Text search finds Arabic, Hebrew and Persian words even when the PDF supplies their letters from left to right. During a PDF search, the bottom bar hides while the keyboard is open. Press Search to close the keyboard and keep the matches in view. An outline identifies the current match on both light and dark pages.

In [Ordo Text](docs/en/ORDO-TEXT.md), All, Notes, Code and Folders stay in one row as you scroll. Code includes data files and logs. Drafts without a file name show their opening words. Unsaved and recently edited texts appear above the sortable file list. The draft preview remains available even if the original file is missing. New hides when you scroll down and reappears when you scroll up. It stays visible with TalkBack. The editor shows the save status under the file name in both designs. In the new design, the status can wrap to a second line on narrow screens. It follows Ordo’s design and colour. You can also choose a separate colour in Ordo Text. The file list opens code, data files and logs in Ordo Text by default. For HTML pages, Android opens the browser or asks you to pick an app. Use “Open with” to view the source in Ordo Text. This also works for calendar and contact files.

If one editor saves a newer version of a text file, the other asks before replacing it. If the file changes again while you decide, Ordo asks again.

While Ordo replaces a picture or saves a local file, its folder and parent folders may be in use. When moving or permanently deleting files, you can retry, skip a busy folder or cancel the operation.

In the New design, tapping an installed app opens an action sheet with its icon and name, plus symbols for Open, App info, Save APK and Uninstall. Open appears only for launchable apps; Uninstall only for non-system apps. Classic keeps its text popup.

From a folder’s menu, **Open in terminal** can start Termux or a TermHere-compatible app; Ordo asks each time unless you choose a default terminal in Settings or in the chooser. If Termux blocks the command or lacks storage access, Ordo shows the matching setup command and can copy it before opening Termux.

<p align="center">
  <img src="docs/screenshots/en/pairs/files.webp" width="49%" alt="A folder of photos, new and classic">
  <img src="docs/screenshots/en/pairs/storage.webp" width="49%" alt="Storage on the home screen, new and classic">
</p>

### USB sticks and SD cards

Ordo shows internal, USB and SD-card storage on Home, including usage. Open each location, copy files to and from it, or choose a USB stick as a backup destination. On Android 7 to 10, Android asks once before Ordo may change files on an SD card or USB stick; reading an SD card needs no extra step, and nothing needs root.

<p align="center">
  <img src="docs/screenshots/en/usb.png" width="95%" alt="Internal, USB and SD-card storage with usage">
</p>

### Your pictures. Your edit. Your original.

**Ordo Images** combines a searchable timeline and folder albums with a non-destructive editor. Select several pictures to share or delete; adjust light, colour, curves and HSL; crop, heal and mask; then copy the look or export a new file. HEIC/HEIF, AVIF and JPEG XL work alongside common formats. Its own settings choose what it starts with, how large the pictures are and which albums it leaves out.

<p align="center">
  <img src="docs/screenshots/en/pairs/gallery.webp" width="49%" alt="The timeline of Ordo Images, new and classic">
  <img src="docs/screenshots/en/pairs/gallery-selection.webp" width="49%" alt="Three pictures selected, new and classic">
</p>
<p align="center">
  <img src="docs/screenshots/en/new/editor-light.png" width="30%" alt="Editor: exposure on the ruler">
  <img src="docs/screenshots/en/new/editor-curves.png" width="30%" alt="Editor: RGB curves">
  <img src="docs/screenshots/en/new/editor-looks.png" width="30%" alt="Editor: filters with strength">
</p>
<p align="center">
  <img src="docs/screenshots/en/new/editor-local.png" width="30%" alt="Editor: only a part of the picture, here a circle">
  <img src="docs/screenshots/en/new/editor-ai.png" width="30%" alt="Editor: AI tools on the device">
</p>

[Gallery actions](docs/en/GALLERY.md) · [Picture editing](docs/en/BILDER-BEARBEITUNG.md) · [Watch a backlit portrait edit](https://beko2210.github.io/ordo/en/photos.html#backlight)

### See where the space went.

Storage analysis makes large folders and file types visible. Review large files, duplicates, APKs and files unchanged for six months before deciding what to remove.

In Duplicates, one copy stays. Your folders such as DCIM come first, followed by app and messenger folders, then caches and thumbnails. Within each group Ordo prefers the oldest copy. Analysis hides picture edit files and their backups, including numbered backups. Duplicate checks skip edited pictures and check for new edits again before removal. “Select extra copies” skips the first copy in each group and files in `Android/media`. The confirmation shows which copy stays and where before listing the copies to remove. Even when you select more than three groups, you can scroll through every file marked for permanent deletion. The notification shows how much data Ordo has checked and lets you cancel. The last copy stays visible until the next scan. Tap it to open its folder. If you select every known copy in a folder, the confirmation names them first.

Undo appears briefly on the current Ordo screen. It restores files from the trash. For a permanently deleted duplicate, it can recreate the contents from the unchanged kept copy if the old name is free. This recreates the file contents only. Entries removed from playlists and other lists stay removed. The restore job continues if you leave the analysis. Each Undo applies to its own result. If Ordo closes before showing the cleanup result, check the folders and trash. Cleanup can continue even if there is no space to save a reminder. Undo does not survive a process restart.

Only APKs with the same or a newer version installed count towards safe cleanup. Backups in `Download/Ordo APKs` are excluded. Empty the trash to free the space.

<p align="center">
  <img src="docs/screenshots/en/pairs/analysis.webp" width="49%" alt="Storage usage by type, new and classic">
  <img src="docs/screenshots/en/pairs/cleanup.webp" width="49%" alt="Cleanup suggestions, new and classic">
</p>

### Every album. Every film.

Select songs or videos in the file list and tap **More › Play**. Ordo plays only the checked files in the order shown. Ordo Music opens local audio-only WebM files. You can also choose Ordo’s own players from **Open with**.

**Ordo Music** organises songs, albums, artists, folders, playlists and favourites; audiobooks and podcasts remember your position. If you tap Play with more than 1,000 songs selected, Ordo lets you know that only the first 1,000 will play. Its cover-aware player keeps lyrics and the queue close, while a 10-band equalizer, presets, ReplayGain and a fading sleep timer shape every session. A speed button in the player shows the current speed and opens the choice; in bit-perfect playback it stays at 1×, dimmed, and explains why on a tap. **Ordo Video** plays local files and network shares, remembers your position, groups series episodes and supports subtitles, multiple audio tracks, picture-in-picture, Chromecast and Google TV. Each subtitle line follows the direction of its first strong character, regardless of the app language.

For quiet recordings, open **Sound** to raise the level in ten-point steps up to 200%. Tap **Set to 100%** to reset it. The built-in speaker keeps its level, and the volume swipe in a video goes beyond 100% there. On other outputs, Music and Video keep separate levels for the current item or, if you choose, the current queue. The setting survives pauses and seeks on the same output. Lowering the speaker gain also caps the other player’s gain on that speaker. Switching outputs ends the current volume swipe. Gain stays at 100% while the output is unknown. With loudness normalization on, the preamp also works when measurement finishes without a result or is unavailable.

<p align="center">
  <img src="docs/screenshots/en/pairs/library-albums.webp" width="49%" alt="Music library with album covers, new and classic">
  <img src="docs/screenshots/en/pairs/player-dark.webp" width="49%" alt="Player in the colours of the cover, new and classic">
</p>
<p align="center">
  <img src="docs/screenshots/en/new/video-player.png" width="95%" alt="A film across the screen in Ordo Video">
</p>

[Music and audio](docs/en/AUDIO-PLAYER.md) · [Video player](docs/en/VIDEO-PLAYER.md) · [Network playback](docs/en/VIDEO-NETWORK.md)

### Private stays private.

The vault protects files with **AES-256-GCM** and your device screen lock. Back up folders and vault files as ZIP archives to USB or another destination from Android's storage picker. Vault backups require a password, hide original names and restore files to the vault; ordinary-folder backups can use a password too, and restore never replaces existing files.

If a selected file has a damaged character in its name, the entire selection stays outside the vault. Rename the affected file and try again. Until then, Ordo shows the original picture.

When you take a file out of the vault, Ordo records which temporary files to remove after an interruption. If Ordo cannot save that record safely, it keeps the vault copy.

<p align="center">
  <img src="docs/screenshots/en/pairs/vault.webp" width="49%" alt="Unlocked vault, new and classic">
  <img src="docs/screenshots/en/pairs/backup.webp" width="49%" alt="Backup sources and destination, new and classic">
</p>

### Made to feel like yours.

Ordo has two styles: **New**, colourful and clear, with a million colour worlds, and **Classic**, calm and plain. Both come in light, dark or true black. You pick one on the first start (**New** is suggested; after an update your style stays), in a tour of five short steps that **Settings › Appearance › Watch the tour** opens again. Choose accent colours and ten folder colour options (including Theme colour and Lime), motion **Full**, **Subtle** or **Off**, and the search bar at the **Top** or **Bottom**. Music, Video, Images, Text and PDF can each have their own launcher icon. Switching between Pulse, Inlay and Fold keeps the saved colour. The accent colour rows in all five apps start at the same left edge, even on narrow screens.

In the new design, short home tile titles keep their single-line height. On narrow screens, longer labels on home tiles, toolbars and **More** sheets can wrap onto a second line. When a word still needs more room, labels in the same row can shrink together.

On Ordo’s home screen, **More** opens a sheet in both designs. You can [customise the home screen](docs/en/HOME-QUICK-ACCESS.md), show Quick access and choose **Grid**, **Row** or **Off** for **Recent files**. Tap **+ Apps** beside Quick access to place Ordo Music, Video, Images, PDF or Text among your bookmarks. All five are off by default.

On the home screens of Ordo Images, Music, Video, PDF and Text, **More** opens the same sheet. Library actions come first, followed by colour and icon under **Appearance**. The last group contains the app’s settings and **Open Ordo**. In Ordo Images, picture cards show how the gallery starts and how large timeline pictures are. In the viewer, **More** puts the available editing tools first. For vault images it offers only **Details**. In the music player, **More** offers the queue and, when available, lyrics. File actions follow, with Delete last. On the main Settings page, **More** next to Search also offers **Open Ordo**.

In both designs, Back and the ⋮ menu line up with the actions beside them, including icons with labels below them. In the new design, the PDF reader shows the file name and page number side by side. Page, Find, Dark and More share a bottom bar that hides as you read. The classic design keeps its tools at the top. When you select songs in Ordo Music, Play stays on the bar even with a queue. On narrow screens the selection count can appear as a number alone.

<p align="center">
  <img src="docs/screenshots/en/pairs/settings.webp" width="49%" alt="Settings, new and classic">
  <img src="docs/screenshots/en/pairs/appearance.webp" width="49%" alt="Appearance settings, new and classic">
</p>
<p align="center">
  <img src="docs/screenshots/en/new/colour-world.png" width="30%" alt="One of a million colour worlds">
  <img src="docs/screenshots/en/new/icon-colours.png" width="30%" alt="Launcher icon colours">
  <img src="docs/screenshots/en/new/sound.png" width="30%" alt="Sound: bass, voices, treble and presets">
</p>

### More screen. More context.

On wider screens, Ordo uses roomier grids and a two-column storage analysis so more stays visible at once.

<p align="center">
  <img src="docs/screenshots/en/pairs/tablet-home.webp" width="49%" alt="Home on a tablet, new and classic">
  <img src="docs/screenshots/en/pairs/tablet-analysis.webp" width="49%" alt="Storage analysis on a tablet, new and classic">
</p>

<details>
<summary>Full feature list from the Play description</summary>

<!-- AUTO:features -->
From the Play listing, `fastlane/metadata/android/en-US/full_description.txt`.

**Files**

- Search by file name or look for words inside files. Rename several files at once and give folders their own colors.
- Create and extract ZIP, TAR.XZ and 7z archives. Use the app manager to save a copy of an installed app’s APK.
- Storage analysis lists large files, duplicates, APKs and files that haven’t changed in months. If you delete a file by mistake, restore it from the trash.
- Browse SD cards and USB drives. Connect to servers over SMB, SFTP, FTP or WebDAV.

**Ordo PDF**

- Open a PDF in its own window so you can switch between the bill and your note.
- Spot the right document by its first page, pin it and pick up where you left off.
- Search the text, copy a passage or switch to a dark page background.

**Ordo Text**

- Write notes, lists and code. The home screen shows the first few lines of your drafts. Tap to return to the line you were editing.
- Choose the paper color, font size and line spacing.

**Ordo Images**

- Find photos by date or album. Crop a photo, fine-tune light and color with curves and HSL, or try different looks and effects.
- Use a brush or gradient to adjust part of a photo. Paint over an unwanted object to remove it. Object removal requires a 64-bit device and a one-time model download.
- Apply your edits to several photos and export copies. The originals stay intact.

**Ordo Music**

- Make playlists, follow the lyrics and edit track details and cover art. Set a sleep timer and pick up an audiobook where you left off.
- Adjust the sound with a 10-band equalizer. ReplayGain evens out volume differences between songs. Correction profiles are available for 500 headphone models.
- On Android 14 and later, play high-resolution audio through a compatible USB DAC.

**Ordo Video**

- Keep watching with subtitles or in picture-in-picture mode. A ring shows where you’ll land as you scrub.
- Ordo has its own decoders for DivX, MPEG-2, VC-1 and 10-bit HEVC if your device lacks them. It can adapt HDR video to a screen without HDR.
- Isolate dialogue to hear voices more clearly (optional 8 MB download).
- Stream from network shares or play videos on your TV.

**Vault and backups**

- Open the encrypted vault with your screen lock. ZIP backups of the vault require a password.

**Optional AI commands**

- Type a command in English or German. Ask Ordo to move files, copy them, sort them into subfolders or send them to the trash.
- Review the plan before you confirm. Undo a change with one tap. With AI commands, deleting always means moving to the trash.
- The AI runs on your device. It needs a 64-bit Arm processor with Armv8.2 dot product support and at least 8 GB of RAM. Depending on the model, setup requires a 1.2–2.6 GB download and about 3–5.7 GB of free space.

**Advanced tools**

- Use the built-in FTP server, root or Shizuku. Change Linux permissions and create symbolic links.
<!-- /AUTO:features -->

</details>

## Privacy

**No ads, no trackers, no analytics.** Ordo does not send your files to the developer. Local file management and media playback do not need a cloud account.

Network use follows the features you choose: your own servers, the FTP server, searching your local network, TV playback and optional AI model downloads. A backup destination or an app you share with may transfer files through its own service. “Show address” asks your device's address service about a photo or video's coordinates. Model hosts receive your IP address when you download a model; processing then happens on the device.

Vault keys stay in Android Keystore. App data is excluded from Android cloud backup and device transfer. The built-in FTP server starts with password protection and read-only access; FTP transfers are unencrypted, so use a trusted network.

When you open a local or server file in another app, that app can save changes to the original if the storage allows it. Temporary copies, including files opened from an archive, are read-only. Cut-outs, object removal and upscaling are steps in the same edit. When you save a copy, Ordo uses your current setting for location and camera details. Locking the vault closes its viewers. A restore you already started continues. Ordo updates pinned shortcuts to point to the restored files where Android supports it. Including the vault in a backup requires authentication before choosing a destination.

Ordo removes entries from playback history, playlists and the preview cache for every 20 files moved into the vault, with additional cleanups during slow moves. When the job finishes or you cancel it, Ordo clears the remaining entries for files already moved. If Ordo stops while moving files into the vault, it resumes removing those files from playback history, playlists and cached previews the next time it starts.

If you move a subtitle file into the vault or delete it permanently, Ordo clears the selection even while the video is playing.

Ordo encrypts saved FTP passwords with Android Keystore and marks copied passwords as sensitive. Turning off crash reports stops Ordo from saving new reports and discards pending ones.

[Privacy policy](https://beko2210.github.io/ordo/privacy.html) · [Legal notice](https://beko2210.github.io/ordo/imprint.html) · [Permission inventory](docs/en/PLAY-BERECHTIGUNGEN.md) · [Report a security issue](SECURITY.md)

## On-device AI

### Ask for a file operation. Review the plan. Confirm.

Type a request in English or German, such as **“Move all MP3s from Download to Music.”** Ordo can **move**, **copy**, **tidy up** into subfolders or move files to the **trash**. It can also **find and show** files (“Show me the PDFs from last week”) and asks back when a request is unclear. It checks the proposed operation and shows a preview before you confirm. You can inspect the complete file list and undo the operation afterwards.

<!-- generated:interface-languages -->
Ordo has 36 interface language options. You can type commands in English or German. Command examples stay in English in the machine-translated interfaces.

The language model runs locally through [llama.cpp](https://github.com/ggml-org/llama.cpp). Commands and file names are processed on the device. Existing files are not overwritten; protected folders are checked, and unclear folder names lead to a question. Nested folder paths named in a command, including `/Download/…`, `sdcard/…` and `Internal storage/…`, are resolved below internal storage. Review the preview: model output can be wrong.

When folders share a name, the one closest to the storage root takes precedence. In “photos from Reisefotos”, `Reisefotos` names the folder. Photos without “Reise” in their names are included.

<p align="center">
  <img src="docs/screenshots/en/pairs/ai.webp" width="49%" alt="On-device AI command ready for review, new and classic">
  <img src="docs/media/clips/en-new-ai-command.webp" width="24%" alt="Command, preview, move and undo as a short film">
</p>

| AI command setup | Requirement |
| --- | --- |
| Model | Qwen3.5-4B, 4-bit (Q4_0), Apache-2.0; on phones with less than 10 GB RAM Qwen3.5-2B with Ordo's own training, Apache-2.0 |
| Download | about 2.6 GB, or about 1.2 GB for the smaller model, downloaded on setup; revision pinned and SHA-256 checked |
| Device | 64-bit Arm with Armv8.2 dot-product support; at least 8 GB RAM, as on the box |
| Setup space | about 5.7 GB (smaller model: 3.0 GB) free for the download, verified private copy and reserve |
| After setup | Model plus reserve: about 3.1 GB free space budget (smaller model: 1.7 GB); the temporary download is removed |
| Speed setting | **Turbo**, **Balanced** or **Gentle** in Settings › AI assistant |

AI commands are optional and work offline after setup. In the AI sheet, long commands wrap before the send arrow. You can also remove the model there when you no longer need it. [How commands, requirements and tests work](docs/en/KI-BEFEHLE.md).

The picture editor also offers on-device AI for subject cut-out, object removal and ×4 upscaling on 64-bit devices. These tools download their own models on first use. The photo stays the same size as you switch between selection and object removal. Use − and + to adjust the brush. In the classic editor, the info button opens quality details and model management. The same button explains AI commands. After an AI edit, Save immediately creates a copy and shows its thumbnail, name and folder. You can share it, return to your place in the list or view the copy. In the new design they open from an AI studio whose cards show your own picture before and after. [Image AI details](docs/en/BILDER-BEARBEITUNG.md).

## Installation

Get Ordo from **[Google Play](https://play.google.com/store/apps/details?id=com.beko2210.ordo)**. Version history is available in [GitHub releases](https://github.com/BEKO2210/ordo/releases).

The app supports **Android 7.0 and later**. The higher hardware requirements above apply to AI commands. Grant file access when prompted so Ordo can manage shared storage; choose additional storage locations as needed.

## Questions, wishes, ideas

Ask, suggest or show how you use Ordo in the [discussions](https://github.com/BEKO2210/ordo/discussions). You don't need to know anything about programming. What is still open is [in one list](https://github.com/BEKO2210/ordo/discussions/612); bugs go to the [issues](https://github.com/BEKO2210/ordo/issues).

## What is new in Ordo

Ordo started on 14 November 2026 as a fork of [Material Files](https://github.com/zhanghai/MaterialFiles) by Hai Zhang. Its servers, archives and storage access still carry the app. Music, video, the picture editor, the AI assistant, storage analysis, the vault and backups were written for Ordo.

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/media/origin-en-dark.svg">
  <img src="docs/media/origin-en-light.svg" width="680" alt="Share of new code by area: AI assistant, music and video 98 %, pictures 95 %, home, analysis and apps 94 %, vault, backup and trash 91 %, settings 47 %, files 33 %, shared basics 29 %, servers, archives and storage 10 %">
</picture>

<sub>App code in Kotlin and Java, measured line by line with `git blame`; moved and copied lines count as original, edited ones as new ([script](utils/readme/origin.py)).</sub>

## For developers

[See the source code as a graph](https://beko2210.github.io/ordo/en/graph.html), checked every day.

Ordo is built on [Material Files](https://github.com/zhanghai/MaterialFiles). Start with the [architecture](docs/ARCHITECTURE.md), [contribution rules](AGENTS.md) and [generated roadmap](docs/ROADMAP.md). The roadmap describes future work separately from the features available here.

Build with **JDK 21** and the **Android SDK**. The native libraries use the NDK and CMake versions declared in Gradle; llama.cpp is a Git submodule.

```sh
git clone --recurse-submodules https://github.com/BEKO2210/ordo.git
cd ordo
./gradlew assembleDebug
./gradlew testDebugUnitTest
```

APKs are written to `app/build/outputs/apk/`. `versionName` and the default `versionCode` are set in [`app/build.gradle`](app/build.gradle); Play CI can supply `versionCodeOverride` ([release workflow](docs/en/PLAY-AUTO-UPLOAD.md)).

Changes to app behaviour also update the README and relevant docs. Add unit tests for new logic; `DocsConsistencyTest` checks the documented model, requirements, actions, settings, images and version against the code. Device regression suites are documented in [e2e/README.md](e2e/README.md).

<details>
<summary>Generated test inventory</summary>

<!-- AUTO:tests -->
Device tests: 119 scripts in [`e2e/`](e2e/README.md), run with `e2e/run.sh`: 18 read-only (`first-run`, `smoke`, `settings-visual`, `settings-search`, `category-search`, `back-navigation`, `bars-replay`, `home-header`, `header-position`, `home-pull`, `drawer`, `selection-more`, `tablet-landscape`, `analysis`, `ai-show-guard`, `ai-sheet-handle`, `documents-provider`, `a11y-scan`) and 101 more with `--write` (`stress-delete`, `backup-restore`, `copy-unreadable`, `home-auto-refresh`, `recent-delete`, `audio-player`, `cast`, `klang`, `volume-boost`, `klang-landscape`, `klang-stress`, `music-formats`, `image-formats`, `music-library`, `mini-player-home`, `play-selection`, `launcher-icons`, `icon-colors`, `ai-show`, `pick-file`, `no-midword-breaks`, `player-seek`, `player-stage2`, `video-player`, `video-network`, `video-sound`, `video-dialog-isolate`, `video-subtitles`, `video-background`, `video-library`, `video-seek`, `video-picture`, `video-picture-adjust`, `video-detailplus`, `video-menus`, `sheets-polish`, `copy-replace`, `ftp-server-fd`, `ftp-doze`, `ftp-aborted-move`, `video-notification`, `ftp-server-defaults`, `backup-self-include`, `vault-secure-flag`, `text-editor-atomic-save`, `back-from-quick-access`, `trash-alias`, `delete-permanent-setting`, `trash-empty`, `trash-retention`, `delete-permanent-list`, `extract-open-with`, `folder-color`, `hide-items`, `storage-remove`, `image-viewer`, `vault-no-plaintext`, `video-crawl`, `music-audiobook-position`, `video-back-window`, `move-cut-paste`, `move-to-picker`, `move-folder-tree`, `move-conflict`, `move-cancel`, `rename-file`, `rename-batch`, `keep-place`, `create-new`, `link-files`, `sort-view`, `grid-name-ellipsis`, `vault-roundtrip`, `archive-roundtrip`, `archive-extract-full`, `copy-full`, `restore-full`, `player-delete`, `apps-overview`, `open-apk-file`, `file-properties`, `text-editor-foreign-path`, `text-editor-new`, `provider-confinement`, `share-open-with`, `trash-double-tap`, `archive-name`, `file-row-overflow`, `visual-tour`, `file-list-toolbar`, `analysis-menu`, `edit-travels`, `settings-files`, `image-editor`, `image-viewer-actions`, `pdf-viewer`, `gallery-app`, `text-app`, `audio-controls`, `video-controls`, `video-media-keys`). Unit tests: 5857 tests in 771 test classes in `app/src/test`.
<!-- /AUTO:tests -->

</details>

### Credits and licence

Photographs and films in the pictures of this page: [credits](docs/screenshots/CREDITS.md).

Thanks to Hai Zhang and the [Material Files](https://github.com/zhanghai/MaterialFiles) contributors for the file-system, archive and server foundation. Ordo also uses [llama.cpp](https://github.com/ggml-org/llama.cpp), [Qwen3.5](https://huggingface.co/Qwen), [DeepFilterNet](https://github.com/Rikorose/DeepFilterNet), [PDFium](https://pdfium.googlesource.com/pdfium/), [Tink](https://github.com/tink-crypto/tink-java), [BlurView](https://github.com/Dimezis/BlurView) and Google's [Material Symbols](https://github.com/google/material-design-icons).

**[GPL-3.0-or-later](LICENSE)** · Copyright © 2018 Hai Zhang · Copyright © 2026 Belkis Aslani.

[Who makes Ordo](https://beko2210.github.io/ordo/en/about.html)

## Star History

<a href="https://star-history.com/#BEKO2210/ordo&Date"><picture><source media="(prefers-color-scheme: dark)" srcset="https://api.star-history.com/svg?repos=BEKO2210/ordo&type=Date&theme=dark"><img alt="Star History Chart" src="https://api.star-history.com/svg?repos=BEKO2210/ordo&type=Date"></picture></a>

If Ordo helps you, give the repository a star — it helps others find it too.
