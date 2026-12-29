/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.audio

import android.app.Application
import android.os.Looper
import androidx.lifecycle.viewModelScope
import io.mockk.every
import io.mockk.mockkObject
import io.mockk.unmockkObject
import io.mockk.verify
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancel
import me.zhanghai.android.files.testing.NoJournal
import me.zhanghai.android.files.testing.useRobolectricApplication
import org.junit.Assert.assertEquals
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class TagEditorWriteViewModelTest {
    @get:Rule val journal = NoJournal()
    @get:Rule val folder = TemporaryFolder()

    private fun awaitWrite(model: TagEditorWriteViewModel) {
        val end = System.currentTimeMillis() + 10_000
        while (model.state.value == TagEditorWriteState.Saving && System.currentTimeMillis() < end) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
    }

    @Test
    fun rolledBackAlbumCanBeRetriedWithOneSourceCheckPerSong() {
        useRobolectricApplication()
        val model = TagEditorWriteViewModel(RuntimeEnvironment.getApplication())
        val original = javaClass.getResourceAsStream("/tags/song.mp3")!!.use { it.readBytes() }
        val first = folder.newFile("first.mp3").apply { writeBytes(original) }
        val second = folder.newFile("second.mp3").apply { writeBytes(original) }
        val files = listOf(first, second)
        val changes = TagChanges(mapOf(TagField.GENRE to "Jazz"))
        val originals = files.associateWithTo(linkedMapOf()) { SongFileStamp.capture(it) }
        val firstStamp = originals.getValue(first)
        val stamps = CompletableDeferred<MutableMap<File, SongFileStamp>>(originals)
        mockkObject(SongTagIo)
        try {
            every { SongTagIo.write(second, any(), any(), any(), any()) } throws java.io.IOException("Full")
            model.write(files, changes, stamps)
            awaitWrite(model)
            assertTrue(model.state.value is TagEditorWriteState.Failed)
            verify(exactly = 1) { SongTagIo.restore(any()) }
            assertArrayEquals(original, first.readBytes())
            assertNotSame(firstStamp, originals.getValue(first))
        } finally {
            unmockkObject(SongTagIo)
        }
        mockkObject(SongFileStamp.Companion)
        try {
            model.write(files, changes, stamps)
            awaitWrite(model)
            assertTrue(model.state.value is TagEditorWriteState.Success)
            for (file in files) {
                verify(exactly = 1) { SongFileStamp.capture(file) }
                assertEquals("Jazz", SongTagIo.read(file)[TagField.GENRE])
            }
        } finally {
            unmockkObject(SongFileStamp.Companion)
        }
    }

    @Test
    fun rollbackReportsANewerEditAndKeepsTheBackup() {
        useRobolectricApplication()
        val model = TagEditorWriteViewModel(RuntimeEnvironment.getApplication())
        val original = javaClass.getResourceAsStream("/tags/song.mp3")!!.use { it.readBytes() }
        val first = folder.newFile("first.mp3").apply { writeBytes(original) }
        val second = folder.newFile("second.mp3").apply { writeBytes(original) }
        val files = listOf(first, second)
        val stamps = files.associateWithTo(linkedMapOf()) { SongFileStamp.capture(it) }
        val edit = io.mockk.slot<SongEdit>()
        mockkObject(SongTagIo)
        try {
            every { SongTagIo.write(second, any(), any(), any(), any()) } answers {
                first.writeText("Outside")
                throw java.io.IOException("Full")
            }
            model.write(files, TagChanges(mapOf(TagField.GENRE to "Jazz")), CompletableDeferred(stamps))
            awaitWrite(model)
            verify { SongTagIo.restore(capture(edit)) }
            assertTrue(model.state.value is TagEditorWriteState.RestoreFailed)
            assertEquals("Outside", first.readText())
            assertArrayEquals(original, edit.captured.backup.readBytes())
        } finally {
            unmockkObject(SongTagIo)
        }
    }

    @Test
    fun leavingWhileSaveRunsStillWritesTags() {
        useRobolectricApplication()
        val app = RuntimeEnvironment.getApplication() as Application
        val file = File(folder.root, "a.mp3")
        javaClass.getResourceAsStream("/tags/song.mp3")!!.use { input ->
            file.outputStream().use { input.copyTo(it) }
        }
        val model = TagEditorWriteViewModel(app)
        model.write(listOf(file), TagChanges(mapOf(TagField.GENRE to "Jazz")),
            CompletableDeferred(mutableMapOf(file to SongFileStamp.capture(file))))
        model.viewModelScope.cancel()
        val end = System.currentTimeMillis() + 5_000
        while (model.state.value !is TagEditorWriteState.Success && System.currentTimeMillis() < end) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        assertTrue(model.state.value is TagEditorWriteState.Success)
        assertEquals("Jazz", SongTagIo.read(file)[TagField.GENRE])
    }
}
