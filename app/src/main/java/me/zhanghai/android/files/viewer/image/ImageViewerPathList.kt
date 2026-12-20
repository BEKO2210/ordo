/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.image

import java8.nio.file.Path

/** Inserts [restored] at [indices] (same order, one index per path). Returns the list and the page to show. */
fun mergeRestoredImagePaths(
    current: List<Path>,
    restored: List<Path>,
    indices: List<Int>
): Pair<List<Path>, Int> {
    if (restored.isEmpty()) return current to current.lastIndex.coerceAtLeast(0)
    require(restored.size == indices.size)
    val result = current.toMutableList()
    var firstFocus = -1
    var offset = 0
    for ((path, orig) in restored.zip(indices).sortedBy { it.second }) {
        val at = (orig + offset).coerceIn(0, result.size)
        if (firstFocus < 0) firstFocus = at
        result.add(at, path)
        offset++
    }
    return result to firstFocus.coerceIn(0, result.lastIndex)
}