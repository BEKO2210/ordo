/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.design

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import androidx.annotation.ColorInt
import androidx.core.graphics.ColorUtils
import me.zhanghai.android.files.util.dpToDimension
import me.zhanghai.android.files.util.getColorByAttr

private val Context.isNight: Boolean
    get() = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

/**
 * A pane of glass: a sheer fill that lets the [AmbientDrawable] behind it through, a rim that is bright where the
 * light comes from (above) and fades downwards, and, with [glow], the colour of what lies on it shining through
 * around [glowAt] of its height. No blur: a blur per tile costs frames, and over soft light it shows nothing more.
 */
class GlassDrawable(
    context: Context,
    private val radius: Float = context.dpToDimension(21f),
    @ColorInt private val glow: Int? = null,
    private val glowAt: Float = 0.34f
) : Drawable() {
    private val night = context.isNight
    private val rimWidth = context.dpToDimension(1f)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shine = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = rimWidth }
    private val rect = RectF()
    private val inner = RectF()

    override fun onBoundsChange(bounds: Rect) {
        rect.set(bounds)
        inner.set(bounds)
        inner.inset(rimWidth / 2, rimWidth / 2)
        val (fillTop, fillBottom) = if (night) 0x24FFFFFF to 0x0FFFFFFF else 0xE6FFFFFF.toInt() to 0xA6FFFFFF.toInt()
        fill.shader = LinearGradient(0f, rect.top, 0f, rect.bottom, fillTop, fillBottom, Shader.TileMode.CLAMP)
        val (rimTop, rimBottom) = if (night) 0x66FFFFFF to 0x0DFFFFFF else 0xFFFFFFFF.toInt() to 0x1F5B6B8A
        rim.shader = LinearGradient(0f, rect.top, 0f, rect.bottom, rimTop, rimBottom, Shader.TileMode.CLAMP)
        shine.shader = glow?.let {
            RadialGradient(
                rect.centerX(), rect.top + rect.height() * glowAt, maxOf(1f, rect.width() * 0.72f),
                ColorUtils.setAlphaComponent(it, if (night) 0x5C else 0x30), ColorUtils.setAlphaComponent(it, 0),
                Shader.TileMode.CLAMP
            )
        }
    }

    override fun draw(canvas: Canvas) {
        canvas.drawRoundRect(rect, radius, radius, fill)
        if (shine.shader != null) canvas.drawRoundRect(rect, radius, radius, shine)
        canvas.drawRoundRect(inner, radius - rimWidth / 2, radius - rimWidth / 2, rim)
    }

    override fun setAlpha(alpha: Int) {
        fill.alpha = alpha
        shine.alpha = alpha
        rim.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {}

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

/** [sign] in the middle of a pane of glass, [size] wide: what stands for a file that has no picture of its own. */
class SignOnGlassDrawable(private val glass: Drawable, private val sign: Drawable, private val size: Int) : Drawable() {
    override fun onBoundsChange(bounds: Rect) {
        glass.bounds = bounds
        val left = bounds.centerX() - size / 2
        val top = bounds.centerY() - size / 2
        sign.setBounds(left, top, left + size, top + size)
    }

    override fun draw(canvas: Canvas) {
        glass.draw(canvas)
        sign.draw(canvas)
    }

    override fun setAlpha(alpha: Int) {}

    override fun setColorFilter(colorFilter: ColorFilter?) {}

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

/**
 * Soft light in the colours of the design behind the home screen, so that the glass on it has something to let
 * through: one glow from the upper left, one from the right, a faint one from below. It stands still while the
 * content moves over it.
 */
class AmbientDrawable(context: Context) : Drawable() {
    private val base = context.getColorByAttr(android.R.attr.colorBackground)
    private val strength = if (context.isNight) 0.36f else 0.30f
    private val colours = ColourWorld.current?.let { listOf(it.tone(0).deep, it.tone(4).light, it.tone(2).deep) }
        ?: listOf(Kind.DOCUMENT, Kind.IMAGE, Kind.AUDIO).map { it.tone(context, null).deep }
    private val lights = List(3) { Paint(Paint.ANTI_ALIAS_FLAG) }

    override fun onBoundsChange(bounds: Rect) {
        val w = bounds.width().toFloat()
        val h = bounds.height().toFloat()
        // x, y, radius in widths, share of the strength
        val places = listOf(
            floatArrayOf(0.08f * w, 0.10f * h, 0.95f, 1f), floatArrayOf(1.02f * w, 0.46f * h, 0.85f, 0.8f),
            floatArrayOf(0.20f * w, 0.98f * h, 0.90f, 0.55f)
        )
        lights.forEachIndexed { index, paint ->
            val (x, y, radius, share) = places[index]
            val colour = colours[index]
            paint.shader = RadialGradient(
                x, y, maxOf(1f, radius * w), ColorUtils.setAlphaComponent(colour, (255 * strength * share).toInt()),
                ColorUtils.setAlphaComponent(colour, 0), Shader.TileMode.CLAMP
            )
        }
    }

    override fun draw(canvas: Canvas) {
        canvas.drawColor(base)
        lights.forEach { canvas.drawPaint(it) }
    }

    override fun setAlpha(alpha: Int) {}

    override fun setColorFilter(colorFilter: ColorFilter?) {}

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = if (Color.alpha(base) == 255) PixelFormat.OPAQUE else PixelFormat.TRANSLUCENT
}
