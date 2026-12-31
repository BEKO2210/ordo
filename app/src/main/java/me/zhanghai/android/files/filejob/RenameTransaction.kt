/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.filejob

import android.os.Build
import android.system.OsConstants
import java.io.IOException
import java.io.InterruptedIOException
import java.util.UUID
import java8.nio.file.FileAlreadyExistsException
import java8.nio.file.Path
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.app.mainExecutor
import me.zhanghai.android.files.util.showToast
import me.zhanghai.android.files.editor.image.EditRecipeStore
import me.zhanghai.android.files.editor.image.ImageFileUnits
import me.zhanghai.android.files.filejob.RenameBatch.Move
import me.zhanghai.android.files.filejob.RenameBatch.Plan
import me.zhanghai.android.files.filejob.RenameBatch.Row
import me.zhanghai.android.files.provider.common.FileInUseException
import me.zhanghai.android.files.provider.common.FileSnapshot
import me.zhanghai.android.files.provider.common.InPlaceWriteJournal
import me.zhanghai.android.files.provider.common.PartFileJournal
import me.zhanghai.android.files.provider.common.exactName
import me.zhanghai.android.files.provider.common.replaceJournal
import me.zhanghai.android.files.provider.common.toJournalPath
import me.zhanghai.android.files.provider.common.toJournalString
import me.zhanghai.android.files.provider.linux.LinuxCopyMove
import me.zhanghai.android.files.provider.linux.LinuxPath
import me.zhanghai.android.files.provider.linux.media.MediaScanner
import me.zhanghai.android.files.provider.linux.syscall.Syscall
import me.zhanghai.android.files.provider.linux.syscall.SyscallException
import me.zhanghai.android.files.settings.FolderColors
import me.zhanghai.android.files.settings.HiddenFromView
import me.zhanghai.android.files.util.withNameSuffix
import me.zhanghai.android.files.viewer.audio.PlaylistStore
import me.zhanghai.android.files.viewer.text.TextMemory
import org.json.JSONArray

/**
 * Two barriers, regardless of the number of files. Before the first, every original is at
 * 'from' or 'away'. After it, every original is at 'away' or 'to', even in a cycle.
 * Rollback crosses the same barrier in reverse. No step copies, replaces or unlinks a file.
 */
internal object RenameTransaction {
    const val PREFIX = "rename-batch:"
    private const val STAGING = "${PREFIX}stage:"
    private const val PUBLISHING = "${PREFIX}publish:"
    private const val COMPLETE = "${PREFIX}complete:"

    private data class Entry(
        val from: Path, val away: Path, val to: Path, val identity: String, val privateEdit: Boolean
    ) {
        fun encode() = JSONArray(listOf(from.toJournalString(), away.toJournalString(), to.toJournalString(), identity, privateEdit))
        fun owns(path: Path) = FileSnapshot.existing(path)?.let { stamp(it) == identity } == true

        // An open writer can change the size or time during a rename. That invalidates the plan
        // but must not prevent putting the file back. Only the same inode can leave a public name.
        fun sameFile(current: FileSnapshot) = current.key != null && identity.startsWith("${current.key}:")
    }

    private fun stamp(state: FileSnapshot) = "${state.key}:${state.state}:${state.directory}"

    private fun decode(record: String): List<Entry> {
        val array = JSONArray(record.substringAfter(PREFIX).substringAfter(':'))
        return List(array.length()) {
            val row = array.getJSONArray(it)
            Entry(row.getString(0).toJournalPath(), row.getString(1).toJournalPath(), row.getString(2).toJournalPath(),
                row.getString(3), row.getBoolean(4))
        }
    }

    private fun rename(from: Path, to: Path) {
        if (from !is LinuxPath || to !is LinuxPath || from.parent != to.parent ||
            Build.VERSION.SDK_INT < Build.VERSION_CODES.R) throw IOException("Unsupported batch rename")
        InPlaceWriteJournal.requireAvailable(from)
        InPlaceWriteJournal.requireAvailable(to)
        // The ordinary move may fall back to plain rename on old drivers. An external writer
        // does not hold our lock and can create the target between the last check and rename.
        try {
            Syscall.renameNoReplace(from.toByteString(), to.toByteString())
        } catch (e: SyscallException) {
            if (e.errno == OsConstants.ENOSYS || e.errno == OsConstants.ENOTSUP || e.errno == OsConstants.EINVAL) {
                throw IOException(application.getString(R.string.batch_unsupported), e)
            }
            throw e.toFileSystemException(from.toString(), to.toString())
        }
    }

    private fun sync(entries: List<Entry>) {
        for (entry in entries.distinctBy { it.from.parent }) {
            LinuxCopyMove.syncDirectoryOf((entry.from as LinuxPath).toByteString())
        }
    }

    private fun checkCancelled() {
        if (Thread.interrupted()) throw InterruptedIOException()
    }

    private fun validate(plan: Plan) {
        if (!plan.ready || plan.moves.isEmpty()) throw IOException("No safe rename")
        // Recreate the approved plan, including companions added or removed since the preview.
        val selected = RenameBatch.read(plan.sources)
        if (plan.rule == null) selected.checkUndo(plan)
        else if (selected.preview(plan.rule) != plan) {
            throw FileInUseException(null)
        }
        val sources = plan.moves.associateBy { it.from }
        if (sources.size != plan.moves.size || plan.moves.distinctBy { it.to }.size != sources.size) {
            throw FileAlreadyExistsException(null)
        }
        val folded = plan.moves.associateBy { it.from.parent to it.from.fileName.toString().uppercase() }
        for ((from, to, before) in plan.moves) {
            checkCancelled()
            if (from !is LinuxPath || to !is LinuxPath || from.parent != to.parent) throw IOException("Not siblings")
            before.check(from)
            ImageFileUnits.requireFolderAvailable(from)
            ImageFileUnits.requireFolderAvailable(to)
            InPlaceWriteJournal.requireAvailable(from)
            InPlaceWriteJournal.requireAvailable(to)
            val target = FileSnapshot.existing(to)
            if (target != null && to !in sources) {
                // On SD the new spelling may resolve to another source in the chain.
                val alias = folded[to.parent to to.fileName.toString().uppercase()]
                if (alias?.before != target) throw FileAlreadyExistsException(to.toString())
            }
        }
    }

    fun execute(plan: Plan): Plan = FolderColors.duringFileOperation {
        val journal = replaceJournal ?: throw IOException("No rename journal")
        val entries = plan.moves.map { (from, to, before, privateEdit) ->
            Entry(from, from.resolveSibling(".ordo-rename-${UUID.randomUUID()}"), to, stamp(before), privateEdit)
        }
        val body = JSONArray(entries.map { it.encode() }).toString()
        val undo = ImageFileUnits.withCheckedNames {
            EditRecipeStore.invalidateLookup()
            validate(plan)
            var record = STAGING + body
            journal.recordRequired(record)
            try {
                for ((i, entry) in entries.withIndex()) {
                    checkCancelled()
                    plan.moves[i].before.check(entry.from)
                    rename(entry.from, entry.away)
                }
                sync(entries)
                journal.updateRequired(record, PUBLISHING + body) { record = PUBLISHING + body }
                for (entry in entries) {
                    checkCancelled()
                    if (!entry.owns(entry.away)) throw FileInUseException(null)
                    rename(entry.away, entry.to)
                }
                sync(entries)
                val reverse = entries.map {
                    val current = FileSnapshot.read(it.to)
                    if (stamp(current) != it.identity) throw FileInUseException(null)
                    Move(it.to, it.from, current, it.privateEdit)
                }
                checkCancelled()
                journal.updateRequired(record, COMPLETE + body) { record = COMPLETE + body }
                val rows = reverse.filterNot { it.privateEdit }.map { Row(it.from, it.to.fileName.toString()) }
                Plan(rows, reverse, rows.map { it.source })
            } catch (e: Exception) {
                LinuxCopyMove.duringCleanup {
                    try {
                        rollback(journal, record, entries)
                    } catch (failure: Exception) {
                        journal.release(record)
                        e.addSuppressed(failure)
                    }
                }
                throw e
            } finally {
                EditRecipeStore.invalidateLookup()
            }
        }
        LinuxCopyMove.duringCleanup {
            journal.forget(COMPLETE + body)
            follow(entries.filterNot { it.privateEdit })
        }
        undo
    }

    private fun rollback(journal: PartFileJournal, record: String, entries: List<Entry>) {
        var current = record
        try {
            // An unmounted card hides every temporary name. Retain the record for the next start.
            for (parent in entries.map { it.from.parent!! }.distinct()) FileSnapshot.read(parent)
            if (current.startsWith(COMPLETE)) {
                val publishing = PUBLISHING + record.removePrefix(COMPLETE)
                journal.updateRequired(current, publishing) { current = publishing }
            }
            if (current.startsWith(PUBLISHING)) {
                for (entry in entries) {
                    if (FileSnapshot.existing(entry.away) != null) continue
                    val published = FileSnapshot.existing(entry.to)
                    if (published != null && entry.sameFile(published)) rename(entry.to, entry.away)
                }
                sync(entries)
                val staged = STAGING + current.removePrefix(PUBLISHING)
                journal.updateRequired(current, staged) { current = staged }
            }
            for (entry in entries) {
                val staged = FileSnapshot.existing(entry.away) ?: continue
                // A save-by-replacement between lstat and rename can put a different inode in
                // our random staging slot. Restore that save if its original name is vacant.
                if (!entry.sameFile(staged) && FileSnapshot.existing(entry.from) != null) continue
                var target = entry.from
                var number = 2
                while (true) {
                    try {
                        rename(entry.away, target)
                        break
                    } catch (_: FileAlreadyExistsException) {
                        // An external writer has reclaimed the original name. Keep both files visible.
                        target = entry.from.resolveSibling(entry.from.fileName.toString().withNameSuffix(" (${number++})"))
                    }
                }
            }
            sync(entries)
            journal.forget(current)
        } finally {
            journal.release(current)
        }
    }

    fun recover() {
        val journal = replaceJournal ?: return
        journal.recoverRecords(PREFIX) { record ->
            val entries = decode(record)
            if (record.startsWith(COMPLETE)) {
                journal.forget(record)
                follow(entries.filterNot { it.privateEdit })
            } else ImageFileUnits.withCheckedNames {
                rollback(journal, record, entries)
                EditRecipeStore.invalidateLookup()
            }
        }
    }

    private fun follow(entries: List<Entry>) {
        val steps = entries.map { it.from to it.away } + entries.map { it.away to it.to }
        FolderColors.moveAll(steps)
        HiddenFromView.moveAll(steps)
        TextMemory.moved(entries.associate { it.from to it.to })
        val paths = entries.filter { exactName(it.from) && exactName(it.to) }
            .associate { it.from.toString() to it.to.toString() }
        MediaScanner.scanPaths((paths.keys + paths.values).toList())
        val failures = listOf(PlaylistStore.music(), PlaylistStore.video()).flatMap { it.follow(paths) }
        if (failures.isNotEmpty()) mainExecutor.execute { application.showToast(R.string.music_playlist_failed) }
    }
}
