/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.RectF
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.graphics.Insets
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.children
import androidx.lifecycle.ViewModelProvider
import com.google.android.material.R as MaterialR
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.Chip
import java.io.File
import java.time.Duration
import java8.nio.file.Paths
import androidx.core.content.edit
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.defaultSharedPreferences
import me.zhanghai.android.files.editor.image.studio.AreaCardView
import me.zhanghai.android.files.editor.image.studio.HintPill
import me.zhanghai.android.files.editor.image.studio.LookCardView
import me.zhanghai.android.files.editor.image.studio.ToolBarView
import me.zhanghai.android.files.editor.image.studio.outline
import me.zhanghai.android.files.editor.image.studio.plainName
import me.zhanghai.android.files.editor.image.studio.sign
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.testing.layoutProblems
import me.zhanghai.android.files.testing.resetSnackbarManager
import me.zhanghai.android.files.testing.saveScreenshot
import me.zhanghai.android.files.testing.screenshotFolder
import me.zhanghai.android.files.testing.screenshotPhotos
import me.zhanghai.android.files.testing.settleLayout
import me.zhanghai.android.files.testing.useRobolectricApplication
import me.zhanghai.android.files.theme.night.NightModeHelper
import me.zhanghai.android.files.util.getColorByAttr
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
import org.robolectric.annotation.GraphicsMode

/** The tools beside the picture, on tablets and on a phone on its side, in both designs. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SidePanelTest {
    @get:Rule
    val temp = TemporaryFolder()

    private var controller: ActivityController<ImageEditorActivity>? = null
    private lateinit var activity: ImageEditorActivity
    private val model get() = ViewModelProvider(activity.supportFragmentManager.fragments.single())[ImageEditorViewModel::class.java]
    private val density get() = activity.resources.displayMetrics.density

    @After
    fun tearDown() {
        close()
        Settings.DESIGN.putValue("classic")
        // switchingPanelToTheBottomWhileSpotsAreOpenShowsThePanel leaves this set; later tests need the side panel.
        defaultSharedPreferences.edit { remove("image_editor_panel_bottom") }
    }

    private fun close() {
        controller?.pause()?.stop()?.destroy()
        controller = null
        resetSnackbarManager()
    }

    private fun launch(design: String, size: String, fontScale: Float = 1f, night: Boolean = true, language: String = "de") {
        close()
        val portrait = size == PHONE
        val orientation = if (portrait) "port" else "land"
        RuntimeEnvironment.setQualifiers("$language-$size-$orientation-${if (night) "night" else "notnight"}-hdpi")
        RuntimeEnvironment.setFontScale(fontScale)
        useRobolectricApplication()
        defaultSharedPreferences.edit { remove("image_editor_panel_bottom") }
        Settings.DESIGN.putValue(design)
        Settings.MOTION.putValue("off")
        NightModeHelper.initialize(RuntimeEnvironment.getApplication())
        val file = screenshotPhotos.firstOrNull()?.copyTo(File(temp.root, "photo.jpg"), true) ?: File(temp.root, "photo.png").apply {
            outputStream().use {
                Bitmap.createBitmap(if (portrait) 900 else 1600, if (portrait) 1200 else 900, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF6080A0.toInt()) }
                    .compress(Bitmap.CompressFormat.PNG, 100, it)
            }
        }
        val intent = ImageEditorActivity.createIntent(RuntimeEnvironment.getApplication(), Paths.get(file.path))
        activity = Robolectric.buildActivity(ImageEditorActivity::class.java, intent).also { controller = it }.setup().get()
        waitFor { model.uiState.value.preview != null }
        settle()
    }

    private fun waitFor(condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 30_000
        while (!condition()) {
            check(System.currentTimeMillis() < end) { "timed out" }
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
            Thread.sleep(5)
        }
    }

    private fun px(dp: Int) = (dp * density).toInt()

    /** Height of the navigation bar; 48 dp with three buttons. */
    private var navigation = BOTTOM

    /** The bars of the W90: status bar, gesture bar, and a cutout at the left edge. */
    private fun showBars() {
        if (activity.resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_PORTRAIT) {
            me.zhanghai.android.files.testing.showSystemBars(activity)
            return
        }
        val insets = WindowInsetsCompat.Builder()
            .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, px(TOP), 0, 0))
            .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, px(navigation)))
            .setInsets(WindowInsetsCompat.Type.displayCutout(), Insets.of(px(40), 0, 0, 0)).build()
        ViewCompat.dispatchApplyWindowInsets(view<View>(R.id.controls).rootView, insets)
    }

    private fun settle() = repeat(4) {
        showBars()
        settleLayout(activity)
    }

    private fun <T : View> view(id: Int): T = activity.findViewById(id)

    private fun open(tool: Tool) {
        view<ViewGroup>(R.id.toolRow).children.single { it.tag == tool }.performClick()
        settle()
    }

    private fun View.all(): Sequence<View> = sequenceOf(this) + ((this as? ViewGroup)?.children?.flatMap { it.all() } ?: emptySequence())

    private fun View.place() = Rect().also { rect ->
        val at = IntArray(2).also(::getLocationInWindow)
        rect.set(at[0], at[1], at[0] + width, at[1] + height)
    }

    /** The picture as it is drawn. */
    private fun picture(): RectF {
        val preview = view<ImageView>(R.id.preview)
        val bounds = RectF(0f, 0f, preview.drawable.intrinsicWidth.toFloat(), preview.drawable.intrinsicHeight.toFloat())
        preview.imageMatrix.mapRect(bounds)
        return bounds.apply { offset(preview.place().left + preview.paddingLeft.toFloat(), preview.place().top + preview.paddingTop.toFloat()) }
    }

    /** With the controls of the AI, which wait for a 64-bit device in the classic design. */
    private fun openAll(tool: Tool) {
        open(tool)
        if (tool != Tool.AI || Settings.isNewDesign) return
        val fragment = activity.supportFragmentManager.fragments.single()
        fragment.javaClass.getDeclaredMethod("buildAiControls", Boolean::class.java, Long::class.java, Long::class.java)
            .apply { isAccessible = true }.invoke(fragment, true, 8L shl 30, 0L)
        settle()
    }

    /** Same portrait photo and downloaded model in each mode, without loading the native inference runtime. */
    @Test
    fun aiToolsKeepThePortraitPhotoInPlace() {
        for (language in listOf("de", "en", "bn", "es", "fr", "hi", "in", "ja", "pt", "ru", "zh-rCN", "zh-rTW")) {
            launch("classic", PHONE, language = language)
            val ram = 3_700_000_000L
            shadowOf(activity.getSystemService(android.app.ActivityManager::class.java))
                .setMemoryInfo(android.app.ActivityManager.MemoryInfo().apply { totalMem = ram })
            open(Tool.AI)
            val panel = view<ViewGroup>(R.id.specialControl)
            waitFor { panel.childCount > 0 }
            val fragment = activity.supportFragmentManager.fragments.single()
            val photos = listOf(AiMode.TAP, AiMode.SUBJECT, AiMode.ERASE).map { mode ->
                fragment.javaClass.getDeclaredField("aiMode").apply { isAccessible = true }.set(fragment, mode)
                fragment.javaClass.getDeclaredMethod("buildAiControls", Boolean::class.java, Long::class.java, Long::class.java)
                    .apply { isAccessible = true }.invoke(fragment, true, ram, 14_134_376L)
                settle()
                if (language == "de") saveScreenshot(activity, "360-$mode")
                val info = view<View>(R.id.hintInfo)
                assertEquals(px(48), info.width)
                assertEquals(px(48), info.height)
                val hint = view<TextView>(R.id.subtitleText)
                assertTrue(hint.contentDescription.contains(activity.getString(mode.hint)))
                val status = view<TextView>(R.id.hintStatus)
                assertEquals(mode != AiMode.TAP, status.isShown)
                for (line in listOf(hint, status).filter { it.isShown }) {
                    assertEquals("$language $mode ${line.text}", 1, line.lineCount)
                    assertEquals(0, line.layout.getEllipsisCount(0))
                    assertEquals(line.text.length, line.layout.getLineEnd(0))
                }
                assertFalse(view<View>(R.id.rulerRow).isShown)
                if (mode == AiMode.ERASE) {
                    val clear = panel.all().filterIsInstance<TextView>().single { it.text == activity.getString(R.string.image_editor_ai_clear) }
                    val menu = view<androidx.appcompat.widget.Toolbar>(R.id.toolbar).menu
                    assertEquals(!clear.isShown, menu.findItem(R.id.action_clear_eraser)!!.isVisible)
                    for (button in panel.all().filterIsInstance<MaterialButton>().filter { it.isShown }) {
                        assertEquals("$language ${button.text}", button.place(), seen(button))
                    }
                }
                picture()
            }
            assertEquals("$language $photos", 1, photos.distinct().size)
            assertTrue("$language $photos", photos.first().width() > px(275))
            if (language == "de") checkBrushAndInfo(panel, photos.last())
        }
    }

    private fun checkBrushAndInfo(panel: ViewGroup, photo: RectF) {
        val label = activity.getString(R.string.image_editor_brush_size)
        val plus = panel.all().single { it.contentDescription == activity.getString(R.string.image_editor_increase, label) }
        assertEquals(px(48), plus.width)
        assertEquals(px(48), plus.height)
        val overlay = view<ViewGroup>(R.id.previewContainer).children.filterIsInstance<LocalMaskOverlayView>().single()
        val size = overlay.brushSize
        plus.performClick()
        assertEquals(size + .01f, overlay.brushSize, .0001f)
        plus.performLongClick()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(240))
        assertTrue(overlay.brushSize > size + .03f)
        MotionEvent.obtain(0, 0, MotionEvent.ACTION_CANCEL, 0f, 0f, 0).also {
            plus.dispatchTouchEvent(it)
            it.recycle()
        }
        val end = overlay.brushSize
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(150))
        assertEquals(end, overlay.brushSize, .0001f)
        val bounds = overlay.place()
        fun paint(action: Int, x: Float, y: Float) {
            val event = MotionEvent.obtain(0, 0, action,
                photo.left + x * photo.width() - bounds.left, photo.top + y * photo.height() - bounds.top, 0)
            assertTrue(overlay.dispatchTouchEvent(event))
            event.recycle()
        }
        paint(MotionEvent.ACTION_DOWN, .85f, .82f)
        paint(MotionEvent.ACTION_MOVE, .76f, .92f)
        paint(MotionEvent.ACTION_UP, .76f, .92f)
        assertEquals(1, model.eraseStrokes.strokes.size)
        settle()
        assertFalse(view<View>(R.id.subtitleText).isShown)
        assertTrue(view<View>(R.id.hintStatus).isShown)
        assertEquals(photo, picture())
        saveScreenshot(activity, "360-Strich")
        view<View>(R.id.hintInfo).performClick()
        settle()
        val sheet = org.robolectric.shadows.ShadowDialog.getLatestDialog()
        val details = sheet.findViewById<TextView>(android.R.id.message)!!.text.toString()
        assertTrue(details, details.contains(activity.getString(R.string.image_editor_ai_quick_instead)))
        assertTrue(details, details.contains("8"))
        val remove = sheet.window!!.decorView.all().filterIsInstance<MaterialButton>().single()
        assertTrue(remove.text.toString().startsWith("KI-Modelle entfernen"))
        saveScreenshot(activity, "360-Info", sheet.window)
        remove.performClick()
        settle()
        val confirm = org.robolectric.shadows.ShadowDialog.getLatestDialog()
        assertTrue(confirm !== sheet && confirm.isShowing)
        confirm.dismiss()
        val clear = panel.all().filterIsInstance<TextView>().single { it.text == activity.getString(R.string.image_editor_ai_clear) }
        if (clear.isShown) clear.performClick() else {
            view<androidx.appcompat.widget.Toolbar>(R.id.toolbar).menu.performIdentifierAction(R.id.action_clear_eraser, 0)
        }
        assertTrue(model.eraseStrokes.strokes.isEmpty())
    }

    private fun rail() = view<ViewGroup>(R.id.toolRow).parent as ScrollView

    /** What of [view] can be seen: scrolled out of a list it is not, and a list ends at its padding. */
    private fun seen(view: View): Rect {
        val seen = view.place()
        var parent = view.parent
        while (parent is ViewGroup) {
            val place = parent.place()
            if (parent.clipToPadding && parent is ScrollView) {
                place.top += parent.paddingTop
                place.bottom -= parent.paddingBottom
            }
            if (!seen.intersect(place)) return Rect()
            parent = parent.parent
        }
        return seen
    }

    /** What is wrong with the panel and the rail of [tool], in words. */
    private fun problems(tool: Tool): List<String> {
        val window = activity.window.decorView
        val clear = Rect(px(40), px(TOP), window.width, window.height - px(BOTTOM))
        val controls = view<ViewGroup>(R.id.controls)
        val panel = if (controls.isShown) controls else window as ViewGroup
        val problems = layoutProblems(controls).filterNot { "valueText" in it && Settings.isNewDesign }.toMutableList()
        val shown = (panel.all() + rail().all()).filter { it.isShown && it.width > 0 }.toList()
        for (view in shown.filter { it !is ToolBarView && it.isClickable || it is TextView && it.text.isNotEmpty() && it.alpha > 0f }) {
            val name = (view as? TextView)?.text?.toString()?.ifEmpty { null } ?: view.contentDescription ?: view.javaClass.simpleName
            val seen = seen(view)
            if (!seen.isEmpty && !clear.contains(seen)) problems += "$name is under a system bar: $seen"
            if (view.isClickable && (view.width < px(48) - 1 || view.height < px(48) - 1)) problems += "$name is too small: ${view.width} x ${view.height}"
            if (view is Chip) {
                val width = view.width
                view.measure(0, 0)
                if (view.measuredWidth > width) problems += "$name is cut: $width of ${view.measuredWidth}"
                if (!Settings.isNewDesign && view.chipIcon == null) problems += "$name has no sign"
            }
        }
        settle()
        val chosen = view<ViewGroup>(R.id.toolRow).children.single { it.tag == tool }
        if (seen(chosen) != chosen.place()) problems += "the chosen tool is cut: ${seen(chosen)} of ${chosen.place()}"
        // The ruler needs no scrolling to be reached.
        val ruler = view<View>(R.id.rulerRow)
        if (ruler.isShown && seen(ruler) != ruler.place()) problems += "the ruler is cut: ${seen(ruler)} of ${ruler.place()}"
        return problems.distinct().map { "$tool: $it" }
    }

    private fun assertWhole(design: String, languages: List<String> = listOf("de")) {
        val problems = mutableListOf<String>()
        for (language in languages) for (size in SIZES) for (scale in SCALES) {
            launch(design, size, scale, language = language)
            for (tool in Tool.entries) {
                openAll(tool)
                problems += problems(tool).map { "$language $size $scale $it" }
            }
        }
        assertEquals("", problems.joinToString("\n"))
    }

    @Test
    fun nothingIsCutBesideThePictureInTheClassicDesign() = assertWhole("classic")

    @Test
    fun nothingIsCutBesideThePictureInTheNewDesign() = assertWhole("golden")

    @Test
    fun theClassicPanelIsSlim() {
        launch("classic", W90)
        val panel = view<View>(R.id.controls)
        assertEquals(232f, panel.width / density, 1f)
        assertEquals(72f, rail().width / density, 1f)
        assertEquals("the photo", 777f, picture().width() / density, 2f)
        // A larger font gets a wider column, but only up to a third more: the picture stays the largest thing.
        launch("classic", W90, 2f)
        assertEquals(1.3f * 232, view<View>(R.id.controls).width / density, 1f)
        assertTrue("${rail().width / density}", rail().width / density <= 1.3f * 72 + 1)
    }

    /** The upright ruler took 48 + 8 + 88 + 8 + 48 dp of height at least, and the width of the panel. */
    @Test
    fun theClassicRulerLiesDownUnderItsName() {
        launch("classic", W90)
        val minus = view<View>(R.id.minus).place()
        val ruler = view<View>(R.id.ruler).place()
        val plus = view<View>(R.id.plus).place()
        assertTrue("$minus $ruler $plus", minus.right <= ruler.left && ruler.right <= plus.left)
        assertEquals(minus.centerY().toFloat(), ruler.centerY().toFloat(), 2f)
        assertTrue(ruler.width() > ruler.height())
        assertTrue(view<View>(R.id.valueText).place().bottom <= ruler.top)
    }

    /** Right to left the rail stands at the left edge, where this cutout is. */
    @Test
    fun besideThePictureTheRailKeepsClearOfItsOwnEdge() {
        for (design in listOf("classic", "golden")) {
            launch(design, W90, language = "ar")
            val tool = view<ViewGroup>(R.id.toolRow).getChildAt(0).place()
            assertTrue("$design $tool", tool.left >= px(40) && tool.width() >= px(48))
        }
    }

    /** "Spots" has only a brush size: the photo gets the place of the panel, and nothing lies on it but the hint and "Before". */
    @Test
    fun forSpotsThePhotoTakesThePlaceOfThePanel() {
        for (size in SIZES) for (scale in SCALES) {
            launch("golden", size, scale)
            // Where the photo is worked on with the panel beside it. "Done", which this step has not, is higher in a large font.
            open(Tool.LOCAL)
            val before = picture()
            open(Tool.HEAL)
            val photo = picture()
            assertTrue("$size $scale $before $photo", photo.height() >= before.height() * (if (scale > 1f) .95f else 1f))
            assertFalse(view<View>(R.id.controls).isShown)
            val ruler = view<ValueRulerView>(R.id.ruler)
            assertTrue("it says what it sets", ruler.isShown && ruler.titled && ruler.contentDescription == "Pinselgröße")
            val low = size == SIZES[0]
            val card = (view<View>(R.id.rulerRow).parent as View).place()
            if (low) {
                // Undo/Redo and the brush card stand beside the photo, not on a strip that shrinks it.
                assertTrue("$size $scale $card on $photo", card.right <= photo.left + px(8) || card.bottom <= photo.top + px(if (scale > 1f) 48 else 16))
            } else {
                assertTrue("$size $scale $card on $photo", card.bottom <= photo.top + 1)
            }
            val undo = view<View>(R.id.studioHistory).place()
            assertFalse("$size $scale", Rect.intersects(undo, card))
            view<View>(R.id.plus).performClick()
            assertEquals("9 %", ruler.stateDescription.toString().replace('\u202F', ' '))
            open(Tool.COLOR)
            assertTrue(view<View>(R.id.controls).isShown && view<View>(R.id.rulerRow).isShown)
        }
        launch("golden", W90)
        open(Tool.HEAL)
        assertTrue("${picture().width() / density}", picture().width() / density > 900)
        // From the page of the AI it is the same tool.
        open(Tool.AI)
        open(Tool.HEAL)
        assertFalse(view<View>(R.id.controls).isShown)
    }

    /** Stage height the photo may use (padding box), not the drawn rect — crop insets by its handles. */
    private fun stageRoom(): Int {
        val preview = view<ImageView>(R.id.preview)
        return preview.height - preview.paddingTop - preview.paddingBottom
    }

    /** On a low window a 16:9 photo in "Remove spots" is at least 420 dp wide; the photo has everything above the bar of these tools. */
    @Test
    fun onALowWindowThePhotoKeepsItsHeightInSpotsCropAndPart() {
        launch("golden", SIZES[0])
        open(Tool.HEAL)
        val spots = picture()
        assertTrue("spots ${spots.width() / density}", spots.width() / density >= 420f)
        // 360 dp less the 70 dp of the bar with Cancel and Done.
        for (tool in listOf(Tool.HEAL, Tool.CROP, Tool.LOCAL)) {
            open(tool)
            assertTrue("$tool ${stageRoom() / density}", stageRoom() / density >= 285f)
        }
    }

    /** The W90 with three buttons (28.12.2026): "Before" lay on Back and Home, and the photo ran on under them. */
    @Test
    fun photoAndBeforeStayAboveTheThreeButtons() {
        navigation = 48
        for (size in SIZES) {
            launch("golden", size)
            for (tool in listOf(Tool.LIGHT, Tool.COLOR, Tool.LOOKS)) {
                open(tool)
                val bar = activity.window.decorView.height - px(48)
                assertTrue("$size $tool photo ${picture()}", picture().bottom + view<View>(R.id.previewContainer).place().top <= bar + 1)
                val before = view<View>(R.id.studioCompare)
                val top = IntArray(2).also(before::getLocationInWindow)[1]
                assertTrue("$size $tool before $top", top + before.height <= bar)
            }
        }
    }

    /** Curve channels stay inside the panel on a low window; a drag on the plot does not have to scroll to find them. */
    @Test
    fun onALowWindowCurveChannelsStayInThePanel() {
        launch("golden", SIZES[0])
        open(Tool.CURVES)
        val panel = view<View>(R.id.controls).place()
        val names = listOf("Alle", "Rot", "Grün", "Blau")
        for (name in names) {
            val chip = view<View>(R.id.controls).all().filterIsInstance<Chip>().single { it.isShown && it.text.toString() == name }
            val seen = seen(chip)
            assertTrue("$name $seen of ${chip.place()} in $panel", seen == chip.place() && panel.contains(seen))
        }
    }

    /** Looks: exactly two whole rows (four tiles) on a low window; no half tile — the fading edge hints at more. */
    @Test
    fun onALowWindowFourLooksAreInSight() {
        launch("golden", SIZES[0])
        open(Tool.LOOKS)
        val cards = view<View>(R.id.specialControl).all().filterIsInstance<LookCardView>().filter { it.isShown }.toList()
        val fully = cards.count { seen(it).height() >= it.height - px(4) }
        val peeked = cards.count { val s = seen(it); s.height() in px(4) until it.height - px(4) }
        assertTrue("fully $fully peeked $peeked of ${cards.size}", fully >= 4)
        assertTrue("no half tile: $peeked", peeked == 0)
        val scroll = view<View>(R.id.looksScroll)
        assertTrue("fading edge hints more", scroll is ScrollView && (scroll as ScrollView).isVerticalFadingEdgeEnabled)
    }

    /** HSL: all eight colour dots are visible in two rows of four on a low window. */
    @Test
    fun onALowWindowAllEightColourDotsAreVisible() {
        launch("golden", SIZES[0])
        open(Tool.HSL)
        val swatches = view<View>(R.id.specialControl).all()
            .filter { it.contentDescription?.contains("°") == true && it.isShown }.toList()
        assertEquals(8, swatches.size)
        for (swatch in swatches) {
            val seen = seen(swatch)
            assertTrue("$seen of ${swatch.place()}", seen.width() >= swatch.width - px(4) && seen.height() >= swatch.height - px(4))
            assertTrue("${swatch.width} x ${swatch.height}", swatch.width >= px(48) - 1 && swatch.height >= px(48) - 1)
        }
    }

    /** Tone bands stay on one line at font scale 1.0 and 1.3 on a low window. */
    @Test
    fun onALowWindowToneBandsStayOnOneLine() {
        for (scale in listOf(1f, 1.3f)) {
            launch("golden", SIZES[0], scale)
            open(Tool.GRADING)
            val chips = view<View>(R.id.specialControl).all().filterIsInstance<Chip>().filter { it.isShown }.toList()
            assertEquals("$scale", 3, chips.size)
            val tops = chips.map { it.place().top }.toSet()
            assertEquals("one line at $scale: ${chips.map { it.place() }}", 1, tops.size)
        }
    }

    /** Switching "panel at the bottom" while Remove spots is open must bring the brush card home and show the panel. */
    @Test
    fun switchingPanelToTheBottomWhileSpotsAreOpenShowsThePanel() {
        launch("golden", W90)
        open(Tool.HEAL)
        assertFalse(view<View>(R.id.controls).isShown)
        val menu = view<androidx.appcompat.widget.Toolbar>(R.id.toolbar).menu
        val item = menu.findItem(R.id.action_panel_bottom)
        assertTrue(item.isVisible)
        item.isChecked = false
        menu.performIdentifierAction(R.id.action_panel_bottom, 0)
        settle()
        assertTrue("panel shown", view<View>(R.id.controls).isShown)
        assertTrue("ruler in the panel", view<View>(R.id.rulerRow).isShown)
        assertTrue(view<View>(R.id.rulerRow).parent === view<View>(R.id.controls) ||
            (view<View>(R.id.rulerRow).parent as View).parent === view<View>(R.id.controls))
    }

    @Test
    fun theHintStandsUnderThePhotoWhereThereIsRoom() {
        launch("golden", W90)
        open(Tool.CURVES)
        val words = activity.getString(R.string.image_editor_hint_curves)
        assertTrue(view<View>(R.id.controls).all().any { it is TextView && it.isShown && it.text.toString() == words })
        open(Tool.LOCAL)
        view<View>(R.id.controls).all().first { it is AreaCardView }.performClick()
        settle()
        val hint = view<ViewGroup>(R.id.previewContainer).children.single { it is HintPill }
        assertTrue(hint.isShown)
        assertTrue("${hint.y} ${picture()}", hint.place().height() > 0 && hint.y + view<View>(R.id.previewContainer).place().top >= picture().bottom)
    }

    @Test
    fun theNewDesignSaysWhichToolIsOpen() {
        for (size in SIZES) {
            launch("golden", size)
            for (tool in Tool.entries) {
                open(tool)
                val name = activity.getString(if (tool == Tool.AI) R.string.image_editor_ai_studio else tool.plainName)
                assertTrue("$size $tool", activity.window.decorView.all().any { it is TextView && it.isShown && it.text.toString() == name })
            }
        }
    }

    @Test
    fun atRestWholeLooksAreInSight() {
        for (size in SIZES) {
            launch("golden", size)
            open(Tool.LOOKS)
            for (card in view<View>(R.id.specialControl).all().filterIsInstance<LookCardView>()) {
                val seen = seen(card)
                assertTrue("$size ${card.contentDescription} $seen of ${card.place()}", seen.isEmpty || seen.height() < px(4) || seen.height() >= card.height - px(4))
            }
        }
    }

    @Test
    fun whatRestsInTheNewDesignCanStillBeRead() {
        launch("golden", W90)
        val compare = view<TextView>(R.id.studioCompare)
        assertFalse(compare.isEnabled)
        assertTrue(contrast(compare.currentTextColor, ColorUtils.compositeColors(0xE61A1B1E.toInt(), 0xFFFFFFFF.toInt())) >= 4.5)
        open(Tool.LOOKS)
        val save = view<View>(R.id.specialControl).all().filterIsInstance<LookCardView>().single { it.contentDescription == "Look speichern" }
        assertFalse(save.isEnabled)
        val name = save.all().filterIsInstance<TextView>().single()
        assertTrue(contrast(ColorUtils.setAlphaComponent(name.currentTextColor, (save.alpha * 255).toInt()), 0xFF1A1B1E.toInt()) >= 4.5)
    }

    @Test
    fun theFourTonesHaveSignsOneCanTellApart() {
        launch("golden", W90)
        val signs = listOf(Adjustment.HIGHLIGHTS, Adjustment.SHADOWS, Adjustment.WHITES, Adjustment.BLACKS).map { tone ->
            val bitmap = Bitmap.createBitmap(48, 48, Bitmap.Config.ARGB_8888)
            activity.sign(tone.outline).apply { setBounds(0, 0, 48, 48) }.draw(Canvas(bitmap))
            tone to BooleanArray(48 * 48) { bitmap.getPixel(it % 48, it / 48) ushr 24 > 127 }
        }
        for ((index, one) in signs.withIndex()) for (other in signs.drop(index + 1)) {
            val either = one.second.indices.count { one.second[it] || other.second[it] }
            val both = one.second.indices.count { one.second[it] && other.second[it] }
            assertTrue("${one.first} and ${other.first}: ${both * 100 / either} %", both < .6f * either)
        }
    }

    private fun contrast(front: Int, ground: Int) = ColorUtils.calculateContrast(ColorUtils.compositeColors(front, ground), ground)

    @Test
    fun wordsAndSignsOfTheClassicPanelStandOut() {
        val weak = mutableListOf<String>()
        for (night in listOf(true, false)) {
            launch("classic", W90, night = night)
            val surface = activity.getColorByAttr(MaterialR.attr.colorSurface)
            for (tool in Tool.entries) {
                openAll(tool)
                for (chip in view<View>(R.id.controls).all().filterIsInstance<Chip>().filter { it.isShown }) {
                    val fill = chip.chipBackgroundColor!!.getColorForState(chip.drawableState, 0)
                    val ground = ColorUtils.compositeColors(fill, surface)
                    if (contrast(chip.currentTextColor, ground) < 4.5) weak += "$night $tool ${chip.text}"
                    val tint = chip.chipIconTint ?: continue
                    if (contrast(tint.getColorForState(chip.drawableState, 0), ground) < 3) weak += "$night $tool the sign of ${chip.text}"
                }
                for (text in (rail().all() + view<View>(R.id.valueText) + view<View>(R.id.controls).all().filter { it is LookTileView }.flatMap { it.all() })
                    .filterIsInstance<TextView>().filter { it.isShown && it.text.isNotEmpty() }) {
                    val alpha = generateSequence(text as View) { it.parent as? View }.fold(1f) { all, view -> all * view.alpha }
                    if (alpha == .38f && text.id == R.id.valueText) continue
                    val colour = ColorUtils.setAlphaComponent(text.currentTextColor, (alpha * 255).toInt())
                    val ground = if (!text.isSelected || text !is MaterialButton) surface
                        else ColorUtils.compositeColors(text.backgroundTintList!!.getColorForState(text.drawableState, 0), surface)
                    if (contrast(colour, ground) < 4.5) weak += "$night $tool ${text.text}"
                }
            }
        }
        assertEquals("", weak.distinct().joinToString("\n"))
    }

    /** Pictures for the eye and the widths of the photo; "only.txt" in the folder names what is wanted. */
    @Test
    fun shots() {
        val folder = screenshotFolder ?: return
        val only = File(folder, "only.txt").takeIf { it.exists() }?.readText()?.trim()?.toRegex() ?: Regex(".*")
        for (design in listOf("classic", "new")) for (size in SIZES) for (night in listOf(true, false)) for (scale in SCALES) {
            // The new design is dark with any system.
            if (design == "new" && !night) continue
            val name = "$design-${size.substring(1).substringBefore("dp")}-${if (night) "dark" else "light"}-${(scale * 100).toInt()}"
            if (!only.matches(name)) continue
            launch(if (design == "new") "golden" else design, size, scale, night)
            for (tool in Tool.entries) {
                openAll(tool)
                if (tool == Tool.LOOKS) runCatching { waitFor { model.uiState.value.looks.let { looks -> looks.isNotEmpty() && looks.all { it.bitmap != null } } } }
                settle()
                File(folder, "widths.txt").appendText("$name $tool ${(picture().width() / density).toInt()}\n")
                saveScreenshot(activity, "$name-${"%02d".format(tool.ordinal)}")
            }
        }
    }

    private companion object {
        const val PHONE = "w360dp-h780dp"
        const val TOP = 24
        const val BOTTOM = 16
        const val W90 = "w1097dp-h686dp"
        val SIZES = listOf("w780dp-h360dp", "w840dp-h600dp", W90, "w1440dp-h900dp")
        val SCALES = listOf(1f, 1.3f, 2f)
    }
}
