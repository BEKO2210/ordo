/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.filejob

import android.os.SystemClock
import android.util.Log
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java8.nio.file.LinkOption
import java8.nio.file.Path
import java8.nio.file.Paths
import java8.nio.file.StandardCopyOption
import java8.nio.file.StandardOpenOption
import me.zhanghai.android.files.storage.VolumeAccess
import me.zhanghai.android.files.R
import me.zhanghai.android.files.analysis.DuplicateSelection
import me.zhanghai.android.files.analysis.ScannedFile
import me.zhanghai.android.files.editor.image.ImageFileUnits
import me.zhanghai.android.files.file.asFileSize
import me.zhanghai.android.files.provider.common.ForeignCopyMove
import me.zhanghai.android.files.provider.common.PartFileJournal
import me.zhanghai.android.files.provider.common.copyTo
import me.zhanghai.android.files.provider.common.delete
import me.zhanghai.android.files.provider.common.moveTo
import me.zhanghai.android.files.provider.common.newInputStream
import me.zhanghai.android.files.provider.common.newOutputStream
import me.zhanghai.android.files.provider.common.notExists
import me.zhanghai.android.files.provider.common.replaceJournal
import me.zhanghai.android.files.provider.common.toJournalString
import me.zhanghai.android.files.provider.common.withPartFile
import me.zhanghai.android.files.provider.linux.LinuxCopyMove
import me.zhanghai.android.files.vault.DeletedFiles
import me.zhanghai.android.files.vault.hasVideoThumbnail

/** A duplicate is always a single regular file. No tree walk, retries or fallback from trash to permanent. */
internal class DuplicateFileJob(
    val selection: DuplicateSelection, permanent: Set<String>, others: List<ScannedFile> = emptyList()
) : AnalysisFileJob(selection.root, selection.outgoing + others, permanent) {
    override val copyPaths = selection.outgoing.mapTo(hashSetOf()) { it.path }

    init {
        val kept = selection.kept.mapTo(hashSetOf()) { it.path }
        require(others.none { it.path in kept || it.path in copyPaths })
    }

    private val recreate = mutableMapOf<ScannedFile, ScannedFile>()
    override val undoCount get() = entries.size + recreate.size

    override fun removeFiles() {
        val report = progress(R.string.duplicate_checking)
        var recorded = false
        try {
            DeletedFiles().use { deleted ->
                fun stage(
                    file: ScannedFile, keeper: ScannedFile, check: DuplicateSelection.Check, digest: String
                ): Boolean {
                    if (!recorded) {
                        runningJobs.deleting(id)
                        recorded = true
                    }
                    try {
                        val path = Paths.get(file.path)
                        val video = hasVideoThumbnail(path)
                        if (!removeAside(VolumeAccess.writablePath(path), file, keeper, check, digest, report)) return false
                        deleted.deleted(path, video)
                        removed += file.path
                        recreate[file] = keeper
                        return true
                    } catch (e: IOException) {
                        if (e is InterruptedIOException && e.isJobCancel()) throw e
                        failed[file.path] = e.userMessageRes() ?: R.string.file_job_delete_error_title
                    } catch (_: SecurityException) {
                        failed[file.path] = R.string.file_job_reason_access
                    }
                    return false
                }
                selection.run(report, permanent, ::stage) { file, keeper, stillSafe ->
                    val done = remove(file, stillSafe)
                    if (done && file.path in permanent) recreate[file] = keeper
                    done
                }
            }
        } finally {
            if (recorded && recreate.isEmpty()) runningJobs.deletionReported(id)
        }
        // An APK or file type page can include unrelated items beside the protected groups.
        super.removeFiles()
    }

    private fun removeAside(
        path: Path, file: ScannedFile, keeper: ScannedFile, check: DuplicateSelection.Check,
        digest: String, onBytes: (Long) -> Unit
    ): Boolean {
        // The check rejects edits. Never move a recipe that arrived since, even on rollback.
        fun rename(from: Path, to: Path) = ImageFileUnits.withoutRecipes {
            from.moveTo(to, LinkOption.NOFOLLOW_LINKS, StandardCopyOption.ATOMIC_MOVE)
        }
        val aside = ForeignCopyMove.duplicateBackup(path)
        // What the checks read; the same as [path] nearly always, see VolumeAccess.
        val direct = VolumeAccess.directPath(path)
        if (!aside.notExists(LinkOption.NOFOLLOW_LINKS)) return false
        val record = PartFileJournal.replaceRecord(path.toJournalString(), aside.toJournalString())
        val journal = try {
            replaceJournal?.also { it.recordRequired(record) }
        } catch (e: IOException) {
            if (e is InterruptedIOException) throw e
            null
        }
        var moved = false
        try {
            ImageFileUnits.withCheckedNames {
                ImageFileUnits.requireFolderAvailable(direct.toFile())
                if (!check()) return false
                if (journal != null) try {
                    rename(path, aside)
                    moved = true
                } catch (e: IOException) {
                    // A lost reply can mean the rename happened. Only a full card
                    // with the original still in place permits a direct deletion.
                    val free = aside.notExists(LinkOption.NOFOLLOW_LINKS)
                    moved = !free && path.notExists(LinkOption.NOFOLLOW_LINKS)
                    if (!free || e is InterruptedIOException || e.userMessageRes() != R.string.file_job_reason_full) throw e
                }
            }
            val candidate = if (moved) aside else path
            val safe = selection.checkAside(file, VolumeAccess.directPath(candidate).toFile(), keeper, digest, onBytes)
            ImageFileUnits.withCheckedNames {
                ImageFileUnits.requireFolderAvailable(direct.toFile())
                if (moved && !path.notExists(LinkOption.NOFOLLOW_LINKS) || !safe()) return false
                ImageFileUnits.withoutRecipes { candidate.delete() }
                moved = false
            }
            return true
        } finally {
            try {
                if (moved) LinuxCopyMove.duringCleanup {
                    ImageFileUnits.withCheckedNames {
                        rename(aside, path)
                        moved = false
                    }
                }
            } finally {
                if (moved || !aside.notExists(LinkOption.NOFOLLOW_LINKS)) journal?.release(record)
                else journal?.forget(record)
            }
        }
    }

    private fun failedUndo(reason: String): Boolean {
        Log.w("DuplicateFileJob", "Cannot recreate copy: $reason")
        return false
    }

    // Android/media cannot go into the shared trash. Copy back without replacing a new occupant.
    fun recreateCopies(onBytes: (Long) -> Unit = {}, restored: () -> Unit = {}): Int = recreate.count { (file, keeper) ->
        try {
            val source = selection.readKeeper(file, keeper, onBytes)
                ?: return@count failedUndo("keeper unavailable or destination occupied")
            val target = File(file.path)
            withPartFile(target.parentFile!!) { part ->
                val temp = VolumeAccess.writablePath(Paths.get(part.path))
                val mayOpen = selection.publishCheck(file, source, null, onBytes)
                ImageFileUnits.withCheckedNames {
                    if (!mayOpen()) return@count failedUndo("source or destination changed before opening")
                    Paths.get(keeper.path).newInputStream(LinkOption.NOFOLLOW_LINKS)
                }.use { input ->
                    temp.newOutputStream(StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE).use { output ->
                        input.copyTo(output, 0L, null)
                    }
                }
                part.setLastModified(File(keeper.path).lastModified().coerceAtLeast(0))
                // Hash the completed temporary file outside both locks. Neither name is
                // trusted across the gap, even if a replacement has the expected length.
                val copy = selection.readCopy(file, part, onBytes)
                    ?: return@count failedUndo("temporary copy failed verification")
                val mayPublish = selection.publishCheck(file, source, copy, onBytes)
                ImageFileUnits.withCheckedNames {
                    if (!mayPublish()) return@count failedUndo("source, copy or destination changed before rename")
                    temp.moveTo(
                        VolumeAccess.writablePath(Paths.get(file.path)),
                        LinkOption.NOFOLLOW_LINKS, StandardCopyOption.ATOMIC_MOVE
                    )
                }
            }
            restored()
            true
        } catch (e: IOException) {
            if (e is InterruptedIOException && e.isJobCancel()) throw e
            failedUndo("I/O failure (${e.javaClass.simpleName})")
        } catch (_: SecurityException) {
            failedUndo("access denied")
        }
    }
}

/** One cancellable job owns both parts of Undo, even if the initiating screen goes away. */
internal class UndoAnalysisFileJob(private val original: AnalysisFileJob) : RestoreTrashJob(original.entries) {
    private var recreated = 0
    val restoredCount get() = restoredPaths.size + recreated

    override fun run() {
        val report = progress(R.string.restore_notification_title)
        super.run()
        if (original is DuplicateFileJob) original.recreateCopies(report) { recreated++ }
    }
}

// The number of reads depends on which keeper validates. Report actual bytes, including rechecks.
internal fun FileJob.progress(title: Int): (Long) -> Unit {
    var bytes = 0L
    var next = 0L
    fun report(delta: Long) {
        bytes += delta
        val now = SystemClock.elapsedRealtime()
        if (now < next && bytes != delta) return
        next = now + 500
        postNotification(getString(title), bytes.asFileSize().formatHumanReadable(service),
            null, null, 0, 0, indeterminate = true, showCancel = true)
    }
    report(0)
    return ::report
}
