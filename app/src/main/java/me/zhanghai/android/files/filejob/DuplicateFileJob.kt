/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.filejob

import java.io.IOException
import java8.nio.file.LinkOption
import java8.nio.file.Paths
import me.zhanghai.android.files.analysis.DuplicateSelection
import me.zhanghai.android.files.analysis.ScannedFile
import me.zhanghai.android.files.provider.common.copyTo
import me.zhanghai.android.files.provider.common.delete
import me.zhanghai.android.files.trash.Trash
import me.zhanghai.android.files.trash.TrashEntry

/** A duplicate is always a single regular file. No tree walk, retries or fallback from trash to permanent. */
internal class DuplicateFileJob(
    val selection: DuplicateSelection, val permanent: Set<String>
) : FileJob() {
    val removed = mutableSetOf<String>()
    val entries = mutableListOf<TrashEntry>()
    private val recreate = mutableMapOf<ScannedFile, ScannedFile>()
    var failures = 0
        private set

    override fun run() {
        selection.run { file, keeper, stillSafe ->
            try {
                val path = Paths.get(file.path)
                if (file.path in permanent) {
                    path.delete()
                    recreate[file] = keeper
                } else {
                    if (!Trash.isEnabled || !Trash.canTrash(path)) throw IOException("Trash unavailable")
                    entries += Trash.moveToTrashEntry(path, stillSafe)
                }
                removed += file.path
                true
            } catch (_: IOException) {
                if (stillSafe()) failures++
                false
            } catch (_: SecurityException) {
                if (stillSafe()) failures++
                false
            }
        }
    }

    // Android/media cannot go into the shared trash. Copy back without replacing a new occupant.
    fun recreateCopies(): Int = recreate.count { (file, keeper) ->
        try {
            if (!selection.canRecreate(file, keeper)) return@count false
            Paths.get(keeper.path).copyTo(Paths.get(file.path), LinkOption.NOFOLLOW_LINKS)
            true
        } catch (_: IOException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }
}
