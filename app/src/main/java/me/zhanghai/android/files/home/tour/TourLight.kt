/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.home.tour

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.Configuration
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
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import androidx.core.graphics.ColorUtils
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import me.zhanghai.android.files.R
import me.zhanghai.android.files.design.ColourWorld
import me.zhanghai.android.files.design.Kind
import me.zhanghai.android.files.design.KindTone
import me.zhanghai.android.files.design.StudioTone
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.ui.Motion
import me.zhanghai.android.files.util.dpToDimension
import me.zhanghai.android.files.util.getColorByAttr
import me.zhanghai.android.files.util.valueCompat

internal val Context.isNight: Boolean
    get() = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

/** What somebody chose on the second step: the design and, for the new one, its colours. */
internal data class TourLook(val isNew: Boolean, val worldId: Int) {
    /** Null for Ordo's own colours. */
    val world: ColourWorld?
        get() = if (isNew) ColourWorld.of(worldId) else null

    /** The colours of the primary button and the progress lines, all dark enough for white text; one colour for classic. */
    fun accents(context: Context): IntArray = world?.let { world ->
        intArrayOf(0, 2, 4).map { world.tone(it).at(ColourWorld.TEXT_AT) }.toIntArray()
    } ?: if (isNew) {
        intArrayOf(StudioTone.VIOLET.tone(null).deep, StudioTone.BLUE.tone(null).deep, StudioTone.CYAN.tone(null).deep)
    } else {
        classicAccent(context).let { intArrayOf(it, it, it) }
    }

    fun onAccent(context: Context): Int =
        if (isNew || ColorUtils.calculateContrast(Color.WHITE, classicAccent(context)) >= 4.5) Color.WHITE else 0xFF0B1218.toInt()

    // A screen that was opened with a colour world has that world's accent in its theme.
    private fun classicAccent(context: Context): Int =
        if (ColourWorld.current == null) context.getColorByAttr(androidx.appcompat.R.attr.colorPrimary)
        else context.getColor(R.color.accent_aurora_primary)

    fun tone(tone: StudioTone): KindTone = tone.tone(world)

    /** The accent as the two tones of an orb. */
    fun accentTone(context: Context): KindTone = if (isNew) tone(StudioTone.BLUE) else KindTone.of(classicAccent(context))

    companion object {
        val current: TourLook
            get() = TourLook(Settings.isNewDesign, Settings.COLOUR_WORLD.valueCompat)
    }
}

/** The light of the new design in the colours of a [TourLook], which needs not be the one in use (AmbientDrawable's is). */
internal class LightDrawable(context: Context, look: TourLook, strength: Float = 1f) : Drawable() {
    private val share = (if (context.isNight) 0.36f else 0.30f) * strength
    private val colours = look.world?.let { listOf(it.tone(0).deep, it.tone(4).light, it.tone(2).deep) }
        ?: listOf(Kind.DOCUMENT, Kind.IMAGE, Kind.AUDIO).map { it.tone(context, null).deep }
    private val lights = List(3) { Paint(Paint.ANTI_ALIAS_FLAG) }

    /** From 0 to 1 once around: the lights drift a little on circles of their own. */
    var turn = 0f

    override fun onBoundsChange(bounds: Rect) {
        val w = bounds.width().toFloat()
        val h = bounds.height().toFloat()
        val size = maxOf(1f, minOf(w, h * 0.8f))
        fun light(index: Int, x: Float, y: Float, radius: Float, part: Float) {
            lights[index].shader = RadialGradient(
                bounds.left + x * w, bounds.top + y * h, radius * size, colours[index].withAlpha(share * part),
                colours[index].withAlpha(0f), Shader.TileMode.CLAMP
            )
        }
        light(0, 0.08f, 0.10f, 0.95f, 1f)
        light(1, 1.02f, 0.46f, 0.85f, 0.8f)
        light(2, 0.20f, 0.98f, 0.90f, 0.55f)
    }

    override fun draw(canvas: Canvas) {
        val reach = bounds.width() * 0.10f
        for (index in lights.indices) {
            val angle = (turn + index / 3f) * 2 * PI.toFloat()
            val x = if (turn == 0f) 0f else reach * (sin(angle) - sin(index / 3f * 2 * PI.toFloat()))
            val y = if (turn == 0f) 0f else reach * (cos(angle) - cos(index / 3f * 2 * PI.toFloat()))
            canvas.save()
            canvas.translate(x, y)
            canvas.drawPaint(lights[index])
            canvas.restore()
        }
    }

    override fun setAlpha(alpha: Int) {
        lights.forEach { it.alpha = alpha }
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {}

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

/** The page behind the tour: its light changes to another look's with a cross-fade and drifts slowly while it is seen. */
class TourLightView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    private val base = context.getColorByAttr(android.R.attr.colorBackground)
    private var light: LightDrawable? = null
    private var before: LightDrawable? = null
    private var shown = 1f
    private var fade: ValueAnimator? = null
    private val drift = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 34_000
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            val turn = it.animatedValue as Float
            light?.turn = turn
            before?.turn = turn
            invalidate()
        }
    }

    internal fun show(look: TourLook, lit: Boolean, animate: Boolean) {
        // Classic is a plain page; a breath of light keeps the tour itself from going flat.
        val next = LightDrawable(context, if (lit) look.copy(isNew = true) else look, if (lit || look.isNew) 1f else 0.16f)
        next.setBounds(0, 0, width, height)
        next.turn = light?.turn ?: 0f
        fade?.cancel()
        before = light.takeIf { animate && Motion.any }
        light = next
        shown = 1f
        if (before != null) {
            fade = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 450
                addUpdateListener { shown = it.animatedValue as Float; if (shown == 1f) before = null; invalidate() }
                start()
            }
        }
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        light?.setBounds(0, 0, w, h)
        before?.setBounds(0, 0, w, h)
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(base)
        before?.let { it.alpha = (255 * (1 - shown)).toInt(); it.draw(canvas) }
        light?.let { it.alpha = (255 * shown).toInt(); it.draw(canvas) }
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        if (isVisible && Motion.full) drift.start() else drift.cancel()
    }

    override fun onDetachedFromWindow() {
        drift.cancel()
        fade?.end()
        super.onDetachedFromWindow()
    }
}

/** The face of the primary button: three colours from left to right that glide to those of another look. */
internal class PillDrawable(context: Context, private var colours: IntArray) : Drawable() {
    private val radius = context.dpToDimension(28f)
    private val rimWidth = context.dpToDimension(1f)
    private val face = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = rimWidth }
    private val rect = RectF()

    fun set(colours: IntArray) {
        this.colours = colours
        updateShader()
        invalidateSelf()
    }

    override fun onBoundsChange(bounds: Rect) = updateShader()

    private fun updateShader() {
        rect.set(bounds)
        face.shader = LinearGradient(rect.left, rect.top, rect.right, rect.bottom, colours, null, Shader.TileMode.CLAMP)
        // One colour is the classic button, which has no rim.
        val bright = if (colours.first() == colours.last()) 0f else 0.45f
        rim.shader = LinearGradient(
            0f, rect.top, 0f, rect.bottom, Color.WHITE.withAlpha(bright), Color.WHITE.withAlpha(0f), Shader.TileMode.CLAMP
        )
        rect.inset(rimWidth / 2, rimWidth / 2)
    }

    override fun draw(canvas: Canvas) {
        canvas.drawRoundRect(rect, radius, radius, face)
        canvas.drawRoundRect(rect, radius, radius, rim)
    }

    override fun getOutline(outline: Outline) = outline.setRoundRect(bounds, radius)

    override fun setAlpha(alpha: Int) {
        face.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {}

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

/** One thin line per step; the ones behind and the current one are filled. */
class TourProgressView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    private val thickness = context.dpToDimension(4f)
    private val gap = context.dpToDimension(5f)
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColorByAttr(com.google.android.material.R.attr.colorOnSurface).withAlpha(0.18f)
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private var animator: ValueAnimator? = null
    private var colours = intArrayOf(Color.GRAY, Color.GRAY, Color.GRAY)

    var count = 5
        set(value) {
            field = value
            invalidate()
        }

    /** How many lines are full; the fraction belongs to the one that fills. */
    internal var filled = 0f
        private set

    internal fun setColours(colours: IntArray) {
        this.colours = colours
        updateShader()
    }

    fun fillTo(steps: Int, animate: Boolean) {
        animator?.cancel()
        if (!animate || !Motion.any) {
            filled = steps.toFloat()
            invalidate()
            return
        }
        animator = ValueAnimator.ofFloat(filled, steps.toFloat()).apply {
            duration = 450
            addUpdateListener { filled = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = updateShader()

    private fun updateShader() {
        fill.shader = LinearGradient(0f, 0f, maxOf(1f, width.toFloat()), 0f, colours, null, Shader.TileMode.CLAMP)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val length = (width - gap * (count - 1)) / count
        val top = (height - thickness) / 2
        val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
        for (line in 0 until count) {
            val left = (if (rtl) count - 1 - line else line) * (length + gap)
            canvas.drawRoundRect(left, top, left + length, top + thickness, thickness / 2, thickness / 2, track)
            val part = (filled - line).coerceIn(0f, 1f) * length
            if (part <= 0f) continue
            val from = if (rtl) left + length - part else left
            canvas.drawRoundRect(from, top, from + part, top + thickness, thickness / 2, thickness / 2, fill)
        }
    }

    override fun onDetachedFromWindow() {
        animator?.end()
        super.onDetachedFromWindow()
    }
}
