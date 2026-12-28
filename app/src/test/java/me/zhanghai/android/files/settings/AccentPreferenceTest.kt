/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.settings

import org.junit.Assert.assertEquals
import org.junit.Test

class AccentPreferenceTest {
    @Test
    fun swatchesUseOneBalancedLineWhenTheyFit() {
        assertEquals(6, SwatchRows.perLine(count = 6, width = 330, cell = 55))
        assertEquals(7, SwatchRows.perLine(count = 7, width = 385, cell = 55))
        assertEquals(10, SwatchRows.perLine(count = 10, width = 505, cell = 55, pitch = 50))
    }

    @Test
    fun swatchesSplitIntoBalancedLinesInsteadOfLeavingAnOrphan() {
        assertEquals(3, SwatchRows.perLine(count = 6, width = 220, cell = 55))
        assertEquals(4, SwatchRows.perLine(count = 7, width = 220, cell = 55))
        assertEquals(2, SwatchRows.perLine(count = 5, width = 110, cell = 55))
        for (width in listOf(305, 360, 412, 504)) {
            assertEquals(5, SwatchRows.perLine(count = 10, width = width, cell = 55, pitch = 50))
        }
    }

    @Test
    fun swatchLayoutHandlesUnboundedAndInvalidMeasurements() {
        assertEquals(6, SwatchRows.perLine(count = 6, width = 0, cell = 55))
        assertEquals(1, SwatchRows.perLine(count = 0, width = 100, cell = 55))
        assertEquals(1, SwatchRows.perLine(count = 6, width = 100, cell = 0))
        assertEquals(1, SwatchRows.perLine(count = 6, width = 20, cell = 55))
    }

    @Test
    fun swatchesMayStandCloserThanTheirFieldsAreWide() {
        // The width of a card on a phone of 360 dp: twelve in two lines, 52 dp apart.
        assertEquals(6, SwatchRows.perLine(count = 12, width = 317, cell = 55, pitch = 48))
        assertEquals(4, SwatchRows.perLine(count = 12, width = 294, cell = 55, pitch = 48))
        assertEquals(1, SwatchRows.perLine(count = 12, width = 20, cell = 55, pitch = 48))
    }
}
