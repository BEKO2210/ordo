/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.widget

import me.zhanghai.android.files.player.LongFormPositionStore

/** Which layout a widget of this size gets: a one-line row without or with skip buttons, or the tall card. */
internal enum class WidgetSize { SMALL, ROW, LARGE }

internal const val ROW_MIN_WIDTH_DP = 280f
/** Where the tall cards fit: their fixed parts (cover, buttons, padding) measured from the layouts. */
internal const val MUSIC_LARGE_MIN_HEIGHT_DP = 140f
internal const val AUDIOBOOK_LARGE_MIN_HEIGHT_DP = 150f

/** The same choice Android 12+ makes from the size maps in [OrdoWidgets]: tall wins, then wide. */
internal fun widgetSize(widthDp: Float, heightDp: Float, largeMinHeightDp: Float): WidgetSize = when {
    heightDp >= largeMinHeightDp -> WidgetSize.LARGE
    widthDp >= ROW_MIN_WIDTH_DP -> WidgetSize.ROW
    else -> WidgetSize.SMALL
}

/**
 * The book or episode to continue: the newest stored position ([entries] come newest first) that is not finished,
 * far enough in to resume ([LongFormPositionStore.resumeStart]'s rule) and still a local file that exists.
 */
internal fun pickResume(
    entries: List<LongFormPositionStore.Entry>,
    exists: (String) -> Boolean
): LongFormPositionStore.Entry? = entries.sortedByDescending { it.savedMs }.firstOrNull {
    it.pathUri.startsWith("file:") && it.positionMs > LongFormPositionStore.RESUME_MIN_MS &&
        !LongFormPositionStore.isFinished(it.positionMs, it.durationMs) && exists(it.pathUri)
}

/** Progress in thousandths, or -1 when the length is unknown (the bar is hidden then). */
internal fun progressPermille(positionMs: Long, durationMs: Long): Int =
    if (durationMs <= 0L) -1 else (positionMs.coerceIn(0L, durationMs) * 1_000L / durationMs).toInt()

/** "1:02:03 / 10:00:00", or only the position when the length is unknown. */
internal fun positionText(positionMs: Long, durationMs: Long): String =
    if (durationMs <= 0L) LongFormPositionStore.clock(positionMs)
    else "${LongFormPositionStore.clock(positionMs)} / ${LongFormPositionStore.clock(durationMs)}"

/** One entry of a folder, as much as the folder widget needs. */
internal data class FolderEntry(val name: String, val isDirectory: Boolean, val modifiedMs: Long, val sizeBytes: Long)

internal data class FolderCounts(val directories: Int, val files: Int)

/** Hidden entries (".name") are not counted or shown, as in the file list's default. */
internal fun folderCounts(entries: List<FolderEntry>): FolderCounts {
    val visible = entries.filterNot { it.name.startsWith('.') }
    return FolderCounts(visible.count { it.isDirectory }, visible.count { !it.isDirectory })
}

/** The newest files first, folders and hidden files left out, at most [limit]. */
internal fun recentFiles(entries: List<FolderEntry>, limit: Int): List<FolderEntry> =
    entries.filter { !it.isDirectory && !it.name.startsWith('.') }
        .sortedWith(compareByDescending<FolderEntry> { it.modifiedMs }.thenBy { it.name.lowercase() })
        .take(limit)
