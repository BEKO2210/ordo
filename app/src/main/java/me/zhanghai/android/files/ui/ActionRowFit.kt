/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui

import android.text.TextPaint
import android.util.TypedValue
import android.view.ViewGroup
import android.widget.LinearLayout
import com.google.android.material.button.MaterialButton

enum class ActionRowMode { SIDE_BY_SIDE, SIDE_BY_SIDE_WITHOUT_ICONS, STACKED }

/** Label of one button: its text width at the smallest size, the room around it and the icon with its gap. */
class ActionLabel(val textWidth: Float, val chrome: Float, val icon: Float)

/** Smallest text size first; if a word still does not fit beside the other button, drop the icons, then stack. */
fun chooseActionRowMode(labels: List<ActionLabel>, available: Float): ActionRowMode {
    fun fits(withIcon: Boolean) = labels.all {
        it.textWidth <= available - it.chrome - (if (withIcon) it.icon else 0f)
    }
    return when {
        fits(true) -> ActionRowMode.SIDE_BY_SIDE
        fits(false) -> ActionRowMode.SIDE_BY_SIDE_WITHOUT_ICONS
        else -> ActionRowMode.STACKED
    }
}

/**
 * Lays out the visible [buttons] of [row] by [chooseActionRowMode] for a row [width] pixels wide; [icons] are the
 * buttons' own icons, same order. Changes only what differs, so it may run on every measure ([ActionRowLayout]).
 */
fun fitActionRow(
    row: LinearLayout,
    buttons: List<MaterialButton>,
    icons: List<android.graphics.drawable.Drawable?>,
    width: Int = row.width
) {
    val visible = buttons.filter { it.visibility != android.view.View.GONE }
    if (visible.isEmpty() || width == 0) return
    val gap = row.resources.getDimensionPixelSize(me.zhanghai.android.files.R.dimen.phi_8)
    val inner = width - row.paddingStart - row.paddingEnd
    val available = (inner - gap * (visible.size - 1)).toFloat() / visible.size
    val paint = TextPaint(visible[0].paint).apply {
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 12f, row.resources.displayMetrics)
    }
    val labels = visible.map {
        ActionLabel(
            paint.measureText(it.text.toString()), (it.paddingStart + it.paddingEnd).toFloat(),
            (it.iconSize + it.iconPadding).toFloat()
        )
    }
    val mode = chooseActionRowMode(labels, available)
    val stacked = mode == ActionRowMode.STACKED
    row.orientation = if (stacked) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
    var first = true
    buttons.forEachIndexed { index, button ->
        val icon = if (mode == ActionRowMode.SIDE_BY_SIDE_WITHOUT_ICONS) null else icons[index]
        if (button.icon !== icon) button.icon = icon
        val isFirstVisible = first && button in visible
        if (button in visible) first = false
        val last = button === visible.last()
        val params = button.layoutParams as LinearLayout.LayoutParams
        val buttonWidth = if (stacked) ViewGroup.LayoutParams.MATCH_PARENT else 0
        val weight = if (stacked) 0f else 1f
        val end = if (!stacked && button in visible && !last) gap else 0
        val top = if (stacked && button in visible && !isFirstVisible) gap else 0
        if (params.width != buttonWidth || params.weight != weight || params.marginEnd != end ||
            params.topMargin != top) {
            params.width = buttonWidth
            params.weight = weight
            params.marginEnd = end
            params.topMargin = top
            button.layoutParams = params
        }
    }
}

/**
 * A row of buttons that fits itself while it is measured. Inside a RecyclerView a fit after the layout pass is too
 * late: the list swallows the layout request, and the labels stay cut ("Öffne", "Anal") until the next reload.
 */
class ActionRowLayout @JvmOverloads constructor(
    context: android.content.Context, attrs: android.util.AttributeSet? = null
) : LinearLayout(context, attrs) {
    private var icons: List<android.graphics.drawable.Drawable?>? = null

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        if (MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.UNSPECIFIED) {
            val buttons = (0 until childCount).mapNotNull { getChildAt(it) as? MaterialButton }
            fitActionRow(
                this, buttons, icons ?: buttons.map { it.icon }.also { icons = it },
                MeasureSpec.getSize(widthMeasureSpec)
            )
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }
}
