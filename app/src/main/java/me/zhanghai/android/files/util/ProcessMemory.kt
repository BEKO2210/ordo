/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.util

import java.util.UUID

/**
 * Values too large for an intent or a saved state: Android ends the app when those pass about 1 MB, which a few
 * thousand paths do. The parcel only carries the token. After the process is gone the token leads nowhere.
 */
object ProcessMemory {
    /** What fits several times over; more goes through [put]. */
    const val MAX_PARCELED_FILES = 200

    private const val MAX_VALUES = 16

    // Oldest first; a value nobody asks for any more is dropped once enough newer ones came.
    private val values = LinkedHashMap<String, Any>()

    @Synchronized
    fun put(value: Any): String {
        // One value keeps one token, however often its state is saved.
        val token = values.entries.find { it.value === value }?.key ?: UUID.randomUUID().toString()
        values.remove(token)
        values[token] = value
        if (values.size > MAX_VALUES) {
            values.remove(values.keys.first())
        }
        return token
    }

    @Synchronized
    fun get(token: String): Any? = values[token]
}
