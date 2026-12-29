/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.audio

import android.app.Application
import android.os.Looper
import androidx.lifecycle.viewModelScope
import java.io.File
import kotlinx.coroutines.cancel
import me.zhanghai.android.files.testing.NoJournal
import me.zhanghai.android.files.testing.useRobolectricApplication
import org.junit.Assert.assertEquals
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

    @Test
    fun leavingWhileSaveRunsStillWritesTags() {
        useRobolectricApplication()
        val app = RuntimeEnvironment.getApplication() as Application
        val file = File(folder.root, "a.mp3")
        javaClass.getResourceAsStream("/tags/song.mp3")!!.use { input ->
            file.outputStream().use { input.copyTo(it) }
        }
        val model = TagEditorWriteViewModel(app)
        model.write(listOf(file), TagChanges(mapOf(TagField.GENRE to "Jazz")), mapOf(file to SongFileStamp.capture(file)))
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
