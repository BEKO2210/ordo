/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist

import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import io.mockk.verify
import me.zhanghai.android.files.R
import me.zhanghai.android.files.design.fileActionIcon
import me.zhanghai.android.files.filejob.NioTestFileSystem
import me.zhanghai.android.files.settings.HiddenFromView
import me.zhanghai.android.files.testing.useRobolectricApplication
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.nio.file.attribute.FileTime
import java.nio.file.attribute.PosixFileAttributes
import java.nio.file.attribute.PosixFilePermissions

@RunWith(RobolectricTestRunner::class)
class FileListHiddenFromViewTest {
    private val fs = NioTestFileSystem()
    @Before
    fun setUp() {
        useRobolectricApplication()
        mockkObject(HiddenFromView)
    }

    @After
    fun tearDown() {
        unmockkObject(HiddenFromView)
    }

    @Test
    fun hideListFilteringMatchesDotHiddenRules() {
        val visible = fakeFileItem("/storage/emulated/0/Download/keep.txt")
        val hiddenDot = fakeFileItem("/storage/emulated/0/Download/.secret").copy(isHidden = true)
        val userHidden = fakeFileItem("/storage/emulated/0/Download/junk")
        every { HiddenFromView.contains(userHidden.path) } returns true
        assertTrue(userHidden.omittedFromFileList(showHiddenFiles = false))
        assertFalse(userHidden.omittedFromFileList(showHiddenFiles = true))
        assertTrue(hiddenDot.omittedFromFileList(showHiddenFiles = false))
        assertEquals(1, listOf(hiddenDot, userHidden, visible).visibleInFileList(false).size)
    }

    @Test
    fun selectAllOnlySelectsRowsShownInTheList() {
        val visible = fakeFileItem("/storage/emulated/0/Download/keep.txt")
        val userHidden = fakeFileItem("/storage/emulated/0/Download/junk")
        every { HiddenFromView.contains(userHidden.path) } returns true
        val listener = mockk<FileListAdapter.Listener>(relaxed = true)
        val adapter = FileListAdapter(listener)
        adapter.sortOptions = FileSortOptions(FileSortOptions.By.NAME, FileSortOptions.Order.ASCENDING, true)
        adapter.replaceListAndIsSearching(listOf(visible, userHidden).visibleInFileList(false), isSearching = false)
        adapter.selectAllFiles()
        verify { listener.selectFiles(fileItemSetOf(visible), true) }
    }

    @Test
    fun trashArchiveAndVirtualListRejectHideActions() {
        assertFalse(fs.path(java.io.File("/storage/emulated/0/.OrdoTrash/files/x")).supportsHideFromView(false))
        assertFalse(fs.path(java.io.File("/storage/emulated/0")).supportsHideFromView(true))
    }

    @Test
    fun hidingHasItsOwnIcons() {
        fun icon(id: Int) = fileActionIcon(mockk { every { itemId } returns id })
        val icons = listOf(R.id.action_hide_from_view, R.id.action_unhide_from_view, R.id.action_properties).map(::icon)
        assertEquals(3, icons.toSet().size)
    }
}
