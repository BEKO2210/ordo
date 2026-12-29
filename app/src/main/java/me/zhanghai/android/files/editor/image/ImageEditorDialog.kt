/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image

import android.content.Context
import android.os.Environment
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.File
import me.zhanghai.android.files.R
import me.zhanghai.android.files.backup.STORAGE_ROOT_ALIASES
import me.zhanghai.android.files.navigation.StandardDirectoriesLiveData
import me.zhanghai.android.files.trash.Trash
import me.zhanghai.android.files.util.valueCompat
import me.zhanghai.android.files.viewer.video.VideoLibrary

/** Export and sharing also run outside the editor, where the calling activity keeps its own colours. */
internal fun imageDialog(context: Context) = MaterialAlertDialogBuilder(
    context, if (context is ImageEditorActivity) R.style.ThemeOverlay_Ordo_ImageEditorDialog else 0
)

/** Name the storage root or the folders below it, using the same titles as the file list. */
internal fun savedPicturePlace(context: Context, file: File): String {
    val folder = file.parentFile ?: return ""
    val internal = context.getString(R.string.home_storage_internal)
    val sd = context.getString(R.string.backup_target_sd)
    val primary = Environment.getExternalStorageDirectory().path
    val primaryRoot = (STORAGE_ROOT_ALIASES + primary).firstOrNull { file.path.startsWith("$it/") }
    val root = primaryRoot ?: Trash.rootOf(file.path) ?: return VideoLibrary.folderName(folder.path, internal, sd)
    val volume = if (primaryRoot != null) internal else VideoLibrary.folderName(root, internal, sd)
    if (folder.path == root) return volume
    val parts = folder.path.removePrefix("$root/").split('/').toMutableList()
    StandardDirectoriesLiveData.valueCompat.firstOrNull { it.relativePath == parts.first() }?.let {
        parts[0] = it.getTitle(context)
    }
    if (volume != internal) parts.add(0, volume)
    return parts.joinToString(" › ")
}
