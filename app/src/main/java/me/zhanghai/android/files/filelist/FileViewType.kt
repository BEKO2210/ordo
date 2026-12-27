/*
 * Copyright (c) 2023 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.filelist

import android.content.Context

enum class FileItemSize(
    val listItemHeightDp: Int,
    val listThumbnailSizeDp: Int,
    val listIconSizeDp: Int,
    val gridColumnWidthDp: Int
) {
    // Heights are minimums; 34 and 55 are Fibonacci steps of the golden ratio, see docs/DESIGN-SYSTEM.md.
    SMALL(55, 34, 34, 89),
    MEDIUM(68, 34, 34, 120),
    LARGE(89, 55, 34, 180);

    /** The thumbnail in a row of the new design: the picture is what a file is recognised by. */
    val designThumbnailSizeDp: Int
        get() = when (this) {
            SMALL -> 34
            MEDIUM -> 48
            LARGE -> 72
        }

    fun gridSpanCount(widthDp: Int): Int = (widthDp / gridColumnWidthDp).coerceAtLeast(2)

    val isCompactGrid: Boolean
        get() = this != LARGE

    companion object {
        /** How much larger the pictures of the new design are on a tablet. */
        fun designScale(context: Context): Float = if (context.resources.configuration.smallestScreenWidthDp >= 600) 1.25f else 1f

        // Start and end offset of a tile inside its grid cell, so that all tiles are equally wide
        // with [spacing] at both screen edges and between them.
        fun gridItemOffsets(column: Int, spanCount: Int, spacing: Int): Pair<Int, Int> =
            spacing - column * spacing / spanCount to (column + 1) * spacing / spanCount

        /** The same with an [edge] at the sides of the screen that differs from the [gap] between the tiles. */
        fun gridItemOffsets(column: Int, spanCount: Int, gap: Int, edge: Int): Pair<Int, Int> {
            val both = (2 * edge + (spanCount - 1) * gap) / spanCount
            val start = edge - column * (both - gap)
            return start to both - start
        }
    }
}

// Saved by ordinal, so only append new values.
enum class FileViewType(val isGrid: Boolean, val size: FileItemSize) {
    LIST(false, FileItemSize.MEDIUM),
    GRID(true, FileItemSize.MEDIUM),
    LIST_SMALL(false, FileItemSize.SMALL),
    LIST_LARGE(false, FileItemSize.LARGE),
    GRID_SMALL(true, FileItemSize.SMALL),
    GRID_LARGE(true, FileItemSize.LARGE);

    fun with(isGrid: Boolean = this.isGrid, size: FileItemSize = this.size): FileViewType =
        entries.first { it.isGrid == isGrid && it.size == size }
}
