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

    @Test fun solidFieldsGiveNoEvidenceForAnExposureChange() {
        for (grey in listOf(0, 1, 16, 32, 118, 128, 220, 254, 255)) {
            assertTrue(autoAdjust(histogramOf(IntArray(100) { greyColor(grey) }, 1)).all { it.isNeutral() })
        }
    }

    // A well spread photo (every tone equally often) is left alone: it has detail at both ends.
    @Test fun evenlySpreadImageStaysUntouched() {
        val operations = autoAdjust(histogramOf(IntArray(256 * 40) { greyColor(it % 256) }, 1))
        assertEquals(0f, operations.filterIsInstance<ExposureOperation>().single().ev, .1f)
        assertEquals(1f, operations.filterIsInstance<ContrastOperation>().single().factor, .001f)
    }

    // Snow with a few dark trees.
    @Test fun snowStaysBright() {
        val snow = IntArray(10_000) { if (it % 10 == 0) greyColor(40) else greyColor(235) }
        val snowEv = autoAdjust(histogramOf(snow, 1)).filterIsInstance<ExposureOperation>().single().ev
        assertEquals(0f, snowEv, 0f)
    }

    // Backlit portrait: 40 % sky near white, 40 % face in shadow. Auto must not darken the face further.
    @Test fun backlitPortraitIsNotDarkened() {
        val pixels = IntArray(10_000) { when (it % 5) { 0, 1 -> greyColor(245); 2 -> greyColor(128); else -> greyColor(60) } }
        val ev = autoAdjust(histogramOf(pixels, 1)).filterIsInstance<ExposureOperation>().single().ev
        assertTrue(ev >= 0f)
    }

    private fun greyColor(value: Int) =
        0xff000000.toInt() or (value shl 16) or (value shl 8) or value
}
