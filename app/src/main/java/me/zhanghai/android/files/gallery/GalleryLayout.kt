/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.gallery

import android.content.Context
import android.os.Bundle
import android.os.Parcelable
import android.util.AttributeSet
import android.view.FocusFinder
import android.view.MotionEvent
import android.view.View
import androidx.recyclerview.widget.RecyclerView
import me.zhanghai.android.fastscroll.FastScroller
import me.zhanghai.android.fastscroll.PopupTextProvider
import me.zhanghai.android.fastscroll.Predicate

/** Where every row of the gallery's adapter stands, in pixels from the top left of the list. The tops never go back up. */
internal class GalleryCells(val count: Int) {
    val left = IntArray(count)
    val top = IntArray(count)
    val width = IntArray(count)
    val height = IntArray(count)
    val isHeader = BooleanArray(count)
    val headers = mutableListOf<Int>()
    var total = 0
        private set
    var tallest = 0
        private set
    private var filled = 0

    fun add(left: Int, top: Int, width: Int, height: Int) {
        this.left[filled] = left
        this.top[filled] = top
        this.width[filled] = width
        this.height[filled] = height
        filled++
        total = maxOf(total, top + height)
        tallest = maxOf(tallest, height)
    }

    fun addHeader(top: Int, width: Int, height: Int) {
        isHeader[filled] = true
        headers += filled
        add(0, top, width, height)
    }

    /** The first cell whose top lies below [y]. */
    fun firstBelow(y: Int): Int {
        var low = 0
        var high = count
        while (low < high) {
            val middle = (low + high) / 2
            if (top[middle] > y) high = middle else low = middle + 1
        }
        return low
    }

    /** The index in [headers] of the section that [y] lies in, or -1 above the first one. */
    fun sectionAt(y: Int): Int {
        var low = 0
        var high = headers.size
        while (low < high) {
            val middle = (low + high) / 2
            if (top[headers[middle]] > y) high = middle else low = middle + 1
        }
        return low - 1
    }
}

/**
 * The timeline: per section a header, its first picture large and the others in [columns] around and below it. No picture is
 * left alone in a row: of two the second stands beside the first at its full height, in three columns the first one takes the
 * whole width where one would be left over, and a last row that is almost full spreads to the edge. [lead] is the height of a
 * row above the first section, or 0.
 */
internal fun mosaicCells(
    sections: List<Int>, columns: Int, width: Int, gap: Int, headerHeight: Int, sectionGap: Int, lead: Int = 0
): GalleryCells {
    val cells = GalleryCells(sections.sum() + sections.size + if (lead > 0) 1 else 0)
    fun x(column: Int) = column * (width + gap) / columns
    val size = (width + gap) / columns - gap
    fun picture(column: Int, top: Int, row: Int, columnSpan: Int, rowSpan: Int) = cells.add(
        x(column), top + row * (size + gap), x(column + columnSpan) - gap - x(column), rowSpan * (size + gap) - gap
    )
    var y = 0
    if (lead > 0) {
        cells.add(0, 0, width, lead)
        y = lead + sectionGap
    }
    for (count in sections) {
        cells.addHeader(y, width, headerHeight)
        y += headerHeight
        val large = if (count == 1 || columns == 3 && count % 3 == 1) minOf(columns, 3) else 2
        picture(0, y, 0, large, 2)
        val beside = columns - large
        if (count == 2) picture(large, y, 0, 1, 2)
        var rows = 2
        val below = count - 1 - beside * 2
        if (count > 2) for (index in 0..<count - 1) {
            if (index < beside * 2) {
                picture(large + index % beside, y, index / beside, 1, 1)
                continue
            }
            val place = index - beside * 2
            rows = 3 + place / columns
            val inRow = minOf(columns, below - place / columns * columns)
            if (inRow * 3 >= columns * 2) {
                val column = place % columns
                val left = column * (width + gap) / inRow
                cells.add(left, y + (rows - 1) * (size + gap), (column + 1) * (width + gap) / inRow - gap - left, size)
            } else {
                picture(place % columns, y, rows - 1, 1, 1)
            }
        }
        y += rows * (size + gap) - gap + sectionGap
    }
    return cells
}

/** The albums as cards: the first one twice as wide, on a phone over the whole width; there the last one fills its row too. */
internal fun albumCells(count: Int, columns: Int, width: Int, gap: Int): GalleryCells {
    val cells = GalleryCells(count)
    fun x(column: Int) = column * (width + gap) / columns
    val size = (width + gap) / columns - gap
    val firstRow = if (columns == 2) size * 6 / 5 else size
    for (index in 0..<count) {
        // The first card takes two places.
        val place = if (index == 0) 0 else index + 1
        val row = place / columns
        val column = place % columns
        val span = if (index == 0 || columns == 2 && index == count - 1 && column == 0) 2 else 1
        cells.add(
            x(column), if (row == 0) 0 else firstRow + gap + (row - 1) * (size + gap), x(column + span) - gap - x(column),
            if (row == 0) firstRow else size
        )
    }
    return cells
}

/**
 * Lays the list out by the [GalleryCells] that [arrange] gives for a width: every place is known beforehand, so the fast
 * scroller is exact and nothing jumps. The header of the section on top stays there until the next one pushes it out; it is
 * activated as long as pictures pass under it.
 */
internal class GalleryLayoutManager(private val arrange: (width: Int) -> GalleryCells) : RecyclerView.LayoutManager() {
    private var cells = GalleryCells(0)
    private var arrangedWidth = -1

    /** How far the content is scrolled up, padding included. */
    var offset = 0
        private set

    private class Anchor(val position: Int, val shift: Int)

    private var restored: Anchor? = null

    val range: Int
        get() = cells.total + paddingTop + paddingBottom

    val firstVisiblePosition: Int
        get() = (cells.firstBelow(offset) - 1).coerceAtLeast(0)

    override fun generateDefaultLayoutParams() =
        RecyclerView.LayoutParams(RecyclerView.LayoutParams.WRAP_CONTENT, RecyclerView.LayoutParams.WRAP_CONTENT)

    override fun canScrollVertically() = true

    override fun computeVerticalScrollOffset(state: RecyclerView.State): Int = offset

    override fun computeVerticalScrollRange(state: RecyclerView.State): Int = range

    override fun computeVerticalScrollExtent(state: RecyclerView.State): Int = height

    override fun onItemsChanged(recyclerView: RecyclerView) {
        arrangedWidth = -1
    }

    override fun onAdapterChanged(oldAdapter: RecyclerView.Adapter<*>?, newAdapter: RecyclerView.Adapter<*>?) {
        cells = GalleryCells(0)
        arrangedWidth = -1
        offset = 0
    }

    override fun onLayoutChildren(recycler: RecyclerView.Recycler, state: RecyclerView.State) {
        val width = width - paddingLeft - paddingRight
        if (width <= 0) return
        if (arrangedWidth != width || cells.count != state.itemCount) {
            val anchor = restored ?: anchor()
            cells = arrange(width)
            arrangedWidth = width
            if (anchor != null && cells.count > 0) offset = cells.top[minOf(anchor.position, cells.count - 1)] + anchor.shift
        }
        detachAndScrapAttachedViews(recycler)
        // The adapter has rows the arrangement does not know yet: the next layout, already asked for, shows them.
        if (cells.count == 0 || cells.count != state.itemCount) return
        restored = null
        offset = offset.coerceIn(0, maxOffset())
        fill(recycler)
    }

    private fun maxOffset() = maxOf(0, range - height)

    private fun anchor(): Anchor? =
        if (cells.count == 0) null else firstVisiblePosition.let { Anchor(it, offset - cells.top[it]) }

    override fun scrollVerticallyBy(dy: Int, recycler: RecyclerView.Recycler, state: RecyclerView.State): Int {
        if (cells.count != state.itemCount) return 0
        val moved = (offset + dy).coerceIn(0, maxOffset()) - offset
        if (moved == 0) return 0
        offset += moved
        offsetChildrenVertical(-moved)
        fill(recycler)
        return moved
    }

    /** The section whose header stands at the top now, as an index in the cells' headers, or -1. */
    private fun sectionOnTop() = cells.sectionAt(offset)

    private fun isShown(position: Int): Boolean {
        val top = cells.top[position] - offset + paddingTop
        return top < height && top + cells.height[position] > 0
    }

    private fun fill(recycler: RecyclerView.Recycler) {
        val onTop = cells.headers.getOrNull(sectionOnTop()) ?: -1
        for (index in childCount - 1 downTo 0) {
            val child = getChildAt(index)!!
            val position = getPosition(child)
            if (position != onTop && !isShown(position)) removeAndRecycleView(child, recycler)
        }
        if (onTop >= 0) show(onTop, recycler)
        val end = cells.firstBelow(offset - paddingTop + height)
        // From the tallest cell above the edge on: a large picture reaches further down than the small ones beside it.
        for (position in cells.firstBelow(offset - paddingTop - cells.tallest)..<end) {
            if (isShown(position)) show(position, recycler)
        }
        placeHeaders()
    }

    private fun show(position: Int, recycler: RecyclerView.Recycler) {
        if (findViewByPosition(position) != null) return
        val view = recycler.getViewForPosition(position)
        addView(view)
        val isHeader = cells.isHeader[position]
        view.measure(
            View.MeasureSpec.makeMeasureSpec(
                cells.width[position], if (isHeader) View.MeasureSpec.AT_MOST else View.MeasureSpec.EXACTLY
            ),
            View.MeasureSpec.makeMeasureSpec(cells.height[position], View.MeasureSpec.EXACTLY)
        )
        val top = cells.top[position] - offset + paddingTop
        val left = if (layoutDirection == View.LAYOUT_DIRECTION_RTL) {
            width - paddingRight - cells.left[position] - view.measuredWidth
        } else {
            paddingLeft + cells.left[position]
        }
        view.layout(left, top, left + view.measuredWidth, top + cells.height[position])
        view.translationZ = if (isHeader) 1f else 0f
    }

    private fun placeHeaders() {
        val section = sectionOnTop()
        for (index in 0..<childCount) {
            val child = getChildAt(index)!!
            val position = getPosition(child)
            if (!cells.isHeader[position]) continue
            val own = cells.top[position] - offset + paddingTop
            var top = own
            if (position == cells.headers.getOrNull(section)) {
                val next = cells.headers.getOrNull(section + 1)?.let { cells.top[it] - offset + paddingTop }
                top = if (next == null) paddingTop else minOf(paddingTop, next - child.height)
            }
            child.offsetTopAndBottom(top - child.top)
            child.isActivated = top > own
        }
    }

    override fun scrollToPosition(position: Int) {
        if (position !in 0..<cells.count) return
        // Not under the header that stays on top.
        val header = cells.headers.getOrNull(cells.sectionAt(cells.top[position]))
        offset = cells.top[position] - if (header == null || header == position) 0 else cells.height[header]
        requestLayout()
    }

    override fun collectAdjacentPrefetchPositions(
        dx: Int, dy: Int, state: RecyclerView.State, layoutPrefetchRegistry: LayoutPrefetchRegistry
    ) {
        if (dy == 0 || cells.count == 0 || cells.count != state.itemCount) return
        val top = offset - paddingTop
        if (dy > 0) {
            val next = cells.firstBelow(top + height)
            for (position in next..<minOf(next + PREFETCHED, cells.count)) {
                layoutPrefetchRegistry.addPosition(position, maxOf(0, cells.top[position] - top - height))
            }
        } else {
            val above = cells.firstBelow(top - cells.tallest) - 1
            for (position in above downTo maxOf(0, above - PREFETCHED)) {
                layoutPrefetchRegistry.addPosition(position, maxOf(0, top - cells.top[position] - cells.height[position]))
            }
        }
    }

    /** A keyboard or a remote control: the next picture is not on screen yet. */
    override fun onFocusSearchFailed(
        focused: View, direction: Int, recycler: RecyclerView.Recycler, state: RecyclerView.State
    ): View? {
        val step = when (direction) {
            View.FOCUS_DOWN, View.FOCUS_FORWARD -> height / 2
            View.FOCUS_UP, View.FOCUS_BACKWARD -> -height / 2
            else -> return null
        }
        val list = focused.parent as? RecyclerView ?: return null
        // Its own view may be recycled when it scrolls out: look from where it was.
        val from = android.graphics.Rect(focused.left, focused.top, focused.right, focused.bottom)
        val moved = scrollVerticallyBy(step, recycler, state)
        if (moved == 0) return null
        from.offset(0, -moved)
        return FocusFinder.getInstance().findNextFocusFromRect(list, from, direction)
    }

    override fun onSaveInstanceState(): Parcelable =
        (restored ?: anchor() ?: Anchor(0, 0)).let { anchor ->
            Bundle().apply {
                putInt(KEY_POSITION, anchor.position)
                putInt(KEY_SHIFT, anchor.shift)
            }
        }

    override fun onRestoreInstanceState(state: Parcelable) {
        if (state !is Bundle) return
        restored = Anchor(state.getInt(KEY_POSITION), state.getInt(KEY_SHIFT))
        arrangedWidth = -1
        requestLayout()
    }

    companion object {
        private const val PREFETCHED = 4
        private const val KEY_POSITION = "position"
        private const val KEY_SHIFT = "shift"
    }
}

/** Pictures fade out where they pass under the title, and only there: the edge at the bottom is that of the screen. */
class GalleryRecyclerView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) :
    RecyclerView(context, attrs) {
    override fun getBottomFadingEdgeStrength(): Float = 0f

    // The fade starts at the edge of the view, not below its padding.
    override fun isPaddingOffsetRequired(): Boolean = true

    override fun getTopPaddingOffset(): Int = -paddingTop
}

/** Tells the fast scroller where [layout] is; its own helper only knows lists whose rows are all as high as the first. */
internal class GalleryScrollHelper(private val list: RecyclerView, private val layout: GalleryLayoutManager) :
    FastScroller.ViewHelper {
    override fun addOnPreDrawListener(onPreDraw: Runnable) = list.addItemDecoration(object : RecyclerView.ItemDecoration() {
        override fun onDraw(canvas: android.graphics.Canvas, parent: RecyclerView, state: RecyclerView.State) = onPreDraw.run()
    })

    override fun addOnScrollChangedListener(onScrollChanged: Runnable) =
        list.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) = onScrollChanged.run()
        })

    override fun addOnTouchEventListener(onTouchEvent: Predicate<MotionEvent>) =
        list.addOnItemTouchListener(object : RecyclerView.SimpleOnItemTouchListener() {
            override fun onInterceptTouchEvent(recyclerView: RecyclerView, event: MotionEvent) = onTouchEvent.test(event)

            override fun onTouchEvent(recyclerView: RecyclerView, event: MotionEvent) {
                onTouchEvent.test(event)
            }
        })

    override fun getScrollRange(): Int = layout.range

    override fun getScrollOffset(): Int = layout.offset

    override fun scrollTo(offset: Int) {
        list.stopScroll()
        list.scrollBy(0, offset - layout.offset)
    }

    override fun getPopupText(): CharSequence? =
        (list.adapter as? PopupTextProvider)?.getPopupText(list, layout.firstVisiblePosition)
}
