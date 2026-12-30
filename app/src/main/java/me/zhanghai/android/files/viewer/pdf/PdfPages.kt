/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.pdf

import android.graphics.Bitmap
import android.graphics.Color
import android.os.ParcelFileDescriptor
import android.util.Log
import java.io.Closeable
import me.zhanghai.android.files.BuildConfig

internal class PdfPages(
    private val client: PdfClient, val file: ParcelFileDescriptor, val key: String?
) : Closeable {
    var count = 0
    private var closed = false
    private val failed = mutableSetOf<Int>()

    fun render(
        index: Int, screenWidth: Int, screenHeight: Int, isActive: () -> Boolean = { true }
    ): Bitmap? {
        if (!isActive()) return null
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

    override fun close(): Unit = synchronized(this) {
        if (closed) return
        closed = true
        try { client.close(this) } finally { file.close() }
    }
}
