/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.extract

import java.io.File
import java.io.IOException
import java.util.UUID
import me.zhanghai.android.files.trash.Trash

/** What an "Extract" intent from another app is allowed to open. */
internal enum class ExtractKind { FILE, CONTENT, REJECT }

internal object ExtractOpen {
    fun kind(scheme: String?): ExtractKind = when (scheme) {
        "file" -> ExtractKind.FILE
        "content" -> ExtractKind.CONTENT
        else -> ExtractKind.REJECT
    }

    /**
     * Shared storage only. [Trash.rootOf] is null for app-private paths, `Android/data|obb|media`
     * (any case) and the trash. A raw path is not enough: `..` still matches the storage prefix.
     */
    fun allowsSharedFile(canonicalPath: String): Boolean = Trash.rootOf(canonicalPath) != null

    fun acceptedCanonical(canonicalPath: String, isFile: Boolean): String? =
        canonicalPath.takeIf { isFile && allowsSharedFile(canonicalPath) }

    /**
     * Collapses `.` and `..`. [Trash.rootOf] matches the raw text, so
     * `/storage/emulated/0/Download/../../data/secret.zip` would look shared until this runs.
     * Null when the path is empty or `..` climbs above the root.
     */
    fun collapseDots(path: String?): String? {
        if (path.isNullOrEmpty() || !path.startsWith('/')) return null
        val parts = ArrayDeque<String>()
        for (part in path.split('/')) {
            when (part) {
                "", "." -> Unit
                ".." -> if (parts.isEmpty()) return null else parts.removeAt(parts.lastIndex)
                else -> parts.addLast(part)
            }
        }
        if (parts.isEmpty()) return null
        return "/" + parts.joinToString("/")
    }

    fun acceptedFile(path: String?): String? {
        val collapsed = collapseDots(path) ?: return null
        val file = try {
            File(collapsed).canonicalFile
        } catch (e: IOException) {
            return null
        }
        return acceptedCanonical(file.path, file.isFile)
    }

    /** Shown in the folder picker. Never a path. */
    fun displayName(raw: String?): String {
        val cleaned = raw.orEmpty()
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .filter { it >= ' ' && it != '\u007f' }
            .trim()
            .take(120)
        return cleaned.ifEmpty { "archive" }
    }

    /** One segment, so the cache file cannot leave its directory. */
    fun cacheFileName(displayName: String): String {
        val safe = displayName
            .filter { it.isLetterOrDigit() || it == '.' || it == '-' || it == '_' || it == ' ' }
            .trim()
            .ifEmpty { "archive" }
            .take(80)
        return "${UUID.randomUUID()}-$safe"
    }
}
