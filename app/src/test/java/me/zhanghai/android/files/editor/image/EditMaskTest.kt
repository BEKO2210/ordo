/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EditMaskTest {
    @Test
    fun linearGradientHasExactEdgesAndMidpoint() {
        val mask = LinearGradientMask(MaskPoint(0f, .5f), MaskPoint(1f, .5f))
        assertEquals(1f, mask.valueAt(0f, .5f), 0f)
        assertEquals(.5f, mask.valueAt(.5f, .5f), 0f)
        assertEquals(0f, mask.valueAt(1f, .5f), 0f)
    }

    @Test
    fun linearGradientBlendsAThreePixelGolden() {
        val input = PixelBuffer(3, 1, floatArrayOf(
            .25f, .25f, .25f, 1f, .25f, .25f, .25f, 1f, .25f, .25f, .25f, 1f
        ))
        val operation = LocalAdjustmentOperation(
            LinearGradientMask(MaskPoint(1f / 6f, .5f), MaskPoint(5f / 6f, .5f)),
            listOf(ExposureOperation(1f))
        )
        assertArrayEquals(floatArrayOf(
            .5f, .5f, .5f, 1f, .375f, .375f, .375f, 1f, .25f, .25f, .25f, 1f
        ), RecipeRenderer.render(input, EditRecipe(listOf(operation))).pixels, .000001f)
    }

    @Test
    fun radialGradientFeatherAndInvertAreExact() {
        val mask = RadialGradientMask(MaskPoint(.5f, .5f), .5f, .5f, feather = .5f)
        assertEquals(1f, mask.valueAt(.5f, .5f), 0f)
        assertEquals(.5f, mask.valueAt(.875f, .5f), .00001f)
        assertEquals(0f, mask.valueAt(1f, .5f), 0f)
        assertEquals(.5f, mask.copy(invert = true).valueAt(.875f, .5f), .00001f)
        assertEquals(1f, mask.copy(invert = true).valueAt(1f, .5f), 0f)
    }

    @Test
    fun brushStrokeCoverageSoftnessAndEraseFollowStrokeOrder() {
        val paint = BrushStroke(listOf(MaskPoint(.5f, .5f)), .2f, .5f)
        val painted = BrushMask(listOf(paint))
        assertEquals(1f, painted.valueAt(.5f, .5f), 0f)
        assertEquals(.5f, painted.valueAt(.575f, .5f), .02f)
        assertEquals(0f, painted.valueAt(.61f, .5f), 0f)
        val erased = BrushMask(listOf(
            paint, BrushStroke(listOf(MaskPoint(.5f, .5f)), .1f, 0f, erase = true)
        ))
        assertEquals(0f, erased.valueAt(.5f, .5f), 0f)
        assertTrue(erased.valueAt(.58f, .5f) > 0f)
    }

    @Test
    fun localMaskRenderingIsIndependentOfTileHeight() {
        val input = PixelBuffer(17, 11, FloatArray(17 * 11 * 4) { index ->
            if (index % 4 == 3) 1f else ((index * 13) % 70) / 100f
        })
        val operation = LocalAdjustmentOperation(
            BrushMask(listOf(BrushStroke(
                listOf(MaskPoint(.1f, .2f), MaskPoint(.9f, .8f)), .25f, .7f
            ))),
            listOf(ExposureOperation(.7f), ContrastOperation(1.2f))
        )
        val recipe = EditRecipe(listOf(operation))
        assertArrayEquals(
            RecipeRenderer.render(input, recipe, tileHeight = 100).pixels,
            RecipeRenderer.render(input, recipe, tileHeight = 2).pixels,
            0f
        )
    }

    @Test
    fun maskCoordinatesUseFrameAfterCropAndRotation() {
        val pixels = FloatArray(8 * 4 * 4) { index -> if (index % 4 == 3) 1f else .25f }
        val recipe = EditRecipe(listOf(
            CropOperation(0f, 0f, .5f, 1f),
            RotateOperation(quarterTurns = 1),
            LocalAdjustmentOperation(
                LinearGradientMask(MaskPoint(0f, .5f), MaskPoint(1f, .5f)),
                listOf(ExposureOperation(1f))
            )
        ))
        val rendered = RecipeRenderer.render(PixelBuffer(8, 4, pixels), recipe)
        assertEquals(4, rendered.width)
        assertEquals(4, rendered.height)
        val left = rendered.pixels[0]
        val right = rendered.pixels[(rendered.width - 1) * 4]
        assertTrue(left > right)
    }
}
