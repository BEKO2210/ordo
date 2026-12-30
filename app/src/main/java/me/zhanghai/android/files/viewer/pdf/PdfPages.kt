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
    /** The file has other contents now, told on a worker. */
    @Volatile var onReplaced: (() -> Unit)? = null
    /** How often reading text ended the isolated process, and how often in a row. */
    @Volatile var stops = 0
        private set
    @Volatile var stopsInARow = 0
        private set
    private var closed = false
    private val failed = mutableSetOf<Int>()
    // By page, how often it went wrong. The process may have ended for another reason than this page.
    private val failedParts = mutableMapOf<Int, Int>()
    private val failedText = mutableMapOf<Int, Int>()
    // The page on the screen, its neighbours and one the search stands at.
    private val texts = LruCache<Int, PdfText>(4)
    private val links = LruCache<Int, List<PdfPageLink>>(32)
    private val waiting = AtomicInteger()

    /** Somebody waits for a picture: the search, which asks for page after page, lets it go first. */
    val isDrawing get() = waiting.get() > 0

    /** The whole page as large as it fits the screen, or as wide as the screen if it [fillsWidth]. */
    fun render(
        index: Int, screenWidth: Int, screenHeight: Int, fillsWidth: Boolean = false, isActive: () -> Boolean = { true }
    ): Bitmap? = draw(index, { index in failed }, { failed += index }, isActive) { w, h ->
        // What is finer than the screen is drawn as a part. As wide as a tablet on its side, a page would take 50 MB.
        val most = minOf(PDF_MAX_PIXELS, screenWidth.toLong() * screenHeight).coerceAtLeast(1)
        PdfPart.whole(pdfRenderSize(w, h, if (fillsWidth) screenWidth else pdfFitWidth(w, h, screenWidth, screenHeight), most))
    }

    /** A part of an enlarged page. */
    fun render(index: Int, part: PdfPart, isActive: () -> Boolean = { true }): Bitmap? =
        draw(index, { failedParts.isUsedUp(index) }, { failedParts.add(index) }, isActive) { _, _ -> part }

    private fun Map<Int, Int>.isUsedUp(index: Int) = getOrElse(index) { 0 } >= MAX_TRIES
    private fun MutableMap<Int, Int>.add(index: Int) = set(index, getOrElse(index) { 0 } + 1)

    fun links(index: Int): List<PdfPageLink> = synchronized(links) { links[index] }.orEmpty()

    private fun draw(
        index: Int, isGivenUp: () -> Boolean, onFailure: () -> Unit, isActive: () -> Boolean, part: (Int, Int) -> PdfPart
    ): Bitmap? {
        if (!isActive()) return null
        waiting.incrementAndGet()
        try {
            synchronized(this) {
                if (closed || isGivenUp() || !isActive()) return null
                val bitmap = try {
                    client.render(this, index, false, Color.WHITE, { synchronized(links) { links.put(index, it) } }, part)
                } catch (e: Exception) {
                    if (BuildConfig.DEBUG && e is PdfStopped) Log.i("PdfGuard", "failure=PdfStopped")
                    onFailure()
                    return null
                } catch (_: OutOfMemoryError) {
                    onFailure()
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
        } catch (_: OutOfMemoryError) {
            null
        }
    }

    /** Null when the page or the document cannot be read. */
    fun text(index: Int): PdfText? = synchronized(this) {
        if (closed || failedText.isUsedUp(index)) return null
        texts[index] ?: try {
            client.text(this, index).also {
                texts.put(index, it)
                stopsInARow = 0
            }
        } catch (e: Exception) {
            if (BuildConfig.DEBUG && e is PdfStopped) Log.i("PdfGuard", "failure=PdfStopped")
            if (e is PdfStopped) {
                stops++
                stopsInARow++
            }
            failedText.add(index)
            null
        } catch (_: OutOfMemoryError) {
            failedText.add(index)
            null
        }
    }

    override fun close(): Unit = synchronized(this) {
        if (closed) return
        closed = true
        try { client.close(this) } finally { file.close() }
    }

    private companion object {
        const val MAX_TRIES = 3
    }
}
