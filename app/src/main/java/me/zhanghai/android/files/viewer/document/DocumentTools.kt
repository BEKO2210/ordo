/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.document

import android.content.res.ColorStateList
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import com.google.android.material.button.MaterialButton
import me.zhanghai.android.files.util.dpToDimensionPixelSize
import me.zhanghai.android.files.util.getColorByAttr

/** The reader and the editor have the same baseline, symbol size and touch area. */
internal fun MaterialButton.documentTool() {
    fun dp(value: Int) = context.dpToDimensionPixelSize(value)
    val tint = ColorStateList.valueOf(context.getColorByAttr(com.google.android.material.R.attr.colorOnSurface))
    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
    backgroundTintList = ColorStateList.valueOf(Color.TRANSPARENT)
    stateListAnimator = null
    setTextColor(tint)
    iconTint = tint
    iconSize = dp(20)
    iconPadding = dp(5)
    iconGravity = MaterialButton.ICON_GRAVITY_TOP
    gravity = Gravity.CENTER
    textAlignment = View.TEXT_ALIGNMENT_CENTER
    includeFontPadding = false
    typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
    isAllCaps = false
    textSize = 12f
    letterSpacing = 0f
    maxLines = 1
    insetTop = 0
    insetBottom = 0
    minHeight = dp(55)
    setPadding(0, dp(3), 0, dp(3))
}
