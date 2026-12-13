/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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

    @Test
    fun emptyRecipeReturnsSourceUnchanged() {
        val result = RecipeRenderer.render(input, EditRecipe(emptyList()))
        assertEquals(input.width, result.width)
        assertEquals(input.height, result.height)
        assertArrayEquals(input.pixels, result.pixels, 0f)
    }

    @Test
    fun lookupRendererMatchesReferenceOperations() {
        val lookupRecipe = EditRecipe(listOf(
            LevelsOperation(listOf(.05f, .1f, .15f), listOf(.9f, .95f, 1f), listOf(.8f, 1.2f, 1.6f)),
            CurvesOperation(
                master = listOf(CurvePoint(0f, 0f), CurvePoint(.35f, .2f), CurvePoint(1f, 1f)),
                red = listOf(CurvePoint(0f, 0f), CurvePoint(.7f, .8f), CurvePoint(1f, 1f))
            )
        ))
        val reference = lookupRecipe.operations.fold(input) { pixels, operation -> operation.apply(pixels) }
        val lookup = RecipeRenderer.render(input, lookupRecipe)
        // 4096-entry tables use linear interpolation; the bound covers only that float approximation.
        assertArrayEquals(reference.pixels, lookup.pixels, 0.000002f)
    }

    @Test
    fun curveLookupContainsExactReferenceSamples() {
        val points = listOf(CurvePoint(0f, 0f), CurvePoint(.2f, .1f), CurvePoint(.65f, .85f), CurvePoint(1f, 1f))
        val lookup = buildCurveLookup(points)
        lookup.values.forEachIndexed { index, value ->
            val x = lookup.minimum + (lookup.maximum - lookup.minimum) * index / lookup.values.lastIndex
            assertEquals(curveReference(x, points), value, 0f)
        }
    }

    @Test
    fun levelsLookupTracksReferenceAcrossDarkGradient() {
        val gradient = PixelBuffer(8191, 1, FloatArray(8191 * 4).also { pixels ->
            for (index in 0 until 8191) {
                val value = index / 8190f
                pixels[index * 4] = value
                pixels[index * 4 + 1] = value
                pixels[index * 4 + 2] = value
                pixels[index * 4 + 3] = 1f
            }
        })
        val operation = LevelsOperation(gamma = listOf(.5f, 1.25f, 2f))
        val reference = operation.apply(gradient)
        val lookup = RecipeRenderer.render(gradient, EditRecipe(listOf(operation)))
        assertArrayEquals(reference.pixels, lookup.pixels, 0.000002f)
    }

    @Test
    fun healRemovesSyntheticSpotDeterministicallyAcrossTileHeights() {
        val width = 64
        val height = 48
        fun gradient(withSpot: Boolean) = PixelBuffer(width, height, FloatArray(width * height * 4).also { pixels ->
            for (y in 0 until height) for (x in 0 until width) {
                val offset = (y * width + x) * 4
                pixels[offset] = .1f + x / width.toFloat() * .6f
                pixels[offset + 1] = .15f + y / height.toFloat() * .5f
                pixels[offset + 2] = .25f + (x + y) / (width + height).toFloat() * .4f
                pixels[offset + 3] = 1f
                if (withSpot && x in 30..32 && y in 23..25) {
                    pixels[offset] = 1f; pixels[offset + 1] = .02f; pixels[offset + 2] = .02f
                }
            }
        })
        val recipe = EditRecipe(listOf(HealOperation(listOf(BrushStroke(
            listOf(MaskPoint(31.5f / width, 24.5f / height)), .14f, .35f
        )))))
        val singleRows = RecipeRenderer.render(gradient(true), recipe, tileHeight = 1)
        val wideRows = RecipeRenderer.render(gradient(true), recipe, tileHeight = 64)
        val repeated = RecipeRenderer.render(gradient(true), recipe, tileHeight = 7)
        assertArrayEquals(singleRows.pixels, wideRows.pixels, 0f)
        assertArrayEquals(
            RecipeRenderer.deterministicBytes(singleRows),
            RecipeRenderer.deterministicBytes(repeated)
        )
        val clean = gradient(false)
        var squaredError = 0.0
        for (y in 23..25) for (x in 30..32) for (channel in 0..2) {
            val offset = (y * width + x) * 4 + channel
            val difference = singleRows.pixels[offset] - clean.pixels[offset]
            squaredError += difference * difference
        }
        assertTrue(squaredError / 27 < .0005)
    }
}
