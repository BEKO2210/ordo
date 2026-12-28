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
    private val bottomThrough = IntArray(count)

    fun add(left: Int, top: Int, width: Int, height: Int) {
        this.left[filled] = left
        this.top[filled] = top
        this.width[filled] = width
        this.height[filled] = height
        bottomThrough[filled] = maxOf(if (filled > 0) bottomThrough[filled - 1] else 0, top + height)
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

    fun firstIntersecting(y: Int): Int {
        var low = 0
        var high = count
        while (low < high) {
            val middle = (low + high) / 2
            if (bottomThrough[middle] > y) high = middle else low = middle + 1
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

internal fun mosaicCells(
    sections: List<Int>, columns: Int, width: Int, metrics: MosaicMetrics, isWide: Boolean = columns > 3,
    aspectRatio: (Int) -> Float = { 0f }
): GalleryCells {
    require(columns >= 2)
    val gap = metrics.gap
    val cells = GalleryCells(sections.sum() + sections.size + if (metrics.lead > 0) 1 else 0)
    val step = (width + gap + columns - 1) / columns
    fun x(column: Int) = column * (width + gap) / columns
    var y = 0
    var image = 0
    if (metrics.lead > 0) {
        cells.add(0, 0, width, metrics.lead)
        y = metrics.lead + metrics.sectionGap
    }
    for (count in sections) {
        cells.addHeader(metrics.headerMargin, y, width - 2 * metrics.headerMargin, metrics.headerHeight)
        y += metrics.headerHeight
        val ratios = FloatArray(count) { aspectRatio(image + it) }
        image += count
        var placed = 0
        var nextLarge = 0
        var largeOnRight = false
        val interval = if (isWide) maxOf(8, columns * 2) else 6
        while (placed < count) {
            if (ratios[placed] > 2.2f) {
                cells.add(0, y, width, step - gap)
                y += step
                placed++
                continue
            }
            val largeColumn = if (largeOnRight) columns - 2 else 0
            val beforeLarge = if (!isWide && largeOnRight) (columns - 1) / 2 else 0
            val featured = placed + beforeLarge >= nextLarge
            val largeIndex = placed + largeColumn
            val rows = if (featured && columns == 3 &&
                ratios.getOrElse(largeIndex) { 0f }.let { it > 0f && it < 1f }) 3
                else if (featured || nextLarge - placed > columns) 2 else 1
            val capacity = columns * rows - if (featured) 2 * rows - 1 else 0
            fun finishRows() {
                // A short final block shares full rows; square tiles keep portraits intact at the day boundary.
                val remaining = count - placed
                val rowCount = (remaining + columns - 1) / columns
                for (row in 0 until rowCount) {
                    val inRow = (row + 1) * remaining / rowCount - row * remaining / rowCount
                    // Across a wide screen a few pictures would be higher than the screen: two columns each at most.
                    val few = isWide && inRow * 2 < columns
                    val height = when {
                        few -> 2 * step - gap
                        inRow == 1 -> (width / ratios[placed].let { if (it > 0f) it.coerceIn(1f, 1.6f) else 4f / 3 }).toInt()
                        else -> (width + gap + inRow - 1) / inRow - gap
                    }
                    for (column in 0 until inRow) {
                        val left = if (few) x(2 * column) else column * (width + gap) / inRow
                        val right = (if (few) x(2 * column + 2) else (column + 1) * (width + gap) / inRow) - gap
                        cells.add(left, y, right - left, height)
                        placed++
                    }
                    y += height + gap
                }
            }
            if (count - placed < capacity) {
                finishRows()
                continue
            }
            val start = placed
            val boxes = IntArray(capacity * 4)
            var largeAt = -1
            val occupied = BooleanArray(columns * rows)
            if (featured) {
                for (row in 0 until rows) for (column in largeColumn until largeColumn + 2) {
                    occupied[row * columns + column] = true
                }
            }
            for (row in 0 until rows) for (column in 0 until columns) {
                val large = featured && row == 0 && column == largeColumn
                if (occupied[row * columns + column] && !large) continue
                val ratio = ratios[placed]
                var across = 1
                var down = 1
                if (large) {
                    across = 2
                    down = rows
                    largeAt = placed
                } else if (ratio > 0f && ratio < 1f && row + 1 < rows &&
                    !occupied[(row + 1) * columns + column]) {
                    down = 2
                } else if (ratio > 1f && column + 1 < columns &&
                    !occupied[row * columns + column + 1]) {
                    across = 2
                }
                for (dy in 0 until down) for (dx in 0 until across) {
                    occupied[(row + dy) * columns + column + dx] = true
                }
                val box = (placed - start) * 4
                boxes[box] = x(column)
                boxes[box + 1] = y + row * step
                boxes[box + 2] = x(column + across) - gap - x(column)
                boxes[box + 3] = down * step - gap
                placed++
            }
            if (count - placed == 1) {
                placed = start
                finishRows()
                continue
            }
            for (index in 0 until placed - start) {
                val box = index * 4
                cells.add(boxes[box], boxes[box + 1], boxes[box + 2], boxes[box + 3])
            }
            if (largeAt >= 0) {
                nextLarge = largeAt + interval
                largeOnRight = !largeOnRight
            }
            y += rows * step
        }
        y += metrics.sectionGap - if (count > 0) gap else 0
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
        get() = cells.firstIntersecting(offset - paddingTop).coerceIn(0, maxOf(0, cells.count - 1))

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
        for (position in cells.firstIntersecting(offset - paddingTop)..<end) {
            if (isShown(position)) show(position, recycler)
        }
        placeHeaders()
    }

    private fun show(position: Int, recycler: RecyclerView.Recycler) {
        if (findViewByPosition(position) != null) return
        val view = recycler.getViewForPosition(position)
        var childIndex = 0
        while (childIndex < childCount && getPosition(getChildAt(childIndex)!!) < position) childIndex++
        addView(view, childIndex)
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
