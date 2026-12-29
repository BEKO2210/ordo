/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import io.mockk.every
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkObject
import io.mockk.unmockkStatic
import java.io.File
import java.io.IOException
import java8.nio.file.Path
import me.zhanghai.android.files.editor.image.EditRecipeStore
import me.zhanghai.android.files.provider.linux.isLinuxPath
import me.zhanghai.android.files.provider.linux.LinuxCopyMove
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class RenameRecipeFileJobTest : FileJobTestBase() {
    @Before
    fun useLocalRecipes() {
        mockkStatic("me.zhanghai.android.files.provider.linux.LinuxPathKt")
        every { any<Path>().isLinuxPath } returns true
    }

    @After
    fun restoreLocalPaths() = unmockkStatic("me.zhanghai.android.files.provider.linux.LinuxPathKt")

    @Test
    fun renamingAPictureNeverReplacesAnOrphanRecipeOrItsBackup() {
        for (ending in listOf(EditRecipeStore.SUFFIX, EditRecipeStore.SUFFIX + ".bak")) {
            val directory = dir(if (ending.endsWith(".bak")) "backup" else "recipe")
            val picture = file("a.jpg", "picture", directory)
            file("a.jpg${EditRecipeStore.SUFFIX}", "source edit", directory)
            file("a.jpg${EditRecipeStore.SUFFIX}.bak", "source backup", directory)
            file("b.jpg$ending", "other edit", directory)
            val before = tree(directory).values.sorted()
            val prompts = ScriptedPrompts().apply { answerErrors(FileJobErrorAction.NEGATIVE) }

            RenameFileJob(picture.path(), "b.jpg").runJobOk(prompts)

            assertTrue(prompts.errors.isEmpty())
            assertEquals(before, tree(directory).values.sorted())
            assertFalse(picture.exists())
            assertEquals("picture", File(directory, "b.jpg").readText())
            assertEquals("source edit", File(directory, "b.jpg${EditRecipeStore.SUFFIX}").readText())
        }
    }

    @Test
    fun aRecipePublishFailureKeepsTheOriginalPictureAndItsEditsTogether() {
        val directory = dir("pictures")
        val picture = file("a.jpg", "picture", directory)
        file("a.jpg${EditRecipeStore.SUFFIX}", "edit", directory)
        val before = tree(directory)
        val prompts = ScriptedPrompts().apply { answerErrors(FileJobErrorAction.NEGATIVE) }
        mockkObject(LinuxCopyMove)
        try {
            every { LinuxCopyMove.syncDirectoryOf("${directory.path}/") } throws IOException("Sync failed")

            RenameFileJob(picture.path(), "b.jpg").runJobOk(prompts)

            assertEquals(1, prompts.errors.size)
            assertEquals(before, tree(directory))
        } finally {
            unmockkObject(LinuxCopyMove)
        }
    }
    @Test
    fun anUneditedFileCanBeRenamedWithoutInheritingAnOrphanRecipe() {
        val directory = dir("unedited")
        val picture = file("a.jpg", "picture", directory)
        file("b.jpg${EditRecipeStore.SUFFIX}", "orphan edit", directory)
        val prompts = ScriptedPrompts()

        RenameFileJob(picture.path(), "b.jpg").runJobOk(prompts)

        assertTrue(prompts.errors.isEmpty())
        assertEquals("picture", File(directory, "b.jpg").readText())
        assertFalse(File(directory, "b.jpg${EditRecipeStore.SUFFIX}").exists())
        assertFalse(File(directory, "b.jpg${EditRecipeStore.SUFFIX}.bak").exists())
        assertEquals("orphan edit", File(directory, "b.jpg${EditRecipeStore.SUFFIX}.bak.1").readText())
    }

}
