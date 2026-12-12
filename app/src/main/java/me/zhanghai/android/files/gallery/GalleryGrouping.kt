/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.gallery

import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

data class GalleryImage(
    val uri: String,
    val name: String,
    val mimeType: String,
    val dateTakenMillis: Long,
    val dateModifiedSeconds: Long
) {
    val timestampMillis: Long
        get() = dateTakenMillis.takeIf { it > 0 } ?: dateModifiedSeconds * 1000
}

sealed class GallerySectionKey {
    data object Today : GallerySectionKey()
    data object Yesterday : GallerySectionKey()
    data class Day(val date: LocalDate) : GallerySectionKey()
    data class Month(val month: YearMonth) : GallerySectionKey()
}

data class GallerySection(
    val key: GallerySectionKey,
    val month: YearMonth,
    val images: List<GalleryImage>
)

/** Groups a stable newest-first timeline in [zone]. Images older than [recentDayCount] share month sections. */
fun groupGalleryImages(
    images: List<GalleryImage>,
    today: LocalDate,
    zone: ZoneId,
    recentDayCount: Long = 30
): List<GallerySection> {
    val sorted = images.withIndex().sortedWith(
        compareByDescending<IndexedValue<GalleryImage>> { it.value.timestampMillis }
            .thenBy { it.index }
    ).map { it.value }
    val oldBefore = today.minusDays(recentDayCount)
    return sorted.groupByPreservingOrder { image ->
        val date = Instant.ofEpochMilli(image.timestampMillis).atZone(zone).toLocalDate()
        when {
            date == today -> GallerySectionKey.Today
            date == today.minusDays(1) -> GallerySectionKey.Yesterday
            date.isBefore(oldBefore) -> GallerySectionKey.Month(YearMonth.from(date))
            else -> GallerySectionKey.Day(date)
        }
    }.map { (key, sectionImages) ->
        val date = Instant.ofEpochMilli(sectionImages.first().timestampMillis).atZone(zone).toLocalDate()
        GallerySection(key, YearMonth.from(date), sectionImages)
    }
}

private fun <T, K> List<T>.groupByPreservingOrder(key: (T) -> K): Map<K, List<T>> {
    val groups = linkedMapOf<K, MutableList<T>>()
    for (item in this) groups.getOrPut(key(item)) { mutableListOf() } += item
    return groups
}
