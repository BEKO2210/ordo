/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.audio

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import com.google.android.material.color.MaterialColors
import java.util.Random
import kotlin.math.PI
import kotlin.math.sin
import me.zhanghai.android.files.util.dpToDimension

/**
 * The new design's seek bar: a row of bars like a waveform, the played ones in the accent. Only the drawing differs from
 * [PlayerSeekSlider]; touch, keys, the time bubble and what TalkBack hears are its own. The heights are an ornament that
 * belongs to the song's name ([waveHeights]), not its measured loudness, and no text says otherwise.
 */
class WaveformSeekSlider @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = com.google.android.material.R.attr.sliderStyle
) : PlayerSeekSlider(context, attrs, defStyleAttr) {
    private val scale = if (resources.configuration.smallestScreenWidthDp >= 600) 1.5f else 1f
    private val barWidth = context.dpToDimension(3f) * scale
    private val barStep = context.dpToDimension(5.5f) * scale
    private val handleRadius = context.dpToDimension(7f) * scale
    private val handleAir = context.dpToDimension(3f)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var heights = FloatArray(0)
    private var played = 0
    private val handleColor = MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurface)

    /** What the heights belong to: the same song always looks the same. */
    var song: String = ""
        set(value) {
            if (field == value) return
            field = value
            updateHeights()
        }

    // The slider keeps the tint to itself (WavySlider draws the active track on its own).
    override fun setTrackActiveTintList(trackColor: ColorStateList) {
        super.setTrackActiveTintList(trackColor)
        played = trackColor.defaultColor
        invalidate()
    }

    /** These bars do not flow. */
    override fun setWaveEnabled(enabled: Boolean) {}

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        updateHeights()
    }

    private fun updateHeights() {
        val room = width - 2 * trackSidePadding
        heights = if (room <= 0) FloatArray(0) else waveHeights(song, ((room + barStep - barWidth) / barStep).toInt())
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        // The slider updates its thumb and its time bubble while it draws, so it draws, but nothing of it is seen.
        canvas.save()
        canvas.clipRect(0, 0, 0, 0)
        super.onDraw(canvas)
        canvas.restore()
        if (heights.isEmpty()) return
        val left = trackSidePadding.toFloat()
        val room = width - 2 * left
        val step = if (heights.size > 1) (room - barWidth) / (heights.size - 1) else 0f
        val share = (value - valueFrom) / (valueTo - valueFrom)
        val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
        val head = room * if (rtl) 1 - share else share
        val middle = height / 2f
        val rest = trackInactiveTintList.defaultColor
        val alpha = if (isEnabled) 1f else DISABLED_ALPHA
        val grown = if (isGrabbed) GRABBED_HEIGHT else REST_HEIGHT
        val radius = handleRadius * if (isGrabbed || isFocused && !isInTouchMode) HELD_SIZE else 1f
        val handle = head.coerceIn(radius, room - radius)
        for (index in heights.indices) {
            val x = index * step
            // The handle stands free between the bars.
            if (x + barWidth > handle - radius - handleAir && x < handle + radius + handleAir) continue
            val half = middle * grown * heights[index]
            val isPlayed = if (rtl) x + barWidth / 2 > head else x + barWidth / 2 < head
            paint.color = if (isPlayed) played else rest
            paint.alpha = (paint.alpha * alpha).toInt()
            canvas.drawRoundRect(
                left + x, middle - half, left + x + barWidth, middle + half, barWidth / 2, barWidth / 2, paint
            )
        }
        // The handle at the exact place, larger while a finger or the keyboard holds it.
        paint.color = handleColor
        paint.alpha = (255 * alpha).toInt()
        canvas.drawCircle(left + handle, middle, radius, paint)
    }

    private companion object {
        const val REST_HEIGHT = 0.78f
        const val GRABBED_HEIGHT = 0.92f
        const val HELD_SIZE = 1.5f
        const val DISABLED_ALPHA = 0.5f
    }
}

/** [count] bar heights from 0.12 to 1 for [song]: phrases that swell and fade, the same for the same name everywhere. */
internal fun waveHeights(song: String, count: Int): FloatArray {
    val random = Random(song.hashCode().toLong())
    val first = random.nextFloat() * 2 * PI
    val second = random.nextFloat() * 2 * PI
    return FloatArray(count) { index ->
        val x = index.toDouble() / count * 2 * PI
        val swell = (0.6 + 0.25 * sin(3 * x + first) + 0.2 * sin(8 * x + second)).toFloat().coerceIn(0.2f, 1f)
        (swell * (0.35f + 0.65f * random.nextFloat())).coerceIn(0.12f, 1f)
    }
}
