/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist

import io.mockk.every
import io.mockk.mockkObject
import io.mockk.unmockkObject
import java.io.File
import java.net.URI
import java8.nio.file.Path
import java8.nio.file.Paths
import java8.nio.file.spi.FileSystemProvider
import kotlinx.coroutines.runBlocking
import me.zhanghai.android.files.file.loadFileItem
import me.zhanghai.android.files.filejob.NioTestFileSystem
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.testing.useRobolectricApplication
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class FolderContentsTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Before
    fun setUp() {
        useRobolectricApplication()
        if (FileSystemProvider.installedProviders().none { it.scheme == "nio-test" }) {
            FileSystemProvider.installProvider(NioTestFileSystem().provider())
        }
        mockkObject(FolderContents.Companion)
        every { FolderContents.localFile(any()) } answers { File(firstArg<Path>().toUri().path) }
    }

    @After
    fun tearDown() {
        unmockkObject(FolderContents.Companion)
        Settings.FILE_LIST_SHOW_HIDDEN_FILES.putValue(false)
    }

    private fun load(vararg names: String): FolderContents {
        val folder = temp.newFolder()
        names.forEach { File(folder, it).writeText("x") }
        val item = Paths.get(URI.create("nio-test://${folder.path}")).loadFileItem()
        return runBlocking { FolderContents.load(item) }.also { assertSame(it, FolderContents.cached(item)) }
    }

    private fun FolderContents.names() = peek?.files?.map { it.first.name }

    @Test
    fun countsWhatTheListWouldShow() {
        assertEquals(2, load("a.txt", "b.txt", ".secret").count)
        assertEquals(0, load().count)
        Settings.FILE_LIST_SHOW_HIDDEN_FILES.putValue(true)
        assertEquals(3, load("a.txt", "b.txt", ".secret").count)
    }

    @Test
    fun theNewestPicturesPeekOutAndSongsOnlyWithoutAny() {
        assertEquals(listOf("IMG_3.jpg", "IMG_2.png", "IMG_1.mp4"), load("IMG_1.mp4", "IMG_3.jpg", "a.mp3", "IMG_2.png", "z.txt").names())
        assertEquals(listOf("b.mp3", "a.mp3"), load("a.mp3", "b.mp3", "cover.txt").names())
        assertNull(load("a.txt").peek)
    }

    @Test
    fun hiddenPicturesStayInside() {
        assertNull(load(".nomedia", "private.jpg").peek)
        Settings.FILE_LIST_SHOW_HIDDEN_FILES.putValue(true)
        assertNull(load(".private.jpg", "a.txt").peek)
        assertNotNull(load("open.jpg").peek)
    }
}
