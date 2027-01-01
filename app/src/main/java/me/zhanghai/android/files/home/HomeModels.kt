/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.home

import android.net.Uri
import me.zhanghai.android.files.launcher.BuiltInApp
import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import java8.nio.file.Path
import java8.nio.file.attribute.BasicFileAttributes
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.file.asMimeTypeOrNull
import me.zhanghai.android.files.file.guessFromPath
import me.zhanghai.android.files.navigation.BookmarkDirectory
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.util.valueCompat

data class RecentFile(
    val path: Path,
    val uri: Uri,
    val name: String,
    val mimeType: String?,
    val attributes: BasicFileAttributes?
)

internal fun recentAnchorMatches(expectedPath: Path, boundPath: Path?): Boolean =
    boundPath == expectedPath

/** MediaStore may omit a MIME type for otherwise valid files, so use the same extension fallback as the file list. */
internal fun recentMimeType(path: Path, mediaStoreMimeType: String?): MimeType =
    mediaStoreMimeType?.asMimeTypeOrNull()
        ?.takeUnless { it == MimeType.ANY || it == MimeType.GENERIC }
        ?: MimeType.guessFromPath(path.toString())

data class CategorySummary(val category: HomeCategory, val count: Long, val size: Long)
data class StorageSummary(
    val name: String,
    val path: Path,
    val used: Long,
    val total: Long,
    @DrawableRes val iconRes: Int
)
sealed class QuickAccessKind {
    data class App(val app: BuiltInApp) : QuickAccessKind()
    data class Standard(val relativePath: String) : QuickAccessKind()
    data class Bookmark(val directory: BookmarkDirectory) : QuickAccessKind()
}

data class QuickAccessItem(
    val name: String,
    val path: Path?,
    val iconRes: Int,
    val kind: QuickAccessKind,
    val hideIfEmpty: Boolean = false
)

internal val QuickAccessItem.key: String
    get() = when (kind) {
        is QuickAccessKind.App -> kind.app.name
        is QuickAccessKind.Bookmark -> kind.directory.id.toString()
        is QuickAccessKind.Standard -> kind.relativePath
    }

internal var quickAccessOrder: List<String>
    get() = Settings.HOME_QUICK_ACCESS_ORDER.valueCompat.split(',').filter { it.isNotEmpty() }.distinct()
    set(value) = Settings.HOME_QUICK_ACCESS_ORDER.putValue(value.joinToString(","))

data class HomeState(
    val recentFiles: List<RecentFile> = emptyList(),
    val categories: List<CategorySummary> = HomeCategory.entries.map { CategorySummary(it, 0, 0) },
    val storages: List<StorageSummary> = emptyList(),
    val quickAccess: List<QuickAccessItem> = emptyList(),
    val screenshotDirectory: Path? = null,
    val screenshotCount: Long = 0,
    val screenshotSize: Long = 0,
    val isLoading: Boolean = true,
    val appCount: Int? = null,
    val trashCount: Int? = null,
    val trashSize: Long = 0
)

/**
 * The visible part of a reload: tiles, recent files, storage and quick access. Loading ends here, so the pull
 * pictogram stops; app and trash counts keep their last values until [withCounts] (a large trash takes seconds).
 */
fun HomeState.withSections(loaded: HomeState): HomeState =
    copy(
        recentFiles = loaded.recentFiles, categories = loaded.categories, storages = loaded.storages,
        quickAccess = loaded.quickAccess, screenshotDirectory = loaded.screenshotDirectory,
        screenshotCount = loaded.screenshotCount, screenshotSize = loaded.screenshotSize, isLoading = false
    )

/** The slow part of a reload, applied without touching what [withSections] showed meanwhile. */
fun HomeState.withCounts(loaded: HomeState): HomeState =
    copy(appCount = loaded.appCount, trashCount = loaded.trashCount, trashSize = loaded.trashSize)

// One tile of the home grid: a category or a tool, all the same size; an incomplete last row is drawn as strips.
class HomeTile(
    @DrawableRes val iconRes: Int,
    @StringRes val titleRes: Int,
    @ColorRes val colorRes: Int,
    val summary: String?,
    // What TalkBack reads where the title had to be shortened to fit; null reads title and summary.
    val description: String? = null,
    val onClick: () -> Unit
)
