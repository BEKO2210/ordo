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
}
