/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist

import me.zhanghai.android.files.util.asFileName
import me.zhanghai.android.files.util.isValidNewFileName

object BatchRename {
    enum class Conflict { INVALID, EXISTS }

    // Renames run as separate parallel jobs, so any target that is not a plain name or that already exists
    // in the folder (even as another selected file) would fail halfway or move the file elsewhere.
    fun conflict(renames: List<Pair<String, String>>, existingNames: Collection<String>): Conflict? {
        // By name, as thousands of files against thousands of names would freeze the screen.
        val existing = existingNames.groupBy { it.lowercase() }
        for ((old, new) in renames) {
            if (!new.isValidNewFileName) return Conflict.INVALID
            if (existing[new.lowercase()].orEmpty().any { it != old }) {
                return Conflict.EXISTS
            }
        }
        return null
    }

    const val NUMBER_PLACEHOLDER = "{n}"

    // "Urlaub_{n}" -> Urlaub_01.jpg, Urlaub_02.png …; without {n} the number is appended.
    // [count]: only the names of the first files.
    fun newNames(
        files: List<Pair<String, Boolean>>, pattern: String, start: Int = 1, count: Int = files.size
    ): List<String> {
        val template = pattern.trim().let {
            if (NUMBER_PLACEHOLDER in it) it else "$it $NUMBER_PLACEHOLDER"
        }
        val width = maxOf(2, (start + files.size - 1).toString().length)
        return files.take(count).mapIndexed { index, (name, isDirectory) ->
            val number = (start + index).toString().padStart(width, '0')
            val extensions = if (isDirectory) "" else name.asFileName().extensions
            val extension = if (extensions.isEmpty()) "" else ".$extensions"
            template.replace(NUMBER_PLACEHOLDER, number) + extension
        }
    }
}
