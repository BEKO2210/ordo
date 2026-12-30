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
    private val client: PdfClient, val file: ParcelFileDescriptor, val key: String?, val password: ByteArray?
) : Closeable {
    var count = 0
    private var closed = false
    private val failed = mutableSetOf<Int>()
    private val failedParts = mutableSetOf<Int>()
    private val failedText = mutableSetOf<Int>()
    // The page on the screen, its neighbours and one the search stands at.
    private val texts = LruCache<Int, PdfText>(4)
    private val links = LruCache<Int, List<PdfPageLink>>(32)
    private val waiting = AtomicInteger()

    /** Somebody waits for a picture: the search, which asks for page after page, lets it go first. */
    val isDrawing get() = waiting.get() > 0

    /** The whole page as large as it fits the screen, or as wide as the screen if it [fillsWidth]. */
    fun render(
        index: Int, screenWidth: Int, screenHeight: Int, fillsWidth: Boolean = false, isActive: () -> Boolean = { true }
    ): Bitmap? = draw(index, failed, isActive) { w, h ->
        // What is finer than the screen is drawn as a part. As wide as a tablet on its side, a page would take 50 MB.
        val most = minOf(PDF_MAX_PIXELS, screenWidth.toLong() * screenHeight).coerceAtLeast(1)
        PdfPart.whole(pdfRenderSize(w, h, if (fillsWidth) screenWidth else pdfFitWidth(w, h, screenWidth, screenHeight), most))
    }

    /** A part of an enlarged page. */
    fun render(index: Int, part: PdfPart, isActive: () -> Boolean = { true }): Bitmap? =
        draw(index, failedParts, isActive) { _, _ -> part }

    fun links(index: Int): List<PdfPageLink> = synchronized(links) { links[index] }.orEmpty()

    private fun draw(index: Int, failed: MutableSet<Int>, isActive: () -> Boolean, part: (Int, Int) -> PdfPart): Bitmap? {
        if (!isActive()) return null
        waiting.incrementAndGet()
        try {
            synchronized(this) {
                if (closed || index in failed || !isActive()) return null
                val bitmap = try {
                    client.render(this, index, false, Color.WHITE, { synchronized(links) { links.put(index, it) } }, part)
                } catch (e: Exception) {
                    if (BuildConfig.DEBUG && e is PdfStopped) Log.i("PdfGuard", "failure=PdfStopped")
                    failed += index
                    return null
                } catch (_: OutOfMemoryError) {
                    failed += index
                    return null
                }
                if (isActive()) return bitmap
                bitmap.recycle()
                return null
            }
        } finally {
            waiting.decrementAndGet()
        }
    }

    /** Height by width of every page; A4 for all when the document does not tell. */
    val shapes: FloatArray by lazy {
        orNull { client.shapes(this) } ?: FloatArray(count) { 1.414f }
    }

    val outline: List<PdfHeading> by lazy { orNull { client.outline(this) }.orEmpty() }

    private fun <T> orNull(read: () -> T): T? = synchronized(this) {
        if (closed) return null
        try {
            read()
        } catch (e: Exception) {
            if (BuildConfig.DEBUG && e is PdfStopped) Log.i("PdfGuard", "failure=PdfStopped")
            null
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
