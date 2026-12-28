/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image.studio

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.core.view.updateLayoutParams
import me.zhanghai.android.files.design.clipToRoundRect
import me.zhanghai.android.files.design.springOnTouch
import me.zhanghai.android.files.editor.image.LookTile
import me.zhanghai.android.files.ui.Motion
import me.zhanghai.android.files.util.dpToDimension
import me.zhanghai.android.files.util.dpToDimensionPixelSize

/**
 * A look as a small picture of the user's own photo with its name below, all of one size; the chosen one stands in a white
 * frame. [wide] fills its half of the column beside a landscape picture.
 */
@SuppressLint("ViewConstructor")
internal class LookCardView(context: Context, private val wide: Boolean) : LinearLayout(context), LookTile {
    private val radius = context.dpToDimension(6)
    private val gap = context.dpToDimensionPixelSize(2)
    private val picture = ImageView(context).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
    }
    private val before = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
    private val tile = FrameLayout(context).apply {
        setBackgroundColor(RAISED)
        clipToRoundRect(radius)
        addView(picture)
        addView(before)
    }
    private val label = studioLabel(context, "").apply { maxLines = 2 }
    private val frame = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = context.dpToDimension(3)
        color = STUDIO_ACCENT.light
    }
    private val frameArea = RectF()
    private var progress = 0f
    private val chosen = SpringValue(this, 0f, .004f) { now ->
        progress = now.coerceIn(0f, 1f)
        label.setTextColor(androidx.core.graphics.ColorUtils.blendARGB(QUIET, 0xFFFFFFFF.toInt(), progress))
        invalidate()
    }

    override var lookSelected = false
        set(value) {
            val chosenNow = value && !field
            field = value
            isSelected = value
            chosen.to(if (value) 1f else 0f)
            // Only when it is chosen, not with every picture that arrives: the row would leave the place it was swiped to.
            if (chosenNow) strip?.centre(this)
        }

    override val view: View get() = this
    override val tileWidth get() = if (wide) LayoutParams.MATCH_PARENT else LayoutParams.WRAP_CONTENT

    /** What the name needs so that it does not break inside a word. */
    val leastWidth: Int
        get() = maxOf(context.dpToDimensionPixelSize(72), label.widestWord()) + 2 * gap

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(gap, gap, gap, gap)
        val width = if (wide) LayoutParams.MATCH_PARENT else context.dpToDimensionPixelSize(72)
        addView(tile, LayoutParams(width, context.dpToDimensionPixelSize(if (wide) 84 else 88)))
        addView(label, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = context.dpToDimensionPixelSize(5)
            bottomMargin = context.dpToDimensionPixelSize(if (wide) 8 else 2)
        })
        label.setTextColor(QUIET)
        isClickable = true
        isFocusable = true
        springOnTouch()
    }

    /** How high the card is apart from its picture, with [lines] of a name. */
    fun heightBelow(lines: Int, width: Int): Int {
        label.setLines(lines)
        measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), 0)
        return measuredHeight - tile.measuredHeight
    }

    fun linesAt(width: Int) = label.linesAt(width - 2 * gap).coerceAtMost(2)

    fun fit(lines: Int, height: Int) {
        label.setLines(lines)
        tile.updateLayoutParams { this.height = height }
    }

    override fun bind(text: CharSequence, bitmap: Bitmap?, placeholder: Drawable?) {
        label.text = text
        contentDescription = text
        if (placeholder == null) return picture.setImageBitmap(bitmap)
        // What is done with looks stands behind them as a tile with its sign.
        picture.setImageDrawable(placeholder.mutate().apply { setTint(0xFFFFFFFF.toInt()) })
        picture.scaleType = ImageView.ScaleType.CENTER
        // An outline, or it looks like a hole in the row; it stands out from the ground by 3 : 1.
        tile.foreground = GradientDrawable().apply {
            cornerRadius = radius
            setStroke(context.dpToDimensionPixelSize(1), 0x80FFFFFF.toInt())
        }
    }

    /** Another picture of the same look comes in while the one before fades out over it. */
    override fun setPicture(bitmap: Bitmap) {
        val old = (picture.drawable as? BitmapDrawable)?.bitmap
        if (old === bitmap) return
        picture.setImageBitmap(bitmap)
        if (!Motion.any || old == null) return
        before.setImageBitmap(old)
        before.alpha = 1f
        before.animate().alpha(0f).setDuration(340).withEndAction { before.setImageDrawable(null) }.start()
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        if (progress <= 0f) return
        frame.alpha = (255 * progress).toInt()
        val half = frame.strokeWidth / 2
        frameArea.set(tile.left + half, tile.top + half, tile.right - half, tile.bottom - half)
        canvas.drawRoundRect(frameArea, radius - half, radius - half, frame)
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = Button::class.java.name
        info.isSelected = lookSelected
    }
}
