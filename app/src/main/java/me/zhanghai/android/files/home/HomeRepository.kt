/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.home

import java.io.IOException
import java8.nio.file.attribute.BasicFileAttributes
import me.zhanghai.android.files.navigation.findMessengerFolders
import me.zhanghai.android.files.editor.image.EditRecipeStore
import me.zhanghai.android.files.provider.common.readAttributes

import me.zhanghai.android.files.launcher.BuiltInApp
import android.content.ContentUris
import android.content.Context
import android.content.pm.ApplicationInfo
import me.zhanghai.android.files.trash.Trash
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java8.nio.file.Path
import java8.nio.file.Paths
import me.zhanghai.android.files.R
import me.zhanghai.android.files.apps.AppsViewModel
import me.zhanghai.android.files.compat.directoryCompat
import me.zhanghai.android.files.compat.getDescriptionCompat
import me.zhanghai.android.files.compat.getIconRes
import me.zhanghai.android.files.compat.isRemovableCompat
import me.zhanghai.android.files.compat.storageVolumesCompat
import me.zhanghai.android.files.navigation.standardDirectories
import me.zhanghai.android.files.player.isPlayableAudioMimeType
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.util.composed
import me.zhanghai.android.files.util.valueCompat

class HomeRepository(private val context: Context) {
    companion object {
        // Enough for the horizontal row; the grid shows the first six.
        private const val RECENT_COUNT = 20

        // Rows of the home screen's count held in memory at a time.
        private const val ROW_BATCH = 2000

        // Folder of a file relative to the storage root it lies on (primary or SD card/USB).
        fun relativeDir(data: String, roots: List<String>): String {
            val root = roots.firstOrNull { data.startsWith("$it/") }
            return (if (root != null) data.removePrefix("$root/") else data).substringBeforeLast('/', "")
        }
    }

    // quickAccess must be read on the main thread: its LiveData sources initialize with setValue().
    // Still loading: the app and trash counts follow from [loadCounts].
    fun load(quickAccess: List<QuickAccessItem>, storages: List<StorageSummary>): HomeState {
        @Suppress("DEPRECATION")
        val screenshotDirectory = findScreenshotDirectory(Environment.getExternalStorageDirectory())?.let { Paths.get(it.path) }
        var screenshotCount = 0L
        var screenshotSize = 0L
        val categoryCounts = LongArray(HomeCategory.entries.size)
        val categorySizes = LongArray(HomeCategory.entries.size)
        val savedApps = HashSet<String>()
        var newest = emptyList<MediaRow>()
        // Batch by batch, keeping only the numbers and the newest files: one list of every row on the device ran out
        // of memory where MediaStore is very large (Play Vitals, OutOfMemoryError in queryRows).
        rows().chunked(ROW_BATCH).forEach { batch ->
            val present = dropMissing(batch)
            if (screenshotDirectory != null) {
                val (count, size) = filesUnder(screenshotDirectory.toString(), present, { it.data }) { it.size }
                screenshotCount += count
                screenshotSize += size
            }
            for (row in present) {
                for (category in row.categories) {
                    // Of an app saved in several parts only the first one counts.
                    val savedApp = if (category == HomeCategory.APKS) savedAppFolder(row.data) else null
                    if (savedApp == null || savedApps.add(savedApp)) categoryCounts[category.ordinal]++
                    categorySizes[category.ordinal] += row.size
                }
            }
            // The newest so far come first, so rows of the same second keep the order they were read in.
            newest = newestFiles(newest + present, RECENT_COUNT, { it.modified }, ::isRecentFile)
        }
        val recentFiles = newest.map {
            val path = Paths.get(it.data)
            val attributes = try {
                path.readAttributes(BasicFileAttributes::class.java)
            } catch (e: IOException) {
                null
            }
            RecentFile(path, it.uri, it.name, it.mimeType, attributes)
        }
        val summaries = HomeCategory.entries.map {
            CategorySummary(it, categoryCounts[it.ordinal], categorySizes[it.ordinal])
        }
        // Like Samsung: empty system folders such as Alarms or Ringtones only add noise.
        val visibleQuickAccess = quickAccess.filter { item ->
            !item.hideIfEmpty || java.io.File(item.path.toString()).list()?.isNotEmpty() == true
        }
        return HomeState(
            recentFiles = recentFiles, categories = summaries, storages = storages,
            quickAccess = visibleQuickAccess, screenshotDirectory = screenshotDirectory,
            screenshotCount = screenshotCount, screenshotSize = screenshotSize, isLoading = true
        )
    }

    // A large trash takes seconds to measure, so these come after the tiles and recent files.
    fun loadCounts(state: HomeState): HomeState {
        val trash = Trash.summary()
        @Suppress("DEPRECATION")
        val appCount = context.packageManager.getInstalledApplications(0)
            .count { it.flags and ApplicationInfo.FLAG_SYSTEM == 0 }
        return state.copy(
            isLoading = false, appCount = appCount, trashCount = trash.count, trashSize = trash.size
        )
    }

    /** The files of [category]; an app saved in several parts is one of the APKs, as its folder. */
    fun loadCategoryPaths(category: HomeCategory, query: String = ""): List<Path> {
        fun savedApp(row: MediaRow) = if (category == HomeCategory.APKS) savedAppFolder(row.data) else null
        // No existence check here: the caller reads every file's attributes anyway and leaves out what is gone.
        return queryRows {
            category in it.categories && (savedApp(it)?.substringAfterLast('/') ?: it.name).composed()
                .contains(query.composed(), ignoreCase = true)
        }.map { savedApp(it) ?: it.data }.distinct().map { Paths.get(it) }
    }

    /** The files home lists under "Recent files", newest first: also what Ordo offers in the system file picker. */
    fun loadRecentFiles(limit: Int): List<java.io.File> =
        queryRows(newestLimit = limit, ::isRecentFile).asSequence()
            .sortedByDescending { it.modified }
            .map { java.io.File(it.data) }
            .take(limit)
            .toList()

    // Nobody looks for the parts of a saved app here: saving one filled the list with base.apk and split_*.apk.
    // Nor for the recipe Ordo keeps beside an edited picture: after a day of editing the list held nothing else.
    private fun isRecentFile(row: MediaRow) = !row.data.endsWith(EditRecipeStore.SUFFIX) &&
        savedAppFolder(row.data) == null && java.io.File(row.data).isFile

    /** The Audio category the home screen shows, restricted to what the player plays, recently modified first. */
    fun loadRecentAudio(limit: Int): List<Path> =
        queryRows(newestLimit = limit) {
            HomeCategory.AUDIO in it.categories && isPlayableAudioMimeType(it.mimeType.orEmpty()) &&
                java.io.File(it.data).exists()
        }.asSequence()
            .sortedByDescending { it.modified }
            .take(limit)
            .map { Paths.get(it.data) }
            .toList()

    /** The files of the index that [keep] wants by name and type and that are still there, newest first. */
    fun loadFiles(keep: (name: String, mimeType: String?) -> Boolean): List<IndexedFile> =
        dropMissing(queryRows { keep(it.name, it.mimeType) }).sortedByDescending { it.modified }
            .map { IndexedFile(it.data, it.name, it.mimeType, it.size, it.modified * 1000) }

    class IndexedFile(val path: String, val name: String, val mimeType: String?, val size: Long, val modifiedMs: Long)

    private fun queryRows(newestLimit: Int? = null, keep: (MediaRow) -> Boolean): List<MediaRow> =
        rows(newestLimit, keep).toList().distinctBy { it.data }

    // With [newestLimit], each volume is read newest first and only until that many rows are kept. The limit is not
    // part of the query: folders, hidden and missing files are dropped here and must not use it up.
    // A sequence straight from the cursor, so the caller decides how many rows are in memory at once. MediaStore
    // keeps one row per path and a volume returns only its own, so no row comes twice.
    // shortcut: the cursor closes when the sequence is read to its end, as every caller does.
    private fun rows(newestLimit: Int? = null, keep: (MediaRow) -> Boolean = { true }): Sequence<MediaRow> = sequence {
        val showHiddenFiles = Settings.FILE_LIST_SHOW_HIDDEN_FILES.valueCompat
        val resolver = context.contentResolver
        @Suppress("DEPRECATION")
        val externalStoragePath = Environment.getExternalStorageDirectory().path
        val storageManager = context.getSystemService(Context.STORAGE_SERVICE) as android.os.storage.StorageManager
        val roots = (listOf(externalStoragePath) +
            storageManager.storageVolumesCompat.mapNotNull { it.directoryCompat?.path })
            .distinct().sortedByDescending { it.length }
        val volumes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.getExternalVolumeNames(context).ifEmpty { setOf(MediaStore.VOLUME_EXTERNAL) }
        } else {
            setOf("external")
        }
        for (volume in volumes) {
            val uri = MediaStore.Files.getContentUri(volume)
            val projection = mutableListOf(
                MediaStore.Files.FileColumns._ID,
                MediaStore.Files.FileColumns.DATA,
                MediaStore.Files.FileColumns.DISPLAY_NAME,
                MediaStore.Files.FileColumns.MIME_TYPE,
                MediaStore.Files.FileColumns.SIZE,
                MediaStore.Files.FileColumns.DATE_MODIFIED
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                projection += MediaStore.Files.FileColumns.RELATIVE_PATH
            }
            try {
                val sortOrder = newestLimit?.let { "${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC" }
                resolver.query(uri, projection.toTypedArray(), null, null, sortOrder)?.use { cursor ->
                    val idIndex = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID)
                    val dataIndex = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATA)
                    val nameIndex = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DISPLAY_NAME)
                    val mimeIndex = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.MIME_TYPE)
                    val sizeIndex = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.SIZE)
                    val modifiedIndex = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATE_MODIFIED)
                    val relativeIndex = cursor.getColumnIndex(MediaStore.Files.FileColumns.RELATIVE_PATH)
                    var kept = 0
                    while ((newestLimit == null || kept < newestLimit) && cursor.moveToNext()) {
                        val data = cursor.getString(dataIndex) ?: continue
                        val name = cursor.getString(nameIndex) ?: data.substringAfterLast('/')
                        val mime = cursor.getString(mimeIndex)
                        val relative = if (relativeIndex >= 0) cursor.getString(relativeIndex) else {
                            relativeDir(data, roots)
                        }
                        val row = MediaRow(
                            data, ContentUris.withAppendedId(uri, cursor.getLong(idIndex)),
                            name, mime, cursor.getLong(sizeIndex).coerceAtLeast(0),
                            cursor.getLong(modifiedIndex),
                            HomeCategory.classify(mime, name, relative)
                        )
                        if ((showHiddenFiles || !data.contains("/.")) && keep(row)) {
                            kept++
                            yield(row)
                        }
                    }
                }
            } catch (_: Exception) {
                // A volume that cannot be read, or not to its end, adds nothing more.
            }
        }
    }

    // MediaStore keeps rows of files that are gone, e.g. the contents of a folder moved to the trash, or files whose
    // scan was cut short. They are not counted or listed, and MediaStore is asked once to forget them.
    // One stat per row is most of loading the home screen once there are tens of thousands of files (measured: 600 of
    // 770 ms for 20,000), so the rows are checked on all cores.
    private fun dropMissing(rows: List<MediaRow>): List<MediaRow> {
        val state = IntArray(rows.size)
        java.util.stream.IntStream.range(0, rows.size).parallel().forEach {
            val file = java.io.File(rows[it].data)
            state[it] = when {
                file.isFile -> 1
                file.exists() -> 2
                else -> 0
            }
        }
        val present = rows.filterIndexed { index, _ -> state[index] == 1 }
        val missing = rows.filterIndexed { index, _ -> state[index] == 0 }
        StaleMedia.forget(missing.map { it.data }, missing.map { android.content.ContentUris.parseId(it.uri) })
        return present
    }

    fun loadStorages(): List<StorageSummary> {
        val storageManager = context.getSystemService(Context.STORAGE_SERVICE) as android.os.storage.StorageManager
        return storageManager.storageVolumesCompat.mapNotNull { volume ->
            val directory = volume.directoryCompat ?: return@mapNotNull null
            val total = directory.totalSpace.coerceAtLeast(0)
            val free = directory.usableSpace.coerceAtLeast(0)
            StorageSummary(
                volume.getDescriptionCompat(context),
                Paths.get(directory.path),
                (total - free).coerceAtLeast(0), total, volume.getIconRes(context)
            )
        }.distinctBy { it.path }
    }

    fun loadQuickAccess(): List<QuickAccessItem> {
        findMessengerFolders()
        @Suppress("DEPRECATION")
        val external = Environment.getExternalStorageDirectory()
        // From the settings, not from the LiveData: that one stands still while nobody observes it.
        val standard = standardDirectories.filter { it.isEnabled }.map {
            QuickAccessItem(
                it.getTitle(context), Paths.get(external.resolve(it.relativePath).path), it.iconRes,
                QuickAccessKind.Standard(it.relativePath), hideIfEmpty = true
            )
        }
        return (standard + personalQuickAccess()).distinctBy { it.path ?: it.kind }
    }

    /** The drawer still follows the bookmark list. A new bookmark goes at the end on home. */
    internal fun personalQuickAccess(includeAvailable: Boolean = false): List<QuickAccessItem> {
        val bookmarks = Settings.BOOKMARK_DIRECTORIES.valueCompat.map {
            QuickAccessItem(
                it.name, it.path, R.drawable.directory_icon_white_24dp, QuickAccessKind.Bookmark(it)
            )
        }
        val apps = BuiltInApp.available.map {
            QuickAccessItem(context.getString(it.labelRes), null, it.iconRes, QuickAccessKind.App(it))
        }
        val choices = (apps + bookmarks).associateBy { it.key }
        val ordered = quickAccessOrder.mapNotNull(choices::get)
        return (ordered + (if (includeAvailable) apps else emptyList()) + bookmarks).distinctBy { it.key }
    }

    private data class MediaRow(
        val data: String,
        val uri: android.net.Uri,
        val name: String,
        val mimeType: String?,
        val size: Long,
        val modified: Long,
        val categories: Set<HomeCategory>
    )
}

/**
 * The [count] newest of [rows] that are files. Sorted first, so [isFile] (one stat on shared storage) runs only until
 * [count] files are found, not once per row: 25,825 rows on the Galaxy Tab S9 Ultra.
 */
internal fun <T> newestFiles(rows: List<T>, count: Int, modified: (T) -> Long, isFile: (T) -> Boolean): List<T> =
    rows.asSequence().sortedByDescending(modified).filter(isFile).take(count).toList()

/** The folder "Save APK" made for an app that consists of several parts, if [apk] is one of them. */
internal fun savedAppFolder(apk: String): String? {
    val folder = java.io.File(apk).parentFile ?: return null
    val name = apk.substringAfterLast('/')
    return folder.path.takeIf {
        // Android names the parts of an installed app like this; other files in there are the user's own.
        // Without base.apk the set is incomplete: not a saved app (only split parts left, or never fully written).
        (name == "base.apk" || name.startsWith("split_")) &&
            folder.parentFile?.name == AppsViewModel.BACKUP_DIRECTORY_NAME &&
            (name == "base.apk" || java.io.File(folder, "base.apk").isFile)
    }
}

/** Count and total size of the [rows] that lie in [directory] or below it: the numbers of the Screenshots tile. */
internal fun <T> filesUnder(directory: String, rows: List<T>, data: (T) -> String, size: (T) -> Long): Pair<Long, Long> {
    val inside = rows.filter { data(it).startsWith("$directory/") }
    return inside.size.toLong() to inside.sumOf(size)
}

internal fun findScreenshotDirectory(storageRoot: java.io.File): java.io.File? =
    listOf("DCIM/Screenshots", "Pictures/Screenshots")
        .asSequence()
        .map { java.io.File(storageRoot, it) }
        .firstOrNull { it.isDirectory }
