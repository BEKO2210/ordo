/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.gallery

import android.content.Context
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

/**
 * The albums that the timeline and the album list leave out, each with the name it had: so the settings can still list one whose
 * folder is empty or whose card is not in the phone. Stored as "bucket/volume/name/folder"; only the last may hold a slash.
 */
internal fun hiddenGalleryAlbums(
    stored: Set<String> = Settings.GALLERY_HIDDEN_ALBUMS.valueCompat
): Map<GalleryAlbumKey, String> = stored.map { it.split('/', limit = 4) }.filter { it.size == 4 }
    .associate { (bucket, volume, name, folder) -> GalleryAlbumKey(bucket, folder, volume) to name }

internal fun setGalleryAlbumHidden(key: GalleryAlbumKey, name: String, hidden: Boolean) {
    val albums = hiddenGalleryAlbums().toMutableMap()
    if (hidden) albums[key] = name else albums -= key
    Settings.GALLERY_HIDDEN_ALBUMS.putValue(
        albums.map { (album, name) ->
            "${album.bucketId}/${album.volumeName}/${name.replace('/', ' ')}/${album.relativePath}"
        }.toSet()
    )
}

/** An album's name as the gallery of the design in use writes it. */
internal fun albumName(context: Context, name: String): String =
    if (Settings.isNewDesign) galleryAlbumDisplayName(context, name) else name
