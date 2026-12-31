/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.filejob

import android.os.Build
import android.system.OsConstants
import java.io.IOException
import java.io.InterruptedIOException
import java8.nio.file.FileAlreadyExistsException
import java8.nio.file.Files
import java8.nio.file.Path
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.app.mainExecutor
import me.zhanghai.android.files.editor.image.EditRecipeStore
import me.zhanghai.android.files.editor.image.ImageFileUnits
import me.zhanghai.android.files.filejob.RenameBatch.Move
import me.zhanghai.android.files.filejob.RenameBatch.Plan
import me.zhanghai.android.files.filejob.RenameBatch.Row
import me.zhanghai.android.files.filejob.RenameRoute.Step
import me.zhanghai.android.files.provider.common.FileInUseException
import me.zhanghai.android.files.provider.common.FileSnapshot
import me.zhanghai.android.files.provider.common.InPlaceWriteJournal
import me.zhanghai.android.files.provider.common.PartFileJournal
import me.zhanghai.android.files.provider.common.exactName
import me.zhanghai.android.files.provider.common.replaceJournal
import me.zhanghai.android.files.provider.common.toJournalString
import me.zhanghai.android.files.provider.linux.LinuxCopyMove
import me.zhanghai.android.files.provider.linux.LinuxPath
import me.zhanghai.android.files.provider.linux.media.MediaScanner
import me.zhanghai.android.files.provider.linux.syscall.Syscall
import me.zhanghai.android.files.provider.linux.syscall.SyscallException
import me.zhanghai.android.files.settings.FolderColors
import me.zhanghai.android.files.settings.HiddenFromView
import me.zhanghai.android.files.util.showToast
import me.zhanghai.android.files.util.undisguised
import me.zhanghai.android.files.util.withNameSuffix
import me.zhanghai.android.files.viewer.audio.PlaylistStore
import me.zhanghai.android.files.viewer.text.TextMemory
import org.json.JSONArray

/** Persist the entire route before entering it. A committed record may be forgotten only after
 * inspecting the names on the data volume, including every cycle's spare. */
internal object RenameTransaction {
    const val PREFIX = "rename-batch:"
    private const val ACTIVE = "${PREFIX}active:"
    private const val COMPLETE = "${PREFIX}complete:"

    fun targets(record: String): Set<String> = buildSet {
        for (route in RenameRoute.decode(record)) {
            fun reserve(path: Path) {
                add(path.toJournalString().lowercase())
                val real = route.realFolder
                if (real != null && real != route.folder) add(real.resolve(path.fileName).toJournalString().lowercase())
            }
            route.spare?.let(::reserve)
            for (entry in route.entries) {
                reserve(entry.from)
                reserve(entry.to)
            }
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

    private fun sync(routes: List<RenameRoute>) {
        for (route in routes.distinctBy { it.folder }) {
            val path = route.entries.first().from as LinuxPath
            LinuxCopyMove.syncDirectoryOf(path.toByteString(), requireSync = true)
        }
    }

    private fun checkFolders(routes: List<RenameRoute>) {
        // The link could now point at another, perfectly readable directory.
        for (route in routes.distinctBy { it.folder }) {
            val current = RenameBatch.realFolder(route.folder)
            if (route.realFolder != null && route.realFolder != current) throw FileInUseException(route.folder.toString())
        }
    }

    private fun checkSpares(routes: List<RenameRoute>) {
        checkFolders(routes)
        for (route in routes) {
            val spare = route.spare ?: continue
            if (FileSnapshot.existing(spare) != null) throw FileInUseException(spare.toString())
        }
    }

    private fun checkCancelled() {
        if (Thread.interrupted()) throw InterruptedIOException()
    }

    private fun validate(plan: Plan): List<RenameRoute> {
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
        val occupied = mutableMapOf<Path, Move>()
        val folded = plan.moves.associateBy { it.from.parent to it.from.fileName.toString().uppercase() }
        for ((from, to, before) in plan.moves) {
            checkCancelled()
            if (from !is LinuxPath || to !is LinuxPath || from.parent != to.parent) throw IOException("Not siblings")
            before.check(from)
            ImageFileUnits.requireFolderAvailable(from)
            ImageFileUnits.requireFolderAvailable(to)
            InPlaceWriteJournal.requireAvailable(from)
            InPlaceWriteJournal.requireAvailable(to)

            val target = FileSnapshot.existing(to) ?: continue
            // A different spelling can resolve to the next source on a card, including a
            // one-element cycle when the user changes only the case.
            val owner = sources[to] ?: folded[to.parent to to.fileName.toString().uppercase()]
            if (owner == null || owner.before != target) throw FileAlreadyExistsException(to.toString())
            occupied[to] = owner
        }
        if (occupied.values.distinct().size != occupied.size) throw FileAlreadyExistsException(null)
        return RenameRoute.order(plan.moves, occupied)
    }

    fun execute(plan: Plan): Plan = FolderColors.duringFileOperation {
        val journal = replaceJournal ?: throw IOException("No rename journal")
        val (undo, routes) = ImageFileUnits.withCheckedNames {
            EditRecipeStore.invalidateLookup()
            val routes = validate(plan)
            checkSpares(routes)
            // Refuse an unsupported volume before changing even one name.
            try {
                sync(routes)
            } catch (e: IOException) {
                throw IOException(application.getString(R.string.batch_unsupported), e)
            }
            val body = JSONArray(routes.map { it.encode() }).toString()
            var record = ACTIVE + body
            val completed = mutableListOf<Step>()
            journal.recordRequired(record)
            try {
                for (route in routes) for (step in route.steps) {
                    checkCancelled()
                    val before = step.entry.before!!
                    before.check(step.from)
                    rename(step.from, step.to)
                    completed += step
                    before.check(step.to)
                }
                sync(routes)
                val reverse = plan.moves.map {
                    val current = FileSnapshot.read(it.to)
                    if (!it.before.matches(it.to, current)) throw FileInUseException(null)
                    Move(it.to, it.from, current, it.privateEdit)
                }
                checkCancelled()
                checkSpares(routes)
                journal.updateRequired(record, COMPLETE + body) { record = COMPLETE + body }
                checkSpares(routes)
                journal.forget(record)
                val rows = reverse.filterNot { it.privateEdit }.map { Row(it.from, it.to.fileName.toString()) }
                Plan(rows, reverse, rows.map { it.source }) to routes
            } catch (e: Exception) {
                LinuxCopyMove.duringCleanup {
                    try {
                        if (record.startsWith(COMPLETE)) {
                            journal.updateRequired(record, ACTIVE + body) { record = ACTIVE + body }
                        }
                        checkFolders(routes)
                        undoSteps(completed)
                        finish(journal, record, routes)
                    } catch (failure: Exception) {
                        e.addSuppressed(failure)
                    }
                }
                throw e
            } finally {
                EditRecipeStore.invalidateLookup()
                journal.release(record)
            }
        }
        LinuxCopyMove.duringCleanup { follow(routes) }
        undo
    }

    private fun warn(path: Path) {
        val text = application.getString(R.string.batch_recovered, path.fileName.toString().undisguised(255))
        mainExecutor.execute {
            application.showToast(text)
            FileJobService.notifyRenameRecovery(application, path, text)
        }
    }

    // A name can be taken between the check and the syscall. Never replace, even on retry.
    private fun rescue(file: Path, original: Path) {
        val name = RenameRoute.visibleName(original)
        var number = 2
        while (true) {
            val target = original.resolveSibling(name.withNameSuffix(" (${number++})"))
            try {
                rename(file, target)
                warn(target)
                return
            } catch (_: FileAlreadyExistsException) {
                continue
            }
        }
    }

    private fun undoSteps(steps: List<Step>) {
        for ((entry, from, to) in steps.asReversed()) {
            val current = FileSnapshot.existing(to) ?: continue
            // While alive we also know the exact successful syscalls and can return an
            // in-place edit to its writer. After a restart only durable evidence counts.
            val known = entry.before?.sameIdentity(to, current) ?: entry.owns(to)
            if (!known) {
                rescue(to, entry.from)
                continue
            }
            try {
                rename(to, from)
            } catch (_: FileAlreadyExistsException) {
                rescue(to, entry.from)
            }
        }
    }

    private fun finish(journal: PartFileJournal, record: String, routes: List<RenameRoute>) {
        sync(routes)
        checkSpares(routes)
        journal.forget(record)
    }

    /** At most one hole moves through a chain or a cycle. When a cycle is closed both
     * layouts have the same slots. Compare the actual spellings and contents then. */
    private fun progress(route: RenameRoute, names: Set<Path>, complete: Boolean): Int {
        val steps = route.steps
        val spare = route.spare
        if (spare != null && FileSnapshot.existing(spare) == null) {
            fun matches(original: Boolean) = route.entries.all { entry ->
                val path = if (original) entry.from else entry.to
                path in names && entry.owns(path)
            }
            if (!complete && matches(true)) return 0
            if (matches(false)) return steps.size
            if (complete && matches(true)) return 0
            // No spare and neither complete layout is ours. Leave other people's files alone.
            warn(route.entries.first().from)
            return -1
        }
        val hole = steps.indexOfFirst { FileSnapshot.existing(it.to) == null }
        if (hole >= 0) return hole
        if (spare == null && FileSnapshot.existing(steps.last().from) == null) return steps.size
        // A writer filled the hole. Only a verifiable prefix can be ours.
        if (spare == null && route.entries.all { it.owns(it.from) }) return 0
        var count = if (spare != null) 1 else 0
        while (count < route.entries.size && steps[count].entry.owns(steps[count].to)) ++count
        return count
    }

    fun recover() {
        val journal = replaceJournal ?: return
        journal.recoverRecords(PREFIX) { record ->
            val routes = RenameRoute.decode(record)
            val complete = record.startsWith(COMPLETE)
            val publish = ImageFileUnits.withCheckedNames {
                EditRecipeStore.invalidateLookup()
                try {
                    // A missing mount (or dangling parent link) must never look like an empty folder.
                    checkFolders(routes)
                    val disks = routes.map { it.folder }.distinct().associateWith { parent ->
                        Files.newDirectoryStream(parent).use { it.toSet() }
                    }
                    val confirmed = mutableListOf<RenameRoute>()
                    for (route in routes) {
                        val first = route.entries.first()
                        val spare = route.spare
                        if (first.stamp.isEmpty()) {
                            if (spare != null && FileSnapshot.existing(spare) != null) rescue(spare, first.from)
                            continue
                        }
                        val count = progress(route, disks.getValue(route.folder), complete)
                        if (count < 0) continue
                        if (complete) {
                            // Even COMPLETE can be ahead of the card. Only fill a verified hole.
                            for (step in route.steps.drop(count)) {
                                if (!step.entry.owns(step.from) || FileSnapshot.existing(step.to) != null) break
                                rename(step.from, step.to)
                            }
                            if (route.entries.all { it.owns(it.to) }) confirmed.add(route)
                            else warn(if (FileSnapshot.existing(first.to) != null) first.to else first.from)
                        } else {
                            undoSteps(route.steps.take(count))
                        }
                        if (spare != null && FileSnapshot.existing(spare) != null) rescue(spare, first.from)
                    }
                    finish(journal, record, routes)
                    confirmed
                } finally {
                    EditRecipeStore.invalidateLookup()
                }
            }
            if (publish.isNotEmpty()) follow(publish)
        }
    }

    private fun follow(routes: List<RenameRoute>) {
        val entries = routes.flatMap { it.entries }.filterNot { it.privateEdit }
        val steps = routes.flatMap { it.steps }.filterNot { it.entry.privateEdit }.map { it.from to it.to }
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
