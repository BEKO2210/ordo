/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RecipeCopyPasteTest {
    @Test
    fun pasteWithoutCropAndRotationKeepsOtherOperationsInOrder() {
        val recipe = EditRecipe(
            listOf(
                ExposureOperation(0.5f),
                CropOperation(0.1f, 0.1f, 0.9f, 0.9f),
                ContrastOperation(1.2f),
                RotateOperation(quarterTurns = 1),
                FlipOperation(horizontal = true),
                HealOperation(listOf(BrushStroke(listOf(MaskPoint(.5f, .5f)), .1f, .5f))),
                WhiteBalanceOperation(0.2f, -0.1f)
            )
        )

        assertEquals(
            listOf(ExposureOperation(0.5f), ContrastOperation(1.2f), WhiteBalanceOperation(0.2f, -0.1f)),
            recipe.forPaste(includeCropAndRotation = false).operations
        )
        assertEquals(
            recipe.operations.filterNot { it is HealOperation },
            recipe.forPaste(includeCropAndRotation = true).operations
        )
    }

    @Test
    fun clipboardPersistsRecipeForANewStoreInstance() {
        val preferences = FakePreferences()
        val recipe = EditRecipe(listOf(ExposureOperation(1f), ContrastOperation(0.8f)))

        assertTrue(RecipeClipboardStore(preferences).copy(recipe))

        assertEquals(recipe, RecipeClipboardStore(preferences).load())
    }

    @Test
    fun batchCountsSuccessSkipAndFailureWithoutAborting() {
        val store = RecipeBatchStore<String> { target ->
            when (target) {
                "picture" -> true
                "unsupported" -> false
                "broken" -> error("cannot read")
                else -> error("unexpected")
            }
        }

        val result = applyRecipeBatch(listOf("picture", "unsupported", "broken"), store)

        assertEquals(1, result.done)
        assertEquals(1, result.skipped)
        assertEquals(1, result.failed.size)
        assertEquals("broken", result.failed.single().target)
        assertEquals("cannot read", result.failed.single().message)
    }

    @Test
    fun aPictureTooLargeForMemoryFailsAloneAndTheBatchGoesOn() {
        val store = RecipeBatchStore<String> { target ->
            if (target == "huge") throw OutOfMemoryError("too large") else true
        }

        val result = applyRecipeBatch(listOf("huge", "picture"), store)

        assertEquals(1, result.done)
        assertEquals("huge", result.failed.single().target)
    }

    private class FakePreferences : RecipeClipboardPreferences {
        private var value: String? = null

        override fun read(): String? = value
        override fun write(value: String): Boolean {
            this.value = value
            return true
        }
    }
}
