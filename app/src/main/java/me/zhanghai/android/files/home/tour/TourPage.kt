/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.home.tour

import android.content.Context
import android.text.TextPaint
import android.util.AttributeSet
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.widget.AppCompatTextView
import kotlin.math.abs
import me.zhanghai.android.files.util.dpToDimension

/**
 * One step: its picture, then its words. The picture takes what the words leave (they come first, also at 200 % font size) and
 * keeps its minimum; the page scrolls when both do not fit. On a phone held sideways and on a wide tablet they stand side by side.
 */
class TourPage @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : ViewGroup(context, attrs) {
    /** The most height the picture gets for its width of 1. */
    var pictureAspect = 1.35f

    private val besides = resources.configuration.run { screenWidthDp > screenHeightDp && (screenHeightDp < 480 || screenWidthDp >= 840) }
    private val gap = context.dpToDimension(21f).toInt()

    private val picture: View get() = getChildAt(0)
    private val words: View get() = getChildAt(1)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val isFixed = MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.EXACTLY
        val given = if (isFixed) MeasureSpec.getSize(heightMeasureSpec) else 0
        val column = if (besides) (w - 2 * gap) / 2 else w
        words.measure(MeasureSpec.makeMeasureSpec(column, MeasureSpec.EXACTLY), MeasureSpec.UNSPECIFIED)
        val left = if (besides) maxOf(given, words.measuredHeight) else given - words.measuredHeight
        val most = maxOf((column * pictureAspect).toInt(), picture.minimumHeight)
        picture.measure(
            MeasureSpec.makeMeasureSpec(column, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(left.coerceIn(picture.minimumHeight, most), MeasureSpec.EXACTLY)
        )
        val natural = if (besides) maxOf(picture.measuredHeight, words.measuredHeight)
            else picture.measuredHeight + words.measuredHeight
        setMeasuredDimension(w, maxOf(given, natural))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val w = r - l
        val h = b - t
        fun place(view: View, left: Int, top: Int) = view.layout(left, top, left + view.measuredWidth, top + view.measuredHeight)
        if (besides) {
            val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
            place(picture, if (rtl) w - picture.measuredWidth else 0, (h - picture.measuredHeight) / 2)
            place(words, if (rtl) 0 else w - words.measuredWidth, (h - words.measuredHeight) / 2)
        } else {
            val top = (h - picture.measuredHeight - words.measuredHeight) / 2
            place(picture, 0, top)
            place(words, 0, top + picture.measuredHeight)
        }
    }

    // Its two children fill it, whatever they ask for.
    override fun generateLayoutParams(attrs: AttributeSet?): LayoutParams = LayoutParams(context, attrs)
}

/** A headline that gets smaller instead of breaking a word that is wider than the line (large font size, long language). */
class TourTitleView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : AppCompatTextView(context, attrs) {
    private val fullSize = textSize
    private val probe = TextPaint()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val room = MeasureSpec.getSize(widthMeasureSpec) - compoundPaddingLeft - compoundPaddingRight
        if (MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.UNSPECIFIED && room > 0) {
            probe.set(paint)
            probe.textSize = fullSize
            val longest = text.split(' ', '\n').maxOf { probe.measureText(it) }
            val size = if (longest > room) fullSize * room / longest * 0.98f else fullSize
            // Setting it asks for a layout, so only when it changes.
            if (abs(size - textSize) > 0.5f) setTextSize(TypedValue.COMPLEX_UNIT_PX, size)
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }
}
