/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoAdjustTest {
    private fun rgb(r: Int, g: Int, b: Int) = -0x1000000 or (r shl 16) or (g shl 8) or b
    private fun grey(v: Int) = rgb(v, v, v)

    private fun ramp(low: Int, high: Int, tint: Int = 0) = IntArray(64 * 64) {
        val v = low + (high - low) * (it % 64) / 63
        rgb(v + tint, v, v - tint)
    }

    private fun Histogram.p(percent: Int): Int {
        var remaining = pixelCount * percent / 100
        return luminance.indexOfFirst { remaining -= it; remaining < 0 }
    }

    // Exercise the same prepared operations and output quantisation that the bitmap renderer uses.
    private fun checkPicture(
        name: String, pixels: IntArray, median: IntRange, span: IntRange, minColourGain: Float = 0f
    ): Histogram {
        val before = histogramOf(pixels, 1)
        val state = ImageEditorState()
        state.applyAuto(autoAdjust(before))
        val input = PixelBuffer(64, 64, FloatArray(pixels.size * 4) {
            val color = pixels[it / 4]
            if (it % 4 == 3) (color ushr 24) / 255f
            else srgbByteToLinear(color ushr (16 - 8 * (it % 4)) and 255)
        })
        val result = RecipeRenderer.render(input, state.recipe).pixels
        val after = histogramOf(IntArray(pixels.size) { i ->
            assertEquals(input.pixels[4 * i + 3], result[4 * i + 3], 0f)
            if (result[4 * i + 3] == 0f) 0 else rgb(
                linearToSrgbByte(result[4 * i]), linearToSrgbByte(result[4 * i + 1]),
                linearToSrgbByte(result[4 * i + 2])
            )
        }, 1)
        val spread = after.p(95) - after.p(5)
        assertTrue("$name median ${after.p(50)}", after.p(50) in median)
        assertTrue("$name spread $spread", spread in span)
        assertTrue("$name saturation", after.meanSaturation >= before.meanSaturation + minColourGain)
        assertTrue("$name highlights", after.clippedHighlights <= before.clippedHighlights + .0005f)
        assertTrue("$name shadows", after.clippedShadows <= before.clippedShadows + .0005f)
        for ((a, b) in listOf(before.red to after.red, before.green to after.green, before.blue to after.blue)) {
            for (end in listOf(0, 255)) assertTrue("$name channel $end", b[end] <= a[end] + 2)
        }
        assertTrue(state.recipe.operations.none { it is WhiteBalanceOperation })
        return after
    }

    @Test fun darkFlatAndItsTransparentCutoutGainLightContrastAndColour() {
        val dark = ramp(26, 92, 4)
        val full = checkPicture("flat", dark, 94..112, 100..130, .01f)
        for (i in 0 until 3072) dark[i] = 0x00ffffff
        val subject = checkPicture("cutout", dark, 94..112, 100..130, .01f)
        assertEquals(full.p(50), subject.p(50))
        assertEquals(1024, subject.pixelCount)
        assertTrue(autoAdjust(histogramOf(intArrayOf(0, 0x00ffffff), 1)).isEmpty())
    }

    @Test fun daylight() {
        checkPicture("bright flat", ramp(135, 195, 13), 166..180, 55..70, .005f)
        checkPicture("balanced", ramp(24, 232, 10), 127..133, 183..193)
        checkPicture("beach", ramp(110, 211, -22), 156..168, 88..105)
        checkPicture("snow", ramp(202, 250, -3), 223..230, 41..48)
        checkPicture("high key", ramp(150, 252), 200..205, 90..96)
        checkPicture("fog", ramp(148, 183, -2), 163..168, 29..35)
    }

    @Test fun lowKeyAndBacklight() {
        val night = ramp(2, 38)
        for (i in 0 until 80) night[i] = grey(255)
        checkPicture("lamps", night, 18..23, 31..36)
        checkPicture("low key", ramp(0, 78), 38..42, 69..75)
        val backlit = ramp(32, 77)
        for (i in 0 until 1536) backlit[i] = grey(235)
        checkPicture("backlight", backlit, 79..92, 178..195)
        val silhouette = IntArray(4096) { if (it < 2600) grey(7) else grey(218) }
        checkPicture("silhouette", silhouette, 6..8, 209..213)
    }

    @Test fun colourAndMonochrome() {
        val warm = checkPicture("warm", ramp(45, 205, 28), 125..134, 140..151)
        val cold = checkPicture("cold", ramp(45, 205, -28), 119..127, 140..151)
        assertTrue(warm.red.indexOfFirst { it > 0 } > warm.blue.indexOfFirst { it > 0 })
        assertTrue(cold.red.indexOfFirst { it > 0 } < cold.blue.indexOfFirst { it > 0 })
        val mono = checkPicture("black and white", ramp(26, 92), 94..112, 100..130)
        assertEquals(0f, mono.meanSaturation, 0f)
    }

    @Test fun aSmallSaturatedPatchCanVetoGlobalExposure() {
        val dark = ramp(26, 92, 4)
        for (i in 0 until 32) dark[i] = rgb(245, 50, 20)
        checkPicture("red patch", dark, 58..74, 56..80)
    }

    @Test fun safetySampleDoesNotSkipRepeatingColouredHighlights() {
        val dark = ramp(26, 92, 4)
        val stripes = IntArray(32768) { if (it % 256 == 0) rgb(245, 50, 20) else dark[it % dark.size] }
        val histogram = histogramOf(stripes, 1)
        assertTrue(histogram.sample.contains(rgb(245, 50, 20)))
        val auto = autoAdjust(histogram)
        assertEquals(0f, auto.filterIsInstance<ExposureOperation>().single().ev, 0f)
        assertEquals(auto, autoAdjust(histogramOf(stripes, 1)))
    }

    @Test fun sliderOrderManualSaturationAndSingleUndo() {
        val original = EditRecipe(listOf(ContrastOperation(1.2f), VibranceSaturationOperation(saturation = .12f)))
        val state = ImageEditorState(original)
        val auto = autoAdjust(histogramOf(ramp(26, 92, 4), 1))
        state.applyAuto(auto)
        assertEquals(auto.filterNot { it.isNeutral() }.map { it.type }, state.recipe.operations.map { it.type })
        assertEquals(.12f, (state.recipe.operations.first() as VibranceSaturationOperation).saturation, 0f)
        state.applyAuto(auto)
        assertTrue(state.undo())
        assertEquals(original, state.recipe)
        assertFalse(state.canUndo)
    }
}
