/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class EffectOperationsTest {
    private fun grey(linear: Float) = PixelBuffer(1, 1, floatArrayOf(linear, linear, linear, 1f))
    private fun luminance(buffer: PixelBuffer) = linearLuminance(buffer.pixels[0], buffer.pixels[1], buffer.pixels[2])

    @Test
    fun neutralValuesLeavePixelsUnchanged() {
        val input = PixelBuffer(3, 3, FloatArray(36) { (it % 11) / 10f })
        listOf(ToneOperation(), VignetteOperation(0f), GrainOperation(0f), SharpenOperation(0f)).forEach {
            assertArrayEquals(it.type, input.pixels, it.apply(input).pixels, 0f)
        }
    }

    @Test
    fun shadowsAndHighlightsLeaveBlackAndWhiteAloneAndActOnTheirBands() {
        val dark = srgbToLinear(.25f)
        val bright = srgbToLinear(.75f)
        val lifted = ToneOperation(shadows = 1f)
        assertArrayEquals(grey(0f).pixels, lifted.apply(grey(0f)).pixels, 0f)
        assertArrayEquals(grey(1f).pixels, lifted.apply(grey(1f)).pixels, 0.000001f)
        val darkGain = luminance(lifted.apply(grey(dark))) / dark
        val brightGain = luminance(lifted.apply(grey(bright))) / bright
        assertTrue("shadows lift the dark band more: $darkGain vs $brightGain", darkGain > 1.3f && darkGain > brightGain)
        val compressed = ToneOperation(highlights = -1f)
        assertArrayEquals(grey(1f).pixels, compressed.apply(grey(1f)).pixels, 0.000001f)
        assertTrue(luminance(compressed.apply(grey(bright))) < bright * .8f)
        assertTrue(luminance(compressed.apply(grey(dark))) > dark * .95f)
    }

    @Test
    fun blacksAndWhitesMoveTheEndPointsNeutrally() {
        val liftedBlack = ToneOperation(blacks = 1f).apply(PixelBuffer(1, 1, floatArrayOf(0.0005f, 0f, 0f, 1f))).pixels
        assertTrue("black is lifted", liftedBlack[1] > 0.005f)
        // A neutral offset: the red excess stays exactly the source difference instead of being amplified.
        assertEquals(0.0005f, liftedBlack[0] - liftedBlack[1], 0.0000001f)
        val pulledWhite = ToneOperation(whites = -1f).apply(grey(1f))
        assertTrue(luminance(pulledWhite) < .8f)
        assertArrayEquals(grey(0f).pixels, ToneOperation(whites = -1f).apply(grey(0f)).pixels, 0.000001f)
        // Values above 1 keep their headroom instead of being squashed to the table edge.
        val hdr = ToneOperation(whites = 1f, shadows = 1f).apply(grey(2f))
        assertArrayEquals(grey(2f).pixels, hdr.pixels, 0.000001f)
    }

    @Test
    fun toneLookupMatchesTheDirectFormula() {
        val input = PixelBuffer(9, 7, FloatArray(9 * 7 * 4) { index -> if (index % 4 == 3) 1f else ((index * 53) % 97) / 96f * 1.2f })
        val tone = ToneOperation(highlights = -.6f, shadows = .4f, whites = .3f, blacks = -.2f)
        val reference = tone.apply(input)
        val rendered = RecipeRenderer.render(input, EditRecipe(listOf(tone)))
        // 4096-entry tables are interpolated; the bound covers that approximation only.
        assertArrayEquals(reference.pixels, rendered.pixels, 0.0005f)
    }

    @Test
    fun vignetteDarkensCornersButNotTheCentre() {
        val flat = PixelBuffer(21, 15, FloatArray(21 * 15 * 4) { .5f })
        val result = VignetteOperation(-1f).apply(flat)
        val centre = result.pixels[((7 * 21) + 10) * 4]
        val corner = result.pixels[0]
        assertEquals(.5f, centre, 0.000001f)
        assertTrue("corner darker: $corner", corner < .2f)
        assertEquals(result.pixels[0], result.pixels[(20) * 4], 0.000001f)
        assertTrue(VignetteOperation(1f).apply(flat).pixels[0] > .9f)
    }

    @Test
    fun grainIsDeterministicZeroMeanAndAbsentInBlackAndWhite() {
        val mid = PixelBuffer(64, 64, FloatArray(64 * 64 * 4) { if (it % 4 == 3) 1f else .18f })
        val first = GrainOperation(1f).apply(mid)
        val second = GrainOperation(1f).apply(mid)
        assertArrayEquals(first.pixels, second.pixels, 0f)
        val deviations = first.pixels.filterIndexed { index, _ -> index % 4 == 0 }.map { it - .18f }
        assertTrue(deviations.any { it > .01f } && deviations.any { it < -.01f })
        assertEquals(0f, deviations.average().toFloat(), .005f)
        // Grey stays grey: the same offset lands on all three channels.
        assertEquals(first.pixels[0], first.pixels[1], 0f)
        assertArrayEquals(grey(0f).pixels, GrainOperation(1f).apply(grey(0f)).pixels, 0f)
        assertArrayEquals(grey(1f).pixels, GrainOperation(1f).apply(grey(1f)).pixels, 0f)
    }

    @Test
    fun sharpenIncreasesAnEdgeAndLeavesFlatAreasAndAlpha() {
        val pixels = FloatArray(6 * 3 * 4) { index -> if (index % 4 == 3) .7f else if ((index / 4) % 6 < 3) .2f else .8f }
        val result = SharpenOperation(1f).apply(PixelBuffer(6, 3, pixels))
        val leftFlat = result.pixels[(1 * 6 + 0) * 4]
        val leftEdge = result.pixels[(1 * 6 + 2) * 4]
        val rightEdge = result.pixels[(1 * 6 + 3) * 4]
        assertEquals(.2f, leftFlat, 0.000001f)
        assertTrue("dark side of the edge gets darker: $leftEdge", leftEdge < .2f)
        assertTrue("bright side gets brighter: $rightEdge", rightEdge > .8f)
        assertEquals(.7f, result.pixels[3], 0f)
    }

    @Test
    fun rendererMatchesTheBufferPathTileIndependently() {
        val input = PixelBuffer(13, 9, FloatArray(13 * 9 * 4) { index -> if (index % 4 == 3) 1f else ((index * 29) % 83) / 82f })
        val recipe = EditRecipe(listOf(SharpenOperation(.7f), VignetteOperation(-.5f, .4f, .6f), GrainOperation(.5f, 2f)))
        val reference = recipe.operations.fold(input) { pixels, operation -> operation.apply(pixels) }
        val single = RecipeRenderer.render(input, recipe, tileHeight = 100)
        val tiled = RecipeRenderer.render(input, recipe, tileHeight = 2)
        assertArrayEquals(reference.pixels, single.pixels, 0f)
        assertArrayEquals(single.pixels, tiled.pixels, 0f)
    }

    @Test
    fun recipeRoundTripsAndRefusesValuesOutOfRange() {
        val recipe = EditRecipe(listOf(
            ToneOperation(.1f, -.2f, .3f, -.4f), VignetteOperation(-.5f, .4f, .6f), GrainOperation(.3f, 2f), SharpenOperation(.25f)
        ))
        val json = recipe.toJson()
        assertEquals(recipe, EditRecipe.parse(json).recipe)
        assertEquals(json, EditRecipe.parse(json).recipe.toJson())
        assertThrows(IllegalArgumentException::class.java) {
            EditRecipe.parse("""{"version":1,"operations":[{"type":"sharpen","amount":0.5},{"type":"sharpen","amount":0.5}]}""")
        }
        listOf(
            """{"type":"tone","highlights":1.5,"shadows":0,"whites":0,"blacks":0}""",
            """{"type":"vignette","amount":0.5,"midpoint":2,"feather":0.5}""",
            """{"type":"grain","amount":0.5,"size":0.5}""",
            """{"type":"sharpen","amount":-1}"""
        ).forEach { operation ->
            assertThrows(operation, IllegalArgumentException::class.java) {
                EditRecipe.parse("""{"version":1,"operations":[$operation]}""")
            }
        }
    }

    @Test
    fun sharpenReadsEachUpstreamPixelOnce() {
        var reads = 0
        val source = object : LinearPixelSource {
            override val size = ImageSize(9, 7)
            override fun read(x: Int, y: Int, destination: FloatArray) {
                reads++
                destination.fill(((x * 7 + y * 3) % 10) / 10f); destination[3] = 1f
            }
        }
        RecipeRenderer.renderTo(source, EditRecipe(listOf(ExposureOperation(.3f), SharpenOperation(1f))), tileHeight = 2) { _, _, _ -> }
        assertEquals(9 * 7, reads)
    }
}
