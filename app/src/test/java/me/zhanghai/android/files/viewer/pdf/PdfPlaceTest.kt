/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.pdf

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Looper
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.Toolbar
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.children
import androidx.core.view.descendants
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import com.github.chrisbanes.photoview.PhotoView
import com.google.android.material.button.MaterialButton
import com.google.android.material.snackbar.Snackbar
import com.google.android.material.textfield.TextInputLayout
import io.mockk.every
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import java.io.File
import java.net.URI
import java.time.Duration
import java8.nio.file.Paths
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.defaultSharedPreferences
import me.zhanghai.android.files.file.AppPrivateStorage
import me.zhanghai.android.files.filelist.FileListOrigin
import me.zhanghai.android.files.player.pathUriExists
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.testing.busyWorkers
import me.zhanghai.android.files.testing.layoutProblems
import me.zhanghai.android.files.testing.saveScreenshot
import me.zhanghai.android.files.testing.settleLayout
import me.zhanghai.android.files.testing.useRobolectricApplication
import me.zhanghai.android.files.theme.night.NightModeHelper
import me.zhanghai.android.files.util.extraPath
import me.zhanghai.android.files.util.getColorByAttr
import me.zhanghai.android.files.util.valueCompat
import me.zhanghai.android.files.viewer.video.VideoResumeStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

/** Where one is in a PDF: the page line, the dialog behind it that goes to a page, and rotation, and dark pages (#584). Ordo's own
 * start also remembers the page; nothing else may leave one behind. */
@RunWith(RobolectricTestRunner::class)
open class PdfPlaceTest {
    @get:Rule
    val temp = TemporaryFolder()

    private var pageCount = 120
    private val controllers = mutableListOf<ActivityController<PdfViewerActivity>>()

    @Before
    fun setUp() {
        useFakePdfService { pageCount }
        useRobolectricApplication()
        NightModeHelper.initialize(RuntimeEnvironment.getApplication())
        Robolectric.setupContentProvider(PdfViewerScreenTest.DocumentProvider::class.java, AUTHORITY)
        PdfViewerScreenTest.document = temp.newFile("Roman.pdf")
        Settings.DESIGN.putValue("classic")
        Settings.PDF_CONTINUOUS.putValue(false)
        Settings.PDF_DARK_PAGES.putValue(false)
        // A path asks through native Linux calls, which a test does not have.
        mockkStatic(::pathUriExists)
        every { pathUriExists(any()) } answers { File(URI(firstArg<String>())).exists() }
    }

    @After
    fun tearDown() {
        resetFakePdfService()
        unmockkStatic(::pathUriExists)
        controllers.forEach { runCatching { it.pause().stop().destroy() } }
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))

    private fun waitFor(what: String, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 20_000
        while (!condition()) {
            check(System.currentTimeMillis() < end) { "timed out: $what\n${busyWorkers()}" }
            idle()
            Thread.sleep(5)
        }
    }

    private fun viewer(change: Intent.() -> Unit = {}): ActivityController<PdfViewerActivity> {
        val intent = Intent(RuntimeEnvironment.getApplication(), PdfViewerActivity::class.java)
            .setData(Uri.parse("content://$AUTHORITY/${file.name}")).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            .apply(change)
        return Robolectric.buildActivity(PdfViewerActivity::class.java, intent).also { controllers += it }
    }

    protected fun open(change: Intent.() -> Unit = {}): PdfViewerActivity =
        viewer(change).setup().get().also { it.waitForPages() }


    private fun PdfViewerActivity.waitForPages() = waitFor("the pages") { toolbar.subtitle != null }

    private val PdfViewerActivity.toolbar: Toolbar get() = findViewById(R.id.toolbar)

    /** What the page line says, without the word for "page": "7 of 120" is 7 to 120. */
    private fun PdfViewerActivity.pageLine(): Pair<Int, Int> {
        idle()
        assertEquals("line and page differ", findViewById<ViewPager2>(R.id.viewPager).currentItem + 1,
            toolbar.subtitle.numbers().first())
        return toolbar.subtitle.numbers().let { it[0] to it[1] }
    }

    private fun CharSequence.numbers() = Regex("\\d+").findAll(this).map { it.value.toInt() }.toList()

    private fun PdfViewerActivity.askForPage(): AlertDialog {
        toolbar.performClick()
        idle()
        return dialog()
    }

    private fun dialog() = ShadowDialog.getLatestDialog() as AlertDialog

    private val AlertDialog.field: EditText get() = findViewById(R.id.nameEdit)!!
    private val AlertDialog.box: TextInputLayout get() = findViewById(R.id.nameLayout)!!

    private fun AlertDialog.enter(text: String) {
        field.setText(text)
        field.onEditorAction(EditorInfo.IME_ACTION_DONE)
        idle()
    }

    @Test
    fun thePageLineOpensAFieldForANumberAndEnterGoesThere() {
        val activity = open()
        assertEquals(1 to 120, activity.pageLine())

        val dialog = activity.askForPage()
        assertEquals("1", dialog.field.text.toString())
        assertEquals(InputType.TYPE_CLASS_NUMBER, dialog.field.inputType)
        assertEquals(listOf(120), dialog.box.suffixText!!.numbers())
        assertFalse("the field has no label", dialog.box.hint.isNullOrEmpty())
        assertEquals(
            "the keyboard stays closed", WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE,
            dialog.window!!.attributes.softInputMode and WindowManager.LayoutParams.SOFT_INPUT_MASK_STATE
        )
        dialog.enter("57")

        assertFalse(dialog.isShowing)
        assertEquals(57 to 120, activity.pageLine())
        // The next time it starts from there, and OK does the same as Enter.
        val next = activity.askForPage()
        assertEquals("57", next.field.text.toString())
        next.field.setText("120")
        next.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        assertEquals(120 to 120, activity.pageLine())
    }

    @Test
    fun aNumberThatIsNoPageIsExplainedAndNothingMoves() {
        val activity = open()
        val dialog = activity.askForPage()
        for (wrong in listOf("", "0", "121", "99999999999999999999")) {
            dialog.enter(wrong)
            assertTrue("\"$wrong\" closed the dialog", dialog.isShowing)
            assertEquals("\"$wrong\"", listOf(1, 120), dialog.box.error!!.numbers())
            // The explanation goes with the next digit.
            dialog.field.setText("5")
            assertNull(dialog.box.error)
        }
        assertEquals(1 to 120, activity.pageLine())
    }

    /** Enter as a key (a real keyboard, adb), the keyboard's own OK, and the button: the next digits replace the number. */
    @Test
    fun afterARefusedNumberTheFieldIsReadyForTheNextOne() {
        val activity = open()
        val ways = listOf<AlertDialog.() -> Unit>(
            {
                dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
                dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
            },
            { field.onEditorAction(EditorInfo.IME_ACTION_DONE) },
            { getButton(AlertDialog.BUTTON_POSITIVE).apply { requestFocus() }.performClick() }
        )
        for ((index, confirm) in ways.withIndex()) {
            val dialog = activity.askForPage()
            dialog.field.setText("999")
            dialog.confirm()
            idle()
            assertTrue("way $index", dialog.isShowing && dialog.box.error != null)
            assertEquals("way $index", dialog.field, dialog.currentFocus)
            assertEquals("way $index", 0 to 3, dialog.field.run { selectionStart to selectionEnd })
            assertEquals("way $index", InputType.TYPE_CLASS_NUMBER, dialog.field.inputType)

            val page = 10 + index
            dialog.field.run { text.replace(selectionStart, selectionEnd, "$page") }
            dialog.confirm()
            idle()
            assertFalse("way $index", dialog.isShowing)
            assertEquals(page to 120, activity.pageLine())
        }
    }

    @Test
    fun afterARotationTheDialogStillGoesToThePageAndThePageStays() {
        open().askForPage().field.setText("44")
        controllers.single().recreate()
        val activity = controllers.single().get()
        idle()

        assertEquals("44", dialog().field.text.toString())
        dialog().enter("44")
        activity.waitForPages()
        assertEquals(44 to 120, activity.pageLine())

        controllers.single().recreate()
        controllers.single().get().waitForPages()
        assertEquals(44 to 120, controllers.single().get().pageLine())
    }

    @Test
    fun aSecondTapDoesNotOpenASecondDialog() {
        val activity = open()
        val dialog = activity.askForPage()
        assertEquals(dialog, activity.askForPage())
    }

    /** The bar speaks its action, and the whole of it takes the finger: a line of text is too thin for one. */
    @Test
    @Config(qualifiers = "w360dp-h740dp")
    fun thePageLineIsATargetForFingersAndTalkBack() {
        val activity = open()
        val bar = activity.toolbar
        assertTrue("${bar.height} px", bar.height >= 48 * activity.resources.displayMetrics.density)
        val action = bar.createAccessibilityNodeInfo().actionList
            .single { it.id == AccessibilityNodeInfo.ACTION_CLICK }
        assertEquals(activity.getString(R.string.pdf_viewer_go_to_page), action.label)
        val line = (0 until bar.childCount).map(bar::getChildAt).filterIsInstance<TextView>()
            .single { it.contentDescription == bar.subtitle }
        if (!Settings.isNewDesign) assertTrue("no arrow", line.compoundDrawablesRelative[2] != null)
        assertTrue(line.visibility == View.VISIBLE)
    }

    @Test
    fun aPdfOfOnePageHasNowhereToGo() {
        pageCount = 1
        val activity = open()
        assertEquals(1 to 1, activity.pageLine())
        assertFalse(activity.toolbar.isClickable)
    }

    private val file get() = PdfViewerScreenTest.document
    private val pages get() = RuntimeEnvironment.getApplication().getSharedPreferences("pdf_pages", Context.MODE_PRIVATE)

    /** As the file list opens it: stamped, with the path beside the provider's URI. */
    private fun openOwn(path: File = file) = open {
        extraPath = Paths.get(path.path)
        FileListOrigin.stamp(this)
    }

    /** Leaves the screen; what is written then is written on the store thread. */
    private fun leave() {
        controllers.removeAt(controllers.lastIndex).pause().stop().destroy()
        PdfPageStore.drain()
        idle()
    }

    private fun PdfViewerActivity.notice(): Snackbar.SnackbarLayout? {
        idle()
        fun find(view: View): Snackbar.SnackbarLayout? = view as? Snackbar.SnackbarLayout
            ?: (view as? ViewGroup)?.children?.firstNotNullOfOrNull(::find)
        return find(window.decorView)
    }

    private fun readTo(page: Int) {
        openOwn().askForPage().enter("$page")
        leave()
    }

    @Test
    fun aPdfOpensWhereItWasLeftAndSaysSoWithAWayBack() {
        readTo(57)
        val activity = openOwn()
        assertEquals(57 to 120, activity.pageLine())
        val notice = activity.notice()!!
        assertEquals(
            listOf(57), notice.findViewById<TextView>(com.google.android.material.R.id.snackbar_text).text.numbers()
        )

        notice.findViewById<View>(com.google.android.material.R.id.snackbar_action).performClick()
        assertEquals(1 to 120, activity.pageLine())
        leave()
        // Left at its beginning: nothing to go on with.
        assertEquals(emptyMap<String, Any>(), pages.all)
        val again = openOwn()
        assertEquals(1 to 120, again.pageLine())
        assertNull(again.notice())
    }

    @Test
    fun aRotationNeitherAsksTheStoreNorSaysItAgain() {
        readTo(57)
        openOwn().askForPage().enter("60")
        // A different stored page: without the STATE_PAGES_SHOWN guard the activity would jump here and say so.
        val path = file.toURI().toString().replace("file:/", "file:///")
        pages.edit().putString(path, VideoResumeStore.encode(9, 1L)).commit()
        controllers.single().recreate()
        val activity = controllers.single().get()
        activity.waitForPages()
        assertEquals(60 to 120, activity.pageLine())
        assertNull(activity.notice())
    }

    /** A second recreation while the pages are not there yet must keep STATE_PAGES_SHOWN, not ask the store again. */
    @Test
    fun aSecondRecreationBeforeThePagesAreThereNeitherAsksNorSaysItAgain() {
        readTo(57)
        openOwn().askForPage().enter("60")
        val path = file.toURI().toString().replace("file:/", "file:///")
        pages.edit().putString(path, VideoResumeStore.encode(9, 1L)).commit()
        // First recreation saves STATE_PAGES_SHOWN; clear the in-memory pages before the next save so a buggy
        // onSaveInstanceState would write false.
        controllers.single().recreate()
        val mid = controllers.single().get()
        mid.javaClass.getDeclaredField("pages").apply { isAccessible = true }.set(mid, null)
        mid.javaClass.getDeclaredField("pagesShown").apply { isAccessible = true }.setBoolean(mid, true)
        controllers.single().recreate()
        val activity = controllers.single().get()
        activity.waitForPages()
        assertEquals(60 to 120, activity.pageLine())
        assertNull(activity.notice())
    }

    @Test
    fun aPdfThatBecameShorterStartsAtItsFirstPage() {
        readTo(57)
        pageCount = 56
        val activity = openOwn()
        assertEquals(1 to 56, activity.pageLine())
        assertNull(activity.notice())
        // Its last page is still one.
        activity.askForPage().enter("56")
        leave()
        assertEquals(56 to 56, openOwn().pageLine())
    }

    @Test
    fun aFileThatIsGoneIsForgotten() {
        readTo(57)
        assertEquals(1, pages.all.size)
        file.delete()
        val intent = Intent(RuntimeEnvironment.getApplication(), PdfViewerActivity::class.java)
            .setData(Uri.parse("content://$AUTHORITY/missing.pdf"))
        intent.extraPath = Paths.get(file.path)
        FileListOrigin.stamp(intent)
        controllers += Robolectric.buildActivity(PdfViewerActivity::class.java, intent).setup()
        waitFor("the page to go") { pages.all.isEmpty() }
    }

    /** Another app's document, one that only claims a path, an entry of Ordo's open_cache, and one of the vault. */
    @Test
    fun whatIsNotAFileOfTheListLeavesNothing() {
        Robolectric.setupContentProvider(PdfViewerScreenTest.DocumentProvider::class.java, VAULT)
        val openCache = File(AppPrivateStorage.openCache(RuntimeEnvironment.getApplication()))
        val entry = File(File(openCache, "open-1234").also { it.mkdirs() }, "geheim.pdf").apply { writeText("") }
        val starts = listOf<() -> PdfViewerActivity>(
            { open() },
            { open { extraPath = Paths.get(file.path) } },
            { openOwn(entry) },
            { open { data = Uri.parse("content://$VAULT/Roman.pdf"); FileListOrigin.stamp(this) } },
            {
                open {
                    data = Uri.parse("content://$VAULT/Roman.pdf")
                    extraPath = Paths.get(file.path)
                    FileListOrigin.stamp(this)
                }
            }
        )
        for ((index, start) in starts.withIndex()) {
            start().askForPage().enter("57")
            leave()
            assertEquals("start $index", emptyMap<String, Any>(), pages.all)
        }
    }

    /** A user folder named open_cache is not Ordo's archive cache: its page is remembered. */
    @Test
    fun aUserFolderNamedOpenCacheStillRemembersItsPage() {
        val user = File(temp.newFolder("open_cache"), "book.pdf").apply { writeText("") }
        PdfViewerScreenTest.document = user
        openOwn(user).askForPage().enter("20")
        leave()
        assertEquals(20 to 120, openOwn(user).pageLine())
    }

    @Test
    fun afterStateIsSavedThePageDialogDoesNotOpen() {
        val activity = open()
        controllers.single().pause().saveInstanceState(android.os.Bundle())
        idle()
        assertTrue(activity.supportFragmentManager.isStateSaved)
        GoToPageDialogFragment.show(1, 120, activity)
        idle()
        assertNull(activity.supportFragmentManager.findFragmentByTag("go_to_page"))
        assertTrue(ShadowDialog.getLatestDialog()?.isShowing != true)
    }

    @Test
    fun aLaterStopWinsOverAnEarlierOneAndAReadWaits() {
        val path = file.toURI().toString().replace("file:/", "file:///")
        val store = PdfPageStore(RuntimeEnvironment.getApplication())
        store.scheduleSave(path, 56)
        store.scheduleSave(path, 0)
        assertNull(store.read(path))
        store.scheduleSave(path, 56)
        assertEquals(56, store.read(path))
    }

    private val PdfViewerActivity.darkButton: MaterialButton get() = findViewById(R.id.darkButton)

    /** The colour a white page has on the screen, and the one around it. */
    private fun PdfViewerActivity.white(page: Int): Pair<Int, Int> =
        shown(page, Color.WHITE) to (findViewById<View>(R.id.viewPager).background as ColorDrawable).color

    /** What is around the pages as long as they are light. */
    protected open fun PdfViewerActivity.ground() = 0xFF5F6368.toInt()

    /** What [color] on a page is on the screen. */
    private fun PdfViewerActivity.shown(page: Int, color: Int): Int {
        idle()
        val pager = findViewById<ViewPager2>(R.id.viewPager)
        val view = (pager.getChildAt(0) as RecyclerView).findViewHolderForAdapterPosition(page - 1)!!.itemView as PhotoView
        view.setImageBitmap(Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888).apply { eraseColor(color) })
        val screen = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(screen))
        return screen.getPixel(view.width / 2, view.height / 2)
    }

    /** Light and dark change places, the hue stays, and what could be read on white can be read on black. */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun darkPagesKeepTheirHueAndCanBeRead() {
        Settings.PDF_DARK_PAGES.putValue(true)
        val activity = open()
        assertEquals(Color.BLACK, activity.shown(1, Color.WHITE))
        assertEquals(Color.WHITE, activity.shown(1, Color.BLACK))
        // Colour on the page to colour on the screen; the plain inversion made yellow of blue and cyan of red.
        val colors = mapOf(
            "0000FF" to "DADAFF", "1155CC" to "72B6FF", "FF0000" to "FF9292", "C00000" to "FFADAD", "00FF00" to "009100",
            "006400" to "70D470", "808080" to "7F7F7F"
        )
        for ((page, screen) in colors) {
            val before = Color.parseColor("#$page")
            val after = activity.shown(1, before)
            val expected = Color.parseColor("#$screen")
            for (part in listOf<(Int) -> Int>(Color::red, Color::green, Color::blue)) {
                assertEquals("#$page is #${"%06X".format(after and 0xFFFFFF)}", part(expected).toFloat(), part(after).toFloat(), 2f)
            }
            val (hue, newHue) = listOf(before, after).map { FloatArray(3).also { hsv -> Color.colorToHSV(it, hsv) }[0] }
            assertEquals("hue of #$page", hue, newHue, 10f)
            val contrast = ColorUtils.calculateContrast(after, Color.BLACK)
            assertTrue("#$page has $contrast on black", contrast >= 4.5)
        }
        // Black text on a yellow marker.
        assertTrue(ColorUtils.calculateContrast(Color.WHITE, activity.shown(1, Color.YELLOW)) >= 4.5)
    }

    /** One choice for all PDFs, off until it is made, also with a dark app. */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w360dp-h740dp-night-xhdpi")
    fun theSwitchTurnsThePagesDarkForAllPdfs() {
        val activity = open()
        val light = Color.WHITE to activity.ground()
        val dark = Color.BLACK to 0xFF202124.toInt()
        val button = activity.darkButton
        assertTrue(button.isShown)
        assertEquals("Dark", button.text.toString())
        assertEquals("Dark pages", button.contentDescription)
        assertTrue(minOf(button.width, button.height) >= 48 * activity.resources.displayMetrics.density)
        assertEquals(light, activity.white(1))
        assertFalse(button.isChecked)
        assertEquals("Off", ViewCompat.getStateDescription(button))

        button.performClick()
        assertEquals(dark, activity.white(1))
        assertTrue(button.isChecked)
        assertEquals("On", ViewCompat.getStateDescription(button))
        // Right after the switch: it must not have opened the page dialog (checking after askForPage would hide that).
        assertTrue(ShadowDialog.getLatestDialog()?.isShowing != true)
        activity.askForPage().enter("57")
        assertEquals("a page made afterwards", dark, activity.white(57))

        leave()
        val next = openOwn()
        assertEquals(dark, next.white(1))
        next.darkButton.performClick()
        assertEquals(light, next.white(1))
    }

    /** The setting is all that is kept: no word about the document, above all not about one of the vault. */
    @Test
    fun theSwitchLeavesNothingAboutThePdf() {
        Robolectric.setupContentProvider(PdfViewerScreenTest.DocumentProvider::class.java, VAULT)
        val folder = File(RuntimeEnvironment.getApplication().applicationInfo.dataDir, "shared_prefs")
        open { data = Uri.parse("content://$VAULT/Roman.pdf"); FileListOrigin.stamp(this) }.darkButton.performClick()
        leave()
        assertEquals(true, Settings.PDF_DARK_PAGES.valueCompat)
        assertEquals(true, defaultSharedPreferences.all["key_pdf_dark_pages"])
        val stored = defaultSharedPreferences.all.toString() + pages.all +
            folder.listFiles().orEmpty().joinToString { it.name + it.readText() }
        assertFalse(stored, "Roman" in stored)
    }

    @Test
    fun aFastOpenKeepsTheFileNameWhenAndroidSetsTheWindowTitle() {
        val controller = viewer().create().start()
        val activity = controller.get()
        activity.waitForPages()
        assertEquals(file.name, activity.toolbar.title.toString())
        controller.postCreate(null).resume().visible()
        assertEquals(file.name, activity.toolbar.title.toString())
    }

    private fun Toolbar.titleAndPage(): Pair<TextView, TextView> {
        val lines = children.filterIsInstance<TextView>().toList()
        val name = lines.single { it.text == title }
        return name to lines.single { it !== name }
    }

    /** A15: the last number wrapped on its own. Only the file name may be shortened. */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun thePageLineStaysWholeBesideTheSwitch() {
        RuntimeEnvironment.setQualifiers("de-w360dp-h780dp-xxhdpi")
        RuntimeEnvironment.setFontScale(1f)
        pageCount = 15
        PdfViewerScreenTest.document = temp.newFile("arxiv-attention-is-all-you-need-2017-extended-technical-report.pdf")
        val phone = open()
        settleLayout(phone)
        val bar = phone.toolbar
        val (title, page) = bar.titleAndPage()
        assertEquals(file.name, title.text.toString())
        assertEquals(1, title.layout.lineCount)
        assertTrue("long file name", title.layout.getEllipsisCount(0) > 0)
        assertTrue("file name before the buttons", title.right <=
            if (Settings.isNewDesign) page.left else (phone.darkButton.parent as ViewGroup).left)
        assertEquals(if (Settings.isNewDesign) "1/15" else "Seite 1 von 15", page.text.toString())
        assertEquals(1, page.layout.lineCount)
        assertEquals(0, page.layout.getEllipsisCount(0))
        assertEquals("height with a title and page line", bar.minimumHeight, bar.height)
        leave()

        pageCount = 120
        for (language in listOf("de", "ru")) for (scale in listOf(1f, 1.3f, 2f)) {
            RuntimeEnvironment.setQualifiers("$language-w360dp-h740dp-xhdpi")
            RuntimeEnvironment.setFontScale(scale)
            val activity = open()
            activity.goToPage(120)
            settleLayout(activity)
            val where = "$language, font $scale"
            val (name, line) = activity.toolbar.titleAndPage()
            assertEquals(where, 1, name.layout.lineCount)
            assertEquals(where, listOf(120, 120), line.text.numbers())
            assertEquals(where, activity.getString(R.string.pdf_viewer_page_format, 120, 120), line.contentDescription)
            assertEquals(where, 1, line.layout.lineCount)
            assertEquals(where, 0, line.layout.getEllipsisCount(0))
            assertTrue(where, line.bottom <= activity.toolbar.height)
            val button = activity.darkButton
            assertEquals(where, !Settings.isNewDesign && scale > 1.3f, button.text.isEmpty())
            val search = activity.findViewById<MaterialButton>(R.id.searchButton)
            assertEquals(where, !Settings.isNewDesign && scale > 1.3f, search.text.isEmpty())
            // Then the menu has it.
            assertEquals(where, Settings.isNewDesign || scale <= 1.3f, search.isShown)
            assertEquals(where, !Settings.isNewDesign && scale > 1.3f, !search.isShown)
            assertEquals(where, activity.getString(R.string.pdf_viewer_dark_pages), button.contentDescription)
            assertEquals(where, "", layoutProblems(button.parent as ViewGroup).joinToString("\n"))
            for (action in listOf(button, search)) if (action.isShown) {
                assertTrue(where, minOf(action.width, action.height) >= 48 * activity.resources.displayMetrics.density)
            }
            saveScreenshot(activity, "pdf-${Settings.DESIGN.valueCompat}-$language-$scale")
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun bothPageNumbersFitEvenAtThePageLimit() {
        pageCount = PDF_MAX_PAGES
        RuntimeEnvironment.setQualifiers("ru-w360dp-h740dp-xhdpi")
        for (scale in listOf(1f, 1.3f, 2f)) {
            RuntimeEnvironment.setFontScale(scale)
            val activity = open()
            activity.goToPage(pageCount)
            settleLayout(activity)
            val line = activity.toolbar.titleAndPage().second
            assertEquals(listOf(pageCount, pageCount), line.text.numbers())
            assertEquals(1, line.layout.lineCount)
            assertEquals("font $scale, ${line.text} in ${line.width} px", 0, line.layout.getEllipsisCount(0))
            leave()
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun toolLabelsFitAndStayCentred() {
        val languages = listOf("de", "en", "es", "fr", "pt", "in", "ru", "ja", "bn", "hi", "zh-rCN", "zh-rTW")
        pageCount = 35
        PdfViewerScreenTest.document = temp.newFile("Igelcheck2A-Jahresbericht-der-Pflegestation-Stand-201401.pdf")
        for (locale in languages) for (width in listOf(360, 412)) for (night in listOf("night", "notnight")) {
            val where = "$locale-w${width}dp-h780dp-port-$night-xhdpi"
            RuntimeEnvironment.setQualifiers(where)
            RuntimeEnvironment.setFontScale(1.3f)
            val activity = open()
            settleLayout(activity)
            val d = activity.resources.displayMetrics.density
            val bar = activity.toolbar
            val (title, status) = bar.titleAndPage()
            assertEquals(where, 1, title.layout.lineCount)
            assertEquals(where, file.name, title.text.toString())
            assertEquals(where, 0, status.layout.getEllipsisCount(0))
            val strip = activity.darkButton.parent as ViewGroup
            val buttons = strip.children.filterIsInstance<MaterialButton>().filter { it.isShown }.toList()
            assertEquals(where, if (Settings.isNewDesign) 4 else 2, buttons.size)
            for (button in buttons) {
                val label = "$where ${button.text}"
                assertTrue(label, button.text.isNotBlank())
                assertEquals(label, 1, button.layout.lineCount)
                assertEquals(label, 0, button.layout.getEllipsisCount(0))
                assertTrue(label, button.layout.getLineWidth(0) <= button.width + 1)
                assertTrue(label, minOf(button.width, button.height) >= d * 48)
            }
            if (Settings.isNewDesign) {
                assertEquals(where, file.name, title.contentDescription)
                assertEquals(where, 48f, (bar.height - bar.paddingTop) / d, 1f)
                assertTrue(where, title.right <= status.left)
                assertTrue(where, strip.width <= 480 * d)
                assertTrue(where, buttons.maxOf { it.width } - buttons.minOf { it.width } <= 1)
                assertTrue(where, buttons.maxOf { it.baseline } - buttons.minOf { it.baseline } <= d)
                for (button in buttons) {
                    val middle = button.totalPaddingLeft + (button.layout.getLineLeft(0) + button.layout.getLineRight(0)) / 2
                    assertEquals("$where ${button.text}", button.width / 2f, middle, d)
                    assertTrue(button.icon != null)
                }
                if (locale == "de") saveScreenshot(activity, "kopf-$width-$night-1.3")
            }
            leave()
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun readingToolsAndMenu() {
        for (night in listOf("notnight", "night")) {
            RuntimeEnvironment.setQualifiers("de-w360dp-h780dp-port-$night-xhdpi")
            Settings.PDF_DARK_PAGES.putValue(night == "night")
            captureReader(night)
            leave()
        }
    }

    private fun captureReader(night: String) {
        useFakePdfService(picture = { samplePage(0, "Ratgeber") }) { pageCount }
        Settings.MOTION.putValue("off")
        PdfViewerScreenTest.document = File(temp.newFolder(), "Igelcheck2A-Stand-201401.pdf").apply { createNewFile() }
        pageCount = 35
        val activity = openOwn()
        activity.goToPage(22)
        settleLayout(activity)
        val design = "${Settings.DESIGN.valueCompat}-$night"
        waitFor("typeset page") {
            (activity.findViewById<ViewPager2>(R.id.viewPager).getChildAt(0) as RecyclerView)
                .findViewHolderForAdapterPosition(21)?.let { (it.itemView as PhotoView).drawable != null } == true
        }
        settleLayout(activity)
        saveScreenshot(activity, "leser-$design")
        if (Settings.isNewDesign) activity.findViewById<View>(R.id.pdfMoreButton).performClick()
        else activity.toolbar.menu.performIdentifierAction(R.id.pdf_more, 0)
        waitFor("more") { ShadowDialog.getLatestDialog()?.isShowing == true }
        val more = ShadowDialog.getLatestDialog()
        idle()
        saveScreenshot(activity, "mehr-$design", more.window)
        val labels = (more.window!!.decorView as ViewGroup).descendants.filterIsInstance<TextView>().toList()
        assertTrue(labels.any { it.text == activity.getString(R.string.pdf_tool_light) })
        for (text in labels.filter { it.isShown && it.text.isNotEmpty() }) {
            val rect = android.graphics.Rect()
            assertTrue("$design: ${text.text} outside the sheet", text.getLocalVisibleRect(rect) && rect.height() == text.height)
        }
        val label = labels.first { it.text == activity.getString(R.string.pdf_tool_continuous) }
        generateSequence<View>(label) { it.parent as? View }.first { it.isClickable }.performClick()
        idle()
        assertTrue(Settings.PDF_CONTINUOUS.valueCompat)
        Settings.PDF_CONTINUOUS.putValue(false)
    }

    /** Sign and label were dark on a dark bar, as seen in a picture of it. */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun theSwitchCanBeReadOnEveryBarOnAndOff() {
        for (theme in listOf("notnight", "night")) for (dark in listOf(false, true)) {
            RuntimeEnvironment.setQualifiers("w360dp-h740dp-$theme-xhdpi")
            Settings.PDF_DARK_PAGES.putValue(dark)
            val activity = open()
            settleLayout(activity)
            val button = activity.darkButton
            button.jumpDrawablesToCurrentState()
            saveScreenshot(activity, "pdf-${Settings.DESIGN.valueCompat}-$theme-$dark")
            val screen = activity.window.decorView
                .let { Bitmap.createBitmap(it.width, it.height, Bitmap.Config.ARGB_8888).apply { it.draw(Canvas(this)) } }
            val behind = ColorUtils.compositeColors(
                button.backgroundTintList!!.getColorForState(button.drawableState, 0), screen.getPixel(2, 2)
            )
            for ((name, color) in listOf(
                "label" to button.currentTextColor, "sign" to button.iconTint.getColorForState(button.drawableState, 0)
            )) {
                val contrast = ColorUtils.calculateContrast(ColorUtils.compositeColors(color, behind), behind)
                assertTrue("$theme, dark pages $dark: $name has $contrast", contrast >= 4.5)
            }
        }
    }

    @Test
    fun onlyTheNewestPlacesStay() {
        val store = PdfPageStore(RuntimeEnvironment.getApplication())
        val files = (0..300).map { temp.newFile("$it.pdf").toURI().toString().replace("file:/", "file:///") }
        files.forEachIndexed { index, file -> store.save(file, 5, nowMs = 1_000L + index) }
        assertEquals(300, pages.all.size)
        assertNull(store.read(files[0]))
        assertEquals(5, store.read(files[1]))
        // One that is there already pushes nobody out, and is the newest now.
        store.save(files[1], 6, nowMs = 9_000L)
        assertEquals(300, pages.all.size)
        assertEquals(6, store.read(files[1]))
        pages.edit().putString(files[1], "no page").commit()
        assertNull(store.read(files[1]))
    }

    companion object {
        private val VAULT get() = RuntimeEnvironment.getApplication().packageName + ".vault"
        private const val AUTHORITY = "test.documents"
    }
}

/** The same in the new design, with the name and page side by side and tools below the paper. */
class PdfPlaceNewDesignTest : PdfPlaceTest() {
    @Before
    fun chooseDesign() = Settings.DESIGN.putValue("golden")

    @After
    fun resetDesign() = Settings.DESIGN.putValue("classic")

    @Test
    fun searchKeyboardHidesOnlyTheBottomBar() {
        val activity = open()
        val more = activity.findViewById<View>(R.id.pdfMoreButton)
        activity.findViewById<View>(R.id.searchButton).performClick()
        val field = activity.findViewById<EditText>(R.id.findEdit)
        fun keyboard(shown: Boolean) {
            ViewCompat.dispatchApplyWindowInsets(activity.findViewById<View>(R.id.bars).parent as View, WindowInsetsCompat.Builder()
                .setVisible(WindowInsetsCompat.Type.ime(), shown).build())
            assertEquals(!shown, more.isShown)
            assertTrue(field.isShown)
        }
        keyboard(true)
        field.setText("Ordo")
        field.onEditorAction(EditorInfo.IME_ACTION_SEARCH)
        keyboard(false)
        assertEquals("Ordo", field.text.toString())
    }

    override fun PdfViewerActivity.ground() = getColorByAttr(android.R.attr.colorBackground)
}
