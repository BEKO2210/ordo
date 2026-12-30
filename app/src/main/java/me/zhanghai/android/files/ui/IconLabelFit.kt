/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui

import android.view.View
import androidx.appcompat.widget.TooltipCompat
import com.google.android.material.button.MaterialButton

/**
 * A bar button whose label may give way to its icon: without the label it is a 48 dp icon button that still says
 * what it does to TalkBack and on a long press. Wants app:iconGravity="textStart", which centres the lone icon.
 */
class IconLabelButton(val button: MaterialButton) {
    private val label: CharSequence = button.text
    private val paddingStart = button.paddingStart
    private val paddingEnd = button.paddingEnd
    private val paddingTop = button.paddingTop
    private val paddingBottom = button.paddingBottom
    private val iconPadding = button.iconPadding
    private val minWidth = button.minWidth

    init {
        button.contentDescription = label
    }

    fun showLabel(shown: Boolean) {
        if (shown == button.text.isNotEmpty()) return
        button.text = if (shown) label else null
        button.iconPadding = if (shown) iconPadding else 0
        button.minWidth = if (shown) minWidth else (48 * button.resources.displayMetrics.density).toInt()
        // Unequal padding that balances a word below the icon would displace a bare icon.
        val inset = (paddingTop + paddingBottom) / 2
        if (shown) button.setPaddingRelative(paddingStart, paddingTop, paddingEnd, paddingBottom)
        else button.setPaddingRelative(0, inset, 0, inset)
        TooltipCompat.setTooltipText(button, if (shown) null else label)
    }
}

/**
 * Keeps every button of [bar] in one row of at most [room] pixels: [iconOnlySteps] name, step by step, the buttons
 * that lose their label; the first step that fits wins, the last one (all of them, as a rule) always holds.
 */
fun fitIconLabels(bar: View, room: Int, iconOnlySteps: List<List<IconLabelButton>>) {
    val buttons = iconOnlySteps.last()
    val unspecified = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
    for (iconOnly in listOf(emptyList<IconLabelButton>()) + iconOnlySteps) {
        buttons.forEach { it.showLabel(it !in iconOnly) }
        bar.measure(unspecified, unspecified)
        if (bar.measuredWidth <= room) break
    }
    // The measurement above is not the one the parent asked for.
    bar.requestLayout()
}
