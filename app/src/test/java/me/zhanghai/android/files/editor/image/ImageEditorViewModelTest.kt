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
import io.mockk.mockkStatic
import io.mockk.unmockkObject
import io.mockk.unmockkStatic
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicBoolean
import me.zhanghai.android.files.testing.idleMainUntil
import me.zhanghai.android.files.testing.useRobolectricApplication
import org.junit.Assert.assertFalse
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
    fun cancellingAnAiExportDuringTheFinalWriteDeletesTheCopyAndReportsNoSuccess() {
        val application = RuntimeEnvironment.getApplication()
        val source = File.createTempFile("image-editor-ai-cancel", ".png")
        val output = File(application.cacheDir, "ai-cancel-${System.nanoTime()}.png").apply { delete() }
        val writeStarted = CountDownLatch(1)
        val releaseWrite = CountDownLatch(1)
        mockkStatic("me.zhanghai.android.files.editor.image.ImageEditorViewModelKt")
        mockkObject(BitmapRecipeRenderer)
        try {
            coEvery { decodePictureOriented(any(), any(), any()) } coAnswers {
                Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
            }
            every { BitmapRecipeRenderer.write(any(), any(), any(), any(), any()) } answers {
                writeStarted.countDown()
                releaseWrite.await()
                output.writeBytes(byteArrayOf(1, 2, 3))
                output
            }
            val model = viewModel()
            model.initialize(source, 32)
            idleMainUntil { model.isLoaded }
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
            assertFalse(output.exists())
        } finally {
            releaseWrite.countDown()
            unmockkObject(BitmapRecipeRenderer)
            unmockkStatic("me.zhanghai.android.files.editor.image.ImageEditorViewModelKt")
            source.delete()
            output.delete()
        }
    }
}
