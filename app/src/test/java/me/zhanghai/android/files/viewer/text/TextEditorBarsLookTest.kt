/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.text

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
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
import androidx.core.content.edit
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.children
import androidx.core.view.descendants
import androidx.core.view.isVisible
import androidx.core.widget.NestedScrollView
import com.google.android.material.tabs.TabLayout
import io.mockk.every
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import java.io.File
import java.net.URI
import java8.nio.file.Paths
import java8.nio.file.spi.FileSystemProvider
import kotlin.math.abs
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.defaultSharedPreferences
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
    fun writingMenu() {
        Settings.DESIGN.putValue("golden")
        for (mode in listOf("notnight", "night")) {
            RuntimeEnvironment.setQualifiers("de-w360dp-h780dp-port-$mode-xxhdpi")
            val activity = open(File(temp.newFolder(), "Abendessen.md"), find = false)
            val pane = activity.findViewById<ViewGroup>(R.id.pagePane)
            val bar = pane.getChildAt(pane.childCount - 1) as ViewGroup
            fun ime(visible: Boolean) {
                ViewCompat.dispatchApplyWindowInsets(pane, WindowInsetsCompat.Builder()
                    .setVisible(WindowInsetsCompat.Type.ime(), visible).build())
                settleLayout(activity)
                assertEquals(visible, activity.findViewById<View>(R.id.toolBar).isShown)
                assertEquals(!visible, bar.isShown)
            }
            ime(true)
            ime(false)
            saveScreenshot(activity, "editor-$mode")
            // The test provider mirrors this local file but has a different URI scheme.
            mockkStatic(::mayRemember)
            try {
                every { mayRemember(any(), any()) } returns true
                bar.children.last().performClick()
                idleMainUntil { ShadowDialog.getLatestDialog()?.isShowing == true }
            } finally {
                unmockkStatic(::mayRemember)
            }
            settle(activity)
            val dialog = ShadowDialog.getLatestDialog()
            saveScreenshot(activity, "schreiben-$mode", dialog.window)
            val views = (dialog.window!!.decorView as ViewGroup).descendants
            val scroll = views.filterIsInstance<NestedScrollView>().first()
            scroll.scrollTo(0, scroll.getChildAt(0).height)
            settle(activity)
            saveScreenshot(activity, "datei-$mode", dialog.window)
            val labels = views.filterIsInstance<TextView>().map { it.text.toString() }.toList()
            for (id in listOf(R.string.pdf_pin, R.string.share, R.string.pdf_tool_folder, R.string.text_tool_start, R.string.text_open_ordo)) {
                assertTrue(labels.toString(), activity.getString(id) in labels)
            }
            val sample = views.filterIsInstance<TextExample>().maxBy { it.width }
            val old = sample.size
            views.first { it.contentDescription == activity.getString(R.string.text_editor_bigger) }.performClick()
            assertTrue(sample.size > old)
            fun pick(id: Int) = views.first { it.contentDescription?.toString()?.endsWith(activity.getString(id)) == true }.performClick()
            pick(R.string.text_tool_cream)
            pick(R.string.text_tool_wide)
            assertTrue(dialog.isShowing)
            assertEquals(TextPaper.CREAM, sample.paper)
            assertEquals(TextSpacing.WIDE, sample.spacing)
            settle(activity)
            val look = received(activity).last { it.has("look") }.getJSONObject("look")
            assertEquals("#fff3d9ff", look.getJSONObject("colors").getString("paper"))
            assertEquals(TextSpacing.WIDE.factor.toDouble(), look.getDouble("leading"), 0.001)
            dialog.dismiss()
            defaultSharedPreferences.edit { remove("text_paper"); remove("text_line_spacing") }
            activity.findViewById<EditText>(R.id.textEdit).append("x")
            settle(activity)
            saveScreenshot(activity, "ungespeichert-$mode")
            settleLayout(activity)
            assertSaveAndName(activity.findViewById(R.id.toolbar), mode)
            closeAll()
            Settings.TEXT_EDITOR_NOTE_TEXT_SIZE.putValue(0)
        }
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
                val toolbar = activity.findViewById<Toolbar>(R.id.toolbar)
                assertTrue("$look", toolbar.isShown)
                assertEquals("$look", activity.getString(R.string.text_editor_unsaved), toolbar.subtitle.toString())
                assertEquals("$look", name, toolbar.title.toString())
                assertStateFits(toolbar, "$look")
                if (design == "classic" || look == Look.PHONE_320) assertSaveAndName(toolbar, "$look")
                if (name.endsWith(".md")) assertSwitch(activity, "$design $look")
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

    @Test
    fun editorHeaderInBothViews() {
        for (design in listOf("classic", "golden")) {
            Settings.DESIGN.putValue(design)
            for ((size, look) in listOf("360" to Look.PHONE_360, "412" to Look.DARK, "tablet" to Look.TABLET)) {
                for (mode in listOf("light", "dark")) {
                    RuntimeEnvironment.setQualifiers(if (mode == "dark") look.qualifiers else look.qualifiers.replace("-night-", "-notnight-"))
                    val activity = open(File(temp.newFolder(), "Reiseplan.md"), find = false)
                    val name = "text-header-$design-$size-$mode"
                    val toolbar = activity.findViewById<Toolbar>(R.id.toolbar)
                    for ((id, view) in listOf(R.id.textViewButton to "text", R.id.formattedViewButton to "formatted")) {
                        val button = activity.findViewById<View>(id)
                        button.performClick()
                        settle(activity)
                        saveScreenshot(activity, "$name-$view")
                        assertTrue(name, button.isSelected)
                        assertSwitch(activity, name)
                        assertEquals(name, "Reiseplan.md", toolbar.title.toString())
                        assertEquals(name, activity.getString(R.string.text_editor_save_success), toolbar.subtitle.toString())
                    }
                    closeAll()
                }
            }
        }
    }

    private fun assertSwitch(activity: TextEditorActivity, name: String) {
        val tabs = activity.findViewById<TabLayout>(R.id.viewSwitch)
        val dp = tabs.resources.displayMetrics.density
        fun bounds(view: View) = Rect().also { assertTrue(name, view.getGlobalVisibleRect(it)) }
        val track = bounds(tabs)
        val halves = listOf(R.id.textViewButton, R.id.formattedViewButton).map { id ->
            val tab = tabs.findViewById<ViewGroup>(id)
            val button = bounds(tab)
            val label = tab.descendants.filterIsInstance<TextView>().first { it.isShown }
            assertWhole(label, name)
            val text = bounds(label)
            assertTrue("$name: $text in $button", abs(button.centerX() - text.centerX()) <= 1 && abs(button.centerY() - text.centerY()) <= 1)
            assertTrue("$name: $button", button.height() >= 47.5 * dp && button.width() >= 48 * dp)
            button
        }.sortedBy { it.left }
        assertTrue("$name: $halves", abs(halves[0].width() - halves[1].width()) <= 1)
        assertTrue(name, abs(track.centerX() - halves[0].right) <= 1)
        assertEquals(name, halves[0].right, halves[1].left)
        val toolbar = bounds(activity.findViewById(R.id.toolbar))
        if (tabs.resources.configuration.screenWidthDp >= 600) {
            assertTrue("$name: $track in $toolbar", toolbar.contains(track) && track.width() <= 320 * dp + 1)
            assertTrue(name, abs(track.centerY() - toolbar.centerY()) <= 1)
        } else {
            val pane = bounds(activity.findViewById(R.id.pagePane))
            val page = bounds(activity.findViewById(R.id.pageFrame))
            assertEquals(name, track.left - pane.left, pane.right - track.right)
            assertTrue(name, abs(track.left - pane.left - 16 * dp) <= 1)
            assertEquals(name, track.top - pane.top, page.top - track.bottom)
            assertTrue(name, abs(track.top - pane.top - 8 * dp) <= 1)
        }
    }

    @Test
    fun saveAndNameFitTogetherWithLargeTypeOnASmallPhone() {
        Settings.DESIGN.putValue("classic")
        RuntimeEnvironment.setQualifiers(Look.PHONE_360.qualifiers)
        RuntimeEnvironment.setFontScale(2f)
        val activity = open(temp.newFile("Reiseplan.md"), find = false)
        shoot(activity, "text-save-360", Look.LARGE, sound = false)
        val toolbar = activity.findViewById<Toolbar>(R.id.toolbar)
        assertSaveAndName(toolbar, "360 dp")
        assertStateFits(toolbar, "360 dp")
        activity.findViewById<EditText>(R.id.textEdit).append("x")
        shoot(activity, "text-save-360-unsaved", Look.LARGE, sound = false)
        assertStateFits(toolbar, "360 dp unsaved")
    }

    private fun assertStateFits(toolbar: Toolbar, look: String) {
        val state = toolbar.children.filterIsInstance<TextView>().last { it.text == toolbar.subtitle }
        assertTrue(look, state.isShown)
        assertTrue(look, state.lineCount in 1..2)
        assertEquals(look, state.text.length, state.layout.getLineEnd(state.lineCount - 1))
        assertWhole(state, look)
    }

    private fun assertSaveAndName(toolbar: Toolbar, look: String) {
        val save = toolbar.findViewById<TextView>(R.id.action_save)
        val dp = toolbar.resources.displayMetrics.density
        assertEquals(look, toolbar.context.getString(R.string.save), save.text.toString())
        assertTrue(look, save.isShown && save.height >= 47.5 * dp && save.width >= 47.5 * dp)
        // centreBarLabel can change padding after layout. TextView rebuilds its text layout
        // on draw, which saveScreenshot skips when ORDO_SHOTS is unset.
        val bitmap = Bitmap.createBitmap(save.width, save.height, Bitmap.Config.ARGB_8888)
        try {
            save.draw(Canvas(bitmap))
        } finally {
            bitmap.recycle()
        }
        assertWhole(save, look)
        val title = toolbar.children.filterIsInstance<TextView>().first { it.text.toString() == toolbar.title.toString() }
        assertTrue("$look: room for the name", title.isShown && title.width >= 48 * dp)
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
                    val tabs = activity.findViewById<TabLayout>(R.id.viewSwitch)
                    for (id in listOf(R.id.textViewButton, R.id.formattedViewButton)) {
                        val button = tabs.findViewById<ViewGroup>(id)
                        button.performClick()
                        settle(activity)
                        val label = button.descendants.filterIsInstance<TextView>().first { it.isShown }
                        val bitmap = Bitmap.createBitmap(tabs.width, tabs.height, Bitmap.Config.ARGB_8888)
                        tabs.draw(Canvas(bitmap))
                        val fill = bitmap.getPixel(button.left + button.width / 8, tabs.height / 2)
                        bitmap.recycle()
                        assertEquals(255, Color.alpha(fill))
                        assertTrue(fill != palette.accent && fill != tabs.backgroundTintList!!.defaultColor)
                        assertTrue(ColorUtils.calculateContrast(label.currentTextColor, fill) >= 4.5)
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
