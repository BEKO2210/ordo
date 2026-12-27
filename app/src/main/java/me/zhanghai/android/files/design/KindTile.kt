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

/** The kinds of files that have a colour of their own in the new design; [step] is their place in a [ColourWorld]. */
enum class Kind(@ColorRes private val light: Int, @ColorRes private val deep: Int, private val step: Int) {
    // The steps follow the home tiles' rows and columns, so the colours flow along the diagonal.
    IMAGE(R.color.tile_image_light, R.color.tile_image, 0),
    SCREENSHOT(R.color.tile_screenshot_light, R.color.tile_screenshot, 3),
    VIDEO(R.color.tile_video_light, R.color.tile_video, 1),
    AUDIO(R.color.tile_audio_light, R.color.tile_audio, 2),
    DOCUMENT(R.color.tile_document_light, R.color.tile_document, 1),
    DOWNLOAD(R.color.tile_download_light, R.color.tile_download, 2),
    APP(R.color.tile_app_light, R.color.tile_app, 3),
    ARCHIVE(R.color.tile_archive_light, R.color.tile_archive, 2),
    TOOLS(R.color.tile_tools_light, R.color.tile_tools, 3),
    SAFE(R.color.tile_safe_light, R.color.tile_safe, 4),
    OTHER(R.color.tile_other_light, R.color.tile_other, 4);

    fun tone(context: Context, world: ColourWorld? = ColourWorld.current): KindTone =
        world?.tone(step) ?: KindTone.of(context, light, deep)
}

val MimeTypeIcon.kind: Kind
    get() = when (this) {
        MimeTypeIcon.IMAGE -> Kind.IMAGE
        MimeTypeIcon.VIDEO -> Kind.VIDEO
        MimeTypeIcon.AUDIO -> Kind.AUDIO
        MimeTypeIcon.ARCHIVE -> Kind.ARCHIVE
        MimeTypeIcon.APK -> Kind.APP
        MimeTypeIcon.DOCUMENT, MimeTypeIcon.EBOOK, MimeTypeIcon.PDF, MimeTypeIcon.PRESENTATION,
        MimeTypeIcon.SPREADSHEET, MimeTypeIcon.TEXT, MimeTypeIcon.WORD, MimeTypeIcon.EXCEL,
        MimeTypeIcon.POWERPOINT -> Kind.DOCUMENT
        else -> Kind.OTHER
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
