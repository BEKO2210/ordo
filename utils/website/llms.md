# Ordo

> Ordo is a free, open-source Android file manager with optional on-device AI, a picture editor, music and video players, storage analysis, a vault and backup. It has no ads, no tracking and no analytics.

## Ordo {released} on Google Play

- Developer: Belkis Aslani. Ordo is based on Material Files by Hai Zhang.
- Licence: GPL-3.0-or-later.
- Price: free. No ads, in-app purchases or subscription; AI commands cost nothing.
- Android: Android 7.0 and later. AI commands need a 64-bit Arm phone with Armv8.2 dot-product support and at least 8 GB RAM.
- Platform: Android app, distributed through Google Play; source code on GitHub.

## Available in {released}

- **Navigation.** Home shows recent files, categories and storage. Show in folder opens the folder containing a file.
- **Files.** Search by name or text inside files. Copy, move, rename, share and batch rename. Create and extract ZIP, TAR and 7z archives. Ordo has a PDF viewer, a text editor, an app manager and storage analysis for large files, duplicates, old APKs and long-unused files. The trash keeps files for 30 days by default.
- **Storage and servers:** internal storage, SD cards and USB drives; FTP, SFTP, SMB and WebDAV; built-in FTP server that runs only while switched on.
- **Ordo Images.** The gallery has folder albums and a searchable timeline. Non-destructive edits include cropping, light, colour, curves, HSL, looks, effects, spot removal, gradient and brush masks. Supported formats include HEIC/HEIF, AVIF and JPEG XL.
- **Sharing photos.** If the selection includes a picture edited in Ordo, the gallery, file list, Recent files and image viewer offer Edited or Original. One choice covers the whole selection. Edited creates temporary copies of edited pictures with the chosen export settings. Unedited files go through unchanged. Original includes any parts cropped out.
- **Ordo Music:** songs, albums, artists, folders, playlists and favourites; audiobooks and podcasts remember the position; queue, lock-screen controls, synced `.lrc` lyrics; 10-band equalizer, ReplayGain, R128, balance, mono, pitch-preserving speed, headphone correction, virtual surround and sleep timer; hi-res USB DAC output on Android 14 and later.
- **Ordo Video.** Play local and network videos, resume, group episodes and cast to Chromecast or Google TV. The player supports adjustable subtitles, multiple audio tracks, chapters, adjustable speed, picture-in-picture, A-B repeat, a sleep timer, gestures, HDR conversion and software decoding of DivX, MPEG-2, VC-1 and 10-bit HEVC.
- **Vault and backup:** AES-256-GCM vault opened with the device screen lock; backups as ZIP to USB or another chosen destination; password required for vault backups and optional for ordinary folders; restore never replaces existing files.
- **Optional AI:** commands by typing or dictation in English or German; move, copy, tidy into subfolders, move to trash, find and show files; review the file list and confirm; undo afterwards. The model is Qwen3.5-4B, 4-bit Q4_0, about 2.6 GB with about 5.7 GB of free space needed for setup; phones with less than 10 GB RAM get Qwen3.5-2B with Ordo's own training, about 1.2 GB with about 3 GB of free space. It is downloaded once through Android's download service, with a pinned revision and SHA-256 check. After setup it works offline. Picture-editor AI (subject cut-out, object removal, ×4 upscaling) and video Dialogue isolation plus download their own optional models on first use.
- **Appearance:** new and classic styles, light, dark and true black, accent and folder colours, motion settings, optional separate launcher icons for Music, Video and Images.

## {updates} 1.4.0

- **Navigation.** One tap on Home returns from any folder or library. The New design has larger previews of recent files. Show in folder scrolls gently to the file and highlights it twice, or shows a steady highlight if motion is off.
- **Ordo Images.** The New design mixes large and small tiles in the timeline. You can hide albums. Drag a corner or edge to resize the crop frame, or drag inside it to move it.
- **Ordo Video.** Save local video playlists as M3U8 files in Movies/Playlists, reorder or shuffle them. Play as music opens selected videos or a playlist in Ordo Music for audio playback. Videos can also join music playlists. The playback speed menu goes up to 3×.
- **Files.** Tapping a ZIP offers Open or Extract. The PDF viewer supports page jumps, page memory and dark pages.
- **Appearance.** The New design extends to the gallery, photo editor, video, storage analysis, vault and backups. Choose from 12 accent colours and 10 folder colours.

## Privacy

- No ads, trackers, analytics or in-app purchases. Local file management and media playback do not need a cloud account.
- Local file management and media playback stay on the device.
- Commands and file names are processed on the phone and are not sent to a model host.
- Network use follows features the user chooses: own servers, the built-in FTP server, local-network search, TV playback, model downloads, address lookup, and a chosen backup or sharing app.
- Model download hosts see the user's IP address. Android's download service adds its own connection details. FTP, plain WebDAV, SMB and TV transfers can be unencrypted.
- Vault keys stay in Android Keystore. App data is excluded from Android cloud backup and device transfer. Uninstalling Ordo or clearing its app data loses vault files unless they were backed up.
- Ordo does not send files or app data to the developer.

## Languages

Ordo has 12 interface options including English, German, Bengali, French, Hindi, Indonesian, Japanese, Portuguese, Russian, Spanish, Simplified Chinese and Traditional Chinese. AI commands understand English and German.

## Links

