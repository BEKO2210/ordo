/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import androidx.exifinterface.media.ExifInterface
import coil.Coil
import coil.ImageLoader
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.spyk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import io.mockk.unmockkStatic
import java.io.File
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import me.zhanghai.android.files.R
import me.zhanghai.android.files.editor.image.ai.ImageAi
import me.zhanghai.android.files.editor.image.ai.ImageAiModel
import me.zhanghai.android.files.editor.image.ai.OnnxModel
import me.zhanghai.android.files.editor.image.ai.cleanCutoutMask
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
        val untouched = BitmapFactory.decodeFile(source.path)
        val start = BitmapRecipeRenderer.render(untouched, recipe)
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
            assertTrue(untouched.sameAs(model.uiState.value.originalPreview!!))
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

    @Test fun saveRespectsLocationAndCameraPrivacyButKeepsAutomaticFormatAndFullSize() {
        source.outputStream().use {
            Bitmap.createBitmap(1200, 12, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 95, it)
        }
        ExifInterface(source).apply {
            setAttribute(ExifInterface.TAG_MAKE, "Camera")
            setLatLong(52.52, 13.405)
            saveAttributes()
        }
        val previous = ImageExportOptionsStore.read()
        try {
            for (strip in listOf(true, false)) {
                ImageExportOptionsStore.write(ImageExportOptions(ImageExportFormat.PNG, ImageExportSize.EDGE_1080, strip))
                val model = open()
                model.erase(ImageAiModel.MI_GAN, strokes)
                model.waitForStep()
                model.save()
                model.waitForStep()
                val file = requireNotNull(model.uiState.value.exportedFile)
                assertEquals("jpg", file.extension)
                val exif = ExifInterface(file)
                assertEquals(1200, exif.getAttributeInt(ExifInterface.TAG_IMAGE_WIDTH, 0))
                assertEquals(strip, exif.latLong == null)
                assertEquals(if (strip) null else "Camera", exif.getAttribute(ExifInterface.TAG_MAKE))
                assertNotNull(ExifInterface(source).latLong)
            }
        } finally {
            ImageExportOptionsStore.write(previous)
        }
    }

    @Test fun automaticHintMatchesTheSlidersAndReturnsAfterUndo() {
        source.outputStream().use { output ->
            val image = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
            for (y in 0 until 64) for (x in 0 until 64) {
                val v = 26 + x
                image.setPixel(x, y, Color.rgb(v + 4, v, v - 4))
            }
            image.compress(Bitmap.CompressFormat.JPEG, 100, output)
        }
        val model = open()
        val hint = model.automaticHint
        assertTrue(hint.operations.any { it is ExposureOperation && it.ev > 1f })
        model.autoAdjust()
        model.waitForStep()
        assertEquals(hint, model.uiState.value.recipe)
        assertTrue(model.automaticHint.operations.isEmpty())
        model.undo()
        model.waitForStep()
        assertFalse(model.uiState.value.canUndo)
        assertEquals(hint, model.automaticHint)
    }

    @Test fun cutoutPreviewAndPngUseTheSameSoftEdgeAndRepairedMask() {
        val model = open()
        val row = 5 * 16
        mask[row] = .9f
        mask[row + 3] = .25f
        mask[row + 8] = 0f
        cleanCutoutMask(mask, 16, 12)
        model.cutoutAuto(ImageAiModel.U2NETP)
        waitFor { model.hasCutout }
        val overlay = requireNotNull(model.uiState.value.cutoutOverlay).pixels
        assertEquals(160, overlay[row] ushr 24)
        assertEquals(119, overlay[row + 3] ushr 24)
        assertEquals(0, overlay[row + 8] ushr 24)
        model.saveCutout()
        model.waitForStep()
        model.save()
        model.waitForStep()
        val copy = BitmapFactory.decodeFile(requireNotNull(model.uiState.value.exportedFile).path)
        assertEquals(0, Color.alpha(copy.getPixel(0, 5)))
        assertEquals(64, Color.alpha(copy.getPixel(3, 5)))
        assertEquals(255, Color.alpha(copy.getPixel(8, 5)))
    }

    @Test fun autoAndClippingOnlySeeTheSubjectOfACutout() {
        val model = open()
        model.set(ExposureOperation(2f))
        model.waitForStep()
        val subject = autoAdjust(model.uiState.value.histogram!!).filterNot(EditOperation::isNeutral)
        every { ImageAi.autoMask(any(), any(), any()) } returns FloatArray(192) { if (it % 16 < 12) 0f else 1f }
        model.cutoutAuto(ImageAiModel.U2NETP)
        waitFor { model.hasCutout }
        model.saveCutout()
        model.waitForStep()
        val state = model.uiState.value
        assertEquals(12, state.histogram!!.pixelCount)
        assertEquals(0f, state.histogram!!.clippedShadows, 0f)
        assertTrue(state.clippingOverlay!!.pixels.all { it == 0 })
        model.autoAdjust()
        model.waitForStep()
        assertEquals(subject, model.uiState.value.recipe.operations)
    }

    @Test fun reopenedCropComparesAgainstTheWholeOriginalEvenAfterAnAiStep() {
        val original = BitmapFactory.decodeFile(source.path)
        val recipe = EditRecipe(listOf(CropOperation(0f, 0f, .75f, 1f)))
        store.save(source.toPath(), recipe)
        val model = open()
        model.checkPicture(BitmapRecipeRenderer.render(original, recipe))
        assertTrue(original.sameAs(model.uiState.value.originalPreview!!))
        assertTrue(model.uiState.value.changedGeometry)
        model.erase(ImageAiModel.MI_GAN, strokes)
        model.waitForStep()
        assertTrue(model.uiState.value.changedGeometry)
        model.reset()
        model.checkPicture(original)
        assertFalse(model.uiState.value.changedGeometry)
    }

    @Test fun aPngWithAnExifTurnKeepsTheStageOrientationThroughAnAiStep() {
        source = folder.newFile("turned.png")
        val photo = Bitmap.createBitmap(16, 12, Bitmap.Config.ARGB_8888).apply { setPixel(1, 2, Color.GREEN) }
        source.outputStream().use { photo.compress(Bitmap.CompressFormat.PNG, 100, it) }
        ExifInterface(source).apply {
            setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_ROTATE_90.toString())
            saveAttributes()
        }
        val model = open()
        model.checkPicture(photo)
        model.erase(ImageAiModel.MI_GAN, strokes)
        model.checkPicture(photo.apply { setPixel(8, 6, Color.RED) })
    }

    @Test fun aMissingLookIsReportedAndTheRemainingEditsReachTheModelAndExport() {
        val look = LutOperation("a".repeat(64), 1f)
        val model = open()
        val exposure = ExposureOperation(.7f)
        model.set(exposure)
        model.set(look)
        model.waitForStep()
        assertTrue(model.uiState.value.unknownOperations)
        val expected = BitmapRecipeRenderer.render(BitmapFactory.decodeFile(source.path), EditRecipe(listOf(exposure)))
        expected.setPixel(8, 6, Color.RED)
        model.erase(ImageAiModel.MI_GAN, strokes)
        model.checkPicture(expected)
        model.set(look)
        model.waitForStep()
        model.export(ImageExportOptions(ImageExportFormat.PNG))
        model.waitForStep()
        assertTrue(expected.sameAs(BitmapFactory.decodeFile(model.uiState.value.exportedFile!!.path)))
    }

    @Test fun previewAveragesTheWholeBlockWithoutDarkeningTransparentEdges() {
        every { ImageAi.erase(any(), any(), any(), any()) } answers {
            val bitmap = arg<Bitmap>(2)
            bitmap.setHasAlpha(true)
            bitmap.eraseColor(Color.TRANSPARENT)
            for (y in 0 until 12) for (x in 0 until 16 step 4) bitmap.setPixel(x, y, Color.RED)
        }
        val model = open(edge = 4)
        model.erase(ImageAiModel.MI_GAN, strokes)
        model.waitForStep()
        val preview = model.uiState.value.preview!!
        assertEquals(4 to 3, preview.width to preview.height)
        for (y in 0 until 3) for (x in 0 until 4) {
            assertEquals(Color.argb(64, 255, 0, 0), preview.getPixel(x, y))
        }
    }

    @Test fun reducedCopyFiltersFineStripesJustLikeAnOrdinaryExport() {
        val stripes = Bitmap.createBitmap(IntArray(4320 * 64) { if (it % 4 == 0) Color.WHITE else Color.BLACK },
            4320, 64, Bitmap.Config.ARGB_8888)
        source = folder.newFile("lines.png")
        source.outputStream().use { stripes.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val recipe = EditRecipe(listOf(ExposureOperation(-.5f)))
        val reference = BitmapRecipeRenderer.export(stripes, recipe, source, sequenceOf(folder.root.resolve("ref.png")),
            ImageExportFormat.PNG, maxEdge = 1080)
        every { ImageAi.erase(any(), any(), any(), any()) } returns Unit
        val model = open()
        model.erase(ImageAiModel.MI_GAN, strokes)
        model.waitForStep()
        model.set(recipe.operations.single())
        model.waitForStep()
        model.export(ImageExportOptions(ImageExportFormat.PNG, ImageExportSize.EDGE_1080))
        model.waitForStep()
        val copy = BitmapFactory.decodeFile(model.uiState.value.exportedFile!!.path)
        assertEquals(1080, copy.width)
        assertTrue(BitmapFactory.decodeFile(reference.path).sameAs(copy))
    }

    @Test fun toolsUseTheCappedDecodeForLargeFallbackPicturesAndForEnlargingNativePictures() {
        val native = open()
        val header = folder.newFile("large.jxl").apply { writeBytes(byteArrayOf(0xff.toByte(), 0x0a, 1)) }
        val loader = "me.zhanghai.android.files.editor.image.ImageEditorViewModelKt"
        mockkStatic(loader)
        try {
            coEvery { decodePictureOriented(any(), header, 128) } returns Bitmap.createBitmap(128, 1, Bitmap.Config.ARGB_8888)
            coEvery { decodePictureOriented(any(), header, EXPORT_EDGE_CAP) } returns
                Bitmap.createBitmap(EXPORT_EDGE_CAP, 8, Bitmap.Config.ARGB_8888)
            coEvery { decodePictureOriented(any(), source, EXPORT_EDGE_CAP) } returns
                Bitmap.createBitmap(8, 6, Bitmap.Config.ARGB_8888)
            every { ImageAi.upscale(any(), any(), any(), any()) } answers {
                val input = arg<Bitmap>(1)
                Bitmap.createScaledBitmap(input, input.width * 4, input.height * 4, false)
            }
            native.upscale()
            native.waitForStep()
            assertEquals(ImageSize(32, 24), native.currentStep!!.base!!.size)
            source = header
            val model = open()
            model.erase(ImageAiModel.MI_GAN, strokes)
            model.waitForStep()
            assertEquals(ImageSize(EXPORT_EDGE_CAP, 8), model.currentStep!!.base!!.size)
        } finally {
            unmockkStatic(loader)
        }
    }

    @Test fun missingOrBrokenDraftLeavesTheSavedEditAvailableAndWarns() {
        val recipe = EditRecipe(listOf(ExposureOperation(.5f)))
        store.save(source.toPath(), recipe)
        val expected = BitmapRecipeRenderer.render(BitmapFactory.decodeFile(source.path), recipe)
        val model = open()
        model.erase(ImageAiModel.MI_GAN, strokes)
        model.waitForStep()
        val token = model.draftJson()!!
        directory(token).listFiles()!!.single { it.extension == "argb" }.writeText("broken")
        for (text in listOf(token, "{", null)) {
            val restored = ImageEditorViewModel(app)
            restored.initialize(source, 128, text, if (text == null) ImageEditorDrafts.newName() else null)
            waitFor { !restored.uiState.value.loading }
            restored.checkPicture(expected)
            assertTrue(restored.uiState.value.draftUnreadable)
            assertFalse(restored.uiState.value.dirty)
            assertEquals(recipe, restored.uiState.value.recipe)
        }
    }

    @Test fun failingToRenderASavedEditStillOpensTheOriginalAndProtectsTheSidecar() {
        val original = BitmapFactory.decodeFile(source.path)
        val recipe = EditRecipe(listOf(ExposureOperation(.5f)))
        val file = store.save(source.toPath(), recipe).toFile()
        val saved = file.readBytes()
        mockkObject(BitmapRecipeRenderer)
        try {
            every { BitmapRecipeRenderer.render(any(), recipe, any(), any(), any(), any(), any(), any()) } throws
                IllegalArgumentException("Invalid edit")
            val model = open()
            model.checkPicture(original)
            assertTrue(model.uiState.value.savedRecipeUnreadable)
            assertArrayEquals(saved, file.readBytes())
            model.set(ExposureOperation(.25f))
            model.waitForStep()
            model.save()
            waitFor { model.uiState.value.saveResult != null }
            assertNull(model.uiState.value.saveResult!!.failure)
            assertArrayEquals(saved, File(file.path + ".bak").readBytes())
        } finally {
            unmockkObject(BitmapRecipeRenderer)
        }
    }

    @Test fun aGestureSnapshotBeatsOldHistoryButNeverRollsBackANewerFinishedStep() {
        val model = open()
        model.erase(ImageAiModel.MI_GAN, strokes)
        model.waitForStep()
        val token = model.draftJson()!!
        model.beginChange()
        model.set(ExposureOperation(.5f), final = false)
        model.waitForStep()
        val snapshot = model.draftJson()!!
        assertTrue(snapshot.startsWith("$token\n"))
        val resumed = open(snapshot)
        resumed.checkPicture(model.uiState.value.preview!!)
        resumed.cutoutAuto(ImageAiModel.U2NETP)
        waitFor { resumed.hasCutout }
        resumed.saveCutout()
        resumed.waitForStep()
        val latest = resumed.uiState.value.preview!!
        val restored = open(snapshot)
        restored.checkPicture(latest)
        assertEquals(AiMode.SUBJECT, restored.currentStep!!.base!!.mode)
        open(token).checkPicture(latest)
        restored.undo()
        restored.checkPicture(model.uiState.value.preview!!)
    }

    @Test fun snapshotTakenBeforeTheFirstCheckpointFindsTheFinishedStep() {
        val model = open()
        val draft = spyOnDraft(model)
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        every { draft.prepare() } answers {
            started.countDown()
            check(release.await(20, TimeUnit.SECONDS))
            callOriginal()
        }
        val snapshot = try {
            model.erase(ImageAiModel.MI_GAN, strokes)
            waitFor { started.count == 0L }
            requireNotNull(model.draftJson())
        } finally {
            release.countDown()
        }
        model.waitForStep()
        open(snapshot).checkPicture(model.uiState.value.preview!!)
    }

    @Test fun brokenNewerSnapshotFallsBackToTheLastCompleteAiPicture() {
        val model = open()
        model.erase(ImageAiModel.MI_GAN, strokes)
        model.waitForStep()
        val committed = model.uiState.value.preview!!
        model.beginChange()
        model.set(ExposureOperation(.3f), final = false)
        model.waitForStep()
        val truncated = model.draftJson()!!.substringBeforeLast('\n')
        val restored = open(truncated)
        restored.checkPicture(committed)
        assertTrue(restored.uiState.value.draftUnreadable)
        assertTrue(restored.uiState.value.canUndo)
    }

    @Test fun oversizedGestureWarnsOnlyWhenTheNewRevisionDidNotReachDisk() {
        val model = open()
        model.erase(ImageAiModel.MI_GAN, strokes)
        model.waitForStep()
        val points = List(1000) { MaskPoint((it % 100) / 100f, (it % 80) / 80f) }
        val local = LocalAdjustmentOperation(BrushMask(List(8) { BrushStroke(points, .1f, .5f) }),
            listOf(ExposureOperation(.5f)))
        val index = model.addLocal(local)
        model.waitForStep()
        model.updateLocal(index, local.copy(opacity = .5f), final = false)
        model.waitForStep()
        val snapshot = model.draftJson()!!
        assertTrue(snapshot.length <= MAX_DRAFT_CHARS)
        val before = open(snapshot)
        assertTrue(before.uiState.value.draftUnreadable)
        assertTrue(before.uiState.value.hasAi)
        assertEquals(local, before.uiState.value.recipe.operations.single())
        model.endChange()
        model.waitForStep()
        val after = open(snapshot)
        assertFalse(after.uiState.value.draftUnreadable)
        assertEquals(model.uiState.value.recipe, after.uiState.value.recipe)
    }

    @Test fun killDuringInferenceRestoresOnlyTheCommittedHistory() {
        val model = open()
        model.set(ExposureOperation(.5f))
        model.waitForStep()
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        every { ImageAi.erase(any(), any(), any(), any()) } answers {
            arg<Bitmap>(2).eraseColor(Color.RED)
            started.countDown()
            check(release.await(20, TimeUnit.SECONDS))
        }
        try {
            model.erase(ImageAiModel.MI_GAN, strokes)
            waitFor { started.count == 0L }
            val restored = open(model.draftJson()!!)
            restored.checkPicture(model.uiState.value.preview!!)
            assertFalse(restored.uiState.value.hasAi)
            assertFalse(restored.uiState.value.canRedo)
            assertTrue(restored.uiState.value.canUndo)
        } finally {
            model.cancelExport()
            release.countDown()
            model.waitForStep()
        }
    }

    @Test fun eraseChangesOnlyPaintedPixelsAndKeepsTheirAlpha() {
        unmockkObject(ImageAi)
        val model = ImageAiModel.MI_GAN
        val inference = mockk<OnnxModel>(relaxUnitFun = true)
        mockkObject(model)
        try {
            every { model.load(any(), any()) } returns inference
            every { inference.run(any()) } answers {
                val inputs = firstArg<Map<String, Pair<FloatArray, LongArray>>>()
                val hole = inputs.getValue("mask").first
                assertEquals(1f, hole[256 * 512 + 256], 0f)
                assertEquals(0f, hole.first(), 0f)
                mapOf("output" to FloatArray(hole.size * 3) { if (it < hole.size) 1f else 0f })
            }
            val blue = Color.argb(128, 0, 0, 255)
            val picture = Bitmap.createBitmap(9, 9, Bitmap.Config.ARGB_8888).apply { eraseColor(blue) }
            val brush = BrushMask(listOf(BrushStroke(listOf(MaskPoint(.5f, .5f)), .4f, 0f)))
            ImageAi.erase(app, model, picture, brush)
            for (y in 0..8) for (x in 0..8) {
                val painted = x in 3..5 && y in 3..5
                assertEquals(if (painted) Color.argb(128, 255, 0, 0) else blue, picture.getPixel(x, y))
            }
        } finally {
            unmockkObject(model)
        }
    }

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
        for (failure in 0..3) {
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
                if (failure == 0) throw IOException("ENOSPC")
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
            val strip = ImageExportOptionsStore.read().stripMetadata
            every {
                BitmapRecipeRenderer.write(any(), any(), any(), any(), stripMetadata = strip, beforePublish = any())
            } throws IOException("ENOSPC")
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
        val sizes = mutableListOf<ImageSize>()
        var peak = 0
        fun observe(bitmap: Bitmap) {
            if (bitmap.width >= 16 && bitmap.height >= 12 && full.none { it === bitmap }) {
                full += bitmap
                sizes += ImageSize(bitmap.width, bitmap.height)
            }
            peak = maxOf(peak, full.count { !it.isRecycled })
        }
        every { draft.writePixels(any(), any(), any()) } answers {
            observe(firstArg())
            callOriginal()
        }
        every { ImageAi.erase(any(), any(), any(), any()) } answers { observe(arg(2)) }
        val inference = mockk<OnnxModel>(relaxUnitFun = true)
        mockkObject(BitmapRecipeRenderer, ImageAiModel.REAL_ESRGAN)
        try {
            every { ImageAiModel.REAL_ESRGAN.load(any(), any()) } returns inference
            every { inference.run(any()) } answers {
                assertTrue(full.all { it.isRecycled })
                mapOf("output" to FloatArray(64 * 48 * 3))
            }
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
            model.upscale()
            model.waitForStep()
            assertEquals(ImageSize(64, 48), model.currentStep!!.base!!.size)
            model.save()
            model.waitForStep()
            assertEquals(List(4) { ImageSize(16, 12) } + List(2) { ImageSize(64, 48) }, sizes)
            assertEquals(1, peak)
            assertTrue(full.all { it.isRecycled })
        } finally {
            unmockkObject(BitmapRecipeRenderer, ImageAiModel.REAL_ESRGAN)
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
