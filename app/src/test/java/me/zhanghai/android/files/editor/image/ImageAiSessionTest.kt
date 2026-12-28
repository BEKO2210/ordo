/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import coil.Coil
import coil.ImageLoader
import io.mockk.every
import io.mockk.spyk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import me.zhanghai.android.files.R
import me.zhanghai.android.files.editor.image.ai.ImageAi
import me.zhanghai.android.files.editor.image.ai.ImageAiModel
import me.zhanghai.android.files.viewer.image.EditedShareViewModel
import me.zhanghai.android.files.viewer.image.ImageViewerPathsViewModel
import me.zhanghai.android.files.testing.NoJournal
import me.zhanghai.android.files.testing.useRobolectricApplication
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ImageAiSessionTest {
    @get:Rule val folder = TemporaryFolder()
    @get:Rule val noJournal = NoJournal()
    private val app get() = RuntimeEnvironment.getApplication()
    private val store get() = EditRecipeStore(File(folder.root, "recipes").toPath())
    private lateinit var source: File
    private val strokes = BrushMask(listOf(BrushStroke(listOf(MaskPoint(.5f, .5f)), .1f, .5f)))
    private val mask = FloatArray(16 * 12) { if (it % 16 < 4) 0f else 1f }

    @Before fun setUp() {
        useRobolectricApplication()
        Coil.setImageLoader(ImageLoader.Builder(app).allowHardware(false).build())
        source = folder.newFile("photo.jpg")
        source.outputStream().use {
            Bitmap.createBitmap(16, 12, Bitmap.Config.ARGB_8888).apply { eraseColor(0xff304050.toInt()) }
                .compress(Bitmap.CompressFormat.JPEG, 95, it)
        }
        mockkObject(ImageAi)
        every { ImageAi.autoMask(any(), any(), any()) } returns mask
        every { ImageAi.erase(any(), any(), any(), any()) } answers { arg<Bitmap>(2).setPixel(8, 6, Color.RED) }
    }

    @After fun tearDown() = unmockkObject(ImageAi)

    private fun waitFor(condition: () -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20)
        while (!condition()) {
            check(System.nanoTime() < deadline)
            shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(35))
            Thread.yield()
        }
    }

    private fun open(draft: String? = null, edge: Int = 128) = ImageEditorViewModel(app).also {
        it.initialize(source, edge, draft)
        waitFor { !it.uiState.value.loading }
        assertFalse(it.uiState.value.error)
    }

    private fun ImageEditorViewModel.waitForStep() {
        waitFor { uiState.value.exportProgress == null && !uiState.value.loading && !uiState.value.rendering && !uiState.value.writingDraft }
        assertFalse(uiState.value.error)
    }

    private fun ImageEditorViewModel.checkPicture(expected: Bitmap) {
        waitForStep()
        assertTrue(expected.sameAs(uiState.value.preview!!))
    }

    @Test fun oneDocumentAcrossRecreationUndoRedoAndSave() {
        val original = source.readBytes()
        val recipe = EditRecipe(listOf(ExposureOperation(.5f)))
        val sidecar = store.save(source.toPath(), recipe).toFile()
        val saved = sidecar.readBytes()
        val start = BitmapRecipeRenderer.render(BitmapFactory.decodeFile(source.path), recipe)
        val erased = start.copy(Bitmap.Config.ARGB_8888, true).apply { setPixel(8, 6, Color.RED) }
        val exposure = ExposureOperation(-.5f)
        val light = BitmapRecipeRenderer.render(erased, EditRecipe(listOf(exposure)))
        val cutout = light.copy(Bitmap.Config.ARGB_8888, true).also { ImageAi.applyCutout(it, mask, 16, 12) }
        val crop = CropOperation(0f, .25f, .75f, 1f)
        val last = BitmapRecipeRenderer.render(cutout, EditRecipe(listOf(crop)))
        val pictures = listOf(start, erased, light, cutout, last)
        var model = open()
        fun recreate(index: Int) {
            model.checkPicture(pictures[index])
            model = open(requireNotNull(model.draftJson()))
            model.checkPicture(pictures[index])
            assertTrue(start.sameAs(model.uiState.value.originalPreview!!))
            assertEquals(2, folder.root.list()!!.size)
        }
        model.erase(ImageAiModel.MI_GAN, strokes)
        recreate(1)
        assertEquals(R.string.image_editor_object_removed, model.uiState.value.undoName)
        model.set(exposure)
        recreate(2)
        model.cutoutAuto(ImageAiModel.U2NETP)
        waitFor { model.hasCutout }
        model.saveCutout()
        recreate(3)
        model.set(crop)
        recreate(4)
        for (index in 3 downTo 0) {
            model.undo()
            model.checkPicture(pictures[index])
        }
        assertFalse(model.uiState.value.dirty)
        assertEquals(recipe, model.uiState.value.recipe)
        recreate(0)
        for (index in 1..4) {
            model.redo()
            model.checkPicture(pictures[index])
        }
        val share = EditedShareViewModel(app)
        model.share(share)
        waitFor { share.state.value == EditedShareViewModel.State.Options }
        share.render(ImageExportOptions())
        waitFor { share.state.value is EditedShareViewModel.State.Ready }
        val shared = (share.state.value as EditedShareViewModel.State.Ready).items.single().path.toFile()
        assertTrue(last.sameAs(BitmapFactory.decodeFile(shared.path)))
        assertEquals(2, folder.root.list()!!.size)
        share.consume()
        val token = requireNotNull(model.draftJson())
        model.save()
        model.save()
        model.waitForStep()
        val result = requireNotNull(model.uiState.value.exportedFile)
        assertEquals("photo-bearbeitet.png", result.name)
        assertTrue(last.sameAs(BitmapFactory.decodeFile(result.path)))
        assertEquals(3, folder.root.list()!!.size)
        assertArrayEquals(original, source.readBytes())
        assertArrayEquals(saved, sidecar.readBytes())
        assertFalse(model.uiState.value.dirty)
        assertTrue(directory(token).listFiles()!!.none { it.extension == "argb" })
        val restored = open(token)
        assertEquals(result, restored.uiState.value.exportedFile)
        assertTrue(restored.uiState.value.savedCopy)
        restored.discardDraft(null)
        waitFor { !directory(token).exists() }
        val viewer = ImageViewerPathsViewModel()
        val originalPath = java8.nio.file.Paths.get(source.path)
        val copy = java8.nio.file.Paths.get(result.path)
        viewer.ensure(listOf(originalPath))
        viewer.showCopy(originalPath, copy)
        assertEquals(listOf(originalPath, copy), viewer.paths.value)
        assertEquals(1, requireNotNull(viewer.takeFocusPage()))
    }

    private fun directory(token: String) = File(app.noBackupFilesDir, "image-editor-drafts/$token")

    @Test fun enlargementBecomesTheSourceForCropAndCopy() {
        val calls = AtomicInteger()
        every { ImageAi.upscale(any(), any(), any(), any()) } answers {
            calls.incrementAndGet()
            Bitmap.createScaledBitmap(arg(1), 64, 48, false)
        }
        val model = open()
        model.upscale()
        model.upscale()
        model.waitForStep()
        assertEquals(1, calls.get())
        model.set(CropOperation(0f, 0f, .5f, 1f))
        model.waitForStep()
        model.export(ImageExportOptions())
        model.waitForStep()
        val image = BitmapFactory.decodeFile(model.uiState.value.exportedFile!!.path)
        assertEquals(32 to 48, image.width to image.height)
        assertTrue(model.uiState.value.dirty)
        assertEquals(2, folder.root.list()!!.size)
    }

    @Test fun failedModelLeavesThePictureAndRedoAlone() {
        every { ImageAi.erase(any(), any(), any(), any()) } throws IllegalStateException()
        val model = open()
        val before = model.uiState.value.preview
        model.set(ExposureOperation(1f))
        model.undo()
        model.erase(ImageAiModel.MI_GAN, strokes)
        waitFor { model.uiState.value.error }
        assertEquals(R.string.image_editor_ai_failed, model.uiState.value.failureMessage)
        assertSame(before, model.uiState.value.preview)
        assertTrue(model.uiState.value.canRedo)
        assertFalse(model.uiState.value.dirty)
        assertEquals(1, folder.root.list()!!.size)
    }

    private fun spyOnDraft(model: ImageEditorViewModel): ImageSessionDraft {
        val field = ImageEditorViewModel::class.java.getDeclaredField("draft").apply { isAccessible = true }
        return spyk(field.get(model) as ImageSessionDraft).also { field.set(model, it) }
    }

    @Test fun noSpaceAtEitherPixelWriteOrTheHistoryWriteLeavesAnUndoableEdit() {
        for (failure in 1..3) {
            val model = open()
            val draft = spyOnDraft(model)
            val exposure = ExposureOperation(.3f)
            model.set(exposure)
            model.waitForStep()
            val before = model.uiState.value.preview
            var writes = 0
            every { draft.writePixels(any(), any(), any()) } answers {
                if (++writes == failure) throw IOException("ENOSPC")
                callOriginal()
            }
            every { draft.writeHistory(any(), any(), any()) } answers {
                if (arg<ImageHistory>(1).steps.last().base != null && ++writes == failure) throw IOException("ENOSPC")
                callOriginal()
            }
            model.erase(ImageAiModel.MI_GAN, strokes)
            waitFor { model.uiState.value.error && model.uiState.value.exportProgress == null }
            assertEquals(failure, writes)
            assertEquals(R.string.file_job_reason_full, model.uiState.value.failureMessage)
            assertSame(before, model.uiState.value.preview)
            assertEquals(listOf(exposure), model.uiState.value.recipe.operations)
            assertTrue(directory(draft.token).listFiles().orEmpty().none { it.extension == "argb" })
            assertEquals(1, folder.root.list()!!.size)
            model.undo()
            assertFalse(model.uiState.value.dirty)
            model.discardDraft(null)
        }
    }

    @Test fun noSpaceSavingTheFinishedPictureKeepsTheWholeSessionForRetry() {
        val model = open()
        model.erase(ImageAiModel.MI_GAN, strokes)
        model.waitForStep()
        val token = requireNotNull(model.draftJson())
        mockkObject(BitmapRecipeRenderer)
        try {
            every { BitmapRecipeRenderer.write(any(), any(), any(), any(), any(), any(), any()) } throws IOException("ENOSPC")
            model.save()
            waitFor { model.uiState.value.error }
            assertEquals(R.string.file_job_reason_full, model.uiState.value.failureMessage)
            assertNull(model.uiState.value.exportedFile)
            assertTrue(model.uiState.value.dirty)
            assertEquals(1, folder.root.list()!!.size)
            open(token).checkPicture(model.uiState.value.preview!!)
        } finally {
            unmockkObject(BitmapRecipeRenderer)
        }
        model.consumeMessages()
        model.save()
        model.waitForStep()
        assertTrue(model.uiState.value.savedCopy)
        assertEquals("photo-bearbeitet.jpg", model.uiState.value.exportedFile!!.name)
    }

    @Test fun noSpaceRecordingTheSaveReleasesTheNameAndRecoveryChecksTheActualPicture() {
        val model = open()
        val draft = spyOnDraft(model)
        model.erase(ImageAiModel.MI_GAN, strokes)
        model.waitForStep()
        val token = requireNotNull(model.draftJson())
        every { draft.recordSave(any(), any(), any()) } throws IOException("ENOSPC")
        model.save()
        waitFor { model.uiState.value.error }
        assertEquals(R.string.file_job_reason_full, model.uiState.value.failureMessage)
        assertEquals(listOf(source), folder.root.listFiles()!!.toList())
        open(token).checkPicture(model.uiState.value.preview!!)
        model.consumeMessages()
        every { draft.recordSave(any(), any(), any()) } answers { callOriginal() }
        every { draft.finish() } returns Unit
        model.save()
        model.waitForStep()
        val file = requireNotNull(model.uiState.value.exportedFile)
        val bytes = file.readBytes()
        file.writeBytes(ByteArray(bytes.size))
        open(token).checkPicture(model.uiState.value.preview!!)
        file.writeBytes(bytes)
        assertEquals(file, open(token).uiState.value.exportedFile)
        assertTrue(directory(token).listFiles()!!.none { it.extension == "argb" })
    }

    @Test fun noTwoFullBitmapsAreAliveAtTheDecodeRenderModelOrWriteBoundaries() {
        val model = open(edge = 4)
        val draft = spyOnDraft(model)
        val full = mutableListOf<Bitmap>()
        var peak = 0
        fun observe(bitmap: Bitmap) {
            if (bitmap.width == 16 && bitmap.height == 12 && full.none { it === bitmap }) full += bitmap
            peak = maxOf(peak, full.count { !it.isRecycled })
        }
        every { draft.writePixels(any(), any(), any()) } answers {
            observe(firstArg())
            callOriginal()
        }
        every { ImageAi.erase(any(), any(), any(), any()) } answers { observe(arg(2)) }
        mockkObject(BitmapRecipeRenderer)
        try {
            every { BitmapRecipeRenderer.renderPixels(any(), any(), any(), any(), any(), any(), any(), any()) } answers {
                assertTrue(full.all { it.isRecycled })
                callOriginal().also(::observe)
            }
            model.set(ExposureOperation(.5f))
            model.waitForStep()
            repeat(2) {
                model.erase(ImageAiModel.MI_GAN, strokes)
                model.waitForStep()
            }
            model.save()
            model.waitForStep()
            assertEquals(4, full.size)
            assertEquals(1, peak)
            assertTrue(full.all { it.isRecycled })
        } finally {
            unmockkObject(BitmapRecipeRenderer)
        }
    }

    @Test fun abandoningARedoBranchAndDiscardingRemoveOnlyTheirOwnPictures() {
        val model = open()
        repeat(2) {
            model.erase(ImageAiModel.MI_GAN, strokes)
            model.waitForStep()
        }
        val dir = directory(model.draftJson()!!)
        fun images() = dir.listFiles()!!.count { it.extension == "argb" }
        assertEquals(2, images())
        model.undo()
        model.waitForStep()
        assertEquals(2, images())
        model.set(ExposureOperation(.5f))
        model.waitForStep()
        assertEquals(1, images())
        assertFalse(model.uiState.value.canRedo)
        val old = directory("ai-" + java.util.UUID.randomUUID())
        assertTrue(old.mkdir())
        File(old, "lost.argb").writeText("old")
        assertTrue(old.setLastModified(System.currentTimeMillis() - TimeUnit.DAYS.toMillis(8)))
        ImageSessionDraft.cleanUp(app)
        assertFalse(old.exists())
        assertEquals(1, images())
        model.discardDraft(null)
        waitFor { !dir.exists() }
    }

    @Test fun aPrivateVaultFileCannotBecomeAnAiDraftOrAShare() {
        source = source.copyTo(File(app.noBackupFilesDir, "vault/photo.jpg"))
        val model = open()
        val draft = spyOnDraft(model)
        model.erase(ImageAiModel.MI_GAN, strokes)
        waitFor { model.uiState.value.error }
        assertFalse(model.uiState.value.hasAi)
        assertFalse(directory(draft.token).exists())
        val share = EditedShareViewModel(app)
        model.share(share)
        waitFor { share.state.value == EditedShareViewModel.State.Failed }
    }

    @Test fun ordinarySaveStillOnlyWritesTheRecipe() {
        val bytes = source.readBytes()
        val model = open()
        val exposure = ExposureOperation(.4f)
        model.set(exposure)
        model.save()
        waitFor { model.uiState.value.saveResult != null }
        assertNull(model.uiState.value.saveResult!!.failure)
        assertEquals(EditRecipe(listOf(exposure)).toJson(), store.find(source.toPath())!!.toFile().readText())
        assertArrayEquals(bytes, source.readBytes())
        assertEquals(2, folder.root.list()!!.size)
    }
}
