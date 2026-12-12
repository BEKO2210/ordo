/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class EditRecipeStoreTest {
    @get:Rule val temporaryFolder = TemporaryFolder()

    @Test
    fun writableOriginalGetsAtomicSiblingWithoutChangingOriginal() {
        val directory = temporaryFolder.newFolder("pictures")
        val original = directory.resolve("image.jpg").also { it.writeBytes(byteArrayOf(1, 2, 3)) }
        val privateDirectory = temporaryFolder.newFolder("private").toPath()
        val store = EditRecipeStore(privateDirectory)
        val recipe = EditRecipe(listOf(ExposureOperation(1f)))

        val sidecar = store.save(original.toPath(), recipe)

        assertEquals("image.jpg.ordo-edit.json", sidecar.fileName.toString())
        assertTrue(sidecar.toFile().isFile)
        assertArrayEquals(byteArrayOf(1, 2, 3), original.readBytes())
        assertEquals(recipe.toJson(), store.load(original.toPath())!!.recipe.toJson())
    }
}
