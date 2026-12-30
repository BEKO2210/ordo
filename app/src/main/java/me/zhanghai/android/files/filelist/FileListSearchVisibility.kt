/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist

import java8.nio.file.Path
import me.zhanghai.android.files.settings.HiddenFromView
import me.zhanghai.android.files.trash.Trash

/** Whether a search should ignore this directory and everything below it. */
fun Path.skipsFileListSearch(showHiddenFiles: Boolean): Boolean {
    val name = fileName?.toString() ?: return false
    if (name == Trash.DIRECTORY_NAME) return true
    if (!showHiddenFiles && name.startsWith(".")) return true
    return !showHiddenFiles && HiddenFromView.contains(this)
}
