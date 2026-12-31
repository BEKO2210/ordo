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
import android.graphics.Rect
import android.graphics.RectF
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
import androidx.core.graphics.ColorUtils
import androidx.core.view.descendants
import org.robolectric.shadows.ShadowDialog
import androidx.fragment.app.DialogFragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import java.nio.ByteBuffer
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import me.zhanghai.android.files.R
import me.zhanghai.android.files.databinding.PdfFindBarBinding
import me.zhanghai.android.files.filelist.FileListOrigin
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.testing.busyWorkers
import me.zhanghai.android.files.testing.layoutProblems
import me.zhanghai.android.files.testing.saveScreenshot
import me.zhanghai.android.files.testing.settleLayout
import me.zhanghai.android.files.testing.useRobolectricApplication
import me.zhanghai.android.files.theme.night.NightModeHelper
import me.zhanghai.android.files.util.valueCompat
import me.zhanghai.android.files.vault.VaultSession
import me.zhanghai.android.files.viewer.image.isVaultContentUri
import me.zhanghai.android.files.viewer.image.shouldSecureViewer
import me.zhanghai.android.files.viewer.pdf.home.PdfHomeFragment
import me.zhanghai.android.files.viewer.pdf.home.PdfLauncherActivity
import me.zhanghai.android.files.viewer.pdf.home.PdfVaultMoveDialogFragment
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
    private val document = FakePdf()
    private var vaultSession: Long? = null
    @Volatile private var brokenPage = -1
    private var ink = Color.BLACK
    /** By page; null is one that cannot be read. */
    private var texts: (Int) -> String? = { "Seite ${it + 1}\nEin Haus am See\nund noch ein Haus" }

    @Before fun setUp() {
        useFakePdfService(text = { texts(it) }, picture = { if (it == brokenPage) null else picture(it) }, more = document) { 5 }
        useRobolectricApplication()
        NightModeHelper.initialize(application)
        for (authority in listOf(AUTHORITY, application.packageName + ".vault")) {
            Robolectric.setupContentProvider(PdfViewerScreenTest.DocumentProvider::class.java, authority)
        }
        PdfViewerScreenTest.document = temp.newFile("Haus.pdf")
        Settings.PDF_DARK_PAGES.putValue(false)
        Settings.PDF_CONTINUOUS.putValue(false)
    }

    @After fun tearDown() {
        resetFakePdfService()
        controllers.forEach { runCatching { it.pause().stop().destroy() } }
        vaultSession?.let { VaultSession.lockIfCurrent(it) }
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
            // The test provider supplies the bytes, but the viewer still requires a live vault session.
            if (vaultSession == null) vaultSession = VaultSession.unlock {}
            intent.putExtra("${application.packageName}.extra.PATH_URI", "content://$authority/Haus.pdf")
            FileListOrigin.stamp(intent)
        }
        controllers += Robolectric.buildActivity(PdfViewerActivity::class.java, intent).setup()
        return shown()
    }

    private fun shown() = controllers.last().get().also { activity ->
        waitFor("the pages") { activity.findViewById<View>(R.id.darkButton).visibility == View.VISIBLE }
        settleLayout(activity)
        assertFalse("a closing viewer cannot stand in for an open document", activity.isFinishing)
    }

    private fun recreate() = controllers.last().recreate().let { shown() }

    private val PdfViewerActivity.pager: ViewPager2 get() = findViewById(R.id.viewPager)
    private val PdfViewerActivity.flow: PdfFlow get() = findViewById(R.id.flow)
    private val PdfViewerActivity.shownPage get() = if (flow.isShown) flow.page else pager.currentItem
    private val PdfViewerActivity.bars: View get() = findViewById(R.id.bars)
    private val PdfViewerActivity.findBar: View get() = findViewById(R.id.findBar)
    private val PdfViewerActivity.count: String get() = findViewById<TextView>(R.id.findCountText).text.toString()

    private fun picture(page: Int): Bitmap {
        val chars = texts(page).orEmpty()
        val picture = Bitmap.createBitmap(1190, 1684, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 40f; color = ink }
        chars.forEachIndexed { i, c ->
            val (left, _, _, bottom) = fakeBox(chars, i)
            if (c != '\n') Canvas(picture).drawText("$c", left * 1190, bottom * 1684 - 16, paint)
        }
        return picture
    }

    /** The page on the screen, once it is drawn. */
    private fun PdfViewerActivity.page(): PdfPageView {
        fun view() = (if (flow.isShown) flow else pager.getChildAt(0) as RecyclerView)
            .findViewHolderForAdapterPosition(shownPage)?.itemView as PdfPageView?
        waitFor("the page") { view()?.drawable != null }
        return view()!!
    }

    /** The middle of a character on the view. */
    private fun PdfPageView.place(chars: String, index: Int) =
        fakeBox(chars, index).let { (l, t, r, b) -> on((l + r) / 2, (t + b) / 2) }

    private fun PdfPageView.on(x: Float, y: Float) = displayRect.run { left + x * width() to top + y * height() }

    private fun PdfPageView.tap(at: Pair<Float, Float>) {
        touch(MotionEvent.ACTION_DOWN, at)
        touch(MotionEvent.ACTION_UP, at)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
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

    @Test fun aFailedPageCanBeRetriedWithoutLeavingIt() {
        brokenPage = 0
        val activity = open()
        val recycler = activity.pager.getChildAt(0) as RecyclerView
        val view = recycler.findViewHolderForAdapterPosition(0)!!.itemView as PdfPageView
        val message = activity.getString(R.string.pdf_viewer_page_error_format, 1)
        waitFor("retry") { view.contentDescription == message }
        brokenPage = -1
        view.tap(view.width / 2f to view.height / 2f)
        waitFor("the new picture") { view.drawable != null }
        assertTrue(activity.bars.isShown)
    }

    @Test fun retryIsLegibleOnBothPaperColours() {
        brokenPage = 0
        for (theme in listOf("night", "notnight")) {
            RuntimeEnvironment.setQualifiers("de-w360dp-h780dp-port-$theme-xhdpi")
            val activity = open()
            val recycler = activity.pager.getChildAt(0) as RecyclerView
            val view = recycler.findViewHolderForAdapterPosition(0)!!.itemView as PdfPageView
            waitFor("retry") { view.canRetry }
            for (dark in listOf(false, true)) {
                Settings.PDF_DARK_PAGES.putValue(dark)
                settleLayout(activity)
                val image = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
                view.draw(Canvas(image))
                val colors = mutableSetOf<Int>()
                for (y in image.height / 2 - 25..image.height / 2 + 25) for (x in 0 until image.width) {
                    val pixel = image.getPixel(x, y)
                    if (Color.alpha(pixel) == 255) colors.add(pixel)
                }
                val panel = colors.minBy { Color.luminance(it) }
                val word = colors.maxBy { Color.luminance(it) }
                assertTrue("$theme, dark=$dark", androidx.core.graphics.ColorUtils.calculateContrast(word, panel) >= 4.5)
            }
        }
    }

    @Test fun readingToolsFollowTheFingerAndStayForKeyboardAndTalkBack() {
        if (!Settings.isNewDesign) return
        RuntimeEnvironment.setQualifiers("de-w360dp-h780dp-port-xhdpi-nokeys")
        val activity = openFlow()
        val strip = activity.findViewById<View>(R.id.pdfTools)
        val flow = activity.flow
        val before = flow.height
        fun drag(down: Boolean) {
            val x = flow.width / 2f
            val y = flow.height / 2f
            val step = if (down) 135f else -135f
            flow.touch(MotionEvent.ACTION_DOWN, x to y)
            for (i in 1..3) {
                idle()
                flow.touch(MotionEvent.ACTION_MOVE, x to y + i * step)
            }
            flow.touch(MotionEvent.ACTION_CANCEL, x to y + 3 * step)
            settleLayout(activity)
        }
        assertTrue(strip.isShown)
        drag(false)
        assertFalse("read ahead", strip.isShown)
        assertTrue(flow.height > before)
        drag(true)
        assertTrue("scroll back", strip.isShown)
        drag(false)
        activity.page().performClick()
        settleLayout(activity)
        assertTrue("tap", strip.isShown && activity.bars.isShown)
        val manager = shadowOf(activity.getSystemService(android.view.accessibility.AccessibilityManager::class.java))
        manager.setTouchExplorationEnabled(true)
        try {
            drag(false)
            assertTrue("TalkBack", strip.isShown)
        } finally {
            manager.setTouchExplorationEnabled(false)
        }
        drag(false)
        activity.press(KeyEvent.KEYCODE_TAB)
        assertTrue("keyboard", strip.isShown)
        assertTrue(flow.bottom <= (strip.parent as View).top)
    }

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

    @Test fun theEnlargedPlaceOutlivesARotationAndTheEndOfTheApp() {
        val activity = open()
        activity.goToPage(2)
        activity.page().goTo(PdfPlace(1, 4f, 0.3f, 0.6f))
        val next = recreate()
        val page = next.page()
        waitFor("the place") { page.scale > 1f }
        val place = page.placeOn(1)!!
        assertEquals(1, next.pager.currentItem)
        assertEquals(4f, place.zoom, 0.01f)
        assertEquals(0.3f, place.x, 0.01f)
        assertEquals(0.6f, place.y, 0.01f)
    }

    @Test fun anEnlargedPageIsDrawnAgainAsFineAsTheScreenButOnlyWhatIsSeen() {
        val activity = open()
        val page = activity.page()
        document.parts.clear()
        page.goTo(PdfPlace(0, 8f, 0.5f, 0.5f))
        waitFor("the part") { document.parts.any { it.width < it.fullWidth } }
        val part = document.parts.last()
        val shown = page.displayRect
        assertEquals(shown.width(), part.fullWidth.toFloat(), 0.5f)
        assertEquals(shown.height(), part.fullHeight.toFloat(), 0.5f)
        // Rounding the full page to bitmap pixels can put both edges just inside neighbouring
        // pixels. Require the smallest integer rectangle covering the viewport on that grid.
        val sx = part.fullWidth / shown.width()
        val sy = part.fullHeight / shown.height()
        val visible = RectF(-shown.left * sx, -shown.top * sy, (page.width - shown.left) * sx, (page.height - shown.top) * sy)
        val expected = Rect()
        visible.roundOut(expected)
        assertEquals("$part, visible $visible", expected, Rect(part.x, part.y, part.x + part.width, part.y + part.height))
        assertEquals(0.5f, part.place.centerX(), 0.01f)
        assertEquals(0.5f, part.place.centerY(), 0.01f)
        // Nothing is drawn again as long as nothing moves, and the whole page needs no part.
        val drawn = document.parts.size
        fun settle() = repeat(40) { idle(); Thread.sleep(5) }
        page.placeChanged()
        settle()
        assertEquals(drawn, document.parts.size)
        page.setScale(1f, false)
        settle()
        assertEquals(drawn, document.parts.size)
    }

    // All pages below each other

    private fun openFlow(): PdfViewerActivity {
        Settings.PDF_CONTINUOUS.putValue(true)
        return open().also { it.page() }
    }

    private fun PdfViewerActivity.choose(item: Int) {
        val menu = android.widget.PopupMenu(this, bars).menu
        onCreateOptionsMenu(menu)
        onPrepareOptionsMenu(menu)
        onOptionsItemSelected(menu.findItem(item))
        settleLayout(this)
    }

    @Test fun theLastChoiceBetweenTheTwoCounts() {
        val activity = open()
        val menu = android.widget.PopupMenu(activity, activity.bars).menu
        activity.onCreateOptionsMenu(menu)
        for (isOn in listOf(false, true)) {
            // The shapes of the pages are still on their way when the second tap comes.
            menu.findItem(R.id.action_continuous).isChecked = isOn
            activity.onOptionsItemSelected(menu.findItem(R.id.action_continuous))
        }
        repeat(40) { idle(); Thread.sleep(5) }
        assertTrue(activity.pager.isShown)
        assertFalse(activity.flow.isShown || Settings.PDF_CONTINUOUS.valueCompat)
    }

    @Test fun aWheelMovesThePageLineAfterAPageWasAskedFor() {
        val activity = openFlow()
        activity.goToPage(5)
        settleLayout(activity)
        val coordinates = arrayOf(MotionEvent.PointerCoords().apply { x = 50f; y = 50f; setAxisValue(MotionEvent.AXIS_VSCROLL, 1f) })
        val properties = arrayOf(MotionEvent.PointerProperties())
        repeat(40) {
            val now = SystemClock.uptimeMillis()
            val event = MotionEvent.obtain(
                now, now, MotionEvent.ACTION_SCROLL, 1, properties, coordinates, 0, 0, 1f, 1f, 0, 0, android.view.InputDevice.SOURCE_MOUSE, 0
            )
            activity.flow.dispatchGenericMotionEvent(event)
            idle()
        }
        settleLayout(activity)
        assertTrue(activity.line(), activity.line() != "Page 5 of 5")
    }

    private fun PdfViewerActivity.line() = findViewById<androidx.appcompat.widget.Toolbar>(R.id.toolbar).subtitle.toString()

    @Test fun theMenuChangesBetweenOnePageAndAllBelowEachOtherAndThePageStays() {
        RuntimeEnvironment.setQualifiers("de-sw800dp-w1280dp-h800dp-land-hdpi")
        val activity = open()
        activity.goToPage(3)
        activity.choose(R.id.action_continuous)
        waitFor("the pages below each other") { activity.flow.isShown && activity.flow.childCount > 0 }
        settleLayout(activity)
        assertFalse(activity.pager.isShown)
        assertEquals(2, activity.flow.page)
        assertEquals("Seite 3 von 5", activity.line())
        assertEquals(activity.flow.width, activity.page().width)
        assertEquals("not at its top", 0, activity.page().top)
        saveScreenshot(activity, "pdf-lesen-fortlaufend-${Settings.DESIGN.valueCompat}")
        activity.choose(R.id.action_continuous)
        waitFor("one page") { activity.pager.isShown }
        assertEquals(2, activity.pager.currentItem)
        // The next document opens the way the last one was read.
        activity.choose(R.id.action_continuous)
        assertTrue(open().flow.isShown)
    }

    @Test fun thePageLineFollowsTheScrollingAndAPageCanBeAskedFor() {
        val activity = openFlow()
        assertEquals("Page 1 of 5", activity.line())
        activity.flow.scrollBy(0, activity.page().height * 3 / 2)
        settleLayout(activity)
        assertEquals("Page 2 of 5".replace("2", "${activity.flow.page + 1}"), activity.line())
        assertTrue(activity.flow.page in 1..2)
        // Also the last ones, which never get to the top of a high screen.
        controllers.removeAt(0).pause().stop().destroy()
        RuntimeEnvironment.setQualifiers("w320dp-h1500dp")
        val high = openFlow()
        for (page in listOf(5, 1, 4)) {
            high.goToPage(page)
            settleLayout(high)
            assertEquals("Page $page of 5", high.line())
        }
    }

    @Test fun thePlaceBelowEachOtherOutlivesARotation() {
        val activity = openFlow()
        activity.flow.goTo(PdfPlace(3, 3f, 0.4f, 0.5f))
        settleLayout(activity)
        val next = recreate()
        settleLayout(next)
        val place = next.flow.place
        assertEquals(3, place.page)
        assertEquals(3f, place.zoom, 0.01f)
        assertEquals(0.4f, place.x, 0.01f)
        assertEquals(0.5f, place.y, 0.02f)
        assertEquals((next.flow.width * 3f).toInt(), next.page().width)
    }

    @Test fun aCachedPageIsMeasuredAgainAtTheNewZoom() {
        val activity = openFlow()
        val flow = activity.flow
        flow.setItemViewCacheSize(10)
        val first = activity.page()
        val originalWidth = first.width
        val originalHeight = first.height
        activity.goToPage(4)
        settleLayout(activity)
        assertFalse(first.isAttachedToWindow)
        flow.goTo(PdfPlace(3, 2f, 0.5f, 0.5f))
        settleLayout(activity)
        activity.goToPage(1)
        settleLayout(activity)
        assertTrue(first === activity.page())
        assertEquals(2 * originalWidth, first.width)
        assertEquals(2 * originalHeight, first.height, 1)
    }

    @Test fun aDoubleTapEnlargesAllPagesAroundTheFinger() {
        val activity = openFlow()
        val before = activity.page().run { width to (100 - top) / height.toFloat() }
        activity.flow.toggleZoom(100f, 100f)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        settleLayout(activity)
        val page = activity.page()
        assertEquals(before.first * PDF_DOUBLE_TAP_ZOOM, page.width.toFloat(), 1f)
        assertEquals(before.second, (100 - page.top) / page.height.toFloat(), 0.01f)
        assertEquals(100 / before.first.toFloat(), (100 - page.left) / page.width.toFloat(), 0.01f)
        // Sideways no further than the page.
        activity.flow.scrollBy(100_000, 0)
        assertEquals(activity.flow.width, page.right)
        activity.flow.scrollBy(-100_000, 0)
        assertEquals(0, page.left)
    }

    @Test fun belowEachOtherTextIsSelectedFoundAndTheSelectionRollsOn() {
        val activity = openFlow()
        val chars = texts(0)!!
        activity.flow.goTo(PdfPlace(0, 6f, 0.2f, 0.1f))
        settleLayout(activity)
        val page = activity.page()
        val seat = page.place(chars, 1)
        page.longPress(seat)
        val before = page.top
        // At the lower edge of the screen the page comes up under the finger.
        page.touch(MotionEvent.ACTION_MOVE, seat.first to activity.flow.height - page.top - 5f)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
        assertTrue("${page.top} is not above $before", page.top < before)
        // However long it is held there, it does not leave the page.
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(10))
        assertEquals(activity.flow.height, page.bottom, 12)
        page.touch(MotionEvent.ACTION_UP, seat)
        assertTrue(page.selectedRange!!.second > 5)
        activity.search("seite 4")
        settleLayout(activity)
        assertEquals("1/1" to 3, activity.count to activity.flow.page)
    }

    private fun assertEquals(wanted: Int, found: Int, within: Int) = assertEquals(wanted.toFloat(), found.toFloat(), within.toFloat())

    // Links and contents

    private fun box(l: Float, t: Float, r: Float, b: Float) = listOf(l, t, r, b).map { (it * 65535).toInt() }

    @Test fun aLinkLeadsToAPageAndBackAndTheBarStays() {
        document.links = mapOf(0 to listOf(box(0.1f, 0.5f, 0.6f, 0.52f) + listOf(4, 0)))
        for (isFlow in listOf(false, true)) {
            Settings.PDF_CONTINUOUS.putValue(isFlow)
            val activity = open()
            val page = activity.page()
            page.tap(page.on(0.3f, 0.51f))
            assertEquals(3, activity.shownPage)
            assertTrue(activity.bars.isShown)
            activity.findViewById<View>(com.google.android.material.R.id.snackbar_action).performClick()
            settleLayout(activity)
            assertEquals(0, activity.shownPage)
            val again = activity.page()
            again.tap(again.on(0.3f, 0.8f))
            assertFalse("beside the link", activity.bars.isShown)
        }
    }

    private fun PdfViewerActivity.askAbout(address: String): String {
        page().run { tap(on(0.3f, 0.51f)) }
        val dialog = org.robolectric.shadows.ShadowDialog.getLatestDialog() as androidx.appcompat.app.AlertDialog
        return dialog.findViewById<TextView>(android.R.id.message)!!.text.toString().also { assertTrue(address, dialog.isShowing) }
    }

    private fun linkTo(address: String) {
        document.links = mapOf(0 to listOf(box(0.1f, 0.5f, 0.6f, 0.52f) + listOf(0, address.length, address)))
    }

    @Test fun anAddressIsShownBeforeAnythingLeaves() {
        // As long as a host can be: its end, which says whose it is, still shows.
        val host = "ordo.example." + "a.".repeat(100) + "evil.example"
        val address = "https://$host/a"
        linkTo(address)
        val activity = open()
        assertTrue("leads to $host." in activity.askAbout(address))
        assertEquals(null, shadowOf(activity).nextStartedActivity)
        val dialog = org.robolectric.shadows.ShadowDialog.getLatestDialog() as androidx.appcompat.app.AlertDialog
        dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick()
        idle()
        val started = shadowOf(activity).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW to address, started.action to started.dataString)
        assertTrue(Intent.CATEGORY_BROWSABLE in started.categories)
    }

    @Test fun theFullAddressIncludesTheMiddleAndMailHasNoFragment() {
        val address = "https://ordo.example/" + "a".repeat(300) + "/middle/" + "b".repeat(300)
        linkTo(address)
        val activity = open()
        assertTrue(address in activity.askAbout(address))
        passwordDialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick()
        idle()
        assertEquals(address, shadowOf(activity).nextStartedActivity.dataString)
        linkTo("mailto:a%23b@ordo.example")
        val mail = open()
        assertTrue("a#b@ordo.example" in mail.askAbout("mail"))
        passwordDialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick()
        idle()
        val target = shadowOf(mail).nextStartedActivity.data!!
        assertEquals("a#b@ordo.example", target.schemeSpecificPart)
        assertEquals(null, target.fragment)
    }

    @Test fun aMailNamesEveryoneItGoesTo() {
        val everyone = (1..10).map { "empfaenger.nummer$it@ordo.example" }
        linkTo("mailto:" + everyone.joinToString("%2C") + "?bcc=heimlich@evil.example")
        val message = open().askAbout("the mail")
        for (one in everyone) assertTrue(one, one in message)
        assertFalse("evil" in message)
    }

    /** The contents of a law with 2925 headings took 370 ms on a S21, and the first page waited for them (a3). */
    @Test fun theFirstPageDoesNotWaitForTheContents() {
        val activity = open()
        waitFor("the contents") { document.drawnBeforeOutline >= 0 }
        assertTrue(document.drawnBeforeOutline > 0)
        assertTrue(activity.page().drawable != null)
    }

    @Test fun theOpenContentsAreFilledAgainAfterRotation() {
        document.outline = listOf(listOf(0, 3, 5, "Three"))
        val activity = open()
        waitFor("the contents") { activity.outline != null }
        activity.choose(R.id.action_outline)
        val next = recreate()
        waitFor("the contents again") { next.outline != null }
        val dialog = org.robolectric.shadows.ShadowDialog.getLatestDialog() as androidx.appcompat.app.AlertDialog
        assertTrue(dialog.isShowing)
        assertEquals(1, dialog.listView.adapter.count)
        dialog.listView.performItemClick(dialog.listView.adapter.getView(0, null, dialog.listView), 0, 0L)
        idle()
        assertEquals(2, next.pager.currentItem)
    }

    @Test fun theContentsShowWhereOneIsAndGoThere() {
        document.outline = listOf(listOf(0, 1, 5, "Erste"), listOf(1, 3, 6, "Zweite"), listOf(0, 0, 4, "Ohne"), listOf(0, 5, 6, "Dritte"))
        val activity = open()
        waitFor("the contents") { activity.outline != null }
        activity.goToPage(4)
        assertEquals(1, activity.headingNow(activity.outline!!))
        activity.choose(R.id.action_outline)
        val list = (org.robolectric.shadows.ShadowDialog.getLatestDialog() as androidx.appcompat.app.AlertDialog).listView
        assertEquals(listOf(true, true, false, true), (0..3).map(list.adapter::isEnabled))
        list.performItemClick(list.adapter.getView(3, null, list), 3, 3L)
        idle()
        assertEquals(4, activity.pager.currentItem)
    }

    private fun pdfSources() = java.io.File("src/main/java/me/zhanghai/android/files/viewer/pdf")
        .walkTopDown().onFail { _, error -> throw error }.filter { it.isFile }.toList()

    /** All dialogs under viewer/pdf, including the home page, must be opened here. */
    @Test fun vaultToolsKeepTheWindowSecureAndOfferNoExport() {
        // Release behaviour, as for the dialog fragments below. Debug builds allow screenshots.
        io.mockk.mockkStatic(::shouldSecureViewer)
        val activity = try {
            io.mockk.every { shouldSecureViewer(any(), any(), any()) } answers {
                secondArg<Iterable<String?>>().any { uri -> isVaultContentUri(uri, thirdArg()) }
            }
            open(vault = true)
        } finally {
            io.mockk.unmockkStatic(::shouldSecureViewer)
        }
        if (Settings.isNewDesign) activity.findViewById<View>(R.id.pdfMoreButton).performClick()
        else activity.choose(R.id.pdf_more)
        waitFor("secure menu") { ShadowDialog.getLatestDialog()?.isShowing == true }
        val sheet = ShadowDialog.getLatestDialog()
        val window = sheet.window!!
        assertTrue(window.attributes.flags and android.view.WindowManager.LayoutParams.FLAG_SECURE != 0)
        val labels = (window.decorView as android.view.ViewGroup).descendants.filterIsInstance<TextView>().map { it.text }.toList()
        for (id in listOf(R.string.pdf_pin, R.string.share, R.string.pdf_tool_folder, R.string.pdf_tool_open_with)) {
            assertFalse(activity.getString(id) in labels)
        }
        sheet.dismiss()
    }

    @Test fun everyDialogOfAVaultPdfStaysOutOfScreenshots() {
        val opened = mapOf<String, (PdfViewerActivity) -> Unit>(
            "GoToPageDialogFragment" to { it.findViewById<View>(R.id.toolbar).performClick() },
            "PdfOutlineDialogFragment" to { it.choose(R.id.action_outline) },
            "PdfLinkDialogFragment" to { activity -> activity.page().run { tap(on(0.3f, 0.51f)) } },
            "PdfPasswordDialogFragment" to { PdfPasswordDialogFragment.show(false, it) }
        )
        val sources = pdfSources().associateWith { it.readText() }
        val declared = sources.values.flatMap { source -> Regex("class (\\w+)[^{]*DialogFragment\\(\\)").findAll(source).map { it.groupValues[1] } }
        assertEquals(declared.toSet(), opened.keys + PdfVaultMoveDialogFragment::class.java.simpleName)
        // A loose builder would bypass PdfDialogSecrecy. The page dialog delegates construction to NameDialogFragment.
        val createsDialog = Regex("""(?:AlertDialogBuilder|AlertDialog\.Builder|super\.onCreateDialog)\(""")
        for ((file, source) in sources) {
            assertEquals("a dialog outside of onCreateDialog in $file", Regex("fun onCreateDialog\\(").findAll(source).count(),
                createsDialog.findAll(source).count())
        }
        // The home page never lists vault files. Exercise its own child dialog with both window flags.
        org.robolectric.shadows.ShadowEnvironment.addExternalDir("emulated")
        for (secure in listOf(true, false)) {
            val controller = Robolectric.buildActivity(PdfLauncherActivity::class.java).setup()
            try {
                val activity = controller.get()
                val flag = android.view.WindowManager.LayoutParams.FLAG_SECURE
                activity.window.setFlags(if (secure) flag else 0, flag)
                val home = activity.supportFragmentManager.fragments.filterIsInstance<PdfHomeFragment>().single()
                home.confirmVaultMove(listOf(java8.nio.file.Paths.get(temp.root.path, "Haus.pdf")))
                val owner = home.childFragmentManager.fragments.filterIsInstance<PdfVaultMoveDialogFragment>().single()
                val dialog = owner.requireDialog()
                assertTrue(dialog.isShowing)
                assertEquals(secure, dialog.window!!.attributes.flags and flag != 0)
                dialog.cancel()
                idle()
                assertEquals(0, home.vaultMoveCount)
            } finally {
                controller.pause().stop().destroy()
            }
        }

        io.mockk.mockkStatic(::shouldSecureViewer)
        // As in a release build.
        io.mockk.every { shouldSecureViewer(any(), any(), any()) } answers {
            secondArg<Iterable<String?>>().any { uri -> isVaultContentUri(uri, thirdArg()) }
        }
        try {
            document.outline = (0..11).map { val title = "Kapitel $it mit einem Namen".repeat(1 + it % 3); listOf(it % 4, if (it == 5) 0 else 1 + it % 5, title.length, title) }
            RuntimeEnvironment.setQualifiers("de-w360dp-h740dp-xhdpi")
            val address = "https://ordo.example"
            document.links = mapOf(0 to listOf(box(0.1f, 0.5f, 0.6f, 0.52f) + listOf(0, address.length, address)))
            for (vault in listOf(true, false)) for ((name, show) in opened) {
                val activity = open(vault)
                waitFor("the contents") { activity.outline != null }
                val before = org.robolectric.shadows.ShadowDialog.getLatestDialog()
                show(activity)
                waitFor(name) { org.robolectric.shadows.ShadowDialog.getLatestDialog() !== before }
                val dialog = org.robolectric.shadows.ShadowDialog.getLatestDialog()
                val owner = activity.supportFragmentManager.fragments.filterIsInstance<DialogFragment>().single { it.dialog === dialog }
                assertEquals(name, owner.javaClass.simpleName)
                assertTrue(name, dialog.isShowing)
                for (window in listOf(activity.window, dialog.window!!)) {
                    val isSecure = window.attributes.flags and android.view.WindowManager.LayoutParams.FLAG_SECURE != 0
                    assertEquals("$name, vault $vault", vault, isSecure)
                }
                if (!vault) saveScreenshot(activity, "pdf-lesen-$name-${Settings.DESIGN.valueCompat}", dialog.window)
            }
        } finally {
            io.mockk.unmockkStatic(::shouldSecureViewer)
        }
    }

    @Test fun thePasswordIsSecretForEveryDocumentAndNobodyFillsItIn() {
        val activity = open()
        PdfPasswordDialogFragment.show(false, activity)
        idle()
        val fragment = activity.supportFragmentManager.fragments.single { it is PdfPasswordDialogFragment }
        assertTrue(PdfDialogSecrecy.isSecret(fragment, activity.window, isDebug = false))
        assertFalse(PdfDialogSecrecy.isSecret(GoToPageDialogFragment(), activity.window, isDebug = false))
        val edit = passwordDialog.findViewById<EditText>(R.id.passwordEdit)!!
        assertEquals(View.AUTOFILL_TYPE_NONE, edit.autofillType)
        assertFalse(edit.isSaveEnabled)
        assertEquals(android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD, edit.inputType)
        assertTrue(edit.imeOptions and android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0)
        assertTrue(edit.imeOptions and android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI != 0)
    }

    // What is confidential

    private fun state(controller: ActivityController<PdfViewerActivity>) = android.os.Bundle().also { controller.saveInstanceState(it) }

    private fun android.os.Bundle.holds(text: String): Boolean {
        val parcel = android.os.Parcel.obtain().apply { writeBundle(this@holds) }
        val bytes = parcel.marshall().also { parcel.recycle() }
        return listOf(Charsets.UTF_8, Charsets.UTF_16LE).any { text in String(bytes, it) }
    }

    @Test fun aVaultPageDialogDoesNotSaveItsNumbersOrInput() {
        val activity = open(vault = true)
        activity.goToPage(4)
        activity.findViewById<View>(R.id.toolbar).performClick()
        val dialog = activity.supportFragmentManager.findFragmentByTag("go_to_page") as GoToPageDialogFragment
        val input = dialog.requireDialog().findViewById<EditText>(R.id.nameEdit)!!
        assertEquals("4", input.text.toString())
        input.setText("123456789")
        val saved = state(controllers.last())
        assertFalse(saved.holds("123456789"))
        assertEquals(null, dialog.arguments)
        val next = recreate()
        val again = next.supportFragmentManager.findFragmentByTag("go_to_page") as GoToPageDialogFragment
        assertEquals("4", again.requireDialog().findViewById<EditText>(R.id.nameEdit)!!.text.toString())
    }

    /** The saved state goes to the system and is kept there: nothing of a PDF in the vault, and of a locked one not what it says. */
    @Test fun whatAConfidentialPdfSaysStaysInTheProcess() {
        for ((vault, password) in listOf(false to null, true to null, false to "geheim")) {
            val where = "vault $vault, password $password"
            document.password = password
            val address = "https://ordo.example/vertraulich"
            linkTo(address)
            if (password != null) {
                launchLocked()
                enter(password)
            } else open(vault)
            val activity = shown()
            activity.goToPage(2)
            activity.search("Haus am")
            activity.page().selectAll()
            waitFor("the selection") { activity.page().hasSelection }
            activity.goToPage(1)
            activity.askAbout(address)
            activity.goToPage(2)
            activity.page().selectAll()
            waitFor("the selection") { activity.page().hasSelection }
            val state = state(controllers.last())
            val isOpen = !vault && password == null
            assertEquals(where, isOpen, state.holds("Haus am"))
            assertFalse(where, state.holds("vertraulich"))
            assertEquals(where, isOpen, state.containsKey("selection"))
            assertEquals(where, !vault, state.containsKey("place"))
            // A rotation keeps everything all the same.
            val next = recreate()
            assertEquals(where, 1, next.pager.currentItem)
            assertTrue(where, next.findBar.isShown)
            assertEquals(where, "Haus am", next.findViewById<EditText>(R.id.findEdit).text.toString())
            waitFor("$where: the search") { "…" !in next.count }
            assertEquals(where, "2/5", next.count)
            waitFor("$where: the selection") { next.page().hasSelection }
            // And the end of the app only what was allowed to leave it.
            if (password == null) {
                controllers += Robolectric.buildActivity(PdfViewerActivity::class.java, next.intent).setup(state)
                val again = shown()
                assertEquals(where, if (vault) 0 else 1, again.pager.currentItem)
                assertEquals(where, isOpen, again.findBar.isShown)
            }
        }
    }

    /** The user's own file: pictures of it are the user's business. What is copied shows up nowhere by itself. */
    @Test fun aLockedPdfMayBePicturedAndItsTextIsCopiedInConfidence() {
        io.mockk.mockkStatic(::shouldSecureViewer)
        io.mockk.every { shouldSecureViewer(any(), any(), any()) } answers {
            secondArg<Iterable<String?>>().any { uri -> isVaultContentUri(uri, thirdArg()) }
        }
        try {
            document.password = "geheim"
            launchLocked()
            enter("geheim")
            val activity = shown()
            assertEquals(0, activity.window.attributes.flags and android.view.WindowManager.LayoutParams.FLAG_SECURE)
            ShadowToast.reset()
            activity.page().selectAll()
            waitFor("the selection") { activity.page().hasSelection }
            activity.page().copySelection()
            assertTrue(copied!!.description.extras.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE))
            assertFalse("Seite" in ShadowToast.getTextOfLatestToast())
        } finally {
            io.mockk.unmockkStatic(::shouldSecureViewer)
        }
    }

    /** There is no moment in which a dialog is on the screen without its flag. */
    @Test fun aDialogIsSecretBeforeItIsShown() {
        val activity = open()
        activity.window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        LookingDialog.isSecret = null
        LookingDialog().showNow(activity.supportFragmentManager, "test")
        assertEquals(true, LookingDialog.isSecret)
    }

    /** Looks at its window just before Android shows it. */
    class LookingDialog : androidx.appcompat.app.AppCompatDialogFragment() {
        override fun onStart() {
            isSecret = dialog!!.window!!.attributes.flags and android.view.WindowManager.LayoutParams.FLAG_SECURE != 0
            super.onStart()
        }
        companion object { var isSecret: Boolean? = null }
    }

    @Test fun nothingIsPrintedAboutADocumentInARelease() {
        for (file in pdfSources()) {
            val lines = file.readLines()
            assertFalse(file.path, lines.any { "printStackTrace" in it })
            // Every line of the log belongs to debug builds.
            lines.forEachIndexed { i, line ->
                if (Regex("Log\\.[iwed]\\(").containsMatchIn(line)) {
                    assertTrue("$file:${i + 1}", lines.subList((i - 2).coerceAtLeast(0), i + 1).any { "BuildConfig.DEBUG" in it })
                }
            }
        }
    }

    /** Unpacking runs code of the class that is named. */
    class Trap : java.io.Serializable {
        private fun readObject(stream: java.io.ObjectInputStream) {
            stream.defaultReadObject()
            isSprung = true
        }
        companion object { var isSprung = false }
    }

    @Test fun whatAStrangerPutsIntoTheExtrasIsNotLookedAt() {
        val extras = android.os.Bundle().apply {
            putSerializable("${application.packageName}.extra.PATH_URI_LIST", Trap())
            putString("${application.packageName}.extra.PATH_URI", "content://${application.packageName}.vault/Haus.pdf")
        }
        val parcel = android.os.Parcel.obtain().apply { writeBundle(extras); setDataPosition(0) }
        val intent = Intent(application, PdfViewerActivity::class.java).setData(Uri.parse("content://$AUTHORITY/Haus.pdf"))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).replaceExtras(parcel.readBundle(javaClass.classLoader))
        controllers += Robolectric.buildActivity(PdfViewerActivity::class.java, intent).setup()
        shown()
        assertFalse(Trap.isSprung)
        assertEquals(null, controllers.last().get().intent.extras)
    }

    @Test fun aFileThatWasOnlyLentSaysSoWhenItIsTakenBack() {
        PdfViewerScreenTest.isTakenBack = true
        try {
            val activity = launch()
            val error = activity.findViewById<TextView>(R.id.errorText)
            waitFor("the error") { error.isShown }
            assertEquals(activity.getString(R.string.pdf_viewer_no_access), error.text.toString())
        } finally {
            PdfViewerScreenTest.isTakenBack = false
        }
    }

    private fun launch() = Robolectric.buildActivity(PdfViewerActivity::class.java, Intent(application, PdfViewerActivity::class.java)
        .setData(Uri.parse("content://$AUTHORITY/Haus.pdf")).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)).setup()
        .also { controllers += it }.get()

    private fun launchLocked() {
        val before = org.robolectric.shadows.ShadowDialog.getLatestDialog()
        launch()
        waitFor("the question") { org.robolectric.shadows.ShadowDialog.getLatestDialog().let { it != null && it !== before && it.isShowing } }
    }

    // A password

    private val passwordDialog get() = org.robolectric.shadows.ShadowDialog.getLatestDialog() as androidx.appcompat.app.AlertDialog

    private fun enter(text: String) {
        val dialog = passwordDialog
        dialog.findViewById<EditText>(R.id.passwordEdit)!!.setText(text)
        dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick()
        idle()
    }

    @Test fun aPasswordRequestedInTheBackgroundWaitsForTheReturn() {
        document.password = "open"
        val release = CountDownLatch(1)
        val reading = CountDownLatch(1)
        document.beforeOpen = { reading.countDown(); release.await(10, TimeUnit.SECONDS) }
        val activity = launch()
        val controller = controllers.last()
        try {
            assertTrue(reading.await(5, TimeUnit.SECONDS))
            controller.pause().stop()
            state(controller)
            assertTrue(activity.supportFragmentManager.isStateSaved)
        } finally {
            release.countDown()
        }
        // Wait until the response was processed on the main thread while stopped.
        waitFor("the password request") { activity.waitingForPassword }
        assertEquals(null, activity.supportFragmentManager.findFragmentByTag("pdf_password"))
        controller.restart().start().resume()
        waitFor("the password dialog") { activity.supportFragmentManager.findFragmentByTag("pdf_password") != null }
        // showNow adds the fragment during resume. The queued onShow installs the OK listener afterwards.
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(passwordDialog.isShowing)
        enter("open")
        assertEquals("open", activity.memory.password)
        shown()
    }

    @Test fun aLockedDocumentAsksUntilThePasswordFitsAndKeepsItToItself() {
        document.password = "geheim"
        val controller = Robolectric.buildActivity(PdfViewerActivity::class.java, Intent(application, PdfViewerActivity::class.java)
            .setData(Uri.parse("content://$AUTHORITY/Haus.pdf")).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)).setup()
        controllers += controller
        fun field() = passwordDialog.findViewById<com.google.android.material.textfield.TextInputLayout>(R.id.passwordLayout)!!
        waitFor("the question") { org.robolectric.shadows.ShadowDialog.getLatestDialog()?.isShowing == true }
        assertEquals(null, field().error)
        val first = passwordDialog
        enter("falsch")
        waitFor("the next question") { passwordDialog !== first && passwordDialog.isShowing }
        assertEquals(controller.get().getString(R.string.pdf_viewer_password_wrong), field().error)
        enter("geheim")
        shown()
        // A rotation does not ask again, and what Android keeps does not know it.
        val state = android.os.Bundle().also { controller.saveInstanceState(it) }
        val parcel = android.os.Parcel.obtain().apply { writeBundle(state) }
        val bytes = parcel.marshall()
        for (charset in listOf(Charsets.UTF_8, Charsets.UTF_16LE)) assertFalse("geheim" in String(bytes, charset))
        recreate()
        assertFalse(passwordDialog.isShowing)
        val stored = java.io.File(application.applicationInfo.dataDir).walk().filter { it.isFile }.filter { "geheim" in it.readText() }
        assertEquals(emptyList<java.io.File>(), stored.toList())
    }

    /** The answer comes from a coroutine, which may overtake a fragment that only means to go: then nobody asked again. */
    @Test fun theQuestionIsGoneBeforeThePasswordIsTried() {
        document.password = "geheim"
        launchLocked()
        val question = controllers.last().get().supportFragmentManager.findFragmentByTag("pdf_password")!!
        val dialog = passwordDialog
        dialog.findViewById<EditText>(R.id.passwordEdit)!!.setText("falsch")
        dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick()
        // The next one can be there already.
        assertFalse(question.isAdded)
    }

    @Test fun withoutThePasswordTheScreenCloses() {
        document.password = "geheim"
        val controller = Robolectric.buildActivity(PdfViewerActivity::class.java, Intent(application, PdfViewerActivity::class.java)
            .setData(Uri.parse("content://$AUTHORITY/Haus.pdf")).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)).setup()
        controllers += controller
        waitFor("the question") { org.robolectric.shadows.ShadowDialog.getLatestDialog()?.isShowing == true }
        passwordDialog.cancel()
        idle()
        assertTrue(controller.get().isFinishing)
    }

    // Text

    @Test fun theSelectionOutlivesARotation() {
        val activity = open()
        val page = activity.page()
        val chars = texts(0)!!
        page.longPress(page.place(chars, chars.indexOf("Haus")))
        page.touch(MotionEvent.ACTION_UP, page.place(chars, chars.indexOf("Haus")))
        val range = page.selectedRange
        val next = recreate().page()
        waitFor("the selection") { next.hasSelection }
        assertEquals(range, next.selectedRange)
    }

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

    @Test fun handlesAtTheBottomPointDownToTheSelection() {
        texts = { "\n".repeat(21) + "Bottom" }
        val activity = openFlow()
        activity.flow.goTo(PdfPlace(0, 1f, 0.5f, 1f))
        settleLayout(activity)
        val page = activity.flow.findViewHolderForAdapterPosition(0)!!.itemView as PdfPageView
        page.select(21, 27)
        waitFor("the bottom row") { page.hasSelection }
        val top = fakeBox(texts(0)!!, 21)[1] * page.height
        val handles = page.systemGestureExclusionRects
        assertEquals(2, handles.size)
        assertTrue(handles.all { it.centerY() < top })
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

    // Run the text step on the same dispatcher so a ready answer never suspends the restored search.
    private fun restoreOneMatch(drawing: Boolean): TextView {
        val activity = open()
        val bar = PdfFindBarBinding.inflate(activity.layoutInflater)
        val text = PdfText.read(4, ByteBuffer.allocateDirect(PDF_TEXT_BYTES).also { fakeText("Haus", it) })
        val pages = io.mockk.mockk<PdfPages>(relaxed = true)
        io.mockk.every { pages.count } returns 1
        io.mockk.every { pages.isDrawing } returns drawing
        io.mockk.every { pages.text(0) } returns text
        val search = PdfSearch(bar, activity.lifecycleScope, pages, { 0 }, {}, {}, Dispatchers.Main.immediate)
        search.restore(PdfSearch.State("Haus", 0, 0))
        return bar.findCountText
    }

    @Test fun anImmediateAnswerAfterRotationLeavesTheFinalCount() {
        assertEquals("1/1", restoreOneMatch(drawing = false).text.toString())
    }

    @Test fun aContinuousQueueOfDrawsStillLetsTheSearchReadText() {
        val count = restoreOneMatch(drawing = true)
        assertEquals("…", count.text.toString())
        idle()
        assertEquals("1/1", count.text.toString())
    }

    private fun PdfViewerActivity.search(query: String) {
        findViewById<View>(R.id.searchButton).performClick()
        findViewById<EditText>(R.id.findEdit).setText(query)
        waitFor("the search for $query") { count.isNotEmpty() && "…" !in count }
    }

    @Test fun theArabicHarbourSearchHasOneHit() {
        RuntimeEnvironment.setQualifiers("ar-w360dp-h800dp")
        // The Cairo demo as returned by GetUnicode, each word's boxes going left to right.
        texts = { if (it == 2) "يقتلن دنع ءانيملا" else "" }
        val activity = open()
        activity.search("الميناء")
        val one = java.text.NumberFormat.getIntegerInstance().format(1)
        assertEquals("$one/$one", activity.count)
        assertEquals(2, activity.shownPage)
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

    /** Each such page starts the isolated process anew; a document can have 65,000 of them. */
    @Test fun aSearchThatOnlyEndsTheProcessGivesUpAndSaysSo() {
        val asked = java.util.Collections.synchronizedList(mutableListOf<Int>())
        // Only text requests count. Drawing page zero can call texts(0) after open() returns.
        document.textFailure = { asked += it; PDF_STOPPED }
        val activity = open()
        activity.search("Haus")
        assertEquals(activity.getString(R.string.pdf_viewer_find_gave_up), activity.count)
        assertEquals(listOf(0, 1, 2), asked.toList())
        // What was found before stays.
        texts = { "Haus" }
        document.textFailure = { if (it == 0) null else PDF_STOPPED }
        val next = open()
        next.search("Haus")
        assertEquals("1/1+\n" + next.getString(R.string.pdf_viewer_find_gave_up), next.count)
    }

    @Test fun repeatedServiceUnavailabilityEndsTheSearch() {
        val asked = java.util.Collections.synchronizedList(mutableListOf<Int>())
        document.textFailure = { asked += it; PDF_UNAVAILABLE }
        val activity = open()
        activity.search("Haus")
        assertEquals(activity.getString(R.string.pdf_viewer_find_gave_up), activity.count)
        assertEquals(listOf(0, 1, 2), asked.toList())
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

    @Test fun anotherPageShowsOnlyItsOwnMarks() {
        val activity = open()
        activity.search("Haus")
        fun firstMark(): Int {
            val page = activity.page()
            val image = Bitmap.createBitmap(page.width, page.height, Bitmap.Config.ARGB_8888)
            page.draw(Canvas(image))
            val chars = texts(activity.shownPage)!!
            val (x, y) = fakeBox(chars, chars.indexOf("Haus") + 1)
            val rect = page.displayRect
            return image.getPixel((rect.left + x * rect.width() + 1).toInt(), (rect.top + y * rect.height() + 2).toInt())
        }
        val current = firstMark()
        activity.goToPage(2)
        settleLayout(activity)
        val ordinary = firstMark()
        assertTrue(current != Color.WHITE && ordinary != Color.WHITE && ordinary != current)
    }

    @Test fun blueLettersStayLegibleInsideBothSearchMarks() {
        val chars = "Bahnsteig    Linie\n\n    1        E18\n\n    2        E18"
        texts = { if (it == 0) chars else "" }
        ink = 0xff0055af.toInt()
        val failures = mutableListOf<String>()
        for (dark in listOf(false, true)) {
            val theme = if (dark) "night" else "notnight"
            RuntimeEnvironment.setQualifiers("de-w412dp-h915dp-port-$theme-xxhdpi")
            Settings.PDF_DARK_PAGES.putValue(dark)
            val activity = open()
            activity.page()
            activity.search("E18")
            settleLayout(activity)
            assertEquals("1/2", activity.count)
            val page = activity.page()
            val image = Bitmap.createBitmap(page.width, page.height, Bitmap.Config.ARGB_8888)
            page.draw(Canvas(image))
            val name = "C-" + Settings.DESIGN.valueCompat + "-$theme"
            saveScreenshot(activity, name)
            for (current in listOf(true, false)) {
                val start = if (current) chars.indexOf("E18") else chars.lastIndexOf("E18")
                val (center, y) = page.place(chars, start + 1)
                val x = center.toInt()
                val top = page.on(0f, fakeBox(chars, start)[1]).second.toInt()
                val paper = image.getPixel(x, top - 12)
                val fill = image.getPixel(x, top + 3)
                assertTrue(fill != paper)
                // Measure the solid stroke of each glyph against the fill, away from the frame.
                val letters = (start..start + 2).map { i ->
                    val (l, _, r, _) = fakeBox(chars, i)
                    val left = page.on(l, 0f).first.toInt()
                    val right = page.on(r, 0f).first.toInt()
                    (left + 2 until right - 2).maxOf { col ->
                        (y.toInt() - 6..y.toInt() + 6).maxOf { row ->
                            ColorUtils.calculateContrast(image.getPixel(col, row), fill)
                        }
                    }
                }
                val edge = (top - 10 until top - 1).maxOf {
                    ColorUtils.calculateContrast(image.getPixel(x, it), paper)
                }
                val result = "$name current=$current letters=$letters frame=$edge"
                println(result)
                if (letters.any { it < 4.5 } || (if (current) edge < 3.0 else edge != 1.0)) failures += result
            }
            controllers.removeAt(controllers.lastIndex).pause().stop().destroy()
        }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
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
