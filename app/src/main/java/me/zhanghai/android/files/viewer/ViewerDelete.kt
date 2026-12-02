/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer

import android.content.Context
import androidx.appcompat.app.AlertDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.net.URI
import java8.nio.file.Path
import java8.nio.file.Paths
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import me.zhanghai.android.files.R
import me.zhanghai.android.files.provider.common.delete
import me.zhanghai.android.files.trash.Trash

/** Whether the delete question offers the trash; otherwise only the permanent delete, as in the file list. */
internal fun offersTrash(trashEnabled: Boolean, canTrash: Boolean): Boolean = trashEnabled && canTrash

/**
 * A player's item as a file it may delete: one of Ordo's own paths on a writable file system. Null for a content://
 * item of another app or the Tresor, a stream without a path, and a read-only file system (an archive).
 */
internal fun deletablePath(mediaId: String?): Path? =
    mediaId?.takeIf { !it.startsWith("content:") }
        ?.let { runCatching { Paths.get(URI.create(it)) }.getOrNull() }
        ?.takeIf { !it.fileSystem.isReadOnly }

/**
 * The file list's delete question (ConfirmDeleteFilesDialogFragment) for the one file a viewer shows: "Move to trash"
 * and "Delete permanently" when it can go to the trash, else only the permanent delete.
 */
internal fun confirmDeleteDialog(
    context: Context,
    path: Path,
    theme: Int = 0,
    onDelete: (permanently: Boolean) -> Unit
): AlertDialog {
    val name = path.fileName.toString()
    val builder = MaterialAlertDialogBuilder(context, theme).setNegativeButton(android.R.string.cancel, null)
    if (offersTrash(Trash.isEnabled, Trash.canTrash(path))) {
        builder.setMessage(context.getString(R.string.trash_move_message_one_format, name))
            .setPositiveButton(R.string.trash_move_action) { _, _ -> onDelete(false) }
            .setNeutralButton(R.string.trash_delete_permanently_action) { _, _ -> onDelete(true) }
    } else {
        var message = context.getString(R.string.file_delete_message_file_format, name)
        if (Trash.isEnabled) message += "\n\n" + context.getString(R.string.trash_not_supported_message)
        builder.setMessage(message).setPositiveButton(android.R.string.ok) { _, _ -> onDelete(true) }
    }
    return builder.create()
}

/** Off the main thread, and not cut short by a rotation once it has begun; throws what the file system throws. */
internal suspend fun deleteViewerFile(path: Path, permanently: Boolean) {
    withContext(NonCancellable + Dispatchers.IO) {
        if (permanently) path.delete() else Trash.moveToTrash(path)
    }
}
