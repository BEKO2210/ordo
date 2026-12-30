/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.pdf

import android.graphics.Bitmap
import android.graphics.Color
import android.os.ParcelFileDescriptor
import android.util.Log
import androidx.collection.LruCache
import java.io.Closeable
import java.util.concurrent.atomic.AtomicInteger
import me.zhanghai.android.files.BuildConfig

internal class PdfPages(
    private val client: PdfClient, val file: ParcelFileDescriptor, val key: String?
) : Closeable {
    var count = 0
    private var closed = false
    private val failed = mutableSetOf<Int>()
    private val failedText = mutableSetOf<Int>()
    // The page on the screen, its neighbours and one the search stands at.
    private val texts = LruCache<Int, PdfText>(4)
    private val waiting = AtomicInteger()

    /** Somebody waits for a picture: the search, which asks for page after page, lets it go first. */
    val isDrawing get() = waiting.get() > 0

    fun render(
        index: Int, screenWidth: Int, screenHeight: Int, isActive: () -> Boolean = { true }
    ): Bitmap? {
        if (!isActive()) return null
        waiting.incrementAndGet()
        return try { draw(index, screenWidth, screenHeight, isActive) } finally { waiting.decrementAndGet() }
    }

    private fun draw(index: Int, screenWidth: Int, screenHeight: Int, isActive: () -> Boolean): Bitmap? {
        return synchronized(this) {
            if (closed || index in failed || !isActive()) return null
            val bitmap = try {
                client.render(this, index, false, Color.WHITE) { w, h ->
                    pdfRenderSize(w, h, 2 * pdfFitWidth(w, h, screenWidth, screenHeight))
                }
            } catch (e: Exception) {
                if (BuildConfig.DEBUG && e is PdfStopped) Log.i("PdfGuard", "failure=PdfStopped")
                failed += index
                return null
            } catch (_: OutOfMemoryError) {
                failed += index
                return null
            }
            if (isActive()) bitmap else {
                bitmap.recycle()
                null
            }
        }
    }

    /** Null when the page or the document cannot be read. */
    fun text(index: Int): PdfText? = synchronized(this) {
        if (closed || index in failedText) return null
        texts[index] ?: try {
            client.text(this, index).also { texts.put(index, it) }
        } catch (e: Exception) {
            if (BuildConfig.DEBUG && e is PdfStopped) Log.i("PdfGuard", "failure=PdfStopped")
            failedText += index
            null
        }
    }

    override fun close(): Unit = synchronized(this) {
        if (closed) return
        closed = true
        try { client.close(this) } finally { file.close() }
    }
}
