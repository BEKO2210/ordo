/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.video.sound

import android.content.Context
import java.io.RandomAccessFile
import me.zhanghai.android.files.testing.useRobolectricApplication
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/**
 * The stored DeepFilterNet model: only the pinned file counts. One of the right size is taken as ready, but the hash
 * check before a load deletes a damaged one; the measured speed is kept; nothing is offered without the library.
 */
@RunWith(RobolectricTestRunner::class)
class DialogModelTest {
    private val context: Context = RuntimeEnvironment.getApplication()

    @Before
    fun setUp() {
        useRobolectricApplication()
        DialogModel.file(context).delete()
        DialogModel.refresh(context)
    }

    @After
    fun tearDown() {
        DialogModel.file(context).delete()
        DialogModel.refresh(context)
    }

    private fun storeFile(size: Long) {
        val file = DialogModel.file(context)
        file.parentFile!!.mkdirs()
        RandomAccessFile(file, "rw").use { it.setLength(size) }
    }

    @Test
    fun withoutAFileTheModelIsMissing() {
        assertEquals(DialogModel.State.Missing, DialogModel.refresh(context))
        assertFalse(DialogModel.verify(context))
        assertEquals(DialogModel.State.Missing, DialogModel.state)
    }

    @Test
    fun aFileOfTheWrongSizeIsNotReady() {
        storeFile(DialogModel.SIZE - 1)
        assertEquals(DialogModel.State.Missing, DialogModel.refresh(context))
    }

    @Test
    fun aDamagedFileOfTheRightSizeIsDeletedBeforeItIsLoaded() {
        storeFile(DialogModel.SIZE)
        assertEquals(DialogModel.State.Ready, DialogModel.refresh(context))
        // Zeros instead of the model: the hash does not match.
        assertFalse(DialogModel.verify(context))
        assertFalse(DialogModel.file(context).exists())
        assertEquals(DialogModel.State.Missing, DialogModel.state)
        assertEquals(DialogModel.State.Missing, DialogModel.refresh(context))
    }

    @Test
    fun aReadyModelIsNotDownloadedAgain() {
        storeFile(DialogModel.SIZE)
        var done = false
        DialogModel.download(context) { done = true }
        assertEquals(DialogModel.State.Ready, DialogModel.state)
        assertFalse(done)
    }

    @Test
    fun theMeasuredSpeedIsKeptAndDecidesTheOffer() {
        assertTrue(DialogModel.measuredRtf(context).isNaN())
        DialogModel.saveRtf(context, 0.9f)
        assertEquals(0.9f, DialogModel.measuredRtf(context))
        assertTrue(DialogModel.tooSlow(DialogModel.measuredRtf(context)))
        // The native library is not part of the JVM test: never offered there, whatever the speed.
        DialogModel.saveRtf(context, 0.1f)
        assertEquals(DeepFilterNative.available, DialogModel.offered(context))
    }
}
