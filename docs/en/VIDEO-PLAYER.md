<sub>[Deutsch](../VIDEO-PLAYER.md) · [English](../en/VIDEO-PLAYER.md) · [简体中文](../zh-CN/VIDEO-PLAYER.md) · [繁體中文](../zh-TW/VIDEO-PLAYER.md)</sub>

# Ordo's video player – Phase 1

As of 19.11.2026. This document describes the code, not a device test. Plan and sources:
`ordo-team/VIDEO-PLAN.md` (sections 3 and 4, Phase 1).

## Opening

The icon, category and selection menu treat `.webm` as video. Ordo checks the tracks of local WebM files in the background only when you open them. Ordo Music opens a file if all tracks are audio. A video track or an uncertain result keeps it in Ordo Video. **More › Play** sends the entire selection to Music if every selected video contains only audio. Otherwise Video plays the selection. Selecting WebM alongside music files such as MP3 hides Play.

A video from the file list (`MimeType.isVideo`) opens `viewer/video/VideoPlayerActivity`. The queue is
the videos in the same folder in visible order, starting from the one you tapped; with more than 1000, a window around it
(`audioQueue`, like the music player). It does not travel in the Intent: `AudioQueueRequests` holds it in-process; the Intent
carries only a token (the same class as for music, not generalized: smaller diff). The token stays
valid until the player closes, so a rebuilt Activity can find it again; after the process ends, only
the video from the instance state remains. Shortcuts (`OpenFileLaunchActivity`) open a queue with that one video,
or the other app if videos are ticked under “Open with other apps” (#629).

On Android 8 and later a shortcut gives the chosen app read access. Until Android updates older shortcuts, they still open in Ordo as on Android 7. After the process ends, only the current video from the selection remains. “Repeat all” then repeats just that video. Saved playlists are unaffected.

**Open with** also offers Ordo’s own viewers. Ordo remembers the exact file provider URI for 120 seconds and accepts it back once. Vault files and files under `Android/media` are excluded. For an archive entry, Ordo opens the read-only copy from `FileJobService.open`.

The Activity is exported for `video/*`. From other apps it plays only a `content://` URI with a read grant, never
one from Ordo’s own providers; `file://` and path extras are rejected (message and close). A `content://` video starts
with the last segment of the URI as the title; Ordo then asks the other app in the background for the real file name
(never on the main thread, the running video first, then dismisses the screen) and sets it on the `MediaItem`, i.e. in
the title bar, Video info, notification, and queue.

## Playback

The Activity owns its `ExoPlayer` (no service in Phase 1) and a `MediaSession` with ID `video.<UUID>` (the
music session in the same process uses the default ID; two player screens can overlap briefly when switching):
media keys and `dumpsys media_session`. Controllers may play and seek, but must not set their own items
(`onAddMediaItems` fails), or the start rule below would be lost. Audio focus is handled by
ExoPlayer (`setAudioAttributes(…, true)`, content type movie), unplugged headphones pause
(`setHandleAudioBecomingNoisy`), `WAKE_MODE_NETWORK` like music. Reading goes through `PathDataSource`: local
storage, SD card, SMB, SFTP, WebDAV, FTP; `content://` via Media3. `onStop` saves position and pauses
(except for Sound only, see Phase 3).

`PlayerView` with `surface_view`, without Media3 controls (`use_controller="false"`): Media3’s `DefaultTimeBar` jumps
on tap and breaks the house rule. Rotation and resize do not recreate the Activity
(`configChanges`). On phones (smallest width under 600 dp) orientation follows the video (`sensorLandscape`
for wide, `sensorPortrait` for tall films) until the Rotate screen button locks it; on tablets there is no
such button.

## Controls

Open **More › Sound › Louder than 100%**. **− Quieter** and **+ Louder** change gain in ten-point
steps from 100% to 200%. **Set to 100%** resets it. **Also for the next videos** lasts only for this queue.
Music and Video share the level on the built-in speaker. There you can swipe straight past 100%.
On other [outputs](AUDIO-PLAYER.md#louder-than-100), first raise the gain in **Sound** and confirm the prompt for headphones.
If you swipe below 100%, you can return to the starting level without lifting your finger.
Changing outputs ends the swipe. Lifting your finger then leaves a muted output muted.

- Top: Back, file name, Play on a TV, Subtitles, and ⋮. ⋮ opens the More sheet (`VideoMoreSheet`): Sound-style cards like the
  music player, grouped under Picture and sound (Sound, Audio track, Subtitles, Adjust picture, Picture enhancement with switch,
  Signal path), Playback (Playback speed, Chapters, Frame by frame, A-B loop, Sleep timer, Picture-in-picture), and File
  (Save frame, Video info, Open with another app, Delete for your own files, with the same question as in
  the file list: Move to trash or permanent delete); on wide sheets (tablet) the cards sit in two
  columns (`MasonryLayout`, from 320 dp per card). What does not exist (no chapters, no picture-in-picture, vault video)
  is missing there too. All player sheets use the same `KlangSheet` scaffold (handle, header with accent icon
  and close, cards, equally wide choice buttons in balanced rows, no window animation without motion);
  speed and sleep timer use the music Sound sheet artwork (flowing sound track, moon arc). Centre −10 s · Play/Pause · +10 s. Bottom: time (tap toggles remaining time) · `PlayerSeekSlider`
  (tap jumps to position, not swipe; hold still 150 ms to drag) · duration, below that speed, picture format, lock, rotate (phone), previous and
  next video.
- Sizes come from the music player dimensions (`audio_player_*`), which already grow on tablets (play 88 dp, otherwise
  56–64 dp); each button is at least 48 × 48 dp. A separate `layout-sw600dp` file is not needed for that.
- The bar hides after 4 s while the video plays; paused, after an error, or with TalkBack it stays.
  With it come and go the system bars (immersive, `BEHAVIOR_DEFAULT`: from Android 12 the back gesture with
  hidden bars passes through on the first swipe; the older `BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE` needed two,
  measured on Pixel 11 Pro XL, Android 16, 19.11.2026).
- Tap on the picture shows or hides the bar (after 300 ms, the double-tap window). Double-tap in the left 28%
  strip jumps 10 s back, in the right 10 s forward, each further quick tap 10 s more (display “+20 s”); in the
  centre play/pause (mpv-android zones). Right-to-left swipe mirrors the sides like the slider.
- Speed in the sheet with chips 0.5 · 0.75 · 1 · 1.25 · 1.5 · 2 · 2.5 · 3, pitch unchanged. Picture format cycles Fit → Fill →
  Stretch, briefly shown and announced as the button state.
- Lock: everything disappears except Hold to unlock; hold 600 ms to unlock, TalkBack unlocks with
  double-tap (Unlock action). Locked, no tap seeks.
- Error: calm message with reason (format, damaged, not readable, otherwise general, per Media3 error code) and
  Open with another app; the centre keys (−10 s, play, +10 s) step aside so they never cover the
  button. Next/previous tries the next video.
- Title is the file name without extension, as in the library.
- **At the end** (owner request, 19.11.2026): by default playback does not continue automatically. The picture stays on
  the last frame (`pauseAtEndOfMediaItems`), centred Watch again and, if there is one, Next video; the centre keys step aside. Back/next in the bar still work manually.
- **Repeat button** (`VideoRepeatMode`, tested in `VideoFormatsTest`): Stop at the end (`repeat`, dimmed) →
  Repeat this video (`repeat_one`) → Play next automatically (`playlist_play`, plays through the folder) → from the start.
  Remembered for all videos (SharedPreferences `video_settings`), state for TalkBack, short hint with the name. When
  repeating one video, its position is never cleared as “finished”, even if it plays past the end.
  For a playlist and for several selected videos (#633) the button goes Repeat off → Repeat all → Repeat this video;
  the videos then play one after the other, and the setting stays as it is.
- **Formats the device cannot handle:** If a decoder cannot start, Media3 often reports only “Unexpected runtime
  error” (W90, Unisoc, Android 16, HEVC 10-bit, 19.11.2026). So the message reads the cause chain
  (`DecoderInitializationException`, `MediaCodecDecoderException`, `MediaCodec.CodecException`) and the video track
  (MIME type, RFC-6381 codecs, bit depth) and says exactly “This device can’t play this video format (HEVC 10-bit).”,
  with Open with another app.
- **Audio track without decoder** (AC3 silent on W90): `onTracksChanged` sees a selected or sole
  audio track the device cannot decode; then calmly for 6 s at the top “The Dolby Digital (AC3) sound track isn’t supported on this device.” (AC3, E-AC3, DTS, TrueHD, AC-4 with names). If there is another playable
  track, it is chosen and the hint says so. The video keeps playing. Since FFmpeg audio (below), Ordo
  decodes AC3, E-AC3, DTS, and TrueHD itself; the hint remains for AC-4 and anything else neither device nor FFmpeg
  can handle.
- **Swipe gestures** (Phase 4 brought forward, `VideoGestures`, tested in `VideoGesturesTest`): A swipe starts only after
  2× touch slop and only along a clear axis (|dy| > 2·|dx| or the reverse). Vertical left: brightness for
  this window only (`screenBrightness`, no permission, at least 1 %, back to the system value in `onStop`);
  vertical right: media volume via `setStreamVolume` without the system slider (not when volume is fixed); 60 % of
  height maps to 0–100 %, haptic at 0 and 100 %. Horizontal: preview “12:40 · +0:30”, full width = 2:30
  (mpv-android), capped to video length, seek only on release; backward near the start aborts.
  Hold still 400 ms: 2× until release, then the previous speed. Every value appears in the hint pill. Like the
  double-taps, they never start in system gesture zones or the top 5 % strip; none when locked or with TalkBack.
  Turning individual gestures off (plan P4 goal 9) is not available yet.

**Gestures and system navigation:** no `setSystemGestureExclusionRects`. `VideoControls.isInGestureArea` discards any
touch that starts in `systemGestures`/`mandatorySystemGestures` left, right, or bottom or above
max(status bar, 5 % of height): it never counts as double-tap; a tap there only toggles the bar.
The bottom bar sits above the `navigationBars` inset plus 8 dp.

**TalkBack:** Every button has a description; play/pause toggles it; speed, picture format, and lock have a
state; the slider says “x of y”. The picture area has 10 seconds back/ahead and Show controls actions.

**Motion:** Fade and hints only when `Motion.any`, otherwise immediate.

## Continue where you left off

When you rename or move a video or its folder in Ordo, it keeps its playback position, watched status, subtitle and picture settings, and playlist entries. You can also resume after restoring it from the trash. A copy starts at the beginning.

`VideoResumeStore` (own SharedPreferences `video_resume`): key path + size + modification time, value position and
save time. At most 300 entries, oldest dropped; under 10 s, over 95 %, or with less than 10 s left the
entry is removed. Continue watching applies the same rule when reading with length from MediaStore (never
“0:01 left”).
Written every 5 s during playback, on `onStop`, and when switching to the next video; other apps’ `content://`
is never remembered. On open a pill “Resume at 0:41” (until 5 s of playback, stays if paused); tap jumps there,
otherwise the video starts at the beginning. Tested in `VideoResumeStoreTest` (keys, cap, 95 % rule) and
`VideoControlsTest` (tap zones, gesture margins).

## Ordo Video (own app icon)

Like Ordo Music: `BuiltInApp.VIDEO` with `launcher.VideoAlias` (blue, handwritten) and seven colours from
`../../utils/launcher-icon-colors.py`; all aliases off in the manifest, only the switch under Settings › Built-in apps
turns them on. Icon: Material Symbols `play_circle` (filled, scale 0.62 like the music note, chosen by codex)
on the same colour tile, also the monochrome layer. `VideoLauncherActivity` runs in its own task
(`taskAffinity` `me.zhanghai.android.files.video`, `documentLaunchMode=intoExisting`); the player stays in it.

The library: at the top Continue watching (remembered positions from `VideoResumeStore`, last watched first, at most 20,
as a horizontal card row with progress bar and “0:41 left”), below that All videos from MediaStore (all
storage, only existing files, hidden only with Show hidden files), newest first, as a grid with
16:9 preview and runtime in the corner; without preview (broken file) a calm video icon in the centre. Camera
names and other clearly machine-made titles (`VID_`, `PXL_`, `IMG_`, `MVIMG_`, Samsung `JJJJMMTT_hhmmss`,
`lv_<digits>_<yyyyMMddHHmmss>`, `grok_video_…`, Screenrecorder, WhatsApp Video / `VID-…-WA…`) are titled by their
timestamp, e.g. “18 Nov · 14:19” in the device language — from the name when it holds a stamp, otherwise from the
file; a title a person could have typed stays. TalkBack also names the real file. The list fades softly over 55 dp top
and bottom like the music library. A chip row filters by folder (natural name order as in the file list, independent of video order; visible from two
folders). Columns: about 180 dp per column, at least two; from 600 dp as wide as the music library content
(`musicContentWidthDp`). Previews come from the platform (`ContentResolver.loadThumbnail` from
Android 10, below that `ThumbnailUtils.createVideoThumbnail`) into a memory cache. Without storage access the same
prompt with button as in music; without videos a calm hint. One tap plays the video with its folder (sorted
by name) as the queue; from Continue watching the player jumps straight to the position (`EXTRA_RESUME`, only
effective together with Ordo’s token). Logic without Android in `VideoLibrary`, tested in `VideoLibraryTest`.

## Series, Watched, search, selection (library Pro)

**More** opens the library controls first, with sorting, picture cards for list and grid and the **Unwatched only** switch. Playlists add their own actions. **Appearance** offers colour and icon. **Ordo Video** contains Settings and **Open Ordo**. Selecting videos keeps the selection bar.

- **Series:** `library/VideoEpisodes` reads episodes from file and folder names: `S01E02`/`s2e10`/`S01.E03`, `1x02`
  (not `1920x1080`, not `10x264`), “Folge 3”, “Episode 9”, “Ep. 4”, “E03”, “Teil 2” (with “Staffel 2”/“Season 2”/
  “S2” in the name or folder), fansub anime “[Gruppe] Name - 03” (at least two digits, no resolution like
  720). Season folders “Staffel 1”, “Season_02”, “S3”; “Specials”/“OVA” are season 0. If the series name is missing before the
  number, the folder applies (above the season folder). A series needs at least two episodes. Tested with 56 names
  in `VideoEpisodesTest` (built by GitHub Copilot, rules tightened after a review by agy/Gemini).
- **Shelves** (`library/VideoShelves`, tested in `VideoShelvesTest`): Continue watching, Series (card → own page
  with seasons and episodes), Movies (over 40 min, in no series), Recently added (30 days, at most 20), then
  the folder chips and all videos. One episode plays with its season as the queue: with Play next automatically
  the season runs through. If the last watched episode of a series is finished, Continue watching offers the next
  (“Up next · S1 E3”), unless some episode in the series already has a remembered position.
- **Watched** (`library/VideoWatchedStore`, SharedPreferences `video_watched`, key path + size): the player
  marks at 95 % or less than 10 s left (not with Don’t remember places and not when repeating one
  video), manually via selection. Each card shows its progress; watched a full bar, never
  started a dot in the accent colour; More › Unwatched only filters. A position older than the
  watched mark drops out of Continue watching.
- **Search** (magnifier): every word must appear in title, folder name, or series name; case and accents
  ignored (“lowenzahn” finds “Löwenzahn”).
- **Selection:** Long press selects (TalkBack Select action), then each tap toggles. Top: Play (selection as queue),
  Share, Move to trash (with confirmation; if trash is off or a selected
  video cannot go there: Delete with
  notice), Mark as watched/unwatched, Move to vault (confirmation like the file list), Video info (one
  item) and Show in folder (one item; file list in the parent folder, scrolled to and selected). Back
  exits selection first, then search, then the series page.

## The new design

Only while Settings › Appearance › Design is set to "New" (`Settings.isNewDesign`); the classic one stays as it was. The files
`…Look.kt` only dress the existing views: ids, gestures and settings are the same in both.

- **Library** (`library/VideoLibraryLook`): the film started last stands at the top from edge to edge, with its name, progress,
  "Continue watching" and "Video info". If the device gives no picture of it, the next started one with a picture takes its
  place, and without any picture a cover made from the name. The folder chips sit under the title in the same bar on the same
  ground, with a soft edge below them; only the films scroll away. The sideways chip row fades exactly at the screen edge
  (`EdgeFadeHorizontalScrollView` / `fadeEnds`), not through the middle of the first and last pill. On a low window (height
  under 480 dp) the chips scroll with the page and fade out before the bar instead of being cut hard. The space the list
  leaves for the bar grows with the chip row (also when it is absent or the font is large). Below that "Also started" and the
  shelves; a heading with an arrow opens the whole shelf. Every card shows one time: the length or, once started, what is left.
- **Player** (`VideoPlayerLook`): previous, −10, pause, +10 and next stand on the picture, below it the seek line with its times
  (on the right what is left; a tap shows the whole length) and the tools. Their names share a baseline below the icons.
  The longest label determines the font size for the whole row. Upright, all of it moves right
  under the film. Chapters are gaps in the seek line. Only the edges get darker, not the film.
- **Sheets** (`VideoSheetLook`): "More" is a grid of tiles. The Sound sheet explains itself without technical terms, and its
  switch stands at the equalizer it turns on.
- **Colour:** one accent per screen (the chosen one, else orange) for progress, switches and ticks; everything else is neutral.
  White text keeps 4.5:1 even over a white film (`VideoLookTest`).

## Vault videos

A video in the vault opens (vault unlocked) in Ordo’s player; vault videos are the queue.
`vault/VaultVideos` streams it via Tink’s `newSeekableDecryptingChannel` (`VaultStore.openSeekable`) as a Media3
`DataSource`: decryption is segment-wise in memory, no plaintext on storage (images, PDFs, and
other files read the same way via `vault/VaultProvider`). The player may read only entries the unlocked vault has released;
lock (including after 2 min in the background) and process end revoke access. Vault videos get
no remembered position, no watched mark, no preview, and never appear in the library (MediaStore does not see the
vault); the player screen is then `FLAG_SECURE` (no screenshots, empty preview in Recents),
Open with another app is missing. Leaving the player closes it (as the vault locks); so background audio,
notification, or picture-in-picture never starts with a vault video. The file name does not leave the vault: the media item
has ID `ordo-vault:///<id>` and title Vault video, no cover, format only as MIME type; MediaSession,
lock screen, notification listener, and Bluetooth see only that (test `VaultVideosTest`).
What Ordo remembered about a film before the move (position, watched mark, subtitle and picture choice) goes into the vault
encrypted and comes back with the film to its old place. If the film is playing, for example as
sound in the background, the next one follows; after the last one the player closes.

Moving a film to the vault removes it from open queues even after a rename in Ordo. This also applies to picture-in-picture and casting to a TV. If the original path has been reused, Ordo checks both that path and the film’s new name when moving a file to the vault.

If you move an external subtitle file into the vault or delete it permanently, Ordo stops displaying those subtitles and forgets the selection. The video keeps its subtitle delay.

## Device test

`../../e2e/video-player.sh` (`--write`) checks plan goals 1–7 and 9 with clips from `ffmpeg`;
`../../e2e/no-midword-breaks.sh` walks through the player, lock, and speed sheet. Headphones and audio focus
(goal 8) and TalkBack (goal 10) need manual checking.

## Colour

All screens of Ordo Music and Ordo Video (player, library, tag editor, Sound sheet, their settings page)
take the accent colour from the theme (`colorPrimary`/`colorOnPrimary` of the accent overlays, whose contrasts
`accent_colors.xml` sets for light and dark); no accent colour is fixed in there. Each of the two apps has in
its settings its own Colour choice: Same as Ordo (default; follows Ordo’s accent and, when on, colours from the
wallpaper) or one of Ordo’s twelve accents (`AccentPreference`, as `AppAccentPreference` with
Same as Ordo first) or, from Android 12, a custom colour (`CustomAccentPreference`, Custom colour row below:
colour pairs from Combo Studio or a hex code). A custom choice still applies when wallpaper colours are on,
because it is explicit.
`CustomThemeHelper` applies the overlay per Activity (`AppAccentActivity`); changes rebuild the open screens of
the app immediately. Resolution (app choice → effective accent) is tested in `AppAccentTest`. Deliberately not
recoloured: the music player cover colours (Colours from the cover switch), placeholder covers, neutral
veils and pills over the video (black/grey with white text). Both libraries offer **More › Settings**. Ordo Music also offers Settings in the side menu.

## Ordo Video settings

Via **More › Settings** in the library (`settings_video.xml`, values in `Settings.kt`, meaning in `VideoPrefs`, tested in
`VideoPrefsTest`). Only lists and switches, no sliders; each row states its value.

- **Appearance:** Colour (see above).
- **Playback:** At the end (same setting as the Repeat button), Resume (Ask / Always automatically / Never),
  Default speed (0.5–3×), Double-tap jump (5/10/15/30 s; also applies to the ± buttons,
  their icon and TalkBack text; 15 s uses the plain arrow symbol because Material Symbols has no replay_15),
  Picture format at start (Fit / Fill / Stretch, like the button), Orientation (Follow the video / Like the system / Always
  landscape, phones only), Keep screen on.
- **Gestures:** one switch each for brightness, volume, swipe to seek, double-tap seek (off: a single tap only toggles
  the bar, without the 300 ms wait) and hold for faster; speed while holding (1.5/2/3×); Remember
  brightness (the last swiped brightness applies to the next video and when returning).
- **Sound:** preferred audio track language via `TrackSelectionParameters` (device language, Original = main track, German,
  English).
- **Subtitles:** preferred subtitle language (device language, German, English), Subtitles automatically.
- **Library:** Sort by (Newest / Name / Size / Length), View (Grid / List with preview on the left),
  Show “Continue watching”, Readable camera names, Hidden folders (pick from all folders with videos, with count).
- **Privacy:** Clear “Continue watching” (with confirmation), Don’t remember places (then no resume offer either).

## Video info

⋮ › Video info in the player and Video info in the library selection (long-press one video) open a sheet instead of the technical
file properties: title (and real file name), duration, resolution with frame rate (“1920 × 1080 · 30 fps”), HDR,
video codec in words (H.264, HEVC 10-bit, AV1 …), bit rate, sound tracks (codec, channels “5.1”, language), subtitles,
size, folder, recorded date (from the file, otherwise modification date). In the player the tracks come from what is playing
(every source, including SMB/SFTP and `content://`); in the library from `MediaExtractor`. Long-press a
line copies the value. Below, All file details opens the previous properties for owner, permissions, and
checksums; their tabs adapt now (`tabMode="auto"`, narrower margins, soft edge when scrollable),
also for audio files (same window).

## Picture (`viewer/video/picture/`)

Source of decisions: `ordo-team/QUALITAET-PANEL.md`, ideas 1–4. Logic without Android in `PicturePolicy` and
`SignalPath`, tested in `PicturePolicyTest`.

- **Match frame rate** (Settings › Picture): Off / Only when seamless (default) / Always. “Only when seamless” is Media3’s own
  behaviour (`Surface.setFrameRate` with `ONLY_IF_SEAMLESS`, frame rate × speed). “Always” turns off Media3’s strategy and
  from API 31 calls `setFrameRate(fps, FIXED_SOURCE, CHANGE_FRAME_RATE_ALWAYS)` with the file’s frame rate (not
  × speed, or Hold for 2× would switch the screen every time); on API 30 that means “only when seamless”. On
  leaving the player, in picture-in-picture, and on a new surface the custom rate is reset or set again
  (`FrameRateMatcher`). How long the screen stays black when switching is not measured.
- **Picture enhancement** (Settings › Picture: Off / Balanced (default) / Maximum; ⋮ › Picture enhancement for
  comparison): only for SDR without DRM when the video is shown at least 1.15× enlarged. Then
  `LanczosResample` (Media3, radius 3) exactly to the surface size and then **one** custom shader pass
  (`PictureShader`): debanding per libplacebo (`pl_shader_deband`), sharpening per AMD FidelityFX CAS, grain and
  TPDF dither ±1 LSB. One pass because Media3’s SDR chain stores each pass in 8 bit. Where debanding sees a smooth
  area, sharpening is skipped (CAS would otherwise boost banding edges). Values: Balanced CAS 0.4, one
  step, threshold 3/1000, grain 2/1000; Maximum CAS 0.8, two steps, threshold 4/1000, grain 4/1000; radius 16
  source pixels × scale, at most 64.
- **Pipeline:** Media3 builds its OpenGL chain only when resetting the renderer and keeps it afterward
  (`MediaCodecVideoRenderer.onEnabled`). So the decision is before `prepare()` (`PictureProbe`, `PicturePolicy.preEngage`):
  `MediaExtractor` reads for local files and `content://` size, rotation, colour transfer, profile, and PSSH of the
  current and next videos (at most 400 ms, cached per file). If the first video is SDR without DRM and
  it or the next is enlarged (in either orientation), the player starts with the chain (empty
  effect list, real effects follow with tracks and surface); otherwise without (HDR, Dolby Vision, large videos
  go straight from decoder to screen). Without probe (SMB/SFTP/WebDAV/FTP/archives, timeout, HEVC
  Main 10 without colour info), wrong probe, when enabling via ⋮ from a chainless start, and when a
  later queue video is the first enlarged one, Ordo attaches the effects and prepares once instead
  (`stop()` + `prepare()`, position kept); another SDR video without enhancement gets an empty effect list; an HDR or
  DRM video after that rebuilds the screen (`recreate()`), which again starts without chain. After
  switching it seeks to the same position while paused so the still frame shows the new effects.
- **Stutter:** If Media3 reports more than 2 dropped frames per second (in a block of at least 10), picture
  enhancement turns off for this screen, with a calm hint at the top (once). If the GPU fails on the chain
  (errors 7000/7001), Ordo does not try again until the next process start.
- **Measure on device:** `adb shell setprop log.tag.OrdoVideoPicture DEBUG`, reopen the video, `adb logcat -s
  OrdoVideoPicture`: decision per video, GPU time per frame (only with log, via `glFinish`) and every 120 frames
  mean and maximum. Value **not measured yet**.
- **Signal path** (⋮ › Signal path and button in Video info): Picture: decoder (hardware/software, name), format,
  resolution in → out (Lanczos or scaled by the screen), HDR type and whether the screen shows it or Android converts to
  SDR, frame rate with screen Hz and mode, active stages or why not, dropped frames.
  Sound: format, decoder (for passthrough “none”), sound stages (in the video player so far only speed), output device (from
  API 33 from Android, before that the most likely attached), sample rate vs Android output rate, channels with
  downmix or system spatial audio. Untouched stands only when nothing changed. Updates every second.
- **Frame pacing** (row in Signal path, `FramePacing`, tested in `PictureMeasuresTest`): Spacing of Media3’s
  planned release times per frame (`VideoFrameMetadataListener`, already on the vsync grid) divided by the
  display’s vsync duration, over the last 1200 frames, reset on seek, new video, and speed. If frame rate divides refresh rate, it shows “24 fps on 120 Hz: 99.9 % even (5 vsyncs per frame)”, otherwise
  “3:2 pulldown” with share and share of long frames vs expected (½ for 3:2). From 48 frames. That measures Ordo’s scheduling; what the panel actually showed is read by
  `../../e2e/video-picture.sh` from `dumpsys SurfaceFlinger --latency`. Goal per `ordo-team/WISSENSCHAFT.md` §1.2.6: 24p on
  120 Hz 99.9 % of frames exactly 5 vsyncs. Sources: developer.android.com/media/optimize/performance/frame-rate (24p on
  120 Hz without pulldown); Chapiro, Atkins, Daly, ACM TOG 2019, doi:10.1145/3338696 (judder depends on brightness).
  **Not measured.** Debug log every 240 frames: `pacing fps=… hz=… vsyncs={5=…}`.
- **Gamma to room light** (Settings › Picture, experimental, default off; `AmbientGamma`, tested in
  `PictureMeasuresTest`): ITU-R BT.2390-12 (03/2025), section on non-normative environments (BBC test, 21 people):
  γ_bright = γ_ref − 0.076 · log10(L_ambient / 5) for environments above 5 cd/m², γ_ref = 1.2 (system gamma per BT.2100).
  Assumption, to calibrate on device: lux of the light sensor → cd/m² via a matte room with 20 % reflection
  (L = E · 0.2 / π); full sunlight (100 000 lx) gives γ 0.96. Smoothed with 5 s time constant and at most 0.01 gamma per second (no
  pumping). In the shader as exponent ratio on luma like HLG OOTF: rgb · Y'^(γ/1.2 − 1), read per frame, without
  rebuilding the chain. Applies only while the picture enhancement pass runs; the sensor listens only with the visible
  player. Signal path row “Room light: 1 200 lx → gamma 1.11 (reference 1.20)”.
- **HDR display** (Settings › Picture, “Automatic” from factory or “Off (Android converts)”; `HdrToneMap`,
  `HdrToneMapEffect`, tested in `HdrToneMapTest`): HDR10 and HLG on a screen that cannot do that HDR type
  (`Display.HdrCapabilities.supportedHdrTypes`), Ordo converts to SDR itself; an HDR screen gets HDR
  unchanged straight from the decoder. Not for Dolby Vision, DRM, and FFmpeg decoding (e.g. Tab A8: no hardware
  decoder for HEVC Main 10, then Android converts as before). Curve: EETF from ITU-R **BT.2408-9 Annex 5** (up to
  BT.2390-8 there): in the PQ range 1:1 up to a knee, above that a Hermite spline that ends exactly on
  the screen peak; applied to max(R,G,B) so hue stays; then BT.2020 → BT.709
  (BT.2087 matrix), gamma 2.2. HLG gets the BT.2100 OOTF at 1000 cd/m² (system gamma 1.2). Target = peak brightness
  of the screen (`getDesiredMaxLuminance`, 100–2000 cd/m², otherwise HDR reference white 203 cd/m² per BT.2408 § 2.1).
  Source peak is not the mastering metadata but measured (idea from libplacebo peak detection in mpv, own code):
  a second small pass before the main one on 128 × 72 blocks (maximum and mean light per block from
  2 × 2 of 4 × 4 sample points, offset over four frames so all 16 are hit; over 1080p only every second
  frame), read back asynchronously via PBO and fence (nothing waits), 99.9th percentile of a 1024-bin histogram;
  smoothed over 20 measurements, if mean brightness jumps over 3 % PQ counts as a scene cut and the new
  scene applies immediately (between that sliding from 1 %, thresholds like libplacebo). The pass computes without `pow`: curve above the
  knee (256 values, rebuilt on new peak) and output level (1024 values) are R16F tables, error under 0.2 % or under
  one 10-bit code (tests); larger videos write straight at screen size. Path through Media3: Ordo’s own video renderer
  (`AudioRenderersFactory.buildVideoRenderers`, otherwise like Media3’s) builds the video graph via `HdrGraph`; for
  this case it keeps output HDR (only then do effects get linear BT.2020 in RGBA16F, otherwise Media3’s
  input shader already converts with a fixed curve) and writes to the screen surface without BT.2020-PQ colour space (like Media3 to
  an encoder). The surface is SDR then; Android does not convert a second time; the effect outputs
  light values whose PQ code matches the desired SDR code. The chain is bound to the renderer: switching between HDR pass and SDR in the queue rebuilds the screen. Picture enhancement (Lanczos,
  CAS, deband) still does not run on HDR. Signal path: “HDR10 → SDR by Ordo for this screen: peak measured
  … nits, target … nits”. GPU time is always measured; if after settling two seconds in a row (each ≥ 10
  frames) the mean is over 10 % of frame time (frame rate × speed: 24 fps 4.2 ms, 60 fps 1.7 ms; without frame rate 2 ms),
  Android takes over until process end. The rebuilt screen then shows the hint once and in Signal path
  “HDR10, Android converts it to SDR: Ordo’s conversion was too slow here (… ms per frame, limit … ms)”. Two deviations from the annex after the
  picture review panel (21.11.2026, highlights saturated too early): lower knee, `KS = 2·maxLum − 1` instead of `1.5·maxLum − 0.5`
  (`KNEE_OFFSET` 1 not 0.5; at peak 1083 on 540 cd/m² it sits at 266 not 380, reference white 203
  stays 1:1), and the spline ends with slope 0.75 not 0 (`END_SLOPE`; 1 made the shoulder S-shaped in the second
  panel round). Computed: grey ramp 400…1000 cd/m² then lands on 211…249 (8 bit) instead of 222…251 with
  248–255 collapsed, 900/950/1000 cd/m² sit 3–4 code values apart not 0. Monotone and never above target
  for all targets ≥ 100 cd/m² (start/end slope 2 and 1.5 × secant, inside Fritsch–Carlson circle; test).
  **Measured 21.11.2026, Tab S9 Ultra** (Adreno 740, Android 16; the screen can do HDR, so in the developer build
  output as SDR, target 540 cd/m² from `getDesiredMaxLuminance`), test clips HDR10/HLG 1920 × 1080 and HDR10 3840 × 2160
  (generator see PR): GPU time per frame (`EXT_disjoint_timer_query`, mean per second) 1080p 0.74–1.07 ms (peak
  1.6 ms), 4K 1.9–2.7 ms. With the then fixed 2 ms limit 4K fell back (log “HDR to SDR off: 2.18 ms”, rebuild
  without pass); with the frame-time limit 4K24 (4.2 ms) keeps the pass, 4K60 (1.7 ms) would fall back. The pass is memory-limited (RGBA16F read and write;
  bright, poorly compressible pictures cost more). Measured peak: night 191 (target 180), day 1 054 (target 1 000;
  compression overshoot at edges), scene cut at 4 s recognized immediately, steady rise 200→1000 without
  cut (282 → 441 → 639 → 851 cd/m² per second). Screenshot day scene (8 bit): 203 cd/m² white 165 (Samsung 166),
  stripes 900/950/1000 cd/m² 244/248/252 (Samsung 251/253/253), grey ramp 300…1000 cd/m² 196, 212, 220, 226, 231, 237,
  244, 252 (Samsung 188 … 251, 255); HLG as bright as PQ (Samsung’s own HLG playback: white 138). Picture review
  panel (codex, Gemini, Copilot, Cursor) round 2 (still with slope 1): all four “Ordo better”, especially highlights and HLG. Tab A8: no HEVC-Main-10 decoder, HDR there
  runs via FFmpeg without the pass.
- **Adjust picture** (⋮ › Adjust picture, `PictureAdjustSheet`): brightness, contrast, saturation, colour temperature, and
  sharpness each −3…+3 with −/+ (48 dp, no slider), live. All in **the same** pass of `PictureShader`: one
  4×4 colour matrix (`PictureAdjust.colorMatrix`, tested in `PictureAdjustTest`; order colour temperature → saturation
  around Rec.709 luma → contrast around 0.5 → brightness; per step ±0.03 / ×0.08 / ×0.15 / R·B ±3 %) after
  room-light gamma and before grain and dither; sharpness + adds 0.2 per step to CAS, sharpness − blends up to 60 % to
  3×3 mean. Values are read on the GL thread per frame (`PictureLive`), without rebuilding the chain. If the chain
  does not run (e.g. video as large as the screen), the existing rules apply (`PicturePolicy.pipeline(…, adjusted)`,
  `preEngage(…, adjusted)`): remembered values enable the chain before `prepare()`, otherwise prepare once.
  Without picture enhancement then without Lanczos and with `ADJUST_ONLY` (dither only). Not for HDR, DRM, or failed
  GPU (the sheet says so). Remembered per video (`PictureAdjustStore`, at most 300): never for vault videos,
  other apps’ `content://`, or with Don’t remember places; Clear “Continue watching” clears them too. Reset.
- **Remove interlacing** (Automatic/On/Off in the same sheet): detected from `Format.initializationData`
  (`Deinterlace`, tested in `DeinterlaceTest`): H.264 SPS `frame_mbs_only_flag` 0, MPEG-2 sequence extension
  `progressive_sequence` 0; for H.264 with film frame rate (≤ 24.5 fps) the flag alone counts as unknown
  (Blu-ray encoders set it for full frames too); other codecs count as unknown (switch). A dedicated first pass on the
  original lines before Lanczos (`DeinterlaceEffect`): linear blend 1-2-1 only where a line diverges from both neighbours in
  the same direction (combing), calm areas keep their resolution. No YADIF (would need neighbouring frames).
- **Licences:** CAS MIT (text in the header of `PictureShader.kt`), libplacebo LGPL-2.1-or-later (under §3 passed on as GPL-3.0);
  both in `res/raw/licenses.xml`. New dependency `media3-effect` 1.11.1.
- **Device test:** `../../e2e/video-picture.sh` (`--write` list in `../../e2e/run.sh`).

### Detail plus and measurements (`DetailPlus`, `DetailPlusEffect`, `MpvHook`, `PictureMeter`, `MeteredEffect`)

Source: `ordo-team/LOKALE-QUALITAETS-KI.md`, recommendations 1 and 2. Logic without Android in `DetailPlus`, `MpvHook`, and
`PictureMeter`, tested in `DetailPlusTest`, `MpvHookTest`, `PictureMeterTest`.

- **Upscaling** (Settings › Picture; the choice opens a Sound-style sheet with icon and short explanation per option): Standard (Lanczos) / Detail plus: film / Detail plus: cartoon /
  Automatic (default from factory since 0.18). Film = **FSRCNNX x2 8-0-4-1** (igv, shader file LGPL-3.0-or-later, repo GPL-3.0), cartoon =
  **Anime4K CNN x2 M** (bloc97, MIT).
- **Automatic** (`DetailPlus.auto`, tested in `DetailPlusTest`) decides per film, in this order:
  picture enhancement off (HDR, DRM, switched off) → Lanczos; less than 1.5× → Lanczos; network not runnable on this GPU, already
  fallen back for this film, or **predicted** GPU time > 8 ms → next tier. Tiers: for
  anime (path, genre, or title: anime, zeichentrick, cartoon, manga, animation, OVA, fansub groups, pattern
  `[Gruppe] Titel - 01`) cartoon → film → Lanczos, otherwise film → Lanczos (FSRCNNX beat Lanczos+CAS even on
  cartoon, table below). The prediction is the last measured GPU time per
  megapixel input (`DetailPlus.Budget`, the network runs at source size) times this film’s pixels, per network and
  app version remembered in settings; without measurement Automatic never shows an unmeasured network: Lanczos plays while `DetailPlusBench` measures the network in a separate GL context in the background: first one frame 480×270 (if it is already so slow that a 960×540 film
  would need more than triple 8 ms, measurement ends there: on a budget device ~40 ms GPU instead of eleven full
  frames), otherwise 3 warm-up and 8 measurement frames 960×540; per frame GPU timer (0, GL error or disjoint → wall clock) and
  clock right after, median recalculated to peak clock. If measurement fails, Automatic skips this
  network for the screen (anime: continue with film). Tab S9 Ultra, fresh install (21.11.2026): 0.6 s Lanczos,
  measurement 4.3 ms/MP (on screen 3.6 ms/MP, i.e. on the safe side) → film, 0 dropped frames. In the
  debug build `adb shell setprop debug.ordo.detailplus.slowdown 40` simulates a budget device: one frame 480×270,
  178 ms/MP → Lanczos after 0.4 s, the network never appears on screen. W90 and Tab A8 were not reachable via adb:
  measure there anew.
  Fallback with Automatic is silent (no hint); Signal path states the reason, e.g. “Automatic: Detail plus
  film, because 960 × 540 → 2960 × 1665 and 5.6 ms free” or “Automatic: Lanczos 3, because Detail plus would need 81.0 ms
  here (target 8.0 ms)”.
- **When:** only when picture enhancement runs (SDR, no DRM, on) and the video is enlarged at least **1.5×**.
  Chain: network ×2 → `LanczosResample` to the surface → picture enhancement pass at **half**
  CAS strength (the network already sharpens).
- **Integration:** The original mpv shaders sit unchanged in `assets/detailplus/` (weights as constants, no
  download, ~109 KB total). `MpvHook` reads the `//!HOOK/BIND/SAVE/WIDTH/HEIGHT` passes and emits per pass a
  GLSL-ES-3.00 fragment shader with mpv macros (`NAME_pos/_pt/_size/_tex/_texOff`); because libplacebo has y = 0 at the top and
  GL at the bottom, the macros flip y. `DetailPlusProgram` (one `GlEffect`) runs all passes in separate **RGBA16F**
  textures (features are signed, Media3’s 8-bit passes would destroy them), textures reused after last use. FSRCNNX works like in mpv only on luma (Y' from R'G'B', BT.709); colour is added
  bilinearly doubled.
- **Faster (0.18):** `MpvHook.groups` draws consecutive passes of the same size that do not read each other
  in one go with multiple render targets (FSRCNNX: 14 passes → 8 rounds, pairs read their
  inputs only once; Anime4K stays at 9). Luma reads FSRCNNX directly from the picture (no separate luma pass, no
  luma texture). The last pass, the doubling, writes straight into Media3’s output including colour (no 2× half-float
  texture, no separate finish pass). Passes at source size read whole texels (`texelFetch`, edge like
  `CLAMP_TO_EDGE`) and compute in **mediump** (half float, double rate on Adreno); the last pass computes positions
  in highp, only its sum in mediump. Needs OpenGL ES 3 with half-float render targets (ES 3.2 or
  `EXT_color_buffer_(half_)float`); otherwise the pass only copies and Ordo falls back to Lanczos (Signal path states the reason).
- **Fallback:** network GPU time mean over one second **> 8 ms at peak GPU clock, two seconds in a row** (from 10 measured
  frames; measured time × current/peak clock from `/sys/class/kgsl/kgsl-3d0/devfreq` where readable – Adreno; otherwise
  the measured time) → Lanczos for this screen, with calm hint. Dropped frames count only where the GPU
  cannot measure the pass (no `EXT_disjoint_timer_query`): then every frame in settled playback (2 s after
  start, seek, pause, or new effects), and a Media3 stutter block drops Detail plus first, then the
  whole picture enhancement. With GPU timer they say nothing about the pass (Tab S9, 21.11.2026: 1–14 dropped frames
  after start and seeks disabled a 0.8 ms network). Toggling via ⋮ resets both.
- **Measurements** (⋮ › Signal path, bottom, collapsed and off): tap starts measurement, tap again ends
  it. Without measurement nothing is wrapped and nothing measured, except GPU time of the Detail plus and HDR passes (for
  fallback). Measured: GPU time per pass (Detail plus, Lanczos, picture enhancement, HDR → SDR) via `EXT_disjoint_timer_query`
  (`GL_TIME_ELAPSED_EXT`, results fetched frames later, nothing waits; without extension only when measuring via
  `glFinish` and CPU clock), dropped frames (`DecoderCounters`), thermal headroom (`PowerManager.getThermalHeadroom`
  from API 30, every 5 s, preview 10 s), CPU time of the sound chain per buffer and audio underruns
  (`onAudioUnderrun`), measurement duration. Share as CSV sends one line per second (`ordo-messwerte.csv`; columns in
  `PictureMeter.HEADER`).
- **Quality on pop-os** (RTX 3070, ffmpeg 6.1.1 `libplacebo` with the same mpv files): original → half size
  (bicubic) → ×2 back, 5 s each (120–300 frames), PSNR/SSIM vs original, all via libplacebo with
  `dithering=-1` and yuv420p (`../../utils/detailplus/quality.sh`, raw values in `../../utils/detailplus/results-2026-11-20-pop-os.csv`). Lanczos+CAS: ffmpeg `cas` 0.4 as an approximation of Ordo CAS.

  | Clip | Lanczos | Lanczos+CAS 0.4 | Anime4K CNN x2 M | FSRCNNX x2 8-0-4-1 |
  |---|---|---|---|---|
  | Realfilm (Tears of Steel 720p → 640×266) | 42.24 dB / 0.9905 | 42.22 / 0.9888 | 42.25 / 0.9899 | **43.82 / 0.9931** |
  | CGI (Sintel 1080p, 1920×816) | 43.89 / 0.9869 | 43.40 / 0.9833 | 44.31 / 0.9859 | **45.22 / 0.9887** |
  | Graphics/text (Motion design 1080p) | 37.26 / 0.9819 | 37.35 / 0.9777 | 42.37 / 0.9876 | **42.28 / 0.9884** |
  | 2D cartoon (Sita Sings the Blues 1080p) | 37.57 / 0.9639 | 37.78 / 0.9656 | 39.63 / 0.9674 | **40.25 / 0.9738** |

  Values: luma PSNR (dB) / luma SSIM. FSRCNNX beats Lanczos+CAS on all four clips (+1.6 to +4.9 dB),
  Anime4K M only clearly on graphics and cartoon; on live action it ties and is slightly worse in SSIM, therefore
  Automatic = film except for anime names. Real anime line art (what Anime4K was trained for) was not in the
  test set; PSNR/SSIM prefer smooth results; a blind A/B by Belkis is still missing.
  **Port verified** (20.11.2026, pop-os, desktop GL via `#version 300 es`): The passes generated by `MpvHook` (all 23
  compile) run in a Python reimplementation of `DetailPlusProgram` (`../../utils/detailplus/dump.sh` and `harness.py`, same texture sequence,
  same finish shader). Anime4K result vs libplacebo running the same shader on the same image: **66.4 dB**
  (Sita) and **61.4 dB** (Tears of Steel), practically identical; without y flip only 47.7/45.8 dB. So orientation is
  correct. FSRCNNX (luma path with bilinear colour, RGB PSNR of one frame): 40.61 dB vs 40.50 without
  flip; bilinear alone 36.67 dB. Since 0.18 the reimplementation only checks individual passes (without groups, with
  its own finish shader); groups and finish into output are checked on device (picture table below).
- **Measured on device (21.11.2026, Galaxy Tab S9 Ultra landscape, 2960×1665, 24 fps, muted, Ordo Dev 0.18.0 beta build):**
  Tools in `../../utils/detailplus/device-*.sh` (clips from `device-clips.sh`: the 5 s clips from `quality.sh` looped to 3 min).
  Per pass via GPU timer in a measurement build (not in the repo), clock via `devfreq/cur_freq` every 5 s.

  | FSRCNNX, input 1267×540 | Passes | GPU time at 220 MHz | at peak 719 MHz (recalculated) |
  |---|---|---|---|
  | 0.17.0 | 16 | **13.45 ms** | 4.12 ms |
  | Groups + luma from picture + finish into output + texelFetch, highp | 8 | 11.38 ms | 3.48 ms |
  | … and mediump sums (0.18) | 8 | **8.11 ms** (−40 %) | 2.48 ms |

  The governor holds the GPU at 220–295 MHz during playback (31–41 % of peak). The 8.10 ms from 0.17 QA
  were therefore time at low clock, not what the network needs: only at peak clock is the 8 ms limit
  a limit. A first anime run fell back after 66 s in **one** second with 8.12 ms (clock read while the
  GPU was boosting; otherwise 1.4 ms): since then GPU time counts only when two seconds in a row are too slow.
  Long runs with Automatic (real build, 3 min per clip, thermal status before/after 0):

  | Clip (input) | Choice | GPU time peak mean / max | measured at ~230 MHz | dropped frames |
  |---|---|---|---|---|
  | 540p (1267×540) | Film | 2.49 / 3.44 ms | 8.13 ms | 0 |
  | 720p (1725×720) | Film | 4.60 / 6.52 ms | 13.89 ms | 0 |
  | 1080p (2588×1080) | Lanczos (1.1×) | – | – | – |
  | Anime 540p (960×540) | Cartoon | 1.42 / 1.65 ms | – | 0 |

  **Picture** (still frames 960×540 → 2960×1665 on the Tab, screenshot vs original, Lanczos-scaled,
  `device-shots.sh`/`device-quality.sh`; SSIM-Y / PSNR-Y):

  | Image | Lanczos 3 + CAS | Detail plus 0.17.0 | Detail plus 0.18 |
  |---|---|---|---|
  | Sintel (CGI) | 0.98884 / 45.35 dB | 0.98938 / 45.76 dB | 0.98936 / 45.64 dB |
  | Sita (cartoon) | 0.93518 / 36.19 dB | 0.94376 / 37.34 dB | 0.94388 / 37.32 dB |

  0.18 computes like 0.17 (difference in dither noise) and stays above Lanczos+CAS. mediump costs
  nothing measurable: highp sums 0.94147 / 36.78 dB vs mediump 0.94144 / 36.77 dB (both still with the colour bug below).
  An early build lost colour (sampler set before the program was active: all grey, SSIM-Y barely fell);
  `device-quality.sh` therefore also measures colour spread. Open: W90 and Tab A8 were not reachable via adb during the run; Pixel 9 not measured. Battery not measured.
- **Licences:** Anime4K MIT, FSRCNNX LGPL-3.0-or-later (both notices still unchanged in the shader file headers and
  in `res/raw/licenses.xml`). No new runtime library.
- **Device test:** `../../e2e/video-detailplus.sh` (`--write` list).

## Background, picture-in-picture, sleep timer (Phase 3)

Code in `viewer/video/background/`; the Activity only calls `VideoBackgroundController` (build session, `onStop`,
`onUserLeaveHint`, `onPictureInPictureModeChanged`, ⋮ entries, `release`). The player stays in the Activity (smallest
change, no controller detour); the service only hosts its session.

- **Keep playing in the background** (Settings › Playback, `VideoBackgroundPrefs.BACKGROUND`): Off (default) /
  Sound only. With Sound only, `onStart` starts the own `VideoPlaybackService` (`MediaSessionService`, FGS
  `mediaPlayback`) and attaches the player’s session; Ordo Music’s `AudioPlaybackService` and its queue
  stay untouched. The service starts while the screen is in the foreground because Android 12+ forbids switching to the
  foreground from the background; so the media notification is already there during Sound only
  while watching. `onStop` lets a running video keep playing and only disables the video track
  (`setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true)`), `onStart` enables it again without restart. Closing the
  player or its picture-in-picture window always pauses (`VideoBackgroundRules.keepsPlaying`, tested).
  Notification: own channel `video_playback`, own ID 2001 (Media3’s default 1001 is music’s). Its
  cover is a frame from the video (`VideoFrameLoader`: `MediaMetadataRetriever` at the current position, at least
  10 % in; only local files and `content://`, over the network no cover). Tapping notification or
  lock screen goes via `VideoSessionActivity` (shows nothing) back to the running player’s task.
  The service deliberately has no `MediaSessionService` intent filter: Media3’s `MediaButtonReceiver` expects exactly
  one such service (music’s).
- **Picture-in-picture** (switch, default on, `VideoBackgroundPrefs.PIP`; only with `FEATURE_PICTURE_IN_PICTURE`, otherwise
  ⋮ › Picture-in-picture is missing too): from Android 12 `setAutoEnterEnabled` only during playback, Android 8–11 via
  `onUserLeaveHint`. Video aspect ratio (with pixel format, capped on Android at 1:2.39–2.39:1,
  `VideoBackgroundRules.pipAspect`), `sourceRectHint` from the picture area, `setSeamlessResizeEnabled(false)`. Actions
  −jump · play/pause · +jump (jump from settings) via a non-exported receiver.
  In the window the bar, hints, and pills draw nothing (empty `clipBounds`, their logic still runs),
  subtitles stay. Position save continues (5 s interval). Closing the window pauses.
- **Keep playing in a small window on Back** (switch Keep playing in a small window on Back, default off,
  `VideoBackgroundPrefs.BACK_PIP`, issue #270): an own `OnBackPressedCallback` in `VideoBackgroundController`
  (registered before frame mode from `VideoSeekPro`, so that runs first; sheets and dialogs have their own
  windows). It is enabled only while Back would really enter picture-in-picture (`VideoBackgroundRules.backEntersPip`:
  switch on, `pipAvailability` free, i.e. Android 8+, `FEATURE_PICTURE_IN_PICTURE`, and app op
  `OPSTR_PICTURE_IN_PICTURE` not denied; video playing; not split-screen, not already in the window;
  no vault videos). Recalculated on start, playback change, switch, resume, and window mode change.
  With switch off it is never enabled; Back then behaves as before via the system. If
  `enterPictureInPictureMode` fails anyway, Back closes as before. Without picture-in-picture the switch is greyed out
  with reason in the summary. Home, Sound only, and Cast unchanged. Closing the window ends the
  player like Home. Device test: `../../e2e/video-back-window.sh`.
- **Sleep timer** (⋮ › Sleep timer, `VideoSleepTimer`): equal-width buttons Off · 15 · 30 · 45 · 60 min · End of video;
  while running the sheet names the time left. The last 10 s fade audio (`SleepTimerSchedule` from music), then
  pause. End of video also stops with Repeat or Play next automatically.
- **Audio focus, headphones:** as before ExoPlayer (`handleAudioFocus`, `setHandleAudioBecomingNoisy`) – same as
  music defaults (duck, pause on brief loss and continue after, pause on unplug), including in the
  background. Music switches Focus: pause instead of quieter and Continue on headphones do not apply to videos.
- **Media keys with music and video:** Android sends them to the last active session (who played last);
  whoever started last wins. Because video takes audio focus, music pauses when a video starts.
  When the video player is closed, the session belongs to music alone.

### Public interface (hooks for later automation, no AI)

`viewer/video/background/VideoActions.kt` like `MusicActions`: `VideoActions` (play file/folder, seek, speed,
audio and subtitle language, set/cycle repeat, sleep timer, query state), `VideoSelection`
(without Android, tested in `VideoSelectionTest`: normalize language tags “deu”/“de-DE” → “de”, pick matching track,
folder queue by name), `ControllerVideoActions` on a connected `MediaController`;
`VideoBackground.actions(context, controller)` delivers them ready (token: `VideoBackground.session?.token`). Own
session commands (`VideoCommands`: `SLEEP_TIMER`, `SET_AUDIO_LANGUAGE`, `SET_SUBTITLE_LANGUAGE`, `SET_REPEAT`,
`CYCLE_REPEAT`, `GET_STATE`) only get Ordo’s own controllers (not the notification) and trusted
system controllers (`isTrusted`); all others may still only play and seek, never set their own items.

**Device test:** `../../e2e/video-background.sh` (`--write`): sleep timer sheet, Home → `pinned` and plays, media key
in picture-in-picture, Sound only with screen off (plays, position runs, channel there), wake shows the player. Then
`../../e2e/audio-player.sh` (music queue untouched). Open (measure): whether Samsung One UI disables picture-in-picture for Ordo;
media keys with two sessions on real devices; whether `dumpsys` writes `mode=pinned`.

## Subtitles (Phase 2)

Code in `viewer/video/subtitles/`, no new library. The Subtitles button at the top of the bar opens a sheet:
Off, sidecar subtitle files, tracks in the film, Load subtitles… (Ordo’s own picker, in the film’s folder),
for one file and one text track in the film the delay, for one file the character encoding, for all films the
**subtitle style** with live preview (16:9, light picture on the left, dark on the right, drawn by Media3’s own
`SubtitleView` like in the player): size (60–200 % in 10 % steps, −/+), font (Standard, Medium, Condensed, Serif;
Android font families, no bundled font), edge (Outline, Shadow, Box), colour (White, Yellow,
Cyan, Green), height (distance from bottom of picture 2–30 %, −/+), Like the system (Android subtitle settings via
`CaptioningManager`, `setUserDefaultStyle`/`setUserDefaultTextSize`; size, font, edge, and colour grey out
then), Styles of the file (ASS/SSA keep their own colours, fonts, sizes) and Reset style. No sliders.

- **Sidecar files** (`SubtitleFiles.sidecars`, tested in `SubtitleFilesTest`): same name as the film, case-insensitive, extensions `.srt .vtt .ass .ssa .ttml .dfxp`, language tags in between like `film.de.srt`,
  `film.en.forced.srt`, `Film.DEU.ass`, `film.German.srt`, `film.mkv.srt`. The first language tag counts (ISO 639-1/-2
  plus `ger`/`fre` …, English names); `cc`, `sdh` count as SDH tags; `hi` as first language is Hindi (`film.hi.srt`), after a language
  (`film.en.hi.srt`) only the first counts. Code page follows the main language (`ru-RU` → 1251). Only for
  Ordo paths (including SMB/SFTP), never other apps’ `content://`; there only Load subtitles… works.
- **Character set** (`TextCharset`, shared with Ordo Music): BOM (UTF-8, UTF-16), then strict UTF-8 (`REPORT`),
  otherwise a legacy Windows code page: after the file’s language tag (1250 Central Europe, 1251 Cyrillic, 1253
  Greek, 1254 Turkish, otherwise 1252), without tag Ordo detects Cyrillic/Greek text from bytes (over
  80 % of letters from 0xC0), otherwise device language applies. Android has no public charset detector
  (`android.icu.text.CharsetDetector` is hidden). In the sheet it shows “Automatic (windows-1252)” for what was detected;
  UTF-8, ISO-8859-15, and the code pages can be forced per file (`SubtitleStore.Entry.charsetFile`, content key of the file: size + CRC32). Valid UTF-8 with umlauts and files with BOM Ordo always reads as
  Unicode: a forced code page would only show “fÃ¼r” (owner’s Tab S9, 20.11.2026, after a
  crawler run); the choice is then forgotten. A choice from older versions (applied to all files of the film) is discarded.
  The same detection applies to lyrics (`.lrc`/`.txt`), M3U playlists, and subtitles when casting.
- **Rendering:** The file is read itself and parsed with Media3’s own parsers (`DefaultSubtitleParserFactory`:
  SubRip, SSA/ASS, WebVTT, TTML), then every 50 ms by playback position into the `SubtitleView` of
  `PlayerView` (`SubtitleTimeline`); the player’s text tracks are off meanwhile. ASS: text and position only
  (`\an`, `\pos`), no effects. At most 8 MB per file.
- **Delay** ±0.1 s / ±1 s (at most ±10 min) only shifts lookup on the timeline, without reload.
- **Reading direction.** In subtitle files and embedded text tracks, the first strong character sets the direction
  of each line. A leading dialogue dash or number has no effect. Exclamation marks in Arabic, Hebrew and Persian
  sentences appear on the left even when the app is in English.
- **Text tracks in the film** (SRT, ASS, WebVTT, TX3G, CEA in MKV/MP4) Ordo draws itself: `Player.Listener.onCues`
  puts each cue group with its time into an `EmbeddedCueQueue` (tested in `EmbeddedCueQueueTest`: delay,
  pause, speed, seek, reading aid); every 50 ms the group for playback position − delay is shown. Pause and speed
  need nothing special; a seek clears the queue, the renderer sends the new position. For earlier
  (negative delay) `SubtitleLead` (a `ForwardingRenderer` around Media3’s `TextRenderer`) asks the renderer for the
  delay ahead; cues wait in the queue. If that lead changes, Ordo seeks to the same position
  (short reload like audio delay), otherwise skipped lines would be missing. Changed
  SDH settings apply to lines from then on. Limit: further ahead than Media3 buffered (about 50 s)
  an early line arrives late. After a seek, with positive delay up to that length of lines before the
  seek position can be missing. SDH options (sounds, speaker colours) and reading aid (line stays for its
  reading time, never over the next) apply like for files; Slow down briefly for fast text only for files (a track line’s
  duration is known only at its end). **Bitmap subtitles** (PGS, VobSub, DVB) stay with Media3’s own
  rendering without shift; the sheet says Shifting works for text subtitles only.
- **Tracks in the film** (MKV/MP4: SRT, ASS, WebVTT, TX3G, PGS, VobSub, DVB) go via `TrackSelectionOverride`. Without choice
  only “forced” tracks come on automatically (`setIgnoredTextSelectionFlags(SELECTION_FLAG_DEFAULT)`). Bitmap subtitles
  (PGS, VobSub, DVB) do not take the style; the sheet says so.
- **Automatic** (`SubtitleChoice.pick`, tested in `SubtitleLogicTest`): first the remembered choice for this film
  (track by ID, otherwise by language); otherwise with Subtitles automatically on (default on), if sound is not already in the
  preferred language: file in the language, track in the language, file without language tag.
- **Remembered per film** (`SubtitleStore`, SharedPreferences `video_subtitles`, key = path URI): choice, delay,
  charset (only for the file it was chosen for); at most 300, oldest dropped; not with Don’t remember places, cleared with Clear “Continue watching”.
  Style applies to all films.
- **Position and size in the picture:** `SubtitleView`, content frame, and surface fill the whole player; the picture uses
  Ordo’s picture pipeline with letterboxing, and `player.videoSize` is the effect chain output (as large as the
  surface). Visible picture height therefore comes from `player.videoFormat` (width, height, rotation,
  pixel aspect ratio) and fit (only Fit has bars; `VideoSubtitles.pictureHeight`). Size and
  margin are converted to that (BBC: share of “active video height”); before, lines stood huge in the portrait black bar
  under the picture (Tab A8, 20.11.2026). Distance from the bottom of the picture per choice (default 8 % like Media3). When the
  control bar is visible, subtitles move 3 % above it, measured on screen (`getLocationOnScreen` of
  `SubtitleView` and bar), refreshed on every layout of both and every new video size. Before that was missing on
  first pause (Tab A8, 20.11.2026: the line sat on the timeline). WebVTT lines with default position (negative
  line number) and ASS bottom lines (`\an1`–`\an3`, fraction ≥ 0.8) Media3 places at the view edge, past
  padding: Ordo turns them into lines without position (`VideoSubtitles.isAtBottom`) so margin and bar
  apply. Positions top and centre (signs, `\pos`) stay.
- **Video info** lists the files as extra subtitle rows (“German · film.de.srt”).
- **Interface for later:** `VideoSubtitles.choices()`, `currentChoice()`, `choose()`, `pickFile()`; no AI in the
  player.

### Reading aid, SDH, contrast (from `ordo-team/WISSENSCHAFT.md` §3)

Applies to subtitle files (Ordo drives their times); tracks in the film show with Media3’s own times.

- **Reading aid** (`ReadingAid`, setting Off / Normal 17 / Slow 13 / Fast 20 characters per second, default 17):
  Each line needs the longest of characters ÷ limit, **0.3 s per word**, and **1 s per line**. If the file shows it
  shorter, it stays longer, but at most until the next line starts (never overlapping; overlaps
  the file itself has stay). Characters count with spaces, one line break as one. Pieces of a line
  (WebVTT/TTML deliver chunks) are merged first. The film’s times never change; picture and sound
  stay in sync.
- **Slow down briefly for fast text** (default off): While a line is above the limit, the film runs at
  0.9× its speed (pitch unchanged), then back as before. If the user changed speed in the meantime,
  theirs stays.
- **Show sound descriptions** (default on): off removes `[…]` and `(UPPERCASE)` including empty
  lines; `(lowercase)` is dialogue and stays (`Sdh`).
- **Colour speaker names** (default on): `ANNA:` at line start gets per speaker a colour in BBC order (yellow, cyan, green;
  white is the text), the same for the whole film.
- **Contrast:** default is Box (white on black, BBC guidelines 8.1). Its alpha is at least 0.75 and high
  enough that every colour reaches **≥ 4.5:1** even on pure white (WCAG 2.2, 1.4.3; checked in `ReadingAidTest`
  over ten backgrounds for white, yellow, cyan, green). “None” is gone (text without edge vanished on bright
  pictures); an old None choice becomes Outline, old sizes S/M/L/XL become 80/100/130/160 %.
- **Default size** (`SubtitleStyle.baseFraction`): on phones (smallest width < 600 dp) 6.4 % of picture height, so
  one line about 7.5 % (BBC 9.2.1: 7–8 % at 16:9; 9.2.2: on small phones full size); on tablets
  Media3’s 5.33 % (BBC 9.2.2: 0.6–0.8 of author size). Default font Medium (`sans-serif-medium`), like mpv
  (`--sub-font=sans-serif`) sans-serif. At most two lines are the file’s job (BBC 3.3, Netflix TTSG); Ordo
  does not wrap itself.
- Of the files only italic, bold, and underline remain; file colours and sizes yield to the sheet choice,
  except with Styles of the file.

Sources (verified per `WISSENSCHAFT.md` §7): Netflix *English (USA) Timed Text Style Guide* (≤ 20 c/s adults,
≤ 17 children) and *Swedish Timed Text Style Guide* (≤ 17 / ≤ 13); *BBC Subtitle Guidelines*
(bbc.co.uk/accessibility/forproducts/guides/subtitles: 0.3 s per word, white on black, speaker colours); Szarkowska,
Gerber-Morón 2018, PLOS ONE, doi:10.1371/journal.pone.0199331 (20 c/s readable for most, subtitles too slow
distract); Jensema 1998, American Annals of the Deaf, doi:10.1353/aad.2012.0073 (≈ 145 words/min comfortable, problems from
170); Burnham et al. 2008, J. Deaf Stud. Deaf Educ., doi:10.1093/deafed/enn003 (reading skill main factor,
hence tiers by preference not age); W3C *WCAG 2.2* 1.4.3. Assumption, not proven: that extending itself
improves understanding (user test open).

## FFmpeg audio

Budget devices (Unisoc W90) have no decoders for AC3, E-AC3, DTS, and TrueHD; MKV films ran silent there. Ordo
ships Media3’s FFmpeg extension (`decoder_ffmpeg`, not on Maven) for that, audio only and only with these
decoders.

- **Decoder choice:** `DefaultRenderersFactory` with `EXTENSION_RENDERER_MODE_ON` in the
  video player, in track probing for Video info (`VideoInfo.probeTracks`, so “supported” is correct) and in the music player
  (`AudioRenderersFactory`, the sound chain also affects FFmpeg audio). Platform decoder first, FFmpeg only
  when the device cannot (Media3 README, “Using the module with ExoPlayer”). `FfmpegRendererTest` checks
  the constructor Media3 looks for via reflection.
- **Build:** `../../utils/ffmpeg-audio/build.sh` follows `libraries/decoder_ffmpeg/README.md` from Media3 1.11.1: Media3 tag
  `1.11.1`, FFmpeg tag `n6.0.1` (release/6.0 branch, as the README recommends), Media3’s `build_ffmpeg.sh` with
  `ANDROID_ABI=24` (minSdk) and decoders `ac3 eac3 dca truehd mlp`, NDK 30.0.16248370, then `ffmpeg_jni.cc`
  via Media3’s `CMakeLists.txt` and stripped. ABIs: arm64-v8a, armeabi-v7a, x86_64 (like other native parts;
  not x86). The configure line is from `build_ffmpeg.sh`: `--target-os=android --enable-static
  --disable-shared --disable-doc --disable-programs --disable-everything --disable-avdevice --disable-avformat
  --disable-swscale --disable-postproc --disable-avfilter --disable-symver --enable-swresample --extra-ldexeflags=-pie
  --disable-v4l2-m2m --disable-vulkan --enable-decoder=…` per decoder.
- **Not in git:** The `.so` (about 1 MB per ABI, over 3 MB total) Gradle builds itself: `:ffmpeg:buildFfmpegAudio`
  runs before `preBuild`, once per checkout (about a minute, needs network, git, make, cmake, and the NDK) and puts them
  in `ffmpeg/build/ffmpeg-audio/<abi>/`. Rebuild only if the script changes or `clean` ran. In git sit
  Media3’s Java sources and `proguard-rules.txt` (from `libraries/decoder_ffmpeg` of the tag, unchanged except
  `ExperimentalFfmpegVideoRenderer` and one rule, see “Software video”); on a
  Media3 upgrade copy by hand, the script does not touch them.
- **Supply chain:** The script runs foreign scripts (`build_ffmpeg.sh`, FFmpeg’s `configure`). So both
  sources are pinned to commits (`MEDIA3_SHA` 8c6678b6… for tag 1.11.1, `FFMPEG_SHA` c41ff724… for n6.0.1); after
  cloning it aborts if `git rev-parse HEAD` differs (a swapped tag is caught). In CI the
  build runs in its own step “Build FFmpeg decoders” (install NDK, `:ffmpeg:buildFfmpegAudio`, check `.so`),
  in `play-internal.yml` before the step that writes the signing key; later Gradle calls
  skip it with `-x :ffmpeg:buildFfmpegAudio`.
- **16 KB:** `build.sh` links with `-z max-page-size=16384` and aborts if a `.so` is aligned smaller.
  It always uses fixed NDK 30, not `$ANDROID_NDK_HOME` (GitHub runners point there at an older NDK;
  that once yielded 0x1000 in CI). `../../utils/check-16k.sh` green on beta APK and AAB (LOAD align 0x4000).
- **Size** (beta, 19.11.2026, `bundletool get-size total --dimensions=ABI`, download MIN): arm64-v8a
  10 078 893 → 10 633 839 B (+554 946), armeabi-v7a 7 563 956 → 8 111 850 B (+547 894), x86_64 10 295 238 →
  10 857 989 B (+562 751), x86 +12 420 (Java only). Universal APK 19 081 336 → 20 726 236 B (+1 644 900), AAB
  29 617 397 → 31 277 543 B (+1 660 146). `libffmpegJNI.so` unpacked: arm64 1 160 616, armv7 1 060 880, x86_64
  1 209 128 B.
- **Licence:** FFmpeg without `--enable-gpl`, `--enable-nonfree`, and `--enable-version3`, thus LGPL-2.1-or-later;
  statically linked, allowed with Ordo’s open GPL-3.0 source (LGPL-2.1 § 3/§ 6). About › Licences states
  “This software uses libraries from the FFmpeg project under the LGPLv2.1” with link to the source tarball
  `ffmpeg-6.0.1.tar.xz` (checklist https://ffmpeg.org/legal.html). Media3’s wrapper is Apache-2.0 (already listed).
  Patents unchecked (FFmpeg itself: “We do not know”).
- **Updates:** On a Media3 upgrade update `MEDIA3_TAG` in the script; `FfmpegRendererTest` fails if the
  constructor no longer matches.

## Dialogue isolation plus (`DialogIsolation`, `DialogModel`)

A speech model (DeepFilterNet3, MIT or Apache-2.0) estimates speech `S` in the centre `M = (L+R)/2`; the rest of
the centre is lowered by 9 dB, the sides stay: `M' = S + g·(M − S)`. It runs as its own `AudioProcessor` behind the
downmix (5.1/7.1 after Ordo’s stereo mix) and before the sound chain, only for 16-bit stereo at 48 kHz.
- **Lip sync:** The model responds 1440 samples (30 ms) later; centre and sides wait equally long and the
  first 1440 output frames after each flush are dropped. Output frame i = input frame i, no A/V offset.
  At end of film the held-back remainder is output (`getOutput`/`isEnded`). On/off crossfades over 0.2 s.
- **Model only after enable and confirm:** Off from factory. On first enable a dialog asks; only Load
  fetches it (8 MB) from GitHub, pinned to commit `7b14b895`, and keeps it only with matching SHA-256 (`filesDir/models`,
  rechecked before every load). Cancel leaves the option off, without connection.
- **Together with Clear dialogue:** two separate switches. Both on: isolate first, then the dialogue
  booster measures and controls as before on its LU distance.
- **Too slow = gone:** After loading Ordo measures 300 hops (3 s) on the device. RTF > 0.7 → option disappears.
  If one hop fails, Ordo measures once more; if that fails too, the option stays off for this film and nothing is
  saved (next film Ordo measures again).
  Library `libordo_df.so` exists only for arm64-v8a and x86_64 (`../../utils/deepfilter/build.sh`, built like FFmpeg from
  pinned sources), elsewhere the option does not appear.
- Measurement and listening test: `~/ordo-team/DF3-MESSUNG.md` (Tab S9 RTF 0.057, S21 0.10, A8 0.34–0.55).

## Software video

Budget chips cannot do some formats or report them and then fail (W90, Unisoc, Android 16: HEVC 10-bit,
19.11.2026); Xvid/DivX (MPEG-4 ASP), MPEG-2, and VC-1 are not guaranteed per Android’s list. Ordo
decodes these formats itself with FFmpeg, but only when no device decoder takes them.

- **Decoder choice:** Media3’s `ExperimentalFfmpegVideoRenderer` in 1.11.1 is only a placeholder (always says
  “not supported”, PR 1591 open since 2024). Ordo replaces the class in module `:ffmpeg` with a real one; the
  name and constructor stay, so `DefaultRenderersFactory` loads it with `EXTENSION_RENDERER_MODE_ON` by
  itself: behind the device’s video renderer, in the player, in `VideoInfo.probeTracks`, and in the music player. Media3 picks
  the renderer with the best rating; FFmpeg wins only when the device reports “unsupported” or “exceeds
  capabilities”.
- **Device reports format and fails:** `VideoDecoderFallback` (a `MediaCodecSelector`) hides after a
  device decoder failure (`DecoderInitializationException`, `MediaCodecDecoderException`, `CodecException` on the
  video renderer) its MIME type for this player and calls `prepare()` again at the same position. If
  FFmpeg cannot do the type or FFmpeg fails too, the calm error message remains (no second try).
  Tested in `VideoDecoderFallbackTest`.
- **Renderer origin:** The video part comes from nextlib (anilbeesetti/nextlib, GPL-3.0, tag
  `v1.11.1-0.18.0`, commit `d774e7e6…`): `ffvideo.cc` (JNI names switched to `androidx.media3.decoder.ffmpeg`, helper
  functions from Media3’s `ffmpeg_jni.cc`), `FfmpegVideoDecoder` (own MIME table, extradata for each format
  with init data, Java 11 syntax), `DrainingDecoder` (package only). Decodes with all cores
  (`availableProcessors`), converts each frame with libswscale to RGBA and writes it itself to the surface
  (`ANativeWindow_lock`); 10-bit is reduced to 8 bit, HDR is not passed through to the screen.
- **Formats:** `h264 hevc mpeg2video mpeg4 h263 msmpeg4v2 msmpeg4v3 vc1`. Thus: HEVC 8/10 bit, H.264 (High 10,
  4:2:2), MPEG-2 (TS, PS, MKV), Xvid/DivX in AVI and MKV, DivX 3 (MP43) and MP42 in AVI, H.263, VC-1 in MKV (`WVC1`).
  Not included: AV1 (FFmpeg needs dav1d, mandatory on device from Android 14), VP8/VP9 (in device since Android 4.4).
- **ASF/WMV: not supported.** Media3 has no ASF extractor (not in `DefaultExtractorsFactory`), one would not be a small
  custom build. `.wmv`/`.asf` show the format message with Open with another app. WMV3 does not appear in any
  other container, so the decoder is missing too.
- **Signal path and picture enhancement:** The decoder is named `ffmpegLavc…-hevc`; Signal path shows “Software decoding (FFmpeg), as the chip can’t play this format”. Picture enhancement (OpenGL chain) stays off
  (`PicturePolicy.Off.SOFTWARE`): FFmpeg writes to the surface itself, and the CPU needs its power. If the
  chain already runs, the player rebuilds the screen (like HDR/DRM); the video is remembered for this process
  so it does not start with chain again. If the device drops more than 2 frames per second, once per process
  calmly “This video is decoded in software and may stutter on this device.”
- **Build:** same run as FFmpeg audio (`../../utils/ffmpeg-audio/build.sh`, same pinned commits). Only change to Media3’s `build_ffmpeg.sh`: the line `--disable-swscale` is removed (the script checks first that it is
  there). Media3’s `ffmpeg_jni.cc` and `ffvideo.cc` are built by `ffmpeg/src/main/jni/CMakeLists.txt` into
  `libffmpegJNI.so`. `proguard-rules.txt` got one line: `VideoDecoderOutputBuffer` stays unobfuscated because
  `ffvideo.cc` accesses fields and methods by name.
- **Trade-off: nextlib as finished AAR** (`nextlib-media3ext:1.11.1-0.18.0`, Maven Central, measured 20.11.2026):
  packed `.so` arm64 4 722 836 B, armv7 4 505 327 B, x86_64 5 621 365 B per ABI, thus above the +3 MB frame; the
  decoder list is fixed (no `mpeg4`, no `vc1`, plus libass, dav1d, all audio decoders) and could only be shortened with a
  custom build of nextlib’s `setup.sh`. The custom build needs only the video renderer (about 1 300 lines).
- **Size** (beta, 20.11.2026, `bundletool get-size total --dimensions=ABI`, download MIN, vs
  `integrate/0.16.0`): arm64-v8a 10 809 230 → 12 210 765 B (+1 401 535), armeabi-v7a 8 286 365 → 9 551 988 B
  (+1 265 623), x86_64 11 031 793 → 12 454 112 B (+1 422 319), x86 +12 907 (Java only). AAB 31 695 581 →
  35 777 332 B. `libffmpegJNI.so` unpacked (audio and video): arm64 4 469 800, armv7 4 007 688, x86_64 5 244 904 B.
  16 KB: `../../utils/check-16k.sh` green on beta APK and AAB (LOAD align 0x4000).
- **Licence:** FFmpeg stays LGPL-2.1-or-later (still no `--enable-gpl`, `--enable-nonfree`, `--enable-version3`;
  libswscale is LGPL). nextlib code is GPL-3.0 like Ordo; About › Licences lists it.

## Open (to measure)

Stutter when rotating on the Tab; AC3/E-AC3/DTS in MKV on Tab S9 Ultra and S21; buffer and seek of large films over
SMB/SFTP; comparison with Samsung Video and Google Photos; whether `sensorLandscape` on the Tab under Android 16 works;
AC3/DTS via FFmpeg on W90 (audio, CPU load); how `dumpsys media_session` names session `video.<UUID>`;
software video on W90: whether FFmpeg takes over for HEVC 10-bit (Signal path), CPU load and dropped frames for
720p/1080p HEVC 10-bit, MPEG-2 576i, Xvid; battery per hour; whether switch device → FFmpeg on the same surface is clean
and back on the next video.

## Pro seeking (`viewer/video/seek`)

All in `VideoSeekPro` (controls), `SeekThumbnails`, `SeekBarMarks`, `SeekKeys`, and `SeekLogic` (without Android,
tested in `SeekLogicTest`). The player screen only passes through touches, keys, and horizontal swipe preview;
`VideoSeekPro` attaches the new entries to the ⋮ menu and the view itself.

- **Seek preview** Swipe across the picture and the dot follows playback while a ring marks the target. Hold the bar
  for 150 ms and drag to move the dot with your finger. The ring marks where you started. The bar highlights the
  interval. The times below show the target and how much will remain. Above the target are the time, a frame in the
  film’s aspect ratio and the chapter name if available. A film icon holds the frame’s place while the first preview loads.
  `MediaMetadataRetriever` fetches the nearest keyframe in the
  background (`OPTION_CLOSEST_SYNC`, up to one keyframe interval away), longer side 160 dp (tablet 220 dp),
  LRU in memory (12 MB). Grid: length / 200, at least 1 s, at most 10 s. Only local files and
  `content://`; SMB/SFTP/WebDAV/FTP show no image (a second reader over the network would compete with playback),
  but the time and any chapter name remain visible.
- **Chapters:** Media3 1.11 reads chapters from MP4 (Nero/QuickTime) and Matroska as `Chapter` in track
  metadata. From two chapters: ticks in the bar, ⋮ › Chapters as a sheet (current with play icon in accent colour, Playing now for TalkBack,
  tap seeks), name in the preview.
- **Frame by frame:** ⋮ › Frame by frame pauses and shows under the title bar ‹ Frame n › ✕; keys `,` and `.` work
  without the bar too. Target = start of next/previous frame from the video track frame rate (otherwise 30 fps),
  rounded down to ms; ExoPlayer seeks exactly by default (`SeekParameters.DEFAULT` = `EXACT`), decodes from the
  keyframe before and shows the first frame from the target. Exact at fixed frame rate; at variable rate one step may
  skip or repeat a frame. Backward costs one keyframe spacing decode time. Play ends the mode.
- **A-B loop:** ⋮ › Set loop start (A) → Set loop end (B) → End A-B loop. B before A swaps, under 0.5 s apart it still waits for B. One `PlayerMessage` at B (`deleteAfterDelivery = false`)
  seeks frame-accurate to A, every time. Marks and band in the bar in accent colour. Video change clears the loop.
- **Save frame** comes first under **More › File**. When paused or stepping through frames, a camera button
  with the same label appears below the title if space permits. The brief preview offers **View** in Ordo Images
  and **Share** through Android. It stays longer with TalkBack.
  Ordo copies the current video picture directly from the `SurfaceView` using `PixelCopy`, without subtitle or
  control overlays. This includes network video playing on this device. Export is unavailable during casting,
  for protected content and for vault videos. JPEG output accounts for rotation and pixel aspect ratio.
  With effects, detail depends on the output surface. HDR to SDR colour depends on the player and device.
  Even for SD card sources, Ordo saves to `Pictures/Ordo` on primary storage. Names include the film title and
  time down to milliseconds. Existing images are kept. Android 10 and later use MediaStore. Android 7–9 require
  write access and a media scan. Android 10 in legacy storage mode can also require write access.
- **Zoom:** Two-finger zoom (1–5×) and pan; one-finger gestures get a cancel then, so nothing seeks
  along. Short two-finger tap or the “1.8×” pill top right resets; video change too. Zoom is via
  `PlayerView` size (not view scale, which `SurfaceView` does not reliably follow),
  inside that picture format (Fit/Fill/Stretch) still applies. No zoom when locked.
- **Keys** (tablet keyboard, Chromebook, TV remote): Space/K play, ←/→ and J/L ± jump width,
  ↑/↓ volume, F show/hide controls, M mute, `,`/`.` frame by frame. If a key has focus (remote
  navigation), arrows and space still navigate; with Ctrl/Alt/Meta nothing. No keys when locked.

Device test: `../../e2e/video-seek.sh` (`--write`); preview frame and zoom need manual checking (no accessibility
node, `adb input` cannot do two fingers).
