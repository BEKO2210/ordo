/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.analysis

import android.content.pm.PackageManager
import me.zhanghai.android.files.app.packageManager
import me.zhanghai.android.files.apps.AppsViewModel
import me.zhanghai.android.files.compat.longVersionCodeCompat

/** Only an installer superseded in this profile qualifies. Visibility and parse failures mean review. */
internal object InstalledApks {
    @Suppress("DEPRECATION")
    fun check(root: String, apks: List<ScannedFile>, checkActive: () -> Unit): Set<String> {
        val backup = "$root/Download/${AppsViewModel.BACKUP_DIRECTORY_NAME}/"
        return apks.mapNotNullTo(hashSetOf()) { file ->
            checkActive()
            if (file.inSharedMedia || file.path.startsWith(backup, true)) return@mapNotNullTo null
            try {
                val archive = packageManager.getPackageArchiveInfo(file.path, 0) ?: return@mapNotNullTo null
                val installed = packageManager.getPackageInfo(archive.packageName, 0)
                file.path.takeIf { installed.longVersionCodeCompat >= archive.longVersionCodeCompat }
            } catch (_: PackageManager.NameNotFoundException) {
                null
            } catch (_: RuntimeException) {
                null
            }
        }
    }
}
