/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.gallery

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.CancellationSignal
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toDrawable
import coil.decode.DataSource
import coil.fetch.DrawableResult
import coil.fetch.FetchResult
import coil.fetch.Fetcher
import coil.request.Options
import coil.size.Dimension
import com.google.android.material.R as MaterialR
import me.zhanghai.android.files.R
import me.zhanghai.android.files.coil.MediaStoreThumbnail
import me.zhanghai.android.files.util.getColorByAttr
import me.zhanghai.android.files.util.runWithCancellationSignal

/** The date taken stays the same when a picture is rotated or overwritten in place: its time and size change. */
internal fun galleryThumbnailBaseKey(image: GalleryImage): String =
    "${image.uri}:${image.timestampMillis}:${image.dateModifiedSeconds}:${image.sizeBytes}"

/**
 * Grid tiles take the small thumbnail Android keeps instead of decoding the whole photo (#411). Null from [load] (no
 * thumbnail, a small or non-photo file, before Android 10) lets Coil go on to its own fetcher, which decodes the file.
 */
internal class GalleryThumbnailFetcher(
    private val options: Options,
    private val load: (width: Int, height: Int, signal: CancellationSignal) -> Bitmap?
) : Fetcher {
    override suspend fun fetch(): FetchResult? {
        val width = (options.size.width as? Dimension.Pixels)?.px ?: return null
        val height = (options.size.height as? Dimension.Pixels)?.px ?: return null
        // Android fits its thumbnail into the box, a tile is filled: twice the box covers pictures up to 2:1.
        val bitmap = runWithCancellationSignal { signal -> load(width * 2, height * 2, signal) } ?: return null
        // Never a softer tile than before: a thumbnail that does not cover it gives way to the decode of the file.
        if (bitmap.width < width || bitmap.height < height) return null
        return DrawableResult(bitmap.toDrawable(options.context.resources), true, DataSource.DISK)
    }
}

internal fun galleryThumbnailFetcherFactory(image: GalleryImage) = Fetcher.Factory<Uri> { uri, options, _ ->
    GalleryThumbnailFetcher(options) { width, height, signal ->
        MediaStoreThumbnail.loadImage(
            options.context, uri, image.mimeType, image.sizeBytes, image.dateModifiedSeconds, image.filePath,
            width, height, signal
        )
    }
}

/** Calm surface fill while a gallery thumbnail is still loading. */
internal fun galleryThumbnailLoadingDrawable(context: Context): Drawable =
    ColorDrawable(galleryThumbnailSurfaceColor(context))

/**
 * Failed gallery thumbnail: the same calm surface as loading, with a centred broken-image pictogram
 * tinted [MaterialR.attr.colorOnSurfaceVariant]. ShapeableImageView clips it to the rounded tile.
 */
internal fun galleryThumbnailErrorDrawable(context: Context): Drawable =
    GalleryThumbnailErrorDrawable(context)

internal fun galleryThumbnailUnavailableDescription(context: Context): String =
    context.getString(R.string.gallery_thumbnail_unavailable)

internal fun galleryThumbnailUnavailableContentDescription(
    context: Context,
    baseDescription: String
): String =
    listOf(baseDescription, galleryThumbnailUnavailableDescription(context)).joinToString(", ")

internal fun galleryThumbnailSurfaceColor(context: Context): Int =
    context.getColorByAttr(MaterialR.attr.colorSurfaceContainerHigh)

internal class GalleryThumbnailErrorDrawable(context: Context) : Drawable() {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = galleryThumbnailSurfaceColor(context)
    }
    internal val glyph =
        ContextCompat.getDrawable(context, R.drawable.broken_image_icon_24dp)!!.mutate().apply {
            setTint(context.getColorByAttr(MaterialR.attr.colorOnSurfaceVariant))
        }

    override fun onBoundsChange(bounds: Rect) {
        val glyphSize =
            (minOf(bounds.width(), bounds.height()) * GLYPH_FRACTION).toInt().coerceAtLeast(1)
        val left = bounds.centerX() - glyphSize / 2
        val top = bounds.centerY() - glyphSize / 2
        glyph.setBounds(left, top, left + glyphSize, top + glyphSize)
    }

    override fun draw(canvas: Canvas) {
        canvas.drawRect(bounds, fill)
        glyph.draw(canvas)
    }

    override fun setAlpha(alpha: Int) {
        fill.alpha = alpha
        glyph.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        fill.colorFilter = colorFilter
        glyph.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.OPAQUE

    companion object {
        private const val GLYPH_FRACTION = 0.28f
    }
}
