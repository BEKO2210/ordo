/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image.studio

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.animation.PathInterpolator
import android.widget.LinearLayout
import androidx.core.graphics.withSave
import kotlin.math.roundToInt
import me.zhanghai.android.files.ui.Motion

/**
 * The panel under the picture. A tool with other controls glides to its own height while the old controls fade into the new
 * ones; another tool chosen meanwhile takes over from where both are.
 */
class GlidePanelLayout @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) :
    LinearLayout(context, attrs) {
    private var glided = -1
    private var widthBefore = 0
    private var measuring = false
    private val heightSpring = SpringValue(this, 0f, 1f) { if (!measuring) requestLayout() }

    private var before: Bitmap? = null
    private var faded = 1f
    private val beforeArea = RectF()
    private val beforePaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private var fade: ValueAnimator? = null

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        // Beside the picture the panel is as high as the window: nothing to glide.
        if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.EXACTLY) return
        val natural = measuredHeight
        if (natural != glided) {
            val sameWindow = glided >= 0 && widthBefore == measuredWidth
            glided = natural
            widthBefore = measuredWidth
            measuring = true
            heightSpring.to(natural.toFloat(), sameWindow)
            measuring = false
        }
        setMeasuredDimension(measuredWidth, heightSpring.value.roundToInt().coerceAtLeast(0))
    }

    /** Runs [change], which fills the panel anew, and lets the old picture of the panel fade out over it. */
    fun crossFade(change: () -> Unit) {
        if (!Motion.any || !isLaidOut || width == 0 || height == 0) return change()
        // Half size is enough for a quarter of a second and keeps the tap quick.
        val picture = Bitmap.createBitmap((width / 2).coerceAtLeast(1), (height / 2).coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        Canvas(picture).apply { scale(.5f, .5f) }.also { draw(it) }
        change()
        fade?.cancel()
        before = picture
        beforeArea.set(0f, 0f, width.toFloat(), height.toFloat())
        faded = 0f
        fade = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = FADE_MILLIS
            interpolator = PathInterpolator(.2f, 0f, 0f, 1f)
            addUpdateListener {
                faded = it.animatedValue as Float
                if (faded == 1f) before = null
                invalidate()
            }
            start()
        }
    }

    override fun dispatchDraw(canvas: Canvas) {
        if (faded >= 1f) return super.dispatchDraw(canvas)
        val old = before
        canvas.withSave {
            saveLayerAlpha(0f, 0f, width.toFloat(), height.toFloat(), (faded * 255).toInt())
            super.dispatchDraw(this)
            restore()
        }
        if (old != null) {
            beforePaint.alpha = ((1 - faded) * 255).toInt()
            canvas.drawBitmap(old, null, beforeArea, beforePaint)
        }
    }

    override fun onDetachedFromWindow() {
        fade?.cancel()
        faded = 1f
        before = null
        super.onDetachedFromWindow()
    }

    private companion object {
        const val FADE_MILLIS = 240L
    }
}
