/*
 * Copyright (c) 2020 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.ui

import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListUpdateCallback

class ListDiffer<T>(
    private val updateCallback: ListUpdateCallback,
    private val diffCallback: DiffUtil.ItemCallback<T>
) {
    private var _list: List<T> = emptyList()
    var list: List<T>
        get() = _list
        set(newList) {
            if (newList === _list || newList.isEmpty() && _list.isEmpty()) {
                return
            }
            if (newList.isEmpty()) {
                val oldListSize = _list.size
                _list = emptyList()
                updateCallback.onRemoved(0, oldListSize)
                return
            }
            if (_list.isEmpty()) {
                _list = newList
                updateCallback.onInserted(0, newList.size)
                return
            }
            val oldList = _list
            if (maxOf(oldList.size, newList.size) > LINEAR_SIZE && setLinearly(oldList, newList)) {
                return
            }
            val result = DiffUtil.calculateDiff(object : DiffUtil.Callback() {
                override fun getOldListSize(): Int {
                    return oldList.size
                }

                override fun getNewListSize(): Int {
                    return newList.size
                }

                override fun areItemsTheSame(
                    oldItemPosition: Int,
                    newItemPosition: Int
                ): Boolean {
                    val oldItem: T? = oldList[oldItemPosition]
                    val newItem: T? = newList[newItemPosition]
                    return if (oldItem != null && newItem != null) {
                        diffCallback.areItemsTheSame(oldItem, newItem)
                    } else {
                        oldItem == null && newItem == null
                    }
                }

                override fun areContentsTheSame(
                    oldItemPosition: Int,
                    newItemPosition: Int
                ): Boolean {
                    val oldItem: T? = oldList[oldItemPosition]
                    val newItem: T? = newList[newItemPosition]
                    return if (oldItem != null && newItem != null) {
                        diffCallback.areContentsTheSame(oldItem, newItem)
                    } else if (oldItem == null && newItem == null) {
                        true
                    } else {
                        throw AssertionError()
                    }
                }

                override fun getChangePayload(
                    oldItemPosition: Int,
                    newItemPosition: Int
                ): Any? {
                    val oldItem: T? = oldList[oldItemPosition]
                    val newItem: T? = newList[newItemPosition]
                    return if (oldItem != null && newItem != null) {
                        diffCallback.getChangePayload(oldItem, newItem)
                    } else {
                        throw AssertionError()
                    }
                }
            })
            _list = newList
            result.dispatchUpdatesTo(updateCallback)
        }

    /**
     * For items that only went or only came, as after a delete, a filter or more search results: one walk through both
     * lists. [DiffUtil] needs time that grows with the square of the changes, seconds for thousands of files, and this
     * runs on the main thread. False when the lists differ in another way; nothing has happened then.
     */
    private fun setLinearly(oldList: List<T>, newList: List<T>): Boolean {
        val isRemoval = newList.size < oldList.size
        val longer = if (isRemoval) oldList else newList
        val shorter = if (isRemoval) newList else oldList
        // Positions in the longer list that the shorter one does not have, as start and end of each run.
        val runs = mutableListOf<IntRange>()
        var matched = 0
        for (position in longer.indices) {
            val item = longer[position]
            val other = shorter.getOrNull(matched)
            if (matched < shorter.size && (if (item != null && other != null) {
                    diffCallback.areItemsTheSame(item, other)
                } else {
                    item == null && other == null
                })) {
                ++matched
            } else if (runs.lastOrNull()?.last == position - 1) {
                runs[runs.lastIndex] = runs.last().first..position
            } else {
                runs += position..position
            }
        }
        if (matched < shorter.size) {
            return false
        }
        _list = newList
        if (isRemoval) {
            // From the end, so the positions before stay valid.
            runs.asReversed().forEach { updateCallback.onRemoved(it.first, it.last - it.first + 1) }
        } else {
            runs.forEach { updateCallback.onInserted(it.first, it.last - it.first + 1) }
        }
        val runPositions = runs.iterator()
        var run = if (runPositions.hasNext()) runPositions.next() else IntRange.EMPTY
        matched = 0
        for (position in longer.indices) {
            if (position in run) {
                if (position == run.last && runPositions.hasNext()) run = runPositions.next()
                continue
            }
            val oldItem = oldList[if (isRemoval) position else matched]
            val newItem = newList[if (isRemoval) matched else position]
            if (oldItem != null && newItem != null && !diffCallback.areContentsTheSame(oldItem, newItem)) {
                updateCallback.onChanged(
                    if (isRemoval) matched else position, 1, diffCallback.getChangePayload(oldItem, newItem)
                )
            }
            ++matched
        }
        return true
    }

    companion object {
        // Below this DiffUtil is fast in every case.
        private const val LINEAR_SIZE = 500
    }
}
