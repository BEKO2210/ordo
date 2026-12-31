/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.home

import androidx.appcompat.widget.PopupMenu
import java8.nio.file.Paths
import java8.nio.file.spi.FileSystemProvider
import me.zhanghai.android.files.R
import me.zhanghai.android.files.navigation.BookmarkDirectory
import me.zhanghai.android.files.navigation.BookmarkDirectories
import me.zhanghai.android.files.navigation.StandardDirectorySettings
import me.zhanghai.android.files.provider.linux.LinuxFileSystemProvider
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.testing.useRobolectricApplication
import me.zhanghai.android.files.util.valueCompat
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class QuickAccessRemovalTest {
    @Before
    fun setUp() {
        useRobolectricApplication()
        runCatching { FileSystemProvider.installDefaultProvider(LinuxFileSystemProvider) }
        Settings.BOOKMARK_DIRECTORIES.putValue(emptyList())
        Settings.STANDARD_DIRECTORY_SETTINGS.putValue(emptyList())
    }

    @After
    fun tearDown() {
        Settings.BOOKMARK_DIRECTORIES.putValue(emptyList())
        Settings.STANDARD_DIRECTORY_SETTINGS.putValue(emptyList())
    }

    @Test
    fun bookmarkMenuShowsOpenRenameAndRemove() {
        val item = bookmark("Mine")
        val menu = PopupMenu(RuntimeEnvironment.getApplication(), android.widget.TextView(RuntimeEnvironment.getApplication()))
            .apply { inflate(R.menu.home_quick_access); QuickAccessRemoval.configureMenu(this.menu, item) }
        assertEquals(
            listOf(R.id.action_open, R.id.action_open_in_new_task, R.id.action_rename, R.id.action_remove_from_quick_access),
            QuickAccessRemoval.visibleActionIds(item)
        )
        assertTrue(menu.menu.findItem(R.id.action_rename).isVisible)
    }

    @Test
    fun standardFolderMenuOffersBothWaysToOpenButNoRename() {
        val item = standard("Download")
        val menu = PopupMenu(RuntimeEnvironment.getApplication(), android.widget.TextView(RuntimeEnvironment.getApplication()))
            .apply { inflate(R.menu.home_quick_access); QuickAccessRemoval.configureMenu(this.menu, item) }
        assertEquals(
            listOf(R.id.action_open, R.id.action_open_in_new_task, R.id.action_remove_from_quick_access),
            QuickAccessRemoval.visibleActionIds(item)
        )
        assertFalse(menu.menu.findItem(R.id.action_rename).isVisible)
    }

    @Test
    fun removingABookmarkDropsItFromSettingsAndUndoRestoresPlaceAndName() {
        val first = BookmarkDirectory("First", Paths.get("/storage/emulated/0/First"))
        val second = BookmarkDirectory("Second", Paths.get("/storage/emulated/0/Second"))
        BookmarkDirectories.add(first)
        BookmarkDirectories.add(second)
        val item = QuickAccessItem("Second", second.path, R.drawable.directory_icon_white_24dp, QuickAccessKind.Bookmark(second))
        val undo = QuickAccessRemoval.remove(item)
        assertEquals(1, Settings.BOOKMARK_DIRECTORIES.valueCompat.size)
        QuickAccessRemoval.undo(undo)
        assertEquals(listOf(first, second), Settings.BOOKMARK_DIRECTORIES.valueCompat)
        assertEquals("Second", Settings.BOOKMARK_DIRECTORIES.valueCompat.last().name)
    }

    @Test
    fun disablingAStandardFolderLeavesOtherSettingsAndUndoTurnsItBackOn() {
        Settings.STANDARD_DIRECTORY_SETTINGS.putValue(
            listOf(StandardDirectorySettings("Download", null, true), StandardDirectorySettings("DCIM", null, true))
        )
        val item = standard("Download")
        val undo = QuickAccessRemoval.remove(item) as QuickAccessRemoval.Undo.Standard
        assertFalse(Settings.STANDARD_DIRECTORY_SETTINGS.valueCompat.first { it.id == "Download" }.isEnabled)
        assertTrue(Settings.STANDARD_DIRECTORY_SETTINGS.valueCompat.first { it.id == "DCIM" }.isEnabled)
        QuickAccessRemoval.undo(undo)
        assertTrue(Settings.STANDARD_DIRECTORY_SETTINGS.valueCompat.first { it.id == "Download" }.isEnabled)
    }

    /** A tile stays on screen until home has loaded again: a second removal then must find nothing to undo. */
    @Test
    fun aRemovedEntryIsNotThereUntilItIsUndone() {
        Settings.STANDARD_DIRECTORY_SETTINGS.putValue(listOf(StandardDirectorySettings("Download", null, true)))
        val project = BookmarkDirectory("Project", Paths.get("/storage/emulated/0/Project"))
        BookmarkDirectories.add(project)
        val tile = QuickAccessItem("Project", project.path, R.drawable.directory_icon_white_24dp, QuickAccessKind.Bookmark(project))
        for (item in listOf(tile, standard("Download"))) {
            assertTrue(QuickAccessRemoval.isThere(item))
            val undo = QuickAccessRemoval.remove(item)
            assertFalse(QuickAccessRemoval.isThere(item))
            QuickAccessRemoval.undo(undo)
            assertTrue(QuickAccessRemoval.isThere(item))
        }
    }

    private fun bookmark(name: String) =
        QuickAccessItem(name, Paths.get("/storage/emulated/0/$name"), R.drawable.directory_icon_white_24dp,
            QuickAccessKind.Bookmark(BookmarkDirectory(name, Paths.get("/storage/emulated/0/$name"))))

    private fun standard(relativePath: String) =
        QuickAccessItem(relativePath, Paths.get("/storage/emulated/0/$relativePath"), R.drawable.download_icon_white_24dp,
            QuickAccessKind.Standard(relativePath))
}