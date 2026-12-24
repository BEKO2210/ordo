/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.extract

import android.content.Context
import android.content.Intent
import android.os.Looper
import androidx.lifecycle.Observer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java8.nio.file.Paths
import me.zhanghai.android.files.testing.useRobolectricApplication
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

/** Preparation state kept across the extraction activity's recreation. */
@RunWith(RobolectricTestRunner::class)
class ExtractViewModelTest {
    @get:Rule
    val temp = TemporaryFolder()

    private lateinit var context: Context

    @Before
    fun setUp() {
        useRobolectricApplication()
        context = RuntimeEnvironment.getApplication()
    }

    private fun await(viewModel: ExtractViewModel, condition: (ExtractViewModel.Phase) -> Boolean): ExtractViewModel.Phase {
        val latch = CountDownLatch(1)
        var answer: ExtractViewModel.Phase? = null
        val observer = Observer<ExtractViewModel.Phase> {
            if (condition(it)) {
                answer = it
                latch.countDown()
            }
        }
        viewModel.phase.observeForever(observer)
        try {
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
            while (latch.count != 0L && System.nanoTime() < deadline) {
                shadowOf(Looper.getMainLooper()).idle()
                latch.await(10, TimeUnit.MILLISECONDS)
            }
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals("phase did not arrive", 0L, latch.count)
            return answer!!
        } finally {
            viewModel.phase.removeObserver(observer)
        }
    }

    @Test
    fun aMissingOrUnsupportedArchiveFailsAndStartOnlyRunsOnce() {
        val viewModel = ExtractViewModel()
        viewModel.start(context, Intent().setType("text/plain"))
        assertTrue(await(viewModel) { it is ExtractViewModel.Phase.Failed } is ExtractViewModel.Phase.Failed)
        val originalName = viewModel.displayName

        viewModel.start(context, Intent().setType("application/zip"))
        assertEquals(originalName, viewModel.displayName)
        assertTrue(viewModel.phase.value is ExtractViewModel.Phase.Failed)
        assertNull(viewModel.archivePath)
        assertNull(viewModel.cachePath())
    }

    @Test
    fun cancellingIsImmediateAndADeclinedDirectoryAlsoCancels() {
        val direct = ExtractViewModel()
        direct.cancel()
        assertTrue(direct.phase.value is ExtractViewModel.Phase.Cancelled)

        val declined = ExtractViewModel()
        declined.selectDirectory(null)
        assertTrue(declined.phase.value is ExtractViewModel.Phase.Cancelled)
        assertNull(declined.handOff())
        assertTrue(declined.phase.value is ExtractViewModel.Phase.Idle)
    }

    @Test
    fun restoredReadableArchiveCanPickADirectoryAndKeepsPickerState() {
        val archive = temp.newFile("backup.zip").apply { writeBytes(ByteArray(123)) }
        val directory = temp.newFolder("destination")
        val viewModel = ExtractViewModel()
        viewModel.restore(archive.path, archive.path, "backup.zip", picker = true, bytes = 123)

        val pick = await(viewModel) { it is ExtractViewModel.Phase.Pick } as ExtractViewModel.Phase.Pick
        assertEquals("backup.zip", pick.name)
        assertEquals(archive.path, viewModel.archivePath.toString())
        assertEquals(123L, viewModel.completedBytes)
        assertTrue(viewModel.pickerLaunched)

        val destination = Paths.get(directory.path)
        viewModel.selectDirectory(destination)
        val ready = await(viewModel) { it is ExtractViewModel.Phase.Ready } as ExtractViewModel.Phase.Ready
        assertEquals(destination, ready.directory)
        viewModel.markPickerLaunched()
        assertTrue(viewModel.pickerLaunched)
        assertEquals(archive, viewModel.handOff())
        assertTrue(viewModel.phase.value is ExtractViewModel.Phase.Idle)
    }

    @Test
    fun restoringAMissingArchiveFailsAndCannotBecomeReady() {
        val viewModel = ExtractViewModel()
        viewModel.restore(temp.root.resolve("gone.zip").path, null, "gone.zip", picker = false, bytes = -1)
        assertTrue(await(viewModel) { it is ExtractViewModel.Phase.Failed } is ExtractViewModel.Phase.Failed)
        viewModel.selectDirectory(Paths.get(temp.root.path))
        assertTrue(viewModel.phase.value is ExtractViewModel.Phase.Failed)
    }
}
