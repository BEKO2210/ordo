/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.analysis

import android.content.Context
import android.os.storage.StorageManager
import androidx.core.content.getSystemService
import me.zhanghai.android.files.R
import me.zhanghai.android.files.compat.directoryCompat
import me.zhanghai.android.files.compat.getDescriptionCompat
import me.zhanghai.android.files.compat.storageVolumesCompat
import me.zhanghai.android.files.file.asFileSize
import me.zhanghai.android.files.util.getQuantityString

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
        } else if (folder.startsWith("Android/media/", true)) parts.drop(2) else parts
        return visible.joinToString(" › ") {
            if (it == "Documents") context.getString(R.string.navigation_standard_directory_documents)
            else AnalysisDashboard.folderLabel(context, it)
        }
    }

    fun list(context: Context, root: String, files: List<ScannedFile>, permanent: Set<String>? = null): String {
        val ordered = if (permanent.isNullOrEmpty()) files else files.sortedBy { it.path !in permanent }
        val limit = if (permanent.isNullOrEmpty()) 5 else maxOf(5, ordered.count { it.path in permanent })
        val names = ordered.take(limit).map {
            val name = context.getString(R.string.duplicate_in, it.name, place(context, root, it.path))
            if (permanent == null) name else {
                val destination = if (it.path in permanent) R.string.analysis_permanent else R.string.trash_title
                "$name (${context.getString(destination)})"
            }
        }
        return names.joinToString(", ") + if (files.size > names.size) " +${files.size - names.size}" else ""
    }

    class Row(val label: String, val file: ScannedFile? = null)

    fun title(context: Context, total: Int, permanent: Int, hasOthers: Boolean): String = when {
        hasOthers -> context.getQuantityString(R.plurals.file_delete_message_multiple_files_format, total, total)
        total == 1 -> context.getString(if (permanent == 1) R.string.duplicate_permanent else R.string.duplicate_trash)
        else -> context.getQuantityString(when (permanent) {
            0 -> R.plurals.duplicate_trash_many
            total -> R.plurals.duplicate_permanent_many
            else -> R.plurals.duplicate_mixed
        }, total, total)
    }

    fun rows(
        context: Context, selection: DuplicateSelection, permanent: Set<String>,
        others: List<ScannedFile> = emptyList()
    ): List<Row> = buildList {
        val selected = selection.outgoing.mapTo(hashSetOf()) { it.path }
        val mixed = permanent.isNotEmpty() && permanent.size < selected.size + others.size
        val remove = context.getString(R.string.duplicate_remove)
        fun away(file: ScannedFile): Row {
            if (!mixed && others.isEmpty()) return Row(remove, file)
            val where = if (file.path in permanent) R.string.analysis_permanent else R.string.trash_title
            return Row("$remove · ${context.getString(where)}", file)
        }
        val groups = selection.affected
        for (group in groups.take(3)) {
            group.keeper(selected)?.let { add(Row(context.getString(R.string.duplicate_kept), it)) }
            group.files.filter { it.path in selected }.sortedBy { it.path !in permanent }.forEach { add(away(it)) }
        }
        if (groups.size > 3) {
            val more = groups.size - 3
            add(Row(context.getQuantityString(R.plurals.duplicate_more, more, more)))
            for (group in groups.drop(3)) for (file in group.files) {
                if (file.path in permanent && file.path in selected) add(away(file))
            }
        }
        // Unrelated files on a type page cannot be recreated from a keeper.
        val direct = others.filter { it.path in permanent }
        if (direct.isNotEmpty()) {
            add(Row(context.getQuantityString(R.plurals.analysis_delete_message_format, direct.size, direct.size,
                direct.sumOf { it.size }.asFileSize().formatHumanReadable(context))))
        }
        others.sortedBy { it.path !in permanent }.forEach { add(away(it)) }
        when {
            selected.any { it in permanent } -> add(Row(context.getString(R.string.duplicate_undo_brief)))
            mixed || permanent.isEmpty() -> add(Row(context.getString(R.string.duplicate_space)))
        }
    }

    fun deleted(context: Context, selection: DuplicateSelection, done: Set<String>, permanent: Int): String {
        if (done.size == 1) {
            val kept = selection.keptFor(done).first()
            return context.getString(R.string.duplicate_deleted, kept.name, place(context, selection.root, kept.path))
        }
        return if (permanent in 1 until done.size) {
            context.getQuantityString(R.plurals.duplicate_deleted_mixed, done.size, done.size, permanent)
        } else context.getQuantityString(R.plurals.duplicate_deleted_many, done.size, done.size)
    }

    // The command preview has a separate plain-text summary and a full file list.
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
