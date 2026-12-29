/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.pdf

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import java.io.Closeable

/**
 * The pages of an open PDF. PdfRenderer allows one open page at a time and throws when it is closed meanwhile, so
 * drawing a page and closing wait for each other.
 */
internal class PdfPages(
    private val renderer: PdfRenderer, private val fileDescriptor: ParcelFileDescriptor
) : Closeable {
    val count = renderer.pageCount
    private var isClosed = false

    /** Null when this page is damaged, there is not enough memory for it, or the document was closed. */
    fun render(
        index: Int, screenWidth: Int, screenHeight: Int, isActive: () -> Boolean = { true }
    ): Bitmap? {
        if (!isActive()) return null
        return synchronized(this) {
            if (isClosed || !isActive()) return null
            var bitmap: Bitmap? = null
            try {
                renderer.openPage(index).use { page ->
                    // Twice the width the fitted page is shown at, so zoomed text stays sharp.
                    val width = 2 * pdfFitWidth(page.width, page.height, screenWidth, screenHeight)
                    val (bitmapWidth, bitmapHeight) = pdfRenderSize(page.width, page.height, width)
                    val rendered = Bitmap.createBitmap(bitmapWidth, bitmapHeight, Bitmap.Config.ARGB_8888)
                    bitmap = rendered
                    rendered.eraseColor(Color.WHITE)
                    page.render(rendered, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                }
                if (isActive()) bitmap else {
                    bitmap?.recycle()
                    null
                }
            } catch (e: Exception) {
                e.printStackTrace()
                bitmap?.recycle()
                null
            } catch (e: OutOfMemoryError) {
                e.printStackTrace()
                bitmap?.recycle()
                null
            }
        }
    }

    override fun close() = synchronized(this) {
        if (isClosed) return
        isClosed = true
        renderer.close()
        fileDescriptor.close()
    }
}
