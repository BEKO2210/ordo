/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.design

import android.content.Context
import android.util.AttributeSet
import android.widget.HorizontalScrollView

/**
 * A sideways row whose fading edges lie at its own edges instead of inside its padding, so that with
 * [clipToPadding] false the chips can reach the screen edge while the fade still ends there — not as a
 * dark band through the middle of the first and last chip.
 */
class EdgeFadeHorizontalScrollView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) :
    HorizontalScrollView(context, attrs) {
    override fun isPaddingOffsetRequired(): Boolean = true

    override fun getLeftPaddingOffset(): Int = -paddingLeft

    override fun getRightPaddingOffset(): Int = paddingRight
}
