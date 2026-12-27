/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.pdf

import android.content.Intent
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.text.InputType
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.Toolbar
import androidx.viewpager2.widget.ViewPager2
import com.google.android.material.textfield.TextInputLayout
import java.time.Duration
import me.zhanghai.android.files.R
import me.zhanghai.android.files.testing.busyWorkers
import me.zhanghai.android.files.testing.useRobolectricApplication
import me.zhanghai.android.files.theme.night.NightModeHelper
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
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowDialog

/** Where one is in a PDF: the page line, the dialog behind it that goes to a page, and rotation (#584). */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [PdfPlaceTest.EmptyPdf::class])
class PdfPlaceTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val controllers = mutableListOf<ActivityController<PdfViewerActivity>>()

    @Before
    fun setUp() {
        useRobolectricApplication()
        NightModeHelper.initialize(RuntimeEnvironment.getApplication())
        Robolectric.setupContentProvider(PdfViewerScreenTest.DocumentProvider::class.java, AUTHORITY)
        PdfViewerScreenTest.document = temp.newFile("Roman.pdf")
        pageCount = 120
    }

    @After
    fun tearDown() {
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

    private fun open(): PdfViewerActivity {
        val intent = Intent(RuntimeEnvironment.getApplication(), PdfViewerActivity::class.java)
            .setData(Uri.parse("content://$AUTHORITY/Roman.pdf")).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val controller = Robolectric.buildActivity(PdfViewerActivity::class.java, intent).setup()
        controllers += controller
        return controller.get().also { it.waitForPages() }
    }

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
            .single { it.text.toString() == bar.subtitle.toString() }
        assertTrue("no arrow", line.compoundDrawablesRelative[2] != null)
        assertTrue(line.visibility == View.VISIBLE)
    }

    @Test
    fun aPdfOfOnePageHasNowhereToGo() {
        pageCount = 1
        val activity = open()
        assertEquals(1 to 1, activity.pageLine())
        assertFalse(activity.toolbar.isClickable)
    }

    /** A PDF of [pageCount] pages: Robolectric cannot read one, and a page that is not drawn does not matter here. */
    @Implements(PdfRenderer::class)
    class EmptyPdf {
        @Implementation
        @Suppress("TestFunctionName", "FunctionName", "UNUSED_PARAMETER")
        fun __constructor__(input: ParcelFileDescriptor) = Unit

        @Implementation
        fun getPageCount() = pageCount

        @Implementation
        fun openPage(index: Int): PdfRenderer.Page = throw IllegalStateException("page $index is not drawn")

        @Implementation
        fun close() = Unit
    }

    companion object {
        private var pageCount = 120
        private const val AUTHORITY = "test.documents"
    }
}
