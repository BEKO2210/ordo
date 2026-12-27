/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.design

import android.view.View
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.chip.Chip
import me.zhanghai.android.files.R
import me.zhanghai.android.files.filelist.FileSortOptions
import me.zhanghai.android.files.filelist.FileViewType

/** The two chips above the first row: how the folder is sorted and shown. They move with the list. */
class GoldenHeader(private val view: View, private val recyclerView: RecyclerView, onClick: () -> Unit) {
    private val sortChip = view.findViewById<Chip>(R.id.sortChip)
    private val viewChip = view.findViewById<Chip>(R.id.viewChip)

    /** The room the list leaves above its first row. */
    val height: Int

    init {
        sortChip.setOnClickListener { onClick() }
        viewChip.setOnClickListener { onClick() }
        view.isVisible = true
        // Large fonts make the chips taller; the text does not matter for the height.
        val unspecified = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        view.measure(unspecified, unspecified)
        height = view.measuredHeight
        recyclerView.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) = follow()
        })
        recyclerView.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> follow() }
    }

    /** Not over an empty folder. */
    var isShown = true
        set(value) {
            field = value
            follow()
        }

    private fun follow() {
        val first = recyclerView.layoutManager?.findViewByPosition(0)
        view.translationY = when {
            first != null -> (recyclerView.layoutManager!!.getDecoratedTop(first) - recyclerView.paddingTop)
                .coerceAtMost(0).toFloat()
            recyclerView.adapter?.itemCount == 0 -> 0f
            else -> -view.height.toFloat()
        }
        view.visibility = if (!isShown || view.translationY <= -height) View.INVISIBLE else View.VISIBLE
    }

    fun bind(sort: FileSortOptions, type: FileViewType) {
        val context = view.context
        val order = context.getString(
            when (sort.by) {
                FileSortOptions.By.NAME -> R.string.file_list_action_sort_by_name
                FileSortOptions.By.TYPE -> R.string.file_list_action_sort_by_type
                FileSortOptions.By.SIZE -> R.string.file_list_action_sort_by_size
                FileSortOptions.By.LAST_MODIFIED -> R.string.file_list_action_sort_by_last_modified
            }
        )
        sortChip.text = context.getString(R.string.file_list_sort_chip_format, order)
        val ascending = sort.order == FileSortOptions.Order.ASCENDING
        sortChip.setChipIconResource(
            if (ascending) R.drawable.design_ascending_icon_24dp else R.drawable.design_descending_icon_24dp
        )
        sortChip.contentDescription = context.getString(R.string.file_list_sort_title) + ": " + order +
            if (ascending) ", " + context.getString(R.string.file_list_action_sort_order_ascending) else ""
        viewChip.text = context.getString(
            R.string.file_list_view_chip_format,
            context.getString(if (type.isGrid) R.string.file_list_action_view_grid else R.string.file_list_action_view_list)
        )
        viewChip.setChipIconResource(
            if (type.isGrid) R.drawable.design_grid_icon_24dp else R.drawable.design_list_icon_24dp
        )
        viewChip.contentDescription = viewChip.text
    }
}
