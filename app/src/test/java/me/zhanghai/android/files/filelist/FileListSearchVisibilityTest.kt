/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist

import java8.nio.file.Paths
import me.zhanghai.android.files.trash.Trash
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FileListSearchVisibilityTest {
    @Test
    fun dotDirectoriesAndOrdoTrashSkipSearch() {
        val secret = Paths.get("/storage/emulated/0/.secret")
        val trash = Paths.get("/storage/emulated/0/${Trash.DIRECTORY_NAME}")
        assertTrue(secret.skipsFileListSearch(showHiddenFiles = false))
        assertFalse(secret.skipsFileListSearch(showHiddenFiles = true))
        assertTrue(trash.skipsFileListSearch(showHiddenFiles = true))
    }
}