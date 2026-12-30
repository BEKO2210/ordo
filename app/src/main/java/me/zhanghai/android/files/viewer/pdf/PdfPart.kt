/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.pdf

import android.graphics.RectF
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt

/** Later pages of a document are left out: their numbers and shapes have to fit into one message. */
internal const val PDF_MAX_PAGES = 65_000

/** The [width] by [height] pixels at [x], [y] of a page that is [fullWidth] by [fullHeight] pixels. */
internal data class PdfPart(val width: Int, val height: Int, val x: Int, val y: Int, val fullWidth: Int, val fullHeight: Int) {
    /** Where it lies on the page, whose sides are 1 long. */
    val place get() = RectF(
        x.toFloat() / fullWidth, y.toFloat() / fullHeight, (x + width).toFloat() / fullWidth, (y + height).toFloat() / fullHeight
    )

    companion object {
        fun whole(size: Pair<Int, Int>) = size.let { (width, height) -> PdfPart(width, height, 0, 0, width, height) }

        /** The [seen] part of a page that is shown [fullWidth] by [fullHeight] pixels large; null when nothing of it is seen. */
        fun of(seen: RectF, fullWidth: Float, fullHeight: Float): PdfPart? {
            val w = fullWidth.roundToInt()
            val h = fullHeight.roundToInt()
            val left = (seen.left * w).toInt().coerceIn(0, w)
            val top = (seen.top * h).toInt().coerceIn(0, h)
            val right = Math.ceil(seen.right * w.toDouble()).toInt().coerceIn(0, w)
            val bottom = Math.ceil(seen.bottom * h.toDouble()).toInt().coerceIn(0, h)
            if (right <= left || bottom <= top) return null
            return PdfPart(right - left, bottom - top, left, top, w, h)
        }
    }
}

/** Height by width of each page. The process may report anything: a page that would be a line or nothing counts as A4. */
internal fun pdfShapes(data: ByteBuffer): FloatArray {
    val sides = data.order(ByteOrder.nativeOrder()).asCharBuffer()
    return FloatArray(data.capacity() / 4) {
        val width = sides.get(2 * it).code
        val height = sides.get(2 * it + 1).code
        (height.toFloat() / width).takeIf { shape -> width > 0 && height > 0 && shape in 0.02f..50f } ?: 1.414f
    }
}
