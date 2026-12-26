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
import java.io.File
import me.zhanghai.android.files.testing.useRobolectricApplication
import org.junit.Assert.assertEquals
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
}
