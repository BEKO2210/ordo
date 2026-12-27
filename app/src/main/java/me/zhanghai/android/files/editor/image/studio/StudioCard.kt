/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image.studio

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.isVisible
import androidx.core.widget.TextViewCompat
import com.google.android.material.progressindicator.LinearProgressIndicator
import me.zhanghai.android.files.R
import me.zhanghai.android.files.design.onTile
import me.zhanghai.android.files.design.springOnTouch
import me.zhanghai.android.files.ui.Motion
import me.zhanghai.android.files.util.dpToDimension
import me.zhanghai.android.files.util.dpToDimensionPixelSize

/**
 * What the studio says while it loads a model or writes a copy, and when that is done: a card at the foot of the
 * screen with the picture in sight above it. Nothing behind it can be touched or read meanwhile, as with a dialog.
 */
@SuppressLint("ViewConstructor")
internal class StudioCard(context: Context, private val accent: me.zhanghai.android.files.design.KindTone) : FrameLayout(context) {
    private val inside = context.dpToDimensionPixelSize(17)
    private val sign = ImageView(context).apply {
        val edge = context.dpToDimensionPixelSize(11)
        setPadding(edge, edge, edge, edge)
    }
    private val title = line(R.style.TextAppearance_Ordo_Studio, 16f)
    private val detail = line(R.style.TextAppearance_Ordo_Studio_Label, 12.5f).apply { setTextColor(0xD9FFFFFF.toInt()) }
    private val bar = LinearProgressIndicator(context).apply {
        max = 1000
        trackCornerRadius = context.dpToDimensionPixelSize(3)
        trackThickness = context.dpToDimensionPixelSize(6)
        trackColor = 0x2EFFFFFF
        setIndicatorColor(accent.light)
    }
    private val second = button()
    private val first = button().apply { background = solidPill(context, accent.deep); setTextColor(onTile(accent.deep)) }

    /** Set once the card only tells something: Back closes it then. */
    var onDismiss: (() -> Unit)? = null

    init {
        isClickable = true
        setBackgroundColor(0x66000000)
        val side = context.dpToDimensionPixelSize(13)
        setPadding(side, side, side, side)
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(inside, inside, inside, side)
            background = pane(context, 21, BAR)
        }
        val size = context.dpToDimensionPixelSize(46)
        card.addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(sign, LinearLayout.LayoutParams(size, size))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(title)
                addView(detail)
            }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = context.dpToDimensionPixelSize(12) })
        })
        card.addView(bar, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = side })
        card.addView(LinearLayout(context).apply {
            for (button in listOf(second, first)) addView(button, LinearLayout.LayoutParams(0, MATCH, 1f).apply {
                marginStart = context.dpToDimensionPixelSize(4)
                marginEnd = marginStart
            })
        }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = side })
        addView(card, LayoutParams(MATCH, WRAP, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
        ViewCompat.setAccessibilityLiveRegion(title, ViewCompat.ACCESSIBILITY_LIVE_REGION_POLITE)
    }

    /** A question: what it means, and its answers one below the other. */
    fun ask(text: CharSequence, onClose: () -> Unit, vararg answers: View) {
        detail.text = text
        bar.isVisible = false
        onDismiss = onClose
        // A tap beside the card says no, as beside any sheet.
        setOnClickListener { onClose() }
        val card = (getChildAt(0) as LinearLayout).apply { isClickable = true }
        for (answer in answers) card.addView(answer, LinearLayout.LayoutParams(MATCH, WRAP).apply {
            topMargin = context.dpToDimensionPixelSize(if (answer === answers[0]) 17 else 4)
        })
    }

    private fun line(style: Int, size: Float) = TextView(context).apply {
        TextViewCompat.setTextAppearance(this, style)
        textSize = size
    }

    private fun button() = TextView(context).apply {
        TextViewCompat.setTextAppearance(this, R.style.TextAppearance_Ordo_Studio_Button)
        gravity = Gravity.CENTER
        minHeight = context.dpToDimensionPixelSize(48)
        minWidth = minHeight
        val edge = context.dpToDimensionPixelSize(8)
        setPadding(edge, edge, edge, edge)
        background = slim(context, pane(context, 24), y = 4)
        isClickable = true
        isFocusable = true
        isVisible = false
        accessibilityDelegate = ButtonRole
        springOnTouch()
    }

    private fun TextView.offer(text: Int, action: () -> Unit) {
        setText(text)
        isVisible = true
        setOnClickListener { action() }
    }

    /** [colour] marks the sign where it says something: red for a failure, green for done. */
    fun head(icon: Int, text: CharSequence, colour: Int = 0xFFFFFFFF.toInt()) {
        sign.setImageDrawable(context.sign(icon).apply { setTint(colour) })
        sign.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(RAISED) }
        title.text = text
        ViewCompat.setAccessibilityPaneTitle(this, text)
    }

    /** [share] from 0 to 1, or null while nobody knows how long it takes. */
    fun progress(text: CharSequence, share: Float?, onCancel: () -> Unit) {
        detail.text = text
        if (share == null) {
            if (!bar.isIndeterminate) {
                // The indicator refuses to change its kind while it is shown.
                bar.isVisible = false
                bar.isIndeterminate = true
                bar.isVisible = true
            }
        } else bar.setProgressCompat((share * 1000).toInt(), Motion.any)
        second.offer(R.string.image_editor_cancel, onCancel)
    }

    /** The end of a step: what came of it, and what can be done with it. */
    fun result(text: CharSequence, close: Int, onClose: () -> Unit, open: Int? = null, onOpen: () -> Unit = {}) {
        detail.text = text
        detail.isVisible = text.isNotEmpty()
        bar.isVisible = false
        onDismiss = onClose
        second.offer(close, onClose)
        if (open != null) first.offer(open, onOpen)
    }

    fun enter() {
        if (!Motion.any) return
        alpha = 0f
        animate().alpha(1f).setDuration(240).start()
        val card = getChildAt(0)
        card.translationY = context.dpToDimension(55)
        card.animate().translationY(0f).setDuration(340).setInterpolator(android.view.animation.PathInterpolator(.2f, 0f, 0f, 1f)).start()
    }

    private companion object {
        const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
    }
}
