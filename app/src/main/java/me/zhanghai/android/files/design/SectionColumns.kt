/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.design

import android.os.Parcelable
import android.view.View
import androidx.recyclerview.widget.RecyclerView
import kotlinx.parcelize.Parcelize

/**
 * A short list of sections, each a heading with its card, in [columns] beside each other: on a tablet every section keeps its
 * card, and the next one goes below the shortest column. All rows are laid out at once, so this is for a page of settings and
 * not for files. The cards bring a [margin] on both sides (CardGroups), of which neighbours leave [gap] between them.
 */
class SectionColumns(
    private val columns: Int, private val margin: Int, private val gap: Int, private val isHeading: (position: Int) -> Boolean
) : RecyclerView.LayoutManager() {
    private var offset = 0
    private var total = 0
    private var target = RecyclerView.NO_POSITION

    override fun generateDefaultLayoutParams() =
        RecyclerView.LayoutParams(RecyclerView.LayoutParams.MATCH_PARENT, RecyclerView.LayoutParams.WRAP_CONTENT)

    override fun onLayoutChildren(recycler: RecyclerView.Recycler, state: RecyclerView.State) {
        detachAndScrapAttachedViews(recycler)
        if (state.itemCount == 0) {
            offset = 0
            total = 0
            return
        }
        val shared = 2 * margin - gap
        val column = (width + (columns - 1) * shared) / columns
        val bottoms = IntArray(columns) { paddingTop }
        val tops = IntArray(state.itemCount)
        val lefts = IntArray(state.itemCount)
        val rows = (0 until state.itemCount).map { recycler.getViewForPosition(it) }
        var current = 0
        rows.forEachIndexed { position, view ->
            if (position > 0 && isHeading(position)) current = bottoms.indices.minByOrNull { bottoms[it] }!!
            addView(view)
            measureChildWithMargins(view, width - column, 0)
            val place = if (layoutDirection == View.LAYOUT_DIRECTION_RTL) columns - 1 - current else current
            lefts[position] = place * (column - shared)
            tops[position] = bottoms[current]
            bottoms[current] += getDecoratedMeasuredHeight(view)
        }
        total = bottoms.max() + paddingBottom
        // A third down the page, so the rows before it give it context.
        if (target in tops.indices) offset = tops[target] - height / 3
        target = RecyclerView.NO_POSITION
        offset = offset.coerceIn(0, maxOf(0, total - height))
        rows.forEachIndexed { position, view ->
            val top = tops[position] - offset
            layoutDecoratedWithMargins(view, lefts[position], top, lefts[position] + column, top + getDecoratedMeasuredHeight(view))
        }
    }

    override fun canScrollVertically() = true

    override fun scrollVerticallyBy(dy: Int, recycler: RecyclerView.Recycler, state: RecyclerView.State): Int {
        val moved = dy.coerceIn(-offset, maxOf(0, total - height - offset))
        offset += moved
        offsetChildrenVertical(-moved)
        return moved
    }

    override fun scrollToPosition(position: Int) {
        target = position
        requestLayout()
    }

    override fun computeVerticalScrollOffset(state: RecyclerView.State) = offset

    override fun computeVerticalScrollExtent(state: RecyclerView.State) = minOf(height, total)

    override fun computeVerticalScrollRange(state: RecyclerView.State) = total

    override fun onSaveInstanceState(): Parcelable = SavedOffset(offset)

    override fun onRestoreInstanceState(state: Parcelable?) {
        offset = (state as? SavedOffset)?.offset ?: return
        requestLayout()
    }

    @Parcelize
    private class SavedOffset(val offset: Int) : Parcelable
}
