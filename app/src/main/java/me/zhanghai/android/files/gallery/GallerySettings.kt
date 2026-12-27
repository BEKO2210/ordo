/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.gallery

import kotlin.math.roundToInt
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.util.valueCompat

internal const val TAB_TIMELINE = 0
internal const val TAB_ALBUMS = 1

/** The tab that Back leads to before it leaves the gallery; null for "As you left it", where every tab is the last one. */
internal fun galleryHomeTab(): Int? = when (Settings.GALLERY_START.valueCompat) {
    "albums" -> TAB_ALBUMS
    "last" -> null
    else -> TAB_TIMELINE
}

/** The tab the gallery opens with. */
internal fun galleryStartTab(): Int =
    galleryHomeTab() ?: if (Settings.GALLERY_LEFT_AT_ALBUMS.valueCompat) TAB_ALBUMS else TAB_TIMELINE

/** The timeline's columns where it has [normal] ones: a third more for small pictures, a third fewer for large ones. */
internal fun galleryColumnsOfSize(normal: Int, size: String = Settings.GALLERY_PICTURE_SIZE.valueCompat): Int = when (size) {
    "small" -> (normal * 4 / 3f).roundToInt()
    "large" -> (normal * 2 / 3f).roundToInt()
    else -> normal
}
