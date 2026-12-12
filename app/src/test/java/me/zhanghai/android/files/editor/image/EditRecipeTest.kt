/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image

import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class EditRecipeTest {
    @Test
    fun saveLoadSaveIsByteIdenticalAndUnknownOperationIsReportedAndPreserved() {
        val json = """{"version":1,"operations":[{"type":"exposure","ev":1},{"z":2,"type":"future_mask","nested":{"b":2,"a":1}}]}"""
        val loaded = EditRecipe.parse(json)
        assertEquals(listOf("future_mask"), loaded.unknownOperationTypes)
        val firstSave = loaded.recipe.toJson()
        val secondSave = EditRecipe.parse(firstSave).recipe.toJson()
        assertEquals(firstSave, secondSave)
        val unknown = JSONObject(secondSave).getJSONArray("operations").getJSONObject(1)
        assertEquals(1, unknown.getJSONObject("nested").getInt("a"))
        assertEquals(2, unknown.getJSONObject("nested").getInt("b"))
        assertEquals(2, unknown.getInt("z"))
    }

    @Test
    fun everyKnownOperationRoundTrips() {
        val recipe = EditRecipe(listOf(
            CropOperation(0.1f, 0.2f, 0.9f, 0.8f), RotateOperation(1, 2.5f, false),
            FlipOperation(true, false), ExposureOperation(-0.5f), ContrastOperation(1.2f),
            WhiteBalanceOperation(0.1f, -0.2f),
            LevelsOperation(listOf(0f, 0.1f, 0.2f), listOf(1f, 0.9f, 0.8f), listOf(1f, 1.1f, 0.9f)),
            CurvesOperation(master = listOf(CurvePoint(0f, 0f), CurvePoint(0.5f, 0.6f), CurvePoint(1f, 1f))),
            HslOperation(List(8) { HslAdjustment(it.toFloat(), it / 100f, -it / 200f) }),
            VibranceSaturationOperation(0.2f, -0.1f), LutOperation("a".repeat(64), .75f)
        ))
        val saved = recipe.toJson()
        val loaded = EditRecipe.parse(saved)
        assertTrue(loaded.unknownOperationTypes.isEmpty())
        assertEquals(saved, loaded.recipe.toJson())
    }

    @Test(expected = IllegalArgumentException::class)
    fun futureRecipeVersionIsRejected() {
        EditRecipe.parse("""{"version":2,"operations":[]}""")
    }

    @Test
    fun craftedRecipesBeyondTheLimitsAreRefused() {
        fun recipe(operations: List<String>) = """{"version":1,"operations":[${operations.joinToString(",")}]}"""
        val exposure = """{"type":"exposure","ev":0.1}"""
        EditRecipe.parse(recipe(List(64) { exposure }))
        assertThrows(IllegalArgumentException::class.java) { EditRecipe.parse(recipe(List(65) { exposure })) }
        val rotate = """{"type":"rotate","quarter_turns":0,"angle_degrees":45,"crop_to_fit":false}"""
        EditRecipe.parse(recipe(List(2) { rotate }))
        assertThrows(IllegalArgumentException::class.java) { EditRecipe.parse(recipe(List(3) { rotate })) }
        val huge = """{"type":"rotate","quarter_turns":0,"angle_degrees":1e30,"crop_to_fit":true}"""
        assertThrows(IllegalArgumentException::class.java) { EditRecipe.parse(recipe(listOf(huge))) }
        val points = (0..32).joinToString(",") { "[${it / 32.0},${it / 32.0}]" }
        val identity = "[[0,0],[1,1]]"
        val curves = """{"type":"curves","master":[$points],"red":$identity,"green":$identity,"blue":$identity}"""
        assertThrows(IllegalArgumentException::class.java) { EditRecipe.parse(recipe(listOf(curves))) }
        val lut = """{"type":"lut","lut_id":"${"a".repeat(64)}","strength":1}"""
        assertThrows(IllegalArgumentException::class.java) { EditRecipe.parse(recipe(listOf(lut, lut))) }
    }

    @Test
    fun unknownLutRendersAsIdentityAndIsReported() {
        val input = PixelBuffer(1, 1, floatArrayOf(.1f, .2f, .3f, 1f))
        val id = "b".repeat(64)
        val missing = mutableListOf<String>()
        val rendered = RecipeRenderer.render(input, EditRecipe(listOf(LutOperation(id, 1f))),
            lutResolver = LutResolver { null }, onMissingLut = missing::add)
        assertArrayEquals(input.pixels, rendered.pixels, 0f)
        assertEquals(listOf(id), missing)
    }

    @Test
    fun aRotationThatWouldGrowPastTheRenderLimitIsRefused() {
        val recipe = EditRecipe(listOf(RotateOperation(angleDegrees = 45f, cropToFit = false)))
        RecipeRenderer.outputSize(ImageSize(8192, 6144), recipe)
        assertThrows(IllegalArgumentException::class.java) { RecipeRenderer.outputSize(ImageSize(20000, 20000), recipe) }
    }
}
