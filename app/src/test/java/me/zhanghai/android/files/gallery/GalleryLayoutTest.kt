/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.gallery

import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Where the mosaic puts its pictures and what counts as a memory; no Android needed. */
class GalleryLayoutTest {
    private fun GalleryCells.box(index: Int) = listOf(left[index], top[index], left[index] + width[index], top[index] + height[index])

    private fun GalleryCells.assertSound(width: Int, gap: Int) {
        for (a in 0..<count) {
            assertTrue("$a leaves the list", left[a] >= 0 && left[a] + this.width[a] <= width)
            assertTrue("$a is empty", this.width[a] > 0 && height[a] > 0)
            if (a > 0) assertTrue("the tops go back up at $a", top[a] >= top[a - 1])
            for (b in a + 1..<count) {
                val apart = left[a] + this.width[a] + gap <= left[b] || left[b] + this.width[b] + gap <= left[a] ||
                    top[a] + height[a] <= top[b] || top[b] + height[b] <= top[a]
                assertTrue("$a ${box(a)} touches $b ${box(b)}", apart)
            }
        }
        assertEquals((0..<count).maxOf { top[it] + height[it] }, total)
    }

    @Test
    fun noPictureTouchesAnotherAtAnyWidth() {
        for (width in listOf(877, 1005, 2000)) for (columns in listOf(3, 4, 7, 12)) {
            mosaicCells((1..40).toList(), columns, width, 13, 120, 21).assertSound(width, 13)
            mosaicCells(listOf(5), columns, width, 13, 120, 21, lead = 400).assertSound(width, 13)
        }
        for (columns in 2..8) for (count in 1..20) albumCells(count, columns, 1500, 21).assertSound(1500, 21)
    }

    @Test
    fun theFirstPictureOfADayIsLargeAndTwoSmallOnesStandBesideIt() {
        // Three columns of 100 with gaps of 10.
        val cells = mosaicCells(listOf(6), 3, 320, 10, 50, 20)
        assertEquals(listOf(0, 0, 320, 50), cells.box(0))
        assertEquals(listOf(0, 50, 210, 260), cells.box(1))
        assertEquals(listOf(220, 50, 320, 150), cells.box(2))
        assertEquals(listOf(220, 160, 320, 260), cells.box(3))
        assertEquals(listOf(0, 270, 100, 370), cells.box(4))
        assertEquals(listOf(0), cells.headers)
    }

    @Test
    fun noPictureIsLeftAloneInARowOfThree() {
        // Four: the first one over the whole width, three below it.
        val four = mosaicCells(listOf(4), 3, 320, 10, 50, 20)
        assertEquals(listOf(0, 50, 320, 260), four.box(1))
        assertEquals(listOf(0, 270, 100, 370), four.box(2))
        assertEquals(listOf(220, 270, 320, 370), four.box(4))
        // Five: two share the last row.
        val five = mosaicCells(listOf(5), 3, 320, 10, 50, 20)
        assertEquals(listOf(0, 270, 155, 370), five.box(4))
        assertEquals(listOf(165, 270, 320, 370), five.box(5))
        for (count in 1..30) {
            val cells = mosaicCells(listOf(count), 3, 1000, 10, 50, 20)
            assertEquals("$count pictures", 1000, cells.left[count] + cells.width[count])
        }
    }

    @Test
    fun aDayWithOneOrTwoPicturesHasNoHole() {
        val cells = mosaicCells(listOf(1, 2), 3, 320, 10, 50, 20)
        assertEquals(listOf(0, 50, 320, 260), cells.box(1))
        assertEquals(listOf(0, 280 + 50, 210, 540), cells.box(3))
        assertEquals(listOf(220, 330, 320, 540), cells.box(4))
    }

    @Test
    fun theFirstAlbumIsAsWideAsTheScreenOfAPhone() {
        val cells = albumCells(3, 2, 320, 20)
        assertEquals(listOf(0, 0, 320, 180), cells.box(0))
        assertEquals(listOf(0, 200, 150, 350), cells.box(1))
        assertEquals(listOf(170, 200, 320, 350), cells.box(2))
        // An album alone in the last row fills it.
        assertEquals(listOf(0, 370, 320, 520), albumCells(4, 2, 320, 20).box(3))
    }

    @Test
    fun theSectionOnTopIsFound() {
        val cells = mosaicCells(listOf(1, 1), 3, 320, 10, 50, 20, lead = 90)
        assertEquals(-1, cells.sectionAt(0))
        assertEquals(0, cells.sectionAt(cells.top[1]))
        assertEquals(0, cells.sectionAt(cells.top[3] - 1))
        assertEquals(1, cells.sectionAt(cells.top[3]))
    }

    @Test
    fun memoriesAreThisDayInEarlierYears() {
        val zone: ZoneId = ZoneOffset.UTC
        val today = LocalDate.of(2026, 12, 27)
        fun image(name: String, date: LocalDate, path: String = "DCIM/Camera/", taken: Boolean = true): GalleryImage {
            val millis = date.atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
            return GalleryImage(name, name, "image/jpeg", if (taken) millis else 0, millis / 1000, relativePath = path)
        }
        val memories = galleryMemories(
            listOf(
                image("today", today), image("a", today.minusYears(3)), image("b", today.minusYears(1)),
                image("c", today.minusYears(3)), image("other day", today.minusYears(1).minusDays(1)),
                image("copied", today.minusYears(1), taken = false),
                image("shot", today.minusYears(1), path = "DCIM/Screenshots/")
            ), today, zone
        )
        assertEquals(listOf(1, 3), memories.map { it.yearsAgo })
        assertEquals(listOf("b"), memories[0].images.map { it.name })
        assertEquals(setOf("a", "c"), memories[1].images.map { it.name }.toSet())
    }
}
