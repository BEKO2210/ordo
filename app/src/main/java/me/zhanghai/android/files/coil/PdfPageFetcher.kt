/*
 * Copyright (c) 2020 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.coil

import android.graphics.Color
import me.zhanghai.android.files.viewer.pdf.PdfClient
import me.zhanghai.android.files.viewer.pdf.PDF_PREVIEWS
import android.os.ParcelFileDescriptor
import androidx.annotation.ColorInt
import androidx.annotation.IntRange
import androidx.core.graphics.drawable.toDrawable
import coil.decode.DataSource
import coil.decode.DecodeUtils
import coil.fetch.DrawableResult
import coil.fetch.FetchResult
import coil.fetch.Fetcher
import coil.request.ImageRequest
import coil.request.Options
import coil.request.Parameters
import kotlin.math.roundToInt

fun ImageRequest.Builder.pdfBackgroundColor(@ColorInt backgroundColor: Int): ImageRequest.Builder =
    setParameter(PdfPageFetcher.PDF_BACKGROUND_COLOR_KEY, backgroundColor)

fun ImageRequest.Builder.pdfPageIndex(@IntRange(from = 0) pageIndex: Int): ImageRequest.Builder {
    require(pageIndex >= 0) { "pageIndex must be >= 0." }
    return setParameter(PdfPageFetcher.PDF_PAGE_INDEX_KEY, pageIndex)
}

@ColorInt
fun Parameters.pdfBackgroundColor(): Int? = value(PdfPageFetcher.PDF_BACKGROUND_COLOR_KEY) as Int?

@IntRange(from = 0)
fun Parameters.pdfPageIndex(): Int? = value(PdfPageFetcher.PDF_PAGE_INDEX_KEY) as Int?

class PdfPageFetcher(
    private val options: Options,
    private val key: String,
    private val openParcelFileDescriptor: () -> ParcelFileDescriptor
) : Fetcher {
    override suspend fun fetch(): FetchResult? {
        if (!PDF_PREVIEWS) return null
        var sampled = false
        val bitmap = PdfClient.get(options.context).preview(
            key, options.parameters.pdfPageIndex() ?: 0,
            options.parameters.pdfBackgroundColor() ?: Color.WHITE, openParcelFileDescriptor
        ) { w, h ->
            val raw = DecodeUtils.computeSizeMultiplier(
                w, h, options.size.widthPx(options.scale) { w }, options.size.heightPx(options.scale) { h },
                options.scale
            )
            val scale = renderScale(raw, options.allowInexactSize, w, h)
            sampled = scale < 1.0
            (scale * w).roundToInt().coerceAtLeast(1) to (scale * h).roundToInt().coerceAtLeast(1)
        } ?: return null
        return DrawableResult(bitmap.toDrawable(options.context.resources), sampled, DataSource.DISK)
    }

    companion object {
        const val PDF_BACKGROUND_COLOR_KEY = "coil#pdf_background_color"
        const val PDF_PAGE_INDEX_KEY = "coil#pdf_page_index"

        private const val MAX_RENDER_PX = 4096

        // Huge pages or Size.ORIGINAL must not allocate a bitmap of hundreds of MB.
        internal fun renderScale(
            rawScale: Double,
            allowInexactSize: Boolean,
            srcWidth: Int,
            srcHeight: Int
        ): Double {
            val scale = if (allowInexactSize) rawScale.coerceAtMost(1.0) else rawScale
            return scale.coerceAtMost(MAX_RENDER_PX.toDouble() / maxOf(srcWidth, srcHeight))
        }
    }
}
