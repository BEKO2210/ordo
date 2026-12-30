/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.video

import android.content.ContentUris
import android.content.Context
import android.os.Build
import android.provider.MediaStore
import java.net.URI
import java.text.CollationKey
import java.text.Collator
import java8.nio.file.Paths
import java8.nio.file.attribute.BasicFileAttributes
import me.zhanghai.android.files.provider.common.readAttributes
import me.zhanghai.android.files.filelist.getCollationKeyForFileName

/** One video as MediaStore lists it; [size] is the file's own, so it matches the player's resume key. */
data class VideoItem(
    val path: String,
    val title: String,
    val durationMs: Long,
    val size: Long,
    val dateAddedMs: Long,
    /** MediaStore's row, for its cached thumbnail; null in tests. */
    val contentUri: String? = null,
    /** File revision read on IO, shared with the file list's Coil request/key. */
    val thumbnailAttributes: BasicFileAttributes? = null
) {
    val folder: String
        get() = path.substringBeforeLast('/', "")
}

data class VideoFolder(val path: String, val name: String, val videos: List<VideoItem>)

data class ContinueItem(val video: VideoItem, val positionMs: Long)

/** Sorting, folders and "Continue watching" of Ordo Video; no Android in here, so it is unit-tested. */
class VideoLibrary(
    videos: List<VideoItem>,
    showHiddenFiles: Boolean,
    private val collator: Collator,
    sort: VideoPrefs.Sort = VideoPrefs.Sort.NEWEST,
    /** Folders the user hid in the settings (WhatsApp, Telegram …): none of their videos show. */
    hiddenFolders: Set<String> = emptySet(),
    /** Chip names of a storage root, which would otherwise show as "0" or "1A2B-3C4D". */
    private val internalStorageName: String = "Internal storage",
    private val sdCardName: String = "SD card",
    private val cameraName: String = "DCIM"
) {
    /** In the chosen order (newest first by default); hidden files only when the user shows them, as in the list. */
    val videos: List<VideoItem> = videos
        .filter { (showHiddenFiles || !it.path.contains("/.")) && it.folder !in hiddenFolders }
        .distinctBy { it.path }
        .sortedWith(
            when (sort) {
                VideoPrefs.Sort.NEWEST -> compareByDescending<VideoItem> { it.dateAddedMs }
                VideoPrefs.Sort.NAME -> byTitle()
                VideoPrefs.Sort.SIZE -> compareByDescending { it.size }
                VideoPrefs.Sort.LENGTH -> compareByDescending { it.durationMs }
            }.thenBy { it.path }
        )

    /** The chips keep their order by displayed name when the videos are sorted differently. */
    val folders: List<VideoFolder> = this.videos.groupBy { it.folder }
        .map { (folder, list) -> VideoFolder(folder, folderName(folder), list) }
        .sortedWith(byName<VideoFolder> { it.name }.thenBy { it.path })

    fun folderName(folder: String): String = folderName(folder, internalStorageName, sdCardName)
        .let { if (it == "DCIM") cameraName else it }

    /** As the file list sorts names, with "Episode 2" before "Episode 10"; a key is made once per title. */
    private fun byTitle(): Comparator<VideoItem> = byName { it.title }

    private fun <T> byName(name: (T) -> String): Comparator<T> {
        val keys = HashMap<String, CollationKey>()
        return compareBy { item -> keys.getOrPut(name(item)) { collator.getCollationKeyForFileName(name(item)) } }
    }

    /**
     * What the player hands over as its queue: the folder's videos by name, the way a series is numbered.
     */
    fun queueOf(video: VideoItem): List<VideoItem> =
        videos.filter { it.folder == video.folder }
            .sortedWith(byTitle().thenBy { it.path })

    /** Saved places of videos still here (same path and size), last watched first. */
    fun continueWatching(entries: List<VideoResumeStore.Entry>, max: Int = CONTINUE_MAX): List<ContinueItem> {
        val byPath = videos.associateBy { it.path }
        return entries.sortedByDescending { it.savedAtMs }
            .mapNotNull { entry ->
                val path = runCatching { URI.create(entry.pathUri) }.getOrNull()?.takeIf { it.scheme == "file" }?.path
                byPath[path]?.takeIf { it.size == entry.size }
                    // Entries saved before the "10 s left" rule, or with another duration in MediaStore: done is done.
                    ?.takeIf { it.durationMs <= 0 || VideoResumeStore.isWorthKeeping(entry.positionMs, it.durationMs) }
                    ?.let { ContinueItem(it, entry.positionMs) }
            }
            .distinctBy { it.video.path }
            .take(max)
    }

    companion object {
        const val CONTINUE_MAX = 20
        private val INTERNAL_ROOT = Regex("""^/storage/emulated/\d+$""")
        private val SD_CARD_ROOT = Regex("""^/storage/[0-9A-Fa-f]{4}-[0-9A-Fa-f]{4}$""")

        /** A folder's last segment, or the storage's name for the internal storage or an SD card root. */
        fun folderName(folder: String, internalStorageName: String, sdCardName: String): String = when {
            INTERNAL_ROOT.matches(folder) -> internalStorageName
            SD_CARD_ROOT.matches(folder) -> sdCardName
            else -> folder.substringAfterLast('/')
        }

        private val CAMERA_NAME = Regex("""^(?:(?:VID|PXL|IMG|MVIMG)_)?(\d{4})(\d{2})(\d{2})_(\d{2})(\d{2})(\d{2})""")
        /** TikTok and kin: `lv_<digits>_<yyyyMMddHHmmss>`. */
        private val LV_NAME = Regex("""^lv_\d+_(\d{4})(\d{2})(\d{2})(\d{2})(\d{2})(\d{2})""")
        /** Grok and kin: `grok_video_2026-12-27-05-24-21` (time may be truncated). */
        private val GROK_NAME =
            Regex("""^grok_video_(\d{4})-(\d{2})-(\d{2})(?:[_-](\d{2})[_-](\d{2})(?:[_-](\d{2}))?)?""")
        /** Screen recordings: `Screenrecorder-2026-12-27-14-14-15` or `ScreenRecording_20261227_141415`. */
        private val SCREEN_NAME = Regex(
            """^(?:Screenrecorder-|ScreenRecording[_-])(\d{4})[_-](\d{2})[_-](\d{2})[_-](\d{2})[_-](\d{2})(?:[_-](\d{2}))?""",
            RegexOption.IGNORE_CASE
        )
        /** Compact screen recording: `ScreenRecording_20261227_141415`. */
        private val SCREEN_COMPACT = Regex(
            """^ScreenRecording[_-](\d{4})(\d{2})(\d{2})[_-](\d{2})(\d{2})(\d{2})""",
            RegexOption.IGNORE_CASE
        )
        /** A name a device wrote: known prefixes, not something a person would type as a title. */
        private val MACHINE_MADE = Regex(
            """^(?:(?:VID|PXL|IMG|MVIMG)_\d|lv_\d+_|\d{8}_\d{6}|grok_video_|Screenrecorder-|ScreenRecording[_-]|WhatsApp Video|VID-\d{8}-WA)""",
            RegexOption.IGNORE_CASE
        )

        /**
         * The moment a machine wrote into a file name — cameras (`VID_`, `PXL_`, …), `lv_<id>_<yyyyMMddHHmmss>`,
         * `grok_video_…`, screen recordings — as year, month (1–12), day, hour, minute; null when the name
         * holds no usable stamp (or an impossible date). WhatsApp's date-only `VID-…-WA…` is machine-made but
         * has no clock in the name, so [isMachineMade] sends the library to the file's time instead.
         */
        fun cameraTime(name: String): IntArray? {
            stamp(CAMERA_NAME.find(name)?.groupValues?.drop(1))?.let { return it }
            stamp(LV_NAME.find(name)?.groupValues?.drop(1))?.let { return it }
            GROK_NAME.find(name)?.groupValues?.drop(1)?.let { g ->
                val hour = g.getOrNull(3) ?: return@let
                val minute = g.getOrNull(4) ?: return@let
                stamp(listOf(g[0], g[1], g[2], hour, minute))?.let { return it }
            }
            stamp(SCREEN_NAME.find(name)?.groupValues?.drop(1)?.take(5))?.let { return it }
            stamp(SCREEN_COMPACT.find(name)?.groupValues?.drop(1))?.let { return it }
            return null
        }

        /** True for names a device made (long digit runs, known prefixes); false for a title a person could have typed. */
        fun isMachineMade(name: String): Boolean = cameraTime(name) != null || MACHINE_MADE.containsMatchIn(name)

        private fun stamp(groups: List<String>?): IntArray? {
            if (groups == null || groups.size < 5) return null
            val year = groups[0].toIntOrNull() ?: return null
            val month = groups[1].toIntOrNull() ?: return null
            val day = groups[2].toIntOrNull() ?: return null
            val hour = groups[3].toIntOrNull() ?: return null
            val minute = groups[4].toIntOrNull() ?: return null
            if (year < 1990 || hour > 23 || minute > 59) return null
            // Not lenient: 31 February must not quietly become 3 March.
            val valid = runCatching {
                java.util.GregorianCalendar(year, month - 1, day).apply { isLenient = false }.timeInMillis
            }.isSuccess
            return if (valid) intArrayOf(year, month, day, hour, minute) else null
        }
    }
}

/** Every video MediaStore knows, on every storage volume; rows of files that are gone are left out. */
fun queryVideos(context: Context): List<VideoItem> {
    val volumes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        MediaStore.getExternalVolumeNames(context).ifEmpty { setOf(MediaStore.VOLUME_EXTERNAL) }
    } else {
        setOf("external")
    }
    val projection = arrayOf(
        MediaStore.Video.Media._ID,
        MediaStore.Video.Media.DATA,
        MediaStore.Video.Media.DISPLAY_NAME,
        MediaStore.Video.Media.DURATION,
        MediaStore.Video.Media.DATE_ADDED
    )
    return volumes.flatMap { volume ->
        val base = MediaStore.Video.Media.getContentUri(volume)
        try {
            context.contentResolver.query(base, projection, null, null, null)?.use { cursor ->
                buildList {
                    while (cursor.moveToNext()) {
                        val path = cursor.getString(1) ?: continue
                        val attributes = runCatching {
                            Paths.get(path).readAttributes(BasicFileAttributes::class.java)
                        }.getOrNull() ?: continue
                        val name = cursor.getString(2)?.takeIf { it.isNotBlank() } ?: path.substringAfterLast('/')
                        add(
                            VideoItem(
                                path = path,
                                title = name.substringBeforeLast('.').ifEmpty { name },
                                durationMs = cursor.getLong(3),
                                size = attributes.size(),
                                // MediaStore counts in seconds.
                                dateAddedMs = cursor.getLong(4) * 1000,
                                contentUri = ContentUris.withAppendedId(base, cursor.getLong(0)).toString(),
                                thumbnailAttributes = attributes
                            )
                        )
                    }
                }
            }.orEmpty()
        } catch (e: Exception) {
            e.printStackTrace()
            emptyList()
        }
    }
}
