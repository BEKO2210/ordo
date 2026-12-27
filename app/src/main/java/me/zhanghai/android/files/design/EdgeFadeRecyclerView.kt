/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.design

import android.content.Context
import android.util.AttributeSet
import androidx.recyclerview.widget.RecyclerView

/**
 * A list whose fading edges (requiresFadingEdge) lie at its own edges instead of inside its padding, so that what passes there
 * goes out softly. None at the bottom: that is the edge of the screen, or something floats there.
 */
class EdgeFadeRecyclerView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) :
    RecyclerView(context, attrs) {
    override fun getBottomFadingEdgeStrength(): Float = 0f

    override fun isPaddingOffsetRequired(): Boolean = true

    override fun getTopPaddingOffset(): Int = -paddingTop

    override fun getLeftPaddingOffset(): Int = -paddingLeft

    override fun getRightPaddingOffset(): Int = paddingRight
}
