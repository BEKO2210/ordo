/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image

import android.graphics.Bitmap
import android.net.Uri
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockkObject
import io.mockk.spyk
import io.mockk.mockkStatic
import io.mockk.unmockkObject
import io.mockk.unmockkStatic
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Job
import me.zhanghai.android.files.testing.idleMainUntil
import me.zhanghai.android.files.testing.useRobolectricApplication
import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class ImageEditorViewModelTest {
    @Before
    fun setUp() {
        useRobolectricApplication()
    }

    private fun viewModel() = ImageEditorViewModel(RuntimeEnvironment.getApplication())

    @Test
    fun anOutOfMemoryErrorWhileLoadingLeavesTheEditorWithAnError() {
        val file = File.createTempFile("image-editor-oom", ".png")
        mockkStatic("me.zhanghai.android.files.editor.image.ImageEditorViewModelKt")
        try {
            coEvery { decodePictureOriented(any(), any(), any()) } throws OutOfMemoryError("too large")
            val model = viewModel()
            model.initialize(file, 64)

            idleMainUntil { !model.uiState.value.loading }

            assertTrue(model.uiState.value.error)
            assertFalse(model.isLoaded)
        } finally {
            unmockkStatic("me.zhanghai.android.files.editor.image.ImageEditorViewModelKt")
            file.delete()
        }
    }

    @Test
    fun exportBeforeThePictureIsLoadedDoesNotStartOrFailAnExport() {
        val model = viewModel()

        model.export(ImageExportOptions())
        idleMainUntil { model.uiState.value.exportProgress == null }

        assertFalse(model.uiState.value.error)
        assertNull(model.uiState.value.exportedFile)
    }

    @Test
    fun aLookImportedDuringLoadingSurvivesAndIsApplied() {
        val application = RuntimeEnvironment.getApplication()
        val source = File.createTempFile("image-editor-lut", ".png")
        val cube = File.createTempFile("mine", ".cube")
        val bitmap = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
        val decodeStarted = CountDownLatch(1)
        val allowDecode = CountDownLatch(1)
        val importDone = AtomicBoolean(false)
        val cubeBytes = BuiltInLookGenerator.generate("warm").toString(Charsets.UTF_8)
            .replace("TITLE \"warm\"", "TITLE \"Mine\"").toByteArray()
        cube.writeBytes(cubeBytes)
        val uri = Uri.parse("content://ordo.test/luts/mine")
        shadowOf(application.contentResolver).registerInputStream(uri, cubeBytes.inputStream())
        mockkStatic("me.zhanghai.android.files.editor.image.ImageEditorViewModelKt")
        try {
            coEvery { decodePictureOriented(any(), any(), any()) } coAnswers {
                decodeStarted.countDown()
                allowDecode.await()
                bitmap
            }
            val model = viewModel()
            model.initialize(source, 32)
            idleMainUntil { decodeStarted.count == 0L }

            model.importLut(uri, "mine.cube") { importDone.set(true) }
            idleMainUntil { importDone.get() }
            allowDecode.countDown()
            idleMainUntil { !model.uiState.value.loading }

            val applied = model.uiState.value.recipe.operations.filterIsInstance<LutOperation>().single()
            val look = model.uiState.value.looks.single { it.lutId == applied.lutId }
            assertTrue(look.title == "Mine")
            assertTrue(model.uiState.value.dirty)
        } finally {
            allowDecode.countDown()
            unmockkStatic("me.zhanghai.android.files.editor.image.ImageEditorViewModelKt")
            source.delete()
            cube.delete()
        }
    }

    @Test
    fun cancellingAnAiStepDuringThePixelWriteRemovesDraftPixelsAndKeepsThePreviousEdit() {
        val source = File.createTempFile("image-editor-ai-cancel", ".png")
        source.outputStream().use {
            Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        val outputs = mutableListOf<File>()
        val writeStarted = CountDownLatch(1)
        val releaseWrite = CountDownLatch(1)
        mockkStatic("me.zhanghai.android.files.editor.image.ImageEditorViewModelKt")
        try {
            coEvery { decodePictureOriented(any(), any(), any()) } coAnswers {
                Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
            }
            val model = viewModel()
            model.initialize(source, 32)
            idleMainUntil { model.isLoaded }
            val field = ImageEditorViewModel::class.java.getDeclaredField("draft").apply { isAccessible = true }
            val draft = spyk(field.get(model) as ImageSessionDraft).also { field.set(model, it) }
            every { draft.writePixels(any(), any(), any()) } answers {
                val base = callOriginal()
                outputs += File(RuntimeEnvironment.getApplication().noBackupFilesDir,
                    "image-editor-drafts/${draft.token}/${base.id}.argb")
                if (outputs.size == 2) {
                    check(outputs.last().length() > 0)
                    writeStarted.countDown()
                    check(releaseWrite.await(10, TimeUnit.SECONDS))
                }
                base
            }
            model.set(ExposureOperation(.5f))
            val before = model.uiState.value.recipe
            ImageEditorViewModel::class.java.getDeclaredField("cutoutMask")
                .apply { isAccessible = true }.set(model, floatArrayOf(1f))
            ImageEditorViewModel::class.java.getDeclaredField("cutoutMaskSize")
                .apply { isAccessible = true }.set(model, 1 to 1)

            model.saveCutout()
            idleMainUntil { writeStarted.count == 0L }
            model.cancelExport()
            releaseWrite.countDown()
            idleMainUntil { model.uiState.value.exportProgress == null }

            assertNull(model.uiState.value.exportedFile)
            assertFalse(model.uiState.value.hasAi)
            assertFalse(model.uiState.value.error)
            assertEquals(before, model.uiState.value.recipe)
            assertTrue(outputs.none { it.exists() })
            model.undo()
            assertFalse(model.uiState.value.dirty)
            model.discardDraft(null)
        } finally {
            releaseWrite.countDown()
            unmockkStatic("me.zhanghai.android.files.editor.image.ImageEditorViewModelKt")
            source.delete()
        }
    }

    @Test
    fun cancellingAnAiExportDuringTheFinalWriteDeletesTheCopyAndReportsNoSuccess() {
        val application = RuntimeEnvironment.getApplication()
        val source = File.createTempFile("image-editor-ai-cancel", ".png")
        source.outputStream().use {
            Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        val model = viewModel()
        val output = File(application.cacheDir, "ai-cancel-${System.nanoTime()}.png").apply { delete() }
        val writeStarted = CountDownLatch(1)
        val releaseWrite = CountDownLatch(1)
        mockkStatic("me.zhanghai.android.files.editor.image.ImageEditorViewModelKt")
        mockkObject(BitmapRecipeRenderer)
        try {
            coEvery { decodePictureOriented(any(), any(), any()) } coAnswers {
                Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
            }
            val strip = ImageExportOptionsStore.read().stripMetadata
            every {
                BitmapRecipeRenderer.write(any(), any(), any(), any(), stripMetadata = strip, beforePublish = any())
            } answers {
                writeStarted.countDown()
                check(releaseWrite.await(10, TimeUnit.SECONDS))
                output.writeBytes(byteArrayOf(1, 2, 3))
                output
            }
            model.initialize(source, 32)
            idleMainUntil { model.isLoaded }
            ImageEditorViewModel::class.java.getDeclaredField("cutoutMask")
                .apply { isAccessible = true }.set(model, floatArrayOf(1f))
            ImageEditorViewModel::class.java.getDeclaredField("cutoutMaskSize")
                .apply { isAccessible = true }.set(model, 1 to 1)

            model.saveCutout()
            idleMainUntil { model.uiState.value.hasAi && model.uiState.value.exportProgress == null }
            assertNull(model.uiState.value.exportedFile)
            model.save()
            idleMainUntil { writeStarted.count == 0L }
            model.cancelExport()
            releaseWrite.countDown()
            idleMainUntil { model.uiState.value.exportProgress == null }

            assertNull(model.uiState.value.exportedFile)
            assertFalse(output.exists())
            assertFalse(model.uiState.value.savedCopy)
            assertFalse(model.uiState.value.error)
            assertTrue(model.uiState.value.hasAi)
        } finally {
            releaseWrite.countDown()
            unmockkObject(BitmapRecipeRenderer)
            unmockkStatic("me.zhanghai.android.files.editor.image.ImageEditorViewModelKt")
            model.discardDraft(null)
            source.delete()
            output.delete()
        }
    }

    @Test
    fun aCancelledExportCannotChangeTheNextExportsProgressOrResult() {
        val source = File.createTempFile("image-editor-restart", ".png")
        val outputs = List(2) { File.createTempFile("image-editor-output", ".png").apply { delete() } }
        val entered = List(2) { CountDownLatch(1) }
        val release = List(2) { CountDownLatch(1) }
        val calls = AtomicInteger()
        val jobs = mutableListOf<Job>()
        val model = viewModel()
        val jobField = ImageEditorViewModel::class.java.getDeclaredField("exportJob").apply { isAccessible = true }
        mockkStatic("me.zhanghai.android.files.editor.image.ImageEditorViewModelKt")
        try {
            coEvery { decodePictureOriented(any(), any(), any()) } coAnswers {
                Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
            }
            coEvery { exportEditedPicture(any(), any(), any(), any(), any(), any(), any(), any()) } coAnswers {
                val index = calls.getAndIncrement()
                entered[index].countDown()
                check(release[index].await(10, TimeUnit.SECONDS))
                arg<(Float) -> Unit>(6)(0.75f)
                outputs[index].apply { writeBytes(byteArrayOf(1, 2, 3)) }
            }
            model.initialize(source, 32)
            idleMainUntil { model.isLoaded }

            repeat(2) { index ->
                model.export(ImageExportOptions())
                jobs += jobField.get(model) as Job
                idleMainUntil { entered[index].count == 0L }
            }
            release[0].countDown()
            idleMainUntil { jobs[0].isCompleted }

            assertEquals(0f, model.uiState.value.exportProgress!!, 0f)
            assertNull(model.uiState.value.exportedFile)
            assertFalse(model.uiState.value.error)
            assertFalse(outputs[0].exists())

            release[1].countDown()
            idleMainUntil { jobs[1].isCompleted }

            assertEquals(outputs[1], model.uiState.value.exportedFile)
            assertTrue(outputs[1].isFile)
            assertNull(model.uiState.value.exportProgress)
        } finally {
            model.cancelExport()
            release.forEach { it.countDown() }
            idleMainUntil { jobs.all { it.isCompleted } }
            unmockkStatic("me.zhanghai.android.files.editor.image.ImageEditorViewModelKt")
            source.delete()
            outputs.forEach { it.delete() }
        }
    }
}
