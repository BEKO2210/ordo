# Architecture

Ordo is a fork of Material Files. The application id is `com.beko2210.ordo`. Kotlin sources live under the namespace `me.zhanghai.android.files`. Paths below are relative to the repository root.

## Gradle modules

`settings.gradle` includes three modules:

| Module | What it is |
|---|---|
| `:app` | The application. `app/build.gradle`: `compileSdk` 37 (`compileSdkMinor` 2), `buildToolsVersion` 37.0.0, `minSdk` 24, `targetSdk` 36, `ndkVersion` `30.0.16248370`. Java bytecode 11. |
| `:llm` | Android library. `LlamaEngine` loads `libordo_llm.so`, built from the `llama.cpp` git submodule at `llm/src/main/cpp/llama.cpp`. `llm/build.gradle`: `compileSdk` 37, `minSdk` 24, same NDK, ABIs `arm64-v8a` and `x86_64` only. |
| `:ffmpeg` | Android library of Media3 FFmpeg decoders. The `.so` files are not in git; `utils/ffmpeg-audio/build.sh` builds them (`:ffmpeg:buildFfmpegAudio`). `ffmpeg/build.gradle`: `compileSdk` 37, `minSdk` 24. |

The app's release build requests NDK `SYMBOL_TABLE` debug symbols, so Play bundles can carry native symbol tables without full native debug information.

`utils/`, `mime/`, `tools/` and `e2e/` are scripts and data, not Gradle modules. `AppInitializers` calls `FileSystemProviders.install()` at startup.

## Packages in `app`

One line per directory under `app/src/main/java/me/zhanghai/android/files/`.

- `about` — about screen and the rate prompt.
- `ai` — on-device command sheet, plan checks, file selection and the runner.
- `analysis` — storage walk, duplicate hashing and the analysis screen.
- `app` — process startup, notification ids and upgrade steps.
- `apps` — installed-apps list.
- `backup` — backup and restore status, ZIP entry names and restore path rules.
- `coil` — thumbnails, covers and fallback image decoders. Coil never loads PDF previews, including provider thumbnails. Ordo PDF uses its own isolated service.
- `colorpicker` — colour preference UI.
- `compat` — shims for Android APIs.
- `documents` — `OrdoDocumentsProvider`, Ordo as a read-only documents source.
- `editor` — image editor (`editor/image`).
- `file` — `FileItem`, MIME types, `FileProvider` and `FileProviderConfinement`.
- `fileaction` — archive-password dialog.
- `filejob` — `FileJobService` and the job classes in `FileJobs.kt`.
- `filelist` — directory list, search, breadcrumbs and open/edit entry points.
- `fileproperties` — properties dialog (basic, permissions, checksum, image, audio, video, APK).
- `ftpserver` — the built-in FTP server.
- `gallery` — image gallery over MediaStore.
- `hiddenapi` — loads `libhiddenapi.so` so hidden APIs can be used.
- `home` — home screen, category lists, recent files and the first start (`OnboardingActivity`); its steps, drawn scenes and previews are in `home/tour`.
- `launcher` — launcher shortcuts and the built-in app aliases.
- `legal` — legal notice and privacy screen.
- `navigation` — drawer roots, bookmarks and standard directories.
- `player` — audio playback service, queue, sound chain and cast.
- `provider` — `java8.nio.file` file-system providers.
- `settings` — preferences.
- `storage` — volumes, SAF trees and saved FTP, SFTP, SMB and WebDAV servers.
- `terminal` — detects Termux and TermHere-style apps, chooses the configured target, builds the folder launch intent and classifies immediate Termux plugin errors for the guided recovery dialog.
- `theme` — night mode and custom themes.
- `trash` — `Trash` and the trash screen.
- `ui` — shared widgets and motion.
- `util` — shared helpers, including intent path extras.
- `vault` — encrypted vault store and `VaultProvider`.
- `viewer` — image, audio, video, text and PDF viewers.

## File access

Callers use `java8.nio.file` (`Path`, `Files`). Each backend is a `FileSystemProvider`, installed in `provider/FileSystemProviders.kt`. In the app process every provider below is installed. In the root or shell process (`provider/root/RootFileService.kt`, `isRunningAsRoot`) only `file` and `archive` are installed.

```
FileSystemProviders.install()
  file            LinuxFileSystemProvider          local syscalls
                  RootFileService                  Shizuku, else libsu
  archive         ArchiveFileSystemProvider        read-only view of an archive
  content         ContentFileSystemProvider        content://
  document        DocumentFileSystemProvider       SAF document tree
  ftp / ftps / ftpes   FtpFileSystemProvider       ftps and ftpes delegate to it
  sftp            SftpFileSystemProvider
  smb             SmbFileSystemProvider
  dav / davs      WebDavFileSystemProvider         davs delegates to it
```

`LinuxFileSystemProvider` is a `RootableFileSystemProvider`: the app process uses `LocalLinuxFileSystemProvider`; root work goes through `RootFileSystemProvider` to `RootFileService`. `ArchiveFileSystemProvider` throws `ReadOnlyFileSystemException` on create, delete, copy and move. Cross-provider copies go through `provider/common/ForeignCopyMove.kt`.

Before Android 11 the storage permission only reads volumes other than the primary one: vold starts `sdcard` with write access (`-w`) for the primary volume alone, and a stick that is not adoptable is mounted below `/mnt/media_rw`, where apps see nothing. `storage/VolumeAccess.kt` covers both. Lists, viewers and players use the direct path; `FileJobs`, the delete in the viewers and the rename in the image viewer take `writablePath`, which is the same file in the document tree of the volume. Without that permission `VolumeAccessRequiredException` asks once (`VolumeAccessDialogFragment`: `StorageVolume.createAccessIntent` up to Android 9, the file picker from Android 10 or after a refusal), and it is kept as a persisted URI permission. A volume that cannot be read opens as its document tree. Such a volume has no trash. Whether Ordo can write to a volume itself is found out once per volume on a worker thread and kept until it is removed; until then the main thread takes it for not writable, so a delete question never promises a trash that is not there. Android 9 renames a document and then throws (`FileSystemProvider.renameDocument` looks for the old name again), so `DocumentResolver.changingPlace` believes a failed rename or move only after a look at both folders: same ID, or old ID gone and size and time equal under the new name. What Ordo remembers about a file stays under the direct path: `directPath` leads back from the document path for folder colours, hidden files, `DeletedFiles` (playlists, places, shortcuts, thumbnails), edits in Ordo's folder and the MediaStore scan. A file restored from the vault to such a volume gets a new date, which the system cannot set. The system deletes a folder with all it holds, so `DocumentFileSystemProvider.deleteDirectory` first gives it a private name, looks again and deletes it only while it is empty. Before any step after which a document has another name or folder, a record is on the disk (`replaceJournal`); without the record there is no step, and a journal that cannot be read is never taken for an empty one. That name is always a new random one (`ForeignCopyMove.awayFile`, 64 bits), so whatever has it is Ordo's, also when it was edited or the provider changed the end of the name; a user's file with such a name still gets a new one. The next start finishes each one, as "Name (2)" when the name is taken by now. A card that is out never counts as "file gone": `DocumentResolver.isThere` then says it does not know, and the record stays. On the device's storage new files are written under a part name of their own and renamed when whole; where the system refuses the rename, the copy fails and nothing is left. The name a provider gives back is compared with the one asked for; on the device's storage upper and lower case are the same.

When a move back to the source folder returns no URI or cannot be confirmed, both locations stay in the journal. Ordo checks them again at the next start with the card. For a picture with an adjacent `.ordo-edit.json` file, `ImageFileUnits` chooses a free name for the picture and its edits together. It records a new name before restoring the edits and moves the picture last. A restart between those steps can then finish under the same name. The Linux and document providers use the same `SecureRandom` generator for random part and backup names.

  Limits: a file that another app writes into the folder between the last look and the delete goes with it. A document of the same ID, size and time (FAT counts in 2 s) as an earlier one is taken for it: when the source of a move is exchanged like that before a delete that works, the new file is lost. When the exchange shows, or the delete reports an error, the source and its copy both stay and the job shows the error. The same goes for servers that know a file by its path alone (FTP, SFTP, WebDAV, SMB without file IDs), unless the server clearly refused the delete (`FileSnapshot.isStill`). Another card with the same volume ID is not told apart. Records of versions before 1.5.3 have shorter names: such a file only goes back while its own name is free; otherwise both stay and a notification tells once. An FTP upload over an existing file writes into that file, so a broken connection leaves a part of it. In the folders of other apps (cloud storage) a new file is still written under its real name, because not every app can rename; a process that ends then leaves a part of it there. When Ordo ends after the new file has its name and before the old one is deleted, the next start keeps the old one as "Name (2)". The analysis clean-up, trash restore, music tags and the FTP server take the same way; the server asks when it starts and refuses changes until then. The picture editor keeps edits in Ordo's folder and exports to Pictures when it cannot write beside the picture. The AI commands and the restore of a backup only touch the internal storage. Not covered: entries past their time in a trash on such a card stay until somebody deletes them.

`FileProviderConfinement` accepts only the single encoded URI that `fileProviderUri` builds. Remote schemes it will share are `smb`, `sftp`, `ftp`, `ftps`, `ftpes`, `dav` and `davs`.

## File jobs

`FileJobService` is a started foreground service (`START_STICKY`). Jobs wait in a list until the service exists, then run on a cached thread pool. It holds a wake and Wi-Fi lock while any job runs. On API 35 `onTimeout` stops the service and the notification says the job was cut off. `onCreate` calls `cleanUpLeftOverPartFiles()` on a worker thread.

`FileJobs.kt` holds the jobs the service starts: copy, move, delete, rename, create, archive, write, share, open, APK install, attribute changes, trash restore, vault move and restore, and backup and restore (`BackupJob`, `RestoreBackupJob`, `RestorePreviewJob`).

Replacing a regular file does not open the final name for writing. `LinuxCopyMove` and `ForeignCopyMove` create a sibling part file (`.name.ordo-part`, or `.ordo-part-…` when the name would exceed 255 bytes), write it, and rename it over the target only after the write has finished. `renamePartOverTarget` does not delete the existing target when the part file is already gone. A move renames on the same file system when it can. Otherwise it copies, and deletes the source only after that copy returns. When deletion fails, Ordo can take back a copy at a previously free name if the source is still present.

Local folder changes check active image replacements and write reservations under the name lock. Part records alone leave folders available. Recursive moves and deletes offer retry, skip or cancel for a busy folder. A folder move checks again after staging private recipes. Once a replacement has been renamed, cancellation leaves the final recipe cleanup running. Where inode numbers can change, the checks use file size and modification time on the same volume.

Cross-provider moves reserve names while checking and deleting the source. Provider calls run outside the local name and recipe locks. A fresh SAF read queries the document ID and checks its display name. A failed query drops the cached ID for the next attempt. An SAF move by copy keeps the copy if the source cannot be read or its ID changed. When size or time changes late, Ordo checks the content again for in-place saves, rollback of partial writes, subsequent editor saves with a known digest and copied pictures with their recipes.

`PartFileJournal` (`provider/common/PartFileJournal.kt`) records a part path before the file is created and forgets it when the part file is renamed or deleted. The record file is `noBackupFilesDir/part-files`, rewritten through a `.new` file and `renameTo`. A name that already exists is not recorded. Cleanup, from `FileJobService.onCreate`, deletes a recorded path only when the name is a part-file name, the file exists, it is not in this process's live set, and its mtime is older than this process start (two seconds of slack). The root process has no journal.

Vault restores mark image, recipe and other plaintext parts with `vault-part:` in that journal. A path containing a line break or `U+FFFD` is stored as a URI. Before creating a part, Ordo syncs the journal file, renames it and syncs its directory. Every journal rewrite retaining such a record follows the same sequence. If either sync fails, the restore stops before writing that part. Only the published file gets its original modification time, so a future date cannot prevent cleanup of an abandoned part. Cleanup checks live claims under both the marked and the ordinary path.

`PendingDeletes` remembers the paths of a delete that has been confirmed and not finished. Lists drop those paths at once. When the job ends, success or not, `finish` drops them and listeners reload, so a skipped or failed delete shows again.

`writeReplacing` in `FileJobs.kt` writes a temporary file and commits it over the original. A failed write leaves the original. In a folder that refuses new files, a writable file is written in place: its content is read first, and Ordo tries to put it back when the write fails. A lost connection or a process killed in the middle can still leave it incomplete. `WriteFileJob` compares modification time and size with the stamp from when the file was read, and asks before replacing a file that changed.

## Trash

`trash/Trash.kt`. Each shared-storage volume that `rootOf` accepts gets `.OrdoTrash/files` and `.OrdoTrash/info`. An entry is an id in `files/` plus `id.info` in `info/`. The info file is written and `sync`ed before the file is renamed in. If the rename fails, the info file is deleted. A `.nomedia` file is created in `.OrdoTrash`.

Only a Linux path on shared storage can be trashed. `Android/data`, `Android/obb`, `Android/media` and `.OrdoTrash` itself cannot. `/sdcard`, `/mnt/sdcard` and `/storage/self/primary` are resolved to the primary volume when that alias really is the primary volume. Info files are not trusted: `parseInfo` rejects an id of `.` or `..` and an original path that is not a safe path on the same volume (`isValidOriginalPath`). Restore picks `name (n).ext` when the original path exists. `entryLock` is held for purge and restore of one entry.

An alias that leads to the primary volume is looked up on disk once and then cached; a failed lookup is tried again.

Android's own trash is `.trash-storage` (`SYSTEM_TRASH_DIRECTORY`). `isSystemTrash` is true there. Those files are not moved into `.OrdoTrash`. `canTrash` is false, so delete offers permanent deletion.

For a mixed selection, storage analysis separates files going to the trash from permanent deletions. It lists the first 20 paths for permanent deletion and counts the rest. The job keeps the confirmed trash destinations even if the setting changes. Permanent deletion and trash purge use the original path to remove playback and PDF history, playlist entries and rendered shares, and to disable matching pinned shortcuts where Android supports it. Purge skips cleanup for a replacement at that path. Each job batches cleanup for completed operations, including on cancellation. A move to trash clears cached copies and keeps history for undo. Ordo clears the video thumbnail cache once for a batch containing a local video. The check uses the file name and inspects the sync bytes for `.ts` files.

## Lists and refresh

`FileListLiveData` lists one directory with `newDirectoryStream`. An error while reading the stream fails the load. A partial directory is not posted as the full list. `PathObserver` watches the directory (`path.observe`, one second throttle) and reloads quietly while the list is active. A change while inactive is applied in `onActive`.

`home/CategoryFileListLiveData` loads a home category through `HomeRepository` and reloads when `MediaStore.Files` on `external` changes, debounced, and at the latest after `MAX_WAIT_MILLIS`.

`HomeRepository.loadRecentFiles` and `loadRecentAudio` read each MediaStore volume newest first and stop once enough rows are kept. Folders, hidden and missing files do not count towards the limit.

`HomeRepository.load` counts the home screen's numbers in batches of `ROW_BATCH` rows and keeps only the counts, the sizes and the newest files, not a list of every row.

`SearchFileListLiveData` calls `path.search`. Only the newest generation may post. It does not search again when a delete finishes. It drops items that are no longer on disk.

`ShowFileListLiveData` shows the files of an AI "show" plan. `FileListActivity` is exported, so the intent carries only a random token. The `Request` (plan, folders, title) stays in this process.

All four apply `PendingDeletes.withoutPendingDeletes`. A confirmed delete leaves the list immediately. When the job finishes they reload or re-check, and a file whose delete failed comes back.

## Viewers and external intents

Opening a local or server file in another app grants read and write access to the selected file. The storage provider can still refuse writes. Archive entries and temporary copies made by Ordo are read-only for other apps. The same restriction applies when a temporary copy goes through the Edit chooser. The picture editor keeps AI steps in the same session draft. Saving a copy after a step reads the current metadata setting and passes it explicitly to `BitmapRecipeRenderer.write`.

The image, text, PDF, audio and video activities are `exported`. Path extras (`util/IntentPathExtensions.kt`: `extra.PATH_URI`, `extra.PATH_URI_LIST`, plus the OpenIntents absolute path and the documents initial URI) name any path Ordo can read. An external start must not keep them.

```
exported ACTION_VIEW
  ImageViewerActivity   drop path extras unless ImageViewerLaunches has the token
                        then reject file:// and file_provider paths under app data
  TextEditorActivity    TextEditorLaunches token, or allowExternalTextEditorTarget
                        external starts have the path extras removed
  AudioPlayerActivity   AudioQueueRequests token, or content:// with a read grant
  VideoPlayerActivity   same rule; path extras are not the queue
  PdfViewerActivity     intent.data only, opened read-only; path extras are never opened
```

`ImageViewerLaunches.register` runs only when the intent's component is `ImageViewerActivity`. An implicit view or a chooser does not get the token. Without a live token the two path extras are removed, including when the system restores the original intent. `externalImageUriRejected` closes a `file://` URI under the app data directories (canonical path, so `/proc/self/root/...` counts) and a `content://<package>.file_provider/...` URI whose embedded path is there.

`TextEditorPathGuard.allowExternalTextEditorTarget` accepts a `content://` URI with a read grant whose authority is not Ordo's, or a canonical `file://` path on a mounted shared-storage volume outside the trash. `file://` from outside is read-only. Anything else is refused. The in-app editor is `TextEditorInternalActivity` (`exported=false`). Its writing surface is a page without network in a WebView (`TextEditorPage`); the text itself stays in the app, see [TEXT-EDITOR-SECURITY.md](TEXT-EDITOR-SECURITY.md).

`AudioPlayerActivity` and `VideoPlayerActivity` take Ordo's queue from `AudioQueueRequests` by token. Any other caller is external: `isAllowedExternalUri` requires `content://`, a non-empty authority with no `@`, an authority that is not this app's, and `FLAG_GRANT_READ_URI_PERMISSION`. Path extras are not used for that launch.

`PdfViewerActivity` reads `intent.data` and `contentResolver.openFileDescriptor(uri, "r")`. It never opens a path extra. A password-protected file asks for its password (`PdfPasswordDialogFragment`); a view model keeps it for a rotation, screenshots stay allowed as it is the user's own file, and neither the saved state, a preference nor a log ever holds it, so it is asked for again after the end of the process. Every dialog of the viewer is a fragment, and `PdfDialogSecrecy` gives its window FLAG_SECURE when the screen has it (a PDF of the vault), the one for the password always, except in debug builds. The page line in the bar ("Page 3 of 120") opens `GoToPageDialogFragment`: a number field, no slider, for PDFs of more than one page.

Three non-exported isolated services run PDFium. Ordinary documents use `:pdf`, vault documents use `:pdfVault` and first-page previews use `:pdfPreview`. They run the same version on every Android (`pdfium-binaries` chromium/8244, SHA-256 pinned in `app/build.gradle`, built without JavaScript and XFA). `ordopdf.c` is the only code that calls it; the app process never loads either library. The answer to each request is two numbers (`IPdfReply`), so the app never unpacks anything the process has made; a number that nothing real has is an error. The client serializes requests, passes a read-only descriptor and checks the requested pixel count before allocating shared memory. The service keeps one document and opens each page once for sizing and drawing. PDFium draws straight into the shared pixels, without a bitmap of its own. Pixel data travels through `SharedMemory` on API 27+ and a `MemoryFile` descriptor on API 24–26. The older transport requires the non-public descriptor accessor. The client releases the binding after the last viewer closes and the idle delay expires.

Ordo PDF looks up visible documents in MediaStore. It checks hidden parent folders even when the file manager shows hidden files. Only attached rows request previews. One request at a time can open a document of up to 32 MiB and draw its first page into at most 256 × 256 pixels. The isolated preview client waits up to 1.5 seconds to connect and one second per operation. Its memory cache holds 1 MiB on low-RAM devices when explicitly enabled. Elsewhere the budget is one thirty-second of the memory class, rounded down to whole MiB and clamped to 2–8 MiB. A memory trim, a visibility change or a vault move clears the cache and invalidates outstanding results.

Before the first open, the service records one baseline from `/proc/self/status`. Page turns and subsequent documents in that process keep the same baseline. Both ends validate the actual output size before mapping pixels. For a draw, `B = 4 × width × height` bytes, with at most 16,000,000 pixels. Open, size and release use `B = 0`.

| Growth from process start | Budget |
| --- | --- |
| Resident memory | `min(280 MiB, 96 MiB + 3 × B)` |
| Virtual address space | `344 MiB`, whatever the page: Android loads libraries at random distances |

Measured on 2026-12-30 with `e2e/pdf-real.sh`, 26 real PDFs and five page turns in each, no stop, no unreadable page and no crash. “Before” is Android’s own renderer behind the same process and limits.

| | Tab S9 Ultra, before | Tab S9 Ultra, PDFium | S21 Ultra, before | S21 Ultra, PDFium |
| --- | --- | --- | --- | --- |
| First page, median / maximum | 186 / 727 ms | 130 / 225 ms | 203 / 293 ms | 130 / 267 ms |
| Slowest page of a file, maximum | 342 ms | 205 ms | 280 ms | 216 ms |
| Highest resident memory of the process, median / maximum | 297 / 362 MiB | 226 / 295 MiB | 243 / 309 MiB | 201 / 282 MiB |

These are totals of the process, its start included; the budget counts the growth from there. The first page is timed from the first request to the process.

The budget was sized for the renderer before, which held a bitmap of its own beside the shared one. PDFium needs one buffer less. The limits stay as they are until the phone with 3.6 GB has been measured, see the [device check](../e2e/README.md#pdf-memory-check). The 256 MiB test stream fits below the address ceiling, so the resident budget and the deadline stop it. Both growth ceilings are under 10% of 3.6 GB. Available memory varies with other processes.

JNI pins the hard `RLIMIT_AS` to starting VmSize plus 344 MiB or a stricter inherited limit. Each call sets and verifies the soft limit within that ceiling. Existing reservations can still become resident. The service checks growth in `RssAnon + RssShmem` when both counters are available at both readings, otherwise growth in `VmRSS`. Total RSS growth also has the 280 MiB cutoff. Checks run before and after each call and at 50 ms intervals during it. A short RSS spike can escape sampling. An independent timer enforces the deadline. The service kills itself on overrun. The client also bounds its wait, requests abort and unbinds. No fallback invokes the renderer in the app. `PdfiumTest` runs `ordopdf.c` with the Linux build of the same PDFium on the computer.

The viewer keeps a file's size, modification time and file key in memory. It checks them on return and when reading pages. When no path metadata is available it checks the open descriptor, which may keep pointing at the old file after a rename. A detected change or a different page count on service restart invalidates the reader and its caches. The viewer reports the change and opens the URI again. A missing path alone leaves the open descriptor usable. A failed page has a manual retry action. Documents longer than 65,000 pages show a notice and expose the first 65,000 pages.

`PdfPageStore` (preferences `pdf_pages`, at most 300, the oldest go first) keeps the page a PDF was left at. The key is the URI of the path extra, taken only from an own start (`FileListOrigin`); so nothing is kept for `content://` items of other apps, whose URI may change, for the copy of an archive's entry, or for the vault. A PDF that goes into the vault takes its page along (`VaultTraces`), and a page saved during or after the move is dropped, because the file is looked for again after the write. The first page is no entry in this store. Ordo PDF uses `pdf_recent` for visits including page one and the page count, and `pdf_pins` for explicit pins. Both are removed by vault cleanup, including journal replay. Disabling history clears both visits and reading positions and leaves pins alone. A file that is gone loses its entry when it is opened or left, and a PDF that became shorter than the kept page opens at page 1. On opening, a snackbar says "Continues on page 57" for six seconds, with "From the beginning".

A tap on the page hides the bar and the system bars (`setFullscreen`); another tap or Back brings them back, and the state survives a recreation. Back ends the selection first, then the search, then the full screen, and only then leaves. An enlarged page keeps its middle when the room changes (`PdfPageView.layout`).

The page is first drawn as large as it fits the screen, with at most as many pixels as the screen has. Enlarged, up to 12 times, `PdfPageView` asks 120 ms after the last movement for the part that is seen (`PdfPart`), as fine as the screen; PDFium draws only that part, and it lies over the coarser picture. There is no grid of tiles: one part, one request, and a request that is out of date is dropped before it starts.

"Scroll continuously" in the menu (`Settings.PDF_CONTINUOUS`, one choice for all PDFs, off by default) lays the pages below each other as wide as the screen (`PdfFlow`, a RecyclerView that also scrolls sideways when enlarged). `IPdfService.sizes` gives the shape of every page beforehand, so nothing jumps while scrolling. `PdfPlace` (page, enlargement and the middle of the screen on the page), the selection and the search survive a rotation in a view model, and the end of the process in the saved state. That state goes to the system: for a PDF of the vault it holds none of the three, for a locked one only the place. The address of a link is never in it. For the vault the page dialog also keeps its numbers in the view model and excludes its input from saved state.

`IPdfService.links` reads the links of the open page between measuring and drawing, `outline` the bookmarks; both lists are bounded by their memory and depth. The bookmarks are read only once the first page is drawn: 2925 of them delayed it by about 0.4 s on a Galaxy S21 Ultra (2026-12-30). The process reports only targets inside the document and addresses. `PdfPageLink.safeAddress` lets through `http`, `https` and `mailto`. The confirmation shows the entire web address and opens that URI. A host in another script becomes its `xn--` form, and an address with a user name, a percent sign in the host or a number in disguise leads nowhere. Of a mail only the recipients stay, at most ten. Each recipient is shown decoded and encoded separately for the outgoing URI. A jump inside the document offers the way back.

`IPdfService.text` fills 1 MB of memory made by the app with at most 100,000 UTF-16 units and four 16-bit edges for each, in 1/65535 of the page as shown, so no box can leave the page (`PdfText`). Characters without a meaning and control characters are left out; a word divided at the end of a line comes as one. Selecting, copying, TalkBack and searching are done by the app from these alone. A long press takes a word, the platform's own handles move the ends, and a page without text says so. Text from the vault or from a locked PDF goes to the clipboard marked as sensitive, without a preview. Boxes lie in groups of 64 (`PdfBoxes`), prepared on a worker, so that a page with 100,000 characters does not hold up a finger or a frame. `PdfSearch` reads page after page from the one that is shown, lets a page that waits to be drawn go first, folds case, accents, ligatures and line breaks, and stops at 10,000 matches. A page that cannot be read is left out and the result says so. After three consecutive service failures or ten during the search, including failed binds, search stops and reports the interruption.

The switch "Dark" in the bar swaps light and dark on the pages of every PDF (`Settings.PDF_DARK_PAGES`, off by default whatever the app's theme is). It is a colour filter on the page view: the rendered bitmap stays as it is, and no page is drawn again. Its one matrix inverts and then turns the hue by 180 degrees, so blue stays blue and red stays red; pictures in a PDF change with it. The setting holds nothing about a document.

Vault content sets `FLAG_SECURE` outside debug builds (`shouldSecureViewer`). `VaultProvider` decrypts into a proxy file descriptor. It does not write a plaintext file.

## Vault and backup

`vault/Vault.kt` stores files in `noBackupFilesDir/vault`. The keyset is `noBackupFilesDir/vault.keyset`, encrypted with an Android Keystore AES-256-GCM key (`ordo_vault`). File bytes use Tink `AES256_GCM_HKDF_1MB` streaming encryption. `VaultStore.add` writes `id.tmp`, writes the encrypted info file, then renames the content to `id`. A failed add deletes both. `MoveToVaultJob` deletes the original only when it is still the file it copied (`ForeignCopyMove.requireUnchanged`, local files); else the new file stays where it is and the old version stays in the vault. The key is not bound to user authentication. If the keystore key is gone while a keyset file remains, opening throws `VaultKeyLostException`. A new key is not generated over an existing keyset.

Notifications of the jobs with vault files show a count ("3 / 12") and the reason of an error, never a file name; the dialogs name the file.

`VaultTraceBatch` cleans up after every 20 completed moves. A two-second timer starts with the first pending entry. A timer or prompt can flush pending entries early without resetting the file count. Closing the batch flushes any remaining entries, including on cancellation.

`VaultProvider` serves `content://<package>.vault/<token>` only for entries the unlocked vault screen has granted. `revokeAll` closes descriptors that are still open.

Backup is a ZIP written by `BackupJob` to a document URI the user picked (`ArchiveWriter`, `FORMAT_ZIP`). An optional password is passed to that writer. The archive starts with an empty `.ordo-vault/` directory (`backup/Restore.kt`, `BACKUP_VAULT_FOLDER`). Vault files are stored under that prefix, named by a running number (`.ordo-vault/1`); `.ordo-vault/index` (`BACKUP_VAULT_INDEX`) maps each number to the original path and is encrypted like every entry's content, since ZIP AES leaves entry names readable. The restore reads an index of up to 16 MiB; vault files that no longer fit into it are not written but reported as skipped. The vault is only written with a password, of at least 12 characters in `BackupFragment` (8 without the vault). Older backups name vault entries by their path; the restore check counts both. After the vault unlock prompt, `RestoreBackupJob` streams each vault entry into `VaultStore.add` under its original path (`vaultFileRestorePath`), encrypted with this device's key and never written to shared storage; a vault file with the same path and other content is kept and the restored one gets a "(restored)" name. Leaving the unlock prompt does not start a restore; restoring without vault files needs an explicit choice, and those vault files are then left out. `Android/data` and `Android/obb` are not written. A backup saved into a folder it is backing up leaves its own target out (`backupTargetPaths`). Files that cannot be opened are skipped. A file that fails while it is being read stops the backup. The target is not truncated while it still holds data. An unfinished ZIP is marked in preferences before it grows and deleted on the next start if it has no ZIP end record (`deleteUnfinishedBackup`).

`RestoreBackupJob` restores only an archive that `RestorePreviewJob` already checked. `restoreEntryPath` rejects absolute paths, backslashes, `.` and `..`, control characters and protected Android folders. `resolveRestoreFile` checks the canonical path stays under the storage root. `RestoreEntrySink` writes `.ordo-restore-*.part`, syncs, checks the path again, and moves onto the final name only when that name is absent. Existing files are not overwritten (`freeRestorePath`); a file is left out only when one with the same bytes is already there. The restore password stays in `BackupStatus.RestorePreview` until the user confirms or leaves.

Locking or replacing a vault session closes its viewers. Only the current session can submit a restore. Once accepted, the job continues through a lock or window change, including while queued. Ordo publishes the whole file before removing the vault copy and updates disabled pinned shortcuts to the actual restore path, including a new name chosen to avoid a conflict. Vault images bypass Coil caches. The secure details window shows coordinates locally without a Maps action. The video session publishes a generic title and filters artwork and embedded tags. The backup picker records whether vault access was authenticated and rejects a changed vault selection on return.

For a local picture, `VaultStore.add` collects the edit and its backup after copying the original bytes and before encrypting the entry details. Once the entry is synced, the job checks the source and its recipes again. It holds the name and edit locks while recording the move and deleting the picture and its recipes. Before deletion, the encrypted journal in the private no-backup directory records the source path and video flag. For edited pictures it also records the paths and hashes of the recipes, including private versions hidden by adjacent files. If the process stops between deletions, startup removes matching recipes only when the picture is still absent. Cleanup runs after 20 completed moves or two seconds from the first pending move, whichever comes first. It also runs before an error dialog and when the job ends. At startup Ordo retries unfinished batches, skips active moves and preserves entries for files that still exist at their original path. Ordinary permanent deletion keeps one batch per job.

## Credentials and crash reports

The FTP server migrates its password after verifying the encrypted copy with Android Keystore. Opening FTP settings or starting the server retries an unreadable password. Only a new password can trigger replacement of the FTP key. Background migration leaves the old password in place on failure and shows no message. If encryption of remote server credentials fails during an edit, Ordo warns and saves the list without secrets alongside the previous encrypted credentials. A legacy list holding the only copy of a password stays intact until migration succeeds. Credential screens and their dialogs use secure windows. Password copies carry Android’s sensitive clipboard flag.

Crash reports omit exception messages and retain only stack frames from ANR traces. Handling a report schedules its deletion. Disabling reports clears pending reports and stops collection in Ordo.

## On-device commands

```
CommandSheetFragment.submit
  CommandDesign.route          no model; refusal or an existing screen
  CommandDesign.decide         net designs, before the model when they can refuse
  CommandEngine.answer         one thread, LlamaEngine.generate
  CommandDesign.fix            word rules on the older designs
  CommandCheck.check           the model plan is not trusted
  CommandFiles                 preview; "show" is read-only
  CommandRunner.run            size and mtime checked again, then trash / copy / move
```

`CommandDesign.current` returns `Guarded`, the shipped design since 21.12.2026 (held by the safety gate `AiBenchGateTest`, see [AI-BENCHMARK.md](AI-BENCHMARK.md)). `Today`, `KR` and `Tuned` are debug overrides (`CommandDesign.select`). `Today` has no `route` and no `fix`. `Guarded` and `Tuned` decide through `CommandNetPlan`. The model file is downloaded and hash-checked by `CommandModel`. `LlamaEngine` reads the app-private copy. `CommandEngine` keeps that model loaded on a single thread named `ordo-llm` and frees it after an idle delay. `LlamaEngine` is not thread-safe except for `cancel`.

`CommandCheck` refuses an action outside move, copy, delete and organize. Delete still needs a delete word in the sentence. Protected folders stay protected. `CommandFiles.collect` reads only the top level of the source, and skips hidden names. `CommandFiles.show` walks below the sources, skips hidden names and `Android` except `Android/media`, and does not read a path whose canonical path is outside the storage root. `CommandRunner` skips a file whose size or mtime differs from the preview snapshot. Delete goes through `Trash.moveToTrashEntry`. The journal is what undo reverses.

## Analysis

File transfers release the shared name and edit locks while streaming data. Picture replacements reserve
their destination while the provider writes a part file. The final checks compare file keys, sizes and
modification times where available. In-place saves and recovery reserve the affected path.

`analysis/StorageAnalysis.scan` walks one volume with `java.io.File`. It does not enter `.OrdoTrash`. Unreadable directories are skipped. Progress is reported on a clock. Hidden files are kept in the scan and left out of the large-file, old-file and duplicate suggestions (`isHidden`). `systemTrashFiles` lists `.trash-storage` separately. `isJunkFolder` is the rule for offering an empty folder. It refuses the volume root, hidden folders, anything under `Android`, and the standard media folders.

`AnalysisActivity` / `AnalysisFragment` / `AnalysisViewModel` show that scan. The charts are `DonutView`, `StackedBarView` and `TreemapView`; the monthly growth chart is MPAndroidChart, set up in `AnalysisDashboard.kt` (`AnalysisChart.kt` holds shared chart helpers).

The Duplicates page and duplicate commands use the scan digest and size. `DuplicateSelection` serializes
competing duplicate operations. The worker checks every target and the first valid unselected keeper.
It compares current device and inode pairs because removable volumes may reassign inodes between reads.
A matching digest with only a ctime change during the read allows up to five additional full reads.
The worker requires one stable read, including for the temporary copy created by Undo.
Full reads run before `LinuxCopyMove.withNameLock`. After syncing any trash record the worker
compares device, inode, size, mtime and ctime under the lock. A changed stamp or unreliable mount
such as vfat or exFAT requires another full read before acquiring the lock. The edit store lock covers
the final edit check and the rename or deletion. Analysis omits edit files and their backups even without the picture.
Only unedited pictures can serve as duplicates. Other processes can still change a file between
the last check and the system call. `DuplicateFileJob` acts on individual
files and reports completed paths. The last row stays visible with zero duplicate savings until the next scan.
Both entry points rank personal folders ahead of app and messenger folders and put caches and thumbnails last. The oldest copy leads each tier. Quick selection excludes `Android/media`.
When cancellation interrupts publication, the writer still removes its own part. Rollback uses
non-interruptible name locking and preserves the interrupt flag. A failed trash move drops its record
only if a no-follow check confirms the payload is absent.
Small duplicate candidates are read to EOF. A length mismatch invalidates the scan digest.

`AnalysisFileJob` records each completed removal, failed path and actual trash entry. The view model updates
all lists on completion. `ScreenInFront` delivers Undo across activity changes. `UndoAnalysisFileJob`
restores the recorded trash entries for that result and checks the keeper and temporary copy
before publishing under the name lock. Permanent deletion clears playlist and other list entries.
Undo recreates only the file contents. `RunningJobs` tries to keep a marker until the result is shown.
A failed marker write is logged and cleanup continues. It allows a warning on restart without claiming a count
or offering the lost in-memory Undo. Empty folders must still be empty. Trash occupies
space until emptied. The large and last-modified lists omit shared chat backups. `InstalledApks` queries
PackageManager on the scan worker. Only APKs with an equal or newer installed version outside shared app
media and the APK backup folder contribute to safe cleanup, including when a file occurs in multiple lists.

## Invariants

- Do not delete a move source before the destination copy is complete and synced (moves fsync before the source is removed). If the source then cannot be deleted, remove the new copy.
- Do not open an existing user file under its final name for a replacing write. Write a part or temporary file and rename it over the target only when the write is complete. If that part file is gone, leave the target in place. A move whose source could not be deleted takes its copy back only when the target name was free before and the source is still there (`LinuxCopyMove.mayRemoveCopy`).
- Do not record a part-file path in `PartFileJournal` when that name already exists. Do not delete a journalled path that this process still has live, whose existence is unknown, or that is not a part-file name.
- Do not post a directory listing that stopped halfway through `newDirectoryStream`.
- Do not drop `PendingDeletes` until the job has finished, and do reload when it finishes so a failed delete reappears.
- Do not rename a file into `.OrdoTrash/files` before its `.info` file is synced. Do not restore from an info file that fails `parseInfo`.
- Do not move files out of `.trash-storage`.
- Do not let an external start keep path extras. Image, text, audio and video each have their own check above. A show-list intent carries a token, not the plan.
- Do not let `FileProvider` open a request path that `FileProviderConfinement` did not accept.
- Do not publish a vault entry before its content file has the final id. Do not write vault plaintext to disk.
- Do not restore a backup entry that fails `restoreEntryPath` or whose canonical file leaves the storage root. Do not overwrite an existing file.
- Do not run a model plan that `CommandCheck` has not accepted. Do not touch a file in `CommandRunner` whose size or mtime no longer matches the preview. "show" does not write.
