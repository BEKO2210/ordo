/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist

import android.graphics.Rect
import android.view.View
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView

/** A little air between the last folder and the first file of a list in one column. */
class FilesAfterFolders(private val adapter: FileListAdapter, private val gap: Int) : RecyclerView.ItemDecoration() {
    override fun getItemOffsets(outRect: Rect, view: View, parent: RecyclerView, state: RecyclerView.State) {
        val position = parent.getChildAdapterPosition(view)
        if (position < 1 || position >= adapter.itemCount || (parent.layoutManager as GridLayoutManager).spanCount > 1) return
        fun isFolder(index: Int) = adapter.getItem(index).attributes.isDirectory
        if (!isFolder(position) && isFolder(position - 1)) outRect.top = gap
    }
}
