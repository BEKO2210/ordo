/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.video.seek

/** One player item, main thread. A delayed JPEG must not replace the preview of a newer tap. */
internal class SnapshotRequests {
    private val pending = mutableSetOf<Long>()
    private val recent = mutableMapOf<Long, Long>()
    private var latest = -1L

    fun start(position: Long, now: Long): Boolean {
        recent.entries.removeAll { now - it.value >= 1000 }
        if (position in recent || !pending.add(position)) return false
        recent[position] = now
        latest = position
        return true
    }

    fun failed(position: Long) {
        pending.remove(position)
        recent.remove(position)
    }

    fun finish(position: Long): Boolean = pending.remove(position) && latest == position
}
