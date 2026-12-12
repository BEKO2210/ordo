/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class RecipeRendererTest {
    private val input = PixelBuffer(7, 5, FloatArray(7 * 5 * 4) { index -> ((index * 37) % 101) / 100f })
    private val recipe = EditRecipe(listOf(
        ExposureOperation(0.25f), CropOperation(0.1f, 0f, 0.9f, 1f), RotateOperation(1, 7f, false),
        HslOperation(List(8) { if (it == 2) HslAdjustment(3f, 0.05f, -0.02f) else HslAdjustment() }),
        FlipOperation(vertical = true)
    ))

    @Test
    fun tiledEqualsSingleTile() {
        val single = RecipeRenderer.render(input, recipe, ImageSize(8, 6), tileHeight = 100)
        val tiled = RecipeRenderer.render(input, recipe, ImageSize(8, 6), tileHeight = 2)
        assertEquals(single.width, tiled.width)
        assertEquals(single.height, tiled.height)
        assertArrayEquals(single.pixels, tiled.pixels, 0f)
    }

    @Test
    fun repeatedRenderingIsByteIdentical() {
        val first = RecipeRenderer.deterministicBytes(RecipeRenderer.render(input, recipe, tileHeight = 2))
        val second = RecipeRenderer.deterministicBytes(RecipeRenderer.render(input, recipe, tileHeight = 3))
        assertArrayEquals(first, second)
    }
}
