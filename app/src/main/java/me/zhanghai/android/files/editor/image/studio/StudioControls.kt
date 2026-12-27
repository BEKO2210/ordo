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
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.ColorUtils
import androidx.core.widget.TextViewCompat
import me.zhanghai.android.files.R
import me.zhanghai.android.files.design.KindTone
import me.zhanghai.android.files.design.OrbDrawable
import me.zhanghai.android.files.design.RingDialView
import me.zhanghai.android.files.design.springOnTouch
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

/** One tool of the dock: its plain coloured icon, and once chosen a glowing orb that springs in under it. */
@SuppressLint("ViewConstructor")
internal class StudioToolView(context: Context, name: String, icon: Drawable, tone: KindTone) : LinearLayout(context) {
    private val plain = ImageView(context).apply {
        setImageDrawable(icon.constantState!!.newDrawable().mutate().apply { setTint(tone.light) })
    }
    private val orb = ImageView(context).apply {
        setImageDrawable(OrbDrawable(context, tone, icon.constantState!!.newDrawable(), glow = true))
        alpha = 0f
    }
    private val label = studioLabel(context, name).apply { maxLines = 1 }
    private val chosen = SpringValue(this, 0f, .004f) { now ->
        val shown = now.coerceIn(0f, 1f)
        orb.alpha = shown
        orb.scaleX = .55f + .45f * now
        orb.scaleY = orb.scaleX
        plain.alpha = 1f - shown
        label.setTextColor(ColorUtils.blendARGB(0xCCFFFFFF.toInt(), 0xFFFFFFFF.toInt(), shown))
    }

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        minimumWidth = context.dpToDimensionPixelSize(62)
        setPadding(context.dpToDimensionPixelSize(5), context.dpToDimensionPixelSize(5), context.dpToDimensionPixelSize(5),
            context.dpToDimensionPixelSize(10))
        // The glow around the orb reaches over the edge of the item.
        clipChildren = false
        val face = context.dpToDimensionPixelSize(60)
        addView(FrameLayout(context).apply {
            addView(orb, FrameLayout.LayoutParams(face, face, Gravity.CENTER))
            val small = context.dpToDimensionPixelSize(24)
            addView(plain, FrameLayout.LayoutParams(small, small, Gravity.CENTER))
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }, LayoutParams(face, context.dpToDimensionPixelSize(56)))
        addView(label, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        contentDescription = name
        isClickable = true
        isFocusable = true
        springOnTouch()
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

/** One adjustment: its value as a ring with the number inside and the name below. The chosen one is bigger and glows. */
@SuppressLint("ViewConstructor")
internal class StudioDialView(context: Context, name: String, private val tone: KindTone) : LinearLayout(context) {
    private val ring = RingDialView(context).apply {
        this.tone = this@StudioDialView.tone
        typeface = ResourcesCompat.getFont(context, R.font.ordo_display)
        maxLines = 1
        includeFontPadding = false
        val inside = context.dpToDimensionPixelSize(9)
        setPadding(inside, 0, inside, 0)
        TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(this, 9, 17, 1, TypedValue.COMPLEX_UNIT_DIP)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    private val label = studioLabel(context, name).apply { maxLines = 2 }
    /** Lines the name takes; a row gives all its names the same, or the last one alone would decide the row's height. */
    var lines = 1
        set(value) {
            field = value
            label.setLines(value)
        }
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private var glowing = 0f
    private val chosen = SpringValue(this, 0f, .004f, ::showChosen)

    private fun showChosen(now: Float) {
        ring.scaleX = SMALL + (1f - SMALL) * now
        ring.scaleY = ring.scaleX
        glowing = now.coerceIn(0f, 1f)
        label.setTextColor(ColorUtils.blendARGB(0xCCFFFFFF.toInt(), 0xFFFFFFFF.toInt(), glowing))
        invalidate()
    }

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        setWillNotDraw(false)
        val size = context.dpToDimensionPixelSize(74)
        // Room for the glow above and below; at the sides it shines over the neighbours (the row does not clip).
        setPadding(0, context.dpToDimensionPixelSize(11), 0, context.dpToDimensionPixelSize(5))
        addView(ring, LayoutParams(size, size))
        // As wide as the name needs to stand on two lines at any font size.
        var labelWidth = maxOf(context.dpToDimensionPixelSize(77), label.widestWord() + context.dpToDimensionPixelSize(5))
        while (label.linesAt(labelWidth) > 2) labelWidth += context.dpToDimensionPixelSize(8)
        lines = label.linesAt(labelWidth)
        addView(label, LayoutParams(labelWidth, LayoutParams.WRAP_CONTENT))
        contentDescription = name
        isClickable = true
        isFocusable = true
        springOnTouch()
        showChosen(0f)
    }

    fun show(share: Float, value: String) {
        ring.share = share
        if (ring.text.toString() != value) ring.text = value
        stateDescription = value
    }

    override fun setSelected(selected: Boolean) {
        super.setSelected(selected)
        ring.isSelected = selected
        chosen.to(if (selected) 1f else 0f)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        val radius = maxOf(1f, ring.width * GLOW)
        glow.shader = RadialGradient(
            ring.left + ring.width / 2f, ring.top + ring.height / 2f, radius,
            intArrayOf(ColorUtils.setAlphaComponent(tone.light, 0x59), ColorUtils.setAlphaComponent(tone.light, 0)),
            floatArrayOf(.72f, 1f), Shader.TileMode.CLAMP
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (glowing <= 0f) return
        glow.alpha = (glowing * 255).toInt()
        canvas.drawCircle(ring.left + ring.width / 2f, ring.top + ring.height / 2f, ring.width * GLOW, glow)
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = Button::class.java.name
    }

    private companion object {
        const val SMALL = 58f / 74f
        const val GLOW = .64f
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
