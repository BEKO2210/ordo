/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image.studio

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.view.Gravity
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.core.widget.TextViewCompat
import kotlin.math.roundToInt
import me.zhanghai.android.files.R
import me.zhanghai.android.files.design.GlassDrawable
import me.zhanghai.android.files.design.KindTone
import me.zhanghai.android.files.design.OrbDrawable
import me.zhanghai.android.files.design.clipToRoundRect
import me.zhanghai.android.files.design.springOnTouch
import me.zhanghai.android.files.editor.image.LookTile
import me.zhanghai.android.files.ui.Motion
import me.zhanghai.android.files.util.dpToDimension
import me.zhanghai.android.files.util.dpToDimensionPixelSize

/**
 * A look as a tall card: the user's own picture in that look with its name on it. The chosen card is larger, has a shining rim
 * and shows its strength as a bar.
 */
@SuppressLint("ViewConstructor")
internal class LookCardView(context: Context, private val tone: KindTone) : FrameLayout(context), LookTile {
    private val margin = context.dpToDimensionPixelSize(5)
    private val radius = context.dpToDimension(21)
    private val picture = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
    private val name = TextView(context).apply {
        TextViewCompat.setTextAppearance(this, R.style.TextAppearance_Ordo_Studio_Value)
        maxLines = 3
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    private val card = object : FrameLayout(context) {
        private val shade = Paint()
        private val barTrack = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x59FFFFFF }
        private val barFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = tone.light }
        private val bar = RectF()

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            shade.shader = LinearGradient(0f, h * .4f, 0f, h.toFloat(), 0x00060814, 0xD9060814.toInt(), Shader.TileMode.CLAMP)
        }

        override fun drawChild(canvas: Canvas, child: android.view.View, drawingTime: Long): Boolean {
            // Between the picture and its name.
            if (child === name) canvas.drawRect(0f, height * .4f, width.toFloat(), height.toFloat(), shade)
            return super.drawChild(canvas, child, drawingTime)
        }

        override fun dispatchDraw(canvas: Canvas) {
            super.dispatchDraw(canvas)
            val shown = strength
            if (shown == null || progress <= 0f) return
            val side = context.dpToDimension(12)
            val thick = context.dpToDimension(4)
            bar.set(side, height - side - thick, width - side, height - side)
            barTrack.alpha = (0x59 * progress).toInt()
            canvas.drawRoundRect(bar, thick / 2, thick / 2, barTrack)
            bar.right = bar.left + bar.width() * shown
            barFill.alpha = (255 * progress).toInt()
            canvas.drawRoundRect(bar, thick / 2, thick / 2, barFill)
        }
    }
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val rimArea = RectF()
    private var progress = 0f
    private val chosen = SpringValue(this, 0f, .004f) { now ->
        progress = now.coerceIn(0f, 1f)
        size(now)
        requestLayout()
        invalidate()
    }

    /** From 0 to 1; null for a card that has no strength ("None", saving, importing). */
    var strength: Float? = null
        set(value) {
            if (field == value) return
            field = value
            card.invalidate()
        }

    override var lookSelected = false
        set(value) {
            field = value
            isSelected = value
            chosen.to(if (value) 1f else 0f)
            // Whole on screen at the size it grows to.
            if (value && isLaidOut) post { requestRectangleOnScreen(Rect(0, 0, width + context.dpToDimensionPixelSize(20), height), !Motion.any) }
        }

    override val view get() = this
    override val tileWidth get() = LayoutParams.WRAP_CONTENT

    init {
        setWillNotDraw(false)
        val inside = context.dpToDimensionPixelSize(12)
        name.setPadding(inside, 0, inside, inside + context.dpToDimensionPixelSize(6))
        card.background = GlassDrawable(context, radius)
        card.clipToRoundRect(radius)
        card.addView(picture, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        card.addView(name, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        addView(card, LayoutParams(0, 0, Gravity.CENTER))
        setPadding(margin, margin, margin, margin)
        isClickable = true
        isFocusable = true
        springOnTouch()
    }

    private fun size(now: Float) {
        // A long name in a large font widens the card instead of breaking inside a word.
        val base = maxOf(context.dpToDimension(92), name.widestWord() + context.dpToDimension(24))
        card.layoutParams.width = (base + context.dpToDimension(20) * now).roundToInt()
        card.layoutParams.height = (context.dpToDimension(150) + context.dpToDimension(26) * now).roundToInt()
        card.layoutParams = card.layoutParams
    }

    override fun bind(text: CharSequence, bitmap: Bitmap?, placeholder: Drawable?) {
        name.text = text
        contentDescription = text
        if (bitmap != null || placeholder == null) {
            picture.setImageBitmap(bitmap)
            picture.layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        } else {
            picture.setImageDrawable(OrbDrawable(context, tone, placeholder))
            val orb = context.dpToDimensionPixelSize(48)
            picture.layoutParams = LayoutParams(orb, orb, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
                topMargin = context.dpToDimensionPixelSize(21)
            }
        }
        size(chosen.value)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (progress <= 0f) return
        rimArea.set(card.left.toFloat(), card.top.toFloat(), card.right.toFloat(), card.bottom.toFloat())
        // The glow lies in the card's margin; wider and fainter strokes instead of a blur.
        for (ring in 4 downTo 1) {
            rim.strokeWidth = margin * 2f * ring / 4
            rim.color = ColorUtils.setAlphaComponent(tone.light, (0x2E * progress).toInt())
            canvas.drawRoundRect(rimArea, radius, radius, rim)
        }
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        if (progress <= 0f) return
        val thick = context.dpToDimension(2.5f)
        rim.strokeWidth = thick
        rim.color = ColorUtils.setAlphaComponent(tone.light, (255 * progress).toInt())
        rimArea.set(card.left + thick / 2, card.top + thick / 2, card.right - thick / 2, card.bottom - thick / 2)
        canvas.drawRoundRect(rimArea, radius - thick / 2, radius - thick / 2, rim)
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = Button::class.java.name
        info.isSelected = lookSelected
    }
}
