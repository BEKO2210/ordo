/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.home

/**
 * When a file job ends, the recent row has to be read again. While the home screen is watching, that is immediate.
 * A job that ends while it is not (a rotation sits between onStop and onStart, and the screen is not marked
 * hidden) is remembered and read when watching resumes. Coming back from outside the app reloads because the
 * screen was hidden; [markReloaded] drops the memory so that reload is the only one.
 */
internal class RecentReloadGate {
    private var watching = false
    private var needsReload = false

    /** True when the caller should read now. */
    fun onJobFinished(): Boolean {
        if (watching) {
            needsReload = false
            return true
        }
        needsReload = true
        return false
    }

    /**
     * First value: watching changed. Second: a job ended while the screen was not [hidden], so read now.
     * [hidden] is the screen that left for real (HomeFragment sets it only when this is not a rotation).
     */
    fun setWatching(watch: Boolean, hidden: Boolean): Pair<Boolean, Boolean> {
        if (watch == watching) return false to false
        watching = watch
        val read = watch && needsReload && !hidden
        if (read) needsReload = false
        return true to read
    }

    /** An explicit read (pull, or coming back) covers a job that ended while the screen was hidden. */
    fun markReloaded() {
        needsReload = false
    }
}
