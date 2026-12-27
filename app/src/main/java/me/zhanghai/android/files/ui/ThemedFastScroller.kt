/*
 * Copyright (c) 2019 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.ui

import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.view.ViewGroup
import me.zhanghai.android.fastscroll.FastScroller
import me.zhanghai.android.fastscroll.FastScrollerBuilder

object ThemedFastScroller {
    /** [thumb] replaces the handle in the accent colour and its track. */
    fun create(view: ViewGroup, thumb: Drawable? = null): FastScroller =
        FastScrollerBuilder(view).useMd2Style().apply {
            if (thumb != null) setThumbDrawable(thumb).setTrackDrawable(
                // Invisible, but the scroller asks for its size.
                GradientDrawable().apply { setSize(thumb.intrinsicWidth, thumb.intrinsicHeight); setColor(Color.TRANSPARENT) }
            )
        }.build()
}
