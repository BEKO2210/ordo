/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image

import android.graphics.Bitmap
import android.os.Looper
import android.os.Bundle
import android.widget.CheckBox
import android.widget.RadioButton
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.Toolbar
import androidx.lifecycle.ViewModelProvider
import java.io.File
import java.time.Duration
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import java8.nio.file.Paths
import me.zhanghai.android.files.R
import me.zhanghai.android.files.testing.busyWorkers
import me.zhanghai.android.files.testing.useRobolectricApplication
import me.zhanghai.android.files.theme.night.NightModeHelper
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowDialog

/**
 * A configuration change (display zoom, font size, rotation) can destroy the editor before the work it posted while
 * creating its view has run. That work must notice and do nothing instead of crashing (S21, 21.12.2026).
 */
@RunWith(RobolectricTestRunner::class)
class ImageEditorRecreateTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun workPostedBeforeADestroyDoesNotCrash() {
        useRobolectricApplication()
        NightModeHelper.initialize(RuntimeEnvironment.getApplication())
        val file = temp.newFile("recreate.png")
        file.outputStream().use {
            Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        val intent = ImageEditorActivity.createIntent(RuntimeEnvironment.getApplication(), Paths.get(file.path))
        val controller = Robolectric.buildActivity(ImageEditorActivity::class.java, intent).setup()
        // The posted tool-width and crop work is still queued; the activity goes away first.
        controller.pause().stop().destroy()
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun largeUnsavedDraftSurvivesProcessRecreationThroughTheCache() {
        useRobolectricApplication()
        NightModeHelper.initialize(RuntimeEnvironment.getApplication())
        val file = picture("large-draft.png")
        val draftDirectory = File(RuntimeEnvironment.getApplication().cacheDir,
            "image-editor-drafts")
        draftDirectory.listFiles()?.forEach { it.delete() }
        draftDirectory.mkdirs()
        val abandoned = File(draftDirectory, "abandoned.json").apply {
            writeText("old")
            setLastModified(System.currentTimeMillis() - TimeUnit.DAYS.toMillis(8))
        }
        val intent = ImageEditorActivity.createIntent(RuntimeEnvironment.getApplication(), Paths.get(file.path))
        val first = Robolectric.buildActivity(ImageEditorActivity::class.java, intent).setup()
        val firstFragment = first.get().supportFragmentManager.fragments.single() as ImageEditorFragment
        val firstModel = ViewModelProvider(firstFragment)[ImageEditorViewModel::class.java]
        waitFor { !firstModel.uiState.value.loading }
        val points = List(1_000) { MaskPoint((it % 100) / 100f, (it % 80) / 80f) }
        firstModel.addLocal(LocalAdjustmentOperation(
            BrushMask(List(8) { BrushStroke(points, .1f, .5f) }), listOf(ExposureOperation(.5f))
        ))
        assertTrue(firstModel.draftJson()!!.length > 50_000)

        val saved = Bundle()
        first.saveInstanceState(saved).pause().stop().destroy()
        assertFalse(abandoned.exists())
        assertEquals(1, draftDirectory.listFiles().orEmpty().size)

        // Left again before the draft was read: it must still be there the next time.
        val early = Robolectric.buildActivity(ImageEditorActivity::class.java, intent).create(saved).start()
        val savedAgain = Bundle()
        early.saveInstanceState(savedAgain).stop().destroy()

        val second = Robolectric.buildActivity(ImageEditorActivity::class.java, intent)
            .create(savedAgain).start().resume().visible()
        val secondFragment = second.get().supportFragmentManager.fragments.single() as ImageEditorFragment
        val secondModel = ViewModelProvider(secondFragment)[ImageEditorViewModel::class.java]
        waitFor { !secondModel.uiState.value.loading }
        assertEquals(points.size, ((secondModel.uiState.value.recipe.operations.single() as LocalAdjustmentOperation)
            .mask as BrushMask).strokes.last().points.size)
        assertTrue(secondModel.uiState.value.dirty)
        // Kept while the editor is open, for a process that ends once more; gone once it is left.
        assertEquals(1, draftDirectory.list()!!.size)
        File(draftDirectory.parentFile, "draft.json").writeText("foreign")
        assertNull(ImageEditorDrafts.read("../draft.json"))
        second.get().finish()
        second.pause().stop().destroy()
        assertEquals(0, draftDirectory.list()!!.size)
    }

    @Test
    fun backBeforeARestoredDraftFinishesLoadingOffersDiscard() {
        useRobolectricApplication()
        NightModeHelper.initialize(RuntimeEnvironment.getApplication())
        val file = picture("early-back.png")
        val intent = ImageEditorActivity.createIntent(RuntimeEnvironment.getApplication(), Paths.get(file.path))
        val draftDirectory = File(RuntimeEnvironment.getApplication().cacheDir, "image-editor-drafts")
        val draftsBefore = draftDirectory.listFiles().orEmpty().map { it.name }.toSet()
        val first = Robolectric.buildActivity(ImageEditorActivity::class.java, intent).setup()
        val firstFragment = first.get().supportFragmentManager.fragments.single() as ImageEditorFragment
        val firstModel = ViewModelProvider(firstFragment)[ImageEditorViewModel::class.java]
        waitFor { !firstModel.uiState.value.loading }
        val points = List(1_000) { MaskPoint((it % 100) / 100f, (it % 80) / 80f) }
        firstModel.addLocal(LocalAdjustmentOperation(
            BrushMask(List(8) { BrushStroke(points, .1f, .5f) }), listOf(ExposureOperation(.5f))
        ))
        assertTrue(firstModel.draftJson()!!.length > 50_000)
        val saved = Bundle()
        first.saveInstanceState(saved).pause().stop().destroy()
        val draftName = draftDirectory.listFiles().orEmpty().map { it.name }.single { it !in draftsBefore }
        val controller = Robolectric.buildActivity(ImageEditorActivity::class.java, intent)
            .create(saved).start()
        try {
            val fragment = controller.get().supportFragmentManager.fragments.single() as ImageEditorFragment
            assertFalse(ViewModelProvider(fragment)[ImageEditorViewModel::class.java].isLoaded)
            controller.get().onBackPressedDispatcher.onBackPressed()
            assertFalse(controller.get().isFinishing)
            assertTrue(ImageEditorDrafts.read(draftName) != null)
            val before = ShadowDialog.getLatestDialog() as AlertDialog
            assertTrue(before.isShowing)

            controller.recreate()
            val dialog = ShadowDialog.getLatestDialog() as AlertDialog
            assertNotSame(before, dialog)
            assertFalse(before.isShowing)
            assertTrue(dialog.isShowing)
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
            waitFor { controller.get().isFinishing && !dialog.isShowing }
            assertTrue(controller.get().isFinishing)
        } finally {
            controller.pause().stop().destroy()
            ImageEditorDrafts.delete(draftName)
        }
    }

    @Test
    fun aDraftThatCannotBeWrittenLeavesTheOneBefore() {
        useRobolectricApplication()
        val name = ImageEditorDrafts.write("first", null)
        val directory = File(RuntimeEnvironment.getApplication().cacheDir, "image-editor-drafts")
        val aside = File(directory.parentFile, "aside")
        assertTrue(directory.renameTo(aside))
        directory.writeText("no folder, so nothing can be written into it")

        assertEquals(name, ImageEditorDrafts.write("second", name))

        directory.delete()
        aside.renameTo(directory)
        assertEquals("first", ImageEditorDrafts.read(name))
        ImageEditorDrafts.delete(name)
    }

    /** The save closes the editor when it is done: what was changed while it was writing belongs to it. */
    @Test
    fun aChangeMadeWhileSavingIsSavedToo() {
        useRobolectricApplication()
        NightModeHelper.initialize(RuntimeEnvironment.getApplication())
        val file = picture("save.png")
        val intent = ImageEditorActivity.createIntent(RuntimeEnvironment.getApplication(), Paths.get(file.path))
        val controller = Robolectric.buildActivity(ImageEditorActivity::class.java, intent).setup()
        val fragment = controller.get().supportFragmentManager.fragments.single() as ImageEditorFragment
        val model = ViewModelProvider(fragment)[ImageEditorViewModel::class.java]
        waitFor { !model.uiState.value.loading }
        model.set(ExposureOperation(.5f))
        controller.get().findViewById<Toolbar>(R.id.toolbar).menu.performIdentifierAction(R.id.action_save, 0)
        model.set(ExposureOperation(1f))
        waitFor { controller.get().isFinishing }
        val store = EditRecipeStore(File(RuntimeEnvironment.getApplication().applicationInfo.dataDir,
            "no_backup/image-edit-recipes").toPath())
        assertEquals(listOf(ExposureOperation(1f)), store.load(file.toPath())!!.recipe.operations)
        controller.pause().stop().destroy()
    }

    @Test
    fun exportChoicesAndDialogSurviveRotation() {
        useRobolectricApplication()
        NightModeHelper.initialize(RuntimeEnvironment.getApplication())
        val file = picture("export-dialog.png")
        val intent = ImageEditorActivity.createIntent(RuntimeEnvironment.getApplication(), Paths.get(file.path))
        val controller = Robolectric.buildActivity(ImageEditorActivity::class.java, intent).setup()
        controller.get().findViewById<Toolbar>(R.id.toolbar).menu
            .performIdentifierAction(R.id.action_export, 0)
        val before = ShadowDialog.getLatestDialog() as AlertDialog
        before.findViewById<RadioButton>(R.id.imageExportPng)!!.isChecked = true
        before.findViewById<RadioButton>(R.id.imageExport2048)!!.isChecked = true
        before.findViewById<CheckBox>(R.id.imageExportStripMetadata)!!.isChecked = false

        controller.recreate()
        val restored = ShadowDialog.getLatestDialog() as AlertDialog
        assertTrue(restored.isShowing)
        assertTrue(restored.findViewById<RadioButton>(R.id.imageExportPng)!!.isChecked)
        assertTrue(restored.findViewById<RadioButton>(R.id.imageExport2048)!!.isChecked)
        assertFalse(restored.findViewById<CheckBox>(R.id.imageExportStripMetadata)!!.isChecked)
        controller.pause().stop().destroy()
    }

    private fun picture(name: String): File = temp.newFile(name).also { file ->
        file.outputStream().use {
            Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    private fun waitFor(condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (!condition()) {
            check(System.currentTimeMillis() < end) { "timed out\n${busyWorkers()}" }
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
            Thread.yield()
        }
    }
}
