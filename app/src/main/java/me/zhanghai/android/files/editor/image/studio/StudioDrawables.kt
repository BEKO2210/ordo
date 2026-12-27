/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image.studio

import android.animation.ValueAnimator
import android.content.Context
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
import android.view.View
import android.view.animation.LinearInterpolator
import android.view.animation.PathInterpolator
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.withTranslation
import me.zhanghai.android.files.design.PictureBackdropDrawable
import me.zhanghai.android.files.design.StudioTone
import me.zhanghai.android.files.ui.Motion
import me.zhanghai.android.files.util.dpToDimension

/** Behind the whole studio: near black, then the picture out of focus, and violet light while the AI studio is open. */
internal class StudioBackdropDrawable : Drawable() {
    private var picture: PictureBackdropDrawable? = null
    private var pictureAlpha = 0f
    private val violet = StudioTone.VIOLET.tone().deep
    private val pink = StudioTone.PINK.tone().deep
    private val upper = Paint()
    private val lower = Paint()

    var studio = 0f
        set(value) {
            field = value.coerceIn(0f, 1f)
            invalidateSelf()
        }

    fun setPicture(drawable: PictureBackdropDrawable, animate: Boolean) {
        picture = drawable.also { it.bounds = bounds }
        pictureAlpha = if (animate) 0f else 1f
        if (animate) ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 340
            interpolator = PathInterpolator(.2f, 0f, 0f, 1f)
            addUpdateListener { pictureAlpha = it.animatedValue as Float; invalidateSelf() }
            start()
        }
        invalidateSelf()
    }

    override fun onBoundsChange(bounds: Rect) {
        picture?.bounds = bounds
        val size = maxOf(1f, maxOf(bounds.width(), bounds.height()).toFloat())
        upper.shader = RadialGradient(
            bounds.width() * .1f, bounds.height() * .05f, size * .6f,
            ColorUtils.setAlphaComponent(violet, 0x8C), ColorUtils.setAlphaComponent(violet, 0), Shader.TileMode.CLAMP
        )
        lower.shader = RadialGradient(
            bounds.width() * .95f, bounds.height().toFloat(), size * .5f,
            ColorUtils.setAlphaComponent(pink, 0x66), ColorUtils.setAlphaComponent(pink, 0), Shader.TileMode.CLAMP
        )
    }

    override fun draw(canvas: Canvas) {
        canvas.drawColor(BASE)
        picture?.let {
            it.alpha = (pictureAlpha * 255).toInt()
            it.draw(canvas)
        }
        if (studio <= 0f) return
        canvas.drawColor(ColorUtils.setAlphaComponent(BASE, (0xB3 * studio).toInt()))
        upper.alpha = (255 * studio).toInt()
        lower.alpha = upper.alpha
        canvas.drawPaint(upper)
        canvas.drawPaint(lower)
    }

    override fun setAlpha(alpha: Int) {}

    override fun setColorFilter(colorFilter: ColorFilter?) {}

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.OPAQUE

    companion object {
        const val BASE = 0xFF060814.toInt()
    }
}

/** The one main action of a screen: violet over blue to cyan. The deep tones carry white text at 4.5 : 1. */
internal class GradientPillDrawable(context: Context) : Drawable() {
    private val inset = context.dpToDimension(3)
    private val rimWidth = context.dpToDimension(1)
    private val colours = listOf(StudioTone.VIOLET, StudioTone.BLUE, StudioTone.CYAN).map { it.tone().deep }.toIntArray()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = rimWidth }
    private val area = RectF()
    private var enabled = true

    override fun onBoundsChange(bounds: Rect) {
        area.set(bounds)
        fill.shader = LinearGradient(area.left, 0f, area.right, 0f, colours, null, Shader.TileMode.CLAMP)
        glow.shader = fill.shader
        rim.shader = LinearGradient(0f, area.top, 0f, area.bottom, 0x80FFFFFF.toInt(), 0x0DFFFFFF, Shader.TileMode.CLAMP)
    }

    override fun isStateful() = true

    override fun onStateChange(state: IntArray): Boolean {
        val now = android.R.attr.state_enabled in state
        if (now == enabled) return false
        enabled = now
        invalidateSelf()
        return true
    }

    override fun draw(canvas: Canvas) {
        val alpha = if (enabled) 255 else 0x4D
        glow.alpha = if (enabled) 0x40 else 0
        val around = area.height() / 2
        canvas.drawRoundRect(area, around, around, glow)
        fill.alpha = alpha
        rim.alpha = alpha
        val round = around - inset
        canvas.drawRoundRect(area.left + inset, area.top + inset, area.right - inset, area.bottom - inset, round, round, fill)
        canvas.drawRoundRect(
            area.left + inset + rimWidth / 2, area.top + inset + rimWidth / 2, area.right - inset - rimWidth / 2,
            area.bottom - inset - rimWidth / 2, round, round, rim
        )
    }

    override fun setAlpha(alpha: Int) {}

    override fun setColorFilter(colorFilter: ColorFilter?) {}

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

/** The soft shadow under the picture card. Drawn, not cast: an elevated picture would lie above its own crop frame and masks. */
internal class PictureShadowDrawable(context: Context) : Drawable() {
    private val step = context.dpToDimension(5)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x14000000 }
    private val area = RectF()
    private var radius = 0f

    fun place(picture: RectF, corner: Float) {
        area.set(picture)
        radius = corner
        invalidateSelf()
    }

    override fun draw(canvas: Canvas) {
        if (area.isEmpty) return
        for (ring in 1..5) {
            val reach = ring * step
            canvas.drawRoundRect(
                area.left - reach, area.top - reach + step, area.right + reach, area.bottom + reach + step,
                radius + reach, radius + reach, paint
            )
        }
    }

    override fun setAlpha(alpha: Int) {}

    override fun setColorFilter(colorFilter: ColorFilter?) {}

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

/** A ratio drawn as its own small frame, for the crop pills. */
internal class RatioDrawable(context: Context, private val ratio: Float?) : Drawable() {
    private val corner = context.dpToDimension(2)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = context.dpToDimension(1.6f)
        color = StudioTone.BLUE.tone().light
        if (ratio == null) pathEffect = android.graphics.DashPathEffect(floatArrayOf(context.dpToDimension(3), context.dpToDimension(2)), 0f)
    }
    private val frame = RectF()

    override fun onBoundsChange(bounds: Rect) {
        val size = minOf(bounds.width(), bounds.height()) - 2 * line.strokeWidth
        val shape = ratio ?: 1f
        val w = if (shape >= 1f) size else size * shape
        val h = if (shape >= 1f) size / shape else size
        frame.set(bounds.exactCenterX() - w / 2, bounds.exactCenterY() - h / 2, bounds.exactCenterX() + w / 2, bounds.exactCenterY() + h / 2)
    }

    override fun draw(canvas: Canvas) = canvas.drawRoundRect(frame, corner, corner, line)

    override fun setAlpha(alpha: Int) {
        line.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {}

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

/** A light that runs over the picture while a model works on it. Runs only while it is shown. */
internal class ScanLightView(context: Context) : View(context) {
    private val tone = StudioTone.VIOLET.tone()
    private val band = context.dpToDimension(89)
    private val beam = Paint()
    private val core = Paint().apply { color = Color.WHITE }
    private val veil = Paint().apply { color = ColorUtils.setAlphaComponent(tone.deep, 0x2E) }
    private var at = .5f
    private var down = true
    private var animator: ValueAnimator? = null

    var imageBounds = RectF()
        set(value) {
            field.set(value)
            invalidate()
        }

    init {
        beam.shader = LinearGradient(
            0f, -band, 0f, 0f, ColorUtils.setAlphaComponent(tone.light, 0), ColorUtils.setAlphaComponent(tone.light, 0x99),
            Shader.TileMode.CLAMP
        )
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        animator?.cancel()
        animator = null
        if (!isVisible || !Motion.any) return
        animator = ValueAnimator.ofFloat(0f, 2f).apply {
            duration = 3000
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                val now = it.animatedValue as Float
                down = now < 1f
                val way = if (down) now else 2f - now
                at = way * way * (3 - 2 * way)
                invalidate()
            }
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        if (imageBounds.isEmpty) return
        canvas.save()
        canvas.clipRect(imageBounds)
        canvas.drawRect(imageBounds, veil)
        canvas.withTranslation(imageBounds.left, imageBounds.top + at * imageBounds.height()) {
            // The tail follows the light.
            if (!down) scale(1f, -1f)
            drawRect(0f, -band, imageBounds.width(), 0f, beam)
            drawRect(0f, -context.dpToDimension(1), imageBounds.width(), context.dpToDimension(1), core)
        }
        canvas.restore()
    }
}
