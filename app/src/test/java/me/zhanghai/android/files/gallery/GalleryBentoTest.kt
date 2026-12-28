/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.gallery

import kotlin.random.Random
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GalleryBentoTest {
    private val metrics = MosaicMetrics(2, 48, 8)

    private fun arrange(ratios: List<Float>, columns: Int, width: Int) =
        mosaicCells(listOf(ratios.size), columns, width, metrics, aspectRatio = ratios::get)

    @Test
    fun randomShapesCoverTheWholeDayExactlyOnceInTimeOrder() {
        val random = Random(74119)
        for (count in 1..200) {
            val ratios = List(count) { listOf(0f, 0.45f, 0.75f, 1f, 1.5f, 2f, 3f)[random.nextInt(7)] }
            for (columns in 3..8) for (width in listOf(320, 877, 1537)) {
                val visited = mutableListOf<Int>()
                val cells = mosaicCells(listOf(count), columns, width, metrics) {
                    visited += it
                    ratios[it]
                }
                assertEquals((0 until count).toList(), visited)
                assertEquals(count + 1, cells.count)
                var area = 0L
                for (a in 1..count) {
                    assertTrue(cells.width[a] > 0 && cells.height[a] > 0)
                    assertTrue(cells.left[a] >= 0 && cells.left[a] + cells.width[a] <= width)
                    assertTrue(cells.top[a] >= cells.top[a - 1])
                    if (ratios[a - 1] > 0f && ratios[a - 1] < 1f) {
                        assertTrue("Portrait flattened at $a", cells.height[a] >= cells.width[a])
                    }
                    area += (cells.width[a] + metrics.gap).toLong() * (cells.height[a] + metrics.gap)
                    for (b in a + 1..count) {
                        assertTrue(
                            cells.left[a] + cells.width[a] + metrics.gap <= cells.left[b] ||
                                cells.left[b] + cells.width[b] + metrics.gap <= cells.left[a] ||
                                cells.top[a] + cells.height[a] + metrics.gap <= cells.top[b] ||
                                cells.top[b] + cells.height[b] + metrics.gap <= cells.top[a]
                        )
                    }
                }
                val whole = (width + metrics.gap).toLong() * (cells.total - metrics.headerHeight + metrics.gap)
                // Only the end of a day on a wide screen may stay open, where a few pictures would become higher than it.
                val rowEnd = cells.left[count] + cells.width[count]
                if (columns == 3 || rowEnd == width) assertEquals(whole, area) else {
                    val end = (width - rowEnd).toLong() * (cells.height[count] + metrics.gap)
                    assertEquals(whole, area + end)
                }
                val repeated = arrange(ratios, columns, width)
                assertArrayEquals(cells.left, repeated.left)
                assertArrayEquals(cells.top, repeated.top)
                assertArrayEquals(cells.width, repeated.width)
                assertArrayEquals(cells.height, repeated.height)
            }
        }
    }

    @Test
    fun shapesChooseTallWideAndPanoramaPlaces() {
        val portraits = arrange(List(84) { 0.6f }, 3, 320)
        assertTrue(portraits.height[1] > portraits.width[1])
        assertTrue((2..80).any { portraits.height[it] > 1.9f * portraits.width[it] })
        val landscapes = arrange(List(84) { 1.5f }, 3, 320)
        assertTrue((2..80).any { landscapes.width[it] > 1.9f * landscapes.height[it] })
        val panorama = arrange(listOf(3f, 1f, 1f), 3, 320)
        assertEquals(320, panorama.width[1])
        assertTrue(panorama.width[1] > 2.2f * panorama.height[1])
    }

    @Test
    fun oneOrTwoPicturesOfADayAreNeverHigherThanTheScreen() {
        val tablet = 1848
        for (ratio in listOf(0f, 0.5f, 1f, 1.8f)) for (count in 1..2) {
            val cells = arrange(List(count) { ratio }, 8, tablet)
            for (index in 1..count) assertTrue(cells.height[index] <= tablet / 4)
        }
        val landscape = arrange(listOf(1.5f), 3, 411)
        assertEquals(1.5f, landscape.width[1].toFloat() / landscape.height[1], 0.01f)
        val portrait = arrange(listOf(0.5f), 3, 411)
        assertEquals(portrait.width[1], portrait.height[1])
    }

    @Test
    fun largePicturesRepeatWithBreathingRoomAndAlternateSides() {
        val random = Random(912)
        for (columns in 3..8) repeat(30) {
            val ratios = List(200) { listOf(0f, 0.6f, 1f, 1.6f)[random.nextInt(4)] }
            val cells = arrange(ratios, columns, 1200)
            val unit = (1200 + metrics.gap) / columns
            // Sparse final rows share the width instead of leaving empty cells.
            val large = (1 until 200 - 2 * columns).filter {
                cells.width[it] >= 2 * unit - metrics.gap && cells.height[it] >= 2 * unit - metrics.gap
            }
            assertTrue(large.size >= 5)
            for ((a, b) in large.zipWithNext()) {
                assertTrue(b - a >= if (columns == 3) 6 else maxOf(8, columns * 2))
                assertTrue(b - a <= if (columns == 3) 9 else 4 * columns)
                assertTrue((cells.left[a] == 0) != (cells.left[b] == 0))
                assertTrue(cells.top[b] > cells.top[a] + cells.height[a] + metrics.gap)
            }
        }
    }

    @Test
    fun phoneZoomKeepsTheLargeTileRhythm() {
        for (columns in listOf(2, 4)) {
            val cells = mosaicCells(listOf(200), columns, 1200, metrics, isWide = false)
            val unit = (1200 + metrics.gap) / columns
            val large = (1 until 200 - 2 * columns).filter {
                cells.width[it] >= 2 * unit - metrics.gap && cells.height[it] >= 2 * unit - metrics.gap
            }
            for ((a, b) in large.zipWithNext()) assertTrue(b - a in 6..9)
        }
    }

    @Test
    fun changingTodayDoesNotRearrangeYesterday() {
        fun layout(today: Int) = mosaicCells(listOf(today, 84), 3, 412, metrics) { index ->
            if (index < today) 0.6f else listOf(0f, 0.6f, 1.6f)[(index - today) % 3]
        }
        val before = layout(40)
        val after = layout(41)
        for (index in 0..84) {
            val a = 41 + index
            val b = 42 + index
            assertEquals(before.left[a], after.left[b])
            assertEquals(before.width[a], after.width[b])
            assertEquals(before.height[a], after.height[b])
            assertEquals(before.top[a] - before.top[41], after.top[b] - after.top[42])
        }
    }

    @Test
    fun binarySearchesMatchNaiveVisibilityWithNonMonotoneBottoms() {
        val random = Random(712)
        for (columns in 3..8) {
            val cells = arrange(List(200) { listOf(0.6f, 1f, 1.6f)[random.nextInt(3)] }, columns, 877)
            assertTrue((2 until cells.count).any {
                cells.top[it] + cells.height[it] < cells.top[it - 1] + cells.height[it - 1]
            })
            repeat(400) {
                val top = random.nextInt(-100, cells.total + 100)
                val bottom = top + random.nextInt(1, 1500)
                val expected = (0 until cells.count).filter { cells.top[it] < bottom && cells.top[it] + cells.height[it] > top }
                val actual = (cells.firstIntersecting(top) until cells.firstBelow(bottom)).filter {
                    cells.top[it] < bottom && cells.top[it] + cells.height[it] > top
                }
                assertEquals(expected, actual)
                assertEquals((0 until cells.count).firstOrNull { cells.top[it] > top } ?: cells.count, cells.firstBelow(top))
                assertEquals(
                    (0 until cells.count).firstOrNull { cells.top[it] + cells.height[it] > top } ?: cells.count,
                    cells.firstIntersecting(top)
                )
            }
        }
    }

    @Test(timeout = 5000)
    fun twentyThousandPicturesNeedOneShapeReadEachAndBoundedPacking() {
        for (count in listOf(10000, 20000)) {
            var reads = 0
            val cells = mosaicCells(listOf(count), 8, 1600, metrics) {
                reads++
                listOf(0f, 0.6f, 1.6f)[it % 3]
            }
            assertEquals(count, reads)
            assertEquals(count + 1, cells.count)
            assertTrue(cells.total > 0)
        }
    }
}
