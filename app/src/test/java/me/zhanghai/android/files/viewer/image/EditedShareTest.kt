/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.image

import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.os.Handler
import android.os.Looper
import coil.Coil
import coil.ImageLoader
import coil.decode.DecodeResult
import coil.decode.Decoder
import coil.fetch.SourceResult
import coil.request.Options
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.withContext
import me.zhanghai.android.files.editor.image.EditRecipe
import me.zhanghai.android.files.editor.image.ExposureOperation
import me.zhanghai.android.files.editor.image.ImageExportFormat
import me.zhanghai.android.files.editor.image.ImageExportOptions
import me.zhanghai.android.files.editor.image.ImageExportSize
import me.zhanghai.android.files.editor.image.exportEditedPicture
import me.zhanghai.android.files.file.AppPrivateStorage
import me.zhanghai.android.files.file.isAppPrivateFile
import me.zhanghai.android.files.testing.idleMainUntil
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode

/** Share in the viewer: which pictures ask for the version, and the cache file the edited one is written to. */
@RunWith(RobolectricTestRunner::class)
class EditedShareTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun aSavedEditAsksAndNoneSharesTheOriginalDirectly() {
        assertTrue(shareAsksForVersion(EditRecipe(listOf(ExposureOperation(1f)))))
        assertFalse(shareAsksForVersion(EditRecipe(emptyList())))
        assertFalse(shareAsksForVersion(null))
    }

    @Test
    fun aCancelledShareDropsTheFileAndDoesNotBecomeReady() {
        val file = folder.newFile("done.jpg").apply { writeText("x") }
        assertEquals(null, readyShareState(file, active = false))
        assertFalse(file.exists())
        val kept = folder.newFile("kept.jpg").apply { writeText("y") }
        assertEquals(EditedShareViewModel.State.Ready(kept), readyShareState(kept, active = true))
        assertTrue(kept.exists())
    }

    @Test
    fun cancellingBeforeTheShareResultReachesTheScreenDeletesTheCopy() {
        val source = folder.newFile("source.jpg")
        val output = File(folder.root, "shared.jpg")
        val viewModel = EditedShareViewModel(RuntimeEnvironment.getApplication())
        val main = Handler(Looper.getMainLooper())
        var job: Job? = null
        mockkStatic("me.zhanghai.android.files.editor.image.ImageEditorViewModelKt")
        try {
            coEvery { exportEditedPicture(any(), any(), any(), any(), any(), any(), any(), any()) } coAnswers {
                output.writeBytes(byteArrayOf(1, 2, 3))
                main.post { viewModel.cancel() }
                output
            }
            viewModel.render(source, EditRecipe(emptyList()), ImageExportOptions())
            job = EditedShareViewModel::class.java.getDeclaredField("job").apply { isAccessible = true }
                .get(viewModel) as Job
            idleMainUntil { job?.isCompleted == true }

            assertEquals(null, viewModel.state.value)
            assertFalse(output.exists())
        } finally {
            viewModel.cancel()
            idleMainUntil { job?.isCompleted != false }
            unmockkStatic("me.zhanghai.android.files.editor.image.ImageEditorViewModelKt")
        }
    }

    @Test
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    fun repeatedRestartsWaitForTheCancelledWriterBeforeUsingTheShareCache() {
        val source = folder.newFile("source.jpg")
        val outputs = List(2) { File(folder.root, "shared-$it.jpg") }
        val viewModel = EditedShareViewModel(RuntimeEnvironment.getApplication())
        val scheduler = TestCoroutineScheduler()
        val release = CompletableDeferred<Unit>()
        val jobs = mutableListOf<Job>()
        var calls = 0
        mockkStatic(Dispatchers::class)
        mockkStatic("me.zhanghai.android.files.editor.image.ImageEditorViewModelKt")
        try {
            every { Dispatchers.IO } returns StandardTestDispatcher(scheduler)
            coEvery { exportEditedPicture(any(), any(), any(), any(), any(), any(), any(), any()) } coAnswers {
                val index = calls++
                outputs[index].writeText("picture")
                if (index == 0) withContext(NonCancellable) { release.await() }
                outputs[index]
            }
            repeat(3) {
                viewModel.render(source, EditRecipe(emptyList()), ImageExportOptions())
                jobs += EditedShareViewModel::class.java.getDeclaredField("job").apply { isAccessible = true }
                    .get(viewModel) as Job
                scheduler.runCurrent()
            }

            assertEquals(1, calls)
            assertTrue(jobs[1].isCompleted)
            release.complete(Unit)
            idleMainUntil {
                scheduler.runCurrent()
                jobs.all { it.isCompleted }
            }

            assertEquals(2, calls)
            assertFalse(outputs[0].exists())
            assertEquals("picture", outputs[1].readText())
            assertEquals(EditedShareViewModel.State.Ready(outputs[1]), viewModel.state.value)
        } finally {
            viewModel.cancel()
            release.complete(Unit)
            idleMainUntil {
                scheduler.runCurrent()
                jobs.all { it.isCompleted }
            }
            unmockkStatic("me.zhanghai.android.files.editor.image.ImageEditorViewModelKt")
            unmockkStatic(Dispatchers::class)
        }
    }

    @Test
    fun theCacheFileKeepsTheExportNameAndEmptiesTheFolderFirst() {
        val directory = File(folder.root, AppPrivateStorage.SHARED_EDITS_DIRECTORY)
        val first = sharedEditFile(directory, "a", "jpg").apply { writeText("old") }
        File(directory, "sub").mkdirs()
        val second = sharedEditFile(directory, "b", "png")
        assertEquals("b-bearbeitet.png", second.name)
        assertEquals(directory, second.parentFile!!.parentFile)
        assertFalse(first.exists())
        // Only the new share's own folder is left, and it is still empty.
        assertEquals(listOf(second.parentFile!!.name), directory.list()!!.toList())
        assertEquals(0, second.parentFile!!.list()!!.size)
    }

    @Test
    fun theSameNameGetsANewFolderSoAnEarlierGrantCannotReadIt() {
        val directory = File(folder.root, "shared-edits")
        val first = sharedEditFile(directory, "a", "jpg").apply { writeText("old") }
        val again = sharedEditFile(directory, "a", "jpg")
        assertEquals("a-bearbeitet.jpg", again.name)
        assertFalse(again.exists())
        assertFalse(first.exists())
        assertTrue(first.parentFile != again.parentFile)
    }

    @Test
    fun theProviderHandsOutTheSharedEditsFolderAndNothingElseOfTheCache() {
        val context = RuntimeEnvironment.getApplication()
        val cache = File(context.applicationInfo.dataDir, "cache")
        val shared = File(cache, "${AppPrivateStorage.SHARED_EDITS_DIRECTORY}/a-bearbeitet.jpg").path
        assertFalse(context.isAppPrivateFile(shared, allowShared = true))
        assertTrue(context.isAppPrivateFile(shared, allowShared = false))
        assertTrue(context.isAppPrivateFile(File(cache, "other.jpg").path, allowShared = true))
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun renderingAnOversizedFallbackPictureReportsItAsTooLarge() {
        val application = RuntimeEnvironment.getApplication()
        val source = folder.newFile("huge.jxl").apply {
            writeBytes(byteArrayOf(0xFF.toByte(), 0x0A, 0x01))
        }
        val decoded = Bitmap.createBitmap(4096, 1, Bitmap.Config.ARGB_8888)
        Coil.setImageLoader(
            ImageLoader.Builder(application).allowHardware(false).components {
                add(object : Decoder.Factory {
                    override fun create(
                        result: SourceResult,
                        options: Options,
                        imageLoader: ImageLoader
                    ): Decoder = object : Decoder {
                        override suspend fun decode(): DecodeResult =
                            DecodeResult(BitmapDrawable(options.context.resources, decoded), true)
                    }
                })
            }.build()
        )
        val viewModel = EditedShareViewModel(application)
        try {
            viewModel.render(
                source, EditRecipe(emptyList()),
                ImageExportOptions(ImageExportFormat.PNG, ImageExportSize.ORIGINAL, true)
            )

            idleMainUntil { viewModel.state.value != null && viewModel.state.value !is EditedShareViewModel.State.Rendering }

            assertEquals(EditedShareViewModel.State.TooLarge, viewModel.state.value)
        } finally {
            viewModel.cancel()
        }
    }
}
