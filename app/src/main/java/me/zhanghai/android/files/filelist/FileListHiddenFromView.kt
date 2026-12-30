/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist

import java8.nio.file.Path
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.provider.archive.isArchivePath
import me.zhanghai.android.files.settings.HiddenFromView
import me.zhanghai.android.files.trash.Trash
import me.zhanghai.android.files.vault.VaultProvider

/** Whether hide/unhide actions belong on this screen and path. */
fun Path.supportsHideFromView(isVirtualList: Boolean): Boolean {
    if (isVirtualList) return false
    if (isArchivePath) return false
    if (VaultProvider.isVault(this)) return false
    // Servers and the like have no entry in the list of hidden paths.
    if (HiddenFromView.key(this) == null) return false
    val text = toString()
    val trash = Trash.DIRECTORY_NAME
    if ("/$trash/" in text || text.endsWith("/$trash")) return false
    return true
}

fun FileItem.hiddenFromViewInList(): Boolean = HiddenFromView.contains(path)

/** Rows hidden by dot name or by the user's hide list when hidden files are off. */
fun FileItem.omittedFromFileList(showHiddenFiles: Boolean): Boolean {
    if (!showHiddenFiles && isHidden) return true
    if (!showHiddenFiles && hiddenFromViewInList()) return true
    return false
}

/** Shown pale in the list like dot-hidden files when visible at all. */
fun FileItem.showsFadedInFileList(): Boolean = isHidden || hiddenFromViewInList()

fun List<FileItem>.visibleInFileList(showHiddenFiles: Boolean): List<FileItem> =
    filterNot { it.omittedFromFileList(showHiddenFiles) }
