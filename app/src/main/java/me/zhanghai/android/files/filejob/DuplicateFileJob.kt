/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.filejob

import android.os.SystemClock
import android.util.Log
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java8.nio.file.LinkOption
import java8.nio.file.Paths
import java8.nio.file.StandardCopyOption
import java8.nio.file.StandardOpenOption
import me.zhanghai.android.files.R
import me.zhanghai.android.files.analysis.DuplicateSelection
import me.zhanghai.android.files.analysis.ScannedFile
import me.zhanghai.android.files.file.asFileSize
import me.zhanghai.android.files.provider.common.copyTo
import me.zhanghai.android.files.provider.common.moveTo
import me.zhanghai.android.files.provider.common.newInputStream
import me.zhanghai.android.files.provider.common.newOutputStream
import me.zhanghai.android.files.provider.common.withPartFile
import me.zhanghai.android.files.editor.image.ImageFileUnits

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
        selection.run(progress(R.string.duplicate_checking), permanent) { file, keeper, stillSafe ->
            val done = remove(file, stillSafe)
            if (done && file.path in permanent) recreate[file] = keeper
            done
        }
        // An APK or file type page can include unrelated items beside the protected groups.
        super.removeFiles()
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
                val temp = Paths.get(part.path)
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
                    temp.moveTo(Paths.get(file.path), LinkOption.NOFOLLOW_LINKS, StandardCopyOption.ATOMIC_MOVE)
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
