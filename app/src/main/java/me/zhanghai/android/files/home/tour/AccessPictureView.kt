/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.home.tour

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.withSave
import me.zhanghai.android.files.R
import me.zhanghai.android.files.ui.Motion
import me.zhanghai.android.files.util.dpToDimension
import me.zhanghai.android.files.util.getColorByAttr

/**
 * What Android shows next, in small: its page with Ordo's sign and name and the one switch, and a finger that turns it on. Once
 * Ordo has its access the switch is on.
 */
class AccessPictureView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    private val dp = context.dpToDimension(1f)
    private val ink = context.getColorByAttr(com.google.android.material.R.attr.colorOnSurface)
    private val page = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColorByAttr(com.google.android.material.R.attr.colorSurfaceContainerHigh)
    }
    private val row = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColorByAttr(com.google.android.material.R.attr.colorSurface)
    }
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = dp; color = ink.withAlpha(0.10f) }
    private val back = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; strokeWidth = 2 * dp; color = ink.withAlpha(0.7f) }
    private val appIcon = AppCompatResources.getDrawable(context, R.mipmap.launcher_icon)!!.mutate()
    private val iconClip = Path()
    private val name = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = ink; typeface = Typeface.DEFAULT_BOLD; textAlign = Paint.Align.CENTER }
    private val label = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = ink }
    private var labelLayout: StaticLayout? = null
    private val off = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ColorUtils.blendARGB(row.color, ink, 0.26f) }
    private val on = Paint(Paint.ANTI_ALIAS_FLAG)
    private val thumb = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val finger = Paint(Paint.ANTI_ALIAS_FLAG)
    private val touch = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val track = RectF()
    private var wide = 0f
    private var tall = 0f
    private var rowTall = 0f
    private var iconSize = 0f
    private var seconds = STILL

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

    internal fun setLook(look: TourLook) {
        on.color = look.accentTone(context).at(0.6f)
        invalidate()
    }

    private fun run() {
        clock.cancel()
        // Only full motion shows the finger, and again and again; else the switch is simply as it should be.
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

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        wide = minOf(w.toFloat(), 420 * dp)
        tall = minOf(h.toFloat(), 268 * dp)
        // Smaller on a low screen, all in the same measure.
        val unit = minOf(dp, tall / 268)
        iconSize = 72 * unit
        name.textSize = 20 * unit
        label.textSize = 16 * unit
        rowTall = 84 * unit
        iconClip.rewind()
        iconClip.addRoundRect(-iconSize / 2, -iconSize / 2, iconSize / 2, iconSize / 2, iconSize * 0.27f, iconSize * 0.27f, Path.Direction.CW)
        val half = (iconSize / 2).toInt()
        // An adaptive icon draws half of its size around the part that is shown.
        appIcon.setBounds(-half, -half, half, half)
        track.set(-28 * unit, -16 * unit, 28 * unit, 16 * unit)
        val room = (wide - 2 * 13 * unit - 2 * 21 * unit - track.width() - 13 * unit).toInt().coerceAtLeast(1)
        val text = context.getString(R.string.tour_access_row)
        @Suppress("DEPRECATION")
        fun layout() = StaticLayout(text, label, room, Layout.Alignment.ALIGN_NORMAL, 1.05f, 0f, false)
        var lines = layout()
        if (lines.lineCount > 2) {
            label.textSize *= 0.86f
            lines = layout()
        }
        labelLayout = lines
    }

    override fun onDraw(canvas: Canvas) {
        val middle = width / 2f
        val left = middle - wide / 2
        val top = (height - tall) / 2
        val unit = track.width() / 56
        val radius = 28 * unit
        canvas.drawRoundRect(left, top, left + wide, top + tall, radius, radius, page)
        canvas.drawRoundRect(left + dp / 2, top + dp / 2, left + wide - dp / 2, top + tall - dp / 2, radius, radius, rim)
        val head = tall - rowTall - 13 * unit
        canvas.withSave {
            translate(middle, top + head / 2 - 16 * unit)
            clipPath(iconClip)
            appIcon.draw(this)
        }
        canvas.drawText(APP_NAME, middle, top + head / 2 + iconSize / 2 + 14 * unit, name)
        // The way back at the top left says that this is a page of the system.
        canvas.drawLine(left + 25 * unit, top + 34 * unit, left + 41 * unit, top + 34 * unit, back)
        canvas.drawLine(left + 25 * unit, top + 34 * unit, left + 32 * unit, top + 27 * unit, back)
        canvas.drawLine(left + 25 * unit, top + 34 * unit, left + 32 * unit, top + 41 * unit, back)
        val rowTop = top + head
        val inset = 13 * unit
        canvas.drawRoundRect(left + inset, rowTop, left + wide - inset, rowTop + rowTall, 18 * unit, 18 * unit, row)
        canvas.withSave {
            val lines = labelLayout ?: return@withSave
            translate(left + inset + 21 * unit, rowTop + (rowTall - lines.height) / 2)
            lines.draw(this)
        }
        val turned = if (isGranted) 1f else springAt(seconds - PRESS, damping = 0.8f) * (1 - softPhase(seconds, LOOP - 0.3f, 0.3f))
        canvas.withSave {
            translate(left + wide - inset - 21 * unit - track.width() / 2, rowTop + rowTall / 2)
            drawRoundRect(track, track.height() / 2, track.height() / 2, off)
            on.alpha = (255 * turned.coerceIn(0f, 1f)).toInt()
            drawRoundRect(track, track.height() / 2, track.height() / 2, on)
            val from = track.left + track.height() / 2
            drawCircle(mix(from, -from, turned), 0f, track.height() * 0.38f, thumb)
            if (!isGranted) point(this, unit)
        }
    }

    /** The finger comes from below, presses and leaves. */
    private fun point(canvas: Canvas, unit: Float) {
        val near = softPhase(seconds, 0.35f, 0.55f)
        val gone = phase(seconds, PRESS + 0.35f, 0.4f)
        val seen = phase(seconds, 0.35f, 0.3f) * (1 - gone)
        if (seen > 0f) {
            val press = 1 - 0.18f * (softPhase(seconds, PRESS - 0.12f, 0.12f) - softPhase(seconds, PRESS + 0.05f, 0.2f))
            finger.color = Color.WHITE.withAlpha(0.92f * seen)
            canvas.drawCircle(mix(24 * unit, 0f, near), mix(80 * unit, 0f, near), 17 * unit * press, finger)
            touch.color = on.color.withAlpha(seen)
            touch.strokeWidth = 3 * unit
            canvas.drawCircle(mix(24 * unit, 0f, near), mix(80 * unit, 0f, near), 17 * unit * press, touch)
        }
        val ring = phase(seconds, PRESS, 0.5f)
        if (ring > 0f && ring < 1f) {
            touch.color = ink.withAlpha(0.45f * (1 - ring))
            touch.strokeWidth = 3 * dp * (1 - ring)
            canvas.drawCircle(0f, 0f, mix(17f, 40f, ring) * unit, touch)
        }
    }

    private companion object {
        const val APP_NAME = "Ordo"
        const val LOOP = 3.4f
        const val PRESS = 1.05f
        // The switch as it should be, and no finger.
        const val STILL = 2.2f
    }
}
