/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.home

import android.os.Looper
import android.provider.MediaStore
import io.mockk.every
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkObject
import io.mockk.unmockkStatic
import java.io.File
import java.time.Duration
import java8.nio.file.Paths
import me.zhanghai.android.files.filejob.FileJobService
import me.zhanghai.android.files.filejob.FileJobTestBase
import me.zhanghai.android.files.testing.idleMainUntil
import me.zhanghai.android.files.trash.Trash
import me.zhanghai.android.files.trash.TrashUndo
import me.zhanghai.android.files.util.Success
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

/** Deleting an app saved in several parts from the APKs list, on real files. */
class SavedAppDeleteTest : FileJobTestBase() {
    @Before
    fun mapStorage() {
        Robolectric.buildContentProvider(HomeRepositoryLoadTest.FakeMedia::class.java).create("media")
        mockkStatic(Paths::class)
        every { Paths.get(any<String>(), *anyVararg<String>()) } answers { fs.getPath(firstArg()) }
        mockkObject(Trash)
        every { Trash.isEnabled } returns true
        every { Trash.canTrash(any()) } returns true
        every { Trash.rootOf(any()) } answers {
            firstArg<String>().takeIf { it.startsWith(folder.root.path + "/") }?.let { folder.root.path }
        }
    }

    @After
    fun unmapStorage() {
        unmockkObject(Trash)
        unmockkStatic(Paths::class)
        HomeRepositoryLoadTest.FakeMedia.rows = emptyList()
    }

    private fun tile(): Pair<Long, Long> =
        HomeRepository(RuntimeEnvironment.getApplication()).load(emptyList(), emptyList()).categories
            .single { it.category == HomeCategory.APKS }.let { it.count to it.size }

    @Test
    fun theWholeFolderGoesToTheTrashAndUndoBringsAllOfItBack() {
        val apps = dir("Download/Ordo APKs")
        val maps = dir("Maps 1.2 (com.maps)", apps)
        val parts = listOf("base.apk", "split_config.de.apk").map { file(it, "12345", maps) }
        val notes = file("Notes 1.0 (com.notes).apk", "123", apps)
        // The user's own file in there: the question says "and its contents", so it goes and comes back too.
        file("mine/list.txt", "my list", maps)
        val before = tree(maps)
        HomeRepositoryLoadTest.FakeMedia.rows = (parts + notes).mapIndexed { index, file ->
            arrayOf(index + 1L, file.path, file.name, "application/vnd.android.package-archive", file.length(), 1L)
        }
        val list = CategoryFileListLiveData(HomeCategory.APKS, "")
        fun names() = (list.value as? Success)?.value?.map { it.path.fileName.toString() }
        /** MediaStore reports a change, as it does when files come and go. */
        fun mediaStoreChanged() {
            RuntimeEnvironment.getApplication().contentResolver
                .notifyChange(MediaStore.Files.getContentUri("external"), null)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(3))
        }
        try {
            list.observeForever {}
            idleMainUntil { names() == listOf(maps.name, notes.name) }
            assertEquals(2L to 13L, tile())

            val undo = TrashUndo()
            val entry = list.value!!.value!!.first()
            FileJobService.delete(listOf(entry.path), controller.get(), finished = undo::offer)
            idleMainUntil { undo.state.value!!.journal != null }
            assertFalse(maps.exists())
            idleMainUntil { names() == listOf(notes.name) }
            assertEquals(1L to 3L, tile())

            val journal = undo.state.value!!.journal!!
            assertEquals(listOf(maps.path), journal.trashed.map { it.original.path })
            assertEquals(before, tree(File(folder.root, "${Trash.DIRECTORY_NAME}/files").listFiles()!!.single()))

            undo.undo(journal, controller.get())
            idleMainUntil { !undo.state.value!!.keepsViewerOpen }
            assertEquals(before, tree(maps))
            mediaStoreChanged()
            idleMainUntil { names() == listOf(maps.name, notes.name) }
            assertEquals(2L to 13L, tile())
        } finally {
            list.close()
        }
    }
}
