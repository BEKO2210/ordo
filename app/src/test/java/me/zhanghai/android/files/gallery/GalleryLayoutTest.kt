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

    private fun GalleryCells.right(index: Int) = left[index] + width[index]

    @Test
    fun noPictureTouchesAnotherAtAnyWidth() {
        for (width in listOf(877, 1005, 2000)) for (columns in listOf(3, 4, 7, 12)) {
            mosaicCells((1..40).toList(), columns, width, MosaicMetrics(13, 120, 21)).assertSound(width, 13)
            mosaicCells(listOf(5), columns, width, MosaicMetrics(13, 120, 21, lead = 400)).assertSound(width, 13)
        }
        for (columns in 2..8) for (count in 1..20) albumCells(count, columns, 1500, 21).assertSound(1500, 21)
    }

    // Three columns of 100 with gaps of 10.
    private fun phone(vararg sections: Int) = mosaicCells(sections.toList(), 3, 320, MosaicMetrics(10, 50, 20))

    @Test
    fun theFirstPictureOfADayIsLargeAndTwoSmallOnesStandBesideIt() {
        val cells = phone(6)
        assertEquals(listOf(0, 0, 320, 50), cells.box(0))
        assertEquals(listOf(0, 50, 210, 260), cells.box(1))
        assertEquals(listOf(220, 50, 320, 150), cells.box(2))
        assertEquals(listOf(220, 160, 320, 260), cells.box(3))
        assertEquals(listOf(0, 270, 100, 370), cells.box(4))
        assertEquals(listOf(0), cells.headers)
    }

    @Test
    fun everyRowOfAPhoneIsFull() {
        assertEquals(listOf(165, 215, 320, 370), phone(4).box(4))
        assertEquals(listOf(0, 270, 155, 425), phone(5).box(4))
        assertEquals(listOf(165, 270, 320, 425), phone(5).box(5))
        // The same pair as on a day with two pictures.
        assertEquals(phone(2).height[1], phone(5).height[4])
        for (count in 1..30) {
            val day = phone(count)
            day.assertSound(320, 10)
            val area = (1..count).sumOf { (day.width[it] + 10).toLong() * (day.height[it] + 10) }
            assertEquals("$count pictures", 330L * (day.total - 50 + 10), area)
            val lastRow = (1..count).filter { day.top[it] + day.height[it] == day.total }
            assertEquals(320, lastRow.maxOf { day.right(it) })
        }
    }

    /** Small and large pictures on a phone: other columns, the same full rows. */
    @Test
    fun aPhoneWithOtherColumnsHasFullRowsToo() {
        for (columns in listOf(2, 4)) for (count in 1..30) {
            val cells = mosaicCells(listOf(count), columns, 1078, MosaicMetrics(2, 120, 21), isWide = false)
            cells.assertSound(1078, 2)
            val area = (1..count).sumOf { (cells.width[it] + 2).toLong() * (cells.height[it] + 2) }
            assertEquals(1080L * (cells.total - 120 + 2), area)
            val lastBottom = (1..count).maxOf { cells.top[it] + cells.height[it] }
            val lastRow = (1..count).filter { cells.top[it] + cells.height[it] == lastBottom }
            assertEquals("$count in $columns", 1078, lastRow.maxOf { cells.right(it) })
        }
        // The first of a day over the whole width, the others in pairs.
        val large = mosaicCells(listOf(5), 2, 320, MosaicMetrics(10, 50, 20), isWide = false)
        assertEquals(listOf(0, 50, 320, 370), large.box(1))
        assertEquals(listOf(0, 380, 155, 535), large.box(2))
        assertEquals(listOf(165, 380, 320, 535), large.box(3))
        val tablet = mosaicCells(listOf(2), 3, 1200, MosaicMetrics(10, 50, 20), isWide = true)
        assertEquals(1200, tablet.right(2))
        assertEquals(tablet.width[1], tablet.height[1])
    }

    @Test
    fun aSizeChangesTheColumnsByAThird() {
        assertEquals(listOf(4, 3, 2), listOf("small", "normal", "large").map { galleryColumnsOfSize(3, it) })
        assertEquals(listOf(8, 6, 4), listOf("small", "normal", "large").map { galleryColumnsOfSize(6, it) })
        assertEquals(6, galleryColumnsOfSize(6, "from a newer version"))
    }

    @Test
    fun theRowsOfATabletAreFullToo() {
        val cells = mosaicCells(listOf(1 + 16 + 21), 10, 990, MosaicMetrics(10, 50, 20))
        assertEquals(listOf(990, 990, 990, 990, 990), listOf(9, 17, 27, 32, 38).map { cells.right(it) })
    }

    @Test
    fun aDayWithTwoPicturesIsAPairOfEquals() {
        val cells = phone(1, 2)
        assertEquals(listOf(0, 50, 320, 370), cells.box(1))
        assertEquals(cells.width[3], cells.width[4])
        assertEquals(cells.box(3)[1], cells.box(4)[1])
        assertEquals(cells.height[3], cells.height[4])
        assertEquals(320, cells.right(4))
    }

    @Test
    fun aHeaderStandsOnTheMarginAndThePicturesReachTheEdge() {
        val cells = mosaicCells(listOf(1), 3, 320, MosaicMetrics(10, 50, 20, headerMargin = 9, lead = 90))
        assertEquals(listOf(0, 0, 320, 90), cells.box(0))
        assertEquals(listOf(9, 110, 311, 160), cells.box(1))
        assertEquals(listOf(0, 320), listOf(cells.left[2], cells.right(2)))
    }

    @Test
    fun onlyTheFirstAlbumIsLarger() {
        val phone = albumCells(4, 2, 320, 20)
        assertEquals(listOf(0, 0, 320, 180), phone.box(0))
        assertEquals(listOf(0, 200, 150, 350), phone.box(1))
        assertEquals(listOf(170, 200, 320, 350), phone.box(2))
        assertEquals(listOf(0, 370, 150, 520), phone.box(3))
        val tablet = albumCells(9, 4, 1200, 20)
        assertEquals(1, (1..8).map { tablet.width[it] to tablet.height[it] }.distinct().size)
        assertEquals(tablet.height[0], 2 * tablet.height[1] + 20)
    }

    @Test
    fun cameraIsTheFeaturedAlbumOrElseTheNewest() {
        fun album(name: String, taken: Long) = GalleryImage(name, name, "image/jpeg", taken, 0)
            .let { GalleryAlbum(GalleryAlbumKey(name, name, ""), name, it, listOf(it)) }
        val shots = album("Screenshots", 5)
        val old = album("Trip", 3)
        val new = album("Party", 9)
        assertEquals(listOf(new, shots, old), listOf(shots, new, old).withFeaturedFirst())
        val camera = album("Camera", 1)
        assertEquals(listOf(camera, shots, new), listOf(camera, shots, new).withFeaturedFirst())
        assertEquals(emptyList<GalleryAlbum>(), emptyList<GalleryAlbum>().withFeaturedFirst())
    }

    @Test
    fun theSectionOnTopIsFound() {
        val cells = mosaicCells(listOf(1, 1), 3, 320, MosaicMetrics(10, 50, 20, lead = 90))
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
