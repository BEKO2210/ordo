/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.home.tour

import android.content.Context
import android.content.res.Configuration
import android.text.TextPaint
import android.util.AttributeSet
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.widget.AppCompatTextView
import kotlin.math.abs
import kotlin.math.ceil
import me.zhanghai.android.files.util.dpToDimension

/** A phone held sideways or a wide tablet: picture and words stand side by side. */
internal val Configuration.isTourBeside: Boolean
    get() = screenWidthDp > screenHeightDp && (screenHeightDp < 480 || screenWidthDp >= 840)

/**
 * One step: its picture, then its words above the button. The picture takes what the words leave (they come first, also at
 * 200 % font size) and keeps its minimum; the page scrolls when both do not fit.
 */
class TourPage @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : ViewGroup(context, attrs) {
    /** The most height the picture gets for its width of 1. */
    var pictureAspect = 1.35f

    /** What the button and the dots take below the words when these stand beside the picture. */
    var footer = 0

    private val besides = resources.configuration.isTourBeside
    private val gap = context.dpToDimension(34f).toInt()

    private val picture: View get() = getChildAt(0)
    private val words: View get() = getChildAt(1)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val isFixed = MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.EXACTLY
        val given = if (isFixed) MeasureSpec.getSize(heightMeasureSpec) else 0
        val column = if (besides) (w - gap) / 2 else w
        if (besides) {
            // Exactly the screen: the words scroll on their own above the button (OnboardingActivity puts them into a scroll view).
            val most = (column * pictureAspect).toInt()
            words.measure(MeasureSpec.makeMeasureSpec(column, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(maxOf(0, given - footer), MeasureSpec.EXACTLY))
            picture.measure(MeasureSpec.makeMeasureSpec(column, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(minOf(given, most), MeasureSpec.EXACTLY))
            return setMeasuredDimension(w, given)
        }
        words.measure(MeasureSpec.makeMeasureSpec(column, MeasureSpec.EXACTLY), MeasureSpec.UNSPECIFIED)
        val left = given - words.measuredHeight
        val least = picture.minimumHeight
        val most = maxOf((column * pictureAspect).toInt(), least)
        picture.measure(
            MeasureSpec.makeMeasureSpec(column, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(left.coerceIn(least, most), MeasureSpec.EXACTLY)
        )
        setMeasuredDimension(w, maxOf(given, picture.measuredHeight + words.measuredHeight))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val w = r - l
        val h = b - t
        fun place(view: View, left: Int, top: Int) = view.layout(left, top, left + view.measuredWidth, top + view.measuredHeight)
        if (besides) {
            val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
            place(picture, if (rtl) w - picture.measuredWidth else 0, (h - picture.measuredHeight) / 2)
            place(words, if (rtl) 0 else w - words.measuredWidth, 0)
        } else {
            place(picture, 0, (h - words.measuredHeight - picture.measuredHeight) / 2)
            place(words, 0, h - words.measuredHeight)
        }
    }

    // Its two children fill it, whatever they ask for.
    override fun generateLayoutParams(attrs: AttributeSet?): LayoutParams = LayoutParams(context, attrs)
}

/**
 * A centred text of a few lines: they are about equally long, so that no single word is left over, and the letters get smaller
 * instead of breaking a word that is wider than the line (large font size, long language). It is as wide as its lines; the
 * layout around it centres it.
 */
class TourTextView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : AppCompatTextView(context, attrs) {
    private val fullSize = textSize
    private val probe = TextPaint()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val given = MeasureSpec.getSize(widthMeasureSpec)
        val sides = compoundPaddingLeft + compoundPaddingRight
        if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED || given <= sides) {
            return super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        }
        probe.set(paint)
        probe.textSize = fullSize
        val longest = text.split(' ', '\n').filterNot { word -> word.any(::breaksAnywhere) }.maxOfOrNull { probe.measureText(it) } ?: 0f
        val room = (given - sides) * 0.98f
        val size = if (longest > room) fullSize * room / longest else fullSize
        // Setting it asks for a layout, so only when it changes.
        if (abs(size - textSize) > 0.5f) setTextSize(TypedValue.COMPLEX_UNIT_PX, size)
        // In a row of its own column it is only as wide as it needs to be.
        if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.AT_MOST) return super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        fun measure(width: Int): Int {
            super.onMeasure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), heightMeasureSpec)
            return lineCount
        }
        val lines = measure(given)
        if (lines !in 2..5) return
        // The narrowest width with as many lines.
        var tooNarrow = maxOf(given / 2, minOf(longest, room).toInt() + sides) - 1
        var enough = given
        while (enough - tooNarrow > 8) {
            val middle = (enough + tooNarrow) / 2
            if (measure(middle) > lines) tooNarrow = middle else enough = middle
        }
        // A space at the end of a line counts as part of it.
        measure(minOf(given, enough + ceil(paint.measureText(" ")).toInt()))
    }

    private fun breaksAnywhere(char: Char) = when (Character.UnicodeScript.of(char.code)) {
        Character.UnicodeScript.HAN, Character.UnicodeScript.HIRAGANA, Character.UnicodeScript.KATAKANA -> true
        else -> false
    }
}
