/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.common

internal object FreshFileAttributes {
    private val active = ThreadLocal<Boolean>()

    val required: Boolean
        get() = active.get() == true

    fun <T> read(action: () -> T): T {
        val previous = active.get()
        active.set(true)
        try {
            return action()
        } finally {
            if (previous == null) active.remove() else active.set(previous)
        }
    }
}
