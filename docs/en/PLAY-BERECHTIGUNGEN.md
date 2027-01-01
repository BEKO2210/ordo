<sub>[Deutsch](../PLAY-BERECHTIGUNGEN.md) · [English](../en/PLAY-BERECHTIGUNGEN.md)</sub>

# Play permissions for Ordo

> Draft by Grok 4.7 (via Cursor), November 15, 2026. Spot-checked against the source: “All files access”
> (file managers are an allowed core purpose, a form is required) and foreground services (a description and a video per type;
> Google assigns data transfer to `dataSync`). Check all other statements against the source once more before submitting.

As of December 6, 2026. Package `com.beko2210.ordo`, `versionName` 1.0.3, `versionCode` 49 (`app/build.gradle`). The Google pages below were read on November 15, 2026; the manifest statements were checked on December 6, 2026 against the code and against the merged debug manifest.

Sources only from the source code of this worktree and from pages under `support.google.com/googleplay/android-developer` or `developer.android.com`. Where a statement is missing, it says **not checked**.

`llm/src/main/AndroidManifest.xml` is not present. `llm` and `ffmpeg` are Android library modules without a manifest of their own (`llm/build.gradle`, `ffmpeg/build.gradle`, `settings.gradle`). Permissions and components that only land in the merged manifest from AARs are listed below in section 1; the source is the debug manifest `merged-manifest-debug.xml` of December 6, 2026 (current code). A release build differs from it by libraries that are debug-only, above all LeakCanary (`debugImplementation` in `app/build.gradle`), and by `app/src/debug/AndroidManifest.xml`. In the app manifest, `com.google.firebase.provider.FirebaseInitProvider` is removed with `tools:node="remove"`.

Play Console shows the installation permissions from the manifest. The Data safety form asks separately what the app collects and shares. Both appear below.

Character limits of the form fields: **not checked**.

## 1. Inventory from `app/src/main/AndroidManifest.xml`

### Permissions

| Permission | Note in the manifest |
| --- | --- |
| `ACCESS_NETWORK_STATE` | — |
| `ACCESS_WIFI_STATE` | — |
| `FOREGROUND_SERVICE` | `tools:ignore="ForegroundServicesPolicy"` |
| `FOREGROUND_SERVICE_DATA_SYNC` | — |
| `FOREGROUND_SERVICE_MEDIA_PLAYBACK` | — |
| `FOREGROUND_SERVICE_SPECIAL_USE` | — |
| `INTERNET` | — |
| `MANAGE_EXTERNAL_STORAGE` | `tools:ignore="AllFilesAccessPolicy,ScopedStorage"` |
| `MODIFY_AUDIO_SETTINGS` | Comment in the manifest: `setPreferredMixerAttributes` for bit-perfect USB output (`player/output/HiResOutput.kt`). Normal permission, no prompt |
| `POST_NOTIFICATIONS` | — |
| `QUERY_ALL_PACKAGES` | `tools:ignore="PackageVisibilityPolicy,QueryAllPackagesPermission"` |
| `REQUEST_INSTALL_PACKAGES` | `tools:ignore="RequestInstallPackagesPolicy"` |
| `REQUEST_DELETE_PACKAGES` | — |
| `WAKE_LOCK` | — |
| `WRITE_EXTERNAL_STORAGE` | `android:maxSdkVersion="32"` |
| `com.android.launcher.permission.INSTALL_SHORTCUT` | — |
| `com.termux.permission.RUN_COMMAND` | Dangerous permission defined by Termux; requested only when a folder is opened in Termux |

Not in the app manifest: location (`ACCESS_FINE_LOCATION`, `ACCESS_COARSE_LOCATION`, `ACCESS_BACKGROUND_LOCATION`), photos/videos (`READ_MEDIA_IMAGES`, `READ_MEDIA_VIDEO`, `READ_MEDIA_AUDIO`), `READ_EXTERNAL_STORAGE` (debug build only, see libraries), USB permission, Bluetooth, camera, microphone, SMS, contacts, `USE_FULL_SCREEN_INTENT`, `SCHEDULE_EXACT_ALARM`, `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`. A local-network permission is not declared either. In `app/build.gradle` the comment says that `ACCESS_LOCAL_NETWORK` is not supported yet, and `targetSdk` stays 36.

### Permissions from libraries

In the merged debug manifest in addition, not in `app/src/main/AndroidManifest.xml`:

| Permission | From | What for |
| --- | --- | --- |
| `USE_BIOMETRIC` | `androidx.biometric:biometric:1.1.0` (`app/build.gradle`) | Vault and encrypted backup: Android checks fingerprint or screen lock (`vault/VaultFragment.kt`, `backup/BackupFragment.kt`). Ordo only learns the result |
| `USE_FINGERPRINT` | the same library | The same check on older devices |
| `com.beko2210.ordo.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` | `androidx.core:core-ktx:1.19.1`, protection level `signature` | Only non-exported receivers of the same app. Another app cannot use it |
| `moe.shizuku.manager.permission.API_V23` | `dev.rikka.shizuku:provider:13.1.5` | The Shizuku integration. Ordo does not request it from the user itself |
| `READ_EXTERNAL_STORAGE` | `leakcanary-android-core:2.14`, debug only | Library comment: save heap dumps. Not included in release; LeakCanary is `debugImplementation`. The app manifest does not declare it. `documents/OrdoDocumentsProvider.kt` checks it at runtime before Android 11 |

LeakCanary also declares `WRITE_EXTERNAL_STORAGE` and `POST_NOTIFICATIONS`. Those are already in the app manifest; the release build does not get them from LeakCanary.

`uses-feature`, all `android:required="false"`: `android.hardware.touchscreen`, `android.hardware.wifi`, `android.software.leanback`.

### Foreground services

| Component | `foregroundServiceType` | exported |
| --- | --- | --- |
| `me.zhanghai.android.files.filejob.FileJobService` | `dataSync` | Attribute missing, no `intent-filter` |
| `me.zhanghai.android.files.player.AudioPlaybackService` | `mediaPlayback` | `true`, `androidx.media3.session.MediaSessionService` |
| `me.zhanghai.android.files.viewer.video.background.VideoPlaybackService` | `mediaPlayback` | `false`, no `intent-filter` |
| `me.zhanghai.android.files.ftpserver.FtpServerService` | `specialUse` | Attribute missing, no `intent-filter` |
| `me.zhanghai.android.files.ftpserver.FtpServerTileService` | none | `true`, plus `android.permission.BIND_QUICK_SETTINGS_TILE` |
| `androidx.appcompat.app.AppLocalesMetadataHolderService` | none | `false` |

As a `specialUse` service, `FtpServerService` has `android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE` set (text below, with the service). `USE_FULL_SCREEN_INTENT` does not occur.

`startForeground` is called without a type argument: `ForegroundNotificationManager.kt` (`service.startForeground(id, notification)`) and `FtpServerNotification.kt` (`service.startForeground(NotificationIds.FTP_SERVER, notification)`). The type from the manifest then applies: `Service.startForeground(int, Notification)` passes `FOREGROUND_SERVICE_TYPE_MANIFEST` (source `android/app/Service.java`, SDK sources android-36.1). **Not checked** on a device.

### Exported components (`android:exported="true"`)

| Component | Filter |
| --- | --- |
| `home.HomeActivity` | `MAIN` / `LEANBACK_LAUNCHER` |
| `launcher.HomeAlias`, `launcher.MusicAlias`, `launcher.VideoAlias`, `launcher.ImagesAlias`, `launcher.TextAlias`, `launcher.PdfAlias` and, per color, `HomeTeal`, `MusicTeal`, `VideoTeal`, `ImagesTeal`, `TextTeal`, `PdfTeal`, `HomeGreen`, `MusicGreen`, `VideoGreen`, `ImagesGreen`, `TextGreen`, `PdfGreen`, `HomeAmber`, `MusicAmber`, `VideoAmber`, `ImagesAmber`, `TextAmber`, `PdfAmber`, `HomeRed`, `MusicRed`, `VideoRed`, `ImagesRed`, `TextRed`, `PdfRed`, `HomePink`, `MusicPink`, `VideoPink`, `ImagesPink`, `TextPink`, `PdfPink`, `HomeViolet`, `MusicViolet`, `VideoViolet`, `ImagesViolet`, `TextViolet`, `PdfViolet`, `HomeGraphite`, `MusicGraphite`, `VideoGraphite`, `ImagesGraphite`, `TextGraphite`, `PdfGraphite`, and per style `MusicInlay`, `VideoInlay`, `ImagesInlay`, `TextInlay`, `PdfInlay`, `MusicFold`, `VideoFold`, `ImagesFold`, `TextFold`, `PdfFold` and, per style and color, `MusicInlayTeal`, `VideoInlayTeal`, `ImagesInlayTeal`, `TextInlayTeal`, `PdfInlayTeal`, `MusicInlayGreen`, `VideoInlayGreen`, `ImagesInlayGreen`, `TextInlayGreen`, `PdfInlayGreen`, `MusicInlayAmber`, `VideoInlayAmber`, `ImagesInlayAmber`, `TextInlayAmber`, `PdfInlayAmber`, `MusicInlayRed`, `VideoInlayRed`, `ImagesInlayRed`, `TextInlayRed`, `PdfInlayRed`, `MusicInlayPink`, `VideoInlayPink`, `ImagesInlayPink`, `TextInlayPink`, `PdfInlayPink`, `MusicInlayViolet`, `VideoInlayViolet`, `ImagesInlayViolet`, `TextInlayViolet`, `PdfInlayViolet`, `MusicInlayGraphite`, `VideoInlayGraphite`, `ImagesInlayGraphite`, `TextInlayGraphite`, `PdfInlayGraphite`, `MusicFoldTeal`, `VideoFoldTeal`, `ImagesFoldTeal`, `TextFoldTeal`, `PdfFoldTeal`, `MusicFoldGreen`, `VideoFoldGreen`, `ImagesFoldGreen`, `TextFoldGreen`, `PdfFoldGreen`, `MusicFoldAmber`, `VideoFoldAmber`, `ImagesFoldAmber`, `TextFoldAmber`, `PdfFoldAmber`, `MusicFoldRed`, `VideoFoldRed`, `ImagesFoldRed`, `TextFoldRed`, `PdfFoldRed`, `MusicFoldPink`, `VideoFoldPink`, `ImagesFoldPink`, `TextFoldPink`, `PdfFoldPink`, `MusicFoldViolet`, `VideoFoldViolet`, `ImagesFoldViolet`, `TextFoldViolet`, `PdfFoldViolet`, `MusicFoldGraphite`, `VideoFoldGraphite`, `ImagesFoldGraphite`, `TextFoldGraphite`, `PdfFoldGraphite` (`activity-alias`) | `MAIN` / `LAUNCHER`. Only the chosen color is enabled. In the manifest `HomeAlias` is on; the other aliases are set with `android:enabled="false"` |
| `filelist.FileListActivity` | `VIEW` for folder MIME types and archives, `GET_CONTENT`, `OPEN_DOCUMENT`, `CREATE_DOCUMENT`, `me.zhanghai.android.files.intent.action.VIEW_DOWNLOADS`. Also `android:visibleToInstantApps="true"` |
| `filelist.OpenFileActivity` | `me.zhanghai.android.files.intent.action.OPEN_FILE` |
| `ftpserver.FtpServerActivity` | `me.zhanghai.android.files.intent.action.MANAGE_FTP_SERVER`, `android.service.quicksettings.action.QS_TILE_PREFERENCES` |
| `settings.SettingsActivity` | `APPLICATION_PREFERENCES` |
| `documents.OrdoDocumentsProvider` (provider, `${applicationId}.documents`) | `android.content.action.DOCUMENTS_PROVIDER`; `android:permission="android.permission.MANAGE_DOCUMENTS"`, so only the system document picker. Read only: bookmark folders on shared storage and, as a second location, up to 50 recently used files from anywhere on shared storage (`documents/OrdoDocumentsProvider.kt`, `documents/OrdoDocumentIds.kt`). Canonical paths, never `/data` or `Android/data|obb|media`, never the vault |
| `viewer.saveas.SaveAsActivity` | `VIEW` with `content` scheme, `SEND` |
| `viewer.text.TextEditorActivity` | `VIEW` for text and related MIME types. Foreign `content://` URIs stay URI-based; foreign file paths are rejected after canonical resolution if they lead into Ordo's internal or external app-specific directories. Saving writes to that same target only after the user action |
| `viewer.extract.ExtractActivity` | `VIEW` for the same 21 archive MIME types as the archive filters of `FileListActivity` |
| `viewer.image.ImageViewerActivity` | `VIEW` `image/*` |
| `viewer.audio.AudioPlayerActivity` | `VIEW` `audio/*` |
| `viewer.audio.MusicLauncherActivity` | no filter. Target of the music aliases; Ordo Music as its own entry |
| `gallery.ImagesLauncherActivity` | no filter. Target of the image aliases; Ordo Images as its own entry with its own task |
| `viewer.text.home.TextLauncherActivity` | not exported. Target of the text aliases; Ordo Text as its own entry with its own task |
| `viewer.video.VideoLauncherActivity` | no filter. Target of the video aliases; Ordo Video as its own entry |
| `player.AudioPlaybackService` | `androidx.media3.session.MediaSessionService`, type `mediaPlayback` |
| `player.OrdoMediaButtonReceiver` | `MEDIA_BUTTON`, so that headset and media buttons reach the player |
| `viewer.pdf.PdfViewerActivity` | `VIEW` `application/pdf` |
| `viewer.video.VideoPlayerActivity` | `VIEW` `video/*` (only `content://` with a read grant) |
| `ftpserver.FtpServerTileService` | `android.service.quicksettings.action.QS_TILE`, plus `android:permission="android.permission.BIND_QUICK_SETTINGS_TILE"` |
| `rikka.shizuku.ShizukuProvider` | no filter. `android:permission="android.permission.INTERACT_ACROSS_USERS_FULL"`. Ordo does not request this permission itself |

`exported="false"`: `home.OnboardingActivity`, `viewer.text.TextEditorInternalActivity`, `viewer.audio.MusicTagEditorActivity` (only paths from Ordo's own screens), `viewer.video.background.VideoPlaybackService`, `viewer.video.background.VideoSessionActivity` (the media notification brings the player task back), `AppLocalesMetadataHolderService`, `app.AppProvider`, `file.FileProvider` (`grantUriPermissions="true"`; accepts only exactly the address form that Ordo itself creates, and gives nothing out of Ordo's own private folders or out of `/proc`, not even to Ordo itself through an address from another app), `vault.VaultProvider` (`${applicationId}.vault`, `grantUriPermissions="true"`; serves only entries the unlocked vault has granted, decrypted in memory when read).

Many other activities, as well as `filejob.FileJobService`, `filejob.FileJobReceiver`, `ftpserver.FtpServerService` and `ftpserver.FtpServerReceiver`, do not set `exported` and have no `intent-filter`. The platform default for that is **not checked** (the manifest page about the default was not read on its own).

Exported from libraries, in the merged manifest, not in the app manifest. Included in release, except where noted as debug only:

| Component | Filter and protection |
| --- | --- |
| `androidx.media3.session.BluetoothValidationActivity` | `VIEW` for `content://media/internal/audio/media/` and `audio/*`, protected with `BLUETOOTH_PRIVILEGED`. From `media3-session:1.11.1`. Ordo does not request `BLUETOOTH_PRIVILEGED`; ordinary apps cannot start it. Library comment: transitional, until `minSdk` is 38, so that Bluetooth on API 36 and 37 recognizes the app as an audio app |
| `androidx.profileinstaller.ProfileInstallReceiver` | `INSTALL_PROFILE`, `SKIP_FILE`, `SAVE_PROFILE`, `BENCHMARK_OPERATION`, protected with `DUMP`. From `androidx.profileinstaller` (via AndroidX Startup). Only the shell or the system have `DUMP` |

Not exported, in the merged debug manifest of December 6, 2026 (`merged-manifest-debug.xml`), not in the app manifest: `androidx.startup.InitializationProvider` (`exported="false"`, authority `com.beko2210.ordo.androidx-startup`). Initializers in it: EmojiCompat, ProcessLifecycle, ProfileInstaller, `okhttp3` PlatformInitializer. The libraries are release dependencies, not LeakCanary. A release manifest was not produced here.

Debug build only:

- `ai.DebugAiActivity`, exported, protected with `DUMP` (`app/src/debug/AndroidManifest.xml`). For `e2e/ai-show.sh`, adb only. Also not exported: `ui.MidwordWatchProvider`, `app.StrictModeProvider`.
- LeakCanary: `leakcanary.internal.activity.LeakActivity` and the alias `LeakLauncherActivity` are exported. `RequestPermissionActivity` and `NotificationReceiver` do not set `exported`. The providers `LeakCanaryFileProvider`, `MainProcessAppWatcherInstaller` and `PlumberInstaller` are not exported. All of that is absent from release.

### `<queries>`

The app manifest has a `<queries>` with nine packages: `com.google.android.apps.docs`, `com.microsoft.skydrive`, `com.dropbox.android`, `com.nextcloud.client`, `com.owncloud.android`, `mega.privacy.android.app`, `com.pcloud.pcloud`, `me.proton.android.drive`, `com.box.android`. The “Cloud” tile on the home screen opens exactly these apps with it (`home/CloudAppsSheet.kt`). The app list still uses `QUERY_ALL_PACKAGES`, see section 5.

### Other attributes

- `android:requestLegacyExternalStorage="true"`
- `android:requestRawExternalStorageAccess="true"`
- `android:usesCleartextTraffic="true"` and `res/xml/netework_security_config.xml`: `cleartextTrafficPermitted="true"`, trust anchors `system` and `user`
- `android:allowBackup="true"`. `res/xml/backup_rules.xml` and `res/xml/data_extraction_rules.xml` exclude `sharedpref`, `file`, `database` and `external` from cloud backup and device transfer. Whether that excludes every backup is **not checked**
- `android:enableOnBackInvokedCallback="true"`

## 2. Target API

`minSdk` 24, `targetSdk` 36, `compileSdk` 37 (`app/build.gradle`). `llm` has `compileSdk` 37 and `minSdk` 24, no `targetSdk` of its own in the `llm/build.gradle` that was read. `ffmpeg` has `minSdk` 24 (`ffmpeg/build.gradle`).

Read on November 15, 2026: [Meet Google Play's target API level requirement](https://developer.android.com/google/play/requirements/target-sdk). From August 31, 2026, new apps and updates for phone/tablet must target Android 16 (API 36) or higher. Wear OS and Android Automotive: API 35. Android TV and Android XR: API 34. An extension until November 1, 2026 was planned. The same deadline is stated in [Target API level requirements for Google Play apps](https://support.google.com/googleplay/android-developer/answer/11926878). Whether the extension was still open on November 15, 2026 is no longer stated clearly by that page. The uploaded build already names API 36.

The manifest has `LEANBACK_LAUNCHER` and `android:banner`. Whether the app is listed in Play Console as an Android TV app is **not checked**.

## 3. 16 KB pages

Read on November 15, 2026: [Support 16 KB page sizes](https://developer.android.com/guide/practices/page-sizes). Apps targeting Android 15 (API 35) or higher must support 16 KB pages on 64-bit devices. From February 1, 2027, updates without this support cannot be published. NDK r28 and higher produces 16 KB ELF alignment by default. Prebuilt libraries must each match. `useLegacyPackaging true` packs native libraries compressed. On that page this is the alternative when the zip alignment of the uncompressed `.so` is wrong. AGP 8.5.1 or higher aligns uncompressed libraries to 16 KB.

In the repo: AGP `com.android.tools.build:gradle:9.4.1` (`build.gradle`). Modules: `app`, `llm`, `ffmpeg` (`settings.gradle`). NDK `30.0.16248370` in `app/build.gradle` and `llm/build.gradle`. `packagingOptions.jniLibs.useLegacyPackaging true` in `app/build.gradle`. Own libraries: `app/CMakeLists.txt` (`hiddenapi`, `syscall`), `llm/src/main/cpp/CMakeLists.txt` (llama.cpp, only `arm64-v8a` and `x86_64`), `ffmpegJNI` (`ffmpeg`, loaded in `ffmpeg/src/main/java/androidx/media3/decoder/ffmpeg/FfmpegLibrary.java`) and `libordo_df.so` (DeepFilterNet, `app/build.gradle`, loaded in `viewer/video/sound/DialogIsolation.kt`, only `arm64-v8a` and `x86_64`). `llm/src/main/cpp/CMakeLists.txt` sets `-Wl,-z,max-page-size=16384` for `libordo_llm.so`; NDK 30 does that anyway, and the flag keeps it even with another NDK. Dependencies with native code, visible in Gradle, not inspected: `me.zhanghai.android.libarchive:library:1.1.7`, `me.zhanghai.android.libselinux:library:2.1.1`.

Check on the built package: `utils/check-16k.sh <apk|aab>` (needs the NDK and build-tools, for example on pop-os). It checks every `lib/arm64-v8a/*.so` with `llvm-readelf -l` (each `LOAD` segment at least `0x4000`) and, for an APK, the zip alignment with `zipalign -c -P 16 -v 4`. Measured on November 15, 2026 on pop-os, `app-beta.apk` from branch `build/16k-pages`: five libraries (`libarchive-jni`, `libhiddenapi`, `libordo_llm`, `libselinux-jni`, `libsyscall`) have `LOAD align 0x4000`, all packed compressed, result `16 KB: OK`. This measurement predates `ffmpegJNI` and `libordo_df.so`; those two are not in it and were not remeasured here. Cross-check: the script reports a test `.so` linked with `max-page-size=4096` as `FAIL`. An AAB (`bundleRelease`) and the release signature are **not checked**.

## 4. `MANAGE_EXTERNAL_STORAGE` (All files access)

**(a)** Read on November 15, 2026: [Use of All files access](https://support.google.com/googleplay/android-developer/answer/10467955) and [Permissions and APIs that Access Sensitive Information](https://support.google.com/googleplay/android-developer/answer/16558241). For apps targeting API 30 or higher, `MANAGE_EXTERNAL_STORAGE` is permitted only if the Storage Access Framework or MediaStore cannot carry the core function. File managers are a named permitted purpose: accessing, editing and managing files and folders outside the app's own storage. The core function must appear in the store description. Without an approved form in Play Console the app can be removed. The app must send the user to the system “All files access” screen. The same requirement is stated on the Sensitive Information page.

**(b)** The permission is in the manifest. `Environment.isExternalStorageManager()` is checked in `home/OnboardingActivity.kt`, `home/HomeFragment.kt`, `filelist/FileListFragment.kt`, `viewer/audio/MusicLauncherActivity.kt`, `viewer/video/VideoLauncherActivity.kt` and `documents/OrdoDocumentsProvider.kt`. `util/EnvironmentExtensions.kt` opens the system screen via `Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION`. `provider/linux/LinuxPath.kt` describes that `MANAGE_EXTERNAL_STORAGE` grants access to the volumes. `storage/DocumentTree.kt` comments that all volumes are used with it when the platform provides that. `WRITE_EXTERNAL_STORAGE` applies only up to API 32.

**(c)** Paste text:

```
Ordo is a file manager. Its core function is to list, open, copy, move, rename, and delete files and folders on shared storage, including directories outside the app's own folder. The Storage Access Framework and MediaStore cannot replace that, because the user manages whole directories rather than picking one document at a time. The app checks Environment.isExternalStorageManager() and sends the user to the system All files access screen. The user can refuse. The app does not grant this access to other apps.
```

**(d)** Rejection risk: high if the store description does not name the file manager as the core, or if the justification sounds like SAF. If Google rejects it, remove `MANAGE_EXTERNAL_STORAGE`, `requestLegacyExternalStorage` and `requestRawExternalStorageAccess` and work only through the document tree or the system picker. Arbitrary folders and the direct path access that `LinuxPath` ties to this grant would then be missing. `WRITE_EXTERNAL_STORAGE` (max. API 32) is a separate, older permission. The All files page that was read says it does not apply to `READ_EXTERNAL_STORAGE`. A statement of its own about `WRITE_EXTERNAL_STORAGE` with `maxSdkVersion` 32 is not there.

## 5. `QUERY_ALL_PACKAGES`

**(a)** Read on November 15, 2026: [Use of the broad package (App) visibility permission](https://support.google.com/googleplay/android-developer/answer/10158779) and the package-visibility section in [16558241](https://support.google.com/googleplay/android-developer/answer/16558241). The list of installed apps counts as personal data. `QUERY_ALL_PACKAGES` takes effect from target API 30 on Android 11 and is permitted only if the core function must see every installed app. Named purposes: device search, antivirus, file managers, browsers. A narrower `<queries>` declaration is to be used if it is enough. The list must not be sold and must not be shared for advertising or analytics. Declaration in Play Console.

**(b)** `<queries>` names only the nine cloud apps from section 1. That does not show every app installed later. Calls to `getInstalledApplications(0)`:

- `apps/AppsViewModel.kt`: list of apps, name, version, APK paths, optionally system apps, copying the APKs to `Download/Ordo APKs`
- `home/HomeRepository.kt`: count of non-system apps on the home screen
- `fileproperties/permission/PrincipalListLiveData.kt`: mapping of UID to app names in the file permissions

`terminal/Terminal.kt` checks the fixed package `com.termux` and uses `queryIntentActivities` to look for an activity whose name ends in `.TermHere`. Without a match it falls back to `jackpal.androidterm` for the existing error message. These are targeted lookups; `<queries>` names `com.termux`, while `QUERY_ALL_PACKAGES` stays for the app manager. `coil/AppIconPackageNameFetcherFactory.kt` loads icons through `getApplicationInfo` with `MATCH_UNINSTALLED_PACKAGES`.

**(c)** Paste text:

```
Ordo is a file manager. It lists installed apps on the device so the user can see each app's APK files, copy those APKs to Download/Ordo APKs, and see which app owns a file in the permissions screen. The home screen shows a count of non-system apps. A finite <queries> list cannot show apps the user installed later. The inventory stays on the device. Ordo has no ads and no analytics SDK, and this list is not sold or sent to the developer.
```

**(d)** Rejection risk: medium. The policy allows file managers, but requires that the broad visibility is core to the app. If Google treats only file access as the core, remove the permission. The app list, the count and the UID names then fall back to what Android still returns without the permission (on API 30+ essentially the app itself and a few visible packages; the exact remainder is **not checked**). APK files the user opens in the file system go through `getPackageArchiveInfo` (`compat/PackageManagerCompat.kt`) and do not need this permission. For the terminal, a `<queries>` entry for `ACTION_SEND` or the fixed package `jackpal.androidterm` is enough.

## 6. `REQUEST_INSTALL_PACKAGES`

**(a)** Read on November 15, 2026, section “Request Install Packages Permission” in [16558241](https://support.google.com/googleplay/android-developer/answer/16558241). The permission is limited to the core function: sending or receiving packages and enabling an installation the user started. File sharing, transfer or management is a named permitted purpose. Self-updates, silent installation and bundled APKs are not permitted, except for device management. From Android 8, `Intent.ACTION_INSTALL_PACKAGE` needs this permission. Every installation must be started by the user. Declaration in Play Console. A help page of its own only for this permission was not retrieved.

**(b)** `util/IntentExtensions.kt` builds `ACTION_INSTALL_PACKAGE` for the APK MIME type. `filelist/FileListFragment.kt` (`installApk`) starts that when the user opens an APK. If the file is inside an archive, `filejob/FileJobs.kt` (`InstallApkJob`) takes over and opens the same intent after the file has been copied out. The same function is started by the exported `filelist.OpenFileActivity` (`filelist/OpenFileActivity.kt`): for shortcuts on the home screen and for any app that sends the intent. The file must be on shared storage. If the setting is “Install”, Ordo does not ask again itself; the system installer still asks. The intent goes to the system installer. In addition, `provider/linux/LinuxPath.kt` checks the app op `REQUEST_INSTALL_PACKAGES`: only with this grant is access to other packages' `Android/obb` considered allowed. That is platform behavior the code comments on, not a second installation.

**(c)** Paste text:

```
Ordo is a file manager. When the user opens an APK in the file list, or opens an APK shortcut, Ordo hands that file to the system package installer with ACTION_INSTALL_PACKAGE. The same screen also answers the open-file intent from another app, and only for a file on shared storage. If the user set the default to install, Ordo does not ask again itself. Ordo does not install, update, or bundle packages by itself. On Android 11 and later the same user grant is what lets a file manager read Android/obb directories other than its own. Installation still requires the user to confirm in the system installer.
```

**(d)** Rejection risk: medium. If Google does not accept installation as part of the file manager, remove the permission and `createInstallPackageIntent`. APKs can then no longer be installed from Ordo. `LinuxPath` would then no longer allow other apps' `Android/obb` through this app op. Only Ordo's own OBB directory would remain, via the path comparison.

## 7. Foreground services, types `dataSync`, `mediaPlayback` and `specialUse`

**(a)** Read on November 15, 2026:

- [Understanding foreground service and full-screen intent requirements](https://support.google.com/googleplay/android-developer/answer/13392821). From Android 14, declare the type and the matching permission. Apps targeting Android 14 or higher enter the types on the App content page: description, impact if the system defers or interrupts the task, a video that shows the user action. `TYPE_SPECIAL_USE` only in limited cases, when no defined type fits. All types are reviewed. The table on that page includes, among others, `TYPE_DATA_SYNC` for user-started backup, upload and download, and local import/export. `specialUse` is not in that table. Ordo does not use `USE_FULL_SCREEN_INTENT`.
- [Foreground service types](https://developer.android.com/develop/background-work/services/fgs/service-types). `dataSync` describes data transfer, including backup and restore, import and export, “Local file processing” and transfer over a network. `specialUse` applies only to cases that no other type covers. `specialUse` needs `FOREGROUND_SERVICE_SPECIAL_USE` and `PROPERTY_SPECIAL_USE_FGS_SUBTYPE`. Play Console checks this text. The same requirement to declare the types in Play Console is stated there for targets of Android 14 or higher.
- [Foreground service timeouts](https://developer.android.com/develop/background-work/services/fgs/timeout). For apps targeting Android 15 (API 35) or higher, `dataSync` and `mediaProcessing` together may run for 6 hours in 24 hours while the app is in the background. Then `onTimeout`. When the app comes to the foreground, the counter starts over. That page does not name `specialUse` as affected by this limit.

Ordo declares `dataSync` for `FileJobService`, `mediaPlayback` for `AudioPlaybackService` and `VideoPlaybackService`, and `specialUse` for `FtpServerService`, plus `FOREGROUND_SERVICE` and the three type-specific permissions. `DocsConsistencyTest` checks that each type has its permission and is stated correctly here. The tile service is a Quick Settings tile without `foregroundServiceType`.

### `AudioPlaybackService`

The user starts playback by tapping an audio file. Media3 keeps the player and the session in the service, shows the standard media notification and provides lock-screen and headset controls. Closing the player view does not stop the music. Queue, track position and playback position are saved for media-button resume. There is no start from `BOOT_COMPLETED`.

Play Console text:

```
The user starts music playback by tapping an audio file in Ordo. AudioPlaybackService keeps that user-selected track playing when the player screen is closed and provides the standard Android media notification, lock-screen controls, and headset buttons. The service stops being foreground playback when Media3 no longer considers playback ongoing.
```

Impact of an interruption:

```
If the system stops the service, playback stops. The saved queue and position let the user resume it with a media button or by opening the player again.
```

### `VideoPlaybackService`

Only when the user chooses “Keep playing in the background: Sound only” in Ordo Video's settings (default: Off). The sound of a video the user opened then keeps playing with the screen off or another app in front; the picture track is off. The service only hosts the open video player's Media3 session and shows the standard media notification with lock-screen controls. Closing the player stops it. There is no start from `BOOT_COMPLETED`.

Play Console text:

```
Only when the user turns on "Keep playing in the background: Sound only" in Ordo Video's settings (off by default). The sound of a video the user opened keeps playing with the screen off or another app in front, with the standard Android media notification and lock-screen controls. Closing the player stops it.
```

Impact of an interruption:

```
If the system stops the service, the video's sound stops. Its position is saved, so opening the video again offers to continue there.
```

### `FileJobService`

**(b)** `filejob/FileJobService.kt` holds running file jobs and shows them through `ForegroundNotificationManager`. Jobs in `FileJobs.kt`: copy, move, delete, pack and unpack an archive, backup and restore, vault, trash, install APK. A file does not replace a folder of the same name. The user starts all of them in the app; there is no start from `BOOT_COMPLETED` or from a schedule. Type `dataSync`. From Android 15 the system calls `onTimeout(int, int)` after 6 hours in the background; the service then shows the notification “Task stopped” and calls `stopSelf()`, and `onDestroy` cancels the running jobs. A stopped backup or restore shows “Backup not finished” or “Restore stopped” in Ordo, with the same notice, not the home screen.

**(c)** Use case in the form: `TYPE_DATA_SYNC`, “Local processing: Other”. Paste text, description:

```
FileJobService runs a file operation the user started in Ordo: copy, move, delete, archive, backup or restore, also to or from a network folder the user added. A notification shows the progress until the operation finishes or the user cancels it.
```

Impact if the system defers or stops it:

```
If the system defers or stops the service, the operation does not finish. Files already written stay as they are. The user has to start the operation again.
```

### `FtpServerService`

**(b)** `ftpserver/FtpServerService.kt`: `START_NOT_STICKY`, Wi-Fi lock, notification with the address (`FtpServerNotification`, text from `FtpServerUrl.getUrl()`) and a stop action. The subtype text in the manifest says the user expects the server to run for days until the user stops it. In the code the server ends when the service is destroyed or the stop action runs, and it does not start again by itself after a process kill. A runtime of several days has not been measured.

**(c)** Paste text, description:

```
The user starts an FTP server in Ordo to serve files from the device on the local network until the user stops it. The notification shows the server address and a stop action. dataSync cannot stay running for the whole time the user left the server on, because of the 6-hour background limit for apps targeting Android 15 or higher. The service therefore declares specialUse.
```

Impact:

```
If the system defers or stops the service, other devices cannot reach the files until the user starts the FTP server again.
```

specialUse: decision of November 15, 2026: `FileJobService` uses `dataSync` because Android and Play assign copying, backup, import/export and network transfer to exactly that type, and `specialUse` applies only when no type fits; the 6 hours count only in the background and start over as soon as Ordo is in the foreground. `FtpServerService` stays `specialUse`: the server waits until the user stops it, even without a transfer, and `dataSync` would stop it after 6 hours in the background. The justification for Play Console is the paste text for `FtpServerService` above; the manifest has `PROPERTY_SPECIAL_USE_FGS_SUBTYPE` for that.

**(d)** `FileJobService`: rejection risk low; the use case is in the Play table under `TYPE_DATA_SYNC`. Consequence: a job that, from Android 15, runs in the background for more than 6 hours a day is canceled; Ordo reports that with a notification, and the user starts it again. `FtpServerService`: rejection risk high, because Play names `specialUse` only for cases that no defined type covers. If Google rejects it, switch to `dataSync` (as with `FileJobService`); the FTP server would then run for at most 6 hours a day in the background.

The form requires one video per type. Belkis records it. Content according to the Play page: the user action that starts the service. For file jobs, start a copy or a move and show the notification. For music, tap an audio file and show background playback and the media notification. For the FTP server, start the server and show the notification with the address and stop.

## 8. `POST_NOTIFICATIONS`

**(a)** Read on November 15, 2026: [Notification runtime permission](https://developer.android.com/develop/ui/compose/notifications/notification-permission). From Android 13, `POST_NOTIFICATIONS` is a runtime permission for notifications that are not exempt, including foreground services. The page also says: the permission is not required to start a foreground service, but the notification is. On the Play pages that were read (All files, Package visibility, Install packages, Foreground services, Sensitive permissions) there is no declaration form of its own for `POST_NOTIFICATIONS`.

**(b)** Manifest. `filelist/FileListFragment.kt` (`ensureNotificationPermission`) requests the permission from API 33, with the rationale dialog `ShowRequestNotificationPermissionRationaleDialogFragment`. It is used for the notifications of `FileJobService` and `FtpServerService`. The model download also sets `DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED` (`ai/CommandModel.kt`). That is the system download notification.

**(c)** No Play paste text. The foreground notifications belong in the declarations from section 7.

**(d)** If the permission is missing or the user denies it, Android does not show the notifications. The services stay bound in the manifest to a visible notification. Removing the permission makes running jobs less visible. A Play rejection only because of this permission is not described on the pages that were read.

## 9. Location, media, USB, network

**Location.** No location permission in the manifest. The Sensitive Information page describes location declarations only for target API 37 and for `ACCESS_FINE_LOCATION`. Ordo targets 36 and does not request the permission. Nothing is to be entered for this permission declaration as long as the manifest stays like this. Address lookup is a different question, see section 12.

**Photos and videos.** The same page: `READ_MEDIA_IMAGES` and `READ_MEDIA_VIDEO` from target API 33 only with a declaration, if the photo picker is not enough. Ordo does not declare these permissions. `ImageViewerActivity` opens images via `VIEW` `image/*`.

**USB.** No USB permission and no `uses-feature` for USB host. `backup/BackupFragment.kt` reads `UsbManager` to tell mass-storage devices apart from the SD card, and writes the backup through the system file picker (“The system file picker is the one way to write to USB drives and cloud apps alike”). No Play declaration from the pages that were read.

**Local Network.** In [16558241](https://support.google.com/googleplay/android-developer/answer/16558241), read on November 15, 2026, it says: the local-network permission is limited to the core function when device-chooser dialogs are not enough, and apps targeting Android 17 (API 37) or higher must declare it in Play Console. Ordo does not declare it and targets 36. Whether Android 16 (API 36) already cuts off access to the local network at runtime is, beyond the Gradle comment, **not checked**.

**Network permissions that are in the manifest.**

- `INTERNET`: normal permission. Used for the FTP server, FTP/SFTP/SMB/WebDAV clients (OkHttp in `provider/webdav`, SSHJ, SMBJ, commons-net, jCIFS in `app/build.gradle`), the SMB search on the device's own subnet (`storage/LanSmbServerListLiveData.kt`), “Play on a TV” (`player/cast/`), the optional AI model download (`ai/CommandModel.kt`) and the optional download of the speech model for “Dialogue isolation plus” (`viewer/video/sound/DialogModel.kt`). Rate and feedback open Play and GitHub through another app (`about/RateOrdo.kt`); Ordo itself does not connect there. No Play declaration of its own on the pages that were read.
- `ACCESS_NETWORK_STATE`: `ftpserver/FtpServerUrl.kt` watches `ConnectivityManager` in order to update the FTP address that is shown. `viewer/video/network/VideoNetworkPlayback.kt` registers the same callback in order to resume the connection for a network video.
- `ACCESS_WIFI_STATE`: `util/InetAddressExtensions.kt` reads `wifiManager.connectionInfo.ipAddress` and builds the local IPv4 address from it. The FTP URL and the SMB search on the subnet need it. The SSID is not read, and neither is the MAC address. A Wi-Fi lock (`WIFI_MODE_FULL_HIGH_PERF`) is held by `util/WakeWifiLock.kt` for `FtpServerService` and `filejob/FileJobService.kt`, by Media3 via `setWakeMode` in `player/AudioPlaybackService.kt` and `viewer/video/VideoPlayerActivity.kt`, and by `player/cast/CastManager.kt` and `viewer/video/cast/VideoCastSession.kt`.
- `WAKE_LOCK`: the partial wake locks in the same places, not only the FTP server's Wi-Fi lock. No requirement to declare it on the pages that were read.
- `MODIFY_AUDIO_SETTINGS`: normal permission, no prompt. `player/output/HiResOutput.kt` calls `AudioManager.setPreferredMixerAttributes` so that the music can go bit-perfect to a USB device. No Play declaration of its own on the pages that were read.

`android:usesCleartextTraffic="true"` allows unencrypted FTP and HTTP. That is relevant for Data safety if transfers count as collected there (section 12). It is not a permission declaration.

## 10. Other manifest permissions

**`REQUEST_DELETE_PACKAGES`.** `apps/AppsFragment.kt` starts `Intent.ACTION_UNINSTALL_PACKAGE` for a package from the app list. No declaration of its own on the Play pages that were read. If Google objects to the permission, remove the uninstall intent. The user can still uninstall the app in the system settings.

**`WRITE_EXTERNAL_STORAGE` (max. API 32).** Only up to Android 12L. From API 33 it no longer counts. No separate declaration found on the All files page. Removing it would change write access on devices before API 33. The exact behavior without the permission is **not checked**.

**`INSTALL_SHORTCUT`.** `filelist/FileListFragment.kt` calls `ShortcutManagerCompat.requestPinShortcut`. The old launcher permission stays in the manifest. No Play declaration on the pages that were read. If it counts as unused, it can leave the manifest. Whether `requestPinShortcut` works without it from API 26 on is **not checked**.

**`FOREGROUND_SERVICE`.** Belongs to section 7. On the Android page it is the general foreground-service permission alongside the type-specific one.

**`com.termux.permission.RUN_COMMAND`.** Termux defines this permission as dangerous. Ordo declares it and asks for it only when the user runs “Open in terminal” with Termux. `filelist/FileListFragment.kt` checks the grant on every start, shows the reason or the way to the app settings if needed, and then starts the explicit `com.termux.RUN_COMMAND` service. `terminal/Terminal.kt` passes `/data/data/com.termux/files/usr/bin/login`, the chosen folder as the working directory and a mutable result `PendingIntent`; the fragment waits 1.5 seconds for an immediate plugin error and, when external commands are blocked or storage access is missing, shows the setup command to copy before it brings Termux to the front. TermHere does not use this permission.

## 11. What does not have to be declared, because it is not in the manifest

Photos/videos, location, SMS, call log, body sensors, Health Connect, VPN, exact alarm, full-screen intent, accessibility: described in [16558241](https://support.google.com/googleplay/android-developer/answer/16558241), not present in the Ordo manifest. Enter nothing.

`visibleToInstantApps` on `FileListActivity`: an instant-apps requirement in Play Console is **not checked**.

## 12. Data safety

Basis, read on November 15, 2026: [Provide information for Google Play's Data safety section](https://support.google.com/googleplay/android-developer/answer/10787469) and [User Data](https://support.google.com/googleplay/android-developer/answer/10144311). Every app needs the form, even if it collects nothing, plus a link to the privacy policy. “Collected” means: data leaves the device, including through libraries. Processing only on the device is not to be declared. “Shared” means: collected data to a third party, including directly to another app on the device. An action the user starts and expects does not count as sharing. The FAQ also says: if the user uploads data to their own drive or cloud account and the app itself does not collect it, that is not collection. End-to-end encryption, where the developer cannot read the data either, is not collection.

The FAQ heading “How should I treat the collection and use of IP addresses?” is on the page. The answer text was not included in the content that was retrieved. Whether the IP address on the model download is to be declared as “Device or other IDs” is therefore **not checked**.

Account deletion: [Understanding Google Play’s app account deletion requirements](https://support.google.com/googleplay/android-developer/answer/13327111). The additional questions in the Data safety form apply to everyone. A deletion path in the app and on the web is required only if the app creates accounts.

### What the code does

No hits in `*.kt`, `*.java` and `*.gradle` for `Firebase`, `Crashlytics`, `AccountManager`, `GoogleSignIn`, `signIn`, `createUser`. No Gradle dependency with `analytics`, `crashlytics`, `sentry`, `bugsnag` or `mixpanel`. The Firebase init provider is removed. There is no telemetry URL of Ordo's own in the app code. Fixed `https` targets in executable code: the AI model download, the download for “Dialogue isolation plus”, the Play page and the GitHub issue in `about/RateOrdo.kt`, the GitHub links in `about/AboutFragment.kt`. License URLs appear as links in the locally generated HTML of the license display (`ui/LicensesDialogExtensions.kt`, `loadDataWithBaseURL(null, …)`, `target="_blank"`). A tap opens another app (`onCreateWindow` returns `false`, `startActivitySafe` with `ACTION_VIEW`). The WebView does not load the other page. `res/raw/licenses.xml` contains no `href`. The license texts come as plain text (`License.getSummaryText`). `app/SystemServices.kt` creates `okHttpClient`; it is used by the WebDAV client (`provider/webdav/client/Client.kt`), not by the license display. The legal text in `res/values/legal.xml` is text, not a call. “Play on a TV” has no fixed `https` target: the search on Wi-Fi starts when the user opens the chooser; TLS and the file over HTTP on the phone start only after the user has chosen a TV.

| Process | Where | In the code |
| --- | --- | --- |
| Read and change files | Device | File list, no transfer to an Ordo server found |
| Installed apps | Device | `PackageManager`, section 5. No sending found |
| Wi-Fi IP for the FTP URL | Shown in the notification | `InetAddressExtensions.kt`. No sending to a developer server |
| FTP server | other devices on the network that the user contacts | `FtpServerService`. The user starts it |
| FTP, SFTP, SMB, WebDAV client | servers whose address the user enters | Modules under `provider/`, libraries in `app/build.gradle` |
| Share / open with | another app on the device | `ACTION_SEND` and `ACTION_VIEW` |
| Backup to USB or to a cloud app | target the user chooses in the system picker | `backup/BackupFragment.kt`. The other app transfers |
| Model download | `https://huggingface.co/unsloth/Qwen3.5-4B-GGUF/resolve/e87f176479d0855a907a41277aca2f8ee7a09523/Qwen3.5-4B-Q4_0.gguf` | `ai/CommandModel.kt`, only after `startDownload`. `DownloadManager` into the app's own external-files folder `models`, then a copy to `noBackupFilesDir/command-model` and a SHA-256 check of that copy; only that copy is loaded. Size in the code: 2 583 221 408 bytes. The run that follows uses `llm` (`LlamaEngine`) on the device |
| Image AI models | `https://huggingface.co/Beko2210/ordo-models/resolve/65f23e73768d07624c2ff65827fa5c7db0123ff3/<folder>/<file>.onnx`, seven files | `editor/image/ai/ImageAiModel.kt`, only after confirmation in the download dialog of the “AI” tool (`ImageAiModels.startDownload`). `DownloadManager` into the app's own external-files folder `models`, then a copy to `noBackupFilesDir/image-ai-models` and a SHA-256 check of that copy; only that copy is loaded. Sizes in the code: 2 452 346 to 183 123 818 bytes. The run uses ONNX Runtime on the device; pictures do not leave it |
| Dialogue isolation plus | `https://github.com/Rikorose/DeepFilterNet/raw/7b14b895fe7fc42cab72b4a4c1e49c982bd6404b/models/DeepFilterNet3_onnx.tar.gz` | `viewer/video/sound/DialogModel.kt`, only after “Load” and the confirmation (`VideoSoundSheet.confirmDownload` → `VideoSoundEngine.downloadIsolationModel`, the only caller of `DialogModel.download`). `HttpURLConnection`, file under `filesDir/models`. SHA-256 check locally. Size in the code: 7 983 136 bytes |
| Play on a TV | TV on the device's own Wi-Fi, no developer server | Two steps, text below. Search: the user opens “Play on a TV”, `CastChooserSheet.onStart` calls `CastDiscovery.start()` (the only caller), mDNS `_googlecast._tcp`. TLS port 8009 and the local HTTP server only after the choice, only for that TV's IP. Music: file and cover, plus title, artist, album and track number. Video: file and subtitles, plus title. Volume, when the user changes it. No further files |
| SMB search | addresses on the device's own subnet | `storage/LanSmbServerListLiveData.kt`, when the user opens the search. No file contents |
| Rate, share, feedback | Play, share dialog, `https://github.com/BEKO2210/ordo/issues/new` | `about/RateOrdo.kt`. The issue address contains version, manufacturer, model and Android version. The browser or the store app transfers |
| Android backup | excluded | `backup_rules.xml`, `data_extraction_rules.xml` |
| Play's own crash reports and install counts | not in the app code | `legal.xml` claims that Google provides aggregated figures if the user allows that in Android. An SDK for that is not included. Whether the form requires Play vitals is **not checked** |

`res/values/legal.xml`, `res/values-de/legal.xml`, `res/values-zh-rCN/legal.xml` and `res/values-zh-rTW/legal.xml` say the same thing: the AI commands are off until the user sets them up, and Hugging Face sees the IP address while that happens. The same texts name “Play on a TV” in two steps, the GitHub download for “Dialogue isolation plus” only after “Load” and confirmation, and the details in the feedback. That is the in-app text, not a measurement of the HTTP traffic. Which headers `DownloadManager` sends is **not checked**. `CommandModel.startDownload` sets the title “Ordo KI”, the network type and the target path, no account, no advertising ID and no `User-Agent`. `DialogModel.fetch` sets the fixed URL, the timeouts and the SHA-256 check. It sets no `User-Agent` and does not turn redirects off. Android attaches the default `User-Agent` from `http.agent` to `HttpURLConnection` (AOSP `RuntimeInit.getDefaultUserAgent`, not observed on a device here: Android version, and on release devices the model). The machine that answers sees the IP address. Where GitHub redirects the `/raw/` address was not measured.

Cleartext is allowed app-wide (`android:usesCleartextTraffic="true"`, section 1). FTP, WebDAV over `http` (`dav` in `provider/webdav/client/Protocol.kt`, port 80), SMB (Ordo does not turn encryption on at `SmbConfig`; `provider/smb/client/Client.kt` sets only timeout and socket factory) and the local HTTP server to the TV can run unencrypted. Both model downloads use `https`. If any collection is declared in the form, “all data encrypted in transit” must not be checked.

The code does not create a developer account. Search as above: no account API.

The German-language website links `https://beko2210.github.io/ordo/datenschutz.html` as the privacy policy. The page itself was not opened. Whether it matches the state of `legal.xml` is **not checked**.

### What belongs in the form, derived from the definitions

This is not an approval by Google.

- Files, app list, Wi-Fi IP, vault, server passwords in the settings: processed on the device. Under the definition that was read, “on the device only” is not to be declared as collection. That is the rule that was read, not a box checked in the console.
- Copying to a server the user entered, the built-in FTP server, sharing to another app, backup through the system picker: the user starts it. Whether the form counts that as collection or sharing is **open** ([10787469](https://support.google.com/googleplay/android-developer/answer/10787469)). The developer does not get the files.
- Model downloads: the app starts a GET to Hugging Face (`DownloadManager`) and, only after “Load” and confirmation, a second one to GitHub (`HttpURLConnection`). Whether the IP address or the connection details are collection is not decided by this text. The answer text of the IP question was not included in the FAQ content that was retrieved. Facts, if the console asks: both optional, purpose app functionality, recipient Hugging Face, Inc. and GitHub, Inc. respectively. Ordo adds no file names, no commands and no account. Which headers `DownloadManager` sets is not checked. On the GitHub fetch Ordo sets no `User-Agent`; Android sends the default `User-Agent`, and the machine that answers sees the IP. Where the `/raw/` address redirects was not measured.
- Play on a TV: search on Wi-Fi as soon as the user opens the chooser; file, cover or subtitles and the details named above only to the chosen TV, unencrypted. SMB search: name queries to every address on the device's own subnet, no file contents. FTP server: files to devices the user contacts, unencrypted. None of that goes to the developer. Whether the form counts that as collection is **open** (the same help page). No check on “everything encrypted in transit” as soon as any transfer counts as collected.
- Feedback: the user opens a GitHub issue; the address contains version, manufacturer, model and Android version. Ordo does not open the connection itself; the browser or the store app transfers. Whether the console treats that as a device ID is **not checked** at that same open FAQ.
- Address for photo coordinates: only after the tap on “Show address” (`fileproperties/FilePropertiesTabFragment.kt`). The system geocoder does the sending, usually to Google. Ordo does not store the address. Whether the form counts that as location is **open** (the same help page).
- No analytics, no advertising, no crash-SDK data, no accounts.
- Deletion request for developer data: the code deletes the model locally (`CommandModel.remove`). An account with the developer does not exist in the code. The web deletion URL for accounts is then not required, according to the account page that was read. The individual yes/no switches of the form are **not checked**, only the rule.

## 13. What Belkis does by hand in Play Console

1. App content: link the privacy policy `https://beko2210.github.io/ordo/datenschutz.html`. Before that, compare the page content with `legal.xml`. The page was not opened here.
2. Fill in Data safety. Section 12. Whether the app collects or shares user data is **open**: IP address and connection details at Hugging Face and GitHub, device details in the feedback, coordinates through the address service, file and details to the TV on the device's own network, FTP, SMB and WebDAV traffic. Decide it by checking against the FAQ on [10787469](https://support.google.com/googleplay/android-developer/answer/10787469). Do not tick accounts. No check on “everything encrypted in transit” as soon as any transfer counts as collected: FTP, WebDAV over `http`, SMB and the file to the TV can be unencrypted. Both model downloads use `https`.
3. Permission form: `MANAGE_EXTERNAL_STORAGE`, `QUERY_ALL_PACKAGES`, `REQUEST_INSTALL_PACKAGES`. Texts from sections 4 to 6. The store description must name the file manager as the core function (All files page and package-visibility page).
4. App content, foreground services: `dataSync` for `FileJobService`, `mediaPlayback` for `AudioPlaybackService` and `VideoPlaybackService`, `specialUse` for `FtpServerService`. Texts from section 7. Three videos, one per type: start a file job, start music, start the FTP server. No full-screen intent.
5. Enter nothing for location, photos, videos, USB, SMS, full-screen intent. Local network only when `targetSdk` moves to 37.
6. Uploaded AAB: check `targetSdk` 36. That is what Gradle says. Whether the bundle that lies in the console is this Gradle is **not checked**.
7. Before February 1, 2027, check the release AAB for 16 KB ELF of the own and the prebuilt `.so` files (`libarchive`, `libselinux`, llama.cpp, `ffmpegJNI`, `libordo_df`). The measurement of November 15, 2026 does not contain the last two.
8. The merged debug manifest was checked on December 6, 2026 against section 1 (source `merged-manifest-debug.xml`). A release manifest was not produced here; LeakCanary and the debug manifest are missing there, the rest from section 1 remains.
9. Check the state and the current requirements of closed testing in Play Console; that was not done here.

Not carried out: a release manifest (`processReleaseManifest`), built `.so` files, the live page of the privacy policy, the answer text of the IP FAQ, a runtime check of `startForeground` without a type argument and of `onTimeout`, the platform requirement for the local network on API 36. The debug manifest has been read. Risk: `specialUse` for the FTP server can be rejected; then `dataSync` remains, with the six-hour limit. Prebuilt native libraries can fail the 16 KB check even though the NDK is r30. `ffmpegJNI` and `libordo_df.so` are not included in the measurement of November 15, 2026.
