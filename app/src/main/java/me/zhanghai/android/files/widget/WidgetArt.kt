/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.media.MediaMetadataRetriever
import android.util.LruCache
import java.net.URI
import me.zhanghai.android.files.compat.use

/** What a local audio file says about itself; read once per file (worker thread only). */
internal class FileTags(val title: String?, val artist: String?, val album: String?, val picture: ByteArray?)

/** Small, rounded covers and tags for the widgets, decoded on the widgets' worker thread and kept for a few files. */
internal object WidgetArt {
    private val covers = LruCache<String, Bitmap>(4)
    private val tags = LruCache<String, FileTags>(8)

    /** Tags of a `file:` media id, or null for anything else (a server, another app's content) or a broken file. */
    fun tags(mediaId: String): FileTags? {
        tags.get(mediaId)?.let { return it }
        val path = runCatching { URI.create(mediaId) }.getOrNull()?.takeIf { it.scheme == "file" }?.path
            ?: return null
        val read = try {
            MediaMetadataRetriever().use { retriever ->
                retriever.setDataSource(path)
                FileTags(
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.takeIf { it.isNotBlank() },
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)?.takeIf { it.isNotBlank() },
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)?.takeIf { it.isNotBlank() },
                    retriever.embeddedPicture
                )
            }
        } catch (e: Exception) {
            return null
        }
        tags.put(mediaId, read)
        return read
    }

    /** The cover of [mediaId] from [picture] (or the file's own), cropped square, scaled down and rounded. */
    fun cover(context: Context, mediaId: String, picture: ByteArray?): Bitmap? {
        covers.get(mediaId)?.let { return it }
        val bytes = picture ?: tags(mediaId)?.picture ?: return null
        val resources = context.resources
        val size = (COVER_DP * resources.displayMetrics.density).toInt().coerceAtMost(MAX_COVER_PX)
        val bitmap = decode(bytes, size)?.let {
            // The cover is shown from 44 dp to the full height of a tablet widget: a radius in proportion, as the
            // square stand-in symbols have (widget_cover_*.xml).
            rounded(it, size, size / 8f)
        } ?: return null
        covers.put(mediaId, bitmap)
        return bitmap
    }

    private fun decode(bytes: ByteArray, size: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (minOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= size) sample *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    // Rounded here, not by the launcher: before Android 12 a RemoteViews image cannot clip to its outline.
    private fun rounded(source: Bitmap, size: Int, radius: Float): Bitmap {
        val scale = size.toFloat() / minOf(source.width, source.height)
        val matrix = Matrix().apply {
            setScale(scale, scale)
            postTranslate((size - source.width * scale) / 2f, (size - source.height * scale) / 2f)
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            shader = BitmapShader(source, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setLocalMatrix(matrix) }
        }
        val output = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        Canvas(output).drawRoundRect(RectF(0f, 0f, size.toFloat(), size.toFloat()), radius, radius, paint)
        if (output !== source) source.recycle()
        return output
    }

    // Sharp up to the full height of a 4x2 widget on a tablet (about 250 dp), still small for RemoteViews.
    private const val COVER_DP = 256f
    private const val MAX_COVER_PX = 512
}
