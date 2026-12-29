/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.filejob

import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java8.nio.file.Paths
import me.zhanghai.android.files.R
import me.zhanghai.android.files.analysis.DuplicateSelection
import me.zhanghai.android.files.analysis.ScannedFile
import me.zhanghai.android.files.analysis.StorageAnalysis
import me.zhanghai.android.files.provider.common.delete
import me.zhanghai.android.files.provider.linux.LinuxCopyMove
import me.zhanghai.android.files.trash.Trash
import me.zhanghai.android.files.trash.TrashEntry

/** A frozen list of individual scan results. Never descend into a folder or fall back from trash to deletion. */
internal open class AnalysisFileJob(
    val root: String, outgoing: List<ScannedFile>, permanent: Set<String>, val folders: Boolean = false
) : FileJob() {
    val outgoing = outgoing.toList()
    val permanent = permanent.toSet()
    val removed = mutableSetOf<String>()
    val entries = mutableListOf<TrashEntry>()
    val failed = mutableMapOf<String, Int>()
    val failures get() = failed.size
    val skipped get() = outgoing.map { it.path }.toSet() - removed - failed.keys
    open val copyPaths: Set<String> = emptySet()
    open val undoCount get() = entries.size

    var cancelled = false
        private set

    final override fun run() {
        try {
            removeFiles()
        } catch (e: InterruptedIOException) {
            if (e.isJobCancel()) cancelled = true
            throw e
        }
    }

    protected open fun removeFiles() {
        for (file in outgoing) {
            if (file.path in copyPaths) continue
            if (Thread.currentThread().isInterrupted) throw InterruptedIOException()
            val disk = File(file.path)
            fun unchanged(): Boolean {
                if (file.key == null || !DuplicateSelection.inside(root, disk) ||
                    StorageAnalysis.identity(disk, folders) != file.key) return false
                return if (folders) StorageAnalysis.isStillEmpty(file.path)
                else disk.length() == file.size && disk.lastModified() == file.lastModified
            }
            if (unchanged()) remove(file, ::unchanged)
        }
    }

    protected fun remove(file: ScannedFile, check: () -> Boolean): Boolean {
        var unsafe = false
        fun valid(): Boolean {
            if (Thread.currentThread().isInterrupted) throw InterruptedIOException()
            unsafe = !check()
            if (Thread.currentThread().isInterrupted) throw InterruptedIOException()
            return !unsafe
        }
        try {
            val path = Paths.get(file.path)
            if (file.path in permanent) {
                LinuxCopyMove.withNameLock {
                    if (!valid()) return false
                    if (folders) {
                        if (!StorageAnalysis.deleteIfStillEmpty(file.path)) throw IOException("Folder not removed")
                    } else path.delete()
                }
            } else {
                if (!Trash.isEnabled || !Trash.canTrash(path)) throw IOException("Trash unavailable")
                entries += Trash.moveToTrashEntry(path, ::valid)
            }
            removed += file.path
            return true
        } catch (e: IOException) {
            if (e is InterruptedIOException && e.isJobCancel()) throw e
            if (!unsafe) failed[file.path] = e.userMessageRes() ?: if (file.path in permanent) {
                R.string.file_job_delete_error_title
            } else R.string.file_job_trash_error_title
        } catch (_: SecurityException) {
            failed[file.path] = R.string.file_job_reason_access
        }
        return false
    }
}
