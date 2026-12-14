/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.image

import java.io.File
import me.zhanghai.android.files.editor.image.EditRecipe
import me.zhanghai.android.files.editor.image.ExposureOperation
import me.zhanghai.android.files.file.AppPrivateStorage
import me.zhanghai.android.files.file.isAppPrivateFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** Share in the viewer: which pictures ask for the version, and the cache file the edited one is written to. */
@RunWith(RobolectricTestRunner::class)
class EditedShareTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun aSavedEditAsksAndNoneSharesTheOriginalDirectly() {
        assertTrue(shareAsksForVersion(EditRecipe(listOf(ExposureOperation(1f)))))
        assertFalse(shareAsksForVersion(EditRecipe(emptyList())))
        assertFalse(shareAsksForVersion(null))
    }

    @Test
    fun theCacheFileKeepsTheExportNameAndEmptiesTheFolderFirst() {
        val directory = File(folder.root, AppPrivateStorage.SHARED_EDITS_DIRECTORY)
        val first = sharedEditFile(directory, "a", "jpg").apply { writeText("old") }
        File(directory, "sub").mkdirs()
        val second = sharedEditFile(directory, "b", "png")
        assertEquals(File(directory, "b-bearbeitet.png"), second)
        assertFalse(first.exists())
        assertTrue(directory.isDirectory)
        assertEquals(0, directory.list()!!.size)
    }

    @Test
    fun theSameNameReplacesTheEarlierShare() {
        val directory = File(folder.root, "shared-edits")
        sharedEditFile(directory, "a", "jpg").writeText("old")
        val again = sharedEditFile(directory, "a", "jpg")
        assertEquals("a-bearbeitet.jpg", again.name)
        assertFalse(again.exists())
    }

    @Test
    fun theProviderHandsOutTheSharedEditsFolderAndNothingElseOfTheCache() {
        val context = RuntimeEnvironment.getApplication()
        val cache = File(context.applicationInfo.dataDir, "cache")
        val shared = File(cache, "${AppPrivateStorage.SHARED_EDITS_DIRECTORY}/a-bearbeitet.jpg").path
        assertFalse(context.isAppPrivateFile(shared, allowShared = true))
        assertTrue(context.isAppPrivateFile(shared, allowShared = false))
        assertTrue(context.isAppPrivateFile(File(cache, "other.jpg").path, allowShared = true))
    }
}
