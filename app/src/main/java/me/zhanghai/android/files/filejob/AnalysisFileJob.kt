/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.filejob

import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java8.nio.file.Paths
import me.zhanghai.android.files.storage.VolumeAccess
import me.zhanghai.android.files.R
import me.zhanghai.android.files.analysis.DuplicateSelection
import me.zhanghai.android.files.analysis.ScannedFile
import me.zhanghai.android.files.analysis.StorageAnalysis
import me.zhanghai.android.files.provider.common.delete
import me.zhanghai.android.files.editor.image.ImageFileUnits
import me.zhanghai.android.files.vault.DeletedFiles
import me.zhanghai.android.files.vault.hasVideoThumbnail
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

    private val deletedFiles = DeletedFiles()
    private var recorded = false
    private var undoStarted = false

    // Each result owns its action, including while a newer snackbar is waiting to appear.
    fun claimUndo(): Boolean {
        if (undoStarted || undoCount == 0) return false
        undoStarted = true
        return true
    }

    fun resultShown() {
        if (recorded) runningJobs.deletionReported(id)
    }

    final override fun run() {
        try {
            deletedFiles.use {
                if (Thread.currentThread().isInterrupted) throw InterruptedIOException()
                // Asked once and before anything goes: the checks below hold the locks for file names.
                outgoing.forEach { if (it.path in permanent) writable(Paths.get(it.path)) }
                removeFiles()
            }
        } finally {
            if (removed.size == entries.size) resultShown()
        }
    }

    protected open fun removeFiles() {
        for (file in outgoing) {
            if (file.isEditFile || file.path in copyPaths) continue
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
        val valid = (check as? DuplicateSelection.Check ?: DuplicateSelection.Check { check }).observing {
            if (Thread.currentThread().isInterrupted) throw InterruptedIOException()
            unsafe = !it
        }
        try {
            val path = Paths.get(file.path)
            if (file.path in permanent) {
                if (!recorded) {
                    runningJobs.deleting(id)
                    recorded = true
                }
                val video = !folders && hasVideoThumbnail(path)
                val finalCheck = valid.prepare()
                ImageFileUnits.withCheckedNames {
                    if (!finalCheck()) return false
                    if (folders) {
                        if (!StorageAnalysis.deleteIfStillEmpty(file.path)) throw IOException("Folder not removed")
                    } else VolumeAccess.writablePath(path).delete()
                }
                deletedFiles.deleted(path, video)
            } else {
                if (!Trash.isEnabled || !Trash.canTrash(path)) throw IOException("Trash unavailable")
                entries += Trash.moveToTrashEntry(path, valid).also { deletedFiles.trashed(it) }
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
