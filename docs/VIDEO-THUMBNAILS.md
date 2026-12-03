# Video thumbnails

The file/category list (including its grid), home recents, storage analysis and Ordo Video use the same Coil path
and file-attributes request. A key includes the provider-qualified path, byte size, last-modified milliseconds,
requested pixel size and scale. The video library reads these attributes when loading its list, off the UI thread.
A refreshed file revision gets a new key. Like any metadata-based cache, edits that preserve both size and mtime
cannot be distinguished; refresh the file's modification time when replacing its contents.

Coil retains decoded thumbnails in the application's shared memory cache, bounded to one quarter of the app's
available heap. Returning to a retained thumbnail needs no decode. Thumbnail binds in the list, recents, analysis
and conflict dialog no longer clear the image before the cache lookup. Coil's ImageView lifecycle cancels requests when rows detach and restarts them when
reattached. Video work uses two permits shared across screens; queued cancelled requests do not start a decode.
A native MediaMetadataRetriever call cannot be interrupted, and retains its permit until it returns.

For video requests, Ordo first reads its rendered thumbnail cache. On a miss, Android 10+ can supply a MediaStore
thumbnail if its path, byte size and modification time match the file exactly. MediaStore only records whole
seconds, so fractional file timestamps conservatively use frame extraction. Document providers may supply
their own thumbnail. Otherwise Ordo extracts a frame directly, without first opening the video to look for audio
cover art. Android 8.1+ supports scaled frame extraction; older versions require a full frame followed by scaling.
The output matches the request's size and crop, uses software bitmaps, and can be reused by views on either theme.

Rendered PNG thumbnails of ordinary public local videos are stored under `cacheDir/video_thumbnails` using Coil's
64 MiB disk LRU. Android may evict cache data. Provider URIs (including the vault), archives, remote files, private
files, Android app directories and vault paths are excluded from this cache. Canonical-path checks also reject
public symlinks to private/decrypted files. Private input is never submitted to MediaStore for thumbnail creation.
Images, PDFs, APK icons and audio covers retain their existing fetchers.

No new setting, permission, library, network request, layout, touch target or spoken label is introduced.
Device timing and visual validation are still required; [the benchmark](../e2e/perf/README.md) explains how.
