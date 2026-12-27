/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.audio

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import androidx.annotation.ColorInt
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.isVisible
import me.zhanghai.android.files.R
import me.zhanghai.android.files.databinding.MusicMiniPlayerBinding
import me.zhanghai.android.files.design.springOnTouch
import me.zhanghai.android.files.util.dpToDimension
import me.zhanghai.android.files.util.dpToDimensionPixelSize

/**
 * The mini player as a floating pill: a round cover with the progress as a ring around it, the title and plain signs to play and
 * go on. [MiniPlayer] keeps driving the same views. Where the bar [floatsOverRows] it is tinted by the cover as in the classic
 * design, on the library's own ground it is neutral.
 */
internal class MiniPlayerLook(private val views: MusicMiniPlayerBinding, private val floatsOverRows: Boolean) {
    private val context: Context = views.root.context
    private val ring = ProgressRing(context)

    var progress = 0f
        set(value) {
            field = value
            ring.share = value
        }

    init {
        val radius = context.dpToDimension(36f)
        views.root.radius = radius
        val content = views.root.getChildAt(0) as ViewGroup
        content.background = musicPanel(context, radius, Color.TRANSPARENT)
        (views.root.layoutParams as? ViewGroup.MarginLayoutParams)?.let {
            val side = context.resources.getDimensionPixelSize(R.dimen.phi_13)
            it.marginStart = side
            it.marginEnd = side
        }
        // White on near white needs an edge; in the dark the pill is lighter than its ground.
        val isLight = ColorUtils.calculateLuminance(ContextCompat.getColor(context, R.color.music_backdrop)) > 0.5
        if (isLight) views.root.cardElevation = context.dpToDimension(3f)
        views.progress.isVisible = false
        val row = content.getChildAt(0) as ViewGroup
        row.setPaddingRelative(row.paddingStart, row.paddingTop, row.paddingEnd, row.paddingTop)
        val art = views.art.root
        art.radius = context.dpToDimension(24f)
        // Room for the ring between the cover and the title.
        (art.layoutParams as ViewGroup.MarginLayoutParams).marginStart = context.resources.getDimensionPixelSize(R.dimen.phi_5)
        row.overlay.add(ring)
        art.addOnLayoutChangeListener { _, left, top, right, bottom, _, _, _, _ ->
            ring.setBounds(left - ring.reach, top - ring.reach, right + ring.reach, bottom + ring.reach)
        }
        for (view in listOf<View>(views.playPause, views.next, views.close)) view.springOnTouch()
    }

    @ColorInt
    fun cardColor(@ColorInt tint: Int): Int =
        if (floatsOverRows) tint else ContextCompat.getColor(context, R.color.music_raised)

    fun applyColors(@ColorInt accent: Int) = ring.setColor(accent)
}

/** A thin circle whose accent part grows clockwise from the top. */
private class ProgressRing(context: Context) : Drawable() {
    private val stroke = context.dpToDimension(2.5f)
    /** How far the ring lies outside the cover. */
    val reach = context.dpToDimensionPixelSize(5)
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = stroke }
    private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = stroke
        strokeCap = Paint.Cap.ROUND
    }
    private val oval = RectF()

    var share = 0f
        set(value) {
            if (field == value) return
            field = value
            invalidateSelf()
        }

    fun setColor(@ColorInt accent: Int) {
        arc.color = accent
        track.color = ColorUtils.setAlphaComponent(accent, 0x3D)
        invalidateSelf()
    }

    override fun onBoundsChange(bounds: android.graphics.Rect) {
        oval.set(bounds)
        oval.inset(stroke / 2, stroke / 2)
    }

    override fun draw(canvas: Canvas) {
        canvas.drawOval(oval, track)
        if (share > 0f) canvas.drawArc(oval, -90f, share.coerceAtMost(1f) * 360f, false, arc)
    }

    override fun setAlpha(alpha: Int) {}

    override fun setColorFilter(colorFilter: ColorFilter?) {}

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
