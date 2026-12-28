/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image.studio

import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import androidx.core.view.children
import kotlin.math.abs
import kotlin.math.roundToInt
import me.zhanghai.android.files.ui.Motion
import me.zhanghai.android.files.util.dpToDimensionPixelSize

/**
 * A row that scrolls sideways and always comes to rest on whole items: it fades out softly where more follows, a flick or a
 * drag settles on an item's edge, and a chosen item goes to the middle. With [leastCell] all items get one width, so that a
 * whole number of them fills the row and none is cut.
 */
class StripScrollView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) :
    HorizontalScrollView(context, attrs) {
    /** The width an item needs; 0 leaves every item its own. */
    var leastCell = 0
        set(value) {
            field = value
            requestLayout()
        }
    /** Whether a row that does not fill the width stands in the middle. */
    var centred = true
    /** Told the width between the paddings before the items are measured. */
    var onViewport: ((Int) -> Unit)? = null
    private var flung = false
    private var wanted: View? = null

    private val row: ViewGroup? get() = getChildAt(0) as? ViewGroup
    private val viewport: Int get() = width - paddingLeft - paddingRight

    init {
        isHorizontalScrollBarEnabled = false
        isHorizontalFadingEdgeEnabled = true
        setFadingEdgeLength(context.dpToDimensionPixelSize(16))
        overScrollMode = OVER_SCROLL_IF_CONTENT_SCROLLS
    }

    // Fade at the view's edges even when this strip has side padding (same as EdgeFadeHorizontalScrollView).
    override fun isPaddingOffsetRequired(): Boolean = true

    override fun getLeftPaddingOffset(): Int = -paddingLeft

    override fun getRightPaddingOffset(): Int = paddingRight

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val room = MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight
        val row = row
        if (row != null && room > 0) {
            onViewport?.invoke(room)
            val items = row.childCount
            if (leastCell > 0 && items > 0) {
                val inner = room - row.paddingLeft - row.paddingRight
                val shown = (inner / leastCell).coerceIn(1, items)
                // A short row on a wide screen stays together instead of spreading out.
                val cell = minOf(inner / shown, (leastCell * 1.5f).roundToInt()).coerceAtLeast(minOf(leastCell, inner))
                if (row.children.any { it.layoutParams.width != cell }) {
                    // Their own measure specs do not change, so they have to be told.
                    row.children.forEach {
                        it.layoutParams.width = cell
                        it.forceLayout()
                    }
                    row.forceLayout()
                }
            }
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        val row = row ?: return
        val middle = if (centred) maxOf(0, viewport - row.width) / 2f else 0f
        row.translationX = if (layoutDirection == LAYOUT_DIRECTION_RTL) -middle else middle
        wanted?.let { if (it.isDescendantOf(this)) scrollTo(restFor(it), 0) }
        wanted = null
    }

    /** Brings [item] as near to the middle as whole items allow. */
    fun centre(item: View) {
        if (!isLaidOut || isLayoutRequested || item.width == 0) wanted = item else glide(restFor(item))
    }

    private fun restFor(item: View) = nearestRest(item.left + item.width / 2 - viewport / 2)

    private fun nearestRest(x: Int): Int {
        val row = row ?: return 0
        val last = maxOf(0, row.width - viewport)
        return (row.children.map { it.left - row.paddingLeft }.filter { it < last } + last).minByOrNull { abs(it - x) }!!.coerceIn(0, last)
    }

    private fun glide(x: Int) = if (Motion.any) smoothScrollTo(x, 0) else scrollTo(x, 0)

    override fun fling(velocityX: Int) {
        flung = true
        glide(nearestRest(scrollX + (velocityX * .2f).roundToInt()))
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        flung = false
        val handled = super.onTouchEvent(event)
        val ended = event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL
        if (ended && !flung) glide(nearestRest(scrollX))
        return handled
    }

    private fun View.isDescendantOf(other: ViewGroup): Boolean = generateSequence(parent) { it.parent }.any { it === other }
}

/** The strip this view scrolls in, if any. */
internal val View.strip: StripScrollView?
    get() = generateSequence(parent) { it.parent }.filterIsInstance<StripScrollView>().firstOrNull()
