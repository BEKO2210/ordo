/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.analysis

import android.content.Context
import android.os.storage.StorageManager
import androidx.core.content.getSystemService
import me.zhanghai.android.files.R
import me.zhanghai.android.files.compat.directoryCompat
import me.zhanghai.android.files.compat.getDescriptionCompat
import me.zhanghai.android.files.compat.storageVolumesCompat

internal object DuplicateText {
    fun place(context: Context, root: String, path: String): String {
        val folder = path.substringBeforeLast('/').removePrefix(root).trim('/')
        if (folder.isEmpty()) return context.getSystemService<StorageManager>()?.storageVolumesCompat
            ?.firstOrNull { it.directoryCompat?.path == root }?.getDescriptionCompat(context) ?: root.substringAfterLast('/')
        val parts = folder.split('/')
        val messenger = parts.indexOfFirst { it.equals("WhatsApp", true) || it.equals("Telegram", true) }
        val visible = if (messenger == 0 || messenger == 3 && folder.startsWith("Android/media/", true)) {
            val name = parts[messenger]
            listOf(name) + parts.drop(messenger + 1).dropWhile { it == "Media" }.map { it.removePrefix("$name ") }
        } else parts
        return visible.joinToString(" › ") {
            if (it == "Documents") context.getString(R.string.navigation_standard_directory_documents)
            else AnalysisDashboard.folderLabel(context, it)
        }
    }

    fun list(context: Context, root: String, files: List<ScannedFile>, permanent: Set<String>? = null): String {
        val ordered = if (permanent.isNullOrEmpty()) files else files.sortedBy { it.path !in permanent }
        val names = ordered.take(5).map {
            val name = context.getString(R.string.duplicate_in, it.name, place(context, root, it.path))
            if (permanent == null) name else {
                val destination = if (it.path in permanent) R.string.analysis_permanent else R.string.trash_title
                "$name (${context.getString(destination)})"
            }
        }
        return names.joinToString(", ") + if (files.size > names.size) " +${files.size - names.size}" else ""
    }

    fun question(
        context: Context, selection: DuplicateSelection, permanent: Set<String>? = null,
        outgoing: List<ScannedFile> = selection.outgoing
    ): String =
        context.getString(R.string.duplicate_away, list(context, selection.root, outgoing, permanent)) +
            " · " + context.getString(R.string.duplicate_stays, list(context, selection.root, selection.kept))

    fun result(context: Context, selection: DuplicateSelection, done: Set<String>, failures: Int = 0): String =
        listOfNotNull(
            if (selection.outgoing.size > done.size + failures) context.getString(R.string.duplicate_unsafe) else null,
            if (failures > 0) context.getString(R.string.duplicate_failed) else null,
            if (done.isNotEmpty()) context.getString(
                R.string.duplicate_stays, list(context, selection.root, selection.keptFor(done))
            ) else null
        ).joinToString("\n")
}
