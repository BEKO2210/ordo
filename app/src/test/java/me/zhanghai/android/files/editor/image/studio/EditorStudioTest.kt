/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image.studio

import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Rect
import android.graphics.RectF
import android.os.Looper
import android.view.MenuItem
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.ListView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.content.edit
import androidx.core.view.children
import androidx.core.view.isVisible
import androidx.lifecycle.ViewModelProvider
import io.mockk.every
import io.mockk.mockkObject
import io.mockk.unmockkObject
import java.io.File
import java.time.Duration
import java8.nio.file.Paths
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.defaultSharedPreferences
import me.zhanghai.android.files.editor.image.AiMode
import me.zhanghai.android.files.editor.image.BrushMask
import me.zhanghai.android.files.editor.image.ExposureOperation
import me.zhanghai.android.files.editor.image.LocalMaskOverlayView
import me.zhanghai.android.files.editor.image.savedPicturePlace
import me.zhanghai.android.files.editor.image.ai.ImageAi
import me.zhanghai.android.files.editor.image.ai.ImageAiModel
import me.zhanghai.android.files.editor.image.ImageEditorActivity
import me.zhanghai.android.files.editor.image.ImageEditorUiState
import me.zhanghai.android.files.editor.image.ImageEditorViewModel
import me.zhanghai.android.files.editor.image.ImageSize
import me.zhanghai.android.files.editor.image.LinearGradientMask
import me.zhanghai.android.files.editor.image.LocalAdjustmentOperation
import me.zhanghai.android.files.editor.image.LookTile
import me.zhanghai.android.files.editor.image.Tool
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.testing.ZOOMED_PHONE
import me.zhanghai.android.files.testing.layoutProblems
import me.zhanghai.android.files.testing.resetSnackbarManager
import me.zhanghai.android.files.testing.settleLayout
import me.zhanghai.android.files.testing.useRobolectricApplication
import me.zhanghai.android.files.theme.night.NightModeHelper
import me.zhanghai.android.files.util.getColorByAttr
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.shadows.ShadowDialog
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The picture editor in the new design: every control of the classic one is there, whole, and does the same. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "de-w411dp-h891dp-xxhdpi")
class EditorStudioTest {
    @get:Rule
    val temp = TemporaryFolder()

    private var controller: ActivityController<ImageEditorActivity>? = null
    private lateinit var activity: ImageEditorActivity
    private val model get() = ViewModelProvider(activity.supportFragmentManager.fragments.single())[ImageEditorViewModel::class.java]

    @After
    fun tearDown() {
        controller?.pause()?.stop()?.destroy()
        Settings.DESIGN.putValue("classic")
        Settings.MOTION.putValue("full")
        defaultSharedPreferences.edit { remove("image_editor_panel_bottom") }
        resetSnackbarManager()
    }

    private fun launch(design: String = "golden", fontScale: Float = 1f, panelBelow: Boolean = false) {
        RuntimeEnvironment.setFontScale(fontScale)
        useRobolectricApplication()
        resetSnackbarManager()
        defaultSharedPreferences.edit { putBoolean("image_editor_panel_bottom", panelBelow) }
        Settings.DESIGN.putValue(design)
        NightModeHelper.initialize(RuntimeEnvironment.getApplication())
        val file = temp.newFile("studio.png")
        file.outputStream().use {
            Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF6080A0.toInt()) }
                .compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        val intent = ImageEditorActivity.createIntent(RuntimeEnvironment.getApplication(), Paths.get(file.path))
        activity = Robolectric.buildActivity(ImageEditorActivity::class.java, intent).also { controller = it }.setup().get()
        waitFor { model.uiState.value.preview != null }
        settle()
    }

    private fun waitFor(condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (!condition()) {
            check(System.currentTimeMillis() < end) { "timed out" }
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
            Thread.yield()
        }
    }

    private fun settle() = repeat(6) { settleLayout(activity) }

    private fun <T : View> view(id: Int): T = activity.findViewById(id)

    private fun open(tool: Tool) {
        view<ViewGroup>(R.id.toolRow).children.single { it.tag == tool }.performClick()
        settle()
    }

    private fun View.all(): Sequence<View> = sequenceOf(this) + ((this as? ViewGroup)?.children?.flatMap { it.all() } ?: emptySequence())

    private fun toolBar() = view<ViewGroup>(R.id.studioRoot).children.single { it is ToolBarView }

    private fun tapOnBar(name: String) {
        toolBar().all().single { it.contentDescription == name && it.isShown }.performClick()
        settle()
    }

    private fun aiPage() = view<ViewGroup>(R.id.studioContent).children.single { it is AiStudioPage } as ViewGroup

    private fun problems(): String {
        val problems = mutableListOf<String>()
        problems += layoutProblems(view(R.id.studioBar)).map { "bar: $it" }
        for (tool in STUDIO_TOOLS) {
            open(tool)
            val root = if (tool == Tool.AI) aiPage() else view<ViewGroup>(R.id.controls)
            // The value text is there for screen readers only and drawn in no colour.
            problems += layoutProblems(root).filterNot { "valueText" in it }.map { "$tool: $it" }
            val foot = view<View>(R.id.toolScroll).takeIf { it.isShown } ?: view<ViewGroup>(R.id.studioRoot).children.last { it is ToolBarView }
            problems += layoutProblems(foot as ViewGroup).map { "$tool foot: $it" }
            // A name on two lines beside names on one: the row must be high enough for it.
            root.all().filterIsInstance<StudioOptionView>().forEach { dial ->
                val row = dial.parent as View
                val label = dial.getChildAt(1) as TextView
                if (label.layout.lineCount > label.maxLines || dial.bottom > row.height || label.bottom > dial.height) {
                    problems += "$tool: the name ${label.text} is cut"
                }
            }
        }
        return problems.joinToString("\n")
    }

    @Test
    fun everyToolIsThereAndWhole() {
        launch()
        assertEquals(Tool.entries.toSet(), STUDIO_TOOLS.toSet())
        assertEquals("", problems())
    }

    @Test
    fun namesAreWholeInALargerFont() {
        launch(fontScale = 1.3f)
        assertEquals("", problems())
    }

    @Test
    @Config(qualifiers = ZOOMED_PHONE)
    fun nothingIsCutWithDisplayZoomAndTheLargestFont() {
        launch(fontScale = 2f)
        assertEquals("", problems())
    }

    @Test
    @Config(qualifiers = "de-w891dp-h411dp-land-xxhdpi")
    fun nothingIsCutOnAPhoneOnItsSide() {
        launch()
        assertEquals("", problems())
    }

    @Test
    @Config(qualifiers = "de-w891dp-h411dp-land-xxhdpi")
    fun cropOnALowWindowKeepsUndoBesideThePhoto() {
        launch()
        open(Tool.CROP)
        val preview = view<android.widget.ImageView>(R.id.preview)
        val history = view<View>(R.id.studioHistory)
        val stage = view<ViewGroup>(R.id.previewContainer)
        assertEquals("photo uses full height; undo is not over the crop frame", 0, preview.paddingTop)
        assertTrue("undo/redo stand in a column on the stage", history.parent !== view<View>(R.id.studioBar) && stage.all().contains(history))
        assertTrue("photo clears the undo column", preview.paddingStart > 0)
    }

    @Test
    @Config(qualifiers = "de-w1280dp-h800dp-land-xhdpi")
    fun nothingIsCutOnATablet() {
        launch(fontScale = 1.3f)
        assertEquals("", problems())
    }

    @Test
    fun theStudioIsDarkWithALightAndADarkSystem() {
        for (mode in listOf("notnight", "night")) {
            RuntimeEnvironment.setQualifiers("+$mode")
            launch()
            assertEquals(mode, Configuration.UI_MODE_NIGHT_YES, activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK)
            assertNotNull(activity.findViewById<View>(R.id.studioBar))
            controller?.pause()?.stop()?.destroy()
            controller = null
            temp.delete()
            temp.create()
        }
    }

    @Test
    fun theClassicEditorHasNothingOfTheStudio() {
        launch(design = "classic")
        assertNull(activity.findViewById<View>(R.id.studioBar))
        assertTrue(view<View>(R.id.toolbar).isShown)
        assertEquals(android.graphics.Color.BLACK,
            (view<View>(R.id.preview).rootView.findViewById<ViewGroup>(R.id.appBar).parent as View).background
                .let { it as android.graphics.drawable.ColorDrawable }.color)
        // The tools in their order of today, as text buttons, the light panel with chips.
        assertEquals(Tool.entries, view<ViewGroup>(R.id.toolRow).children.map { it.tag }.toList())
        assertTrue(view<ViewGroup>(R.id.choiceRow).children.all { it is com.google.android.material.chip.Chip })
        assertNull(view<ViewGroup>(R.id.controls).all().firstOrNull { it is StudioOptionView || it is LookCardView })
        assertNull((view<View>(R.id.ruler) as me.zhanghai.android.files.editor.image.ValueRulerView).accent)
    }

    @Test
    fun aDialShowsItsValueAndADoubleTapPutsItBack() {
        launch()
        // "Auto" stands before the adjustments.
        assertEquals("Auto", view<ViewGroup>(R.id.choiceRow).getChildAt(0).contentDescription)
        val dials = view<ViewGroup>(R.id.choiceRow).children.drop(1).toList()
        assertEquals("Belichtung", dials[0].contentDescription)
        view<View>(R.id.plus).performClick()
        settle()
        assertEquals("+0,01", dials[0].stateDescription)
        assertEquals("Belichtung: +0,01", view<TextView>(R.id.valueText).text.toString())
        dials[0].performClick()
        dials[0].performClick()
        settle()
        assertEquals("0,00", dials[0].stateDescription)
        assertTrue(model.uiState.value.recipe.operations.none { it is ExposureOperation })
    }

    @Test
    fun theGlassBarRunsTheMenuOfTheClassicBar() {
        launch()
        val undo = view<ImageButton>(R.id.studioUndo)
        assertFalse(undo.isEnabled)
        assertFalse(view<View>(R.id.studioCompare).isEnabled)
        view<View>(R.id.plus).performClick()
        settle()
        assertTrue(undo.isEnabled)
        assertTrue(view<View>(R.id.studioCompare).isEnabled)
        undo.performClick()
        settle()
        assertTrue(model.uiState.value.recipe.operations.isEmpty())
        assertTrue(view<View>(R.id.studioRedo).isEnabled)
    }

    @Test
    fun aToolHasItsOwnBarWhoseXGivesTheChangeBackAndWhoseTickKeepsIt() {
        launch()
        assertTrue(view<View>(R.id.toolScroll).isShown)
        open(Tool.EFFECTS)
        assertFalse("the dock makes room", view<View>(R.id.toolScroll).isShown)
        for (id in listOf(R.id.studioClose, R.id.studioMore, R.id.studioSave)) assertFalse("one way out", view<View>(id).isShown)
        assertTrue(view<View>(R.id.studioUndo).isShown && view<View>(R.id.studioRedo).isShown)
        repeat(3) { view<View>(R.id.plus).performClick() }
        settle()
        assertEquals(1, model.uiState.value.recipe.operations.size)
        tapOnBar("Abbrechen")
        assertTrue(model.uiState.value.recipe.operations.isEmpty())
        assertTrue("back at the dock", view<View>(R.id.toolScroll).isShown)
        assertTrue(view<View>(R.id.studioSave).isShown)
        assertTrue("and Undo brings it back", model.uiState.value.canUndo)

        open(Tool.EFFECTS)
        view<View>(R.id.plus).performClick()
        settle()
        tapOnBar("Fertig")
        assertEquals(1, model.uiState.value.recipe.operations.size)
        assertTrue(view<View>(R.id.toolScroll).isShown)
    }

    @Test
    fun aPartIsChosenThenPlacedThenChanged() {
        launch()
        open(Tool.LOCAL)
        fun panel() = view<View>(R.id.controls).all().filter { it.isShown }
        val cards = panel().filterIsInstance<AreaCardView>().toList()
        assertEquals(listOf("Verlauf, z. B. Himmel", "Kreis, z. B. Gesicht", "Pinsel, selbst malen"), cards.map { it.contentDescription })
        assertFalse("nothing to change yet", view<View>(R.id.rulerRow).isShown)
        fun onBar(name: String) = toolBar().all().single { it.contentDescription == name }.isShown
        assertFalse("nothing to keep yet", onBar("Fertig"))
        assertTrue("the whole picture is in the menu", onBar("Weitere Bereichsoptionen"))
        cards[1].performClick()
        settle()
        assertTrue("first it is placed", panel().none { it is StudioOptionView })
        panel().filterIsInstance<TextView>().single { it.text.toString() == "Weiter" }.performClick()
        settle()
        assertTrue("then it is changed", panel().any { it is StudioOptionView && it.contentDescription == "Belichtung" })
        assertTrue(view<View>(R.id.rulerRow).isShown)
        assertTrue("one area needs no chips", panel().none { it.contentDescription?.startsWith("Bereich 1") == true })
        tapOnBar("Abbrechen")
        assertTrue(model.uiState.value.recipe.operations.isEmpty())
    }

    /** The menu worked on the part as it was when the bar was built: Invert took back the exposure set after that. */
    @Test
    fun theMenuOfAPartWorksOnWhatThePartIsNow() {
        launch()
        open(Tool.LOCAL)
        fun panel() = view<View>(R.id.controls).all().filter { it.isShown }
        fun part() = model.uiState.value.recipe.operations.single() as LocalAdjustmentOperation
        fun invert() {
            tapOnBar("Weitere Bereichsoptionen")
            val list = shadowOf(RuntimeEnvironment.getApplication()).latestPopupWindow.contentView.all()
                .filterIsInstance<ListView>().single()
            val row = (0 until list.adapter.count).single { (list.adapter.getItem(it) as MenuItem).title == "Umkehren" }
            list.performItemClick(list, row, list.adapter.getItemId(row))
            settle()
        }
        panel().filterIsInstance<AreaCardView>().first().performClick()
        settle()
        panel().filterIsInstance<TextView>().single { it.text.toString() == "Weiter" }.performClick()
        settle()
        repeat(3) { view<View>(R.id.plus).performClick() }
        settle()
        val changed = part().adjustments
        assertTrue(changed.isNotEmpty())
        invert()
        assertTrue((part().mask as LinearGradientMask).invert)
        assertEquals("the exposure stays", changed, part().adjustments)
        invert()
        assertFalse("and a second time turns it back", (part().mask as LinearGradientMask).invert)
        assertEquals(changed, part().adjustments)
    }

    private fun openStep(mode: AiMode): AiStepFlow {
        open(Tool.AI)
        // Restoring skips the automatic download request. Supply the mask locally below.
        if (mode == AiMode.SUBJECT) model.aiStepSession = AiStepSession(mode)
        val fragment = activity.supportFragmentManager.fragments.single()
        fragment.javaClass.getDeclaredMethod("openAiMode", AiMode::class.java)
            .apply { isAccessible = true }.invoke(fragment, mode)
        settle()
        return fragment.javaClass.getDeclaredField("aiStep").apply { isAccessible = true }.get(fragment) as AiStepFlow
    }

    private fun action(label: Int) = view<View>(R.id.studioRoot).all().filterIsInstance<TextView>().single {
        it.isShown && it.text.toString() == activity.getString(label)
    }

    // The full-screen container alone can stay put while its padding moves the photo and the touch targets.
    private fun stage(): Pair<Rect, RectF> {
        val preview = view<ImageView>(R.id.preview)
        val (x, y) = IntArray(2).also { preview.getLocationInWindow(it) }
        val room = Rect(x + preview.paddingLeft, y + preview.paddingTop,
            x + preview.width - preview.paddingRight, y + preview.height - preview.paddingBottom)
        val picture = RectF(0f, 0f, preview.drawable.intrinsicWidth.toFloat(), preview.drawable.intrinsicHeight.toFloat())
        preview.imageMatrix.mapRect(picture)
        picture.offset(room.left.toFloat(), room.top.toFloat())
        assertFalse(room.isEmpty || picture.isEmpty)
        return room to picture
    }

    private fun stroke() {
        val stage = view<ViewGroup>(R.id.previewContainer)
        val overlay = stage.children.filterIsInstance<LocalMaskOverlayView>().single()
        val bounds = overlay.imageBounds
        assertTrue(overlay.isShown && !bounds.isEmpty)
        val down = android.os.SystemClock.uptimeMillis()
        listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP).forEachIndexed { index, event ->
            val x = bounds.centerX() + (index - 1) * bounds.width() * .05f
            val touch = MotionEvent.obtain(down, down + index * 30L, event, x, bounds.centerY(), 0)
            stage.dispatchTouchEvent(touch)
            touch.recycle()
        }
        settle()
        assertTrue((overlay.mask as BrushMask).strokes.isNotEmpty())
    }

    private fun paintingKeepsStage(font: Float = 1f, panelBelow: Boolean = false) {
        launch(fontScale = font, panelBelow = panelBelow)
        openStep(AiMode.ERASE)
        val before = stage()
        val remove = action(R.string.image_editor_ai_erase_run)
        fun checkRemove(enabled: Boolean) {
            assertTrue(remove.isShown)
            assertEquals(enabled, remove.isEnabled)
            assertEquals(activity.getString(if (enabled) R.string.image_editor_selection_ready
                else R.string.image_editor_selection_empty), remove.stateDescription)
            assertEquals(before, stage())
        }
        checkRemove(false)
        stroke()
        checkRemove(true)
        stroke()
        assertEquals(2, model.eraseStrokes.strokes.size)
        checkRemove(true)
        action(R.string.image_editor_ai_clear).performClick()
        settle()
        assertTrue(model.eraseStrokes.strokes.isEmpty())
        checkRemove(false)

        mockkObject(ImageAi)
        try {
            every { ImageAi.autoMask(any(), any(), any()) } returns FloatArray(64 * 48) { 1f }
            for (mode in listOf(AiMode.TAP, AiMode.SUBJECT)) {
                val flow = openStep(mode)
                val empty = stage()
                if (mode == AiMode.TAP) assertFalse(action(R.string.image_editor_ai_save_cutout).isEnabled)
                flow.update(model.uiState.value.copy(aiBusy = true))
                settle()
                assertEquals("$mode finding", empty, stage())
                model.cutoutAuto(ImageAiModel.U2NETP)
                waitFor { model.hasCutout && !model.uiState.value.aiBusy }
                settle()
                assertTrue(action(R.string.image_editor_ai_save_cutout).isEnabled)
                assertEquals("$mode selected", empty, stage())
                action(R.string.image_editor_ai_clear).performClick()
                settle()
                assertFalse(model.hasCutout)
                assertEquals("$mode cleared", empty, stage())
            }
        } finally {
            unmockkObject(ImageAi)
        }

        for (tool in listOf(Tool.HEAL, Tool.LOCAL)) {
            open(tool)
            if (tool == Tool.LOCAL) {
                view<View>(R.id.controls).all().filterIsInstance<AreaCardView>().last().performClick()
                settle()
                assertTrue("adjustments before painting", view<View>(R.id.rulerRow).isShown)
                assertFalse("no extra step", view<View>(R.id.studioAction).isShown)
            }
            val panelHeight = view<View>(R.id.controls).height
            val blank = stage()
            stroke()
            assertEquals("$tool panel after painting", panelHeight, view<View>(R.id.controls).height)
            assertEquals("$tool painted", blank, stage())
            // These brushes use Undo to clear the last stroke.
            model.undo()
            settle()
            val overlay = view<ViewGroup>(R.id.previewContainer).children.filterIsInstance<LocalMaskOverlayView>().single()
            assertTrue((overlay.mask as BrushMask).strokes.isEmpty())
            assertEquals("$tool panel after undo", panelHeight, view<View>(R.id.controls).height)
            assertEquals("$tool cleared", blank, stage())
        }
    }

    // The full pass can finish before the test sees the quick one. Exercise both frames explicitly.
    @Test @Config(qualifiers = ZOOMED_PHONE)
    fun quickPreviewKeepsTheSameBoundsAsTheFullPass() {
        launch(fontScale = 1.5f)
        open(Tool.HEAL)
        val fragment = activity.supportFragmentManager.fragments.single()
        val show = fragment.javaClass.getDeclaredMethod("setPreviewBitmap", ImageEditorUiState::class.java)
            .apply { isAccessible = true }
        val state = model.uiState.value
        val full = requireNotNull(state.preview)
        val before = stage()
        val quick = Bitmap.createScaledBitmap(full, full.width / 3, full.height / 3, true)
        show.invoke(fragment, state.copy(preview = quick, fullPreviewSize = ImageSize(full.width, full.height)))
        assertEquals("quick", before, stage())
        // The decoded source and the rendered bitmap may carry different densities.
        val rendered = Bitmap.createBitmap(full.width, full.height, Bitmap.Config.ARGB_8888).apply {
            density = activity.resources.displayMetrics.densityDpi * 3 / 2
        }
        show.invoke(fragment, state.copy(preview = rendered))
        assertEquals("full", before, stage())
    }

    @Test @Config(qualifiers = "de-w360dp-h780dp-port-xxhdpi")
    fun aiToolsLeaveTheSameRoomForThePhoto() {
        launch()
        val stages = listOf(AiMode.TAP, AiMode.SUBJECT, AiMode.ERASE).map { mode ->
            openStep(mode)
            assertFalse(view<View>(R.id.rulerRow).isShown)
            stage()
        }
        assertEquals(stages.toString(), 1, stages.distinct().size)
    }

    @Test fun thePhotoStaysPutWhilePainting() = paintingKeepsStage()

    @Test @Config(qualifiers = ZOOMED_PHONE)
    fun paintingOnASmallPhone() = paintingKeepsStage(font = 1.5f)

    @Test @Config(qualifiers = "de-w891dp-h411dp-land-xxhdpi")
    fun paintingBesideThePanel() = paintingKeepsStage()

    @Test @Config(qualifiers = "de-w891dp-h411dp-land-xxhdpi")
    fun paintingAboveTheLandscapePanel() = paintingKeepsStage(panelBelow = true)

    @Test @Config(qualifiers = "de-w1280dp-h800dp-land-xhdpi")
    fun paintingOnATablet() = paintingKeepsStage(font = 1.3f)

    @Test
    fun removingAnObjectShowsOneStateAtATime() {
        launch()
        val step = openStep(AiMode.ERASE)
        fun words() = view<View>(R.id.studioRoot).all().filter { it.isShown }.filterIsInstance<TextView>().map { it.text.toString() }.toSet()
        val brush = activity.getString(R.string.image_editor_brush_size)
        assertFalse(view<View>(R.id.rulerRow).isShown)
        for (change in listOf(R.string.image_editor_decrease, R.string.image_editor_increase)) {
            assertTrue(view<View>(R.id.studioRoot).all().any { it.isShown && it.contentDescription == activity.getString(change, brush) })
        }
        assertTrue("paint first", "Male über das, was weg soll" in words())
        assertFalse("nothing to remove yet", action(R.string.image_editor_ai_erase_run).isEnabled)
        model.eraseStrokes = me.zhanghai.android.files.editor.image.BrushMask(listOf(
            me.zhanghai.android.files.editor.image.BrushStroke(listOf(me.zhanghai.android.files.editor.image.MaskPoint(.5f, .5f)), .1f, .5f)
        ))
        step.update(model.uiState.value)
        settle()
        assertTrue("then remove", "Entfernen" in words())
        assertTrue("Leeren" in words())
        step.update(model.uiState.value.copy(exportProgress = .4f, exportTitle = R.string.image_editor_ai_erasing))
        settle()
        assertFalse("working, there is only the way to stop", "Entfernen" in words())
        assertTrue("Abbrechen" in words())
    }

    @Test
    fun aCutoutSavesOnceWithoutAQuestionAndTheResultSurvivesRotation() {
        launch()
        openStep(AiMode.TAP)
        mockkObject(ImageAi)
        try {
            every { ImageAi.autoMask(any(), any(), any()) } returns FloatArray(64 * 48) { if (it % 64 < 32) 0f else 1f }
            model.cutoutAuto(ImageAiModel.U2NETP)
            waitFor { model.hasCutout }
            model.saveCutout()
            waitFor { model.uiState.value.hasAi && view<View>(R.id.studioSave).isShown }
            settle()
            assertTrue(view<View>(R.id.studioUndo).contentDescription.toString().contains("Hintergrund entfernt"))
            assertTrue(view<View>(R.id.studioCompare).isEnabled)
            val original = File(temp.root, "studio.png").readBytes()
            repeat(2) { view<View>(R.id.studioSave).performClick() }
            assertTrue(model.uiState.value.run { exportProgress != null || savedCopy })
            waitFor { model.uiState.value.savedCopy }
            controller!!.recreate()
            activity = controller!!.get()
            settle()
            val result = ShadowDialog.getLatestDialog() as AlertDialog
            assertEquals(activity.getString(R.string.share), result.getButton(AlertDialog.BUTTON_NEUTRAL).text)
            assertEquals(activity.getString(R.string.view), result.getButton(AlertDialog.BUTTON_POSITIVE).text)
            val file = model.uiState.value.exportedFile!!
            assertTrue(result.isShowing)
            checkEditorColours(result)
            assertEquals("Fertig", result.getButton(AlertDialog.BUTTON_NEGATIVE).text)
            assertEquals(file.name, result.findViewById<TextView>(R.id.savedName)!!.text)
            assertEquals(temp.root.name, result.findViewById<TextView>(R.id.savedPlace)!!.text)
            val words = result.window!!.decorView.all().filterIsInstance<TextView>().map { it.text.toString() }
            assertTrue("Als neues Bild gespeichert, dein Original bleibt." in words)
            assertFalse(words.any { file.path in it })
            waitFor { result.findViewById<ImageView>(R.id.savedThumbnail)!!.drawable != null }
            assertEquals(2, temp.root.list()!!.size)
            assertTrue(original.contentEquals(File(temp.root, "studio.png").readBytes()))
            result.getButton(AlertDialog.BUTTON_NEUTRAL).performClick()
            var chooser: Intent? = null
            waitFor { chooser = shadowOf(activity).nextStartedActivity; chooser != null }
            assertEquals(Intent.ACTION_CHOOSER, chooser!!.action)
            @Suppress("DEPRECATION")
            val send = chooser!!.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
            @Suppress("DEPRECATION")
            val stream = send.getParcelableExtra<android.net.Uri>(Intent.EXTRA_STREAM)!!
            assertTrue(stream.toString().contains(file.name))
            assertTrue(result.isShowing)
            result.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
            settle()
            assertEquals(file.path, shadowOf(activity).resultIntent!!.getStringExtra(ImageEditorActivity.SAVED_COPY))
        } finally {
            unmockkObject(ImageAi)
        }
    }

    private fun checkEditorColours(result: AlertDialog) {
        assertEquals(BAR, result.context.getColorByAttr(com.google.android.material.R.attr.colorSurface))
        assertEquals(STUDIO_ACCENT.light, result.context.getColorByAttr(androidx.appcompat.R.attr.colorPrimary))
    }

    @Test
    fun savedPicturesUseFolderTitlesAndDoneReturnsToTheList() {
        launch(design = "classic")
        fun place(folder: String) = savedPicturePlace(activity, File(folder, "objekt-bearbeitet.jpg"))
        assertEquals("Bilder › OrdoKiTest", place("/storage/emulated/0/Pictures/OrdoKiTest"))
        assertEquals("Bilder › Urlaub › Strand", place("/sdcard/Pictures/Urlaub/Strand"))
        assertEquals(activity.getString(R.string.home_storage_internal), place("/storage/emulated/0"))
        assertEquals(activity.getString(R.string.backup_target_sd), place("/storage/1234-ABCD"))
        val fragment = activity.supportFragmentManager.fragments.single()
        fragment.javaClass.getDeclaredMethod("showExported", File::class.java, Boolean::class.javaPrimitiveType)
            .apply { isAccessible = true }.invoke(fragment, File(temp.root, "studio.png"), true)
        val result = ShadowDialog.getLatestDialog() as AlertDialog
        checkEditorColours(result)
        result.getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
        settle()
        assertTrue(activity.isFinishing)
        val intent = shadowOf(activity).resultIntent!!
        assertTrue(intent.getBooleanExtra(ImageEditorActivity.RETURN_TO_LIST, false))
        assertFalse(intent.hasExtra(ImageEditorActivity.SAVED_COPY))
    }

    @Test
    fun rotatingAnEraseStepKeepsThePaintedMaskAndTheAction() {
        launch()
        open(Tool.AI)
        var fragment = activity.supportFragmentManager.fragments.single()
        fragment.javaClass.getDeclaredMethod("openAiMode", me.zhanghai.android.files.editor.image.AiMode::class.java)
            .apply { isAccessible = true }.invoke(fragment, me.zhanghai.android.files.editor.image.AiMode.ERASE)
        val mask = me.zhanghai.android.files.editor.image.BrushMask(listOf(
            me.zhanghai.android.files.editor.image.BrushStroke(
                listOf(me.zhanghai.android.files.editor.image.MaskPoint(.4f, .6f)), .1f, .5f)
        ))
        val overlayField = fragment.javaClass.getDeclaredField("localOverlay").apply { isAccessible = true }
        val overlay = overlayField.get(fragment) as me.zhanghai.android.files.editor.image.LocalMaskOverlayView
        overlay.onMaskChanged!!.invoke(mask, true)
        controller!!.recreate()
        activity = controller!!.get()
        settle()
        fragment = activity.supportFragmentManager.fragments.single()
        val restored = overlayField.get(fragment) as me.zhanghai.android.files.editor.image.LocalMaskOverlayView
        assertEquals(mask, model.eraseStrokes)
        assertEquals(mask, restored.mask)
        assertTrue(restored.isVisible)
        assertTrue(view<View>(R.id.studioRoot).all().filterIsInstance<TextView>().any {
            it.isShown && it.text.toString() == activity.getString(R.string.image_editor_ai_erase_run)
        })
        open(Tool.LIGHT)
        assertTrue(model.eraseStrokes.strokes.isEmpty())
    }

    @Test
    fun aTapOnCompareSplitsThePictureAndAnotherToolEndsIt() {
        launch()
        view<View>(R.id.plus).performClick()
        settle()
        val split = view<ViewGroup>(R.id.previewContainer).children.single { it is SplitCompareView }
        view<View>(R.id.studioCompare).performClick()
        settle()
        assertTrue(split.isShown)
        assertEquals("Original", view<View>(R.id.preview).contentDescription)
        view<View>(R.id.studioCompare).performClick()
        settle()
        assertFalse(split.isShown)
        assertEquals("Bearbeitet", view<View>(R.id.preview).contentDescription)
        view<View>(R.id.studioCompare).performClick()
        open(Tool.COLOR)
        assertFalse(split.isShown)
    }

    @Test
    fun thePhotoFillsTheScreenAndStaysFreeWhereItIsWorkedOn() {
        launch()
        val preview = view<android.widget.ImageView>(R.id.preview)
        assertEquals(activity.window.decorView.width, preview.width)
        assertEquals("light runs to the top edge", 0, preview.paddingTop)
        open(Tool.CROP)
        assertTrue("the crop frame stays below the buttons", preview.paddingTop >= view<View>(R.id.studioBar).height)
        val controls = view<View>(R.id.controls)
        assertTrue("and above the panel", preview.height - preview.paddingBottom <= controls.top + controls.paddingTop)
    }

    @Test
    fun theAiStudioOpensAStepOnThePictureAndBackClosesIt() {
        launch()
        open(Tool.AI)
        val page = view<ViewGroup>(R.id.studioContent).children.single { it is AiStudioPage }
        assertTrue(page.isShown)
        assertFalse(view<View>(R.id.controls).isShown)
        activity.onBackPressedDispatcher.onBackPressed()
        settle()
        assertFalse(page.isShown)
        assertTrue(view<ViewGroup>(R.id.toolRow).children.single { it.tag == Tool.LIGHT }.isSelected)

        open(Tool.AI)
        // "Auto" needs no model: it lands in the light panel with the values it set.
        page.all().filterIsInstance<AiCardView>().toList()[AiCard.AUTO.ordinal].performClick()
        settle()
        assertTrue(view<View>(R.id.controls).isShown)
        assertTrue(view<ViewGroup>(R.id.toolRow).children.single { it.tag == Tool.LIGHT }.isSelected)
    }

    @Test
    fun theChosenLookKeepsItsCardAndShowsItsStrength() {
        launch()
        open(Tool.LOOKS)
        assertEquals("all there at once", 9, view<View>(R.id.specialControl).all().filterIsInstance<LookCardView>().count())
        val first = view<View>(R.id.specialControl).all().filterIsInstance<LookCardView>().toList()
        waitFor { model.uiState.value.looks.let { looks -> looks.isNotEmpty() && looks.all { it.bitmap != null } } }
        settle()
        fun cards() = view<View>(R.id.specialControl).all().filterIsInstance<LookCardView>().toList()
        val before = cards()
        assertEquals("the pictures come into the tiles that are there", first, before)
        val warm = before.first { it.contentDescription == "Warm" }
        warm.performClick()
        settle()
        assertEquals("the cards are not built anew", before, cards())
        assertEquals(listOf<LookTile>(warm), cards().filter { it.lookSelected })
        assertTrue(view<View>(R.id.rulerRow).isShown)
        view<View>(R.id.minus).performClick()
        settle()
        assertEquals("99", view<TextView>(R.id.valueText).text.filter { it.isDigit() }.toString())
    }

    @Test
    fun rowsRestOnWholeItemsWithTheChosenOneInTheMiddle() {
        // A glide only moves on while frames are drawn, which a test does not do.
        Settings.MOTION.putValue("off")
        launch()
        val dock = view<StripScrollView>(R.id.toolScroll)
        for (tool in listOf(Tool.COLOR, Tool.AI)) {
            open(tool)
            val item = view<ViewGroup>(R.id.toolRow).children.single { it.tag == tool }
            val room = dock.width - dock.paddingLeft - dock.paddingRight
            assertEquals("$tool starts on an item's edge", 0, dock.scrollX % item.width)
            assertEquals("$tool is in the middle", room / 2f, item.left + item.width / 2f - dock.scrollX, item.width * .6f)
        }
        open(Tool.LIGHT)
        assertEquals("the first option is whole", 0, view<View>(R.id.choiceScroll).scrollX)
    }

    @Test
    fun aTapOnTheLargeValuePutsItBack() {
        launch()
        // Where no circle carries the value it stands on the ruler.
        open(Tool.CROP)
        val ruler = view<View>(R.id.ruler)
        repeat(3) { view<View>(R.id.plus).performClick() }
        settle()
        assertEquals("+0,3°", ruler.stateDescription)
        ruler.draw(android.graphics.Canvas(Bitmap.createBitmap(ruler.width, ruler.height, Bitmap.Config.ARGB_8888)))
        for (action in listOf(android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_UP)) {
            val event = android.view.MotionEvent.obtain(1000, 1010, action, ruler.width - 20f, 10f, 0)
            ruler.dispatchTouchEvent(event)
            event.recycle()
        }
        settle()
        assertEquals("0,0°", ruler.stateDescription)
    }

    @Test
    fun aSwipeAcrossTheRulerCoversAboutAThirdAndASlowOneSingleSteps() {
        launch()
        val ruler = view<me.zhanghai.android.files.editor.image.ValueRulerView>(R.id.ruler)
        fun drag(way: Float, millis: Long): Float {
            val moves = 40
            for (index in 0..moves + 1) {
                val action = when (index) { 0 -> 0; moves + 1 -> 1; else -> 2 } // down, up, move
                val share = minOf(index, moves) / moves.toFloat()
                // A finger that rests before it lifts, so nothing runs on.
                val time = 1000 + (millis * share).toLong() + if (index > moves) 500 else 0
                val event = android.view.MotionEvent.obtain(1000, time, action, ruler.width / 2f + way / 2 - way * share, 20f, 0)
                ruler.dispatchTouchEvent(event)
                event.recycle()
            }
            settle()
            return ruler.value
        }
        val swept = drag(ruler.width.toFloat(), 700)
        assertEquals("of a range of 4", 4 / 3f, swept, .45f)
        ruler.value = 0f
        val density = activity.resources.displayMetrics.density
        val slow = drag(60 * density, 3000)
        assertTrue("$slow", slow > 0f && slow < .12f)
    }

    @Test
    fun filterLightAndColourLeaveThePhotoWhereItIs() {
        launch()
        val places = listOf(Tool.LIGHT, Tool.LOOKS, Tool.COLOR, Tool.LIGHT).map {
            open(it)
            settle()
            view<View>(R.id.controls).height to view<View>(R.id.preview).paddingBottom
        }
        assertEquals("$places", 1, places.toSet().size)
    }

    @Test
    @Config(qualifiers = "de-w1280dp-h800dp-land-xhdpi")
    fun besideThePhotoTheRulerStandsUnderTheChosenAdjustment() {
        launch()
        val list = view<ViewGroup>(R.id.choiceRow)
        for (name in listOf("Belichtung", "Lichter")) {
            val option = list.children.single { it.contentDescription == name }
            option.performClick()
            settle()
            assertEquals(list.indexOfChild(option) + 1, list.indexOfChild(view(R.id.rulerRow)))
        }
        open(Tool.CROP)
        assertTrue(view<View>(R.id.rulerRow).isShown)
        assertEquals(view<View>(R.id.controls), view<View>(R.id.rulerRow).parent)
    }

    @Test
    fun aDownloadIsAskedForInTheStudioAndTheAnswerCounts() {
        launch()
        val fragment = activity.supportFragmentManager.fragments.single()
        val studio = fragment.javaClass.getDeclaredField("studio").apply { isAccessible = true }.get(fragment) as EditorStudio
        val answers = mutableListOf<Boolean>()
        fun words() = view<View>(R.id.studioFrame).all().filter { it.isShown }.filterIsInstance<TextView>()
        for (word in listOf("Herunterladen (14 MB)", "Über mobile Daten laden", "Abbrechen")) {
            studio.askToDownload(R.string.image_editor_ai_erase, "Das Modell", "14 MB") { answers += it }
            settle()
            words().single { it.text.toString() == word }.performClick()
            settle()
            assertTrue("the sheet is gone", words().none { it.text.toString() == word })
        }
        assertEquals(listOf(false, true), answers)
    }

    /** The owner saw the glow of a dial end in a square: whatever marks the chosen item must have faded out before its edge. */
    @Test
    fun nothingOfTheChosenItemReachesTheEdgeOfItsView() {
        launch()
        val accent = STUDIO_ACCENT
        val icon = androidx.appcompat.content.res.AppCompatResources.getDrawable(activity, R.drawable.palette_icon_white_24dp)!!
        val picture = Bitmap.createBitmap(40, 60, Bitmap.Config.ARGB_8888).apply { eraseColor(-1) }
        val ruler = me.zhanghai.android.files.editor.image.ValueRulerView(activity).also {
            it.accent = accent.light
            it.value = .4f
            it.contentDescription = "Belichtung"
        }
        val items = mapOf(
            "option" to StudioOptionView(activity, "Belichtung", icon, accent, ring = true).apply { show(.4f, "+40") },
            "option in the column" to
                StudioOptionView(activity, "Belichtung", icon, accent, ring = true, inList = true).apply { show(-.4f, "-40") },
            "tool" to StudioToolView(activity, "Licht", icon, accent),
            "tool in the rail" to StudioToolView(activity, "Licht", icon, accent, named = false),
            "look" to LookCardView(activity, wide = false).apply { bind("Warm", picture); lookSelected = true },
            "ruler" to ruler
        )
        for ((name, view) in items) {
            view.isSelected = true
            val width = if (name == "ruler" || "column" in name) 600 else 330
            view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                if (name == "ruler") View.MeasureSpec.makeMeasureSpec(240, View.MeasureSpec.EXACTLY) else 0)
            view.layout(0, 0, view.measuredWidth, view.measuredHeight)
            val drawn = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(android.graphics.Canvas(drawn))
            val edge = (0 until view.width).flatMap { listOf(it to 0, it to view.height - 1) } +
                (0 until view.height).flatMap { listOf(0 to it, view.width - 1 to it) }
            val left = edge.filter { (x, y) -> drawn.getPixel(x, y) ushr 24 != 0 }
            assertEquals("$name is drawn up to its edge at ${left.take(5)}", 0, left.size)
        }
    }

    @Test
    @Config(qualifiers = "de-w1280dp-h800dp-land-xhdpi")
    fun theColumnIsSlimAndEndsAboveTheNavigationBar() {
        launch()
        val bars = androidx.core.view.WindowInsetsCompat.Builder()
            .setInsets(androidx.core.view.WindowInsetsCompat.Type.navigationBars(), androidx.core.graphics.Insets.of(0, 0, 0, 96)).build()
        androidx.core.view.ViewCompat.dispatchApplyWindowInsets(view(R.id.studioFrame), bars)
        settle()
        val rail = view<ViewGroup>(R.id.toolRow).parent as View
        val density = activity.resources.displayMetrics.density
        assertTrue("${rail.width} + ${view<View>(R.id.controls).width}", (rail.width + view<View>(R.id.controls).width) / density <= 300)
        val place = IntArray(2).also(rail::getLocationInWindow)
        // The bar itself runs on to the edge of the screen, its tools do not.
        assertTrue("${place[1]} + ${rail.height} - ${rail.paddingBottom}", place[1] + rail.height - rail.paddingBottom <= activity.window.decorView.height - 96)
        // Whole tools only, at rest.
        val room = rail.height - rail.paddingTop - rail.paddingBottom
        val row = view<ViewGroup>(R.id.toolRow)
        assertTrue("${row.height} in $room", row.height <= room || room % row.getChildAt(0).height < row.childCount)
    }

    @Test
    fun theRingFillsFromTheMiddleOrFromEmpty() {
        assertEquals(.5f, dialShare(-2f, 2f, 0f, 1f), 1e-4f)
        assertEquals(-1f, dialShare(.5f, 1.5f, 1f, .5f), 1e-4f)
        assertEquals(.5f, dialShare(0f, 1f, .5f, .5f), 1e-4f)
        assertEquals("full opacity is a full ring", 1f, dialShare(0f, 1f, 1f, 1f), 1e-4f)
        assertEquals(1f, dialShare(1f, 4f, 1f, 4f), 1e-4f)
    }

    /** Pictures of the screens for the eye, only where ORDO_SHOTS names a folder that holds the photos. */
    @Test
    fun shots() {
        val folder = System.getenv("ORDO_SHOTS")?.let(::File) ?: return
        StudioShots(folder).run()
    }
}
