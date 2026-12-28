/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist

import java.io.File
import me.zhanghai.android.files.file.loadFileItem
import me.zhanghai.android.files.filejob.NioTestFileSystem
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.util.valueCompat
import me.zhanghai.android.files.testing.useRobolectricApplication
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class FolderContentsHiddenTest {
    @get:Rule val temporary = TemporaryFolder()
    private val fs = NioTestFileSystem()
    private var oldHidden = false

    @Before
    fun setUp() {
        useRobolectricApplication()
        oldHidden = Settings.FILE_LIST_SHOW_HIDDEN_FILES.valueCompat
        Settings.FILE_LIST_SHOW_HIDDEN_FILES.putValue(false)
    }

    @After
    fun tearDown() {
        Settings.FILE_LIST_SHOW_HIDDEN_FILES.putValue(oldHidden)
    }

    @Test
    fun folderWithOnlyDotEntriesReportsHiddenCount() {
        val dir = temporary.newFolder("project")
        File(dir, ".env").writeText("x")
        val item = fs.path(dir).loadFileItem()
        assertTrue(FolderContents.hasOnlyHiddenChildren(item))
        val contents = kotlinx.coroutines.runBlocking { FolderContents.load(item) }
        assertEquals(0, contents.count)
        assertEquals(1, contents.hiddenOnlyCount)
    }
}