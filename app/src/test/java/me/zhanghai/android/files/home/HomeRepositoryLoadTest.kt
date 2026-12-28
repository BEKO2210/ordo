/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.home

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import io.mockk.every
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import java.io.File
import java8.nio.file.Paths
import me.zhanghai.android.files.design.shortDescription
import me.zhanghai.android.files.file.asFileSize
import me.zhanghai.android.files.filejob.NioTestFileSystem
import me.zhanghai.android.files.filelist.FileSortOptions
import me.zhanghai.android.files.testing.idleMainUntil
import me.zhanghai.android.files.testing.useRobolectricApplication
import me.zhanghai.android.files.util.Success
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/**
 * The home screen's numbers are counted batch by batch instead of from one list of every MediaStore row (Play Vitals,
 * OutOfMemoryError in queryRows). The result must not depend on where a batch ends.
 */
@RunWith(RobolectricTestRunner::class)
class HomeRepositoryLoadTest {
    @get:Rule
    val temp = TemporaryFolder()

    /** Stands in for MediaStore: one row per entry of [rows], in that order. */
    class FakeMedia : ContentProvider() {
        override fun onCreate() = true
        override fun query(
            uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, order: String?
        ): Cursor {
            val columns = arrayOf("_id", "_data", "_display_name", "mime_type", "_size", "date_modified")
            return MatrixCursor(columns).also { cursor -> rows.forEach { cursor.addRow(it) } }
        }
        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, args: Array<out String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?) = 0

        companion object {
            var rows: List<Array<Any?>> = emptyList()
        }
    }

    @Before
    fun setUp() {
        useRobolectricApplication()
        Robolectric.buildContentProvider(FakeMedia::class.java).create("media")
    }

    @Test
    fun countsAndNewestFilesAreTheSameAcrossBatches() {
        val pictures = temp.newFolder("Pictures")
        // More than two batches of rows, the newest last.
        val photos = (0 until 4003).map { File(pictures, "p$it.jpg").apply { createNewFile() } }
        val song = File(temp.newFolder("Music"), "song.mp3").apply { createNewFile() }
        val gone = File(pictures, "gone.jpg")
        var id = 0L
        fun row(file: File, mimeType: String, size: Long, modified: Long): Array<Any?> =
            arrayOf(++id, file.path, file.name, mimeType, size, modified)
        FakeMedia.rows = listOf(row(song, "audio/mpeg", 7, 5)) +
            photos.mapIndexed { index, file -> row(file, "image/jpeg", 10, 1000L + index) } +
            // Indexed but deleted: neither counted nor listed, however new.
            listOf(row(gone, "image/jpeg", 1000, 99_999)) +
            // MediaStore lists folders too: a folder is no file, whatever its name says.
            listOf(row(File(pictures, "album.jpg").apply { mkdir() }, "image/jpeg", 4096, 99_998))

        val state = HomeRepository(RuntimeEnvironment.getApplication()).load(emptyList(), emptyList())

        val byCategory = state.categories.associate { it.category to (it.count to it.size) }
        assertEquals(4003L to 40_030L, byCategory[HomeCategory.IMAGES])
        assertEquals(1L to 7L, byCategory[HomeCategory.AUDIO])
        assertEquals(0L to 0L, byCategory[HomeCategory.VIDEOS])
        assertEquals((4002 downTo 3983).map { "p$it.jpg" }, state.recentFiles.map { it.name })
    }

    /** Download/ with one app saved in one file, one saved in three parts, and the user's own files. */
    private fun savedApps(): File {
        val download = temp.newFolder("Download")
        val apps = File(download, "Ordo APKs")
        val files = listOf(
            "Ordo APKs/Maps 1.2 (com.maps)/base.apk", "Ordo APKs/Maps 1.2 (com.maps)/split_config.de.apk",
            "Ordo APKs/Maps 1.2 (com.maps)/split_config.hdpi.apk", "Ordo APKs/Notes 1.0 (com.notes).apk",
            // The user's own: a folder in there with other apps, and an app in parts that Ordo did not save.
            "Ordo APKs/old/clock.apk", "Ordo APKs/old/radio.apk", "Other/base.apk", "Other/split_config.de.apk"
        ).map { File(download, it).apply { parentFile!!.mkdirs(); writeText("12345") } }
        FakeMedia.rows = files.mapIndexed { index, file ->
            arrayOf(index + 1L, file.path, file.name, "application/vnd.android.package-archive", 5L, 1000L + index)
        }
        return apps
    }

    @Test
    fun anAppSavedInSeveralPartsCountsAsOneWithAllItsBytes() {
        savedApps()
        val state = HomeRepository(RuntimeEnvironment.getApplication()).load(emptyList(), emptyList())
        val apks = state.categories.single { it.category == HomeCategory.APKS }
        assertEquals(6L to 40L, apks.count to apks.size)
    }

    @Test
    fun anAppSavedInSeveralPartsIsListedAsItsFolderAndFoundByTheAppsName() {
        val apps = savedApps()
        val repository = HomeRepository(RuntimeEnvironment.getApplication())
        fun list(query: String = "") = repository.loadCategoryPaths(HomeCategory.APKS, query).map { it.toString() }
        val maps = File(apps, "Maps 1.2 (com.maps)").path
        assertEquals(
            listOf(
                maps, "$apps/Notes 1.0 (com.notes).apk", "$apps/old/clock.apk", "$apps/old/radio.apk",
                "${apps.parent}/Other/base.apk", "${apps.parent}/Other/split_config.de.apk"
            ), list()
        )
        assertEquals(listOf(maps), list("maps"))
        assertEquals(listOf("${apps.parent}/Other/split_config.de.apk"), list("split"))
        // Only the APKs list: the parts are still files anywhere else.
        assertEquals(emptyList<String>(), repository.loadCategoryPaths(HomeCategory.DOCUMENTS).map { it.toString() })
    }

    @Test
    fun aFolderWithOnlySplitPartsIsNotASavedApp() {
        val download = temp.newFolder("Download2")
        val apps = File(download, "Ordo APKs").also { it.mkdirs() }
        val broken = File(apps, "Broken 1.0 (com.broken)").also { it.mkdirs() }
        val split = File(broken, "split_config.de.apk").apply { writeText("only") }
        FakeMedia.rows = listOf(
            arrayOf(1L, split.path, split.name, "application/vnd.android.package-archive", 4L, 2000L)
        )
        assertNull(savedAppFolder(split.path))
        val listed = HomeRepository(RuntimeEnvironment.getApplication())
            .loadCategoryPaths(HomeCategory.APKS).map { it.toString() }
        assertEquals(listOf(split.path), listed)
    }

    @Test
    fun thePartsOfASavedAppStayOutOfTheRecentFiles() {
        savedApps()
        val expected = listOf(
            "split_config.de.apk", "base.apk", "radio.apk", "clock.apk", "Notes 1.0 (com.notes).apk"
        )
        val repository = HomeRepository(RuntimeEnvironment.getApplication())
        val recent = repository.load(emptyList(), emptyList()).recentFiles
        assertEquals(expected, recent.map { it.name })
        // The two parts left are the user's own, in "Other".
        assertTrue(recent.none { it.path.toString().contains("com.maps") })
        // The system's file picker shows the same list.
        assertEquals(expected, repository.loadRecentFiles(20).map { it.name })
    }

    @Test
    fun theRecipeBesideAnEditedPictureStaysOutOfTheRecentFiles() {
        val pictures = temp.newFolder("Pictures")
        val files = listOf("a.jpg", "a.jpg.ordo-edit.json", "notes.json").map { File(pictures, it).apply { writeText("1") } }
        FakeMedia.rows = files.mapIndexed { index, file ->
            arrayOf(index + 1L, file.path, file.name, "application/json", 1L, 1000L + index)
        }
        val repository = HomeRepository(RuntimeEnvironment.getApplication())
        val expected = listOf("notes.json", "a.jpg")
        assertEquals(expected, repository.load(emptyList(), emptyList()).recentFiles.map { it.name })
        assertEquals(expected, repository.loadRecentFiles(20).map { it.name })
    }

    @Test
    fun theFolderOfASavedAppShowsAndSortsByItsTotalSize() {
        savedApps()
        // The Linux provider needs native syscalls; this one maps the same calls to java.nio on the real folder.
        val fs = NioTestFileSystem()
        mockkStatic(Paths::class)
        every { Paths.get(any<String>(), *anyVararg<String>()) } answers { fs.getPath(firstArg()) }
        val list = CategoryFileListLiveData(HomeCategory.APKS, "")
        try {
            list.observeForever {}
            idleMainUntil { list.value is Success }
            val files = list.value!!.value!!
                .sortedWith(FileSortOptions(FileSortOptions.By.SIZE, FileSortOptions.Order.DESCENDING, false).createComparator())
            assertEquals("Maps 1.2 (com.maps)", files.first().path.fileName.toString())
            assertEquals(15L, files.first().contentSize)
            assertEquals(List(5) { null }, files.drop(1).map { it.contentSize })
            val context = RuntimeEnvironment.getApplication()
            val size = 15L.asFileSize().formatHumanReadable(context)
            val description = files.first().shortDescription(context)
            assertTrue(description, description.startsWith(size))
        } finally {
            list.close()
            unmockkStatic(Paths::class)
        }
    }
}
