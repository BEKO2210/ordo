/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.pdf

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF

/**
 * Many boxes on a page, left, top, right and bottom of each in [edges], in groups with one box around each group: a hostile
 * page has 100,000 of them, and a finger or a frame must not go through all. Made on a worker, only looked at afterwards.
 */
internal class PdfBoxes(private val edges: FloatArray) {
    val size = edges.size / 4
    private val groups = FloatArray((size + GROUP - 1) / GROUP * 4)

    init {
        for (group in 0 until groups.size / 4) {
            var (left, top, right, bottom) = listOf(Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE)
            for (i in group * GROUP until minOf((group + 1) * GROUP, size)) if (!isEmpty(i)) {
                left = minOf(left, edges[i * 4])
                top = minOf(top, edges[i * 4 + 1])
                right = maxOf(right, edges[i * 4 + 2])
                bottom = maxOf(bottom, edges[i * 4 + 3])
            }
            groups[group * 4] = left
            groups[group * 4 + 1] = top
            groups[group * 4 + 2] = right
            groups[group * 4 + 3] = bottom
        }
    }

    fun isEmpty(index: Int) = edges[index * 4] >= edges[index * 4 + 2]

    fun centerX(index: Int) = (edges[index * 4] + edges[index * 4 + 2]) / 2

    /** Left, top, right, bottom. */
    fun edges(index: Int) = List(4) { edges[index * 4 + it] }

    operator fun get(index: Int) = edges(index).let { (left, top, right, bottom) -> RectF(left, top, right, bottom) }

    /** The box nearest to a place, where a distance downwards counts [down] times as much; -1 when there is none. */
    fun nearest(x: Float, y: Float, down: Float): Int {
        fun distance(from: FloatArray, i: Int) = maxOf(from[i] - x, x - from[i + 2], 0f) + down * maxOf(from[i + 1] - y, y - from[i + 3], 0f)
        var best = -1
        var least = Float.MAX_VALUE
        for (group in 0 until groups.size / 4) {
            // An empty group is endlessly far away. None in a group is nearer than the box around it.
            if (distance(groups, group * 4) >= least) continue
            for (i in group * GROUP until minOf((group + 1) * GROUP, size)) if (!isEmpty(i)) {
                val distance = distance(edges, i * 4)
                if (distance < least) {
                    least = distance
                    best = i
                }
            }
        }
        return best
    }

    /** The box around those from [from] until [to]; whole groups count as one. */
    fun around(from: Int, to: Int): RectF? {
        var all: RectF? = null
        fun add(of: FloatArray, i: Int) {
            if (of[i] >= of[i + 2]) return
            all = (all ?: RectF(of[i], of[i + 1], of[i + 2], of[i + 3])).apply { union(of[i], of[i + 1], of[i + 2], of[i + 3]) }
        }
        var i = from
        while (i < to) if (i % GROUP == 0 && i + GROUP <= to) {
            add(groups, i / GROUP * 4)
            i += GROUP
        } else add(edges, i++ * 4)
        return all
    }

    /** Draws those from [from] until [to] that [seen] shows of the page, which lies at [page] on the canvas; how many it drew. */
    fun draw(canvas: Canvas, paint: Paint, page: RectF, seen: RectF, from: Int = 0, to: Int = size): Int {
        fun isSeen(of: FloatArray, i: Int) =
            of[i] < seen.right && of[i + 2] > seen.left && of[i + 1] < seen.bottom && of[i + 3] > seen.top
        var drawn = 0
        for (group in from / GROUP..(to - 1) / GROUP) if (from < to && isSeen(groups, group * 4)) {
            for (i in maxOf(from, group * GROUP) until minOf(to, (group + 1) * GROUP)) if (!isEmpty(i) && isSeen(edges, i * 4)) {
                // So many are a haze of marks and not a text that somebody reads.
                if (drawn == MAX_DRAWN) return drawn
                drawn++
                canvas.drawRect(
                    page.left + edges[i * 4] * page.width(), page.top + edges[i * 4 + 1] * page.height(),
                    page.left + edges[i * 4 + 2] * page.width(), page.top + edges[i * 4 + 3] * page.height(), paint
                )
            }
        }
        return drawn
    }

    companion object {
        private const val GROUP = 64
        const val MAX_DRAWN = 5_000

        fun of(boxes: List<RectF>) = PdfBoxes(FloatArray(boxes.size * 4) { boxes[it / 4].run {
            when (it % 4) { 0 -> left; 1 -> top; 2 -> right; else -> bottom }
        } })
    }
}
