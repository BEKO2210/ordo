/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.audio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.util.AttributeSet
import android.view.View
import kotlin.math.PI
import kotlin.math.sin
import me.zhanghai.android.files.ui.FrameGrid
import me.zhanghai.android.files.ui.Motion

/**
 * The colour of a cover shining around its card. It lies under the card in the same box and reaches past it, so the parents
 * must not clip their children. The soft square is blurred once, tiny, and only scaled and tinted from then on. While
 * [breathing] it swells and fades slowly, only with full motion and only while it is on screen.
 */
class CoverGlowView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    private val glow: Bitmap = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ALPHA_8).also {
        val soft = Paint(Paint.ANTI_ALIAS_FLAG).apply { maskFilter = BlurMaskFilter(BLUR, BlurMaskFilter.Blur.NORMAL) }
        Canvas(it).drawRoundRect(EDGE, EDGE, SIZE - EDGE, SIZE - EDGE, CORNER, CORNER, soft)
    }
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val target = RectF()
    private val tick = Runnable { invalidate() }
    private var running = false

    var color: Int = Color.TRANSPARENT
        set(value) {
            field = value
            invalidate()
        }

    var breathing = false
        set(value) {
            field = value
            updateRunning()
        }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        updateRunning()
    }

    override fun onDetachedFromWindow() {
        running = false
        removeCallbacks(tick)
        super.onDetachedFromWindow()
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        updateRunning()
    }

    private fun updateRunning() {
        val run = breathing && Motion.full && isAttachedToWindow && isShown && windowVisibility == VISIBLE
        if (run == running) return
        running = run
        removeCallbacks(tick)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        var breath = 0f
        if (running) {
            breath = sin((SystemClock.uptimeMillis() % BREATH_MS).toFloat() / BREATH_MS * 2 * PI.toFloat())
            postDelayed(tick, FrameGrid.delayToNext(FrameGrid.FRAME_MS * 2))
        }
        paint.color = color
        paint.alpha = (ALPHA + ALPHA_SWING * breath).toInt()
        val half = width / 2f * SIZE / (SIZE - 2 * EDGE) * (1f + SIZE_SWING * breath)
        val y = height * LOWERED
        target.set(width / 2f - half, y - half, width / 2f + half, y + half)
        canvas.drawBitmap(glow, null, target, paint)
    }

    private companion object {
        const val SIZE = 96
        const val EDGE = 20f
        const val CORNER = 9f
        const val BLUR = 13f
        const val ALPHA = 118
        const val ALPHA_SWING = 30
        const val SIZE_SWING = 0.025f
        /** The light falls from above, so the glow hangs a little lower than the cover. */
        const val LOWERED = 0.53f
        const val BREATH_MS = 5_000L
    }
}
