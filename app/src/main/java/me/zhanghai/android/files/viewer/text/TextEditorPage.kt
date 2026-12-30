/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.text

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.StrictMode
import android.text.Editable
import android.text.Selection
import android.util.Log
import android.view.ViewGroup
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebMessage
import android.webkit.WebMessagePort
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebViewAssetLoader
import java.io.InputStream
import java.util.UUID
import me.zhanghai.android.fastscroll.FastScrollWebView
import me.zhanghai.android.files.util.withDiskAccessAllowed
import org.json.JSONArray
import org.json.JSONObject

/**
 * The writing surface of the text editor: CodeMirror in a WebView that reaches nothing but its own two files
 * (utils/text-editor, docs/TEXT-EDITOR-SECURITY.md). The text itself stays in the app, in [text]: the page reports each
 * change at once, and nothing is shown or saved before the page has sent back exactly this text.
 */
internal class TextEditorPage private constructor(
    val webView: WebView, private val text: () -> Editable, private val listener: Listener, private val picture: (String) -> InputStream?
) {
    interface Listener {
        /** The page shows the text it was opened with. */
        fun onPageOpened()

        /** The page is gone or does not answer; [text] holds all that it reported. */
        fun onPageLost(wasOpen: Boolean)

        /** Ctrl and a letter on a keyboard: "save", "find" or "line". */
        fun onPageKey(key: String)

        fun onPageFound(found: Found)

        /** Something was written, or the cursor was set. */
        fun onPageHistory(canUndo: Boolean, canRedo: Boolean)

        /** Whether the language of the file has comments. */
        fun onPageKind(hasComments: Boolean)

        /** Two fingers have made the letters larger or smaller, in dp. */
        fun onPageTextSize(size: Float)

        /** A link in the preview was tapped. The [address] is the file's: it may be anything. */
        fun onPageLink(address: String)
    }

    /** What a search came to: the match selected (from 1, or 0 for none) of how many, or more than those. */
    class Found(val valid: Boolean, val index: Int, val count: Int, val more: Boolean)

    private val handler = Handler(Looper.getMainLooper())
    private val nonce = UUID.randomUUID().toString()
    private var port: WebMessagePort? = null
    private var queued: JSONObject? = null
    private var isLost = false
    private var isLeaving = false
    private var forgetsPictures = false

    // Counts the openings: what was typed into a text that has been replaced since does not count.
    private var generation = 0
    private var opening: String? = null
    private var lastRead = 0
    private val readers = mutableMapOf<Int, (Boolean) -> Unit>()
    // The questions that must not wait forever.
    private val urgent = mutableSetOf<Int>()

    var isOpen = false
        private set
    val isOpening get() = opening != null

    private val timeOut = Runnable { lose("no answer") }

    /** Shows [text], in place of anything shown before. */
    fun open(look: JSONObject) {
        if (isLost) return
        val content = text().toString()
        generation++
        isOpen = false
        opening = content
        // Whoever waited for the text before must not go on with another one.
        finishReaders(false)
        val message = JSONObject().put("type", "open").put("generation", generation).put("text", content)
            .put("selection", JSONArray(listOf(Selection.getSelectionStart(text()), Selection.getSelectionEnd(text())).map { maxOf(it, 0) }))
            .put("nonce", nonce).put("look", look)
        if (port != null) post(message) else queued = message
        handler.postDelayed(timeOut, OPEN_MILLIS)
    }

    fun setLook(look: JSONObject) {
        if (isOpen) post(JSONObject().put("type", "look").put("look", look))
    }

    /** A picture that the preview shows may be gone by now: all of them are asked for anew. */
    fun forgetPictures() {
        // The preview can be there before the page has said so.
        if (isOpening) forgetsPictures = true
        if (isOpen) post(JSONObject().put("type", "pictures"))
    }

    /** Looks for [query], or for nothing any more; with [jump] the next match is selected. */
    fun find(query: JSONObject?, jump: Boolean) {
        if (isOpen) post(JSONObject().put("type", "find").put("query", query ?: JSONObject.NULL).put("jump", jump))
    }

    /** Nothing is written by the app's own buttons either. */
    var isLocked = false

    /** One of the commands of main.js. */
    fun act(name: String, argument: Any? = null) {
        if (isOpen && !isLocked) post(JSONObject().put("type", "do").put("name", name).put("argument", argument))
    }

    /**
     * Has [then] run once [text] is exactly what the page shows, also while it is still being opened; with false when that
     * cannot be told. The page is given up for being late unless this is [patient], as in the background, where Android may
     * stop everything for hours.
     */
    fun read(patient: Boolean = false, then: (Boolean) -> Unit) {
        if (isLost || !isOpen && !isOpening) {
            // A page that was never given a text shows none.
            then(!isLost)
            return
        }
        readers[++lastRead] = then
        // While it is opened, its first answer is the one.
        if (isOpen) ask(JSONObject().put("type", "read").put("id", lastRead), patient)
    }

    /** The file now holds [written] for what the page showed, [expected]. It shows that too unless more has been typed. */
    fun replace(expected: String, written: String, then: (Boolean) -> Unit) {
        readers[++lastRead] = then
        ask(JSONObject().put("type", "replace").put("id", lastRead).put("expected", expected).put("text", written), patient = false)
    }

    private fun ask(question: JSONObject, patient: Boolean) {
        post(question)
        if (patient) return
        urgent += lastRead
        handler.removeCallbacks(timeOut)
        handler.postDelayed(timeOut, READ_MILLIS)
    }

    /** The screen goes, as when the phone is turned: once the last letter is in [text] the page is closed and [then] runs. */
    fun leave(then: () -> Unit) {
        isLeaving = true
        (webView.parent as? ViewGroup)?.removeView(webView)
        read {
            close()
            then()
        }
    }

    fun close() {
        if (isLost) return
        isLost = true
        isOpen = false
        handler.removeCallbacks(timeOut)
        port?.close()
        port = null
        (webView.parent as? ViewGroup)?.removeView(webView)
        webView.destroy()
        finishReaders(false)
    }

    private fun lose(why: String) {
        if (isLost) return
        Log.w(TAG, "The page is given up: $why")
        val wasOpen = isOpen
        close()
        if (!isLeaving) listener.onPageLost(wasOpen)
    }

    private fun finishReaders(done: Boolean) {
        handler.removeCallbacks(timeOut)
        val waiting = readers.values.toList()
        readers.clear()
        urgent.clear()
        waiting.forEach { it(done) }
    }

    private fun post(message: JSONObject) {
        port?.postMessage(WebMessage(message.toString()))
    }

    private fun connect() {
        if (isLost || port != null) return
        val (own, its) = webView.createWebMessageChannel()
        own.setWebMessageCallback(object : WebMessagePort.WebMessageCallback() {
            override fun onMessage(port: WebMessagePort, message: WebMessage) = receive(message.data)
        }, handler)
        port = own
        webView.postWebMessage(WebMessage("", arrayOf(its)), Uri.parse(ORIGIN))
        queued?.let(::post)
        queued = null
    }

    /** What the page says is checked like the input of a stranger: it has read a file from anywhere. */
    private fun receive(data: String?) {
        if (isLost) return
        val answer = try {
            val message = JSONObject(data ?: return)
            if (message.getInt("generation") == generation) answer(message) else null
        } catch (e: Exception) {
            Log.w(TAG, "The page sent something unexpected", e)
            // The page shows the truth: all of it is read again, and a page that cannot tell is given up.
            if (isOpen) read {} else lose("unreadable")
            null
        }
        // Outside of the check, so that an error of the app is not taken for one of the page.
        answer?.invoke()
    }

    private fun answer(message: JSONObject): (() -> Unit)? {
        val type = message.getString("type")
        if (type == "opened") {
            val same = message.getString("text") == opening
            opening = null
            handler.removeCallbacks(timeOut)
            if (!same) return { lose("it shows another text") }
            isOpen = true
            if (forgetsPictures) forgetPictures()
            forgetsPictures = false
            return {
                listener.onPageOpened()
                finishReaders(true)
            }
        }
        check(isOpen) { "$type before the text was opened" }
        when (type) {
            "change" -> {
                val changes = message.getJSONArray("changes").let { list ->
                    (0 until list.length()).map { i -> list.getJSONArray(i).run { Triple(getInt(0), getInt(1), getString(2)) } }
                }
                // All of it is checked before any of it is done.
                var length = text().length
                for ((from, to, insert) in changes) {
                    require(from in 0..to && to <= length) { "change $from..$to of $length" }
                    length += insert.length - (to - from)
                }
                check(message.getInt("length") == length) { "$length characters, the page has ${message.getInt("length")}" }
                for ((from, to, insert) in changes) text().replace(from, to, insert)
            }
            "text" -> take(message.getString("text"))
            "read" -> {
                // Nobody has asked: it may be the answer to a question long given up.
                val then = readers.remove(message.getInt("id")) ?: return null
                take(message.getString("text"))
                urgent -= message.getInt("id")
                if (urgent.isEmpty()) handler.removeCallbacks(timeOut)
                return { then(true) }
            }
            "state" -> {
                val selection = message.getJSONArray("selection")
                Selection.setSelection(
                    text(), selection.getInt(0).coerceIn(0, text().length), selection.getInt(1).coerceIn(0, text().length)
                )
                if (isLeaving) return null
                val (canUndo, canRedo) = message.getBoolean("undo") to message.getBoolean("redo")
                return { listener.onPageHistory(canUndo, canRedo) }
            }
            "found" -> {
                if (isLeaving) return null
                val found = message.run { Found(getBoolean("valid"), getInt("index"), getInt("count"), getBoolean("more")) }
                return { listener.onPageFound(found) }
            }
            "link" -> {
                if (isLeaving) return null
                val address = message.getString("address")
                return { listener.onPageLink(address) }
            }
            "kind" -> {
                if (isLeaving) return null
                val hasComments = message.getBoolean("comments")
                return { listener.onPageKind(hasComments) }
            }
            "size" -> {
                if (isLeaving) return null
                val size = message.getDouble("size").toFloat()
                require(size in 1f..200f) { "size $size" }
                return { listener.onPageTextSize(size) }
            }
            "key" -> return if (isLeaving) null else ({ listener.onPageKey(message.getString("key")) })
        }
        return null
    }

    private fun take(shown: String) {
        if (text().toString() != shown) text().replace(0, text().length, shown)
    }

    private inner class Client(context: Context) : WebViewClient() {
        private val assets = context.applicationContext.assets
        private val loader = WebViewAssetLoader.Builder().setDomain(HOST).addPathHandler("/") { path ->
            FILES[path]?.let { type ->
                WebResourceResponse(type, "utf-8", 200, "OK", mapOf("Content-Security-Policy" to policy(nonce)),
                    assets.open("text-editor/$path"))
            }
        }.build()

        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse =
            loader.shouldInterceptRequest(request.url) ?: pictureOf(request.url)
                ?: WebResourceResponse("text/plain", "utf-8", 403, "Forbidden", emptyMap(), "".byteInputStream())

        /** What the preview shows of the pictures beside the file, by the name it stands there with. */
        private fun pictureOf(url: Uri): WebResourceResponse? {
            if (url.scheme != "https" || url.authority != HOST) return null
            val name = url.pathSegments.takeIf { it.size == 2 && it[0] == "picture" }?.get(1) ?: return null
            val type = PICTURE_TYPES[name.substringAfterLast('.', "").lowercase()] ?: return null
            return picture(name)?.let {
                WebResourceResponse(type, null, 200, "OK", mapOf("X-Content-Type-Options" to "nosniff"), it)
            }
        }

        // The page never leaves; its first load does not come by here.
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = true

        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
            if (url != PAGE) lose("it left for another page")
        }

        override fun onPageFinished(view: WebView, url: String) = connect()

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            lose("its process ended")
            return true
        }
    }

    companion object {
        private const val TAG = "TextEditorPage"
        private const val HOST = "appassets.androidplatform.net"
        private const val ORIGIN = "https://$HOST"
        private const val PAGE = "$ORIGIN/index.html"
        private val FILES = mapOf("index.html" to "text/html", "editor.js" to "text/javascript")

        // No SVG: it is a document, not only a picture.
        private val PICTURE_TYPES = mapOf("png" to "image/png", "jpg" to "image/jpeg", "jpeg" to "image/jpeg", "gif" to "image/gif",
            "webp" to "image/webp", "bmp" to "image/bmp", "avif" to "image/avif")

        // A slow phone starts its first WebView in a few seconds.
        private const val OPEN_MILLIS = 10_000L
        private const val READ_MILLIS = 5_000L

        /** Null where there is no WebView or one too old for the page: the plain field is used then. */
        @SuppressLint("SetJavaScriptEnabled")
        fun create(context: Context, text: () -> Editable, listener: Listener, picture: (String) -> InputStream?): TextEditorPage? {
            val webView = try {
                StrictMode::class.withDiskAccessAllowed { FastScrollWebView(context) }
            } catch (e: Exception) {
                Log.w(TAG, "No WebView on this device", e)
                return null
            }
            if (chromiumVersion(webView.settings.userAgentString) < MIN_CHROMIUM) {
                webView.destroy()
                return null
            }
            webView.settings.lockDown()
            webView.settings.apply {
                javaScriptEnabled = true
                cacheMode = WebSettings.LOAD_NO_CACHE
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                // The size comes from the app, already with the system's font size.
                textZoom = 100
            }
            webView.setBackgroundColor(Color.TRANSPARENT)
            return TextEditorPage(webView, text, listener, picture).also {
                webView.webViewClient = it.Client(context)
                webView.loadUrl(PAGE)
            }
        }
    }
}

/** Nothing of this is left to what a WebView does by itself. */
internal fun WebSettings.lockDown() {
    blockNetworkLoads = true
    allowFileAccess = false
    allowContentAccess = false
    domStorageEnabled = false
    setGeolocationEnabled(false)
}

// Same as "target" in utils/text-editor/build.mjs.
internal const val MIN_CHROMIUM = 80

internal fun chromiumVersion(userAgent: String?): Int =
    userAgent?.let { Regex("""Chrome/(\d+)""").find(it) }?.groupValues?.get(1)?.toIntOrNull() ?: 0

/** Only the page's own script, only styles with the page's own [nonce], only pictures that [TextEditorPage] hands out, and no other address. */
internal fun policy(nonce: String): String =
    "default-src 'none'; script-src 'self'; style-src 'nonce-$nonce'; img-src 'self'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'"
