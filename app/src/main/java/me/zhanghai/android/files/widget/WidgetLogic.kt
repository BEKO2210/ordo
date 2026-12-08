/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.widget

import me.zhanghai.android.files.player.LongFormPositionStore

/** Which layout a widget gets, from a one-line card through the large tablet presentation. */
internal enum class WidgetSize { SMALL, ROW, SQUARE, TALL, WIDE, BIG }

/** The smallest size (dp) a layout needs, from its fixed parts (cover, buttons, padding). */
internal data class SizeKey(val widthDp: Float, val heightDp: Float, val size: WidgetSize)

internal val MUSIC_SIZES = listOf(
    SizeKey(110f, 56f, WidgetSize.SMALL),
    SizeKey(320f, 56f, WidgetSize.ROW),
    SizeKey(140f, 140f, WidgetSize.SQUARE),
    SizeKey(152f, 220f, WidgetSize.TALL),
    SizeKey(300f, 160f, WidgetSize.WIDE),
    SizeKey(330f, 220f, WidgetSize.BIG)
)

internal val AUDIOBOOK_SIZES = listOf(
    SizeKey(110f, 56f, WidgetSize.SMALL),
    SizeKey(320f, 56f, WidgetSize.ROW),
    SizeKey(140f, 140f, WidgetSize.SQUARE),
    SizeKey(152f, 220f, WidgetSize.TALL),
    SizeKey(300f, 160f, WidgetSize.WIDE),
    SizeKey(330f, 220f, WidgetSize.BIG)
)

/**
 * Android 12's rule for a size-mapped RemoteViews: of the layouts that fit, the one whose size is nearest to the
 * widget's; the smallest when none fits. Distinct wide and big keys keep tablet cards out of the one-line layout
 * (Galaxy Tab S9 Ultra, 07.12.2026).
 */
internal fun pickSize(keys: List<SizeKey>, widthDp: Float, heightDp: Float): WidgetSize =
    keys.filter { it.widthDp <= widthDp && it.heightDp <= heightDp }
        .minByOrNull { (widthDp - it.widthDp).let { w -> w * w } + (heightDp - it.heightDp).let { h -> h * h } }?.size
        ?: keys.minBy { it.widthDp * it.heightDp }.size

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
