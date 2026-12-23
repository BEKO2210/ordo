/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeLayoutTest {
    @Test fun homeScrollPadding_barAtBottomReservesItsHeightBelow() {
        assertEquals(24 to 16 + 48 + 100, homeScrollPadding(true, 24, 48, 100, 16))
        assertEquals(24 + 100 to 16 + 48, homeScrollPadding(false, 24, 48, 100, 16))
    }

    @Test fun homeCategoryColumns_phoneIsThree() {
        assertEquals(3, homeCategoryColumns(360))
        assertEquals(3, homeCategoryColumns(599))
    }

    @Test fun homeCategoryColumns_phoneTooNarrowForATitleIsTwo() {
        assertEquals(2, homeCategoryColumns(320))
        assertEquals(2, homeCategoryColumns(320, 1.3f))
        assertEquals(3, homeCategoryColumns(360, 1f))
        assertEquals(2, homeCategoryColumns(360, 1.3f))
        assertEquals(3, homeCategoryColumns(412, 1.15f))
        assertEquals(3, homeCategoryColumns(599, 1.3f))
        // Tablets keep their own rule.
        assertEquals(homeCategoryColumns(700), homeCategoryColumns(700, 2f))
    }

    @Test fun homeCategoryColumns_tabletSteps() {
        assertEquals(3, homeCategoryColumns(600))
        assertEquals(4, homeCategoryColumns(839))
        assertEquals(4, homeCategoryColumns(840))
        assertEquals(5, homeCategoryColumns(924))
        assertEquals(6, homeCategoryColumns(1480))
    }

    @Test fun tabletGrids_keepAtLeast148DpForTileContent() {
        for (width in 600..2000) {
            for (columns in listOf(homeCategoryColumns(width), homeRecentColumns(width))) {
                val tileWidth = (width - 2 * 13) / columns - 2 * 8
                assertTrue("$width dp with $columns columns gives $tileWidth dp", tileWidth >= 148)
            }
        }
    }

    private fun spans(count: Int, columns: Int) = (0 until count).map { homeTileSpanSize(it, count, columns) }
    private fun strips(count: Int, columns: Int) = (0 until count).filter { homeTileIsStrip(it, count, columns) }

    @Test fun homeTileSpans_fullRowsStaySquare() {
        assertEquals(6, homeTileSpanCount(3))
        assertEquals(List(9) { 2 }, spans(9, 3))
        assertEquals(emptyList<Int>(), strips(9, 3))
        assertEquals(60, homeTileSpanCount(6))
        assertEquals(List(12) { 10 }, spans(12, 6))
        assertEquals(emptyList<Int>(), strips(12, 6))
        assertEquals(emptyList<Int>(), spans(0, 3))
    }

    @Test fun homeTileSpans_lastRowSharesTheFullWidthAsStrips() {
        // Today's phone: 3 x 3 squares, then the trash across the whole width.
        assertEquals(List(9) { 2 } + 6, spans(10, 3))
        assertEquals(listOf(9), strips(10, 3))
        assertEquals(List(6) { 2 } + listOf(3, 3), spans(8, 3))
        assertEquals(listOf(6, 7), strips(8, 3))
        assertEquals(List(6) { 2 } + 6, spans(7, 3))
        assertEquals(listOf(6), strips(7, 3))
        assertEquals(List(6) { 10 } + List(5) { 12 }, spans(11, 6))
        assertEquals((6..10).toList(), strips(11, 6))
        assertEquals(listOf(6), spans(1, 3))
        assertEquals(listOf(0), strips(1, 3))
    }

    @Test fun homeTileSpans_everyRowFillsTheSpanCount() {
        for (columns in 3..6) {
            for (count in 0..40) {
                val all = spans(count, columns)
                val full = count / columns * columns
                all.take(full).chunked(columns).forEach { assertEquals(homeTileSpanCount(columns), it.sum()) }
                if (count > full) assertEquals(homeTileSpanCount(columns), all.drop(full).sum())
            }
        }
    }

    @Test fun homeRecentColumns_phoneUnchanged() {
        assertEquals(4, homeRecentColumns(360))
        assertEquals(4, homeRecentColumns(599))
    }

    @Test fun homeRecentColumns_widerShowsMoreColumns() {
        assertEquals(3, homeRecentColumns(600))
        assertEquals(4, homeRecentColumns(840))
        assertEquals(5, homeRecentColumns(924))
        assertEquals(8, homeRecentColumns(1480))
    }

    @Test fun homeRecentNames_useTwoLinesOnlyOnTablets() {
        assertEquals(1, homeRecentNameLines(599))
        assertEquals(2, homeRecentNameLines(600))
    }

    @Test fun homeRecentGridRows_shortLandscapePhoneIsOneRow() {
        // Galaxy S21 at 560 dpi, landscape: about 309 dp tall.
        assertEquals(1, homeRecentGridRows(309))
        assertEquals(1, homeRecentGridRows(479))
        assertEquals(2, homeRecentGridRows(480))
        assertEquals(2, homeRecentGridRows(686))
        assertEquals(2, homeRecentGridRows(800))
    }

    @Test fun homeQuickAccessColumns() {
        assertEquals(3, homeQuickAccessColumns(400))
        assertEquals(5, homeQuickAccessColumns(600))
        assertEquals(8, homeQuickAccessColumns(840))
    }

    @Test fun homeStorageColumns() {
        assertEquals(1, homeStorageColumns(1000, 1))
        assertEquals(1, homeStorageColumns(800, 5))
        assertEquals(2, homeStorageColumns(840, 2))
        assertEquals(2, homeStorageColumns(1200, 3))
    }

    @Test
    fun glassAtTheTopFollowsTheScrolledDistance() {
        assertEquals(0f, homeHeaderGlassAmount(false, 0, 1000, 60f))
        assertEquals(0.5f, homeHeaderGlassAmount(false, 30, 1000, 60f))
        assertEquals(1f, homeHeaderGlassAmount(false, 400, 1000, 60f))
    }

    @Test
    fun glassAtTheBottomFollowsThePageLeftBelow() {
        // Page not scrolled: content lies under the bar, so it is glass from the start.
        assertEquals(1f, homeHeaderGlassAmount(true, 0, 1000, 60f))
        assertEquals(0.5f, homeHeaderGlassAmount(true, 970, 1000, 60f))
        // Scrolled to the end: the last row sits above the bar, the bar is flat.
        assertEquals(0f, homeHeaderGlassAmount(true, 1000, 1000, 60f))
        // A page shorter than the screen never reaches under the bar.
        assertEquals(0f, homeHeaderGlassAmount(true, 0, -200, 60f))
    }

    /** Belkis: all tiles the same size. Nine of them fill their rows on every phone and tablet. */
    @Test
    fun goldenTilesFillTheirRows() {
        for (width in listOf(360, 384, 412, 430, 600, 673, 800, 840, 1056, 1280, 1691)) {
            assertEquals("$width dp", 0, 9 % homeGoldenColumns(9, width))
        }
        assertEquals(3, homeGoldenColumns(9, 412))
        assertEquals(9, homeGoldenColumns(9, 1056))
        // Large text gets wider tiles; a number that fits no row shares the last one.
        assertEquals(2, homeGoldenColumns(9, 360, 1.5f))
        assertEquals(3, homeGoldenColumns(7, 412))
    }

    @Test
    fun sectionOrder_followsWhatIsStored() {
        assertEquals(HomeSection.entries, homeSectionOrder("recent,categories,storage,quick_access"))
        assertEquals(
            listOf(HomeSection.STORAGE, HomeSection.QUICK_ACCESS, HomeSection.RECENT, HomeSection.CATEGORIES),
            homeSectionOrder("storage,quick_access,recent,categories")
        )
    }

    @Test
    fun sectionOrder_dropsUnknownIdsIgnoresRepeatsAndAppendsWhatIsMissing() {
        assertEquals(HomeSection.entries, homeSectionOrder(""))
        assertEquals(HomeSection.entries, homeSectionOrder("old,,RECENT, storage"))
        assertEquals(
            listOf(HomeSection.STORAGE, HomeSection.RECENT, HomeSection.CATEGORIES, HomeSection.QUICK_ACCESS),
            homeSectionOrder("storage,old,storage,recent,storage")
        )
        assertEquals(
            listOf(HomeSection.QUICK_ACCESS, HomeSection.RECENT, HomeSection.CATEGORIES, HomeSection.STORAGE),
            homeSectionOrder("quick_access")
        )
    }
}
