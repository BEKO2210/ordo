/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image.studio

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.view.ViewCompat
import androidx.core.view.isVisible
import androidx.core.widget.TextViewCompat
import com.google.android.material.progressindicator.LinearProgressIndicator
import me.zhanghai.android.files.R
import me.zhanghai.android.files.design.GlassDrawable
import me.zhanghai.android.files.design.OrbDrawable
import me.zhanghai.android.files.design.StudioTone
import me.zhanghai.android.files.design.springOnTouch
import me.zhanghai.android.files.ui.Motion
import me.zhanghai.android.files.util.dpToDimension
import me.zhanghai.android.files.util.dpToDimensionPixelSize

/** Glass that stays readable on a bright photo or over other controls: the pane lies on a dark ground. */
internal fun darkGlass(context: Context, radius: Int, ground: Int = 0x8C0A0E1A.toInt(), glow: Int? = null) = LayerDrawable(arrayOf(
    GradientDrawable().apply { cornerRadius = context.dpToDimension(radius); setColor(ground) },
    GlassDrawable(context, context.dpToDimension(radius), glow)
))

/**
 * What the studio says while it loads a model or writes a copy, and when that is done: a card of glass at the foot of the
 * screen with the picture in sight above it. Nothing behind it can be touched or read meanwhile, as with a dialog.
 */
@SuppressLint("ViewConstructor")
internal class StudioCard(context: Context) : FrameLayout(context) {
    private val inside = context.dpToDimensionPixelSize(17)
    private val orb = ImageView(context)
    private val title = line(R.style.TextAppearance_Ordo_Studio, 16f)
    private val detail = line(R.style.TextAppearance_Ordo_Studio_Label, 12.5f).apply { setTextColor(0xD9FFFFFF.toInt()) }
    private val bar = LinearProgressIndicator(context).apply {
        max = 1000
        trackCornerRadius = context.dpToDimensionPixelSize(3)
        trackThickness = context.dpToDimensionPixelSize(6)
        trackColor = 0x2EFFFFFF
        setIndicatorColor(StudioTone.VIOLET.tone().light, StudioTone.BLUE.tone().light, StudioTone.CYAN.tone().light)
    }
    private val second = button()
    private val first = button().apply { background = GradientPillDrawable(context) }

    /** Set once the card only tells something: Back closes it then. */
    var onDismiss: (() -> Unit)? = null

    init {
        isClickable = true
        setBackgroundColor(0x4D060814)
        val side = context.dpToDimensionPixelSize(13)
        setPadding(side, side, side, side)
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(inside, inside, inside, side)
            background = darkGlass(context, 26, 0xF20C1020.toInt(), StudioTone.VIOLET.tone().light)
        }
        val size = context.dpToDimensionPixelSize(60)
        card.addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(orb, LinearLayout.LayoutParams(size, size).apply { marginStart = -context.dpToDimensionPixelSize(6) })
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(title)
                addView(detail)
            }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = context.dpToDimensionPixelSize(8) })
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
        background = GlassDrawable(context, context.dpToDimension(24))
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

    fun head(tone: StudioTone, icon: Int, text: CharSequence) {
        orb.setImageDrawable(OrbDrawable(context, tone.tone(), AppCompatResources.getDrawable(context, icon), glow = true))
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
