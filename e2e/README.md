# Device tests

Ordo is tested on real devices before every release. Every walk-through that once found a bug lives here as a
script, so the same bug cannot come back unnoticed.

The [S21 and tablet subtitle check](subtitle-rtl-review.md) covers punctuation in right-to-left and mixed dialogue.

The [S21 PDF search check](pdf-rtl-review.md) covers the hit count and visible highlight in Arabic, Hebrew and Persian.

The [A15 command field check](ai-command-wrap-review.md) covers visible line breaks next to the send arrow
when entering a command and restoring its preview in both designs. It requires a visual check.

The pending manual A15 regression for file-list and image-viewer trash Undo is in
[`trash-undo-review.md`](trash-undo-review.md). It is not part of the automatic runner.

```bash
e2e/run.sh <adb serial>            # read-only tests
e2e/run.sh --write <adb serial>    # plus tests that create and delete their own files
e2e/preflight.sh <adb serial>      # a few seconds: can a run start at all?
e2e/farm.sh --write                # every suite but the four release ones, portrait and landscape
FARM_NIGHT=1 e2e/farm.sh --write    # those four as well, plus the 20-minute monkey
ORDO_TEST_SERIALS=<serial> e2e/maestro/run.sh <serial> e2e/maestro/32-image-editor.yaml
ORDO_TEST_SERIALS=<serial> e2e/maestro/run.sh <serial> e2e/maestro/33-gallery-edited-thumbnail.yaml
```

Without a device, one script runs on GitHub's emulators with the debug APK of a branch. Log, screens and logcat are kept as
artifacts for ten days:

```bash
gh workflow run device.yml --ref <branch> -f script=sd-card-old-android -f api='24 28' -f runs=3
```

Maestro flow `32-image-editor.yaml` opens the PNG fixture, raises exposure three steps, selects the built-in Warm
look, verifies the import action, saves and checks the
“Edited” marker, then resets and saves again. The Maestro harness recreates only its own fixture folder.
Flow `33-gallery-edited-thumbnail.yaml` makes the same edit from the gallery, checks the edited badge after
returning to the gallery, then resets and verifies that the badge is gone.

The manual regression [gallery-selection-review.md](gallery-selection-review.md) covers the S21 gallery selection
bar finding: sharing one/many images, trash/Undo, URI-only deletion, mixed selections and accessible action order.
It is pending Claude's device verification.

Media controls (every button of the picture editor, the viewer, the PDF viewer, Ordo Bilder, the music player and the
video player's bottom bar) are walked by `image-editor.sh`, `image-viewer-actions.sh`, `pdf-viewer.sh`, `gallery-app.sh`,
`audio-controls.sh` and `video-controls.sh`; each verifies the effect (the recipe next to the picture, the exported copy's
signature and brightness, the media session's speed and position, the saved settings). Flow
`35-image-editor-geometry-discard.yaml` presses the crop, colour and leave-dialog controls through Maestro.

`e2e/selftest.sh` (no device) tests the farm's own checks against planted defects: the a11y scanner (`a11y-scan.py`)
and `logcheck.py`. Every run's `finish()` reads logcat with `logcheck.py` and fails on a StrictMode violation in Ordo
code or a LeakCanary application leak (debug builds only report them there). It first sends the app to the background (LeakCanary
starts its delayed heap analysis then), waits up to `LEAK_GRACE` seconds (default 10) for it to begin and up to
`LEAK_WAIT` seconds (default 60) for it to finish; a logcat that cannot be read, or an analysis that never
finishes, is a FAIL. A disk read or write below 100 ms is only a note; on an emulator also a longer one during the start
of the app, whose time says nothing there (`START` in `logcheck.py`). CI runs `e2e/selftest.sh` in the `build` job.

## The farm

`run.sh` walks through the suites on one device, one after the other. `farm.sh` shares that list out over every
test device that is connected, each suite once in portrait and once in landscape. It always takes both lines of
`run.sh` (the suites that write their own files too); `--write` is accepted and does not change the list. The four
release suites are the exception: they are queued only with `FARM_NIGHT=1`.

```bash
PKG=com.beko2210.ordo.dev E2E_GRANT=1 e2e/farm.sh --write            # all devices of farm-devices.conf
PKG=com.beko2210.ordo.dev E2E_GRANT=1 e2e/farm.sh --write tab a8     # only these
e2e/farm.sh --write --only "klang video-seek" --orient landscape tab # a few suites, one orientation
FARM_NIGHT=1 e2e/farm.sh --write                                     # plus shade, live FTP, vault, full disk, monkey
```

- **Devices** are named in `farm-devices.conf` with what they can do (`shots`, `hdr`, `slow`, …). Each one is taken
  through a lock command (`FARM_LOCK`, on pop-os `~/ordo-geraet.sh <name> <cmd>`: it waits for the device, exports
  `ORDO_SERIAL` and runs the command), so two jobs never drive one device. Without a lock command a device's name is
  its adb serial. The lock is taken per suite and given back after it, with the rotation as it was: between two
  suites other jobs get the device. `touch <FARM_OUT>/hold/<device>` lends a device out for longer (its running
  suite finishes, no new one starts until the file is gone). A device that is offline, locked or fails `preflight.sh`
  is left out; the others take its share.
- **Jobs** are suite × orientation. A free device takes the next job it is able to run, longest first (times of the
  last run), and keeps its orientation as long as there is work in it. The time limit of a suite (900 s, doubled on a
  `slow` device) runs inside the device lock, so waiting for a device never eats it.
- **A failed suite is run once more on another device** (on the same one only if no other device can run it). Passed
  there, it is listed as `FLAKY` with the device it failed on; failed twice, it is a `FAIL`.
- UI targets below the fold are reached through the `scrollable="true"` container that owns the list, settings page
  or sheet; tests do not send blind full-screen swipes. A tap that must open another activity, dialog or sheet is
  checked immediately, and the suite stops at that first navigation failure instead of reporting follow-up failures
  from the wrong screen.
- **A suite that stops with exit code 2** (another app in front, media volume not 0) takes its device out of the run:
  somebody is using it. The job goes back and another device takes it.
- **Night** (`FARM_NIGHT=1`) is the only way the farm queues the release suites and sets their switches:
  `video-notification` (`E2E_SHADE`), `ftp-server-defaults` (`E2E_FTP_LIVE`), `vault-secure-flag`
  (`E2E_VAULT_HAND`), `text-editor-atomic-save` (`E2E_FILL_DISK`). The same switch adds `filejob-safety.sh` (see its table row; it also runs alone with `E2E_FILEJOB=1`) and `monkey.sh` (twenty minutes
  of `adb monkey` against `PKG`, with `-p`, `--pct-syskeys 0`, `--pct-appswitch 0`, `--pct-nav 0`, progress logged line by line; Wi-Fi, airplane mode and ADB-over-Wi-Fi must be the same before and after, with seed `MONKEY_SEED`, default 53, aborted on a crash or ANR in `logcat -b crash`
  and `logcat -b anr`, then up to five process deaths within ten minutes: Home, `am kill` in the background, reopen, home still shows its
  categories). Without the switch the farm unsets those four variables, so one left in the environment cannot turn a
  release check on. `monkey.sh` skips on its own unless the switch is set. It runs in the first orientation only.
- `summary.txt` in the run's folder (`FARM_OUT`, default `~/.cache/ordo-e2e/farm/<start time>/`) is rewritten every
  3 s; at the end the table suite × orientation × result × device × seconds × checks is printed. Exit code 0: all
  passed; 1: a suite failed twice or ran out of time; 3: a suite could not run on any device.
- Crash checks count only crash-buffer entries whose `Process:` is Ordo's package. When `E2E_FAILDUMP` is set, the
  matching stack is kept beside the suite's other failure artifacts; a crash from another process is not attributed
  to Ordo.
- What the farm changes on a device it puts back after every suite, also on Ctrl-C: rotation, a size or density override a suite left,
  and at night (22–7) do-not-disturb, which it switches on for the run. It never sets `E2E_ALLOW_VOLUME`.

Measured on 21.11.2026, Galaxy Tab S9 Ultra, Ordo Dev 0.18.0 (versionCode 37), `--write`, portrait, one device: the
38 suites that also ran in the morning's `run.sh` pass took 7608 s there and 5427 s through the farm, although two
of them (`ai-show-guard`, `video-player`) broke off early in the morning and now run to their end; all 45 suites of
the list took 6329 s (105 min), 44 passed at once and `video-detailplus` after a fix to its test. `stress-delete`
went from 822 s to 145 s, `music-formats` from 1111 s to 574 s, `backup-restore` from 369 s to 233 s. A second
device was not reachable that night, so two devices at once and a whole landscape pass through the farm are not
measured yet; what a screen read costs (2.3 s for one `uiautomator dump`) is the floor of a single device.

**Not in the runner:** every suite is in the default list of `run.sh`, in its `--write` list, or in the `not_in_runner` list at
the top of `run.sh`; `selftest.sh` fails for a suite in none of them. Not in the runner: `ai-guarded.sh` and `ai-real.sh`
(need the pinned 4B model pushed from the host with `MODEL=` on an emulator with a debug build, minutes of CPU per
answer), `ai-memory.sh` (measures a phone by hand, with `MODEL_2B=`, `ADAPTER_2B=` and `MODEL_4B=`; fills its memory), `monkey.sh` and `filejob-safety.sh` (only through `FARM_NIGHT=1 e2e/farm.sh` or `E2E_FILEJOB=1`; see Night above).
`video-formats.sh` is lead-operated in `ONLY=` parts because the complete generated codec/quality matrix takes about
an hour on a device.

**Switches that are off unless set:**

- `E2E_EJECT_CARD=1`: `folder-color.sh` may eject a mounted public SD card (and mount it again) to check that a colour survives a
  volume that is absent from `/storage`. Without it that part prints `SKIP absent volume`.
- `E2E_FILEJOB=1`: runs `filejob-safety.sh` outside the night farm (it force-stops the app in the middle of file jobs);
  without it and without `FARM_NIGHT=1` the suite prints `SKIP filejob-safety`.
- `E2E_ALLOW_VOLUME=1`: a suite may change the media volume. Without it `swipe_up`/`swipe_down` in `lib.sh` mute again after
  a swipe that raised the volume and fail the run. `video-network.sh` casts to `CAST_TV=<name>` only with it, because the TV plays the clip's sound
  out loud; with `CAST_TV` alone it prints `SKIP casting` and checks the button and the sheet. The farm never sets it.

**Adding a suite:** put its name into one of the lists in `run.sh` (or into `not_in_runner` with a one-line reason), make the file executable, and if it needs something
special add one comment line to it:

```bash
# farm: needs=shots,hdr timeout=1200 orient=once
```

`needs` are capabilities from `farm-devices.conf`: `shots` for a suite that compares screenshots or recordings by
colour (the Tab A8 has a blue-light tint and is too slow for recordings), `hdr` for HDR and "Detail plus",
`tablet` or `phone` for a suite that only makes sense on one of them. `timeout` is in seconds. `orient=once` is for
a suite that does not depend on the orientation the farm sets (it runs in the first orientation only), including one
that already walks both orientations itself. **Adding a device:** one line in `farm-devices.conf`, and the lock
command must know the name.

`preflight.sh` is what the farm runs first on every device, and worth running by hand before a long run: test
resources (`app/src/test/resources`, a copy of only `e2e/` fails here), every suite of `run.sh` present and
executable, adb, python3 with Pillow, ffmpeg with every encoder the suites ask for, and on the device the package
with the expected versionCode (`app/build.gradle`, or `E2E_VERSION_CODE`), notification permission and all-files
access (granted with `E2E_GRANT=1` on a test device), media volume 0, unlocked and awake, 2 GB free, no size or
density override, Ordo comes to the front. `preflight.sh --install <apk> <serial>` installs first, and only an APK
that `aapt dump badging` names `com.beko2210.ordo.dev`.

Reusable outside Ordo (notes for `android-baukasten`): `preflight.sh` (only the package name, the activity it starts
and the resource paths are Ordo's), `farm.sh` with `farm-devices.conf` (it knows nothing about Ordo beyond the suite
list in `run.sh`; the device lock is any command with the contract `<lock> <device> <cmd...>` that exports
`ORDO_SERIAL`, as `geraete/device-lock.sh` there does), and from `lib.sh`/`ui.py` the waits below.

`ai-show.sh` and `video-dialog-isolate.sh` use `is_debuggable` from `lib.sh` to read the package flag.
The isolation suite exits with `SKIP: needs a debug build` on beta/release before creating test files or using
`run-as`. `video-sound.sh` checks full English/German surround notes, including the Ordo mix while effects hold
back system spatial audio and virtual surround on headphones; with Clear dialogue on it rejects the system pass-through note. Switches are set to
the requested state even after a previous run left them on. `first-run.sh` waits for the asynchronous onboarding
choice before checking the welcome activity.

## Waiting

A fixed `sleep` is the slowest way to wait and still too short on a slow device. Use the waits that return as soon
as the thing has happened:

| Instead of | Write | Returns when |
|---|---|---|
| `ui tap X; sleep 2; check "…" ui has Y` | `ui tap X; check "…" ui see Y` | Y is on screen (up to 5 s, `E2E_SEE`) |
| `…; sleep 2; check "…" on Screen` | `check "…" wait_on Screen 4` | that screen is in front |
| `ui tap X; sleep 1; ui tap Y` | `ui tap X; ui tap Y` | `tap` looks for its target for up to 3 s |
| `back; sleep 1` | `back` | the focused window has changed (up to 1.5 s) |
| `…MEDIA_PAUSE; sleep 1.5` | `media_key PAUSE 1.5` | the media session no longer says PLAYING |
| `wait_on …VideoPlayerActivity 8; sleep 3` | `…; media_wait PLAY 3` | playback has started |

Every screen read (`uiautomator dump`) already waits until the UI has been quiet for a second, so a sleep in front
of `ui has`, `ui tap` or `ui wait` only adds time. Never negate `ui see` (it would wait its whole time); for
something that has to go away there is `ui waitgone`. A sleep stays where time itself is the test or nothing can be
polled, and then it carries a comment saying why (`# deliberate: …`): a gesture whose effect is read right after, an
animation before a screenshot, playing for N seconds, a debounce. `ui tap` and `ui longtap` refuse to touch anything
while another app is in front (the test stops like with `guard`); a system screen the test opened itself (file
picker) is tapped with `E2E_TAP_ANY=1 ui tap …`.

`E2E_FAST=1 e2e/run.sh <adb serial>` remembers every tap position per device, screen size and screen in
`~/.cache/ordo-e2e/` and taps it straight away next time; checks still read the real screen. Delete the cache file
after a layout change. Targets inside a scrolling view are never remembered (their spot moves with the
scroll position). A control that moves on a fixed screen (e.g. below a message of varying length) is tapped with
`E2E_FAST=0 ui tap ...`, so it is always looked up. On a Pixel 11 Pro the read-only run went from 618 s to 491 s, all 110 checks passing;
`ui visible ID` (0.2 s instead of a 2.4 s screen read) then cut `drawer.sh` from 282 s to 220 s. Galaxy S21 Ultra,
0.6.0: all seven read-only tests, 136 checks, pass in 558 s.

| Test | What it proves | Since |
|---|---|---|
| `first-run.sh` | a fresh start shows the welcome pages, Skip closes them, home then shows categories and the storage card, the next start goes straight home. Then page by page: the new look chosen on the second page is stored, the stage goes on by itself, the last page opens the home screen, and "Watch the tour" in Settings › Appearance opens it again without its page about access. Clears Ordo's data twice, so only on an emulator; a real device prints SKIP | after 0.9.0; page by page since the new first start, not yet run on a device |
| `folder-color.sh` | global default and local folder override, accessible checked swatches and row colour labels, rename and process-restart persistence, a listing of `/storage` held across the 30-second prune (with `E2E_EJECT_CARD=1` and a mounted public card, the card is ejected for that window and mounted again; otherwise that part prints `SKIP absent volume`), reset and cleanup; writes only its own test folders | after 1.0.2 |
| `hide-items.sh` (`--write`) | hide a folder from the list with undo, show it under “Show hidden files”, unhide; writes only `/storage/emulated/0/ordo-e2e-hide` | #616 |
| `storage-remove.sh` (`--write`) | add a made-up FTP server without connecting, remove it with a long press in the side menu, Undo, then remove it for good from the ⋮ of its row in Settings > Storage | #620 |
| `folder-color.sh` | global default and local folder override, accessible checked swatches and row colour labels, rename and process-restart persistence, a listing of `/storage` held across the 30-second prune (a mounted public card is ejected for that window and mounted again), reset and cleanup; writes only its own test folders | after 1.0.2 |
| `provider-confinement.sh` (`--write`) | "Save as" refuses sources in Ordo's data folder (also via `..`) and still offers the picker for a shared-storage file; Save as also refuses `/proc/self/maps`, Ordo's own provider URIs (for a private file, a saved server, a file on shared storage or in the open cache), and Ordo's vault provider; a file picker, a folder view or an intent without action with a start folder in Ordo's data folder or `/proc/self` opens the default folder, one on shared storage is honoured; "open file" takes its type from the file (a picture named as an Android package opens as a picture, no install question); a folder view with a forged stamp does not open inside Ordo's data folder and the shortcut trampoline (not exported) refuses a start from the shell. The file provider itself is not exported and so not reachable from the shell: its checks are unit tests | after 1.0.3 |
| `share-open-with.sh` (`--write`) | what a user does with a file and another app after the file-provider confinement: a file shared from the list (select, More, Share) to Ordo's own "Save as" arrives with the same MD5; the same for an entry inside a ZIP (shared through a copy); "Open with" on a `.txt` and Ordo Text opens, an edit is saved and the file on disk changed; `OpenFileActivity` opens a picture and a text file on shared storage in the right viewer and opens no viewer for a file in Ordo's data folder (also via `..` and `/data/user/0`; debuggable build only). WebDAV prints SKIP (no server in the harness). The system share and "Open with" sheets are tapped by label. Only its own files are removed | after 1.0.3 |
| `smoke.sh` | start, home screen, every settings section and its way back | 0.4.2 |
| `settings-visual.sh` | all nine settings rows; visual night-mode, motion and home-header choices round-trip and restore; the inline accent swatches change and restore | 0.12.0 |
| `settings-search.sh` | the search in the settings: a word without a hit shows the empty text, a setting of another page is found from the overview and a tap opens that page with it, Back returns to the hits, then closes the search, then leaves; an icon colour row (built in code) is found by its heading and opens "Built-in apps". Written for 1.0.1 without a device at hand, first run still to come | 1.0.1 |
| `category-search.sh` | searching inside a category does not crash | fixed in 0.3.3 |
| `back-navigation.sh` | back from a storage or the analysis returns to home in one step; in the file list the toolbar stays while the list scrolls (menu, search, sort and more, each icon measured at 3:1 or more against the bar) and the end of the list scrolls clear of the + button; exactly one back leads home from every tile (images, videos, audio, documents, downloads, APKs, archives, apps, trash; #621, seen only with a default folder below the storage). The tiles were written without a device at hand, first run still to come | fixed in 0.3.2, toolbar 0.18.0, tiles after 1.4.1 |
| `bars-replay.sh` | every storage bar, measured on its own in a screen recording, is still empty when home comes back and then grows in | fixed in 0.4.2 / 0.4.3 |
| `home-header.sh` | home search and assistant, the More sheet with recent view choices, Quick access round trip, settings and legal notice | 0.5.0 |
| `header-position.sh` | the search bar set to the bottom moves without a restart, floats above the navigation bar, the page's end scrolls clear of it, search, wand, more and side menu still work; the setting is put back as it was | after 0.7.1 |
| `home-pull.sh` | pulling down on the home screen only refreshes when meant: 90 dp or scrolling back up into the top does nothing, 170 dp from the top refreshes once | 0.9.0 |
| `home-auto-refresh.sh` (`--write`) | 50 new files reload the home screen once or twice, the storage bar moves in place instead of emptying and growing in again (screen recording), nothing reloads while it is hidden; after coming back the test waits for the first reload, then verifies that the 3 s debounce window produces no duplicate | 0.9.0, bar after 0.9.0 |
| `recent-delete.sh` (`--write`, debug build) | one own text file under `/sdcard/ordo-e2e-recentdel` shows in Recent files; confirming "Move to trash" drops that card within 400 ms (debug log timed on the device) and the name is gone; restoring it from the trash brings the card back; a delete that fails (the file is removed before the job runs, then put back) is rotated and cancelled, and the card is back. Rotation is restored. SKIP without a debug build | issue #230 |
| `drawer.sh` | Ordo Musik and Ordo Video are the first entries of the side menu and open their libraries; every entry of the side menu opens its screen and back returns home with the menu closed; a menu dragged all the way open closes on back instead of leaving the app | 0.5.0, drag fixed in 0.5.0 |
| `selection-more.sh` | with files selected, "More" in the bottom bar opens its menu right above the bar on the button's side, not at the top of the screen | 0.9.0 |
| `tablet-landscape.sh` | as a landscape tablet, selecting a file no longer crashes, it shows the bar beside the side pane, "More" opens above it. Only an emulator is resized (2560x1600 at 320 dpi; its previous overrides come back exactly, also on Ctrl-C); a real device is never resized or rotated: it runs only when it already is a tablet in landscape, otherwise SKIP | fixed 0.9.0 |
| `analysis.sh` | the scan ends in the overview; ring, folder map and rows open their pages; back goes one step at a time; rotation keeps the page | 0.6.0 |
| `audio-player.sh` (`--write`) | audio opens with its complete transport row visible; the Sound sheet exposes deliberate EQ, playback and sleep controls, the equalizer switches on, a preset tile (Bass) is selected and named in the status, "Fine-tune" opens its band rows, and Flat plus off restore the defaults; closing the screen keeps the service playing, media Next changes the track, the player reconnects, and an external `file://` intent is refused | after 0.11.1 |
| `klang.sh` (`--write`) | a 16-bit stereo WAV opens in the player; in the Sound sheet every effect card of the lower part (bass, room sound for headphones, stereo width, reverb, analogue warmth, clarity) is reachable, switches on and its live picture reports the value (bass and clarity SKIP where the device lacks them), a reverb room can be chosen, the sleep timer shows its picture; the title then reaches `state=PLAYING` with all effects on and stays there; finally every effect is switched off again | after 0.13.3 |
| `volume-boost.sh` (`--write`) | Silent stereo WAV and MP4 in Music and Video. Checks the headphone prompt when present, 10-point steps, the queue switch and one-tap reset without raising system volume. Needs ffmpeg and a local PCM output. |
| `music-formats.sh` (`--write`) | format matrix made by ffmpeg on the host: MP3 from 8 kHz mono/32 kbit/s through 320 kbit/s, AAC/HE-AAC/M4B, ALAC 16/44.1 and 24/96, MP2, AC3 5.1, E-AC3 7.1, DTS and TrueHD in MKA, FLAC through 24/384 and 7.1, Opus/Vorbis, and WAV PCM 8/16/24/32-bit, float, μ-law and A-law; each playable row once with every Klang effect off and once with all on: `state=PLAYING`, 12 s, seek to 3/4 and playback continues. AIFF and raw DTS/TrueHD are expected clean errors because Media3 has no extractor. An untagged 4-minute MP3 must get a numeric loudness gain within 5 s of playback (`ONLY=loudness`). The FLAC/MP3 gapless checks remain. Preferences are restored | after 0.14.2 |
| `klang-stress.sh` (`--write`) | a 60-s stereo FLAC (48 kHz, `STRESS_RATE` for others) with every Klang effect on: CPU share of the app over 20 s (INFO), then while it plays the equalizer switch and every effect switch in reach are tapped 20 times in a row and the preset tiles switched 20 times; it still plays, pauses and plays again, the CPU share comes back, no crash. Sound settings through `run-as`, restored | after 0.14.2 |
| `klang-landscape.sh` (`--write`) | the Sound sheet in landscape: the last card ("Resume when headphones connect") is reachable by scrolling; from 840 dp on the equalizer curve stays in sight beside the cards (two panes); rotation is restored | after 0.13.3 |
| `cast.sh` (`--write`, needs `CAST_TV=<name>`, else SKIP) | the player's cast button opens the cast sheet with "This phone" and the named Chromecast/Google TV; picking it shows "Playing on <name>", the media session plays remotely, media Pause and Next control the TV (second title), "Stop casting" brings the queue back to the phone with the second title, paused; no crash | after 0.14.0 |
| `music-library.sh` (`--write`) | (also: a folder page shows each untagged song's own embedded cover, compared by colour on screen; tapping the song that is already playing keeps its position) Ordo Musik opens its library (never the player on its own) in a task of its own (`dumpsys activity recents`) with the tabs Songs, Albums, Artists and Folders; tagged 16-bit stereo MP3s and an untagged WAV in two folders are listed by title in title order with "Shuffle all" first; search filters the list; tapping a song opens the player and it plays (`dumpsys media_session`); back shows the library with the mini player naming the song, whose button pauses; a song's ⋮ offers play next, add to queue and show file; the side menu (Ordo's) opens, Recently played lists the song just played, the menu returns to the library and opens Sound over the player; Folders lists both folders and opens one with Play/Shuffle; Albums opens an album in track order; separate `Mp3Test` and `FlacTag` fixtures prove that editing each format changes the intended file; back leaves the music app instead of landing in the file manager. Every list is narrowed by search first, so other music on the device does not matter | after 0.13.3 |
| `music-audiobook-position.sh` (`--write`) | an audiobook keeps its own position (#271): a 21-minute WAV (long-form by its length) is played, sought to three quarters and paused; a 30-s WAV plays in between (and starts at 0); the long file goes on at the stored position, says "Continues at …" with "From the beginning", does the same after the app was killed, and "From the beginning" seeks to 0 and playback goes on there; a 12-s file in front of it runs into it by itself and the long file starts near 0, not at its stored position; positions from `dumpsys media_session` | after 1.0.3 |
| `video-back-window.sh` (`--write`) | Back in the video player with the switch "Keep playing in a small window on Back" (#270): switch off, Back closes the player at once; switch on, Back while playing leaves the video in picture-in-picture above the screen it came from, a double tap expands it at the same position, dragging it away ends playback; paused, Back closes as before; where picture-in-picture is missing or switched off for Ordo the switch is disabled with the reason | after 1.0.3 |
| `mini-player-home.sh` (`--write`) | a playing song shows the mini player bar on the home screen and in the file list after Back: it names the song, pauses and plays, opens the player on a tap, and its X ends the playback and hides the bar (no media notification left) | 1.0.2 |
| `play-selection.sh` (`--write`) | For #668 and #669, opening a WAV or MP4 with Ordo through the system chooser starts playback. The file list plays only the checked songs or clips. An audio-only WebM opens in Music both on a tap and through More › Play. For #629, #631, #632 and #633, the arrow at the top of the music player leads back to the list and the music plays on in the mini player; “Play” on two selected songs makes them the whole queue; “Clear queue” takes out the playing song too, “Undo” brings all back, then the empty player closes; two selected videos offer repeat off, all and this video; a picture’s shortcut on the home screen opens the other app once pictures are given to other apps, the exported target stays in Ordo. Restores the pictures setting and removes only its own icon. Debug builds also restore the saved queue and history. On store builds the music steps skip a visible existing queue | after 1.5.1 |
| `launcher-icons.sh` | Settings › Built-in apps: the "Ordo Musik" switch enables and disables the launcher alias (checked with `cmd package query-activities`), so does "Ordo Video" for its own alias, which opens the video library, as do Ordo Text and Ordo PDF. The PDF icon opens its library with the Pinned filter, the switch shows the real component state and a change made from outside, the alias opens the music library with its tabs; the aliases are put back as they were, also on Ctrl-C | after 0.11.1 |
| `icon-colors.sh` | Settings › Built-in apps › Icon colours: a swatch in Ordo's row makes exactly that colour's alias Ordo's launcher entry (`cmd package query-activities`), Ordo keeps running, the choice shows again after reopening; Ordo Musik's colour is remembered while its icon is off and used when it is switched on; a row partly off screen is scrolled into view before its swatch is tapped; both are put back as they were, also on Ctrl-C | after 0.13.3 |
| `documents-provider.sh` | Android's own file picker (ACTION_OPEN_DOCUMENT, as from a browser upload) lists "Ordo" among its places and shows the bookmarks there; only looks and leaves with Back. SKIP without all-files access or without an existing bookmark folder | after 0.13.3 |
| `pick-file.sh` (`--write`) | Ordo opened to pick a file for another app (GET_CONTENT, as from the system picker's "Open from") shows its pick title, asks for no notification permission, offers the test file and closes after the tap | after 0.13.3 |
| `backup-restore.sh` (`--write`, SD card) | an encrypted backup to the SD card restores byte for byte; a wrong password writes nothing; a changed file is never replaced and its backed up version comes back beside it; restoring twice adds no second copy; an old backup chosen as the target is refused and stays unchanged | fixed in 0.7.0 |
| `copy-unreadable.sh` (`--write`, Android 11+) | copying a selection with `Android` asks retry / skip / cancel for what can't be read and still copies the rest | fixed in 1.0.0 |
| `ai-show-guard.sh` | another app's explicit intent with the AI list's extras opens the normal file list, never Ordo's private folders; debug builds: the rules on the device (ICU regex) equal rules.py for all lab cases, and the net of Guarded/Tuned equals rules2.py/rules3.py for their fixtures | after 0.8.1 |
| `ai-sheet-handle.sh` | AI command sheet drag handle is wrap_content (not a full-width focus band): at least 48 dp and at most a third of the sheet content width; works with or without a model | 16.11.2026 |
| `ai-guarded.sh` | emulator + debug build, real 4B model (`MODEL=`): the net design Guarded (`DESIGN=guarded` through the debug activity, `DESIGN=default` with nothing picked, the app's own default as users get it; `DESIGN=tuned ADAPTER=` for Tuned): show by kind/time/size, content, exclusion, a filtered move preview, a delete with confirm, asks back, refusal, question, English, the five ai-real commands, prompt state of the new prompt; nothing changes without a confirm | 16.11.2026 |
| `ai-memory.sh` | real phone + debug build, model files from the host: load time, time per command, PSS peak and VmHWM of each model, unloading when memory gets short and in the background, the message when too little memory is free; prints one `RESULT` line per model for the limits in `CommandModel` | 30.12.2026 |
| `ai-show.sh` (`--write`, debug build) | without the model (DebugAiActivity): "show" opens the file list with what was understood, a question never deletes, a hint instead of a guess, storage and duplicate questions open the analysis, a delete keeps preview and confirm, a file replaced since the preview stays and is named | after 0.8.1 |
| `no-midword-breaks.sh` (`--write`, debug build) | no visible text breaks inside a word (owner's rule after "Absp-ielen" on the Tab): with one silent test song it walks home, settings, the four music tabs, a folder and an album page, the player and its Sound sheet, the video player (locked, and its speed sheet; needs ffmpeg), and fails on every line `MidwordWatchProvider` logs; run it on a phone and a tablet | after 0.14.1 |
| `player-seek.sh` (`--write`) | the player's wavy seek bar: a tap seeks to three quarters, a quick swipe and a vertical scroll over it never move the position, a finger held 400 ms and dragged seeks to three quarters, a double tap on the cover's right half jumps 10 s ahead (positions from `dumpsys media_session`) | after 0.14.1 |
| `video-player.sh` (`--write`) | video player phase 1 with clips made by ffmpeg on the host: a tap in the file list opens Ordo's player and it plays (`dumpsys media_session`); buttons keep 48 dp (play 88 dp on a tablet); a tap on the seek bar seeks to 3/4, a quick swipe and a vertical swipe on it never seek, 400 ms held and dragged to 3/4 does; three quick taps on the left 28 % jump 20 s back, a double tap on the right 28 % 10 s ahead; locked, taps do nothing until "hold to unlock" is held; closed after 10 s and opened again it offers "Resume at …", a tap goes there; Ordo Video's library lists the clip under "Continue watching" and opens it at its place without the pill; Ordo Video's own colour (Amber, from its library's settings) changes the play button's tint and is put back to "Same as Ordo"; its settings page offers "At the end"; the player's ⋮ › Video info names "1920 × 1080 · 30 fps" and "H.264"; at the end the player stops on the last frame with "Watch again" and "Next video" (the default), Next video opens the next clip; one swipe from the left edge leaves the player (gesture navigation); a vertical swipe on the right half raises the volume (restored); a 0-byte `.mp4` (and an Xvid AVI the device cannot play) shows the message with "Open with another app", which opens the system chooser; an external `file://` intent is refused, a `content://` one with a read grant plays; the rotate button (phone) keeps position and playback. Headphones and audio focus: SKIP, by hand | after 0.14.4 |
| `video-formats.sh` (`--write`, long; not in runner) | generated 8 s `testsrc2` + sine matrix (`ONLY=a,b` selects parts): H.264 baseline/main/high from 240p through 4K including 1080p60, High 10 and High 4:2:2; HEVC Main/Main 10/HDR10 through 4K; VP8, VP9 profiles 0/2, AV1 8/10-bit in MP4/WebM; MPEG-2 TS/M2TS/PS, MPEG-4 Part 2, H.263, MS-MPEG-4 v2/v3 and WMV2 in AVI; every Media3 video container Ordo uses; AAC/MP3/Opus/Vorbis/FLAC/AC3/E-AC3/DTS/TrueHD/MP2/PCM tracks; rotation, odd size, 0.5 s, silent and audio-only cases; external SRT/ASS/VTT and embedded SRT/ASS/mov_text. Every supported file opens `VideoPlayerActivity`, plays, advances, shows duration ±1 s, seeks to 3/4, plays on and returns. Decoder names are logged when Android logs one. ASF/WMV and Ogg/Theora must show the clean format error; VC-1 remains a separate real-file check because FFmpeg 6.1 has no encoder; subtitle frames are saved because `SubtitleView` is canvas-drawn | lead-operated before release |
| `player-stage2.sh` (`--write`) | a song with a `.lrc` beside it offers lyrics, the lyrics layer shows its lines and back closes only the layer; the queue sheet lists the songs; a vertical drag on the cover keeps the song, a sideways swipe plays the next; a crafted 20,000-line `.lrc` still offers lyrics within 20 s, opens, and flinging through it leaves no app-not-responding | after 0.14.1 |
| `stress-delete.sh` (`--write`) | 3000 files to the trash: no crash, bounded memory, the list follows | fixed in 0.3.1 / 0.3.3 |
| `copy-replace.sh` (`--write`) | replacing a file, then aborting or killing the process, leaves the old target; a half-written `.ordo-part` is not the destination | 1.0.0 |
| `ftp-server-fd.sh` (`--write`) | the built-in FTP server: 2000 LIST commands, the process fd count stays stable | 1.0.0 |
| `ftp-aborted-move.sh` (`--write`; an emulator, or `HOST=` this computer's address) | moving a file from an FTP server that stops in the middle (`ftp_abort_server.py`, answer 426): Ordo reports it, the server keeps the file, no half file is left; a second, complete file arrives byte for byte and is gone from the server. 1.2.1 fails it: the original was deleted | 1.2.2 |
| `ftp-doze.sh` (`--write`) | the built-in FTP server still answers a LIST after the device is forced into Doze (deviceidle) | 1.0.0 |
| `video-notification.sh` (`--write`) | with "Sound only", the media notification's target (`VideoSessionActivity`) opened over the playing player and again after Home: no crash, Ordo still runs, the player is back in front (or in its picture-in-picture window) and still plays. Reached by `am start` (adb root) or, with `E2E_SHADE=1`, by tapping Ordo Video's notification in the shade; else SKIP | blocker before 1.0.0 |
| `ftp-server-defaults.sh` (`--write`, debug build) | with Ordo's FTP settings taken out of its preferences (put back at the end): anonymous login off, the login has a password (no user such as `admin` with an empty password), no anonymous write access, the root folder not the whole internal storage; on an emulator or with `E2E_FTP_LIVE=1` also live through `adb forward` and ftplib: an anonymous login and an empty-password login for `admin` and the configured user are refused, and for any login that gets in, MKD and CWD into `Android/` are refused | blocker before 1.0.0 |
| `backup-self-include.sh` (`--write`) | a backup saved through the system picker into the very folder it backs up: "Backup finished", the ZIP still exists, passes a CRC test, holds the three files and no entry for itself. A second backup chosen over that ZIP is refused (GB-10): Ordo asks for a new name and the older ZIP stays byte for byte as it was, still valid and without itself. The ticks are put back; a picker left open is closed (a failed check, never an abort) | blocker before 1.0.0; own ZIP left out since #195 |
| `vault-secure-flag.sh` (`--write`, `E2E_VAULT_HAND=1`, release build) | a test PNG and PDF moved into the Tresor and opened from it: each viewer window has FLAG_SECURE like the Tresor screen (`dumpsys window windows`) and a screen capture (stand-in for the Recents preview) shows no picture; the owner unlocks by hand, both files are restored out of the Tresor; a debug build only says SKIP | blocker before 1.0.0 |
| `text-editor-atomic-save.sh` (`--write`, emulator or `E2E_FILL_DISK=1`) | a 128-KiB text file edited in the text editor and saved while the storage is full: the file keeps its size and MD5, the editor keeps the typed word; the filler file goes at once | blocker before 1.0.0 |
| `text-editor-foreign-path.sh` (`--write`) | a foreign `VIEW` for a path in Ordo's private data is refused with an explanation; the same intent for a pushed shared-storage text file opens it normally | security review after 1.0.3 |
| `text-app.sh` (`--write`) | Ordo Text as an app of its own: the texts of a folder by kind, a hidden one left out, a search into the texts, two texts on cards of their own, unsaved text listed and restored after everything was closed, the last edited with its line, a new text through the file list, back and home | the first page of Ordo Text |
| `text-editor-new.sh` (`--write`) | Ordo Text: a word typed with the device's keyboard, undo, find and replace all, a line gone to with the keyboard ready to write, and a new line are saved, and every other byte (mixed line endings, byte order mark, umlauts) stays; unsaved text after turning the phone and after the end of the process; HTML in a file is only text; a file of nearly 1 MB; line numbers and wrapping on and off; Markdown: a task ticked in the preview is saved as one character, a picture of the web is not loaded, back to the text and typing on | the page of the text editor |
| `back-from-quick-access.sh` (`--write`) | the Pictures tile on the home screen, a test folder and its subfolder: back walks up one level at a time, and only back on Pictures (where the tile opened) returns home; only the test folder is created and removed | fixed in 0.18.1 |
| `trash-alias.sh` (`--write`) | 24 tiny files in `/storage/emulated/0/ordo-e2e-alias`, opened through a link spelled `/sdcard/…`: the paste button reads "Copy here" in normal writing, deleting offers the trash and every entry records the real path, in the trash with a row selected the last row ends above the bar "Restore / Delete permanently", and one own entry restored through the screen is back in its folder byte for byte (MD5). Only own rows are selected; the folder and its trash entries are removed at the end | issue #244 |
| `move-cut-paste.sh` (`--write`) | cut and paste in the selection bar inside `/storage/emulated/0/ordo-e2e-move-cut`: three files arrive with their MD5, the source is empty, a second tap on Paste starts no second job, closing the paste bar halfway moves nothing, a file deleted with adb after Cut creates nothing and crashes nothing, paste into the file's own folder changes nothing; with a writable SD card the move onto the card (SKIP without one) | move flows |
| `move-to-picker.sh` (`--write`) | "Copy to…" and "Move to…" from the selection bar's More menu and from a row's menu with the destination picker: files arrive with their MD5, backing out of the picker changes nothing, the picker survives rotation and still transfers, a double tap on Select makes one copy; the row menu button must have a content description | move flows |
| `move-folder-tree.sh` (`--write`) | a folder with subfolders, a deep file and an empty folder moved by cut and paste and by Move to…: the whole tree (folders and MD5s) is identical at the destination and gone from the source; moving it into itself or into its own child is refused with the error dialog, the tree is unchanged and no nested copy appears | move flows |
| `move-conflict.sh` (`--write`) | moving onto an existing name: Replace (new content, source gone), Skip and Cancel (both files unchanged), keep both by typing a new name into the dialog (both content checks), the dialog survives rotation and is answered afterwards, a folder onto a folder asks Merge and then about the clashing file | move flows |
| `move-cancel.sh` (`--write`) | cancelling a move from its notification (the receiver is not exported: `am broadcast` works with adb root, otherwise `E2E_SHADE=1` taps Cancel in the shade, otherwise SKIP): while a name clash dialog blocks the job, and in the middle of a 300 MB move onto an SD card (SKIP without one); every file is whole at the source or at the destination, no `.ordo-part` file is left, the dialog of the cancelled job closes | move flows |
| `extract-open-with.sh` (`--write`) | another app's VIEW intent for a ZIP, fired at "Extract" (`ExtractActivity`): the folder picker opens, names the archive, and survives a rotation, the picker's default (Download) extracts the files into `Download/ordo-e2e-open` (nested file too), an entry named `../ordo-e2e-evil.txt` does not leave that folder, Ordo then shows the folder, and a non-archive type opens no picker. A `content://` MediaStore URI of the same ZIP, when the device has indexed it, does the same into exactly `Download/ordo-e2e-open`, then a second extraction must offer to merge that same folder; otherwise prints SKIP. Additional process-death, age, Unicode and delayed-provider checks are in [extract-open-with-review.md](extract-open-with-review.md). Only its own files are removed | issue #241 |
| `delete-permanent-setting.sh` (`--write`) | Settings › Trash › "Offer “Delete permanently”" with one text file and one picture in `/storage/emulated/0/ordo-e2e-offer`: with the switch off, the delete question of the file list and of the image viewer shows "Move to trash" and no "Delete permanently"; with it on again, the file list shows both. No question is answered, both files stay; leaves the switch on | issue #245, not yet run on a device |
| `trash-empty.sh` (`--write`) | "Empty trash" and "Delete permanently" inside the trash, on six own entries written into the trash folder (the trash is global, so entries of other days are held aside in `<volume>/ordo-e2e-trashhold` and put back by the EXIT trap, `trash-common.bash`): cancel, Back and a rotation with the question open delete nothing; a double tap on the confirm button deletes one entry only, without an error; a folder entry goes with its contents; two selected entries go together; Empty trash removes the rest and nothing outside the trash; an empty trash offers no "Empty trash". Every step checked on the disk | not yet run on a device |
| `trash-retention.sh` (`--write`) | Settings › Trash: with "After 7 days" an entry 8 and one 400 days old (by `deletedAt` in the info file, which is what the app judges) are purged at the next start, one 6 days old, a fresh one and one with a file time 40 days ago stay; "Never" purges nothing; with the trash switched off the two dependent rows are disabled and the entries stay on disk and in the screen, one restores byte for byte; whether the greyed-out retention still purges is only reported (INFO). Settings and held-aside entries are put back | not yet run on a device |
| `delete-permanent-list.sh` (`--write`) | Delete for good from the file list in `/storage/emulated/0/ordo-e2e-delperm`: with the trash and the offer on the question has the third button, with the trash off it is the plain "Delete “x”?" with OK and no trash words. Cancel, Back and a rotation with the question open delete nothing; the third button, a double tap on OK and a delete of everything (a folder with 30 files too) remove from the disk and create no trash entry; a sentinel beside the folder stays. Trash and offer switch are put back | not yet run on a device |
| `rename-file.sh` (`--write`) | renames one file and one folder through selection bar > More > Rename in `/storage/emulated/0/ordo-e2e-rename`; checks on disk: only the base name is selected, the folder keeps its content; empty, only spaces, `/`, `..`, `.`, an existing (visible, hidden, case-only) name are refused in the dialog and the folder is unchanged; same name closes the dialog; spaces are cut; Cancel and Back change nothing; a name with umlauts and emoji survives; 255 bytes work, 256 are refused in the dialog; the typed name survives a rotation; OK hit twice at once renames once without an error | not run on a device yet |
| `rename-batch.sh` (`--write`) | Checks names and contents after numbering in list order, changing extensions, adding text, replacing or removing text, and undoing a chain. Covers subtitles, folders, duplicate and occupied names, UTF-8 limits, cancellation, rotation and a double tap. On Android 7–10 it checks the original numbering path. | not run on a device yet |
| `keep-place.sh` (`--write`) | Watches a film for a while, renames the file and then its folder in Ordo, and checks that the saved place moves along and nothing stays under the old name. Debug builds only. | Galaxy S21, Android 15; Galaxy A15, Android 16 |
| `create-new.sh` (`--write`) | creates a folder and a file from the FAB in `/storage/emulated/0/ordo-e2e-create`: type and size on disk, Enter confirms, Back closes the speed dial first; empty, only spaces, `/`, `..`, `.` and existing file or folder names are refused in both dialogs with the existing content intact; spaces are cut; 255 bytes work, 256 are refused in the dialog; Cancel and Back create nothing; rotation with the dialog open; OK hit twice at once creates once without an error (emoji and umlauts cannot be typed through adb: not covered) | not run on a device yet |
| `link-files.sh` (`--write`) | link files: "+" offers "Link", a file is picked by a tap and a folder by the bar; the file holds the two lines and the target stays as it was; a tap opens the target and back from a linked folder leads to the link; a target that is gone is said and can be chosen anew; a link into Ordo's own storage is refused, one to a file for another app asks first. First run 30.12.2026 on the S21 and the Tab S9 Ultra; the check that the target opens looked for the wrong screen there and was corrected after it | #617 |
| `sort-view.sh` (`--write`) | sorts `/storage/emulated/0/ordo-e2e-sort` (sizes and times set with `head`/`touch`, verified with `stat`) by name, type, size and last modified, ascending and descending, folders first on and off, and compares the order on screen with the expected one; list and grid, Small/Medium/Large (row height in dp, items per grid row, same order in the grid); "Only for this folder": a second folder and the global settings stay as they were, the setting survives a restart, switching it off restores the global order and view. The global settings are never changed | not run on a device yet |
| `grid-name-ellipsis.sh` (`--write`) | "Display long file name" in the grid, in `/storage/emulated/0/ordo-e2e-grid`: a long name loses its beginning or its middle as chosen, the end is left to Android, a short name stays whole. The setting is put back. | Galaxy A15, Android 16 |
| `vault-roundtrip.sh` (`--write`, `E2E_VAULT_PIN=<numeric PIN>` or `E2E_VAULT_HAND=1`) | a PNG into the Tresor (Cancel first, then a double tap on Move: one entry), Lock, unlock, open in the viewer, restore: same path and MD5. Back during the unlock prompt leaves it locked and a wrong PIN does not open it. Debug build: the Tresor folder holds two files per entry, no PNG signature, nothing in `cache/vault-open`, and the run's own entries are removed at the end. Without a PIN or a hand only the Back check runs | new |
| `archive-roundtrip.sh` (`--write`) | the three sources compressed as .zip, .tar.xz (rotated with the dialog open), .7z and password .zip, read on the host and extracted again through Extract / Extract here: every MD5 equal; the ZIP opened as a folder; empty, blank, `a/b` and existing names, Cancel and Back in the dialog; the password dialog with empty, wrong (also rotated), Cancel, then the right password. Expects an empty name to be refused (see REPORT.md: the dialog adds the extension before the check) | new |
| `archive-extract-full.sh` (`--write`, emulator or `E2E_FILL_DISK=1`) | a stored ZIP extracted into a folder while the storage is full: no cut-off file under the real name, the ZIP unchanged, no crash, and the same extraction works afterwards | new |
| `old-android-open.sh` (emulator with Android 7 to 10, clears Ordo's data there, not in the runner) | a PDF is really drawn and a text opens on old Android: the native PDF engine and the web view start there |
| `sd-card-old-android.sh` (emulator with Android 7 to 10, clears Ordo's data there, not in the runner) | an SD card where the storage permission only reads: it opens from the home screen without a word about root; the first delete asks once (Ordo's dialog, then the system's), Cancel changes nothing; the next delete and a replace after a restart ask nothing, and no part file is left. Runs on GitHub's emulators with Android 7, 8, 9 and 10 | #619 |
| `sd-card-crash.sh` (emulator with Android 7 to 10 and `adb root`, clears Ordo's data there, not in the runner) | Ordo is killed (`kill -9` and force-stop) in the middle of replacing, moving, "keep both", deleting a folder and restoring from the trash on such a card, with a 200-MB file, and the card is taken out while Ordo writes and before its next start. A kill counts only when the disk shows the half-done state afterwards. After the next start every file is whole (MD5) under its name and no part, backup or travelling name is left | #619 |
| `copy-full.sh` (`--write`, emulator or `E2E_FILL_DISK=1`) | a 2-MiB file pasted into an empty folder and then over an existing file ("Replace") while the storage is full: no cut-off file under the real name, no part or backup file beside it, the old file still whole, the source unchanged, no crash, and the same copy arrives whole once there is space | #446 |
| `restore-full.sh` (`--write`, emulator or `E2E_FILL_DISK=1`) | a plain backup ZIP with three files restored through the backup screen and the system picker while the storage is full: no cut-off or temporary file in the folder, the screen says that files could not be written and still has its Done button (it was missing: the fade of the status before hid it), no crash, and the same restore with space brings all three files back with the right MD5 | #446 |
| `player-delete.sh` (`--write`) | Delete from the music player (toolbar overflow) and the video player (More sheet; SKIP without ffmpeg): Cancel and Back keep the file, Move to trash puts the same bytes into `.OrdoTrash`, the player goes on with the next title, closes on the last one and on a single remaining one | new |
| `apps-overview.sh` (`--write`) | Apps (side menu): list, search, show system apps, row menu (open, app info, save APK, uninstall cancelled in the system screen). Saves $PKG to `Download/Ordo APKs` and checks byte size against `pm path`, the message with "Show" (folder open, APK marked) and that MediaStore knows the APK; removes only APKs this run added. Not yet run on a device | after 1.0.3 |
| `open-apk-file.sh` (`--write`) | In the file list, tapping a copied base APK opens OpenApkDialog; view contents browses the archive, install is cancelled in the system UI when it appears, cancel and rotation paths included. Folder `/storage/emulated/0/ordo-e2e-apkopen` only. Not yet run on a device | after 1.0.3 |
| `termux-open.sh` (`--write`, `TERMUX_APK=`, emulator or `E2E_GRANT=1`, not in the runner) | "Open in terminal" with a real Termux 0.118.3: refused, no storage access and not installed are each explained; the command from the dialog, pasted into Termux, leads to the next step; at the end the session writes a file in the folder | #472 |
| `file-properties.sh` (`--write`, needs ffmpeg on the host) | Properties for folder, text, image, audio, video and APK under `/storage/emulated/0/ordo-e2e-properties`: every tab, size and checksums against `md5sum`/`sha256sum`, permission/owner/SELinux dialogs cancelled, back during checksum, file deleted while open. Not yet run on a device | after 1.0.3 |
| `real-files.sh <serial> --write` (`CORPUS=~/ordo-corpus`) | real downloaded JPEG/PNG/GIF/SVG/WebP, H.264/HEVC/VP9 video, CRLF/UTF-8 text, PDF and ZIP/tar.gz/7z/password-ZIP corpus under `Download/OrdoE2E/real`: list thumbnails, built-in viewers and seeking, archive browsing/passwords/extraction with SHA-256, ZIP creation checked on the host, image/video Properties; removes its tree on exit; media muted like every suite. Lead-operated on the Galaxy A15; not in the runner because the corpus is external | new, first device run pending |
| `trash-double-tap.sh` (`--write`) | two own files are moved to the trash: double-tapping the normal delete confirmation creates one trash entry and no false retry error; Back and rotation cancel Empty trash without changing its two entries; double-tapping the final Empty trash confirmation deletes both exactly once. Every stage checks source paths, MD5 or trash metadata on disk; EXIT restores rotation and removes only its own folder and trash entries | after 1.0.3, not yet run on a device |
| `extract-open-with.sh` (`--write`) | another app's VIEW intent for a ZIP, fired at "Extract" (`ExtractActivity`): the folder picker opens, names the archive, and survives a rotation, the picker's default (Download) extracts the files into `Download/ordo-e2e-open` (nested file too), an entry named `../ordo-e2e-evil.txt` does not leave that folder, Ordo then shows the folder, and a non-archive type opens no picker. A `content://` MediaStore URI of the same ZIP, when the device has indexed it, does the same into exactly `Download/ordo-e2e-open`, then a second extraction must offer to merge that same folder; otherwise prints SKIP. Additional process-death, age, Unicode and delayed-provider checks are in [extract-open-with-review.md](extract-open-with-review.md). Only its own files are removed | issue #241 |
| `delete-permanent-setting.sh` (`--write`) | Settings › Trash › "Offer “Delete permanently”" with one text file and one picture in `/storage/emulated/0/ordo-e2e-offer`: with the switch off, the delete question of the file list and of the image viewer shows "Move to trash" and no "Delete permanently"; with it on again, the file list shows both. No question is answered, both files stay; leaves the switch on | issue #245, not yet run on a device |
| `archive-name.sh` (`--write`) | selecting 24 source files and creating a ZIP: empty and whitespace-only base names cannot create `.zip`, slash and duplicate names are rejected, and the extension cannot take a final path segment past 255 UTF-8 bytes. Back cancels, rotation preserves the entered name, a valid archive is non-empty, and all sources plus the duplicate marker keep their MD5. EXIT restores rotation and removes its folder | after 1.0.3, not yet run on a device |
| `file-row-overflow.sh` (`--write`) | the explicit overflow button on a file row has the TalkBack label "More options", opens by `menuButton`, and does the same in a large grid tile. Opening and closing both menus leaves the one test file byte-for-byte; the per-path layout and folder disappear on EXIT | after 1.0.3, not yet run on a device |
| `filejob-safety.sh` (`FARM_NIGHT=1` or `E2E_FILEJOB=1`) | files with seeded names (`FILEJOB_SEED`, digits only, default 71; anything else aborts) in `/storage/emulated/0/.ordo-e2e-filejob-<seed>-<time>-<pid>` (the volume's real path; unique per run, with a marker file holding the run id; the run aborts if the folder exists or less than 192 MB are free), copied, moved and trashed through the UI, name clashes included; the app is force-stopped in the middle of a copy-replace (64 MiB), a move of 120 files (inside one volume a move is a rename per file, so one big file has no middle) and a delete of 40 (a watcher on the device, armed before the confirming tap, stops the app the moment it sees the job running, a part file or a half-moved or half-emptied folder; if it never does, the test fails instead of passing). Every dialog is read before it is answered: the paste bar must say copy or move for the right number of files, a name clash must name an expected file, and the delete dialog must ask to move exactly these files to the trash; anything else, above all "will be deleted permanently", is closed with Back, fails and ends the run. Checked by MD5 over adb: a clash answered "Skip" leaves the old target unchanged, a stopped replace leaves the old or the new file (never a part), a stopped move leaves every file whole in source or target, nothing is lost by a stopped delete (folder or trash), and every file restored from the trash (side menu > Trash, only its own rows selected, the count checked before Restore) comes back byte for byte while the device's other trash entries stay. It also fails when a stopped copy leaves its hidden part file behind. The folder (only if its marker matches the run id) and the trash entries with file names this run created are removed at the end, also on Ctrl-C. Not part of `run.sh`; the farm queues it with the night switch | test plan level 8 |
| `monkey.sh` (`FARM_NIGHT=1`) | twenty minutes of `adb monkey` on `PKG` (only that package, no system keys, app switches or navigation events; Wi-Fi, airplane mode and ADB-over-Wi-Fi state compared before and after) with seed `MONKEY_SEED` (default 53), stopped on a crash or ANR (`logcat -b crash`, `logcat -b anr`); then up to five times (ten minutes at most) Home, `am kill` in the background, reopen, and the home categories are back with no Ordo crash (`Process: PKG`) and no ANR for `PKG`. Not part of `run.sh`; the farm queues it only with the night switch | test plan level 8 |
| `pdf-real.sh SERIAL FOLDER [ONLY]` (debug build, by hand, not in the runner) | opens every PDF of a folder on the host and turns five pages; per file: pages, stops of the isolated process, unreadable pages, its memory peak, time to the first page and the slowest page. Fails on a stop, an unreadable page or a crash. No memory bombs in that folder. Run on the Tab S9 Ultra and the S21 Ultra on 2026-12-30 | 1.5.0 |
| `visual-tour.sh` (`--write`) | read-only screenshot tour for visual review and the edge-to-edge change: home top/bottom, side menu, file list, selection bar, row menu, properties, view/sort sheet, create dialog (cancelled), Settings, Appearance, Apps and an app's menu, storage analysis, Music library, player and Klang sheet, Video library and player, image, PDF and text viewers, Tresor entry screen, each in light and dark (night mode read first, switched through Settings, restored in the exit trap). Only check per screen is "opens"; pictures go to `$E2E_SHOTS` (farm) or `~/.cache/ordo-e2e/shots/<serial>-<orientation>` as `<nn>-<screen>-<light\|dark>.png`. Five test files in `/storage/emulated/0/ordo-e2e-tour`, removed at the end, MD5 compared; not yet run on a device | edge-to-edge review |

Every test starts through `launch` in `lib.sh`, which also copes with a fresh install: on an emulator it grants what
adb may grant (notifications on Android 13+, all-files access as an app op on Android 11+), so no system dialog comes
to the front; a real device keeps its owner's choices, and if a permission question comes to the front the test stops
and prints the `adb` command the owner can run himself. If Ordo's welcome pages are in front (on any device) it skips
them with their own button (twice when access to the files is missing: the first tap leads to the page that asks for
it) and prints `first run: onboarding skipped`. A system dialog is never tapped, and app data is
only ever cleared on an emulator (`first-run.sh`). To put an older build over a newer one, install it with `adb install -r -d`.

The wand checks in `home-header.sh` and `header-position.sh` print `SKIP (not enough RAM for the model on this
device)` instead of failing only when the device's MemTotal is below the model's 7 GB floor (`CommandModel.MIN_RAM_SMALL`)
and the sheet shows its setup page saying how much memory the AI needs. On a device with enough memory but no model yet,
the setup page offering the download is a PASS (the sheet opened, as it should). Any other screen is a FAIL.

Rules for every test:

- It acts only while Ordo is in front and aborts the run (exit 2) the moment another app is.
- It reads, taps and goes back. A test that has to change a setting (`header-position.sh`) puts it back as it was. A test that writes creates its own files under a folder named `ordo-e2e-*`, says so
  at the top, runs only with `--write`, and removes exactly what it created.
- It finds controls by resource id, or by text with the German and the English wording (`"Aussehen|Appearance"`).
- It ends with `finish`, which also fails the test if the crash log is not empty.
- A bug found on a device gets a test here in the same pull request as its fix.

Needs: `adb`, `python3` (with Pillow), and `ffmpeg` for the suites that make their own media; `preflight.sh` checks all of it. `ADB` and `PKG` can be overridden through the
environment.

Open: the file-job property test follows as a device test (instrumentation/e2e), because `LinuxCopyMove` uses native syscalls that are not available on the JVM.

### Ordo Text on the S21, 31 December 2026

Use a disposable local Markdown file. Change the first line to a distinctive word, leave the editor via Text home
without saving and close Ordo. Remove the original outside Ordo. Reopen Ordo Text. The draft card under Continue
writing must show the new first line. Repeat with a second file so the older draft moves to Not saved and verify
both previews. Hidden files, trash and vault files must have no preview. Discard only the test drafts afterwards.

With enough cards to scroll, scroll down in grid and list. New disappears. Scroll a little towards the top and
New returns. Enable TalkBack and repeat. New remains visible and the last name and folder can be read in full at
the bottom. Restore the original TalkBack setting.

## Real servers

`RealServerCopyTest` and `RealServerFileJobTest` are unit tests against OpenSSH, Samba and Apache WebDAV, with a plug in
between that pulls the network out in the middle of a transfer. They need Docker and are skipped without it:

```
bash e2e/servers/run.sh ~/ordo-servers
ORDO_TEST_SERVERS=~/ordo-servers ./gradlew :app:testDebugUnitTest --tests '*RealServer*'
docker rm -f ordo-test-servers
```

The servers listen on 127.0.0.1 only and get a new password each time.

## PDF memory check

Manual only, outside the farm. Use a dedicated, unlocked test device with the debug build installed, no open Ordo
viewer and an explicit serial. The shell-only activity reads only the test PDFs from Ordo's cache. The script removes
its files. Save the output with the device model, Android version and date.

1. Run `e2e/pdf-viewer.sh SERIAL` for normal paging, page history, dark mode and a broken file. Also open a normal
   document through SAF, an archive, an external read grant and the vault (from API 26). Rotate on a later page,
   go back during rendering, check the password error and look for SELinux denials for the isolated process. Verify
   the folder, selection preview and copy-conflict dialog only show the PDF icon.
2. Run `e2e/pdf-guard.sh SERIAL`. It checks a normal A4 page in the debug activity. It then tries a page with a single stream of 64 MiB after decompression. No original stress file is used.
   After each input the activity immediately opens a good PDF, checks the ink and paper pixels and displays it.
   The 64 MiB page may render correctly or stop the service. A blank page alone fails the check.
3. Review the results before using `e2e/pdf-guard.sh SERIAL --256`. That repeats the preceding stages and only then
   creates a stream of exactly 256 MiB. This stage must stop the service. A stop requires `PdfStopped` and a new
   service PID for recovery. Stop testing if the device disconnects, the app restarts or grows unusually, the
   renderer lingers, or the next document is missing.
4. Repeat on the phone with 3.6 GB of RAM, API 24/25, API 26 and API 27 or later. Compare cold open and repeated
   page turns on a large plan and a 20 MB photo PDF with the published build before considering automatic previews.
   Check A4 in both orientations on the SM-X910, including the contents dialog across a rotation.

The final table shows each first attempt's service start RSS, highest observed RSS (including VmHWM), increase
in KiB, elapsed milliseconds from appStart to appAfter and outcome. Recovery is measured separately. Set
`PDF_GUARD_RAW=1` for the individual readings, requested pixel bytes and budgets. The last observed high water
marks can miss growth just before a kill. Time to disappearance includes polling delay and, on success, idle unbind.

For every service PID including recovery, the script checks RSS growth up to 280 MiB and virtual growth up to
344 MiB (VmSize, and VmPeak once it rises above its own starting value). The app must keep its PID and grow by at most 16 MiB more than on
the normal run. See the [budget calculation](../docs/ARCHITECTURE.md).
