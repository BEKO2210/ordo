/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.text

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.WebMessage
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.Toolbar
import androidx.core.view.children
import androidx.core.view.descendants
import androidx.core.view.isVisible
import com.google.android.material.tabs.TabLayout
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
import me.zhanghai.android.files.provider.common.UnsavedTextException
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.testing.idleMainUntil
import me.zhanghai.android.files.testing.useRobolectricApplication
import me.zhanghai.android.files.theme.night.NightModeHelper
import me.zhanghai.android.files.util.extraPath
import me.zhanghai.android.files.util.showSoftInput
import me.zhanghai.android.files.viewer.FilePlaceStore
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
import org.robolectric.annotation.Config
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
        RuntimeEnvironment.setQualifiers("w412dp-h915dp")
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

        val sent = mutableListOf<JSONObject>()

        /** What the app has sent of this kind, and forgets it. */
        fun taken(type: String): List<JSONObject> {
            listen()
            return sent.filter { it.getString("type") == type }.also { sent.removeAll(it) }
        }

        /** Reads what the app has sent since the last time. */
        fun listen(): Page {
            while (seen < port.receivedMessages.size) {
                val message = JSONObject(port.receivedMessages[seen++])
                sent += message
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
                    "replace" -> if (answers) {
                        if (text == message.getString("expected")) {
                            val before = text.length
                            type(0, before, message.getString("text"))
                        }
                        say("read") { put("id", message.getInt("id")).put("text", text) }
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
        page.latin()
        page.type(1, 1, "€")
        save(page)
        (ShadowDialog.getLatestDialog() as AlertDialog).getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
        idle()
        page.listen()
        runJobs {
            page.listen()
            file.readText(Charsets.ISO_8859_1) == "a?" && activity.title.toString() == "latin.txt"
        }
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
        page.listen()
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
            val first = open(file).apply {
                type(0, 4, typed)
                say("state") { put("selection", JSONArray(listOf(3, 5))).put("undo", true).put("redo", false) }
            }
            idle()
            controllers.last().recreate()
            first.listen()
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
        for (settings in listOf(webView.settings, WebView(activity).settings.apply {
            // Said, not left to what a WebView starts with.
            blockNetworkLoads = false
            allowFileAccess = true
            allowContentAccess = true
            domStorageEnabled = true
            lockDown()
        })) settings.run {
            assertTrue(blockNetworkLoads)
            assertFalse(allowFileAccess || allowContentAccess || domStorageEnabled)
        }
    }

    /** The page asks for a picture by its name; which one it may have is up to TextEditorPicturesTest. */
    @Test
    fun aPictureIsGivenByItsNameAndAsNothingButAPicture() {
        val asked = mutableListOf<String>()
        mockkStatic(::pictureBeside)
        try {
            every { pictureBeside(any(), any()) } answers {
                asked += secondArg<String>()
                "eins".byteInputStream()
            }
            val webView = open(textFile("a.md", "x".toByteArray())).webView
            fun answer(address: String): WebResourceResponse {
                val request = mockk<WebResourceRequest>()
                every { request.url } returns Uri.parse(address)
                return shadowOf(webView).webViewClient.shouldInterceptRequest(webView, request)!!
            }
            val pictures = "https://appassets.androidplatform.net/picture/"
            answer(pictures + "unter%2Fb%201.JPG").run { assertEquals(200 to "image/jpeg", statusCode to mimeType) }
            assertEquals(listOf("unter/b 1.JPG"), asked)
            for (name in listOf("a.md", "c.svg", "unter", "", "b.png/x", "b.html")) assertEquals(name, 403, answer(pictures + name).statusCode)
            assertEquals(403, answer("http://appassets.androidplatform.net/picture/b.png").statusCode)
            assertEquals(403, answer("https://example.org/picture/b.png").statusCode)
            assertEquals(1, asked.size)
        } finally {
            unmockkStatic(::pictureBeside)
        }
    }

    /** Nothing opens by itself, and the address asked about is the one opened. */
    @Test
    fun aLinkOfTheFileIsShownBeforeItIsOpened() {
        val page = open(textFile("a.md", "x".toByteArray()))
        fun link(address: String) {
            page.say("link") { put("address", address) }
            idle()
        }
        for (address in listOf("javascript:alert(1)", "file:///sdcard/a", "content://x/y", "intent://x#Intent;end", "a.md")) {
            link(address)
            assertNull(address, dialogText)
        }
        assertNull("those are no addresses for a browser", ShadowToast.getLatestToast())
        // Signs that nobody sees and that make the address read like another one: neither shown nor opened, but said.
        val unseen = listOf("\u202e", "\u2066", "\u200b", "\u200e", "\u00ad", "\u2028", "\n", " ", "\\").map { "https://good.example.com$it@evil.example.com" }
        for (address in unseen + "https://good.example.com@evil.example.com" + "") {
            ShadowToast.reset()
            link(address)
            assertNull(address, dialogText)
            assertEquals(address, activity.getString(R.string.text_editor_link_unseen), ShadowToast.getTextOfLatestToast())
        }
        link("HTTPS://example.org/x?y=1")
        assertEquals("Leads to example.org\n\nhttps://example.org/x?y=1", dialogText)
        val first = ShadowDialog.getLatestDialog()
        link("https://example.org/other")
        assertTrue("one question at a time", first === ShadowDialog.getLatestDialog())
        assertNull(shadowOf(activity).nextStartedActivity)
        (first as AlertDialog).getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        idle()
        shadowOf(activity).nextStartedActivity.run {
            assertEquals(Intent.ACTION_VIEW to "https://example.org/x?y=1", action to dataString)
            assertTrue(hasCategory(Intent.CATEGORY_BROWSABLE))
            assertNull(component)
        }
    }

    /** The host is the one a browser makes of it, and the address opened is put together from what was shown. */
    @Test
    @Config(sdk = [34])
    fun aLinkOpensExactlyTheHostItNames() {
        fun link(address: String) = TextLink.of(address)?.let { it.host to it.uri.toString() }
        for ((address, host, opened) in listOf(
            Triple("https://example.org", "example.org", "https://example.org"),
            Triple("HTTP://EXAMPLE.org:8080/A?b=C#d", "example.org:8080", "http://example.org:8080/A?b=C#d"),
            // As browsers do since IDNA2008; the older rules would have made fass.de of it.
            Triple("https://fa\u00df.de/x", "xn--fa-hia.de (fa\u00df.de)", "https://xn--fa-hia.de/x"),
            Triple("https://\u03b2\u03cc\u03bb\u03bf\u03c2.com", "xn--nxasmm1c.com (\u03b2\u03cc\u03bb\u03bf\u03c2.com)", "https://xn--nxasmm1c.com"),
            Triple("https://M\u00dcLLER.de", "xn--mller-kva.de (m\u00fcller.de)", "https://xn--mller-kva.de"),
            Triple("https://\u0430pple.com/login", "xn--pple-43d.com (\u0430pple.com)", "https://xn--pple-43d.com/login"),
            Triple("https://good\u3002example\uff0eorg/", "good.example.org", "https://good.example.org/"),
            Triple("https://example.org?x=a@b.c", "example.org", "https://example.org?x=a@b.c"),
            Triple("https://[2001:db8::1]:443/x", "[2001:db8::1]:443", "https://[2001:db8::1]:443/x"),
            Triple("https://192.168.0.1/", "192.168.0.1", "https://192.168.0.1/")
        )) assertEquals(address, host to opened, link(address))
        assertEquals(null to "mailto:a@example.org", link("mailto:a@example.org"))
        for (address in listOf(
            "https://good.example.com@evil.example.com/x", "https://a:b@evil.example.com", "https://@evil.example.com", "https://good.example.com\\@evil.example.com",
            "https://good.example.com @evil.example.com", "https:", "https:///x", "http://", "https:/example.org", "https:example.org", "tel:1", "example.org",
            "https://example.org:80x/", "https://example.org:/", "https://[::1", "https://[evil.example.com]/", "https://a_b.\u200d.de", "https://-a.de", "https://a..b",
            "https://xn--a.de", "https://good.example.com%2f@evil.example.com", "https://good%2eexample.com/", "https://a\u05d0.de", "http://2130706433/", "http://0x7f.1", "http://127.0.0.010"
        )) assertNull(address, link(address))
    }

    /** The words of the places that the bar shows, or of all that the panel above it does. */
    private fun tools(id: Int = R.id.toolBar): List<TextView> = view<ViewGroup>(id).run {
        if (isShown) descendants.filterIsInstance<TextView>().filter { it.isShown && it.isClickable }.toList() else emptyList()
    }

    private fun tool(label: Int, id: Int = R.id.toolBar) = tools(id).first { it.text == activity.getString(label) }

    /** The cursor is set. */
    private fun Page.touch(undo: Boolean = false) {
        say("state") { put("selection", JSONArray(listOf(0, 0))).put("undo", undo).put("redo", false) }
        idle()
    }

    private fun chosenView() = view<TabLayout>(R.id.viewSwitch).run { if (isShown) getTabAt(selectedTabPosition)?.text?.toString() else null }

    @Test
    fun markdownIsWrittenAndFormattedAndSeenBoth() {
        val file = textFile("a.md", "eins".toByteArray())
        val page = open(file)
        val (plain, formatted) = listOf(R.string.text_editor_plain, R.string.text_editor_formatted).map(activity::getString)
        fun shown() = page.taken("look").last().getJSONObject("look").getString("view")
        assertEquals("write", page.taken("open").single().getJSONObject("look").getString("view"))
        assertEquals(plain, chosenView())
        assertEquals("no tools before one writes", emptyList<TextView>(), tools())
        page.touch()
        assertEquals(listOf(R.string.text_editor_heading, R.string.text_editor_bold, R.string.text_editor_list, R.string.text_editor_task, R.string.page_form_more)
            .map(activity::getString), tools().map { it.text })
        tool(R.string.text_editor_bold).performClick()
        assertEquals("bold", page.taken("do").single().getString("name"))
        assertFalse("a phone has no room for both", menu.findItem(R.id.action_beside).isVisible)

        choose(R.id.action_find)
        view<View>(R.id.formattedViewButton).performClick()
        assertEquals("read", shown())
        assertEquals(formatted, chosenView())
        assertFalse(view<View>(R.id.toolBar).isShown || view<View>(R.id.findBar).isShown)
        for (id in listOf(R.id.action_find, R.id.action_go_to_line, R.id.action_wrap, R.id.action_undo)) assertFalse(menu.findItem(id).isVisible)
        // A task ticked there is a change like any other, but nothing that one writes.
        page.type(0, 0, "x")
        page.touch(undo = true)
        assertEquals("*a.md", activity.title.toString())
        assertFalse(view<View>(R.id.toolBar).isShown)

        RuntimeEnvironment.setQualifiers("w915dp-h700dp-land")
        controllers.last().recreate()
        page.listen()
        val turned = page()
        assertEquals("read", turned.listen().taken("open").last().getJSONObject("look").getString("view"))
        idle()
        assertEquals("xeins", turned.text)
        assertEquals("it stands in the title bar here", formatted, chosenView())
        assertEquals(view<View>(R.id.toolbar), view<View>(R.id.viewSwitch).parent)
        choose(R.id.action_beside)
        assertEquals("both", turned.taken("look").last().getJSONObject("look").getString("view"))
        turned.touch()
        assertTrue(menu.findItem(R.id.action_beside).isChecked && view<View>(R.id.toolBar).isShown)
        choose(R.id.action_beside)
        assertEquals("write", turned.taken("look").last().getJSONObject("look").getString("view"))
    }

    @Test
    fun onlyWhatHasAnotherViewHasTheSwitch() {
        for ((name, has) in listOf("a.txt" to false, "a.kt" to false, "a.log" to false, "a.md" to true, "a.json" to true, "a.xml" to true, "a.csv" to true)) {
            open(textFile(name, "1".toByteArray()))
            assertEquals(name, has, view<View>(R.id.viewSwitch).isShown)
        }
    }

    /** A long Markdown file is there to be read; what was chosen once counts more. */
    @Test
    fun aFileIsOpenedInWhatItWasLastSeenIn() = remembering {
        TextViewStore(RuntimeEnvironment.getApplication()).clear()
        fun viewOf(file: File): String {
            launchLocal(file)
            return page().listen().taken("open").last().getJSONObject("look").getString("view").also { idle() }
        }
        val (long, short, code) = listOf("lang.md" to "Wort ".repeat(400), "kurz.md" to "Milch", "a.json" to "[${"1,".repeat(2000)}1]")
            .map { (name, text) -> textFile(name, text.toByteArray()) }
        assertEquals("read", viewOf(long))
        assertEquals(activity.getString(R.string.text_editor_formatted), chosenView())
        view<View>(R.id.textViewButton).performClick()
        assertEquals("write", viewOf(short))
        assertEquals("write", viewOf(code))
        view<View>(R.id.formattedViewButton).performClick()
        FilePlaceStore.drain()
        assertEquals("write", viewOf(long))
        assertEquals("read", viewOf(code))
        // Who does not want to be remembered is not.
        try {
            Settings.TEXT_REMEMBER_EDITED.putValue(false)
            view<View>(R.id.textViewButton).performClick()
            viewOf(short)
            view<View>(R.id.formattedViewButton).performClick()
            FilePlaceStore.drain()
            assertNull(TextViewStore.viewOf(nameOf(nio(short))))
        } finally {
            Settings.TEXT_REMEMBER_EDITED.putValue(true)
        }
    }

    @Test
    fun eachKindHasItsOwnTools() {
        fun places(name: String, comments: Boolean = false): List<Int> {
            val page = open(textFile(name, "1".toByteArray()))
            page.say("kind") { put("comments", comments) }
            page.touch()
            val labels = listOf(R.string.text_editor_list, R.string.text_editor_task, R.string.text_editor_indent, R.string.text_editor_outdent,
                R.string.text_editor_brackets, R.string.text_editor_comment, R.string.page_form_more).associateBy(activity::getString)
            return tools().map { labels.getValue(it.text.toString()) }
        }
        val (indent, outdent, more) = Triple(R.string.text_editor_indent, R.string.text_editor_outdent, R.string.page_form_more)
        assertEquals(listOf(R.string.text_editor_list, R.string.text_editor_task, indent, outdent, more), places("a.txt"))
        assertEquals(listOf(indent, outdent, R.string.text_editor_brackets, R.string.text_editor_comment, more), places("a.kt", comments = true))
        assertEquals(listOf(indent, outdent, R.string.text_editor_brackets, more), places("a.json"))
    }

    /** What the page may load and what is in it: nothing with an address of its own. */
    @Test
    fun theBuiltPageNamesNoAddress() {
        val assets = File("src/main/assets/text-editor")
        assertEquals(listOf("editor.js", "index.html"), assets.list()!!.sorted())
        val script = File(assets, "editor.js").readText()
        val addresses = Regex("""(?:https?|wss?)://\w""").findAll(script).map { script.substring(it.range.first).take(40) }.toList()
        // The second is where marked asks for its errors to be reported, in the text of an error.
        assertTrue("$addresses", addresses.all { it.startsWith("http://www.w3.org/") || it.startsWith("https://github.com/markedjs/marked.") })
        for (word in listOf("fetch(", "XMLHttpRequest", "WebSocket", "eval(", "new Function", "importScripts")) assertFalse(word, word in script)
    }

    private fun <T : View> view(id: Int): T = activity.findViewById(id)

    private fun choose(id: Int) {
        menu.performIdentifierAction(id, 0)
        idle()
    }

    private fun Page.found(index: Int, count: Int, valid: Boolean = true, more: Boolean = false) {
        say("found") { put("valid", valid).put("index", index).put("count", count).put("more", more) }
        idle()
    }

    @Test
    fun findingAsksThePageAndSaysWhatCameOfIt() {
        val page = open(textFile("a.txt", "eins zwei".toByteArray()))
        page.say("state") { put("selection", JSONArray(listOf(9, 5))).put("undo", false).put("redo", false) }
        choose(R.id.action_find)
        assertTrue(view<View>(R.id.findBar).isShown)
        assertEquals("what is selected is looked for", "zwei", view<EditText>(R.id.findEdit).text.toString())
        view<EditText>(R.id.findEdit).setText("ei")
        view<View>(R.id.findCaseButton).performClick()
        view<View>(R.id.findExpressionButton).performClick()
        page.taken("find").last().run {
            assertTrue(getBoolean("jump"))
            assertEquals("ei true false true", getJSONObject("query").run {
                "${getString("search")} ${get("caseSensitive")} ${get("wholeWord")} ${get("regexp")}"
            })
        }
        page.found(1, 2)
        assertEquals("1/2", view<TextView>(R.id.findCountText).text.toString())
        page.found(0, 1000, more = true)
        assertTrue(view<TextView>(R.id.findCountText).text.endsWith("+"))
        page.found(0, 0)
        assertEquals(activity.getString(R.string.text_editor_no_match), view<TextView>(R.id.findCountText).text.toString())
        assertFalse(view<View>(R.id.findNextButton).isEnabled)
        page.found(0, 0, valid = false)
        assertEquals(activity.getString(R.string.text_editor_bad_expression), view<TextView>(R.id.findCountText).text.toString())
        page.found(1, 2)
        view<View>(R.id.findNextButton).performClick()
        view<View>(R.id.findPreviousButton).performClick()
        view<EditText>(R.id.findEdit).onEditorAction(EditorInfo.IME_ACTION_SEARCH)
        assertEquals(listOf("next", "previous", "next"), page.taken("do").map { it.getString("name") })
    }

    @Test
    fun replacingIsAChangeLikeAnyOther() {
        val file = textFile("a.txt", "eins\r\nzwei\r\n".toByteArray())
        val page = open(file)
        choose(R.id.action_find)
        assertFalse(view<View>(R.id.replaceRow).isShown)
        view<View>(R.id.findReplaceButton).performClick()
        view<EditText>(R.id.findEdit).setText("ei")
        view<EditText>(R.id.replaceEdit).setText("EI")
        page.taken("find").last().run {
            assertFalse("only a new search moves on", getBoolean("jump"))
            assertEquals("EI", getJSONObject("query").getString("replace"))
        }
        page.found(1, 2)
        view<View>(R.id.replaceAllButton).performClick()
        assertEquals("replaceAll", page.taken("do").last().getString("name"))
        // More places than are told one by one: the page sends the whole text.
        page.text = "EIns\r\nzwEI\r\n"
        page.say("text") { put("text", page.text) }
        idle()
        assertEquals("*a.txt", activity.title.toString())
        save(page)
        runJobs { file.readText() == "EIns\r\nzwEI\r\n" }
    }

    @Test
    fun backClosesTheFindBarBeforeItAsksAboutTheText() {
        val page = open(textFile("a.txt", "eins".toByteArray()))
        page.type(0, 0, "x")
        choose(R.id.action_find)
        view<EditText>(R.id.findEdit).setText("ei")
        controllers.last().recreate()
        page.listen()
        val turned = page().listen()
        assertTrue("still open after the phone was turned", view<View>(R.id.findBar).isShown)
        assertEquals("ei", turned.taken("find").last().getJSONObject("query").getString("search"))
        activity.onBackPressedDispatcher.onBackPressed()
        idle()
        assertFalse(view<View>(R.id.findBar).isShown)
        assertTrue("nothing is looked for any more", turned.taken("find").last().isNull("query"))
        assertNull(ShadowDialog.getLatestDialog())
        activity.onBackPressedDispatcher.onBackPressed()
        idle()
        turned.listen()
        assertTrue(ShadowDialog.getLatestDialog().isShowing)
        assertFalse(activity.isFinishing)
    }

    @Test
    fun notesAndCodeKeepTheirOwnNumbersWrappingAndSize() {
        fun Page.look(type: String = "look") = taken(type).last().getJSONObject("look").run { Triple(getBoolean("numbers"), getBoolean("wrap"), getDouble("size")) }
        fun size(name: String) = menu.findItem(R.id.action_text_size).subMenu!!.let { sizes -> (0 until sizes.size()).map(sizes::getItem).first { it.title == name } }
        try {
            val notes = open(textFile("a.md", "eins".toByteArray()))
            val (numbers, wrap, usual) = notes.look("open")
            assertEquals("a note is a sheet of paper", false to true, numbers to wrap)
            choose(R.id.action_line_numbers)
            activity.supportFragmentManager.fragments.first().onOptionsItemSelected(size("24"))
            assertEquals(Triple(true, true, 24.0), notes.look())
            assertTrue(size("24").isChecked && menu.findItem(R.id.action_line_numbers).isChecked)

            for (name in listOf("b.kt", "b.json", "b.xml", "b.yml", "b.log", "b.csv")) {
                assertEquals(name, Triple(true, false, usual), open(textFile(name, "eins".toByteArray())).look("open"))
            }
            val code = open(textFile("c.kt", "eins".toByteArray()))
            choose(R.id.action_wrap)
            assertTrue(menu.findItem(R.id.action_wrap).isChecked)
            // Two fingers.
            code.say("size") { put("size", 17.4) }
            idle()
            assertEquals(Triple(true, true, 17.0), code.look())
            assertEquals("the page still shows the same text", "eins", field.text.toString())
            assertEquals(Triple(true, true, 24.0), open(textFile("d.md", "eins".toByteArray())).look("open"))
        } finally {
            forgetLooks()
        }
    }

    /** What was set when there was one setting for everything goes on for both. */
    @Test
    fun whatWasTurnedOffBeforeStaysOffForAll() {
        try {
            Settings.TEXT_EDITOR_LINE_NUMBERS.putValue(false)
            Settings.TEXT_EDITOR_WRAP.putValue(false)
            Settings.TEXT_EDITOR_TEXT_SIZE.putValue(20)
            for (name in listOf("a.md", "a.kt")) open(textFile(name, "eins".toByteArray())).taken("open").single().getJSONObject("look").run {
                assertFalse(name, getBoolean("numbers") || getBoolean("wrap"))
                assertEquals(name, 20.0, getDouble("size"), 0.01)
            }
        } finally {
            forgetLooks()
        }
    }

    private fun forgetLooks() {
        Settings.TEXT_EDITOR_LINE_NUMBERS.putValue(true)
        Settings.TEXT_EDITOR_NOTE_LINE_NUMBERS.putValue(false)
        Settings.TEXT_EDITOR_WRAP.putValue(true)
        Settings.TEXT_EDITOR_CODE_WRAP.putValue(false)
        for (size in listOf(Settings.TEXT_EDITOR_TEXT_SIZE, Settings.TEXT_EDITOR_NOTE_TEXT_SIZE, Settings.TEXT_EDITOR_CODE_TEXT_SIZE)) size.putValue(0)
    }

    /** The keyboard corrects words in notes, never in code or in a file nobody knows the kind of. */
    @Test
    fun onlyNotesAreProse() {
        shadowOf(android.webkit.MimeTypeMap.getSingleton()).run {
            addExtensionMimeTypeMapping("txt", "text/plain")
            addExtensionMimeTypeMapping("md", "text/markdown")
        }
        for ((name, prose) in listOf("a.txt" to true, "a.md" to true, "a.log" to false, "a.kt" to false, "a.json" to false,
            "a.xyz" to false, "Makefile" to false)) {
            assertEquals(name, prose, open(textFile(name, "x".toByteArray())).taken("open").single().getJSONObject("look").getBoolean("prose"))
        }
    }

    @Test
    fun aLineIsGoneToByItsNumber() {
        val page = open(textFile("a.txt", "1\r\n2\r3\n4".toByteArray()))
        page.say("key") { put("key", "line") }
        idle()
        val dialog = ShadowDialog.getLatestDialog() as AlertDialog
        val number = dialog.findViewById<EditText>(R.id.nameEdit)!!
        assertEquals("1", number.text.toString())
        number.setText("99")
        controllers.last().windowFocusChanged(false)
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        idle()
        assertFalse("no keyboard for a window that has no focus yet", isKeyboardShown)
        controllers.last().windowFocusChanged(true)
        idle()
        page.taken("do").last { it.getString("name") == "line" }.run { assertEquals(4, getInt("argument")) }
        assertTrue("one writes on at once", isKeyboardShown)
    }

    /** Where the keyboard was not there before, it does not stay behind (S21, 29.12.2026: half of it did). */
    @Test
    fun aLineNotGoneToLeavesNoKeyboard() {
        val page = open(textFile("a.txt", "1\n2".toByteArray()))
        page.say("key") { put("key", "line") }
        idle()
        page.webView.showSoftInput()
        controllers.last().windowFocusChanged(false)
        assertTrue(isKeyboardShown)
        (ShadowDialog.getLatestDialog() as AlertDialog).getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
        controllers.last().windowFocusChanged(true)
        idle()
        assertFalse(isKeyboardShown)
        assertTrue(page.taken("do").none { it.getString("name") == "line" })
    }

    private val isKeyboardShown
        get() = shadowOf(activity.getSystemService(InputMethodManager::class.java)).isSoftInputVisible

    @Test
    fun linesAreCountedLikeThePageDoes() {
        for ((text, count) in listOf("" to 1, "a" to 1, "a\n" to 2, "a\r\n" to 2, "\r\r\n\n" to 4, "\n\r" to 3)) {
            assertEquals(text, count, lineCount(text))
        }
    }

    @Test
    fun morePutsAllOtherToolsAboveTheBar() {
        val page = open(textFile("a.md", "eins".toByteArray()))
        page.touch()
        tool(R.string.page_form_more).performClick()
        idle()
        val undo = tool(R.string.image_editor_undo, R.id.toolPanel)
        assertFalse(undo.isEnabled)
        page.touch(undo = true)
        assertTrue(undo.isEnabled)
        undo.performClick()
        tools(R.id.toolPanel).first { it.text == "{" }.performClick()
        assertEquals(listOf("undo null", "insert {"), page.taken("do").map { "${it.getString("name")} ${it.opt("argument")}" })
        assertTrue("one goes on with the next sign", view<View>(R.id.toolPanel).isShown)
        val size = field.textSize
        try {
            tool(R.string.text_editor_bigger, R.id.toolPanel).performClick()
            assertTrue(field.textSize > size)
            tool(R.string.text_editor_smaller, R.id.toolPanel).performClick()
            assertTrue(field.textSize <= size)
        } finally {
            forgetLooks()
        }
        activity.onBackPressedDispatcher.onBackPressed()
        idle()
        assertFalse("back closes the panel first", view<View>(R.id.toolPanel).isShown || activity.isFinishing)
        assertTrue(view<View>(R.id.toolBar).isShown)
        tool(R.string.page_form_more).performClick()
        tool(R.string.text_editor_table, R.id.toolPanel).performClick()
        idle()
        assertEquals("table", page.taken("do").last().getString("name"))
        assertFalse("then one types", view<View>(R.id.toolPanel).isShown)
        assertTrue(isKeyboardShown)
    }

    /** On a phone held sideways the keyboard needs the bar's place. */
    @Test
    fun withoutRoomForTheToolsTheMenuTakesBack() {
        RuntimeEnvironment.setQualifiers("w915dp-h412dp-land")
        val page = open(textFile("a.txt", "eins".toByteArray()))
        page.touch()
        assertFalse(view<View>(R.id.toolBar).isShown)
        assertTrue(menu.findItem(R.id.action_undo).isVisible)
        choose(R.id.action_undo)
        assertEquals("undo", page.taken("do").last().getString("name"))
    }

    @Test
    fun ctrlSSaves() {
        val file = textFile("a.txt", "eins".toByteArray())
        val page = open(file)
        page.type(0, 0, "x")
        page.say("key") { put("key", "save") }
        idle()
        page.listen()
        runJobs { file.readText() == "xeins" }
    }

    @Test
    fun withoutThePageNothingIsOfferedThatNeedsIt() {
        every { chromiumVersion(any()) } returns 0
        launch(textFile("a.txt", "eins".toByteArray()))
        idleMainUntil { field?.isShown == true }
        for (id in listOf(R.id.action_find, R.id.action_go_to_line, R.id.action_line_numbers, R.id.action_wrap, R.id.action_undo)) {
            assertFalse(menu.findItem(id).isVisible)
        }
        assertTrue(menu.findItem(R.id.action_text_size).isVisible)
    }

    // What the page shows and has not told yet: the tests set [Page.text] and send no change.

    private val dialogText: String?
        get() = ShadowDialog.getLatestDialog()?.takeIf { it.isShowing }?.findViewById<TextView>(android.R.id.message)?.text?.toString()

    private fun Page.latin() {
        val latin = menu.findItem(R.id.action_encoding).subMenu!!.let { menu ->
            (0 until menu.size()).map(menu::getItem).first { it.titleCondensed == "ISO-8859-1" }
        }
        activity.supportFragmentManager.fragments.first().onOptionsItemSelected(latin)
        idleMainUntil { listen(); activity.findViewById<View>(R.id.pagePane).isShown && field.text.toString() == text }
    }

    @Test
    fun aLetterOnItsWaySurvivesTurningThePhone() {
        val file = textFile("a.txt", "eins".toByteArray())
        val before = open(file)
        before.text = "eins!"
        controllers.last().recreate()
        before.listen()
        val after = page().listen()
        assertEquals("eins!", after.text)
        assertEquals("eins!", field.text.toString())
        assertEquals("*a.txt", activity.title.toString())
        assertTrue(isPageShown)
        save(after)
        runJobs { file.readText() == "eins!" }
    }

    @Test
    fun aPageThatDoesNotAnswerHoldsUpNobodyWhoTurnsThePhone() {
        val before = open(textFile("a.txt", "eins".toByteArray()))
        before.type(4, 4, " zwei")
        before.answers = false
        controllers.last().recreate()
        before.listen()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(6))
        assertEquals("eins zwei", page().listen().text)
        assertTrue(isPageShown)
    }

    @Test
    fun aLetterOnItsWaySurvivesTheEndOfTheProcess() {
        for (late in listOf(false, true)) {
            val file = textFile("$late.txt", "eins".toByteArray())
            val before = open(file)
            before.text = "eins!"
            controllers.last().pause()
            if (!late) before.listen()
            val state = Bundle()
            controllers.last().stop().saveInstanceState(state)
            // Later than the state, before the process ends.
            before.listen()
            controllers.last().destroy()
            launch(file, state)
            idleMainUntil { page().listen().text == "eins!" }
            assertEquals("late: $late", "*$late.txt", activity.title.toString())
            assertEquals("eins", file.readText())
        }
    }

    @Test
    fun whatWasSavedLateIsNotTakenForNewer() {
        val file = textFile("a.txt", "eins".toByteArray())
        val page = open(file)
        page.text = "eins!"
        controllers.last().pause().stop().saveInstanceState(Bundle())
        page.listen()
        controllers.last().restart().start().resume()
        page.type(0, 5, "zwei")
        save(page)
        runJobs { file.readText() == "zwei" && activity.title.toString() == "a.txt" }
        val state = Bundle()
        controllers.last().pause().stop().saveInstanceState(state)
        page.listen()
        controllers.last().destroy()
        launch(file, state)
        assertEquals("zwei", page().listen().text)
        assertEquals("a.txt", activity.title.toString())
    }

    /** What is registered after the keyboard's own callback lies above it, and back would no longer close the keyboard. */
    @Test
    fun backIsInOneHandFromTheStart() {
        val page = open(textFile("a.txt", "eins".toByteArray()))
        assertTrue(activity.onBackPressedDispatcher.hasEnabledCallbacks())
        page.type(0, 0, "x")
        save(page)
        runJobs { activity.title.toString() == "a.txt" }
        assertTrue(activity.onBackPressedDispatcher.hasEnabledCallbacks())
    }

    @Test
    fun backAsksThePageBeforeItLeaves() {
        for (leave in listOf<() -> Unit>({ activity.onBackPressedDispatcher.onBackPressed() }, { activity.onSupportNavigateUp() })) {
            val page = open(temp.newFile().apply { writeText("eins") })
            page.text = "eins!"
            leave()
            idle()
            page.listen()
            assertFalse(activity.isFinishing)
            assertEquals(activity.getString(R.string.text_editor_close_message), dialogText)
            ShadowDialog.getLatestDialog().dismiss()
        }
        launch(temp.newFile().apply { writeText("eins") })
        page()
        activity.onBackPressedDispatcher.onBackPressed()
        idle()
        assertTrue("nobody waits for a page that is not there yet", activity.isFinishing)
        val unchanged = open(temp.newFile().apply { writeText("eins") })
        activity.onBackPressedDispatcher.onBackPressed()
        idle()
        unchanged.listen()
        assertTrue(activity.isFinishing)
    }

    @Test
    fun reloadingAndAnotherEncodingAskThePageFirst() {
        val file = textFile("a.txt", "eins".toByteArray())
        val page = open(file)
        page.text = "eins!"
        file.writeText("neu")
        choose(R.id.action_reload)
        page.listen()
        assertEquals(activity.getString(R.string.text_editor_reload_message), dialogText)
        ShadowDialog.getLatestDialog().dismiss()
        assertEquals("eins!", field.text.toString())

        val other = open(textFile("b.txt", "eins".toByteArray()))
        other.text = "eins!"
        other.latin()
        assertEquals("eins!", field.text.toString())
        assertEquals("eins!", other.text)
        assertEquals("*b.txt", activity.title.toString())
    }

    @Test
    fun typingDuringALossySaveStays() {
        val file = textFile("latin.txt", "a".toByteArray(Charsets.ISO_8859_1))
        val page = open(file)
        page.latin()
        page.type(1, 1, "€")
        save(page)
        (ShadowDialog.getLatestDialog() as AlertDialog).getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
        idle()
        page.listen()
        val generation = page.generation
        page.text = "a€!"
        val service = Robolectric.buildService(FileJobService::class.java).create()
        idleMainUntil { FileJobService.runningJobCount == 0 && file.exists() && file.readText(Charsets.ISO_8859_1) == "a?" }
        idle()
        service.destroy()
        page.change(2, 2, "!", 3, generation)
        page.listen()
        assertEquals("a€!", page.text)
        assertEquals("a€!", field.text.toString())
        assertEquals("*latin.txt", activity.title.toString())
    }

    @Test
    fun homeDoesNotThrowUnsavedTextAway() {
        val page = open(textFile("a.txt", "alt".toByteArray()))
        page.type(0, 3, "wichtig")
        fun home() {
            choose(R.id.action_home)
            page.listen()
        }
        home()
        idleMainUntil { dialogText != null || shadowOf(activity).peekNextStartedActivity() != null }
        assertNull(shadowOf(activity).peekNextStartedActivity())
        assertEquals(activity.getString(R.string.text_editor_close_message), dialogText)
        (ShadowDialog.getLatestDialog() as AlertDialog).getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
        idleMainUntil { shadowOf(activity).peekNextStartedActivity() != null }
        assertEquals(me.zhanghai.android.files.viewer.text.home.TextLauncherActivity::class.java.name,
            shadowOf(activity).nextStartedActivity.component!!.className)
    }

    @Test
    fun homeAndOpenOrdoAreSeparateDestinations() {
        val page = open(textFile("a.txt", "alt".toByteArray()))
        val items = menu.children.toList()
        assertEquals(items.indexOf(menu.findItem(R.id.action_home)) + 1, items.indexOf(menu.findItem(R.id.action_open_ordo)))
        assertEquals(activity.getString(R.string.text_open_ordo), menu.findItem(R.id.action_open_ordo).title)
        page.type(0, 3, "wichtig")
        choose(R.id.action_open_ordo)
        page.listen()
        idleMainUntil { dialogText != null }
        assertNull(shadowOf(activity).peekNextStartedActivity())
        (ShadowDialog.getLatestDialog() as AlertDialog).getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
        idleMainUntil { shadowOf(activity).peekNextStartedActivity() != null }
        assertTrue(shadowOf(activity).nextStartedActivity.component!!.className.startsWith("me.zhanghai.android.files.home."))
    }

    @Test
    fun homeFindsALetterOnItsWayAndIsFreeWithoutOne() {
        val page = open(textFile("a.txt", "alt".toByteArray()))
        page.text = "alt!"
        choose(R.id.action_home)
        page.listen()
        idleMainUntil { dialogText != null }
        ShadowDialog.getLatestDialog().dismiss()
        assertNull(shadowOf(activity).peekNextStartedActivity())

        val unchanged = open(textFile("b.txt", "alt".toByteArray()))
        choose(R.id.action_home)
        unchanged.listen()
        idleMainUntil { shadowOf(activity).peekNextStartedActivity() != null }
    }

    @Test
    fun aSaveWaitingForThePageIsNotSetFreeByAnotherText() {
        val file = textFile("a.txt", "alt".toByteArray())
        val page = open(file)
        page.type(3, 3, "!")
        page.answers = false
        save(page)
        file.writeText("neu")
        val stamp = file.lastModified() - 60_000
        assertTrue(file.setLastModified(stamp))
        // Answers neither the save nor the text that replaces it.
        (activity.supportFragmentManager.fragments.first() as TextEditorFragment).reload()
        idleMainUntil { page.listen().text == "neu" }
        assertNothingIsWritten(file, "neu".toByteArray())
        assertEquals(stamp, file.lastModified())
    }

    @Test
    fun nothingIsSavedBeforeThePageShowsTheText() {
        val file = textFile("a.txt", "eins".toByteArray())
        val stamp = file.lastModified() - 60_000
        assertTrue(file.setLastModified(stamp))
        launch(file)
        val page = page()
        menu.performIdentifierAction(R.id.action_save, 0)
        idle()
        assertNothingIsWritten(file, "eins".toByteArray())
        assertEquals("not written again either", stamp, file.lastModified())
        // Once it does, the save that waits goes on.
        page.listen()
        runJobs { file.lastModified() != stamp }
    }

    /** An unsaved text in Latin-1 whose file is gone, at the point where a new name has been chosen. */
    private fun draftWithoutItsFile(): Pair<Page, (File) -> Unit> {
        val file = textFile("weg.txt", "Preis".toByteArray())
        open(file).apply {
            latin()
            type(5, 5, " 10")
        }
        val state = Bundle()
        controllers.last().pause().stop().saveInstanceState(state).destroy()
        assertTrue(file.delete())
        launch(file, state)
        val page = page()
        idleMainUntil { page.listen().text == "Preis 10" }
        save(page)
        val picker = shadowOf(activity).nextStartedActivityForResult
        assertEquals(Intent.ACTION_CREATE_DOCUMENT, picker.intent.action)
        return page to { target ->
            shadowOf(activity).receiveResult(
                picker.intent, android.app.Activity.RESULT_OK, Intent().apply { extraPath = nio(target) }
            )
            idle()
        }
    }

    @Test
    fun saveAsAsksAgainAboutWhatWasTypedMeanwhile() {
        val (page, choose) = draftWithoutItsFile()
        val target = File(temp.root, "neu.txt")
        page.text = "Preis 10 €"
        choose(target)
        idleMainUntil {
            page.listen()
            dialogText != null || target.exists()
        }
        assertEquals(activity.getString(R.string.text_editor_lossy_save_message), dialogText)
        assertFalse(target.exists())
        (ShadowDialog.getLatestDialog() as AlertDialog).getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
        idle()
        page.listen()
        runJobs { target.exists() && target.readText(Charsets.ISO_8859_1) == "Preis 10 ?" }
    }

    @Test
    fun saveAsLeavesAFileThatAppearedMeanwhile() {
        val (page, choose) = draftWithoutItsFile()
        val target = File(temp.root, "neu.txt")
        choose(target)
        // The page has not answered yet.
        idleMainUntil { true }
        Thread.sleep(200)
        idle()
        target.writeText("fremd")
        page.listen()
        val service = Robolectric.buildService(FileJobService::class.java).create()
        idleMainUntil { FileJobService.runningJobCount == 1 }
        repeat(20) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
            Thread.sleep(5)
        }
        assertEquals("it waits for an answer", 1, FileJobService.runningJobCount)
        assertEquals("fremd", target.readText())
        assertEquals("Preis 10", field.text.toString())
        service.destroy()
    }

    @Test
    fun aMessageIsCheckedBeforeItChangesAnything() {
        val page = open(textFile("a.txt", "eins".toByteArray()))
        page.answers = false
        page.say("read") { put("id", 999).put("text", "falsch") }
        page.change(0, 0, "x", 77)
        page.say("change") {
            put("changes", JSONArray().put(JSONArray(listOf<Any>(0, 0, "x"))).put(JSONArray(listOf<Any>(3, 99, "y")))).put("length", 6)
        }
        idle()
        shadowOf(page.webView).webViewClient.onRenderProcessGone(page.webView, mockk(relaxed = true))
        idle()
        assertTrue(field.isShown)
        assertEquals("eins", field.text.toString())
        assertEquals("a.txt", activity.title.toString())
    }

    @Test
    fun aLostDraftIsSaid() {
        val drafts = File(RuntimeEnvironment.getApplication().noBackupFilesDir, "text-drafts")
        val file = textFile("a.txt", "eins".toByteArray())
        open(file).type(0, 4, "Zeile\n".repeat(50_000))
        val state = Bundle()
        controllers.last().pause().stop().saveInstanceState(state).destroy()
        TextDrafts.startAgain()
        assertTrue(drafts.listFiles()!!.isNotEmpty())
        drafts.listFiles()!!.forEach { assertTrue(it.delete()) }
        launch(file, state)
        assertEquals("eins", page().listen().text)
        assertTrue("$dialogText", dialogText != null)
    }

    // What outlives an editor. The paths of these tests are no files of the phone, so the rule for those is said yes to; it has a test of its own.

    private fun remembering(block: () -> Unit) {
        mockkStatic(::mayRemember)
        try {
            every { mayRemember(any(), any()) } returns true
            block()
        } finally {
            unmockkStatic(::mayRemember)
        }
    }

    private fun launchLocal(file: File, document: Boolean = false) {
        if (document) {
            TextEditorActivity.openDocument(RuntimeEnvironment.getApplication(), nio(file))
            controllers += Robolectric.buildActivity(TextEditorActivity::class.java, shadowOf(RuntimeEnvironment.getApplication()).nextStartedActivity)
        } else {
            val intent = Intent(RuntimeEnvironment.getApplication(), TextEditorActivity::class.java)
            intent.extraPath = nio(file)
            TextEditorActivity.markInternal(intent)
            controllers += Robolectric.buildActivity(TextEditorActivity::class.java, intent)
        }
        controllers.last().setup()
    }

    private fun draftOf(file: File) = TextDrafts.find(nio(file)).singleOrNull()?.let { TextDrafts.read(it.id) }

    private fun lineOf(file: File): Int? = TextPlaceStore(RuntimeEnvironment.getApplication()).read(nameOf(nio(file)))

    /** Swiped away with unsaved text: opened again, by whichever way, it is there, says so, and can be saved. */
    @Test
    fun unsavedTextOutlivesItsEditor() = remembering {
        val file = textFile("a.txt", "eins\r\nzwei\r\n".toByteArray())
        launchLocal(file)
        page().listen().run {
            type(6, 6, "neu ")
            say("state") { put("selection", JSONArray(listOf(10, 10))).put("undo", true).put("redo", false) }
        }
        idle()
        controllers.last().pause().stop().destroy()
        assertEquals("eins\r\nneu zwei\r\n", draftOf(file)!!.text)
        assertEquals(1, draftOf(file)!!.line)
        assertEquals("eins\r\nzwei\r\n", file.readText())
        FilePlaceStore.drain()
        assertEquals(1, lineOf(file))

        launchLocal(file)
        val again = page().listen()
        assertEquals("eins\r\nneu zwei\r\n", again.text)
        assertEquals(activity.getString(R.string.text_editor_draft_back), ShadowToast.getTextOfLatestToast())
        assertEquals("*a.txt", activity.title.toString())
        assertEquals("at the line it was left at", 6, field.selectionStart)
        save(again)
        runJobs { file.readText() == "eins\r\nneu zwei\r\n" }
        idleMainUntil { draftOf(file) == null }
        controllers.last().pause().stop().destroy()
        assertNull("saved: nothing is kept", draftOf(file))
    }

    /** "Save as": the new file has it, the old one keeps nothing of it. */
    @Test
    fun aTextSavedUnderAnotherNameLeavesNoDraftOfTheOldOne() = remembering {
        val (page, saveAs) = draftWithoutItsFile()
        val old = File(temp.root, "weg.txt")
        controllers.last().pause().stop()
        assertEquals("Preis 10", draftOf(old)!!.text)
        controllers.last().start().resume()
        val target = File(temp.root, "neu.txt")
        saveAs(target)
        runJobs {
            page.listen()
            target.isFile && target.readText() == "Preis 10"
        }
        idleMainUntil { draftOf(old) == null }
        assertNull(draftOf(target))
    }

    /** From the moment a file moves into the vault no copy of its text is written; if it stays, nothing of the text is lost. */
    @Test
    fun noDraftIsKeptOnTheWayIntoTheVault() = remembering {
        val file = textFile("a.txt", "eins".toByteArray())
        val draft = TextDraft(TextOrigin(nameOf(nio(file)), null, null, 0, null), "UTF-8", 0, "zwei")
        val kept = File(RuntimeEnvironment.getApplication().noBackupFilesDir, "text-drafts")
        repeat(50) { round ->
            TextEditorActivity.prepareVaultMove(nio(file))
            // An editor that is left right now.
            TextDrafts.keep("a") { draft }
            TextDrafts.drain()
            assertEquals("nothing on the disk", emptyList<String>(), kept.list().orEmpty().toList())
            assertTrue("it is known all the same", TextDrafts.holds(nio(file)).isNotEmpty())
            TextEditorActivity.finishVaultMove(nio(file), round % 2 == 0)
            assertEquals(if (round % 2 == 0) null else "zwei", draftOf(file)?.text)
            TextDrafts.forget("a")
            // Asked for just before: it is found, and the move is refused.
            TextDrafts.keep("a") { draft }
            val refused = runCatching { TextEditorActivity.prepareVaultMove(nio(file)) }.exceptionOrNull()
            assertTrue("$round: $refused", refused is UnsavedTextException)
            assertEquals("zwei", draftOf(file)!!.text)
            TextDrafts.forget("a")
        }
    }

    /** A picture that has gone into the vault is not shown any longer; one that stayed out is no reason to load them all again. */
    @Test
    fun thePreviewLetsGoOfAPictureThatWentIntoTheVault() {
        val page = open(textFile("bericht.md", "![Befund](befund.jpg)".toByteArray()))
        val picture = nio(textFile("befund.jpg", byteArrayOf(1)))
        for (moves in listOf(false, true)) {
            TextEditorActivity.prepareVaultMove(picture)
            TextEditorActivity.finishVaultMove(picture, moves)
            idle()
            assertEquals("$moves", if (moves) 1 else 0, page.taken("pictures").size)
        }
        assertFalse(activity.isFinishing)
    }

    /** The page has built its preview, but the app has not heard of it yet. */
    @Test
    fun thePreviewLetsGoOfAPictureAlsoWhileItIsOpened() {
        launch(textFile("bericht.md", "![Befund](befund.jpg)".toByteArray()))
        val page = page()
        page.answers = false
        page.listen()
        val picture = nio(textFile("befund.jpg", byteArrayOf(1)))
        TextEditorActivity.prepareVaultMove(picture)
        TextEditorActivity.finishVaultMove(picture, true)
        idle()
        page.say("opened") { put("text", page.text) }
        idle()
        assertEquals(1, page.taken("pictures").size)
    }

    /** Text that was typed into another version of the file is asked about, and stays whatever the answer is. */
    @Test
    fun aDraftOfAnotherVersionIsOnlyShownWhenItIsWanted() = remembering {
        for (wanted in listOf(false, true)) {
            val file = textFile("$wanted.txt", "eins".toByteArray())
            launchLocal(file)
            page().listen().type(4, 4, " zwei")
            controllers.last().pause().stop().destroy()
            file.writeText("ganz neu")
            launchLocal(file)
            val page = page().listen()
            assertEquals("ganz neu", page.text)
            assertEquals(activity.getString(R.string.text_editor_draft_ask), dialogText)
            // Turned meanwhile, it asks again.
            controllers.last().recreate()
            page.listen()
            val again = page().listen()
            idle()
            assertEquals(activity.getString(R.string.text_editor_draft_ask), dialogText)
            (ShadowDialog.getLatestDialog() as AlertDialog).getButton(if (wanted) AlertDialog.BUTTON_POSITIVE else AlertDialog.BUTTON_NEGATIVE).performClick()
            idleMainUntil { again.listen().text == if (wanted) "eins zwei" else "ganz neu" }
            idle()
            again.listen()
            val looks = again.sent.filter { it.has("look") }.map { it.getJSONObject("look").getBoolean("readOnly") }
            assertEquals("locked meanwhile, and free again: $looks", wanted to false, (true in looks) to looks.last())
            assertEquals("eins zwei", draftOf(file)!!.text)
            // What is typed into the file is a draft of its own.
            if (!wanted) again.type(0, 0, "x")
            controllers.last().pause().stop().destroy()
            TextDrafts.drain()
            assertEquals(if (wanted) listOf("eins zwei") else listOf("eins zwei", "xganz neu"),
                TextDrafts.find(nio(file)).map { TextDrafts.read(it.id)!!.text }.sorted())
        }
    }

    /** While a draft is on its way the keys of the bar write nothing, and what the page of the screen before still says is not taken for it. */
    @Test
    fun neitherTheBarNorALatePageReachesADraftThatIsTaken() = remembering {
        val file = textFile("a.txt", "eins".toByteArray())
        launchLocal(file)
        page().listen().type(4, 4, " zwei")
        controllers.last().pause().stop().destroy()
        file.writeText("ganz neu")
        launchLocal(file)
        val page = page().listen()
        page.answers = false
        (ShadowDialog.getLatestDialog() as AlertDialog).getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        idle()
        page.touch()
        tool(R.string.text_editor_list).performClick()
        assertEquals(emptyList<JSONObject>(), page.taken("do"))
        // The phone is turned, and only then the page answers, with a letter nobody had heard of.
        controllers.last().recreate()
        page.text = "ganz neu!"
        // It was asked before, and has kept the questions waiting. The next page waits for it.
        for (id in 1..8) page.say("read") { put("id", id).put("text", page.text) }
        idle()
        val again = page()
        idleMainUntil { again.listen().text == "eins zwei" }
        assertEquals("eins zwei", field.text.toString())
        controllers.last().pause().stop()
        TextDrafts.drain()
        assertEquals("the letter is a draft of its own", listOf("eins zwei", "ganz neu!"),
            TextDrafts.find(nio(file)).map { TextDrafts.read(it.id)!!.text }.sorted())
    }

    @Test
    fun textThatIsThrownAwayIsNotKept() = remembering {
        val file = textFile("a.txt", "eins".toByteArray())
        launchLocal(file, document = true)
        page().listen().type(0, 0, "x")
        controllers.last().pause().stop()
        assertEquals("xeins", draftOf(file)!!.text)
        controllers.last().start().resume()
        (activity.supportFragmentManager.fragments.first() as TextEditorFragment).finish()
        assertTrue(activity.isFinishing)
        assertEquals("back to the first page of Ordo Text", me.zhanghai.android.files.viewer.text.home.TextLauncherActivity::class.java.name,
            shadowOf(activity).nextStartedActivity.component!!.className)
        controllers.last().pause().stop().destroy()
        assertNull(draftOf(file))
    }

    /** Hidden files, the vault and what other apps hand over leave nothing behind. */
    @Test
    fun onlyFilesOfThePhoneThatAreInSightAreRemembered() {
        val file = Paths.get("/storage/emulated/0/Documents/a.txt")
        assertTrue(mayRemember(file, null))
        assertFalse(mayRemember(file, listOf("/storage/emulated/0")))
        for (path in listOf("/storage/emulated/0/.geheim/a.txt", "/storage/emulated/0/.a.txt", "/storage/emulated/0/.OrdoTrash/x/a.txt",
            RuntimeEnvironment.getApplication().filesDir.path + "/a.txt")) assertFalse(path, mayRemember(Paths.get(path), null))
        assertFalse(mayRemember(nio(File("/a.txt")), null))
    }

    @Test
    fun aLineIsFoundWhateverEndsTheOnesBefore() {
        val text = "a\r\nb\rc\n\nd"
        assertEquals(listOf(0, 3, 5, 7, 8, 8), (0..5).map { lineStart(text, it) })
        for (line in 0..4) assertEquals(line + 1, lineCount(text.substring(0, lineStart(text, line))))
    }

    /** A link into nowhere: there is no file whose name could stand there. */
    @Test
    fun withoutAFileTheEditorSaysItsOwnName() {
        controllers += Robolectric.buildActivity(
            TextEditorActivity::class.java, Intent(RuntimeEnvironment.getApplication(), TextEditorActivity::class.java)
        )
        controllers.last().setup()
        assertEquals("Ordo Text", activity.title.toString())
    }

    private companion object {
        const val SCHEME = "nio-test"
    }
}
