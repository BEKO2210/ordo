/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.text

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Looper
import android.view.ViewGroup
import android.webkit.WebMessage
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.widget.EditText
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.Toolbar
import androidx.core.view.isVisible
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkObject
import io.mockk.unmockkStatic
import java.io.File
import java.net.URI
import java.time.Duration
import java8.nio.file.Paths
import java8.nio.file.spi.FileSystemProvider
import me.zhanghai.android.files.R
import me.zhanghai.android.files.filejob.FileJobService
import me.zhanghai.android.files.filejob.NioTestFileSystem
import me.zhanghai.android.files.provider.common.FileInUseException
import me.zhanghai.android.files.testing.idleMainUntil
import me.zhanghai.android.files.testing.useRobolectricApplication
import me.zhanghai.android.files.theme.night.NightModeHelper
import me.zhanghai.android.files.util.extraPath
import me.zhanghai.android.files.vault.VaultProvider
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertArrayEquals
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
import org.robolectric.fakes.RoboWebMessagePort
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowToast

/**
 * The text editor with its page, played here by [Page]: what is saved is what the page shows, byte for byte, and a page
 * that lies, breaks or falls silent costs neither the file nor the text. The page's own side is tested with Node in
 * utils/text-editor; TextEditorScreenTest covers the plain field that is used without a page.
 */
@RunWith(RobolectricTestRunner::class)
class TextEditorPageTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val controllers = mutableListOf<ActivityController<TextEditorActivity>>()

    @Before
    fun setUp() {
        useRobolectricApplication()
        NightModeHelper.initialize(RuntimeEnvironment.getApplication())
        if (FileSystemProvider.installedProviders().none { it.scheme == SCHEME }) {
            FileSystemProvider.installProvider(NioTestFileSystem().provider())
        }
        mockkStatic(::chromiumVersion)
        every { chromiumVersion(any()) } returns 120
    }

    @After
    fun tearDown() {
        controllers.forEach { runCatching { it.pause().stop().destroy() } }
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        unmockkStatic(::chromiumVersion)
    }

    /** The other end of the port. It answers like utils/text-editor/src/main.js unless told otherwise. */
    private inner class Page(val webView: WebView) {
        private val port: RoboWebMessagePort = shadowOf(webView).createdPorts.single()[1]
        private var seen = 0
        var generation = 0
        var text = ""
        var answers = true
        var asked = 0

        /** Reads what the app has sent since the last time. */
        fun listen(): Page {
            while (seen < port.receivedMessages.size) {
                val message = JSONObject(port.receivedMessages[seen++])
                when (message.getString("type")) {
                    "open" -> {
                        generation = message.getInt("generation")
                        text = message.getString("text")
                        if (answers) say("opened") { put("text", text) }
                    }
                    "read" -> {
                        asked++
                        if (answers) say("read") { put("id", message.getInt("id")).put("text", text) }
                    }
                }
            }
            idle()
            return this
        }

        fun say(type: String, generation: Int = this.generation, body: JSONObject.() -> Unit = {}) {
            port.postMessage(WebMessage(JSONObject().put("type", type).put("generation", generation).apply(body).toString()))
        }

        fun raw(data: String) = port.postMessage(WebMessage(data))

        fun type(from: Int, to: Int, insert: String) {
            text = text.replaceRange(from, to, insert)
            change(from, to, insert, text.length)
        }

        fun change(from: Int, to: Int, insert: String, length: Int, generation: Int = this.generation) {
            say("change", generation) {
                put("changes", JSONArray().put(JSONArray(listOf<Any>(from, to, insert)))).put("length", length)
            }
            idle()
        }
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun textFile(name: String, bytes: ByteArray): File = temp.newFile(name).apply { writeBytes(bytes) }

    private fun nio(file: File) = Paths.get(URI.create("$SCHEME://${file.absolutePath}"))

    private fun intent(file: File) = Intent(RuntimeEnvironment.getApplication(), TextEditorActivity::class.java).also {
        it.extraPath = nio(file)
        TextEditorActivity.markInternal(it)
    }

    private val activity get() = controllers.last().get()
    private val field get() = activity.findViewById<EditText>(R.id.textEdit)
    private val menu get() = activity.findViewById<Toolbar>(R.id.toolbar).menu
    private val isPageShown get() = activity.findViewById<ViewGroup>(R.id.pagePane).isVisible

    private fun launch(file: File, state: Bundle? = null) {
        controllers += Robolectric.buildActivity(TextEditorActivity::class.java, intent(file))
        if (state == null) controllers.last().setup() else controllers.last().setup(state)
    }

    /** The page of the activity in front, once it is loaded and has been given a text; it has not answered yet. */
    private fun page(): Page {
        val frame = { activity.findViewById<ViewGroup>(R.id.pageFrame) }
        idleMainUntil { frame()?.getChildAt(0) != null }
        val webView = shadowOf(frame().getChildAt(0) as WebView)
        assertEquals("https://appassets.androidplatform.net/index.html", webView.lastLoadedUrl)
        // Robolectric loads nothing.
        webView.webViewClient.onPageFinished(frame().getChildAt(0) as WebView, webView.lastLoadedUrl)
        idleMainUntil { webView.createdPorts.single()[1].receivedMessages.isNotEmpty() }
        return Page(frame().getChildAt(0) as WebView)
    }

    private fun open(file: File): Page {
        launch(file)
        return page().listen().also { assertTrue(isPageShown) }
    }

    private fun save(page: Page?) {
        menu.performIdentifierAction(R.id.action_save, 0)
        idle()
        page?.listen()
    }

    private fun runJobs(done: () -> Boolean) {
        val service = Robolectric.buildService(FileJobService::class.java).create()
        idleMainUntil { FileJobService.runningJobCount == 0 && done() }
        service.destroy()
        idle()
    }

    private fun assertNothingIsWritten(file: File, bytes: ByteArray) {
        val service = Robolectric.buildService(FileJobService::class.java).create()
        repeat(20) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
            Thread.sleep(5)
        }
        assertEquals(0, FileJobService.runningJobCount)
        service.destroy()
        assertArrayEquals(bytes, file.readBytes())
    }

    @Test
    fun whatThePageShowsIsWrittenByteForByte() {
        // Mixed endings, a byte order mark, no last line break: none of it is ours to tidy up.
        val before = "﻿eins\r\nzwei\ndrei\rvier"
        val file = textFile("notes.txt", before.toByteArray())
        val page = open(file)
        assertEquals(before, page.text)
        assertFalse("the plain field is only the holder", field.isShown)
        page.type(1, 5, "1\r\n1b")
        assertEquals("*notes.txt", activity.title.toString())
        save(page)
        runJobs { activity.title.toString() == "notes.txt" }
        assertArrayEquals("﻿1\r\n1b\r\nzwei\ndrei\rvier".toByteArray(), file.readBytes())
        assertEquals("the text is not opened again after a save", 1, page.generation)
    }

    @Test
    fun theChosenEncodingIsUsed() {
        val file = textFile("latin.txt", "Grüße\r\n".toByteArray(Charsets.ISO_8859_1))
        val page = open(file)
        val latin = menu.findItem(R.id.action_encoding).subMenu!!.let { menu ->
            (0 until menu.size()).map(menu::getItem).first { it.titleCondensed == "ISO-8859-1" }
        }
        activity.supportFragmentManager.fragments.first().onOptionsItemSelected(latin)
        idleMainUntil { page.listen().text == "Grüße\r\n" }
        assertTrue(isPageShown)
        page.type(5, 5, "!")
        save(page)
        runJobs { activity.title.toString() == "latin.txt" }
        assertArrayEquals("Grüße!\r\n".toByteArray(Charsets.ISO_8859_1), file.readBytes())
    }

    /** "Save anyway" writes a "?" for the euro sign; the page then shows it too. */
    @Test
    fun aLossySaveAsksAndShowsWhatWasWritten() {
        val file = textFile("latin.txt", "a".toByteArray(Charsets.ISO_8859_1))
        val page = open(file)
        val latin = menu.findItem(R.id.action_encoding).subMenu!!.let { menu ->
            (0 until menu.size()).map(menu::getItem).first { it.titleCondensed == "ISO-8859-1" }
        }
        activity.supportFragmentManager.fragments.first().onOptionsItemSelected(latin)
        idle()
        page.type(1, 1, "€")
        save(page)
        (ShadowDialog.getLatestDialog() as AlertDialog).getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
        idle()
        page.listen()
        runJobs { file.readText(Charsets.ISO_8859_1) == "a?" && activity.title.toString() == "latin.txt" }
        assertEquals("a?", page.listen().text)
        assertEquals("a?", field.text.toString())
    }

    @Test
    fun aChangeThatNeverArrivedIsNoticedBeforeSaving() {
        val file = textFile("a.txt", "eins".toByteArray())
        val page = open(file)
        page.text = "eins und mehr"
        save(page)
        runJobs { file.readText() == "eins und mehr" && activity.title.toString() == "a.txt" }
        assertEquals("eins und mehr", field.text.toString())
    }

    @Test
    fun aPageThatFallsSilentSavesNothingAndLeavesTheTextInThePlainField() {
        val bytes = "eins".toByteArray()
        val file = textFile("a.txt", bytes)
        val page = open(file)
        page.type(4, 4, " zwei")
        page.answers = false
        save(page)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(6))
        assertFalse(isPageShown)
        assertTrue(field.isShown)
        assertEquals("eins zwei", field.text.toString())
        assertEquals(activity.getString(R.string.text_editor_page_lost), ShadowToast.getTextOfLatestToast())
        assertNothingIsWritten(file, bytes)
        // What is shown now can be saved.
        save(null)
        runJobs { file.readText() == "eins zwei" }
    }

    @Test
    fun aPageThatShowsAnotherTextIsNeverShown() {
        val file = textFile("a.txt", "eins\r\nzwei".toByteArray())
        launch(file)
        val page = page()
        page.say("opened", generation = 1) { put("text", "eins\nzwei") }
        idle()
        assertFalse(isPageShown)
        assertTrue(field.isShown)
        assertEquals("eins\r\nzwei", field.text.toString())
        assertEquals("a.txt", activity.title.toString())
    }

    @Test
    fun aPageThatNeverOpensGivesWayToThePlainField() {
        launch(textFile("a.txt", "eins".toByteArray()))
        page()
        assertFalse(isPageShown || field.isShown)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(11))
        assertTrue(field.isShown)
        assertEquals("eins", field.text.toString())
        assertNull("nobody needs to know", ShadowToast.getLatestToast())
    }

    @Test
    fun nonsenseFromThePageChangesNothing() {
        val file = textFile("a.txt", "eins".toByteArray())
        val page = open(file)
        page.change(3, 99, "x", 5)
        page.change(-1, 0, "x", 5)
        page.change(3, 1, "x", 5)
        page.change(0, 0, "x", 77)
        page.raw("no JSON")
        page.raw("""{"generation":1,"type":"change"}""")
        page.raw("""{"generation":1,"type":"change","changes":[["a","b",7]],"length":4}""")
        page.raw("""{"generation":1,"type":"something new"}""")
        idle()
        assertTrue("each time the page is asked for its text", page.listen().asked > 0)
        assertEquals("eins", field.text.toString())
        assertTrue(isPageShown)
    }

    @Test
    fun whatWasTypedIntoATextThatIsGoneDoesNotCount() {
        val file = textFile("a.txt", "eins".toByteArray())
        val page = open(file)
        page.type(0, 0, "x")
        file.writeText("neu")
        menu.performIdentifierAction(R.id.action_reload, 0)
        idle()
        (ShadowDialog.getLatestDialog() as AlertDialog).getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
        idleMainUntil { page.listen().text == "neu" }
        page.change(0, 0, "zu spät", 12, generation = 1)
        assertEquals("neu", field.text.toString())
        assertEquals("a.txt", activity.title.toString())
        assertTrue(isPageShown)
    }

    @Test
    fun typedTextSurvivesARecreateAndTheEndOfTheProcess() {
        for ((name, typed) in listOf("small.txt" to "getippt\r\n", "large.txt" to "Zeile\r\n".repeat(50_000))) {
            val file = textFile(name, "eins".toByteArray())
            open(file).apply {
                type(0, 4, typed)
                say("state") { put("selection", JSONArray(listOf(3, 5))).put("undo", true).put("redo", false) }
            }
            idle()
            controllers.last().recreate()
            assertEquals(typed, page().listen().text)
            assertEquals(3, field.selectionStart)
            assertEquals(5, field.selectionEnd)
            assertTrue(isPageShown)

            val state = Bundle()
            controllers.last().pause().stop().saveInstanceState(state).destroy()
            launch(file, state)
            val page = page()
            idleMainUntil { page.listen().text == typed }
            assertEquals("*$name", activity.title.toString())
            assertEquals("eins", file.readText())
            save(page)
            runJobs { file.readText() == typed && activity.title.toString() == name }
        }
    }

    @Test
    fun aPageWhoseProcessEndsLeavesItsText() {
        val file = textFile("a.txt", "eins".toByteArray())
        val page = open(file)
        page.type(4, 4, " zwei")
        assertTrue(shadowOf(page.webView).webViewClient.onRenderProcessGone(page.webView, mockk(relaxed = true)))
        idle()
        assertTrue(field.isShown)
        field.append(" drei")
        save(null)
        runJobs { file.readText() == "eins zwei drei" }
    }

    @Test
    fun anOldWebViewIsLeftAlone() {
        every { chromiumVersion(any()) } returns MIN_CHROMIUM - 1
        launch(textFile("a.txt", "eins".toByteArray()))
        idleMainUntil { field?.isShown == true }
        assertEquals(0, activity.findViewById<ViewGroup>(R.id.pageFrame).childCount)
    }

    @Test
    fun theVersionIsReadFromTheUserAgent() {
        unmockkStatic(::chromiumVersion)
        assertEquals(143, chromiumVersion("Mozilla/5.0 (Linux; Android 16; Pixel 11; wv) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Version/4.0 Chrome/143.0.7499.34 Mobile Safari/537.36"))
        assertEquals(0, chromiumVersion("Mozilla/5.0 (Linux; U; Android 4.0.3) Version/4.0 Mobile Safari/534.30"))
        assertEquals(0, chromiumVersion(null))
    }

    @Test
    fun textFromTheVaultGoesIntoNoOtherProcess() {
        mockkObject(VaultProvider)
        try {
            every { VaultProvider.isVault(any()) } returns true
            launch(textFile("a.txt", "eins".toByteArray()))
            idleMainUntil { field?.isShown == true }
            assertEquals(0, activity.findViewById<ViewGroup>(R.id.pageFrame).childCount)
        } finally {
            unmockkObject(VaultProvider)
        }
    }

    /** The last letter has not arrived when the file is about to go into the vault: it must stay. */
    @Test
    fun aFileWithALetterStillOnItsWayIsNotTakenAway() {
        val file = textFile("a.txt", "eins".toByteArray())
        val page = open(file)
        page.text = "eins!"
        var refused: Throwable? = null
        val mover = Thread { refused = runCatching { TextEditorActivity.prepareVaultMove(nio(file)) }.exceptionOrNull() }
        mover.start()
        idleMainUntil { page.listen(); !mover.isAlive }
        assertTrue("$refused", refused is FileInUseException)
        assertEquals("*a.txt", activity.title.toString())
        assertTrue("it can be written on", isPageShown && field.isEnabled)
    }

    @Test
    fun thePageReachesNothingButItsTwoFiles() {
        val webView = open(textFile("a.txt", "eins".toByteArray())).webView
        val client = shadowOf(webView).webViewClient
        fun answer(address: String): WebResourceResponse {
            val request = mockk<WebResourceRequest>()
            every { request.url } returns Uri.parse(address)
            return client.shouldInterceptRequest(webView, request)!!
        }
        val page = answer("https://appassets.androidplatform.net/index.html")
        assertEquals(200, page.statusCode)
        val policy = page.responseHeaders.getValue("Content-Security-Policy")
        assertTrue(policy, policy.startsWith("default-src 'none'; script-src 'self'; style-src 'nonce-"))
        assertFalse(policy, "unsafe" in policy)
        assertEquals(200, answer("https://appassets.androidplatform.net/editor.js").statusCode)
        for (url in listOf(
            "https://example.com/", "http://appassets.androidplatform.net/index.html", "file:///etc/hosts",
            "https://appassets.androidplatform.net/detailplus/model.onnx", "https://appassets.androidplatform.net/../index.html",
            "https://appassets.androidplatform.net/", "content://com.android.contacts/contacts", "data:text/html,x"
        )) assertEquals(url, 403, answer(url).statusCode)
        assertTrue(client.shouldOverrideUrlLoading(webView, mockk<WebResourceRequest>(relaxed = true)))
        webView.settings.run {
            assertTrue(blockNetworkLoads)
            assertFalse(allowFileAccess || allowContentAccess || domStorageEnabled)
        }
    }

    /** What the page may load and what is in it: nothing with an address of its own. */
    @Test
    fun theBuiltPageNamesNoAddress() {
        val assets = File("src/main/assets/text-editor")
        assertEquals(listOf("editor.js", "index.html"), assets.list()!!.sorted())
        val script = File(assets, "editor.js").readText()
        val addresses = Regex("""(?:https?|wss?)://""").findAll(script).map { script.substring(it.range.first).take(40) }.toList()
        assertTrue("$addresses", addresses.all { it.startsWith("http://www.w3.org/") })
        for (word in listOf("fetch(", "XMLHttpRequest", "WebSocket", "eval(", "new Function", "importScripts")) assertFalse(word, word in script)
    }

    private companion object {
        const val SCHEME = "nio-test"
    }
}
