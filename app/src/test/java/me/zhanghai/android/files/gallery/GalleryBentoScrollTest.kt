/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.gallery

import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class GalleryBentoScrollTest {
    @Test
    fun scrollingAndRestorationKeepAllIntersectingCellsInAdapterOrder() {
        val list = RecyclerView(RuntimeEnvironment.getApplication())
        val arrange = { width: Int ->
            mosaicCells(listOf(84, 100, 16), 3, width, MosaicMetrics(2, 48, 8)) {
                listOf(0.6f, 1f, 1.6f)[it % 3]
            }
        }
        val cells = arrange(412)
        var layout = GalleryLayoutManager(arrange)
        list.layoutManager = layout
        list.setPadding(0, 24, 0, 32)
        list.adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
            override fun getItemCount() = cells.count
            override fun onCreateViewHolder(parent: ViewGroup, type: Int) = object : RecyclerView.ViewHolder(View(parent.context)) {}
            override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) = Unit
        }
        fun measure() {
            list.measure(View.MeasureSpec.makeMeasureSpec(412, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(600, View.MeasureSpec.EXACTLY))
            list.layout(0, 0, 412, 600)
        }
        measure()
        val helper = GalleryScrollHelper(list, layout)
        val random = Random(23)
        repeat(200) {
            val requested = random.nextInt(0, cells.total + 600)
            helper.scrollTo(requested)
            val offset = requested.coerceAtMost(cells.total + 56 - 600)
            assertEquals(offset, helper.getScrollOffset())
            assertEquals(cells.total + 56, helper.getScrollRange())
            val sticky = cells.headers.getOrNull(cells.sectionAt(offset))
            val expected = (0 until cells.count).filter {
                it == sticky || cells.top[it] < offset - 24 + 600 && cells.top[it] + cells.height[it] > offset - 24
            }
            val attached = (0 until list.childCount).map { list.getChildAdapterPosition(list.getChildAt(it)) }
            assertEquals(expected, attached)
            val first = (0 until cells.count).first { cells.top[it] + cells.height[it] > offset - 24 }
            assertEquals(first, layout.firstVisiblePosition)
        }
        val state = layout.onSaveInstanceState()
        val offset = layout.offset
        layout = GalleryLayoutManager(arrange)
        list.layoutManager = layout
        layout.onRestoreInstanceState(state)
        measure()
        assertEquals(offset, layout.offset)
        assertTrue(list.childCount > 0)
    }
}
