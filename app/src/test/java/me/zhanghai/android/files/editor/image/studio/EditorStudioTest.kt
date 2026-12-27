/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image.studio

import android.content.res.Configuration
import android.graphics.Bitmap
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.TextView
import androidx.core.view.children
import androidx.lifecycle.ViewModelProvider
import java.io.File
import java.time.Duration
import java8.nio.file.Paths
import me.zhanghai.android.files.R
import me.zhanghai.android.files.editor.image.ExposureOperation
import me.zhanghai.android.files.editor.image.ImageEditorActivity
import me.zhanghai.android.files.editor.image.ImageEditorViewModel
import me.zhanghai.android.files.editor.image.LookTile
import me.zhanghai.android.files.editor.image.Tool
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.testing.ZOOMED_PHONE
import me.zhanghai.android.files.testing.layoutProblems
import me.zhanghai.android.files.testing.resetSnackbarManager
import me.zhanghai.android.files.testing.settleLayout
import me.zhanghai.android.files.testing.useRobolectricApplication
import me.zhanghai.android.files.theme.night.NightModeHelper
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
        resetSnackbarManager()
    }

    private fun launch(design: String = "golden", fontScale: Float = 1f) {
        RuntimeEnvironment.setFontScale(fontScale)
        useRobolectricApplication()
        resetSnackbarManager()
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
            Thread.sleep(5)
        }
    }

    private fun settle() = repeat(6) { settleLayout(activity) }

    private fun <T : View> view(id: Int): T = activity.findViewById(id)

    private fun open(tool: Tool) {
        view<ViewGroup>(R.id.toolRow).children.single { it.tag == tool }.performClick()
        settle()
    }

    private fun View.all(): Sequence<View> = sequenceOf(this) + ((this as? ViewGroup)?.children?.flatMap { it.all() } ?: emptySequence())

    private fun problems(): String {
        val problems = mutableListOf<String>()
        problems += layoutProblems(view(R.id.studioBar)).map { "bar: $it" }
        for (tool in STUDIO_TOOLS) {
            open(tool)
            val root = if (tool == Tool.AI) view<FrameLayout>(R.id.studioContent) else view<ViewGroup>(R.id.controls)
            // The value text is there for screen readers only and drawn in no colour.
            problems += layoutProblems(root).filterNot { "valueText" in it }.map { "$tool: $it" }
            problems += layoutProblems(view(R.id.studioTools)).map { "$tool buttons: $it" }
            // A name on two lines beside names on one: the row must be high enough for it.
            root.all().filterIsInstance<StudioDialView>().forEach { dial ->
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
        assertNull(view<ViewGroup>(R.id.controls).all().firstOrNull { it is StudioDialView || it is LookCardView })
        assertNull((view<View>(R.id.ruler) as me.zhanghai.android.files.editor.image.ValueRulerView).tone)
    }

    @Test
    fun aDialShowsItsValueAndADoubleTapPutsItBack() {
        launch()
        val dials = view<ViewGroup>(R.id.choiceRow).children.toList()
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
        waitFor { model.uiState.value.looks.let { looks -> looks.isNotEmpty() && looks.all { it.bitmap != null } } }
        settle()
        fun cards() = view<View>(R.id.specialControl).all().filterIsInstance<LookCardView>().toList()
        val before = cards()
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
        for (tool in listOf(Tool.LOOKS, Tool.CROP, Tool.HSL)) {
            open(tool)
            val item = view<ViewGroup>(R.id.toolRow).children.single { it.tag == tool }
            val room = dock.width - dock.paddingLeft - dock.paddingRight
            assertEquals("$tool starts on an item's edge", 0, dock.scrollX % item.width)
            assertEquals("$tool is in the middle", room / 2f, item.left + item.width / 2f - dock.scrollX, item.width * .6f)
        }
        open(Tool.LIGHT)
        assertEquals("the first dial is whole", 0, view<View>(R.id.choiceScroll).scrollX)
    }

    @Test
    fun aTapOnTheLargeValuePutsItBack() {
        launch()
        val ruler = view<View>(R.id.ruler)
        repeat(3) { view<View>(R.id.plus).performClick() }
        settle()
        assertEquals("+0,03", ruler.stateDescription)
        ruler.draw(android.graphics.Canvas(Bitmap.createBitmap(ruler.width, ruler.height, Bitmap.Config.ARGB_8888)))
        for (action in listOf(android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_UP)) {
            val event = android.view.MotionEvent.obtain(1000, 1010, action, ruler.width / 2f, 10f, 0)
            ruler.dispatchTouchEvent(event)
            event.recycle()
        }
        settle()
        assertEquals("0,00", ruler.stateDescription)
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
