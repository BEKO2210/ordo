/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui

import android.content.Context
import android.util.AttributeSet
import androidx.annotation.AttrRes
import com.google.android.material.textfield.TextInputLayout

/** Wrap text beside a permanent end icon from the first frame, even when the field opens prefilled. */
open class MultilineTextInputLayout : TextInputLayout {
    constructor(context: Context) : super(context)
    constructor(context: Context, attrs: AttributeSet?) : super(context, attrs)
    constructor(context: Context, attrs: AttributeSet?, @AttrRes defStyleAttr: Int) :
        super(context, attrs, defStyleAttr)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        val edit = editText ?: return
        if (!isEndIconVisible || edit.compoundPaddingEnd != edit.paddingEnd) return
        // Material 1.14 installs the spacer after layout and posts a request for the next frame.
        // The icon is already measured. Install its spacer now so the first layout also fits.
        super.onGlobalLayout()
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }
}
