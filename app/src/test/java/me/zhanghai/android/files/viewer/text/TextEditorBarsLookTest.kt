/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.text

import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.webkit.WebMessage
import android.webkit.WebView
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.widget.Toolbar
import androidx.core.view.isVisible
import io.mockk.every
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import java.net.URI
import java8.nio.file.Paths
import java8.nio.file.spi.FileSystemProvider
import me.zhanghai.android.files.R
import me.zhanghai.android.files.design.Look
import me.zhanghai.android.files.design.NewDesignScreens
import me.zhanghai.android.files.filejob.NioTestFileSystem
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.testing.idleMainUntil
import me.zhanghai.android.files.util.extraPath
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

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

    private fun open(): TextEditorActivity {
        val file = temp.newFile().apply { writeText("Einkauf\n") }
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
        val page = activity.findViewById<View>(R.id.pageFrame)
        assertTrue("$look: ${page.height / dp} dp for the text", page.height >= 100 * dp)
    }
}
