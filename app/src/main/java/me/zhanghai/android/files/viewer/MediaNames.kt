/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer

import android.os.Looper
import androidx.lifecycle.ViewModel
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor

/** A decoder can still be reading the old ID after a rename. Keep only the names of open items,
 * local to their window or queue, so opening another file at the old name is independent. Main thread only. */
internal class MediaNames<T>(private val moved: MutableMap<T, String?>, private val id: (T) -> String) {
    // A null entry belongs to a decoder whose file was deleted or overwritten.
    fun current(item: T): String? = moved.getOrDefault(item, id(item))

    fun follow(items: Sequence<T>, changes: PathChanges) {
        // The same item can occur more than once, including on both the phone and the TV.
        val updates = items.mapNotNull { item ->
            val old = current(item) ?: return@mapNotNull null
            val next = changes.after(old)
            if (old == next) null else item to next
        }.toList()
        for ((item, next) in updates) {
            if (next == id(item)) moved.remove(item) else moved[item] = next
        }
    }

    /** A reused path may already address a different file. Never hide a direct hit behind a rename. */
    fun matching(paths: Set<String>): Set<String> {
        if (moved.isEmpty()) return paths
        return paths + moved.filterValues { it in paths }.keys.map(id)
    }

    fun retain(items: Sequence<T>) {
        if (moved.isEmpty()) return
        val kept = items.filter { it in moved }.map { it to moved[it] }.toList()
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
        // Players and windows belong on main. Run inline there, before synchronous vault cleanup.
        // A fast withContext can return without queuing a continuation, so image windows record
        // renames and vault matches on the file worker before this hand-off.
        fun dispatch(action: () -> Unit) {
            Dispatchers.Main.immediate.asExecutor().execute(action)
        }

        /** The file job must see the player's last saves before it cleans the stores. */
        fun dispatchAndWait(action: () -> Unit) {
            if (Looper.myLooper() == Looper.getMainLooper()) return action()
            val task = FutureTask(action, Unit)
            dispatch { task.run() }
            task.get(10, TimeUnit.SECONDS)
        }
    }
}
