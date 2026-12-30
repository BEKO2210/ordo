/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer

import android.os.Looper
import androidx.lifecycle.ViewModel
import me.zhanghai.android.files.app.mainExecutor

/** A decoder can still be reading the old ID after a rename. Keep only the names of open items,
 * local to their window or queue, so opening another file at the old name is independent. Main thread only. */
internal class MediaNames<T>(private val moved: MutableMap<T, String>, private val id: (T) -> String) {
    fun current(item: T): String = moved[item] ?: id(item)

    fun follow(items: Sequence<T>, from: String, to: String) {
        for (item in items) {
            val next = Renamed.of(current(item), from, to) as? Renamed.To ?: continue
            if (next.name == id(item)) moved.remove(item) else moved[item] = next.name
        }
    }

    /** A reused path may already address a different file. Never hide a direct hit behind a rename. */
    fun matching(paths: Set<String>): Set<String> {
        if (moved.isEmpty()) return paths
        return paths + moved.filterValues { it in paths }.keys.map(id)
    }

    fun retain(items: Sequence<T>) {
        if (moved.isEmpty()) return
        val kept = items.mapNotNull { item -> moved[item]?.let { item to it } }.toList()
        moved.clear()
        moved.putAll(kept)
    }

    fun forget(ids: Set<String>) {
        moved.keys.removeAll { id(it) in ids }
    }
}

/** The window keeps the same playlist through a rotation. */
internal class MediaWindow : ViewModel() {
    val names = MediaNames<String>(mutableMapOf()) { it }

    companion object {
        /** A main-thread move must precede even a synchronous vault cleanup on the same thread. */
        fun dispatch(action: () -> Unit) {
            if (Looper.myLooper() == Looper.getMainLooper()) action() else mainExecutor.execute(action)
        }
    }
}
