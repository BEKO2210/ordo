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
    val webView: WebView, private val text: () -> Editable, private val listener: Listener
) {
    interface Listener {
        /** The page shows the text it was opened with. */
        fun onPageOpened()

        /** The page is gone or does not answer; [text] holds all that it reported. */
        fun onPageLost(wasOpen: Boolean)

        /** Ctrl and a letter on a keyboard: "save", "find" or "line". */
        fun onPageKey(key: String)

        fun onPageFound(found: Found)

        fun onPageHistory(canUndo: Boolean, canRedo: Boolean)
    }

    /** What a search came to: the match selected (from 1, or 0 for none) of how many, or more than those. */
    class Found(val valid: Boolean, val index: Int, val count: Int, val more: Boolean)

    private val handler = Handler(Looper.getMainLooper())
    private val nonce = UUID.randomUUID().toString()
    private var port: WebMessagePort? = null
    private var queued: JSONObject? = null
    private var isLost = false

    // Counts the openings: what was typed into a text that has been replaced since does not count.
    private var generation = 0
    private var opening: String? = null
    private var lastRead = 0
    private val readers = mutableMapOf<Int, (Boolean) -> Unit>()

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
        // Whoever waited for the old text gets the new one: it is already in the app.
        finishReaders(true)
        val message = JSONObject().put("type", "open").put("generation", generation).put("text", content)
            .put("selection", JSONArray(listOf(Selection.getSelectionStart(text()), Selection.getSelectionEnd(text())).map { maxOf(it, 0) }))
            .put("nonce", nonce).put("look", look)
        if (port != null) post(message) else queued = message
        handler.postDelayed(timeOut, OPEN_MILLIS)
    }

    fun setLook(look: JSONObject) {
        if (isOpen) post(JSONObject().put("type", "look").put("look", look))
    }

    /** Looks for [query], or for nothing any more; with [jump] the next match is selected. */
    fun find(query: JSONObject?, jump: Boolean) {
        if (isOpen) post(JSONObject().put("type", "find").put("query", query ?: JSONObject.NULL).put("jump", jump))
    }

    /** One of the commands of main.js. */
    fun act(name: String, argument: Any? = null) {
        if (isOpen) post(JSONObject().put("type", "do").put("name", name).put("argument", argument))
    }

    /** Has [then] run once [text] is exactly what the page shows; with false when that cannot be told. */
    fun read(then: (Boolean) -> Unit) {
        if (!isOpen) {
            then(!isLost)
            return
        }
        readers[++lastRead] = then
        post(JSONObject().put("type", "read").put("id", lastRead))
        handler.removeCallbacks(timeOut)
        handler.postDelayed(timeOut, READ_MILLIS)
    }

    fun close() {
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
        listener.onPageLost(wasOpen)
    }

    private fun finishReaders(done: Boolean) {
        handler.removeCallbacks(timeOut)
        val waiting = readers.values.toList()
        readers.clear()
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
            return listener::onPageOpened
        }
        check(isOpen) { "$type before the text was opened" }
        when (type) {
            "change" -> {
                val changes = message.getJSONArray("changes")
                val length = message.getInt("length")
                for (i in 0 until changes.length()) {
                    val change = changes.getJSONArray(i)
                    val (from, to) = change.getInt(0) to change.getInt(1)
                    require(from in 0..to && to <= text().length) { "change $from..$to of ${text().length}" }
                    text().replace(from, to, change.getString(2))
                }
                check(text().length == length) { "${text().length} characters, the page has $length" }
            }
            "text" -> take(message.getString("text"))
            "read" -> {
                take(message.getString("text"))
                val then = readers.remove(message.getInt("id")) ?: return null
                if (readers.isEmpty()) handler.removeCallbacks(timeOut)
                return { then(true) }
            }
            "state" -> {
                val selection = message.getJSONArray("selection")
                Selection.setSelection(
                    text(), selection.getInt(0).coerceIn(0, text().length), selection.getInt(1).coerceIn(0, text().length)
                )
                val (canUndo, canRedo) = message.getBoolean("undo") to message.getBoolean("redo")
                return { listener.onPageHistory(canUndo, canRedo) }
            }
            "found" -> {
                val found = message.run { Found(getBoolean("valid"), getInt("index"), getInt("count"), getBoolean("more")) }
                return { listener.onPageFound(found) }
            }
            "key" -> return { listener.onPageKey(message.getString("key")) }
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
            loader.shouldInterceptRequest(request.url)
                ?: WebResourceResponse("text/plain", "utf-8", 403, "Forbidden", emptyMap(), "".byteInputStream())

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

        // A slow phone starts its first WebView in a few seconds.
        private const val OPEN_MILLIS = 10_000L
        private const val READ_MILLIS = 5_000L

        /** Null where there is no WebView or one too old for the page: the plain field is used then. */
        @SuppressLint("SetJavaScriptEnabled")
        fun create(context: Context, text: () -> Editable, listener: Listener): TextEditorPage? {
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
            webView.settings.apply {
                javaScriptEnabled = true
                blockNetworkLoads = true
                allowFileAccess = false
                allowContentAccess = false
                setGeolocationEnabled(false)
                cacheMode = WebSettings.LOAD_NO_CACHE
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                // The size comes from the app, already with the system's font size.
                textZoom = 100
            }
            webView.setBackgroundColor(Color.TRANSPARENT)
            return TextEditorPage(webView, text, listener).also {
                webView.webViewClient = it.Client(context)
                webView.loadUrl(PAGE)
            }
        }
    }
}

// Same as "target" in utils/text-editor/build.mjs.
internal const val MIN_CHROMIUM = 80

internal fun chromiumVersion(userAgent: String?): Int =
    userAgent?.let { Regex("""Chrome/(\d+)""").find(it) }?.groupValues?.get(1)?.toIntOrNull() ?: 0

/** Only the page's own script, only styles with the page's own [nonce], and no address at all. */
internal fun policy(nonce: String): String =
    "default-src 'none'; script-src 'self'; style-src 'nonce-$nonce'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'"
