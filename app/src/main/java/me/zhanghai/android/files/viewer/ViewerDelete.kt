/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer

import android.content.Context
import androidx.appcompat.app.AlertDialog
import androidx.media3.common.C
import androidx.media3.common.Player
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.net.URI
import java8.nio.file.Path
import java8.nio.file.Paths
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import me.zhanghai.android.files.R
import me.zhanghai.android.files.provider.common.delete
import me.zhanghai.android.files.storage.VolumeAccess
import me.zhanghai.android.files.trash.DeleteOffer
import me.zhanghai.android.files.trash.Trash
import me.zhanghai.android.files.vault.VaultProvider
import me.zhanghai.android.files.vault.DeletedFiles
import me.zhanghai.android.files.vault.hasVideoThumbnail

/** The file behind a player's item that the file list can show; null for another app's file and one in the vault. */
internal fun ownPath(mediaId: String?): Path? = pathOf(mediaId)?.takeUnless { VaultProvider.isVault(it) }

private fun pathOf(mediaId: String?): Path? =
    mediaId?.takeIf { !it.startsWith("content:") }
        ?.let { runCatching { Paths.get(URI.create(it)) }.getOrNull() }

/**
 * A player's item as a file it may delete: one of Ordo's own paths on a writable file system. Null for a content://
 * item of another app or the Tresor, a stream without a path, and a read-only file system (an archive).
 */
internal fun deletablePath(mediaId: String?): Path? =
    pathOf(mediaId)?.takeIf { !it.fileSystem.isReadOnly }

/**
 * The file list's delete question (ConfirmDeleteFilesDialogFragment) for the one file a viewer shows: "Move to trash"
 * and, unless switched off in the settings, "Delete permanently" when it can go to the trash, else only the permanent
 * delete.
 */
internal fun confirmDeleteDialog(
    context: Context,
    path: Path,
    theme: Int = 0,
    onDelete: (permanently: Boolean) -> Unit
): AlertDialog {
    val name = path.fileName.toString()
    val builder = MaterialAlertDialogBuilder(context, theme).setNegativeButton(android.R.string.cancel, null)
    val offer = Trash.deleteOffer(listOf(path))
    if (offer != DeleteOffer.PERMANENT) {
        builder.setMessage(context.getString(R.string.trash_move_message_one_format, name))
            .setPositiveButton(R.string.trash_move_action) { _, _ -> onDelete(false) }
        if (offer == DeleteOffer.TRASH_OR_PERMANENT) {
            builder.setNeutralButton(R.string.trash_delete_permanently_action) { _, _ -> onDelete(true) }
        }
    } else {
        var message = context.getString(R.string.file_delete_message_file_format, name)
        if (Trash.isEnabled) message += "\n\n" + context.getString(R.string.trash_not_supported_message)
        builder.setMessage(message).setPositiveButton(android.R.string.ok) { _, _ -> onDelete(true) }
    }
    return builder.create()
}

/**
 * After a failed move to the trash: why, and "Delete permanently" as the way out. Shown whatever the setting says: it
 * may hide the choice up front, but a file that can't reach the trash (full volume) must stay deletable.
 */
internal fun trashFailedDialog(
    context: Context,
    path: Path,
    error: String,
    onDeletePermanently: () -> Unit
): AlertDialog =
    MaterialAlertDialogBuilder(context)
        .setTitle(R.string.file_job_trash_error_title)
        .setMessage(
            context.getString(R.string.file_job_delete_error_message_format, path.fileName.toString(), error)
        )
        .setPositiveButton(R.string.trash_delete_permanently_action) { _, _ -> onDeletePermanently() }
        .setNegativeButton(android.R.string.cancel, null)
        .create()

/** Off the main thread, and not cut short by a rotation once it has begun; throws what the file system throws. */
internal suspend fun deleteViewerFile(path: Path, permanently: Boolean) {
    withContext(NonCancellable + Dispatchers.IO) {
        if (permanently) {
            val video = hasVideoThumbnail(path)
            VolumeAccess.awaitWritablePath(path).delete()
            // The player handles its live queue itself, including shuffle and repeat.
            DeletedFiles(fromPlayer = true).use { it.deleted(path, video) }
        } else {
            Trash.moveToTrash(path)
        }
    }
}

internal fun removeDeletedCurrent(player: Player, mediaId: String): Boolean {
    val wasCurrent = player.currentMediaItem?.mediaId == mediaId
    var next = player.nextMediaItemIndex
    val visited = mutableSetOf<Int>()
    while (next != C.INDEX_UNSET && player.getMediaItemAt(next).mediaId == mediaId && visited.add(next)) {
        next = player.currentTimeline.getNextWindowIndex(
            next, if (player.repeatMode == Player.REPEAT_MODE_ONE) Player.REPEAT_MODE_OFF else player.repeatMode,
            player.shuffleModeEnabled
        )
    }
    if (next in visited) next = C.INDEX_UNSET
    // With repeat-one, removing the current item alone can return to the first item.
    if (wasCurrent && next != C.INDEX_UNSET) player.seekToDefaultPosition(next)
    for (index in player.mediaItemCount - 1 downTo 0) {
        if (player.getMediaItemAt(index).mediaId == mediaId) player.removeMediaItem(index)
    }
    return player.mediaItemCount > 0 && (!wasCurrent || next != C.INDEX_UNSET)
}
