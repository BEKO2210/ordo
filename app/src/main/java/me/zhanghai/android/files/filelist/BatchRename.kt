/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.filelist

import me.zhanghai.android.files.provider.common.exactName
import me.zhanghai.android.files.util.asFileName

object BatchRename {
    const val NUMBER_PLACEHOLDER = "{n}"

    enum class Mode { NUMBER, EXTENSION, ADD, REPLACE }
    enum class Problem { EMPTY, INVALID, LONG, EXISTS, DUPLICATE, AMBIGUOUS, MIXED_FOLDERS, MIXED_STORAGE }
    data class Suggestion(val name: String, val problem: Problem? = null)

    data class Rule(
        val mode: Mode,
        val text: String,
        val other: String = "",
        val start: Int = 1,
        val digits: Int = 2,
        val front: Boolean = false,
        val matchCase: Boolean = false
    ) {
        fun suggest(old: String, directory: Boolean, index: Int): Suggestion {
            // A leading dot alone does not give a hidden file an empty stem.
            val stem = if (directory) old else old.asFileName().baseName.ifEmpty { old }
            val suffix = old.substring(stem.length)
            val name = when (mode) {
                Mode.NUMBER -> {
                    if (text.isBlank()) return Suggestion(old, Problem.EMPTY)
                    if (start < 0 || digits !in 1..255) return Suggestion(old, Problem.INVALID)
                    val number = (start.toLong() + index).toString().padStart(digits, '0')
                    when {
                        NUMBER_PLACEHOLDER in text -> text.replace(NUMBER_PLACEHOLDER, number)
                        front -> number + text
                        else -> text + number
                    }
                }
                Mode.EXTENSION -> {
                    val extension = text.removePrefix(".")
                    if (directory || text.isEmpty()) return Suggestion(old)
                    if (extension.isBlank() || extension.startsWith('.')) return Suggestion(old, Problem.INVALID)
                    return Suggestion("$stem.$extension")
                }
                Mode.ADD -> text + stem + other
                Mode.REPLACE -> if (text.isEmpty()) stem else stem.replace(text, other, ignoreCase = !matchCase)
            }
            return Suggestion(name + suffix, if (name.isBlank()) Problem.EMPTY else null)
        }
    }

    fun problem(name: String, fat: Boolean): Problem? = when {
        name.isBlank() -> Problem.EMPTY
        name == "." || name == ".." || '/' in name || !exactName(name) -> Problem.INVALID
        name.toByteArray().size > 255 -> Problem.LONG
        fat && (name.last() in ". " || name.any { it < ' ' || it in "\"*:<>?\\|" }) -> Problem.INVALID
        else -> null
    }

    // Only names actually leaving this folder can be reused. Duplicate destinations mark *both* rows.
    fun problems(
        renames: List<Pair<String, String>>, existing: Collection<String>,
        fat: Boolean = false, ignoreCase: Boolean = true, chains: Boolean = true
    ): List<Problem?> {
        fun key(name: String) = if (ignoreCase || fat) name.uppercase() else name
        val released = if (chains) renames.mapNotNullTo(hashSetOf()) { (old, new) ->
            old.takeUnless { old == new }
        } else emptySet()
        val taken = existing.filterNot(released::contains).groupBy(::key)
        val counts = renames.groupingBy { key(it.second) }.eachCount()
        return renames.map { (old, new) ->
            problem(new, fat) ?: when {
                counts.getValue(key(new)) > 1 -> Problem.DUPLICATE
                taken[key(new)].orEmpty().any { it != old } -> Problem.EXISTS
                else -> null
            }
        }
    }

    enum class Conflict { INVALID, EXISTS }

    fun conflict(renames: List<Pair<String, String>>, existingNames: Collection<String>): Conflict? =
        when (problems(renames, existingNames).firstOrNull { it != null }) {
            null -> null
            Problem.EXISTS, Problem.DUPLICATE -> Conflict.EXISTS
            else -> Conflict.INVALID
        }

    /** The original template on providers which only offer individual renames. */
    fun newNames(
        files: List<Pair<String, Boolean>>, pattern: String, start: Int = 1, count: Int = files.size
    ): List<String> {
        val template = pattern.trim().let {
            if (NUMBER_PLACEHOLDER in it) it else "$it $NUMBER_PLACEHOLDER"
        }
        val width = maxOf(2, (start.toLong() + files.size - 1).toString().length)
        return files.take(count).mapIndexed { index, (name, isDirectory) ->
            val number = (start.toLong() + index).toString().padStart(width, '0')
            val extensions = if (isDirectory) "" else name.asFileName().extensions
            val extension = if (extensions.isEmpty()) "" else ".$extensions"
            template.replace(NUMBER_PLACEHOLDER, number) + extension
        }
    }
}
