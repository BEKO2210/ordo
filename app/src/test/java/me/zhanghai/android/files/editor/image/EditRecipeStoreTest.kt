/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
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

    @Test
    fun oversizedRecipeFileIsRefusedUnread() {
        val directory = temporaryFolder.newFolder("big")
        val original = directory.resolve("image.jpg").also { it.writeBytes(byteArrayOf(1)) }
        directory.resolve("image.jpg.ordo-edit.json").writeBytes(ByteArray((MAX_RECIPE_FILE_BYTES + 1).toInt()) { ' '.code.toByte() })
        val store = EditRecipeStore(temporaryFolder.newFolder("private-big").toPath())
        assertThrows(IllegalArgumentException::class.java) { store.load(original.toPath()) }
    }
}
