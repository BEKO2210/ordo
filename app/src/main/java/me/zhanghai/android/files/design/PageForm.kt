/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.design

import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CompoundButton
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.view.children
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePaddingRelative
import androidx.core.widget.TextViewCompat
import com.google.android.material.card.MaterialCardView
import com.google.android.material.textfield.TextInputLayout
import me.zhanghai.android.files.R
import me.zhanghai.android.files.util.dpToDimensionPixelSize
import me.zhanghai.android.files.util.getColorByAttr

/**
 * A page that is laid out in XML as headings and cards (backup, legal) on the measures of the new design: everything begins on
 * [pageMargin], a row has a title of 16 sp and a line of 14 sp, fine lines part the rows of a card.
 */
fun ViewGroup.dressForm() {
    if (pageColumns(context) > 1 && children.count { it.isHeading } > 1) layInColumns() else dressSections()
}

/** What stands between the cards is their heading. */
private val View.isHeading: Boolean
    get() = this is TextView && this !is Button

private fun ViewGroup.dressSections() {
    val margin = pageMargin(context)
    for (child in children) when {
        child is MaterialCardView -> {
            child.updateLayoutParams<ViewGroup.MarginLayoutParams> { marginStart = margin; marginEnd = margin }
            child.dressTexts()
        }
        child is TextView && child.isHeading -> {
            TextViewCompat.setTextAppearance(child, R.style.TextAppearance_Ordo_Display_Section)
            child.accessibilityHeading()
            child.setPaddingRelative(margin, context.dpToDimensionPixelSize(26), margin, context.dpToDimensionPixelSize(13))
        }
    }
}

/** On a wide screen the headings with their cards stand in two columns, left and right in turn. */
private fun ViewGroup.layInColumns() {
    val columns = List(2) { LinearLayout(context).apply { orientation = LinearLayout.VERTICAL } }
    val sections = mutableListOf<MutableList<View>>()
    for (child in children.toList()) {
        // A heading opens a section; what stands before the first one stays with it.
        if (sections.isEmpty() || child.isHeading) sections += mutableListOf<View>()
        sections.last() += child
    }
    removeAllViews()
    sections.forEachIndexed { index, section -> section.forEach { columns[index % 2].addView(it) } }
    columns.forEach { it.dressSections() }
    val row = LinearLayout(context).apply { isBaselineAligned = false }
    columns.forEach { row.addView(it, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)) }
    addView(row, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
}

/** The buttons below a form: what one came for is a pill of its own, the others stand below it in this row. */
fun Button.asMainOfForm() {
    val bar = parent as LinearLayout
    val row = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
    val others = bar.children.filter { it !== this }.toList()
    bar.removeAllViews()
    others.forEach { row.addView(it) }
    bar.orientation = LinearLayout.VERTICAL
    val margin = pageMargin(context)
    bar.setPadding(margin, context.dpToDimensionPixelSize(8), margin, context.dpToDimensionPixelSize(8))
    minHeight = context.dpToDimensionPixelSize(55)
    asMainAction()
    bar.addView(this, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
    bar.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
}

/** Fills a floating button with the accent. */
fun ImageView.asMainAction() {
    backgroundTintList = ColorStateList.valueOf(context.getColorByAttr(androidx.appcompat.R.attr.colorPrimary))
    imageTintList = ColorStateList.valueOf(context.getColorByAttr(com.google.android.material.R.attr.colorOnPrimary))
}

private fun Button.asMainAction() {
    // Material's own colours of a filled button, with the grey of one that is switched off.
    backgroundTintList = AppCompatResources.getColorStateList(context, com.google.android.material.R.color.m3_button_background_color_selector)
    setTextColor(AppCompatResources.getColorStateList(context, com.google.android.material.R.color.m3_button_foreground_color_selector))
}

private fun View.accessibilityHeading() = androidx.core.view.ViewCompat.setAccessibilityHeading(this, true)

/** The texts and the rows below this view; call it again for rows that come later. */
fun ViewGroup.dressTexts() {
    for (child in children) when (child) {
        is TextInputLayout, is EditText, is CompoundButton, is Button -> {}
        is TextView -> {
            if (child.getTag(R.id.pageText) != null) continue
            child.setTag(R.id.pageText, true)
            val isSecond = child.isSecondLine
            val color = child.textColors
            TextViewCompat.setTextAppearance(
                child, if (isSecond) com.google.android.material.R.style.TextAppearance_Material3_BodyMedium
                else com.google.android.material.R.style.TextAppearance_Material3_BodyLarge
            )
            // An error keeps its red.
            if (isSecond) child.setTextColor(color)
            else child.setTextColor(context.getColorByAttr(com.google.android.material.R.attr.colorOnSurface))
            // A name may take a second line before it is cut.
            if (child.ellipsize == TextUtils.TruncateAt.END && child.maxLines == 1) child.maxLines = 2
        }
        is LinearLayout -> {
            if (child.orientation == LinearLayout.VERTICAL && child.children.any { it.isRow }) child.partRows()
            if (child.isRow) {
                child.setBackgroundResource(R.drawable.ordo_row_ripple)
                val last = child.children.lastOrNull()
                child.updatePaddingRelative(
                    start = context.dpToDimensionPixelSize(16), top = context.dpToDimensionPixelSize(10),
                    // A box and a circle bring room of their own.
                    end = context.dpToDimensionPixelSize(if (last is CompoundButton) 5 else 16), bottom = context.dpToDimensionPixelSize(10)
                )
            }
            child.dressTexts()
        }
        is ViewGroup -> child.dressTexts()
    }
}

private val TextView.isSecondLine: Boolean
    get() = id == android.R.id.summary || textSize < 13 * resources.displayMetrics.scaledDensity ||
        (parent as? View)?.let { (it.parent as? View)?.isRow == true && (it as ViewGroup).getChildAt(0) !== this } == true

private val View.isRow: Boolean
    get() = this is LinearLayout && orientation == LinearLayout.HORIZONTAL && minimumHeight > 0

/** Fine lines between the rows, from where their texts begin (16 dp, a sign of 34 dp, 13 dp). */
private fun LinearLayout.partRows() {
    val line = GradientDrawable().apply {
        setColor(context.getColorByAttr(R.attr.ordoHairlineColor))
        setSize(1, context.dpToDimensionPixelSize(1))
    }
    val start = context.dpToDimensionPixelSize(63)
    val end = context.dpToDimensionPixelSize(16)
    val isRtl = resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL
    dividerDrawable = InsetDrawable(line, if (isRtl) end else start, 0, if (isRtl) start else end, 0)
    showDividers = LinearLayout.SHOW_DIVIDER_MIDDLE
}
