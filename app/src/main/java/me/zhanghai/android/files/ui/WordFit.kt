/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.ui

import android.content.Context
import android.graphics.Rect
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.method.TransformationMethod
import android.text.StaticLayout
import android.text.TextPaint
import android.util.AttributeSet
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.children
import androidx.core.view.descendants
import androidx.core.view.isVisible
import androidx.core.widget.TextViewCompat
import me.zhanghai.android.files.R
import me.zhanghai.android.files.util.dpToDimension

/** Measure real line endings, including fallback fonts and Android's script-dependent breaking rules. */
internal fun Layout.hasWholeWords(room: Int, lines: Int): Boolean {
    if (lineCount !in 1..lines || getLineEnd(lineCount - 1) != text.length) return false
    for (i in 0 until lineCount) {
        if (getEllipsisCount(i) > 0 || getLineMax(i) > room + 1) return false
        if (i + 1 < lineCount && WordBreaks.insideWord(text, getLineEnd(i))) return false
    }
    return true
}

internal fun TextView.labelFits(): Boolean {
    val line = layout ?: return false
    val room = measuredWidth - compoundPaddingLeft - compoundPaddingRight
    if (!line.hasWholeWords(room, if (maxLines > 0) maxLines else Int.MAX_VALUE)) return false
    if (line.height <= measuredHeight - compoundPaddingTop - compoundPaddingBottom) return true
    // A fallback font can reserve more leading than the actual word uses.
    if (line.lineCount != 1) return false
    val ink = Rect()
    paint.getTextBounds(line.text.toString(), 0, line.text.length, ink)
    return baseline + ink.top >= compoundPaddingTop && baseline + ink.bottom <= measuredHeight - compoundPaddingBottom
}

// Some line breakers prefer a break between syllables even with a space available.
// Replace just that space for display, keeping the original label and any spans intact.
private class SoftWrap(val at: Int, val original: String) : TransformationMethod {
    override fun getTransformation(source: CharSequence, view: View): CharSequence =
        if (source.toString() == original) SpannableStringBuilder(source).replace(at, at + 1, "\n") else source

    override fun onFocusChanged(view: View, source: CharSequence, focused: Boolean, direction: Int, rect: Rect?) = Unit
}

private fun TextView.autoFits(): Boolean {
    val small = TextViewCompat.getAutoSizeMinTextSize(this)
    if (small <= 0) return false
    val probe = TextPaint(paint).apply { textSize = small.toFloat() }
    return Layout.getDesiredWidth(text, probe) <= measuredWidth - compoundPaddingLeft - compoundPaddingRight - 1
}

/** Labels in a row share a size and a line count. Give words a second line before reducing the type.
 * The lower bound grows with the system font, from 11 dp at normal size to 13 dp at 1.3. */
internal fun fitWordsTogether(
    labels: List<TextView>, preferred: Float, lines: Int = 2,
    words: List<CharSequence>? = null, available: Int? = null, height: Int = Int.MAX_VALUE
): Boolean {
    if (labels.isEmpty()) return false
    val first = labels.first()
    val scale = first.resources.configuration.fontScale
    val minimum = first.context.dpToDimension((11f * scale).coerceIn(11f, 13f))
    val probes = labels.map { TextPaint(it.paint) }
    val step = first.resources.displayMetrics.density * 0.5f
    val texts = words ?: labels.map { it.text }
    val wraps = mutableMapOf<TextView, Int>()
    var size = maxOf(preferred, minimum)
    var rows: Int
    do {
        rows = 1
        wraps.clear()
        val fits = texts.withIndex().all { (i, text) ->
            val idx = if (words == null) i else 0
            val label = labels[idx]
            val room = available ?: (label.measuredWidth - label.compoundPaddingLeft - label.compoundPaddingRight)
            if (room <= 0) return@all false
            val probe = probes[idx].apply { textSize = size }
            if (Layout.getDesiredWidth(text, probe) <= room - 1) return@all true
            rows = 2
            if (lines == 1) return@all false
            val layout = StaticLayout.Builder.obtain(text, 0, text.length, probe, room)
                .setBreakStrategy(Layout.BREAK_STRATEGY_SIMPLE)
                .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE).build()
            if (layout.height > height && layout.lineCount <= lines) return@all false
            if (layout.hasWholeWords(room, lines)) return@all true
            val split = text.indices.lastOrNull { at ->
                text[at] == ' ' && Layout.getDesiredWidth(text, 0, at, probe) <= room - 1 &&
                    Layout.getDesiredWidth(text, at + 1, text.length, probe) <= room - 1
            } ?: return@all false
            if (label.text == text) wraps[label] = split
            true
        }
        if (fits || size == minimum) break
        size = maxOf(minimum, size - step)
    } while (true)
    var changed = false
    for (label in labels) {
        if (TextViewCompat.getAutoSizeTextType(label) != TextViewCompat.AUTO_SIZE_TEXT_TYPE_NONE) {
            TextViewCompat.setAutoSizeTextTypeWithDefaults(label, TextViewCompat.AUTO_SIZE_TEXT_TYPE_NONE)
            changed = true
        }
        if (label.textSize != size) {
            label.setTextSize(TypedValue.COMPLEX_UNIT_PX, size)
            changed = true
        }
        val at = wraps[label]
        val wrap = label.transformationMethod as? SoftWrap
        if (at != wrap?.at || (wrap != null && wrap.original != label.text.toString())) {
            label.transformationMethod = at?.let { SoftWrap(it, label.text.toString()) }
            changed = true
        }
        if (label.breakStrategy != Layout.BREAK_STRATEGY_SIMPLE) label.breakStrategy = Layout.BREAK_STRATEGY_SIMPLE
        if (label.maxLines != lines) {
            label.maxLines = lines
            changed = true
        }
        if ((labels.size > 1 || words != null) && label.minLines != rows.coerceAtMost(lines)) {
            label.minLines = rows.coerceAtMost(lines)
            changed = true
        }
    }
    return changed
}

/** Measure the row as designed first. Only rows with a clipped or broken label need a second measurement. */
open class WordRow @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : LinearLayout(context, attrs) {
    private val preferred = mutableMapOf<TextView, Float>()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED) return
        val groups = children.filter { it.isVisible }.flatMap { item ->
            val labels = if (item is ViewGroup) item.descendants.filterIsInstance<TextView>()
                else sequenceOf(item).filterIsInstance<TextView>()
            labels.filter { it.isVisible && it.text.isNotEmpty() && it !is com.google.android.material.chip.Chip }.withIndex()
        }.groupBy({ it.index }, { it.value })
        var changed = false
        for (group in groups.values) {
            if (group.all { it !in preferred && (it.autoFits() || it.labelFits()) }) continue
            for (label in group) preferred.getOrPut(label) {
                val auto = TextViewCompat.getAutoSizeMinTextSize(label)
                if (group.size == 1 && auto > 0) auto.toFloat()
                else maxOf(label.textSize, TextViewCompat.getAutoSizeMaxTextSize(label).toFloat())
            }
            val size = preferred.getValue(group.first())
            if (fitWordsTogether(group, size)) {
                isBaselineAligned = false
                setVerticalGravity(android.view.Gravity.CENTER_VERTICAL)
                changed = true
                for (label in group) {
                    if (label.layoutParams.height > 0) {
                        label.minHeight = label.layoutParams.height
                        label.layoutParams.height = LayoutParams.WRAP_CONTENT
                    }
                    var child: View = label
                    while (child !== this) {
                        child.forceLayout()
                        child = child.parent as View
                    }
                }
            }
        }
        if (changed) super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        // Keep icons and words centred on each other. At the lower limit a long
        // word can use slack from neighbouring buttons, each still at least 48 dp.
        val labels = groups[0] ?: return
        if (labels.size != childCount || labels.first() !in preferred || labels.all { it.labelFits() }) return
        if (children.any { (it !is BarActionColumn && it !is BarActionButton) ||
                (it.layoutParams as LayoutParams).weight == 0f }) return
        val target = context.dpToDimension(48).toInt()
        val needed = labels.map { label ->
            fun width(text: CharSequence) = Layout.getDesiredWidth(text, label.paint)
            val text = label.text
            val split = text.indices.filter { text[it] == ' ' }.minOfOrNull {
                maxOf(width(text.subSequence(0, it)), width(text.subSequence(it + 1, text.length)))
            }
            maxOf(target, (split ?: width(text)).toInt() + 2 + label.compoundPaddingLeft + label.compoundPaddingRight)
        }
        val spare = measuredWidth - paddingLeft - paddingRight - needed.sum()
        if (spare < 0) return
        for ((i, column) in children.withIndex()) {
            (column.layoutParams as LayoutParams).weight = needed[i] + spare.toFloat() / childCount
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }
}

/** In a RecyclerView neighbouring items need not have been created yet. The adapter supplies the
 * labels in the same row so that even the first tile gets the size of the longest word. */
@android.annotation.SuppressLint("AppCompatCustomView")
class WordLabel @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null, style: Int = android.R.attr.textViewStyle, appearance: Int = 0
) : TextView(context, attrs, style, appearance) {
    var peers: List<CharSequence>? = null
        set(value) {
            if (value == field) return
            field = value
            requestLayout()
        }
    private val preferred by lazy { maxOf(textSize, TextViewCompat.getAutoSizeMaxTextSize(this).toFloat()) }
    private var fitted = false

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val size = preferred
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        if (text.isEmpty() || measuredWidth <= 0 || MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED) return
        val words = peers
        if (!fitted && words == null && labelFits()) return
        val room = measuredWidth - compoundPaddingLeft - compoundPaddingRight
        if (room <= 0) return
        if (words != null && !fitted && autoFits()) {
            val minimum = TextViewCompat.getAutoSizeMinTextSize(this)
            val probe = TextPaint(paint).apply { textSize = minimum.toFloat() }
            if (words.all { Layout.getDesiredWidth(it, probe) <= room - 1 }) {
                // Auto-size needs the original one-line slot as its height constraint.
                // Only a row that actually needs a second line should grow beyond it.
                if (minHeight in 1 until measuredHeight && MeasureSpec.getMode(heightMeasureSpec) != MeasureSpec.EXACTLY) {
                    super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(minHeight, MeasureSpec.EXACTLY))
                }
                return
            }
        }
        val lines = if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.EXACTLY) 1 else 2
        if (fitWordsTogether(listOf(this), size, lines, words, room)) {
            fitted = true
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        }
    }
}

/** AppCompat measures the menu before the title. Fit the pair of actions first if they have
 * left too little room for a title, then use the exact title width returned by the toolbar. */
internal fun androidx.appcompat.widget.Toolbar.fitLibraryHeader() {
    var titleSize = 0f
    fun fit() {
        val heading = children.filterIsInstance<TextView>().firstOrNull { it.isVisible && it.text == title }
            ?: return
        if (heading.layout == null || heading.labelFits()) return
        val actions = children.filterIsInstance<androidx.appcompat.widget.ActionMenuView>().firstOrNull()
            ?.children?.filterIsInstance<TextView>()?.filter { it.isVisible && it.text.isNotEmpty() }?.toList().orEmpty()
        if (actions.none { it.id == R.id.pdf_more || it.id == R.id.library_more }) return
        if (titleSize == 0f) titleSize = heading.textSize
        val reserve = context.dpToDimension(84).toInt()
        if (heading.width < reserve) {
            // Preserve the buttons' type and optical centres if the horizontal
            // padding alone gives the title its reserved width.
            val size = minOf(actions.minOf { it.textSize }, context.dpToDimension(13))
            val pad = context.dpToDimension(4).toInt()
            val recovered = actions.sumOf { (it.paddingLeft + it.paddingRight - 2 * pad).coerceAtLeast(0) }
            val shrink = heading.width + recovered < reserve
            for (action in actions) {
                if (shrink && action.textSize > size) action.setTextSize(TypedValue.COMPLEX_UNIT_PX, size)
                if (action.paddingLeft > pad) action.setPadding(pad, action.paddingTop, pad, action.paddingBottom)
            }
        }
        // Preserve the measured title slot when a smaller typeface changes its intrinsic width.
        // Otherwise a wrap_content title can get narrower again on each pass (notably for RTL).
        if (heading.minWidth < heading.width) heading.minWidth = heading.width
        heading.setHorizontallyScrolling(false)
        val height = heading.height - heading.compoundPaddingTop - heading.compoundPaddingBottom
        fitWordsTogether(listOf(heading), titleSize, height = height)
    }
    addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> fit() }
}
