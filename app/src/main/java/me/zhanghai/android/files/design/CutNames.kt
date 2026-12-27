/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.design

import android.view.View
import androidx.core.view.children
import androidx.recyclerview.widget.RecyclerView
import me.zhanghai.android.files.R

/** In a row that scrolls sideways a card that only peeks in shows its picture without its words: half a word says nothing. */
fun RecyclerView.hideCutNames() {
    fun update() {
        for (child in children) {
            val seen = (minOf(child.right, width) - maxOf(child.left, 0)) / child.width.coerceAtLeast(1).toFloat()
            val alpha = ((seen - 0.8f) / 0.2f).coerceIn(0f, 1f)
            child.findViewById<View>(R.id.title).alpha = alpha
            child.findViewById<View>(R.id.info).alpha = alpha
        }
    }
    addOnScrollListener(object : RecyclerView.OnScrollListener() {
        override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) = update()
    })
    addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> update() }
}
