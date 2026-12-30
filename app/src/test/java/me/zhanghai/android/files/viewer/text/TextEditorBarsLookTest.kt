/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.text

import android.content.Intent
import android.graphics.Color
import android.graphics.Rect
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.webkit.WebMessage
import android.webkit.WebView
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.widget.Toolbar
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.children
import androidx.core.view.descendants
import androidx.core.view.isVisible
import io.mockk.every
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import java.io.File
import java.net.URI
import java8.nio.file.Paths
import kotlin.math.abs
import java8.nio.file.spi.FileSystemProvider
import me.zhanghai.android.files.R
import me.zhanghai.android.files.design.Look
import me.zhanghai.android.files.design.NewDesignScreens
import me.zhanghai.android.files.filejob.NioTestFileSystem
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.testing.idleMainUntil
import me.zhanghai.android.files.testing.saveScreenshot
import me.zhanghai.android.files.testing.settleLayout
import me.zhanghai.android.files.util.extraPath
import me.zhanghai.android.files.util.getColorByAttr
import me.zhanghai.android.files.util.valueCompat
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowDialog

/** The bars around the text editor's page on every device. The page itself is empty here: Robolectric draws no WebView. */
class TextEditorBarsLookTest : NewDesignScreens() {
    @get:Rule
    val temp = TemporaryFolder()

    @Before
    fun setUp() {
        if (FileSystemProvider.installedProviders().none { it.scheme == "nio-test" }) {
            FileSystemProvider.installProvider(NioTestFileSystem().provider())
        }
        mockkStatic(::chromiumVersion)
        every { chromiumVersion(any()) } returns 120
    }

    @After
    fun tearDown() = unmockkStatic(::chromiumVersion)

    private fun open(file: File = temp.newFile(), find: Boolean = true): TextEditorActivity {
        file.writeText("Einkauf\n")
        val intent = Intent(RuntimeEnvironment.getApplication(), TextEditorActivity::class.java)
        intent.extraPath = Paths.get(URI.create("nio-test://${file.absolutePath}"))
        TextEditorActivity.markInternal(intent)
        val activity = launch<TextEditorActivity>(intent)
        idleMainUntil { activity.findViewById<ViewGroup>(R.id.pageFrame)?.getChildAt(0) != null }
        val webView = activity.findViewById<ViewGroup>(R.id.pageFrame).getChildAt(0) as WebView
        val shadow = shadowOf(webView)
        shadow.webViewClient.onPageFinished(webView, shadow.lastLoadedUrl)
        val port = shadow.createdPorts.single()[1]
        idleMainUntil { port.receivedMessages.isNotEmpty() }
        val opened = JSONObject(port.receivedMessages.first()).put("type", "opened")
        port.postMessage(WebMessage(opened.toString()))
        idleMainUntil { activity.findViewById<View>(R.id.pagePane).isVisible }
        // The cursor is set: the tools come.
        fun say(type: String, body: JSONObject.() -> Unit) =
            port.postMessage(WebMessage(JSONObject().put("type", type).put("generation", opened.getInt("generation")).apply(body).toString()))
        say("kind") { put("comments", file.extension == "kt") }
        say("state") { put("selection", JSONArray(listOf(1, 1))).put("undo", true).put("redo", false) }
        shadowOf(Looper.getMainLooper()).idle()
        if (!find) return activity
        activity.findViewById<Toolbar>(R.id.toolbar).menu.performIdentifierAction(R.id.action_find, 0)
        activity.findViewById<EditText>(R.id.findEdit).setText("Milch")
        activity.findViewById<View>(R.id.findCaseButton).performClick()
        activity.findViewById<View>(R.id.findReplaceButton).performClick()
        port.postMessage(WebMessage(JSONObject().put("type", "found").put("generation", opened.getInt("generation"))
            .put("valid", true).put("index", 12).put("count", 345).put("more", false).toString()))
        return activity
    }

    @Test
    fun theBarsFitEveryDevice() {
        onEach { look ->
            val activity = open()
            shoot(activity, "text-find", look)
            assertHeights(activity, look)
        }
    }

    /** Two texts were typed into other versions of the file: which one, or the file? */
    @Test
    fun theQuestionAboutUnsavedTextFitsEveryDevice() {
        onEach { look ->
            val file = temp.newFile()
            val name = nameOf(Paths.get(URI.create("nio-test://${file.absolutePath}")))
            for (i in 0..1) TextDrafts.keep("$i") { TextDraft(TextOrigin(name, null, null, 0, null), "UTF-8", 0, if (i == 0) "Vertrag genehmigt" else "Vertrag abgelehnt, weil die Unterlagen nicht vollständig sind") }
            val activity = open(file, find = false)
            idleMainUntil { ShadowDialog.getLatestDialog()?.isShowing == true }
            val dialog = ShadowDialog.getLatestDialog()
            try {
                shoot(activity, "text-draft-question", look, checkNotNull(dialog.window))
            } finally {
                dialog.dismiss()
                for (i in 0..1) TextDrafts.forget("$i")
            }
        }
    }

    @Test
    fun theToolsFitEveryDevice() {
        for (design in listOf("golden", "classic")) for (name in listOf("Einkaufszettel-Sommerfest.md", "Berechnung.kt")) {
            Settings.DESIGN.putValue(design)
            onEach { look ->
                val activity = open(File(temp.newFolder(), name), find = false)
                // With something to save, the bar on top is at its fullest.
                activity.findViewById<EditText>(R.id.textEdit).append("x")
                settleLayout(activity)
                val picture = "text-tools-${name.substringAfterLast('.')}-$design"
                shoot(activity, picture, look, sound = false)
                val dp = activity.resources.displayMetrics.density
                assertTrue("$look", activity.findViewById<View>(R.id.toolbar).isShown)
                if (name.endsWith(".md")) for (id in listOf(R.id.textViewButton, R.id.formattedViewButton)) activity.findViewById<TextView>(id).run {
                    assertTrue("$look: ${width / dp} x ${height / dp}", isShown && width >= 48 * dp && height >= 47.5 * dp)
                    assertWhole(this, "$look")
                }
                val bar = activity.findViewById<ViewGroup>(R.id.toolBar)
                assertEquals("$look", activity.resources.configuration.screenHeightDp >= 480, bar.isShown)
                if (!bar.isShown) return@onEach
                val places = bar.children.map { it as TextView }.toList()
                assertEquals("$look", if (activity.resources.configuration.screenWidthDp >= 600) 7 else 5, places.size)
                val screen = activity.window.decorView.width
                for (place in places) place.run {
                    val shown = Rect()
                    assertTrue("$look", getGlobalVisibleRect(shown) && shown.width() == width && shown.height() == height && shown.right <= screen)
                    assertTrue("$look: ${width / dp} x ${height / dp}", width >= 47.5 * dp && height >= 47.5 * dp)
                    assertWhole(this, "$look")
                }
                val sides = Rect().also { places.first().getGlobalVisibleRect(it) }.left to screen - Rect().also { places.last().getGlobalVisibleRect(it) }.right
                assertTrue("$look: in the middle, $sides", abs(sides.first - sides.second) <= 2)
                places.last().performClick()
                settleLayout(activity)
                shoot(activity, "$picture-more", look, sound = false)
                val panel = activity.findViewById<ViewGroup>(R.id.toolPanel)
                assertEquals("nothing is moved sideways", panel.width, screen)
                for (cell in panel.descendants.filterIsInstance<TextView>().filter { it.isClickable }) {
                    assertTrue("$look ${cell.text}: ${cell.width / dp} x ${cell.height / dp}", cell.width >= 47.5 * dp && cell.height >= 47.5 * dp)
                    assertWhole(cell, "$look")
                }
                val page = activity.findViewById<View>(R.id.pageFrame)
                assertTrue("$look: ${page.height / dp} dp for the text", page.height >= 100 * dp)
            }
        }
    }

    /** No word is parted, shortened or cut. */
    private fun assertWhole(view: TextView, look: String) {
        val layout = view.layout
        val lines = (0 until layout.lineCount).map { view.text.substring(layout.getLineStart(it), layout.getLineEnd(it)) }
        assertEquals("$look: $lines", emptyList<String>(), lines.dropLast(1).filterNot { it.last().isWhitespace() })
        assertTrue("$look: $lines", (0 until layout.lineCount).all { layout.getEllipsisCount(it) == 0 && layout.getLineWidth(it) <= layout.width + 1 })
        assertTrue("$look: $lines, ${layout.height} in ${view.height}", layout.height <= view.height - view.totalPaddingTop - view.totalPaddingBottom + 1)
    }

    /** Portrait, landscape, a foldable, a tablet and half of its screen, with the back gesture at the sides and with buttons. */
    @Test
    fun theTextTakesTheWholeWidthAndCodeKeepsOutOfTheBackGesture() {
        val forms = mapOf("phone" to "w412dp-h915dp-port-xxhdpi", "sideways" to "w915dp-h412dp-land-xxhdpi",
            "foldable" to "sw673dp-w673dp-h841dp-port-xhdpi", "tablet" to "sw924dp-w1480dp-h924dp-land-xhdpi",
            "tablet-up" to "sw924dp-w924dp-h1480dp-port-xhdpi", "split" to "w740dp-h924dp-port-xhdpi")
        for (design in listOf("golden", "classic")) for ((form, qualifiers) in forms) for (gestures in listOf(true, false)) {
            Settings.DESIGN.putValue(design)
            RuntimeEnvironment.setQualifiers("de-$qualifiers")
            System.gc()
            val name = "text-width-$design-$form-${if (gestures) "gestures" else "buttons"}"
            val isCode = form != "tablet-up"
            val activity = open(File(temp.newFolder(), if (isCode) "a.kt" else "a.txt"))
            val dp = activity.resources.displayMetrics.density
            // A half of the screen touches its edge on one side only.
            val left = if (gestures) (30 * dp).toInt() else 0
            val right = if (gestures && form != "split") (24 * dp).toInt() else 0
            ViewCompat.dispatchApplyWindowInsets(activity.window.decorView, WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, (24 * dp).toInt(), 0, 0))
                .setInsets(WindowInsetsCompat.Type.systemGestures(), Insets.of(left, 0, right, 0)).build())
            settleLayout(activity)
            saveScreenshot(activity, name)

            val screen = activity.window.decorView.width
            fun bounds(view: View) = Rect().also { view.getGlobalVisibleRect(it) }
            val pane = bounds(activity.findViewById(R.id.pagePane))
            assertEquals(name, 0 to screen, pane.left to pane.right)
            val page = bounds(activity.findViewById(R.id.pageFrame))
            assertEquals(name, 0 to screen, page.left to page.right)
            val buttons = listOf(R.id.findEdit, R.id.findPreviousButton, R.id.findCloseButton, R.id.findCaseButton, R.id.findReplaceButton,
                R.id.replaceButton, R.id.replaceAllButton).map { activity.findViewById<View>(it) }
            for (view in buttons) bounds(view).let {
                assertTrue("$name: $view at $it", it.left >= left && it.right <= screen - right)
            }
            val look = received(activity).last { it.has("look") }.getJSONObject("look")
            assertEquals(name, left / dp.toDouble(), look.getDouble("left"), 0.1)
            assertEquals(name, right / dp.toDouble(), look.getDouble("right"), 0.1)
            val field = activity.findViewById<EditText>(R.id.textEdit)
            val edge = (16 * dp).toInt()
            assertEquals(name, if (isCode) maxOf(left, edge) else edge, field.paddingLeft)
            assertEquals(name, if (isCode) maxOf(right, edge) else edge, field.paddingRight)
            closeAll()
        }
    }

    private fun received(activity: TextEditorActivity): List<JSONObject> =
        shadowOf(activity.findViewById<ViewGroup>(R.id.pageFrame).getChildAt(0) as WebView)
            .createdPorts.single()[1].receivedMessages.map(::JSONObject)

    @Test
    fun textFollowsOrdoOrUsesItsOwnAccentForBothViews() {
        val original = Settings.TEXT_ACCENT.valueCompat
        val ordo = Settings.ACCENT.valueCompat
        val wallpaper = Settings.WALLPAPER_COLORS.valueCompat
        try {
            Settings.WALLPAPER_COLORS.putValue(false)
            Settings.ACCENT.putValue("blue")
            for (choice in listOf("ordo", "mint")) {
                Settings.TEXT_ACCENT.putValue(choice)
                onEach(Look.LIGHT, Look.DARK) { look ->
                    val activity = open(File(temp.newFolder(), "a.md"), find = false)
                    settle(activity)
                    val primary = activity.getColorByAttr(androidx.appcompat.R.attr.colorPrimary)
                    assertEquals(activity.getColor(if (choice == "ordo") R.color.accent_blue_primary else R.color.accent_mint_primary), primary)
                    val palette = TextPalette(activity, activity.getColorByAttr(R.attr.ordoCardColor))
                    val colors = received(activity).last { it.has("look") }.getJSONObject("look").getJSONObject("colors")
                    for ((key, color) in mapOf("accent" to palette.accent, "mark" to palette.mark)) {
                        assertEquals("#%06xff".format(color and 0xffffff), colors.getString(key))
                    }
                    assertEquals(palette.mark, activity.findViewById<EditText>(R.id.textEdit).highlightColor)
                    for (id in listOf(R.id.textViewButton, R.id.formattedViewButton)) {
                        val button = activity.findViewById<TextView>(id)
                        button.performClick()
                        val fill = button.backgroundTintList!!.getColorForState(button.drawableState, 0)
                        assertEquals(palette.accent, fill)
                        assertTrue(ColorUtils.calculateContrast(button.currentTextColor, fill) >= 4.5)
                    }
                    shoot(activity, "text-accent-$choice", look, sound = false)
                }
            }
        } finally {
            Settings.TEXT_ACCENT.putValue(original)
            Settings.ACCENT.putValue(ordo)
            Settings.WALLPAPER_COLORS.putValue(wallpaper)
        }
    }

    @Test
    fun theBarsFitTheClassicDesign() {
        Settings.DESIGN.putValue("classic")
        onEach(Look.DARK, Look.LIGHT, Look.PHONE_360, Look.LARGE, Look.RTL) { look ->
            val activity = open()
            shoot(activity, "text-find-classic", look, sound = false)
            assertHeights(activity, look)
        }
    }

    /** Every button can be hit, and some lines of the text are left to see. */
    private fun assertHeights(activity: TextEditorActivity, look: Look) {
        val dp = activity.resources.displayMetrics.density
        for (id in listOf(R.id.findPreviousButton, R.id.findNextButton, R.id.findCloseButton, R.id.findCaseButton, R.id.findWordButton,
            R.id.findExpressionButton, R.id.findReplaceButton, R.id.replaceButton, R.id.replaceAllButton)) {
            val button = activity.findViewById<View>(id)
            val name = "$look ${activity.resources.getResourceEntryName(id)}: ${button.width / dp} x ${button.height / dp}"
            assertTrue(name, button.isShown && button.width >= 47.5 * dp && button.height >= 47.5 * dp)
        }
        val count = activity.findViewById<TextView>(R.id.findCountText)
        assertTrue("$look: ${count.lineCount} lines", count.lineCount == 1)
        val colors = received(activity).last { it.has("look") }.getJSONObject("look").getJSONObject("colors")
        fun color(name: String) = Color.parseColor(colors.getString(name).replace(Regex("#(.{6})(..)"), "#$2$1"))
        for (name in listOf("text", "accent", "muted", "error", "keyword", "string", "number", "comment", "type", "name")) {
            val contrast = ColorUtils.calculateContrast(ColorUtils.compositeColors(color(name), color("paper")), color("paper"))
            assertTrue("$look: $name on the paper has $contrast", contrast >= 4.5)
        }
        val page = activity.findViewById<View>(R.id.pageFrame)
        assertTrue("$look: ${page.height / dp} dp for the text", page.height >= 100 * dp)
    }
}
