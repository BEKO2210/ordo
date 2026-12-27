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
import android.view.Gravity
import android.view.View
import android.view.animation.LinearInterpolator
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.withTranslation
import me.zhanghai.android.files.design.KindTone
import me.zhanghai.android.files.ui.Motion
import me.zhanghai.android.files.util.dpToDimension
import me.zhanghai.android.files.util.dpToDimensionPixelSize

// Three neutral steps instead of shadows: the canvas behind the picture, the bars, and what is raised on them.
internal const val CANVAS = 0xFF0E0F11.toInt()
internal const val BAR = 0xFF1A1B1E.toInt()
internal const val RAISED = 0xFF26282C.toInt()
/** The ground of a sign. */
internal const val CIRCLE = 0xD926282C.toInt()
internal const val HAIRLINE = 0x14FFFFFF
/** The blue-violet that is the new design's accent, in its light and its deep tone. */
internal val STUDIO_ACCENT = KindTone(0xFFB1BCFF.toInt(), 0xFF4C59C7.toInt())

/** The part of the photo a tool takes, while it is chosen. */
internal const val MASK_TINT = 0x8CD9379B.toInt()
/** Signs and names that are not chosen: 7 : 1 on a bar. */
internal const val QUIET = 0xFFB4B7BE.toInt()
/** "Save": light, with [ON_LIGHT] text. */
internal const val LIGHT_PILL = 0xFFF1F2F4.toInt()
internal const val ON_LIGHT = 0xFF111214.toInt()

/** A calm surface with a hairline, for what lies on the canvas or on a bar. */
internal fun pane(context: Context, radius: Int, colour: Int = RAISED) = GradientDrawable().apply {
    cornerRadius = context.dpToDimension(radius)
    setColor(colour)
    setStroke(context.dpToDimensionPixelSize(1), HAIRLINE)
}

/** The ground of a button that lies on the picture itself. */
internal fun overPicture(context: Context, radius: Int) = pane(context, radius, 0xB31A1B1E.toInt())

/** [drawable] drawn [x] and [y] dp smaller than its view, which keeps its touch area and, other than with InsetDrawable, its padding. */
internal fun slim(context: Context, drawable: Drawable, x: Int = 0, y: Int = 3): Drawable = context.dpToDimensionPixelSize(x).let { side ->
    val edge = context.dpToDimensionPixelSize(y)
    object : InsetDrawable(drawable, side, edge, side, edge) {
        override fun getPadding(padding: Rect): Boolean {
            padding.setEmpty()
            return false
        }
    }
}

/** A main action as one pill in [colour]; resting it is only a hint of it. */
internal fun solidPill(context: Context, colour: Int) = slim(context, GradientDrawable().apply {
    cornerRadius = context.dpToDimension(24)
    color = ColorStateList(
        arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf()), intArrayOf(ColorUtils.setAlphaComponent(colour, 0x33), colour)
    )
}, y = 4)

/** Under the options that lie on the picture's lower edge: a fade into the canvas, solid from [solidFrom] on. */
internal class PanelFadeDrawable : Drawable() {
    private val paint = Paint()
    var fadeEnd = 0
    var solidFrom = 0

    fun place(fadeEnd: Int, solidFrom: Int) {
        if (fadeEnd == this.fadeEnd && solidFrom == this.solidFrom) return
        this.fadeEnd = fadeEnd
        this.solidFrom = maxOf(solidFrom, fadeEnd + 1)
        val end = this.solidFrom.toFloat()
        paint.shader = LinearGradient(
            0f, 0f, 0f, end, intArrayOf(ColorUtils.setAlphaComponent(CANVAS, 0), ColorUtils.setAlphaComponent(CANVAS, 0xB8), CANVAS),
            floatArrayOf(0f, fadeEnd / end, 1f), Shader.TileMode.CLAMP
        )
        invalidateSelf()
    }

    override fun draw(canvas: Canvas) {
        if (paint.shader != null) canvas.drawRect(bounds, paint)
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

    private var tint: ColorStateList? = null

    override fun setTintList(tint: ColorStateList?) {
        this.tint = tint
        onStateChange(state)
    }

    override fun isStateful() = tint?.isStateful == true

    override fun onStateChange(state: IntArray): Boolean {
        line.color = tint?.getColorForState(state, Color.WHITE) ?: Color.WHITE
        invalidateSelf()
        return true
    }

    override fun setAlpha(alpha: Int) {
        line.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {}

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

/** A light that runs over the picture while a model works on it. Runs only while it is shown. */
internal class ScanLightView(context: Context, private val accent: Int) : View(context) {
    private val band = context.dpToDimension(89)
    private val beam = Paint()
    private val core = Paint().apply { color = Color.WHITE }
    private val veil = Paint().apply { color = 0x59000000 }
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
            0f, -band, 0f, 0f, ColorUtils.setAlphaComponent(accent, 0), ColorUtils.setAlphaComponent(accent, 0x99),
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

/** A thin line at the end of a view: what is done at once ends there. */
internal fun Context.edgeLine(): Drawable = LayerDrawable(arrayOf(GradientDrawable().apply { setColor(0x33FFFFFF) })).apply {
    setLayerSize(0, dpToDimensionPixelSize(1), dpToDimensionPixelSize(32))
    setLayerGravity(0, Gravity.END or Gravity.CENTER_VERTICAL)
}
