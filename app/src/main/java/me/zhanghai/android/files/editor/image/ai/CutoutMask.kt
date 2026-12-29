/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image.ai

private const val CORE = .5f
private const val INTERIOR = .8f

/** Clean the model plane in place. The same primitive queue serves every pass, including hole filling. */
internal fun cleanCutoutMask(
    mask: FloatArray, width: Int, height: Int, taps: List<Pair<Float, Float>> = emptyList()
) {
    require(width > 0 && height > 0 && mask.size == width * height)
    val queue = IntArray(mask.size)
    val seen = BooleanArray(mask.size)
    val edge = (maxOf(width, height) / 320).coerceIn(2, 6)

    // Eight neighbours keep diagonals connected. A soft fringe must never join two solid islands.
    fun flood(seed: Int, start: Int): Int {
        var end = start
        queue[end++] = seed
        seen[seed] = true
        var head = start
        while (head < end) {
            neighbours(queue[head++], width, height) { i ->
                if (!seen[i] && mask[i] >= CORE) {
                    seen[i] = true
                    queue[end++] = i
                }
            }
        }
        return end
    }

    var end = 0
    if (taps.isEmpty()) {
        var largest = 0
        var seed = -1
        for (i in mask.indices) if (!seen[i] && mask[i] >= CORE) {
            val size = flood(i, 0)
            if (size > largest) {
                largest = size
                seed = i
            }
        }
        seen.fill(false)
        if (seed >= 0) end = flood(seed, 0)
    } else {
        for ((u, v) in taps) {
            // A tap can land on a soft boundary or a pinhole. Snap only within a small neighbourhood.
            val x = (u * width).toInt().coerceIn(0, width - 1)
            val y = (v * height).toInt().coerceIn(0, height - 1)
            var nearest = -1
            var distance = Int.MAX_VALUE
            neighbours(y * width + x, width, height, edge) { i ->
                val dx = i % width - x
                val dy = i / width - y
                val d = dx * dx + dy * dy
                if (d < distance && mask[i] >= CORE) {
                    nearest = i
                    distance = d
                }
            }
            if (nearest >= 0 && !seen[nearest]) end = flood(nearest, end)
        }
    }

    if (end == 0) {
        mask.fill(0f)
        return
    }

    // Follow single-pixel strands even below the core threshold. A broad patch of faint coverage
    // has no ridge and can extend at most 'edge' pixels from the retained foreground.
    var head = 0
    while (head < end) {
        neighbours(queue[head++], width, height) { i ->
            if (!seen[i] && mask[i] >= .20f && mask[i] < CORE && isStrand(mask, i, width)) {
                seen[i] = true
                queue[end++] = i
            }
        }
    }
    head = 0
    repeat(edge) {
        val stop = end
        while (head < stop) {
            neighbours(queue[head++], width, height) { i ->
                if (!seen[i] && mask[i] >= .02f && mask[i] < CORE) {
                    seen[i] = true
                    queue[end++] = i
                }
            }
        }
    }
    for (i in mask.indices) if (!seen[i]) mask[i] = 0f

    closePinholes(mask, width, height, edge, queue, seen)
}

private fun closePinholes(
    mask: FloatArray, width: Int, height: Int, limit: Int, queue: IntArray, seen: BooleanArray
) {
    // Four-connected background is dual to eight-connected foreground. Only tiny, fully enclosed
    // defects take the weakest surrounding coverage. Open notches and long narrow gaps stay open.
    seen.fill(false)
    for (seed in mask.indices) {
        if (seen[seed] || mask[seed] >= INTERIOR) continue
        queue[0] = seed
        seen[seed] = true
        var head = 0
        var end = 1
        var rim = 1f
        var left = width
        var right = 0
        var bottom = 0
        while (head < end) {
            val i = queue[head++]
            val x = i % width
            val y = i / width
            left = minOf(left, x)
            right = maxOf(right, x)
            bottom = maxOf(bottom, y)
            if (x == 0 || y == 0 || x == width - 1 || y == height - 1) rim = 0f
            for (direction in 0..3) {
                val j = when (direction) {
                    0 -> if (x > 0) i - 1 else continue
                    1 -> if (x + 1 < width) i + 1 else continue
                    2 -> if (y > 0) i - width else continue
                    else -> if (y + 1 < height) i + width else continue
                }
                if (mask[j] >= INTERIOR) rim = minOf(rim, mask[j])
                else if (!seen[j]) {
                    seen[j] = true
                    queue[end++] = j
                }
            }
        }
        if (rim > 0f && right - left < limit && bottom - seed / width < limit) {
            for (j in 0 until end) mask[queue[j]] = rim
        }
    }
}

private inline fun neighbours(i: Int, width: Int, height: Int, radius: Int = 1, visit: (Int) -> Unit) {
    val x = i % width
    val y = i / width
    for (row in maxOf(0, y - radius)..minOf(height - 1, y + radius)) {
        for (column in maxOf(0, x - radius)..minOf(width - 1, x + radius)) visit(row * width + column)
    }
}

private fun isStrand(mask: FloatArray, i: Int, width: Int): Boolean {
    val limit = mask[i] * .5f
    return (i % width > 0 && i % width < width - 1 && mask[i - 1] < limit && mask[i + 1] < limit) ||
        (i >= width && i + width < mask.size && mask[i - width] < limit && mask[i + width] < limit)
}
