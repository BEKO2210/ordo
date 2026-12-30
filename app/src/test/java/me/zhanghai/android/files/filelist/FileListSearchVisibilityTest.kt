/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist

import java.io.File
import me.zhanghai.android.files.filejob.NioTestFileSystem
import me.zhanghai.android.files.provider.common.WalkFileTreeSearchable
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import me.zhanghai.android.files.trash.Trash
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import me.zhanghai.android.files.testing.useRobolectricApplication

@RunWith(RobolectricTestRunner::class)
class FileListSearchVisibilityTest {
    @get:Rule val folder = TemporaryFolder()
    private val fs = NioTestFileSystem()

    @Before fun setUp() = useRobolectricApplication()

    @Test
    fun bothSearchesRespectTheChosenRootAndSkipNestedTrash() {
        val secret = folder.newFolder("outer", ".secret")
        val trash = folder.newFolder("outer", Trash.DIRECTORY_NAME, "files", "id")
        File(secret, "invoice.txt").writeText("needle")
        File(trash, "invoice-trashed.txt").writeText("needle")
        fun checkSearch(root: File, hidden: Boolean, expected: List<String>) {
            val names = mutableListOf<String>()
            WalkFileTreeSearchable.search(fs.path(root), "invoice", 0, hidden) { hits ->
                names += hits.map { it.fileName.toString() }
            }
            assertEquals(expected, names)
            val contents = mutableListOf<String>()
            ContentSearch("needle", false, true).search(fs.path(root), 0, hidden) { hits ->
                contents += hits.map { it.fileName.toString() }
            }
            assertEquals(expected, contents)
        }
        checkSearch(folder.root, false, emptyList())
        checkSearch(folder.root, true, listOf("invoice.txt"))
        checkSearch(secret, false, listOf("invoice.txt"))
    }

    @Test
    fun dotDirectoriesAndOrdoTrashSkipSearch() {
        val secret = fs.getPath("/storage/emulated/0/.secret")
        val trash = fs.getPath("/storage/emulated/0/${Trash.DIRECTORY_NAME}")
        assertTrue(secret.skipsFileListSearch(showHiddenFiles = false))
        assertFalse(secret.skipsFileListSearch(showHiddenFiles = true))
        assertTrue(trash.skipsFileListSearch(showHiddenFiles = true))
    }
}
