/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HistogramTest {
    @Test fun histogramBinsChannelsLuminanceAndHonoursStep() {
        val pixels = intArrayOf(
            0xff000000.toInt(), 0xffffffff.toInt(), 0xffff0000.toInt(), 0xff00ff00.toInt()
        )
        val histogram = histogramOf(pixels, 2)
        assertEquals(2, histogram.pixelCount)
        assertEquals(1, histogram.red[0])
        assertEquals(1, histogram.red[255])
        assertEquals(2, histogram.green[0])
        assertEquals(1, histogram.luminance[0])
        assertEquals(1, histogram.luminance[54])
        assertEquals(.5f, histogram.clippedShadows, 0f)
        assertEquals(0f, histogram.clippedHighlights, 0f)
    }

    @Test fun darkImageGetsPositiveExposure() {
        assertTrue(exposureForGrey(32) > 0f)
    }

    @Test fun lightImageGetsNegativeExposure() {
        assertTrue(exposureForGrey(220) < 0f)
    }

    @Test fun balancedImageNeedsAlmostNoExposure() {
        assertEquals(0f, exposureForGrey(118), .03f)
    }

    @Test fun automaticValuesStayConservativeAndWithinRecipeBounds() {
        for (grey in listOf(0, 1, 16, 128, 254, 255)) {
            val operations = autoAdjust(histogramOf(IntArray(10_000) { greyColor(grey) }, 1))
            val exposure = operations.filterIsInstance<ExposureOperation>().single()
            val tone = operations.filterIsInstance<ToneOperation>().single()
            val contrast = operations.filterIsInstance<ContrastOperation>().single()
            assertTrue(exposure.ev in -1.5f..1.5f)
            assertTrue(tone.highlights in -.2f .. .2f)
            assertTrue(tone.shadows in -.2f .. .2f)
            assertTrue(tone.whites in -.35f .. .35f)
            assertTrue(tone.blacks in -.35f .. .35f)
            assertTrue(contrast.factor in .9f..1.1f)
        }
    }

    private fun exposureForGrey(value: Int) = autoAdjust(
        histogramOf(IntArray(1_000) { greyColor(value) }, 1)
    ).filterIsInstance<ExposureOperation>().single().ev

    private fun greyColor(value: Int) =
        0xff000000.toInt() or (value shl 16) or (value shl 8) or value
}
