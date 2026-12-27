/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image.studio

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.LayerDrawable
import android.view.View
import android.view.animation.LinearInterpolator
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.withTranslation
import me.zhanghai.android.files.design.GlassDrawable
import me.zhanghai.android.files.design.StudioTone
import me.zhanghai.android.files.ui.Motion
import me.zhanghai.android.files.util.dpToDimension
import me.zhanghai.android.files.util.dpToDimensionPixelSize

/** The ground of the studio: neutral, so that the picture alone brings colour. */
internal fun studioGround() = GradientDrawable(
    GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xFF15181D.toInt(), 0xFF0E1014.toInt())
)

/** A main action as one calm pill in [colour]; resting it is only a hint of it. */
internal fun solidPill(context: Context, colour: Int) = InsetDrawable(GradientDrawable().apply {
    cornerRadius = context.dpToDimension(24)
    color = ColorStateList(
        arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf()), intArrayOf(ColorUtils.setAlphaComponent(colour, 0x33), colour)
    )
}, 0, context.dpToDimensionPixelSize(3), 0, context.dpToDimensionPixelSize(3))

/** "Save" and the main button of a card: light, with [ON_LIGHT] text. */
internal const val LIGHT_PILL = 0xFFE8EBF2.toInt()
internal const val ON_LIGHT = 0xFF11141A.toInt()

/** Glass that stays readable on a bright photo or over other controls: the pane lies on a dark ground. */
internal fun darkGlass(context: Context, radius: Int, ground: Int = 0xA612151B.toInt()) = LayerDrawable(arrayOf(
    GradientDrawable().apply { cornerRadius = context.dpToDimension(radius); setColor(ground) },
    GlassDrawable(context, context.dpToDimension(radius))
))

/** A ratio drawn as its own small frame, for the crop pills. */
internal class RatioDrawable(context: Context, private val ratio: Float?) : Drawable() {
    private val corner = context.dpToDimension(2)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = context.dpToDimension(1.6f)
        color = Color.WHITE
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
