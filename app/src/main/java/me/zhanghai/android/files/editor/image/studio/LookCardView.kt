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
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.core.widget.TextViewCompat
import kotlin.math.roundToInt
import me.zhanghai.android.files.R
import me.zhanghai.android.files.design.KindTone
import me.zhanghai.android.files.design.clipToRoundRect
import me.zhanghai.android.files.design.springOnTouch
import me.zhanghai.android.files.editor.image.LookTile
import me.zhanghai.android.files.util.dpToDimension
import me.zhanghai.android.files.util.dpToDimensionPixelSize

/** A look as a tall card: the user's own picture in that look with its name on it. The chosen card is larger and has a rim. */
@SuppressLint("ViewConstructor")
internal class LookCardView(context: Context, tone: KindTone) : FrameLayout(context), LookTile {
    private val margin = context.dpToDimensionPixelSize(4)
    private val radius = context.dpToDimension(13)
    private val picture = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
    private val name = TextView(context).apply {
        TextViewCompat.setTextAppearance(this, R.style.TextAppearance_Ordo_Studio_Value)
        maxLines = 2
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    private val card = object : FrameLayout(context) {
        private val shade = Paint()

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            shade.shader = LinearGradient(0f, h * .45f, 0f, h.toFloat(), intArrayOf(0x000B0D12, 0xB30B0D12.toInt(), 0xF20B0D12.toInt()),
                floatArrayOf(0f, .5f, 1f), Shader.TileMode.CLAMP)
        }

        override fun drawChild(canvas: Canvas, child: View, drawingTime: Long): Boolean {
            // Between the picture and its name.
            if (child === name) canvas.drawRect(0f, height * .45f, width.toFloat(), height.toFloat(), shade)
            return super.drawChild(canvas, child, drawingTime)
        }
    }
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = context.dpToDimension(2.5f)
        color = tone.light
    }
    private val rimArea = RectF()
    private var progress = 0f
    private val chosen = SpringValue(this, 0f, .004f) { now ->
        progress = now.coerceIn(0f, 1f)
        size(now)
        requestLayout()
        invalidate()
    }

    override var lookSelected = false
        set(value) {
            field = value
            isSelected = value
            chosen.to(if (value) 1f else 0f)
            if (value) strip?.centre(this)
        }

    override val view get() = this
    override val tileWidth get() = LayoutParams.WRAP_CONTENT

    /** What the card needs so that its name, a little smaller if it must be, does not break inside a word. */
    val leastWidth: Int
        get() = maxOf(context.dpToDimensionPixelSize(84), (nameWidth * SMALLEST).roundToInt() + 2 * inside) + 2 * margin
    private val inside = context.dpToDimensionPixelSize(9)
    private val nameSize = name.textSize
    private var nameWidth = 0

    /** In a column under each other the cards lie flat and keep their size. */
    var flat = false

    /** The width it gets in its row, margins included; the chosen one is [GROWTH] wider. */
    var cell = 0
        set(value) {
            if (field == value) return
            field = value
            size(chosen.value)
        }

    init {
        setWillNotDraw(false)
        name.setPadding(inside, 0, inside, inside)
        card.setBackgroundColor(0xFF1C2027.toInt())
        card.clipToRoundRect(radius)
        card.addView(picture, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        card.addView(name, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        addView(card, LayoutParams(0, 0, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
        setPadding(margin, margin, margin, margin)
        isClickable = true
        isFocusable = true
        springOnTouch()
    }

    private fun size(now: Float) {
        val base = (if (cell > 0) cell else leastWidth) - 2 * margin
        val more = if (flat) 0f else now
        card.layoutParams.width = (base + context.dpToDimension(GROWTH) * more).roundToInt()
        card.layoutParams.height = (context.dpToDimension(if (flat) 104 else 142) + context.dpToDimension(22) * more).roundToInt()
        card.layoutParams = card.layoutParams
        val fit = if (nameWidth == 0) 1f else ((base - 2f * inside) / nameWidth).coerceIn(SMALLEST, 1f)
        name.setTextSize(TypedValue.COMPLEX_UNIT_PX, nameSize * fit)
    }

    override fun bind(text: CharSequence, bitmap: Bitmap?, placeholder: Drawable?) {
        name.text = text
        name.setTextSize(TypedValue.COMPLEX_UNIT_PX, nameSize)
        nameWidth = name.widestWord()
        contentDescription = text
        picture.setImageBitmap(bitmap)
        size(chosen.value)
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        if (progress <= 0f) return
        rim.alpha = (255 * progress).toInt()
        // Around the card with a hair's breadth between, so the rim marks it without covering the picture.
        val out = context.dpToDimension(1.25f)
        rimArea.set(card.left - out, card.top - out, card.right + out, card.bottom + out)
        canvas.drawRoundRect(rimArea, radius + out, radius + out, rim)
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = Button::class.java.name
        info.isSelected = lookSelected
    }

    companion object {
        const val GROWTH = 16
        private const val SMALLEST = .8f
    }
}
