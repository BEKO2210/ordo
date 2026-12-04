/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.settings

import me.zhanghai.android.files.file.FolderColor

/** In insertion order: changing a colour makes that entry the newest. No inheritance. */
internal class FolderColorMap(private val limit: Int = 500) {
    private val colors = linkedMapOf<String, String>()
    companion object {
        fun normalizePath(path: String, externalRoot: String): String {
            val trimmed = path.trimEnd('/').ifEmpty { "/" }
            for (alias in listOf("/sdcard", "/storage/self/primary")) {
                if (trimmed == alias || trimmed.startsWith("$alias/")) return externalRoot + trimmed.removePrefix(alias)
            }
            return trimmed
        }
    }

    fun snapshot(): Map<String, String> = LinkedHashMap(colors)

    fun set(path: String, color: String?) {
        colors.remove(path)
        if (path.startsWith('/') && color != null && FolderColor.fromValue(color) != FolderColor.THEME) {
            colors[path] = color
        }
        while (colors.size > limit) colors.remove(colors.keys.first())
    }

    fun move(source: String, target: String, descendants: Boolean = true) {
        if (source == target) return
        val moved = colors.filterKeys { it == source || descendants && it.startsWith("$source/") }
        if (descendants) delete(target)
        moved.keys.forEach(colors::remove)
        moved.forEach { (path, color) -> set(target + path.removePrefix(source), color) }
    }

    fun delete(path: String) {
        colors.keys.removeAll { it == path || it.startsWith("$path/") }
    }

    fun prune(parent: String, exists: (String) -> Boolean) {
        val prefix = parent.trimEnd('/') + "/"
        colors.keys.filter { it.startsWith(prefix) }.map { prefix + it.removePrefix(prefix).substringBefore('/') }
            .distinct().filterNot(exists).forEach(::delete)
    }
}
