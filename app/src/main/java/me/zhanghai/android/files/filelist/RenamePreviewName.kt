/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.filelist

import android.content.Context
import android.icu.text.BreakIterator
import android.text.Layout
import android.text.SpannableString
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.util.AttributeSet
import androidx.appcompat.widget.AppCompatTextView
import me.zhanghai.android.files.util.undisguised

/** Fit the preview to the actual font and row width. Only unchanged text can be elided. */
class RenamePreviewName(context: Context, attrs: AttributeSet) : AppCompatTextView(context, attrs) {
    private var full: CharSequence = ""
    private var unchanged = emptyList<IntRange>()
    private var fittedWidth = -1
    private var expanded = false

    init {
        breakStrategy = Layout.BREAK_STRATEGY_SIMPLE
        hyphenationFrequency = Layout.HYPHENATION_FREQUENCY_NONE
        setOnClickListener {
            expanded = !expanded
            fittedWidth = -1
            requestLayout()
        }
    }

    internal fun show(name: String, arrow: String, same: List<IntRange>, accent: Int, error: Int?) {
        val safe = name.undisguised(Int.MAX_VALUE)
        val offset = arrow.length + 1 // leading directional isolate
        unchanged = if (safe.length == name.length + 2) {
            same.filterNot { it.isEmpty() }.map { (it.first + offset)..(it.last + offset) }
        } else emptyList()
        full = SpannableString(arrow + safe).apply {
            var next = offset
            fun mark(end: Int) {
                if (end > next) setSpan(ForegroundColorSpan(error ?: accent), next, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            if (error == null) for (range in unchanged) {
                mark(range.first)
                next = range.last + 1
            }
            mark(length - 1)
        }
        expanded = false
        fittedWidth = -1
        contentDescription = full
        text = full
        // TextView can skip layout when the old spelling stays identical across edits.
        // Its unchanged ranges still depend on the *new* spelling.
        requestLayout()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec) - compoundPaddingLeft - compoundPaddingRight
        if (width <= 0 || width == fittedWidth) {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
            return
        }
        fittedWidth = width
        if (text.toString() != full.toString()) text = full
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        isClickable = expanded
        if (expanded || lineCount <= 3 || unchanged.isEmpty()) return
        // Measure with the label itself. Its appearance, font fallback and letter spacing
        // must agree with the text the user actually sees.
        isClickable = true
        val raw = full.toString()
        val boundaries = BreakIterator.getCharacterInstance().apply { setText(raw) }
        fun shorten(keep: Int) = SpannableStringBuilder(full).apply {
            for (range in unchanged.asReversed()) {
                if (range.last - range.first <= 2 * keep + 1) continue
                val left = boundaries.following(range.first + keep - 1)
                val right = boundaries.preceding(range.last + 2 - keep)
                if (left < 0 || right <= left + 1) continue
                val before = raw.lastIndexOf(' ', left)
                val after = raw.indexOf(' ', right)
                if (before > range.first && after in right until range.last) {
                    replace(before, after + 1, " … ")
                } else {
                    replace(left, right, "…")
                }
            }
        }
        // Keep the extension and the immediate context of the change. When the change
        // itself takes more than three lines, let the row grow rather than hiding it.
        var low = 1
        var high = unchanged.maxOf { it.last - it.first } / 2
        while (low < high) {
            val mid = (low + high + 1) / 2
            text = shorten(mid)
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
            if (lineCount <= 3) low = mid else high = mid - 1
        }
        text = shorten(low)
        isClickable = text.toString() != raw
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }
}
