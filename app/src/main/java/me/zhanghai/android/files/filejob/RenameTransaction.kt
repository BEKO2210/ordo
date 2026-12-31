/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.filejob

import android.os.Build
import android.system.OsConstants
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java8.nio.file.DirectoryIteratorException
import java8.nio.file.FileAlreadyExistsException
import java8.nio.file.Files
import java8.nio.file.NoSuchFileException
import java8.nio.file.NotDirectoryException
import java8.nio.file.Path
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.app.mainExecutor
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

    /** The same reservation protects rollback, later replacement jobs and vault moves. */
    class Targets(routes: List<RenameRoute>) {
        private val names = hashSetOf<String>()
        private val folders = hashSetOf<String>()

        init {
            for (route in routes) {
                fun reserve(path: Path, folder: Boolean) {
                    fun add(name: Path) {
                        val key = name.toJournalString().uppercase()
                        names += key
                        if (folder) {
                            folders += key
                            // Children with undecodable bytes are recorded as file URIs.
                            folders += name.toUri().toString().trimEnd('/').uppercase()
                        }
                    }
                    add(path)
                    val real = route.realFolder
                    if (real != null && real != route.folder) add(real.resolve(path.fileName))
                }
                route.spare?.let { reserve(it, route.entries.first().directory) }
                for (entry in route.entries) {
                    reserve(entry.from, entry.directory)
                    reserve(entry.to, entry.directory)
                }
            }
        }

        fun reserved(path: Path) = path.toJournalString().uppercase() in names

        operator fun contains(path: String): Boolean {
            val name = path.uppercase()
            if (name in names || name in folders) return true
            if (folders.isEmpty()) return false
            var end = name.lastIndexOf('/')
            while (end > 0) {
                if (name.substring(0, end) in folders) return true
                end = name.lastIndexOf('/', end - 1)
            }
            return false
        }

        fun overlaps(other: Targets) = names.any { it in other } || other.names.any { it in this }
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
            val targets = Targets(routes)
            val completed = mutableMapOf<RenameRoute, Int>()
            val folders = routes.distinctBy { it.folder }
            try {
                // Reserve one file per parent under the same directory sync as the intent.
                // An empty ticket cannot authorize recovery if this sync fails.
                journal.recordRequired(record) {
                    for (route in folders) {
                        if (!route.ticketFile()!!.createNewFile()) throw IOException("Cannot reserve rename")
                    }
                }
            } catch (failure: Exception) {
                try {
                    for (route in folders) route.removeTicket()
                } catch (e: IOException) {
                    failure.addSuppressed(e)
                }
                // recordRequired also attaches a failed removal of the unsynced intent.
                if (failure.suppressed.isNotEmpty()) warnCleanup(routes)
                throw failure
            }
            try {
                for (route in folders) route.ticketFile()!!.outputStream().use {
                    it.write(1)
                    it.fd.sync()
                }
                for (route in routes) for ((index, step) in route.steps.withIndex()) {
                    checkCancelled()
                    val before = step.entry.before!!
                    before.check(step.from)
                    rename(step.from, step.to)
                    completed[route] = index + 1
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
                // The data is committed. A failed cleanup must never start another rollback.
                retire(journal, record, routes)
                val rows = reverse.filterNot { it.privateEdit }.map { Row(it.from, it.to.fileName.toString()) }
                Plan(rows, reverse, rows.map { it.source }) to routes
            } catch (e: Exception) {
                LinuxCopyMove.duringCleanup {
                    try {
                        if (record.startsWith(COMPLETE)) {
                            journal.updateRequired(record, ACTIVE + body) { record = ACTIVE + body }
                        }
                        restore(journal, record, routes, targets, completed)
                    } catch (failure: Exception) {
                        warnCleanup(routes)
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

    private fun notify(path: Path, text: String) {
        mainExecutor.execute {
            application.showToast(text)
            FileJobService.notifyRenameRecovery(application, path, text)
        }
    }

    private fun warnCleanup(routes: List<RenameRoute>) =
        notify(routes.first().entries.first().from, application.getString(R.string.batch_cleanup))

    private fun uncertain(entry: RenameRoute.Entry) {
        notify(entry.to, application.getString(R.string.batch_uncertain,
            entry.from.fileName.toString().undisguised(255), entry.to.fileName.toString().undisguised(255)))
    }

    private fun rescue(file: Path, original: Path, targets: Targets) {
        val name = RenameRoute.visibleName(original)
        var number = 2
        while (true) {
            val target = original.resolveSibling(name.withNameSuffix(" (${number++})"))
            if (targets.reserved(target)) continue
            try {
                rename(file, target)
                notify(target, application.getString(R.string.batch_recovered, target.fileName.toString().undisguised(255)))
                return
            } catch (_: FileAlreadyExistsException) {
                continue
            }
        }
    }

    private fun undoSteps(route: RenameRoute, completed: Int?, names: Set<Path>, targets: Targets) {
        // On restart there can be several holes or none. Test each step independently.
        // On a live abort we know exactly which syscalls succeeded.
        val steps = if (completed == null) route.steps else route.steps.take(completed)
        for ((entry, from, to) in steps.asReversed()) {
            val known = try {
                if (completed == null) {
                    if (from == route.spare && FileSnapshot.existing(from) != null) continue
                    if (to == route.spare && FileSnapshot.existing(to) == null) continue
                    if (to != route.spare && entry.from in names && entry.owns(entry.from)) {
                        // Both names can contain the same bytes and time. Neither is ours to move.
                        if (to in names && entry.owns(to)) uncertain(entry)
                        continue
                    }
                }
                val current = FileSnapshot.existing(to)
                current != null && (entry.before?.sameIdentity(to, current) == true || entry.owns(to))
            } catch (e: IOException) {
                if (e is InterruptedIOException) throw e
                false
            }
            if (!known) {
                // Leave public names alone. Any surviving spare is rescued after the loop.
                if (to != route.spare) uncertain(entry)
                continue
            }
            try {
                rename(to, from)
            } catch (_: FileAlreadyExistsException) {
                rescue(to, entry.from, targets)
            }
        }
    }

    private fun RenameRoute.ticketFile() = ticket?.let { File(application.noBackupFilesDir, "rename-$it") }

    private fun RenameRoute.removeTicket() {
        val file = ticketFile() ?: return
        if (!file.delete() && file.parentFile?.list()?.contains(file.name) != false) {
            throw IOException("Cannot retire rename")
        }
    }

    // Read each physical folder once. A missing folder only proves absence if its
    // volume is still readable. An unavailable card must keep its recovery record.
    private fun hasSpare(routes: List<RenameRoute>): Boolean {
        val groups = routes.filter { it.spare != null }.groupBy { it.realFolder ?: it.folder }
        for ((folder, group) in groups) {
            val names = group.mapTo(hashSetOf()) { it.spare!!.fileName }
            try {
                if (Files.newDirectoryStream(folder).use { files -> files.any { it.fileName in names } }) return true
            } catch (e: IOException) {
                if (e !is NoSuchFileException && e !is NotDirectoryException) throw e
                // Older journals have only the path. Only infer known Android mount points.
                val root = group.first().volumeRoot ?: generateSequence(folder) { it.parent }.firstOrNull {
                    it.parent?.toString() in setOf("/storage", "/storage/emulated", "/mnt/media_rw")
                } ?: throw e
                Files.newDirectoryStream(root).use { it.iterator().hasNext() }
            }
        }
        return false
    }

    private fun retire(journal: PartFileJournal, record: String, routes: List<RenameRoute>) {
        try {
            if (hasSpare(routes)) throw IOException("Pending rename")
            for (route in routes.distinctBy { it.folder }) route.removeTicket()
            journal.forget(record)
        } catch (_: DirectoryIteratorException) {
            warnCleanup(routes)
        } catch (_: IOException) {
            warnCleanup(routes)
        }
    }

    private fun restore(
        journal: PartFileJournal, record: String, routes: List<RenameRoute>, targets: Targets,
        completed: Map<RenameRoute, Int>? = null
    ) {
        val complete = record.startsWith(COMPLETE)
        var pending = false
        for ((folder, group) in routes.groupBy { it.folder }) {
            try {
                val ticket = group.first().ticketFile()
                val finished = complete || ticket?.length() == 0L
                if (finished && !hasSpare(group)) continue
                val active = !finished && ticket != null
                checkFolders(group)
                val names = if (active && completed == null) {
                    Files.newDirectoryStream(folder).use { it.toSet() }
                } else emptySet()
                for (route in group.asReversed()) {
                    val spare = route.spare
                    val first = route.entries.first()
                    if (!complete && ticket == null) {
                        // Old records cannot distinguish a failed cleanup from an active job.
                        route.entries.forEach(::uncertain)
                    } else if (active) {
                        undoSteps(route, completed?.getOrDefault(route, 0), names, targets)
                    }
                    // COMPLETE never authorizes a new move from a public name.
                    if (spare != null && FileSnapshot.existing(spare) != null) {
                        if (complete && first.owns(spare) && FileSnapshot.existing(first.to) == null) {
                            rename(spare, first.to)
                        } else rescue(spare, first.from, targets)
                    }
                }
                checkSpares(group)
                try {
                    sync(group)
                } finally {
                    // Revoke permission before cleanup. Truncating the existing file needs
                    // no new journal space and survives a failed unlink or journal rewrite.
                    if (ticket != null && active) {
                        ticket.outputStream().use { it.fd.sync() }
                    }
                }
            } catch (_: Exception) {
                pending = true
            }
        }
        if (pending) warnCleanup(routes) else retire(journal, record, routes)
    }

    fun recover() {
        val journal = replaceJournal ?: return
        journal.recoverRecords(PREFIX) { record ->
            val routes = RenameRoute.decode(record)
            ImageFileUnits.withCheckedNames {
                EditRecipeStore.invalidateLookup()
                try {
                    restore(journal, record, routes, Targets(routes))
                } finally {
                    EditRecipeStore.invalidateLookup()
                }
            }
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
