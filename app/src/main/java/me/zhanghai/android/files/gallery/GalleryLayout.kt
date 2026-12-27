/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.gallery

import android.os.Bundle
import android.os.Parcelable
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

    fun addHeader(left: Int, top: Int, width: Int, height: Int) {
        isHeader[filled] = true
        headers += filled
        add(left, top, width, height)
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
 * What the mosaic is made of, in pixels. The pictures reach from edge to edge, a header stands [headerMargin] away from them;
 * [lead] is the height of a row above the first section, or 0.
 */
internal class MosaicMetrics(
    val gap: Int, val headerHeight: Int, val sectionGap: Int, val headerMargin: Int = 0, val lead: Int = 0
)

/**
 * The timeline: per section a header, its first picture large and the others in [columns] beside and below it. Two pictures are
 * a pair of equals, one alone gets the row for itself. The rows below are full: on a phone the last pictures share the width and
 * a single one becomes a banner, on [isWide] screens the pictures spread evenly over the rows.
 */
internal fun mosaicCells(
    sections: List<Int>, columns: Int, width: Int, metrics: MosaicMetrics, isWide: Boolean = columns > 3
): GalleryCells {
    val gap = metrics.gap
    val cells = GalleryCells(sections.sum() + sections.size + if (metrics.lead > 0) 1 else 0)
    val size = (width + gap) / columns - gap

    /** The place [index] of [count] equal ones that fill the width [from] there on. */
    fun row(index: Int, count: Int, top: Int, height: Int, from: Int = 0) {
        val room = width + gap - from
        val left = from + index * room / count
        cells.add(left, top, from + (index + 1) * room / count - gap - left, height)
    }

    /** Two beside each other look the same wherever they stand: 4 to 3. */
    fun pairHeight(places: Int) = ((width + gap) / places - gap) * 3 / 4

    var y = 0
    if (metrics.lead > 0) {
        cells.add(0, 0, width, metrics.lead)
        y = metrics.lead + metrics.sectionGap
    }
    for (count in sections) {
        cells.addHeader(metrics.headerMargin, y, width - 2 * metrics.headerMargin, metrics.headerHeight)
        y += metrics.headerHeight
        when {
            count == 1 && !isWide -> {
                row(0, 1, y, width * 10 / 16)
                y += width * 10 / 16 + gap
            }
            count <= 2 -> {
                // Across a wide screen a pair or a single picture would be higher than the screen.
                val places = if (isWide) (columns / 2).coerceAtLeast(2) else 2
                val height = pairHeight(places)
                for (index in 0..<count) row(index, places, y, height)
                y += height + gap
            }
            else -> {
                val large = 2 * (size + gap) - gap
                cells.add(0, y, 2 * (width + gap) / columns - gap, large)
                val beside = columns - 2
                val besideCount = minOf(count - 1, beside * 2)
                if (isWide) {
                    for (index in 0..<besideCount) row(2 + index % beside, columns, y + index / beside * (size + gap), size)
                } else {
                    // Fewer than fit share both rows beside the large one.
                    val from = 2 * (width + gap) / columns
                    val first = (besideCount + 1) / 2
                    for (index in 0..<first) row(index, first, y, size, from)
                    for (index in 0..<besideCount - first) row(index, besideCount - first, y + size + gap, size, from)
                }
                y += large + gap
                val below = count - 1 - besideCount
                val rows = (below + columns - 1) / columns
                for (row in 0..<rows) {
                    val inRow = if (isWide) (row + 1) * below / rows - row * below / rows else minOf(columns, below - row * columns)
                    // Of a few pictures below a wide section each would become a long strip.
                    val places = if (!isWide || inRow * 2 >= columns) inRow else columns
                    val height = when {
                        isWide || inRow == columns -> size
                        inRow == 1 -> width * 6 / 16
                        inRow == 2 -> pairHeight(2)
                        else -> (width + gap) / inRow - gap
                    }
                    for (index in 0..<inRow) row(index, places, y, height)
                    y += height + gap
                }
            }
        }
        y += metrics.sectionGap - gap
    }
    return cells
}

/**
 * The albums as cards of one size [margin] away from the edges, only the first one is larger: on a phone it takes the whole
 * width, on a wider screen the place of four.
 */
internal fun albumCells(count: Int, columns: Int, listWidth: Int, gap: Int, margin: Int = 0): GalleryCells {
    val cells = GalleryCells(count)
    val width = listWidth - 2 * margin
    fun x(column: Int) = margin + column * (width + gap) / columns
    val size = (width + gap) / columns - gap
    val height = if (columns == 2) size else size * 3 / 4
    val featured = if (columns == 2) width * 9 / 16 else 2 * height + gap
    val beside = columns - 2
    for (index in 0..<count) {
        if (index == 0) {
            cells.add(margin, 0, x(2) - gap - margin, featured)
            continue
        }
        val isBeside = index <= beside * 2
        val place = if (isBeside) index - 1 else index - 1 - beside * 2
        val column = if (isBeside) 2 + place % beside else place % columns
        val top = if (isBeside) place / beside * (height + gap) else featured + gap + place / columns * (height + gap)
        cells.add(x(column), top, x(column + 1) - gap - x(column), height)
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

/** Tells the fast scroller where [layout] is; its own helper only knows lists whose rows are all as high as the first. */
internal class GalleryScrollHelper(private val list: RecyclerView, private val layout: GalleryLayoutManager) :
    FastScroller.ViewHelper {
    override fun addOnPreDrawListener(onPreDraw: Runnable) = list.addItemDecoration(object : RecyclerView.ItemDecoration() {
        override fun onDraw(canvas: android.graphics.Canvas, parent: RecyclerView, state: RecyclerView.State) = onPreDraw.run()
    })

    override fun addOnScrollChangedListener(onScrollChanged: Runnable) =
        list.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                // A layout reports a scroll of 0: that is no reason to show the handle.
                if (dy != 0) onScrollChanged.run()
            }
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
