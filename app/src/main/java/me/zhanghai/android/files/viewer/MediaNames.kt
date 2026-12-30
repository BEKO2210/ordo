/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer

import android.os.Looper
import androidx.lifecycle.ViewModel
import androidx.media3.common.MediaItem
import me.zhanghai.android.files.app.mainExecutor

/** A decoder can still be reading the old ID after a rename. Keep only the names of open items,
 * local to their window or queue, so opening another file at the old name is independent. Main thread only. */
internal class MediaNames {
    private val moved = mutableMapOf<String, String>()

    fun current(id: String): String = moved[id] ?: id

    fun follow(ids: Sequence<String>, from: String, to: String) {
        for (id in ids.distinct()) {
            val next = Renamed.of(current(id), from, to) as? Renamed.To ?: continue
            if (next.name == id) moved.remove(id) else moved[id] = next.name
        }
    }

    fun matching(paths: Set<String>): Set<String> {
        if (moved.isEmpty()) return paths
        return (paths - moved.keys) + moved.filterValues { it in paths }.keys
    }

    fun retain(items: List<MediaItem>) {
        if (moved.isNotEmpty()) moved.keys.retainAll(items.mapTo(hashSetOf()) { it.mediaId })
    }

    fun forget(ids: Set<String>) {
        moved.keys.removeAll(ids)
    }
}

/** The window keeps the same playlist through a rotation. */
internal class MediaWindow : ViewModel() {
    val names = MediaNames()

    companion object {
        /** A main-thread move must precede even a synchronous vault cleanup on the same thread. */
        fun dispatch(action: () -> Unit) {
            if (Looper.myLooper() == Looper.getMainLooper()) action() else mainExecutor.execute(action)
        }
    }
}
