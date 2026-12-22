/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.design

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewOutlineProvider
import androidx.annotation.ColorInt
import androidx.annotation.ColorRes
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import kotlin.math.roundToInt
import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.MimeTypeIcon

/** The two tones of a kind of file, light on top and deep below. */
class KindTone(@ColorInt val light: Int, @ColorInt val deep: Int) {
    /** The colour at [y] from 0 (top) to 1; deep from [DEEP_FROM] on, where the text stands. */
    @ColorInt
    fun at(y: Float): Int = ColorUtils.blendARGB(light, deep, (y / DEEP_FROM).coerceAtMost(1f))

    companion object {
        const val DEEP_FROM = 0.7f

        fun of(context: Context, @ColorRes light: Int, @ColorRes deep: Int) =
            KindTone(ContextCompat.getColor(context, light), ContextCompat.getColor(context, deep))

        /** Of one colour somebody chose, such as a folder's. */
        fun of(@ColorInt color: Int) = KindTone(
            ColorUtils.blendARGB(color, Color.WHITE, 0.2f), ColorUtils.blendARGB(color, Color.BLACK, 0.08f)
        )
    }
}

/** What a file without a picture wears in the new design, the same as its category on the home screen. */
fun MimeTypeIcon.tone(context: Context): KindTone = when (this) {
    MimeTypeIcon.IMAGE -> KindTone.of(context, R.color.tile_image_light, R.color.tile_image)
    MimeTypeIcon.VIDEO -> KindTone.of(context, R.color.tile_video_light, R.color.tile_video)
    MimeTypeIcon.AUDIO -> KindTone.of(context, R.color.tile_audio_light, R.color.tile_audio)
    MimeTypeIcon.ARCHIVE -> KindTone.of(context, R.color.tile_archive_light, R.color.tile_archive)
    MimeTypeIcon.APK -> KindTone.of(context, R.color.tile_app_light, R.color.tile_app)
    MimeTypeIcon.DOCUMENT, MimeTypeIcon.EBOOK, MimeTypeIcon.PDF, MimeTypeIcon.PRESENTATION,
    MimeTypeIcon.SPREADSHEET, MimeTypeIcon.TEXT, MimeTypeIcon.WORD, MimeTypeIcon.EXCEL,
    MimeTypeIcon.POWERPOINT -> KindTone.of(context, R.color.tile_document_light, R.color.tile_document)
    else -> KindTone.of(context, R.color.tile_other_light, R.color.tile_other)
}

/** What an icon is drawn in on [tile]: white where it stands out (3:1), else near black. */
@ColorInt
fun onTile(@ColorInt tile: Int): Int =
    if (ColorUtils.calculateContrast(Color.WHITE, tile) >= 3) Color.WHITE else 0xFF0B1218.toInt()

/**
 * A surface in a kind's two tones with light falling on it from above; [icon], if any, in its middle. The icon
 * and the corners follow the size by the golden ratio: 34/21/8, 55/34/13, 89/55/21.
 */
class KindTileDrawable(
    private val tone: KindTone, private val icon: Drawable? = null, private val radius: Float? = null
) : Drawable() {
    private val surface = Paint(Paint.ANTI_ALIAS_FLAG)
    private val light = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    init {
        icon?.mutate()?.setTint(onTile(tone.at(0.5f)))
    }

    override fun onBoundsChange(bounds: Rect) {
        rect.set(bounds)
        val half = (minOf(bounds.width(), bounds.height()) * 0.309f).roundToInt()
        icon?.setBounds(
            bounds.centerX() - half, bounds.centerY() - half, bounds.centerX() + half, bounds.centerY() + half
        )
        surface.shader = LinearGradient(
            0f, rect.top, 0f, rect.top + rect.height() * KindTone.DEEP_FROM,
            tone.light, tone.deep, Shader.TileMode.CLAMP
        )
        light.shader = RadialGradient(
            rect.centerX(), rect.top, maxOf(1f, rect.width() * 0.618f),
            0x2EFFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP
        )
    }

    override fun draw(canvas: Canvas) {
        val radius = radius ?: tileRadius(minOf(rect.width(), rect.height()))
        canvas.drawRoundRect(rect, radius, radius, surface)
        canvas.drawRoundRect(rect, radius, radius, light)
        icon?.draw(canvas)
    }

    override fun setAlpha(alpha: Int) {
        surface.alpha = alpha
        light.alpha = alpha
        icon?.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        surface.colorFilter = colorFilter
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
