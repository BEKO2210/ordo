/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.settings

/** Paths the user hid from file lists only; bounded, newest refresh on re-add. */
internal class HiddenFromViewMap(private val limit: Int = 5000) {
    private val paths = linkedSetOf<String>()

    fun snapshot(): Set<String> = LinkedHashSet(paths)

    /** All of [paths] or, when they do not all fit, none. */
    fun addAll(paths: Collection<String>): Boolean {
        if (paths.any { !it.startsWith('/') } || paths.count { it !in this.paths } > limit - this.paths.size) return false
        paths.forEach(::add)
        return true
    }

    /** Returns false when the list is full and [path] is not already stored. */
    fun add(path: String): Boolean {
        if (!path.startsWith('/')) return false
        if (path in paths) {
            paths.remove(path)
            paths.add(path)
            return true
        }
        if (paths.size >= limit) return false
        paths.add(path)
        return true
    }

    fun remove(path: String) {
        paths.remove(path)
    }

    fun move(source: String, target: String, descendants: Boolean = true) {
        if (source == target) return
        val moved = paths.filter { it == source || descendants && it.startsWith("$source/") }
        if (descendants) delete(target)
        moved.forEach(paths::remove)
        moved.forEach { add(target + it.removePrefix(source)) }
    }

    fun finishDirectoryMove(source: String, target: String, targetCreated: Boolean) {
        if (targetCreated) move(source, target, descendants = false) else delete(source)
    }

    fun delete(path: String) {
        paths.removeAll { it == path || it.startsWith("$path/") }
    }
}
