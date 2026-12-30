/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.pdf

import android.app.Application
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.EditText
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import java.time.Duration
import me.zhanghai.android.files.R
import me.zhanghai.android.files.filelist.FileListOrigin
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.testing.busyWorkers
import me.zhanghai.android.files.testing.layoutProblems
import me.zhanghai.android.files.testing.saveScreenshot
import me.zhanghai.android.files.testing.settleLayout
import me.zhanghai.android.files.testing.useRobolectricApplication
import me.zhanghai.android.files.theme.night.NightModeHelper
import me.zhanghai.android.files.util.valueCompat
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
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
import org.robolectric.shadows.ShadowToast

/** The page alone on the screen, selecting and copying its text, and searching the document (#618). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
open class PdfReadingTest {
    @get:Rule val temp = TemporaryFolder()
    private val controllers = mutableListOf<ActivityController<PdfViewerActivity>>()
    private val application: Application get() = RuntimeEnvironment.getApplication()
    /** By page; null is one that cannot be read. */
    private var texts: (Int) -> String? = { "Seite ${it + 1}\nEin Haus am See\nund noch ein Haus" }

    @Before fun setUp() {
        useFakePdfService(text = { texts(it) }, picture = ::picture) { 5 }
        useRobolectricApplication()
        NightModeHelper.initialize(application)
        for (authority in listOf(AUTHORITY, application.packageName + ".vault")) {
            Robolectric.setupContentProvider(PdfViewerScreenTest.DocumentProvider::class.java, authority)
        }
        PdfViewerScreenTest.document = temp.newFile("Haus.pdf")
        Settings.PDF_DARK_PAGES.putValue(false)
    }

    @After fun tearDown() {
        resetFakePdfService()
        controllers.forEach { runCatching { it.pause().stop().destroy() } }
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))

    private fun waitFor(what: String, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 20_000
        while (!condition()) {
            check(System.currentTimeMillis() < end) { "timed out: $what\n${busyWorkers()}" }
            idle()
            Thread.sleep(2)
        }
    }

    private fun open(vault: Boolean = false): PdfViewerActivity {
        val authority = if (vault) application.packageName + ".vault" else AUTHORITY
        val intent = Intent(application, PdfViewerActivity::class.java).setData(Uri.parse("content://$authority/Haus.pdf"))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        if (vault) {
            intent.putExtra("${application.packageName}.extra.PATH_URI", "content://$authority/Haus.pdf")
            FileListOrigin.stamp(intent)
        }
        controllers += Robolectric.buildActivity(PdfViewerActivity::class.java, intent).setup()
        return shown()
    }

    private fun shown() = controllers.last().get().also { activity ->
        waitFor("the pages") { activity.findViewById<View>(R.id.darkButton).visibility == View.VISIBLE }
        settleLayout(activity)
    }

    private fun recreate() = controllers.last().recreate().let { shown() }

    private val PdfViewerActivity.pager: ViewPager2 get() = findViewById(R.id.viewPager)
    private val PdfViewerActivity.bars: View get() = findViewById(R.id.bars)
    private val PdfViewerActivity.findBar: View get() = findViewById(R.id.findBar)
    private val PdfViewerActivity.count: String get() = findViewById<TextView>(R.id.findCountText).text.toString()

    private fun picture(page: Int): Bitmap {
        val chars = texts(page).orEmpty()
        val picture = Bitmap.createBitmap(1190, 1684, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 40f }
        chars.forEachIndexed { i, c ->
            val (left, _, _, bottom) = fakeBox(chars, i)
            if (c != '\n') Canvas(picture).drawText("$c", left * 1190, bottom * 1684 - 16, paint)
        }
        return picture
    }

    /** The page on the screen, once it is drawn. */
    private fun PdfViewerActivity.page(): PdfPageView {
        fun view() = (pager.getChildAt(0) as RecyclerView).findViewHolderForAdapterPosition(pager.currentItem)?.itemView as PdfPageView?
        waitFor("the page") { view()?.drawable != null }
        return view()!!
    }

    /** The middle of a character on the view. */
    private fun PdfPageView.place(chars: String, index: Int) = fakeBox(chars, index).let { (l, t, r, b) ->
        displayRect.run { left + (l + r) / 2 * width() to top + (t + b) / 2 * height() }
    }

    private var downTime = 0L

    private fun View.touch(action: Int, at: Pair<Float, Float>) {
        if (action == MotionEvent.ACTION_DOWN) downTime = SystemClock.uptimeMillis()
        val event = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, at.first, at.second, 0)
        dispatchTouchEvent(event)
        event.recycle()
    }

    private fun PdfPageView.longPress(at: Pair<Float, Float>) {
        ShadowToast.reset()
        touch(MotionEvent.ACTION_DOWN, at)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        waitFor("the selection or a word about it") { hasSelection || ShadowToast.shownToastCount() > 0 }
    }

    private val copied get() = application.getSystemService(ClipboardManager::class.java).primaryClip

    private fun PdfViewerActivity.press(key: Int, meta: Int = 0) {
        val now = SystemClock.uptimeMillis()
        dispatchKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, key, 0, meta))
        dispatchKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, key, 0, meta))
        idle()
    }

    // The page alone

    @Test fun aTapOnThePageTakesTheBarAwayAndTheNextBringsItBack() {
        val activity = open()
        val before = activity.pager.height
        val page = activity.page()
        page.touch(MotionEvent.ACTION_DOWN, 100f to 100f)
        page.touch(MotionEvent.ACTION_UP, 100f to 100f)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        assertFalse(activity.bars.isShown)
        settleLayout(activity)
        assertTrue("the page does not get the room", activity.pager.height > before)
        activity.page().performClick()
        assertTrue(activity.bars.isShown)
    }

    @Test fun backBringsTheBarBackBeforeItLeaves() {
        val activity = open()
        activity.page().performClick()
        activity.onBackPressedDispatcher.onBackPressed()
        assertTrue(activity.bars.isShown)
        assertFalse(activity.isFinishing)
        activity.onBackPressedDispatcher.onBackPressed()
        assertTrue(activity.isFinishing)
    }

    @Test fun backTakesOneThingAfterTheOther() {
        val activity = open()
        activity.search("Haus")
        activity.page().performClick()
        val page = activity.page()
        page.selectAll()
        waitFor("the selection") { page.hasSelection }
        fun back() = activity.onBackPressedDispatcher.onBackPressed()
        fun state() = listOf(page.hasSelection, activity.findBar.visibility == View.VISIBLE, !activity.bars.isShown, activity.isFinishing)
        assertEquals(listOf(true, true, true, false), state())
        back()
        assertEquals(listOf(false, true, true, false), state())
        back()
        assertEquals(listOf(false, false, true, false), state())
        back()
        assertEquals(listOf(false, false, false, false), state())
        back()
        assertEquals(listOf(false, false, false, true), state())
    }

    @Test fun theFullScreenOutlivesARotation() {
        open().page().performClick()
        assertFalse(recreate().bars.isShown)
    }

    @Test fun anEnlargedPageStaysWhereItIsWhenTheBarGoes() {
        val activity = open()
        val page = activity.page()
        page.setScale(3f, 0f, page.height.toFloat(), false)
        fun middle() = page.displayRect.run { (page.width / 2f - left) / width() to (page.height / 2f - top) / height() }
        val before = middle()
        val height = page.height
        page.performClick()
        settleLayout(activity)
        assertTrue(page.height > height)
        assertEquals(3f, page.scale, 0.01f)
        assertEquals(before.first, middle().first, 0.02f)
        assertEquals(before.second, middle().second, 0.02f)
    }

    // Text

    @Test fun aLongPressTakesAWordAndMovingOnTakesMore() {
        val activity = open()
        val page = activity.page()
        val chars = texts(0)!!
        val house = chars.indexOf("Haus")
        page.longPress(page.place(chars, house + 1))
        page.touch(MotionEvent.ACTION_MOVE, page.place(chars, chars.indexOf("noch")))
        page.touch(MotionEvent.ACTION_UP, page.place(chars, chars.indexOf("noch")))
        assertTrue(page.copySelection())
        assertEquals("Haus am See\nund noch", copied!!.getItemAt(0).text.toString())
        assertFalse("still selected", page.hasSelection)
    }

    @Test fun theHandlesMoveBothEndsAndMayPassEachOther() {
        val activity = open()
        val page = activity.page()
        val chars = texts(0)!!
        val house = chars.indexOf("Haus")
        page.longPress(page.place(chars, house + 1))
        page.touch(MotionEvent.ACTION_UP, page.place(chars, house + 1))
        val half = page.displayRect.width() * 0.01f
        fun drag(from: Pair<Float, Float>, vararg way: Pair<Float, Float>) {
            // A handle hangs below its letter.
            val down = page.displayRect.height() * 0.0175f + 12
            page.touch(MotionEvent.ACTION_DOWN, from.first to from.second + down)
            for (to in way) page.touch(MotionEvent.ACTION_MOVE, to.first to to.second + down)
            page.touch(MotionEvent.ACTION_UP, way.last().first to way.last().second + down)
        }
        val end = page.place(chars, house + 3).let { it.first + half to it.second }
        val see = page.place(chars, chars.indexOf("See") + 2).let { it.first + half / 2 to it.second }
        drag(end, see)
        page.copySelection()
        assertEquals("Haus am See", copied!!.getItemAt(0).text.toString())

        page.longPress(page.place(chars, house + 1))
        page.touch(MotionEvent.ACTION_UP, page.place(chars, house + 1))
        // Past the other end and a bit further: the word under the first press stays the fixed end.
        drag(end, page.place(chars, chars.indexOf("Ein") + 1), page.place(chars, chars.indexOf("Ein")).let { it.first - half / 2 to it.second })
        page.copySelection()
        assertEquals("Ein ", copied!!.getItemAt(0).text.toString())
    }

    @Test fun aTapEndsTheSelectionAndLeavesTheBar() {
        val activity = open()
        val page = activity.page()
        page.selectAll()
        waitFor("the selection") { page.hasSelection }
        page.performClick()
        assertFalse(page.hasSelection)
        assertTrue(activity.bars.isShown)
    }

    @Test fun aScanSaysThatItHasNoTextAndABrokenPageThatItCannotBeRead() {
        for ((text, message) in listOf("" to R.string.pdf_viewer_no_text, null to R.string.pdf_viewer_text_error)) {
            texts = { text }
            ShadowToast.reset()
            val activity = open()
            activity.page().longPress(200f to 200f)
            assertEquals(activity.getString(message), ShadowToast.getTextOfLatestToast())
            assertFalse(activity.page().hasSelection)
        }
    }

    @Test fun aLongPressFarFromAnyTextDoesNothing() {
        val page = open().page()
        page.touch(MotionEvent.ACTION_DOWN, page.width - 5f to page.displayRect.bottom - 5)
        repeat(20) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100)); Thread.sleep(5) }
        assertFalse(page.hasSelection)
        assertEquals(0, ShadowToast.shownToastCount())
    }

    @Test fun textFromTheVaultIsCopiedWithoutAnyoneShowingIt() {
        for (vault in listOf(false, true)) {
            ShadowToast.reset()
            val activity = open(vault)
            val page = activity.page()
            page.selectAll()
            waitFor("the selection") { page.hasSelection }
            page.copySelection()
            assertEquals(texts(0), copied!!.getItemAt(0).text.toString())
            assertEquals(vault, copied!!.description.extras?.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE) == true)
            assertEquals(vault, "Seite" !in ShadowToast.getTextOfLatestToast())
        }
    }

    @Test fun talkBackReadsThePageAndCanTakeAllOfIt() {
        shadowOf(application.getSystemService(AccessibilityManager::class.java)).run { setEnabled(true); setTouchExplorationEnabled(true) }
        val activity = open()
        val page = activity.page()
        waitFor("the text") { "Haus am See" in page.contentDescription }
        assertTrue(page.contentDescription.startsWith("Page 1 of 5"))
        val actions = page.createAccessibilityNodeInfo().actionList
        assertEquals(activity.getString(R.string.pdf_viewer_toggle_bars), actions.single { it.id == AccessibilityNodeInfo.ACTION_CLICK }.label)
        page.performAccessibilityAction(actions.single { it.label == activity.getString(R.string.select_all) }.id, null)
        waitFor("the selection") { page.hasSelection }
    }

    // Search

    private fun PdfViewerActivity.search(query: String) {
        findViewById<View>(R.id.searchButton).performClick()
        findViewById<EditText>(R.id.findEdit).setText(query)
        waitFor("the search for $query") { count.isNotEmpty() && "…" !in count }
    }

    @Test fun theSearchStartsAtThePageThatIsReadAndGoesRound() {
        val activity = open()
        activity.goToPage(3)
        activity.search("HAUS")
        assertEquals("5/10", activity.count)
        assertEquals(2, activity.pager.currentItem)
        val next = activity.findViewById<View>(R.id.findNextButton)
        next.performClick()
        assertEquals("6/10" to 2, activity.count to activity.pager.currentItem)
        next.performClick()
        assertEquals("7/10" to 3, activity.count to activity.pager.currentItem)
        repeat(4) { next.performClick() }
        assertEquals("1/10" to 0, activity.count to activity.pager.currentItem)
        activity.findViewById<View>(R.id.findPreviousButton).performClick()
        assertEquals("10/10" to 4, activity.count to activity.pager.currentItem)
        assertEquals("Match 10 of 10", activity.findViewById<View>(R.id.findCountText).contentDescription)
    }

    @Test fun whatIsOnlyBeforeThePageIsFoundToo() {
        val activity = open()
        activity.goToPage(5)
        activity.search("seite 2")
        assertEquals("1/1" to 1, activity.count to activity.pager.currentItem)
    }

    @Test fun nothingFoundAndNothingToSearchAreSaidApart() {
        for ((source, message) in listOf<Pair<(Int) -> String?, Int>>(
            texts to R.string.text_editor_no_match,
            { _: Int -> " " } to R.string.pdf_viewer_find_no_text,
            { i: Int -> if (i == 2) null else "Text" } to R.string.pdf_viewer_find_gaps
        )) {
            texts = source
            val activity = open()
            activity.search("Zebra")
            assertEquals(activity.getString(message), activity.count)
            assertFalse(activity.findViewById<View>(R.id.findNextButton).isEnabled)
        }
    }

    @Test fun aPageThatCannotBeReadDoesNotEndTheSearch() {
        texts = { if (it == 1) null else "Haus" }
        val activity = open()
        activity.search("Haus")
        assertEquals("1/4+", activity.count)
    }

    @Test fun theSearchGoesOnAfterARotationWhereItWas() {
        val activity = open()
        activity.search("Haus")
        repeat(3) { activity.findViewById<View>(R.id.findNextButton).performClick() }
        assertEquals("4/10", activity.count)
        val next = recreate()
        waitFor("the search") { "/" in next.count }
        assertEquals("4/10" to 1, next.count to next.pager.currentItem)
        assertTrue(next.findBar.isShown)
    }

    @Test fun backEndsTheSearchAndItsMarks() {
        val activity = open()
        activity.search("Haus")
        activity.onBackPressedDispatcher.onBackPressed()
        assertFalse(activity.findBar.isShown || activity.isFinishing)
        // Opened again it still knows the word.
        activity.findViewById<View>(R.id.searchButton).performClick()
        waitFor("the search") { activity.count == "1/10" }
    }

    @Test fun theMarksLieOnTheWords() {
        val activity = open()
        val page = activity.page()
        activity.search("Haus")
        val picture = Bitmap.createBitmap(page.width, page.height, Bitmap.Config.ARGB_8888).also { page.draw(Canvas(it)) }
        val chars = texts(0)!!
        fun color(index: Int) = page.displayRect.run {
            // The corner of a character's box, where no letter is.
            fakeBox(chars, index).let { (l, t) -> picture.getPixel((left + l * width() + 1).toInt(), (top + t * height() + 2).toInt()) }
        }
        val first = color(chars.indexOf("Haus") + 1)
        val second = color(chars.lastIndexOf("Haus") + 1)
        assertEquals(Color.WHITE, color(0))
        assertTrue(first != Color.WHITE && second != Color.WHITE && first != second)
    }

    // Keys

    @Test fun aKeyboardTurnsPagesSearchesAndCopies() {
        val activity = open()
        activity.press(KeyEvent.KEYCODE_PAGE_DOWN)
        activity.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertEquals(2, activity.pager.currentItem)
        activity.press(KeyEvent.KEYCODE_MOVE_END)
        activity.press(KeyEvent.KEYCODE_PAGE_DOWN)
        assertEquals(4, activity.pager.currentItem)
        activity.press(KeyEvent.KEYCODE_DPAD_LEFT)
        assertEquals(3, activity.pager.currentItem)
        activity.press(KeyEvent.KEYCODE_A, KeyEvent.META_CTRL_ON)
        waitFor("the selection") { activity.page().hasSelection }
        activity.press(KeyEvent.KEYCODE_C, KeyEvent.META_CTRL_ON)
        assertEquals(texts(3), copied!!.getItemAt(0).text.toString())
        activity.press(KeyEvent.KEYCODE_F11)
        assertFalse(activity.bars.isShown)
        activity.press(KeyEvent.KEYCODE_ESCAPE)
        assertTrue(activity.bars.isShown)
        activity.press(KeyEvent.KEYCODE_F, KeyEvent.META_CTRL_ON)
        assertTrue(activity.findBar.isShown)
        // In the field an arrow moves the cursor.
        activity.press(KeyEvent.KEYCODE_DPAD_LEFT)
        assertEquals(3, activity.pager.currentItem)
    }

    /** Nothing cut on any screen; with ORDO_SHOTS also pictures of them. */
    @Test fun theBarsFitEveryScreen() {
        for (screen in listOf(
            "de-w360dp-h740dp-xhdpi", "de-w740dp-h360dp-land-xhdpi", "de-sw800dp-w1280dp-h800dp-land-hdpi", "ru-w360dp-h740dp-night-xhdpi",
            "ar-ldrtl-w360dp-h740dp-xhdpi", "ja-w320dp-h640dp-xhdpi"
        )) for (scale in listOf(1f, 2f)) {
            RuntimeEnvironment.setQualifiers(screen)
            RuntimeEnvironment.setFontScale(scale)
            Settings.PDF_DARK_PAGES.putValue("night" in screen)
            val activity = open()
            activity.page()
            activity.search("Haus")
            val page = activity.page()
            page.longPress(page.place(texts(0)!!, 2))
            page.touch(MotionEvent.ACTION_UP, page.place(texts(0)!!, 2))
            settleLayout(activity)
            val where = "$screen, font $scale"
            for (part in listOf(activity.findBar, activity.findViewById<View>(R.id.searchButton).parent)) {
                assertEquals(where, "", layoutProblems(part as ViewGroup).joinToString("\n"))
            }
            assertNotNull(where, page.displayRect)
            val name = "pdf-lesen-${Settings.DESIGN.valueCompat}-$screen-$scale"
            saveScreenshot(activity, name)
            page.performClick()
            page.performClick()
            settleLayout(activity)
            assertFalse(where, activity.bars.isShown)
            if (scale == 1f) saveScreenshot(activity, "$name-voll")
        }
    }

    private companion object {
        const val AUTHORITY = "test.documents"
    }
}

class PdfReadingNewDesignTest : PdfReadingTest() {
    @Before fun chooseDesign() = Settings.DESIGN.putValue("golden")
    @After fun resetDesign() = Settings.DESIGN.putValue("classic")
}
