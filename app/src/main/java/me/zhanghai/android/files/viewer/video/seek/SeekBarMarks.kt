/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.video.seek

import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.view.View
import android.view.animation.DecelerateInterpolator
import androidx.core.animation.doOnEnd
import androidx.core.graphics.ColorUtils
import com.google.android.material.slider.Slider
import me.zhanghai.android.files.ui.Motion

/**
 * Chapter ticks and the A-B stretch drawn over the seek bar (its ViewOverlay, so the slider's layout and touch stay
 * untouched). Positions follow the slider's track, mirrored for right-to-left.
 */
internal class SeekBarMarks(private val slider: Slider, accentColor: Int) : Drawable() {
    var chapterStartsMs: LongArray = LongArray(0)
        set(value) { field = value; invalidateSelf() }
    var ab = SeekLogic.AbRepeat()
        set(value) { field = value; invalidateSelf() }
    var durationMs = 0L
        set(value) { if (field != value) { field = value; invalidateSelf() } }

    /** The new design's line is cut at a chapter; the classic one has a tick standing on it. */
    var chaptersAsGaps = false

    private val density = slider.resources.displayMetrics.density
    private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xCCFFFFFF.toInt() }
    // A black edge keeps a white tick visible on a light frame.
    private val edgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x99000000.toInt() }
    private val gapPaint = Paint().apply { color = 0xFF000000.toInt() }
    private val abPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accentColor }
    private val bandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accentColor; alpha = 0x55 }

    // Also stand out on the already played, accent-coloured part of the track.
    private val seekBand = Paint().apply {
        color = ColorUtils.blendARGB(accentColor, android.graphics.Color.WHITE, 0.45f)
        alpha = 0x99
    }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = accentColor
        alpha = 255
        style = Paint.Style.STROKE
        strokeWidth = 2.5f * density
    }
    private var ghost: Float? = null
    private var glide: ValueAnimator? = null

    fun showGhost(fraction: Float) {
        glide?.cancel()
        ghost = fraction
        invalidateSelf()
    }

    fun hideGhost(landed: Boolean = false) {
        glide?.cancel()
        if (ghost == null) return
        if (!landed || !Motion.any) {
            ghost = null
            invalidateSelf()
            return
        }
        glide = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 200
            interpolator = DecelerateInterpolator()
            addUpdateListener { invalidateSelf() }
            doOnEnd {
                ghost = null
                glide = null
                invalidateSelf()
            }
        }
        glide?.start()
    }

    init {
        slider.addOnLayoutChangeListener { view, _, _, _, _, _, _, _, _ ->
            setBounds(0, 0, view.width, view.height)
        }
        slider.overlay.add(this)
    }

    private fun x(timeMs: Long) = trackX(timeMs.toFloat() / durationMs)

    fun trackX(share: Float): Float {
        val fraction = share.coerceIn(0f, 1f)
        val side = slider.trackSidePadding.toFloat()
        val width = slider.trackWidth.toFloat()
        val rtl = slider.layoutDirection == View.LAYOUT_DIRECTION_RTL
        return side + width * (if (rtl) 1 - fraction else fraction)
    }

    override fun draw(canvas: Canvas) {
        if (durationMs <= 0) return
        val cy = bounds.height() / 2f
        val half = 2 * density
        val tickHalfHeight = 7 * density
        if (ab.hasA) {
            val a = x(ab.aMs)
            if (ab.isLooping) {
                val b = x(ab.bMs)
                canvas.drawRect(minOf(a, b), cy - 4 * density, maxOf(a, b), cy + 4 * density, bandPaint)
                canvas.drawRoundRect(b - half, cy - 10 * density, b + half, cy + 10 * density, half, half, abPaint)
            }
            canvas.drawRoundRect(a - half, cy - 10 * density, a + half, cy + 10 * density, half, half, abPaint)
        }
        for (start in chapterStartsMs) {
            if (start <= 0) continue
            val cx = x(start)
            if (chaptersAsGaps) {
                val high = slider.trackHeight / 2f + 1
                canvas.drawRect(cx - 1.5f * density, cy - high, cx + 1.5f * density, cy + high, gapPaint)
                continue
            }
            canvas.drawRect(cx - half, cy - tickHalfHeight - density, cx + half, cy + tickHalfHeight + density, edgePaint)
            canvas.drawRect(cx - half / 2, cy - tickHalfHeight, cx + half / 2, cy + tickHalfHeight, tickPaint)
        }
        ghost?.let {
            val thumb = trackX(slider.value / slider.valueTo)
            val progress = glide?.animatedFraction ?: 0f
            val cx = thumb + (trackX(it) - thumb) * (1 - progress)
            val radius = (10 - 4 * progress) * density
            val gap = slider.thumbWidth / 2f
            val left = if (cx < thumb) cx + radius else thumb + gap
            val right = if (cx < thumb) thumb - gap else cx - radius
            if (right > left) canvas.drawRect(left, cy - 4 * density, right, cy + 4 * density, seekBand)
            canvas.drawCircle(cx, cy, radius, ring)
        }
    }

    override fun setAlpha(alpha: Int) {}

    override fun setColorFilter(colorFilter: ColorFilter?) {}

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
