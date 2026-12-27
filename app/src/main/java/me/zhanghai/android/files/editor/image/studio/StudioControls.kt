/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image.studio

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import android.widget.Checkable
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.TextView
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.withRotation
import androidx.core.widget.TextViewCompat
import me.zhanghai.android.files.R
import me.zhanghai.android.files.design.KindTone
import me.zhanghai.android.files.design.OrbDrawable
import me.zhanghai.android.files.design.RingDialView
import me.zhanghai.android.files.design.springOnTouch
import me.zhanghai.android.files.util.dpToDimension
import me.zhanghai.android.files.util.dpToDimensionPixelSize

internal fun studioLabel(context: Context, name: CharSequence) = TextView(context).apply {
    TextViewCompat.setTextAppearance(this, R.style.TextAppearance_Ordo_Studio_Label)
    text = name
    gravity = Gravity.CENTER
    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
}

/** As wide as the longest word needs, so that no name breaks inside a word at a large font. */
internal fun TextView.widestWord(): Int = text.split(' ').maxOf { paint.measureText("$it ") }.toInt() + 1

/** How many lines the text breaks into at [width], broken only between words. */
internal fun TextView.linesAt(width: Int): Int {
    var lines = 1
    var used = 0f
    for (word in text.split(' ')) {
        val needed = paint.measureText("$word ")
        if (used > 0f && used + needed > width) {
            lines++
            used = 0f
        }
        used += needed
    }
    return lines
}

/** The least width at which the name stands on two lines. */
private fun TextView.twoLineWidth(): Int {
    var width = widestWord()
    while (linesAt(width) > 2) width += context.dpToDimensionPixelSize(8)
    return width
}

private fun textColour(chosen: Float) = ColorUtils.blendARGB(0xBFFFFFFF.toInt(), 0xFFFFFFFF.toInt(), chosen)

/** One tool of the dock: its plain coloured icon, and once chosen a filled orb that springs in under it. */
@SuppressLint("ViewConstructor")
internal class StudioToolView(context: Context, name: String, icon: Drawable, tone: KindTone) : LinearLayout(context) {
    private val plain = ImageView(context).apply {
        setImageDrawable(icon.constantState!!.newDrawable().mutate().apply { setTint(tone.light) })
    }
    private val orb = ImageView(context).apply { setImageDrawable(OrbDrawable(context, tone, icon.constantState!!.newDrawable())) }
    private val label = studioLabel(context, name).apply { maxLines = 1 }
    private val chosen = SpringValue(this, 0f, .004f, ::showChosen)

    /** What the item needs so that its name is whole. */
    val leastWidth: Int
        get() = maxOf(context.dpToDimensionPixelSize(62), label.widestWord() + context.dpToDimensionPixelSize(8))

    /** And its height, for the upright rail. */
    val leastHeight: Int
        get() = context.dpToDimensionPixelSize(70) + label.lineHeight

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER
        setPadding(0, context.dpToDimensionPixelSize(8), 0, context.dpToDimensionPixelSize(8))
        val face = context.dpToDimensionPixelSize(46)
        val small = context.dpToDimensionPixelSize(24)
        addView(FrameLayout(context).apply {
            addView(orb, FrameLayout.LayoutParams(face, face, Gravity.CENTER))
            addView(plain, FrameLayout.LayoutParams(small, small, Gravity.CENTER))
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }, LayoutParams(face, face))
        addView(label, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { topMargin = context.dpToDimensionPixelSize(4) })
        contentDescription = name
        isClickable = true
        isFocusable = true
        springOnTouch()
        showChosen(0f)
    }

    private fun showChosen(now: Float) {
        val shown = now.coerceIn(0f, 1f)
        orb.alpha = shown
        orb.scaleX = .55f + .45f * now
        orb.scaleY = orb.scaleX
        plain.alpha = 1f - shown
        label.setTextColor(textColour(shown))
    }

    override fun setSelected(selected: Boolean) {
        super.setSelected(selected)
        chosen.to(if (selected) 1f else 0f)
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = Button::class.java.name
    }
}

/**
 * One adjustment as a ring that shows its value, with the number inside and the name below. The chosen one is a larger, filled
 * knob whose pointer stands at the value; its number stands on the ruler, once and large.
 */
@SuppressLint("ViewConstructor")
internal class StudioDialView(context: Context, name: String, private val tone: KindTone) : LinearLayout(context) {
    private val ring = RingDialView(context).apply {
        this.tone = this@StudioDialView.tone
        typeface = ResourcesCompat.getFont(context, R.font.ordo_display)
        maxLines = 1
        includeFontPadding = false
        val inside = context.dpToDimensionPixelSize(9)
        setPadding(inside, 0, inside, 0)
        TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(this, 9, 19, 1, TypedValue.COMPLEX_UNIT_DIP)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    private val label = studioLabel(context, name).apply { maxLines = 2 }
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pointer = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt()
        strokeWidth = context.dpToDimension(3.5f)
        strokeCap = Paint.Cap.ROUND
    }
    private var progress = 0f
    private var value = ""
    private val chosen = SpringValue(this, 0f, .004f, ::showChosen)

    val leastWidth = maxOf(context.dpToDimensionPixelSize(77), label.twoLineWidth() + context.dpToDimensionPixelSize(6))

    /** Lines of the name; a row gives all its names the same, or the last one alone would decide the row's height. */
    var lines = 1
        set(value) {
            field = value
            label.setLines(value)
        }

    fun linesAt(width: Int) = label.linesAt(width)

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        setWillNotDraw(false)
        val size = context.dpToDimensionPixelSize(74)
        setPadding(0, context.dpToDimensionPixelSize(8), 0, context.dpToDimensionPixelSize(5))
        addView(ring, LayoutParams(size, size))
        addView(label, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        contentDescription = name
        isClickable = true
        isFocusable = true
        springOnTouch()
        showChosen(0f)
    }

    private fun showChosen(now: Float) {
        progress = now.coerceIn(0f, 1f)
        ring.scaleX = SMALL + (1f - SMALL) * now
        ring.scaleY = ring.scaleX
        label.setTextColor(textColour(progress))
        invalidate()
    }

    fun show(share: Float, value: String) {
        ring.share = share
        this.value = value
        showNumber()
        stateDescription = value
        invalidate()
    }

    private fun showNumber() {
        val shown = if (isSelected) "" else value
        if (ring.text.toString() != shown) ring.text = shown
    }

    override fun setSelected(selected: Boolean) {
        super.setSelected(selected)
        ring.isSelected = selected
        showNumber()
        chosen.to(if (selected) 1f else 0f)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        glow.shader = RadialGradient(
            ring.left + ring.width / 2f, ring.top + ring.height / 2f, maxOf(1f, ring.width * GLOW),
            intArrayOf(ColorUtils.setAlphaComponent(tone.light, 0x40), ColorUtils.setAlphaComponent(tone.light, 0)),
            floatArrayOf(.8f, 1f), Shader.TileMode.CLAMP
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (progress <= 0f) return
        glow.alpha = (progress * 255).toInt()
        canvas.drawCircle(ring.left + ring.width / 2f, ring.top + ring.height / 2f, ring.width * GLOW, glow)
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        if (progress <= 0f) return
        val x = ring.left + ring.width / 2f
        val y = ring.top + ring.height / 2f
        val half = ring.width / 2f * ring.scaleX
        pointer.alpha = (progress * 255).toInt()
        canvas.withRotation(ring.share * 360f, x, y) { drawLine(x, y - half * .42f, x, y - half * .7f, pointer) }
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = Button::class.java.name
    }

    private companion object {
        const val SMALL = 58f / 74f
        const val GLOW = .56f
    }
}

/** One of several shapes to choose from: a small picture of it over its name, filled once chosen. */
@SuppressLint("ViewConstructor")
internal class StudioTileView(context: Context, name: String, icon: Drawable, tone: KindTone) : LinearLayout(context), Checkable {
    private val label = studioLabel(context, name).apply { maxLines = 1 }
    private val fill = android.graphics.drawable.GradientDrawable().apply {
        cornerRadius = context.dpToDimension(13)
        setColor(tone.deep)
    }
    private var chosen = false

    val leastWidth: Int
        get() = maxOf(context.dpToDimensionPixelSize(56), label.widestWord() + context.dpToDimensionPixelSize(6))

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER
        val edge = context.dpToDimensionPixelSize(8)
        setPadding(0, edge, 0, edge)
        val size = context.dpToDimensionPixelSize(26)
        addView(ImageView(context).apply { setImageDrawable(icon) }, LayoutParams(size, size))
        addView(label, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { topMargin = edge / 2 })
        contentDescription = name
        isClickable = true
        isFocusable = true
        springOnTouch()
    }

    override fun isChecked() = chosen

    override fun setChecked(checked: Boolean) {
        chosen = checked
        background = if (checked) fill else null
        label.setTextColor(textColour(if (checked) 1f else 0f))
    }

    override fun toggle() = setChecked(!chosen)

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = RadioButton::class.java.name
        info.isCheckable = true
        info.isChecked = chosen
    }
}

/**
 * How much of its ring a value fills, from -1 to 1. A value counted from its middle ("+12", contrast, exposure) grows to both
 * sides from the top; a share of something ("50 %", a size) fills the ring from empty to full.
 */
internal fun dialShare(minimum: Float, maximum: Float, neutral: Float, value: Float): Float {
    val twoSided = minimum < 0f || neutral == 1f && maximum > 1f
    val share = if (!twoSided) (value - minimum) / (maximum - minimum)
        else if (value >= neutral) (value - neutral) / (maximum - neutral)
        else (value - neutral) / (neutral - minimum)
    return share.coerceIn(-1f, 1f)
}
