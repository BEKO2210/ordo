/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.gallery

import java.time.Instant
import java.time.LocalDate
import java.time.MonthDay
import java.time.ZoneId

/** The pictures taken on this day [yearsAgo] years ago, newest first. */
data class GalleryMemory(val yearsAgo: Int, val images: List<GalleryImage>)

/**
 * What was photographed on [today]'s day and month in earlier years, the latest year first. Only pictures that know when they
 * were taken: a copy carries the day it was copied. Screenshots are no memories.
 */
fun galleryMemories(images: List<GalleryImage>, today: LocalDate, zone: ZoneId): List<GalleryMemory> {
    val day = MonthDay.from(today)
    return images.asSequence()
        .filter { it.dateTakenMillis > 0 && !it.relativePath.contains("screenshots", ignoreCase = true) }
        .map { it to Instant.ofEpochMilli(it.dateTakenMillis).atZone(zone).toLocalDate() }
        .filter { (_, date) -> date.year < today.year && MonthDay.from(date) == day }
        .groupBy({ (_, date) -> today.year - date.year }, { (image, _) -> image })
        .map { (yearsAgo, taken) -> GalleryMemory(yearsAgo, taken.sortedByDescending { it.dateTakenMillis }) }
        .sortedBy { it.yearsAgo }
}
