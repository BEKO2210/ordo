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
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.appcompat.widget.AppCompatTextView
import androidx.core.widget.NestedScrollView
import kotlin.math.abs
import kotlin.math.ceil
import me.zhanghai.android.files.util.dpToDimension

/** A phone held sideways or a wide tablet: picture and words stand side by side. */
internal val Configuration.isTourBeside: Boolean
    get() = screenWidthDp > screenHeightDp && (screenHeightDp < 480 || screenWidthDp >= 840)

/**
 * One step: its words on top, its picture below them and, if it has one, a line at the foot. The picture takes what the words
 * leave (they come first, also at 200 % font size) and keeps its minimum; the page scrolls when not everything fits. Beside
 * each other ([isTourBeside]) the picture stands first and the words scroll on their own.
 */
class TourPage @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : ViewGroup(context, attrs) {
    /** The most height the picture gets for its width of 1. */
    var pictureAspect = 1.35f

    /** Where the picture stands in the height that is left, 0 at the headline, 1 at the button. */
    var pictureBias = 0.38f

    /** What the button and the dots take below the words when these stand beside the picture. */
    var footer = 0

    private val besides = resources.configuration.isTourBeside
    private val gap = context.dpToDimension(34f).toInt()

    private val words: View get() = getChildAt(0)
    private val picture: View get() = getChildAt(1)
    private val foot: View? get() = getChildAt(2)

    /** Puts the words and the foot into a column that scrolls by itself, for the layout side by side. */
    fun makeColumn() {
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            // Down at the button, one group with it; a tablet has the height for the words in the middle, beside the picture's.
            gravity = if (resources.configuration.screenHeightDp >= 480) Gravity.CENTER_VERTICAL else Gravity.BOTTOM
        }
        for (view in listOfNotNull(words, foot)) {
            removeView(view)
            column.addView(view, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }
        addView(NestedScrollView(context).apply {
            isFillViewport = true
            isVerticalFadingEdgeEnabled = true
            setFadingEdgeLength(context.dpToDimension(21f).toInt())
            isVerticalScrollBarEnabled = false
            addView(column)
        }, 0)
    }

    private fun exactly(size: Int) = MeasureSpec.makeMeasureSpec(maxOf(0, size), MeasureSpec.EXACTLY)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val isFixed = MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.EXACTLY
        val given = if (isFixed) MeasureSpec.getSize(heightMeasureSpec) else 0
        if (besides) {
            val column = (w - gap) / 2
            words.measure(exactly(column), exactly(given - footer))
            picture.measure(exactly(column), exactly(minOf(given, (column * pictureAspect).toInt())))
            return setMeasuredDimension(w, given)
        }
        words.measure(exactly(w), MeasureSpec.UNSPECIFIED)
        foot?.measure(exactly(w), MeasureSpec.UNSPECIFIED)
        val text = words.measuredHeight + (foot?.measuredHeight ?: 0)
        val most = maxOf((w * pictureAspect).toInt(), picture.minimumHeight)
        picture.measure(exactly(w), exactly((given - text).coerceIn(picture.minimumHeight, most)))
        setMeasuredDimension(w, maxOf(given, picture.measuredHeight + text))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val w = r - l
        val h = b - t
        fun place(view: View, left: Int, top: Int) = view.layout(left, top, left + view.measuredWidth, top + view.measuredHeight)
        if (besides) {
            val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
            place(picture, if (rtl) w - picture.measuredWidth else 0, (h - picture.measuredHeight) / 2)
            place(words, if (rtl) 0 else w - words.measuredWidth, 0)
            return
        }
        place(words, 0, 0)
        val below = foot?.measuredHeight ?: 0
        // Picture and foot are one group, a little nearer to the headline than to the button.
        val top = words.measuredHeight + ((h - words.measuredHeight - below - picture.measuredHeight) * pictureBias).toInt()
        place(picture, 0, top)
        foot?.let { place(it, (w - it.measuredWidth) / 2, top + picture.measuredHeight) }
    }

    // Its children fill it, whatever they ask for.
    override fun generateLayoutParams(attrs: AttributeSet?): LayoutParams = LayoutParams(context, attrs)
}

/**
 * A centred text of a few lines: they are about equally long, so that no single word is left over, and the letters get smaller
 * instead of breaking a word that is wider than the line (large font size, long language). It is as wide as its lines; the
 * layout around it centres it.
 */
class TourTextView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : AppCompatTextView(context, attrs) {
    /** The size of the letters where they have the room (px). */
    var fullSize = textSize
    private val probe = TextPaint()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        // A space at the end of a line counts as part of it.
        val space = ceil(paint.measureText(" ")).toInt()
        val given = MeasureSpec.getSize(widthMeasureSpec) - space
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
        if (measure(given + space) == 1) return
        val lines = measure(given)
        if (lines > 5) return
        // The narrowest width with as many lines.
        var tooNarrow = maxOf(given / 2, minOf(longest, room).toInt() + sides) - 1
        var enough = given
        while (enough - tooNarrow > 8) {
            val middle = (enough + tooNarrow) / 2
            if (measure(middle) > lines) tooNarrow = middle else enough = middle
        }
        measure(enough)
        // The layout knows best how wide its lines are, with that space and with bold letters.
        val widest = layout?.let { text -> (0 until text.lineCount).maxOf { text.getLineWidth(it) } } ?: return
        measure(maxOf(enough, ceil(widest).toInt() + sides).coerceAtMost(given + space))
    }

    private fun breaksAnywhere(char: Char) = when (Character.UnicodeScript.of(char.code)) {
        Character.UnicodeScript.HAN, Character.UnicodeScript.HIRAGANA, Character.UnicodeScript.KATAKANA -> true
        else -> false
    }
}
