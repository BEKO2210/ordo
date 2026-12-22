/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.design

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewOutlineProvider
import androidx.annotation.ColorInt
import androidx.annotation.ColorRes
import androidx.core.graphics.ColorUtils
import kotlin.math.roundToInt
import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.MimeTypeIcon

/** The colour a file without a picture wears in the new design, the same as its category on the home screen. */
@get:ColorRes
val MimeTypeIcon.tileColorRes: Int
    get() = when (this) {
        MimeTypeIcon.IMAGE -> R.color.tile_image
        MimeTypeIcon.VIDEO -> R.color.tile_video
        MimeTypeIcon.AUDIO -> R.color.tile_audio
        MimeTypeIcon.ARCHIVE -> R.color.tile_archive
        MimeTypeIcon.APK -> R.color.tile_app
        MimeTypeIcon.DOCUMENT, MimeTypeIcon.EBOOK, MimeTypeIcon.PDF, MimeTypeIcon.PRESENTATION,
        MimeTypeIcon.SPREADSHEET, MimeTypeIcon.TEXT, MimeTypeIcon.WORD, MimeTypeIcon.EXCEL,
        MimeTypeIcon.POWERPOINT -> R.color.tile_document
        else -> R.color.tile_other
    }

/** White or near black, whichever is easier to see on [tile]. */
@ColorInt
fun onTile(@ColorInt tile: Int): Int =
    if (ColorUtils.calculateContrast(Color.WHITE, tile) >= 4.5) Color.WHITE else 0xFF0B1218.toInt()

/** A file or folder without a picture: its [icon] in the middle of a tile in the colour of its kind. */
class KindTileDrawable(private val icon: Drawable, @ColorInt tile: Int) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = tile }

    init {
        icon.mutate().setTint(onTile(tile))
    }

    override fun onBoundsChange(bounds: Rect) {
        // The icon and the corners follow the tile by the golden ratio: 34/21/8, 55/34/13, 89/55/21.
        val inset = (bounds.width() * (1 - 0.618f) / 2).roundToInt()
        icon.setBounds(bounds.left + inset, bounds.top + inset, bounds.right - inset, bounds.bottom - inset)
    }

    override fun draw(canvas: Canvas) {
        val radius = tileRadius(bounds.width().toFloat())
        canvas.drawRoundRect(RectF(bounds), radius, radius, paint)
        icon.draw(canvas)
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
        icon.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

fun tileRadius(size: Float): Float = size * 0.236f

fun View.clipToRoundRect(radiusPx: Float) {
    outlineProvider = object : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) {
            outline.setRoundRect(0, 0, view.width, view.height, radiusPx)
        }
    }
    clipToOutline = true
}
