/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.home.tour

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.withSave
import me.zhanghai.android.files.R
import me.zhanghai.android.files.design.GlassDrawable
import me.zhanghai.android.files.design.OrbDrawable
import me.zhanghai.android.files.design.StudioTone
import me.zhanghai.android.files.ui.Motion
import me.zhanghai.android.files.util.dpToDimension
import me.zhanghai.android.files.util.getColorByAttr

/**
 * What Android shows next, in small: a list of apps, Ordo in the middle, and a finger that turns its switch on. Once Ordo has
 * its access the switch stays on and a tick stands beside it.
 */
class AccessPictureView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    private val dp = context.dpToDimension(1f)
    private val ink = context.getColorByAttr(com.google.android.material.R.attr.colorOnSurface)
    private var row: Drawable = GlassDrawable(context)
    private var sign = SignPainter(emptyTones())
    private var tick: Drawable = tick(TourLook.current)
    private val words = Paint(Paint.ANTI_ALIAS_FLAG)
    private val off = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ColorUtils.blendARGB(context.getColorByAttr(android.R.attr.colorBackground), ink, 0.28f) }
    private val on = Paint(Paint.ANTI_ALIAS_FLAG)
    private val thumb = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val finger = Paint(Paint.ANTI_ALIAS_FLAG)
    private val touch = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val track = RectF()
    private var wide = 0f
    private var tall = 0f
    private var seconds = STILL
    private var colours = intArrayOf(Color.GRAY, Color.GRAY)

    private val clock = ValueAnimator.ofFloat(0f, LOOP).apply {
        duration = (LOOP * 1000).toLong()
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener { seconds = it.animatedValue as Float; invalidate() }
    }

    var isGranted = false
        set(value) {
            if (field == value) return
            field = value
            run()
        }

    init {
        // The words beside it say the same.
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    private fun emptyTones() = List(3) { StudioTone.BLUE.tone() }

    private fun tick(look: TourLook): Drawable = OrbDrawable(
        context, look.tone(StudioTone.GREEN), AppCompatResources.getDrawable(context, R.drawable.check_icon_white_24dp), glow = true
    )

    internal fun setLook(look: TourLook) {
        sign = SignPainter(listOf(StudioTone.VIOLET, StudioTone.CYAN, StudioTone.BLUE).map { look.tone(it) })
        tick = tick(look)
        row = if (look.isNew) {
            GlassDrawable(context)
        } else {
            ContextCompat.getDrawable(context, R.drawable.design_quiet_tile)!!.mutate()
        }
        colours = intArrayOf(look.tone(StudioTone.GREEN).at(0.35f), look.tone(StudioTone.GREEN).at(0.8f))
        updateSizes()
        invalidate()
    }

    private fun run() {
        clock.cancel()
        // Little motion turns the switch once by staying at the end; only full motion repeats it.
        if (!isGranted && Motion.full && isShown) clock.start() else seconds = STILL
        invalidate()
    }

    internal fun showAt(seconds: Float) {
        clock.cancel()
        this.seconds = seconds
        invalidate()
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        if (isVisible) run() else clock.cancel()
    }

    override fun onDetachedFromWindow() {
        clock.cancel()
        super.onDetachedFromWindow()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) = setMeasuredDimension(
        getDefaultSize(suggestedMinimumWidth, widthMeasureSpec),
        if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED) suggestedMinimumHeight
        else MeasureSpec.getSize(heightMeasureSpec)
    )

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = updateSizes()

    private fun updateSizes() {
        if (width == 0 || height == 0) return
        wide = minOf(width - 4 * dp, 377 * dp)
        tall = minOf(84 * dp, height * 0.40f)
        sign.setSize(tall * 0.52f)
        track.set(-tall * 0.36f, -tall * 0.205f, tall * 0.36f, tall * 0.205f)
        on.shader = LinearGradient(track.left, 0f, track.right, 0f, colours[0], colours[1], Shader.TileMode.CLAMP)
        val half = (wide / 2).toInt()
        row.setBounds(-half, (-tall / 2).toInt(), half, (tall / 2).toInt())
    }

    override fun onDraw(canvas: Canvas) {
        val gap = tall * 0.82f + 10 * dp
        val x = width / 2f
        val y = height / 2f
        // The apps above and below: only hinted at, smaller and fading.
        if (height > tall * 2.1f) for (side in intArrayOf(-1, 1)) canvas.withSave {
            translate(x, y + side * gap)
            scale(0.86f, 0.80f)
            other(this, side)
        }
        canvas.withSave {
            translate(x, y)
            ordo(this)
        }
    }

    private fun other(canvas: Canvas, side: Int) {
        row.alpha = 110
        row.draw(canvas)
        row.alpha = 255
        words.color = ink.withAlpha(0.12f)
        val left = -wide / 2 + tall * 0.24f
        canvas.drawRoundRect(left, -tall * 0.24f, left + tall * 0.48f, tall * 0.24f, tall * 0.14f, tall * 0.14f, words)
        lines(canvas, left + tall * 0.70f, if (side < 0) 0.30f else 0.36f, 0.22f)
        canvas.withSave {
            translate(wide / 2 - tall * 0.60f, 0f)
            off.alpha = 110
            drawRoundRect(track, track.height() / 2, track.height() / 2, off)
            off.alpha = 255
            thumb.alpha = 130
            drawCircle(track.left + track.height() / 2, 0f, track.height() * 0.36f, thumb)
            thumb.alpha = 255
        }
    }

    private fun lines(canvas: Canvas, left: Float, first: Float, second: Float) {
        val thick = tall * 0.055f
        canvas.drawRoundRect(left, -tall * 0.15f - thick, left + wide * first, -tall * 0.15f + thick, thick, thick, words)
        words.alpha = words.alpha / 2
        canvas.drawRoundRect(left, tall * 0.13f - thick * 0.7f, left + wide * second, tall * 0.13f + thick * 0.7f, thick, thick, words)
    }

    private fun ordo(canvas: Canvas) {
        row.draw(canvas)
        val left = -wide / 2 + tall * 0.24f
        sign.draw(canvas, left + tall * 0.32f, 0f, SignPainter.DONE)
        words.color = ink.withAlpha(0.80f)
        lines(canvas, left + tall * 0.86f, 0.24f, 0.32f)
        val turned = if (isGranted) 1f else springAt(seconds - PRESS, damping = 0.8f) * (1 - softPhase(seconds, LOOP - 0.3f, 0.3f))
        val x = wide / 2 - tall * 0.60f
        canvas.withSave {
            translate(x, 0f)
            drawRoundRect(track, track.height() / 2, track.height() / 2, off)
            on.alpha = (255 * turned.coerceIn(0f, 1f)).toInt()
            drawRoundRect(track, track.height() / 2, track.height() / 2, on)
            val from = track.left + track.height() / 2
            drawCircle(mix(from, -from, turned), 0f, track.height() * 0.40f, thumb)
            if (!isGranted) point(this)
        }
        if (isGranted) {
            val size = tall * 0.62f
            val half = (size / 2).toInt()
            canvas.withSave {
                translate(wide / 2 - half * 0.55f, -tall / 2 + half * 0.25f)
                tick.setBounds(-half, -half, half, half)
                tick.draw(this)
            }
        }
    }

    /** The finger comes from below right, presses and leaves. */
    private fun point(canvas: Canvas) {
        val near = softPhase(seconds, 0.35f, 0.55f)
        val gone = phase(seconds, PRESS + 0.35f, 0.4f)
        val seen = phase(seconds, 0.35f, 0.3f) * (1 - gone)
        if (seen > 0f) {
            val press = 1 - 0.18f * (softPhase(seconds, PRESS - 0.12f, 0.12f) - softPhase(seconds, PRESS + 0.05f, 0.2f))
            finger.color = ink.withAlpha(0.42f * seen)
            canvas.drawCircle(mix(tall * 0.55f, tall * 0.10f, near), mix(tall * 0.95f, tall * 0.12f, near), tall * 0.17f * press, finger)
        }
        val ring = phase(seconds, PRESS, 0.5f)
        if (ring > 0f && ring < 1f) {
            touch.color = ink.withAlpha(0.40f * (1 - ring))
            touch.strokeWidth = 3 * dp * (1 - ring)
            canvas.drawCircle(tall * 0.10f, tall * 0.12f, tall * mix(0.17f, 0.62f, ring), touch)
        }
    }

    private companion object {
        const val LOOP = 3.4f
        const val PRESS = 1.05f
        // The switch is on and the finger is gone.
        const val STILL = 2.2f
    }
}
