/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.filejob

import android.os.Build
import java.io.IOException
import java.io.InterruptedIOException
import java8.nio.file.FileAlreadyExistsException
import java8.nio.file.Files
import java8.nio.file.LinkOption
import java8.nio.file.Path
import java8.nio.file.Paths
import me.zhanghai.android.files.ai.CommandFiles
import me.zhanghai.android.files.analysis.DuplicateStamp
import me.zhanghai.android.files.editor.image.EditRecipeStore
import me.zhanghai.android.files.editor.image.ImageFileUnits
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.file.guessFromPath
import me.zhanghai.android.files.file.isVideo
import me.zhanghai.android.files.filelist.BatchRename
import me.zhanghai.android.files.filelist.BatchRename.Problem
import me.zhanghai.android.files.filelist.BatchRename.Rule
import me.zhanghai.android.files.provider.common.FileInUseException
import me.zhanghai.android.files.provider.common.FileSnapshot
import me.zhanghai.android.files.provider.common.exactName
import me.zhanghai.android.files.provider.common.readSymbolicLinkByteString
import me.zhanghai.android.files.provider.common.toByteString
import me.zhanghai.android.files.provider.linux.LinuxFileKey
import me.zhanghai.android.files.provider.linux.LinuxPath
import me.zhanghai.android.files.provider.linux.syscall.Syscall
import me.zhanghai.android.files.provider.linux.syscall.SyscallException
import me.zhanghai.android.files.trash.Trash
import me.zhanghai.android.files.viewer.video.subtitles.SubtitleFiles

/** The folder listing includes hidden names, also when the selection came from search or the PDF shelf. */
internal object RenameBatch {
    data class Row(val source: Path, val name: String, val problem: Problem? = null, val companion: Boolean = false) {
        val old get() = source.fileName.toString()
        val changed get() = old != name
    }

    data class Move(val from: Path, val to: Path, val before: FileSnapshot, val privateEdit: Boolean = false)

    data class Plan(
        val rows: List<Row>, val moves: List<Move>, val sources: List<Path>, val rule: Rule? = null
    ) {
        val count = rows.count { it.changed && !it.companion }
        val ready = count > 0 && rows.none { it.problem != null }
    }

    data class Disk(val paths: Set<Path>, val fat: Boolean, val fold: Boolean)
    data class CompanionFile(val path: Path, val suffix: String, val subtitle: Boolean)

    class Selection(
        private val paths: List<Path>, private val disks: Map<Path, Disk>,
        private val attributes: Map<Path, FileSnapshot>,
        private val companions: Map<Path, List<CompanionFile>>,
        private val ambiguous: Set<Path>, private val groupProblem: Problem?
    ) {
        // Called on a worker. No directory listing in the text watcher or while binding a row.
        fun preview(rule: Rule): Plan {
            val rows = mutableListOf<Row>()
            val moves = mutableListOf<Move>()
            fun row(file: Path, name: String, error: Problem?, companion: Boolean) {
                val disk = disks.getValue(file.parent)
                val problem = error ?: BatchRename.problem(name, disk.fat)
                val index = rows.size
                rows += Row(file, name, problem, companion)
                if (problem != null || name == file.fileName.toString()) return
                if (name.equals(Trash.DIRECTORY_NAME, true) || Trash.isSystemTrash(file.resolveSibling(name).toString())) {
                    rows[index] = rows[index].copy(problem = Problem.INVALID)
                    return
                }
                val target = file.resolveSibling(name)
                val before = attributes.getValue(file)
                moves += Move(file, target, before)
            }

            val paired = companions.values.flatten().mapTo(hashSetOf()) { it.path }
            for ((index, path) in paths.filterNot { it in paired }.withIndex()) {
                if (Thread.interrupted()) throw InterruptedIOException()
                val old = path.fileName.toString()
                val suggestion = rule.suggest(old, attributes.getValue(path).directory, index)
                val name = suggestion.name
                val problem = groupProblem ?: if (path in ambiguous) Problem.AMBIGUOUS else suggestion.problem
                row(path, name, problem, false)
                for ((sidecar, suffix, subtitle) in companions[path].orEmpty()) {
                    val stem = name.substringBeforeLast('.', name)
                    val next = when {
                        old == name || subtitle && old.substringBeforeLast('.') == stem -> sidecar.fileName.toString()
                        subtitle -> stem + suffix
                        else -> name + suffix
                    }
                    row(sidecar, next, null, true)
                }
            }

            val leaving = moves.mapTo(hashSetOf()) { it.from }
            for ((parent, entries) in rows.indices.groupBy { rows[it].source.parent }) {
                val disk = disks.getValue(parent)
                val existing = disk.paths.filterNot { it in leaving }.map { it.fileName.toString() }
                val changes = entries.map { rows[it].old to rows[it].name }
                val problems = BatchRename.problems(changes, existing, disk.fat, disk.fold, chains = false)
                for ((offset, index) in entries.withIndex()) {
                    val row = rows[index]
                    if (row.problem == null) rows[index] = row.copy(problem = problems[offset])
                }
            }
            val conflicts = companionConflicts(moves)
            for (i in rows.indices) {
                val row = rows[i]
                if (row.problem == null && row.source in conflicts) rows[i] = row.copy(problem = conflicts[row.source])
            }
            if (rows.none { it.problem != null }) EditRecipeStore.cachingFiles {
                val selected = paths.toHashSet()
                for (move in moves.toList()) if (move.from in selected && exactName(move.from)) {
                    if (privateEdits(move, moves, leaving)) {
                        val index = rows.indexOfFirst { it.source == move.from }
                        rows[index] = rows[index].copy(problem = Problem.EXISTS)
                    }
                }
            }
            return Plan(rows, moves, paths, rule)
        }

        // The inverse carries the exact old byte paths. Reapplying a text rule would lose them.
        fun checkUndo(plan: Plan) {
            val public = plan.moves.filterNot { it.privateEdit }
            val moving = public.mapTo(hashSetOf()) { it.from }
            if (groupProblem != null || ambiguous.isNotEmpty() || companionConflicts(public).isNotEmpty()) throw FileAlreadyExistsException(null)
            val edits = mutableListOf<Move>()
            EditRecipeStore.cachingFiles {
                for (move in public) {
                    val stemChanges = move.from.fileName.toString().substringBeforeLast('.') !=
                        move.to.fileName.toString().substringBeforeLast('.')
                    if (companions[move.from].orEmpty().any { it.path !in moving && (!it.subtitle || stemChanges) }) {
                        throw FileInUseException(null)
                    }
                    if (exactName(move.from) && exactName(move.to) && privateEdits(move, edits, moving)) {
                        throw FileAlreadyExistsException(null)
                    }
                }
            }
            if (edits.toSet() != plan.moves.filter { it.privateEdit }.toSet()) throw FileInUseException(null)
        }

        /** Check the resulting directory as a whole. Even a film with no subtitles may pick up
         * a stranger's .de.srt, or a new stem may make an existing match ambiguous. */
        private fun companionConflicts(moves: List<Move>): Map<Path, Problem> = buildMap {
            for ((parent, group) in moves.groupBy { it.from.parent }) {
                val disk = disks.getValue(parent)
                val changes = group.associate { it.from to it.to }
                // A real U+FFFD must never stand in for undecodable bytes on disk.
                val occupied = disk.paths.filterNotTo(hashSetOf(), changes::containsKey)
                val folded = if (disk.fold) occupied.filter(::exactName).mapTo(hashSetOf()) {
                    it.fileName.toString().uppercase()
                } else emptySet()
                for (move in group) {
                    if (move.before.directory || !ImageFileUnits.isPicture(move.to.fileName.toString())) continue
                    for (suffix in ImageFileUnits.endings) {
                        val target = move.to as LinuxPath
                        val name = target.fileNameByteString!! + suffix.toByteString()
                        if (name.length > 255) continue
                        val edit = target.resolveSibling(name)
                        if (edit in occupied || disk.fold && exactName(edit) && name.toString().uppercase() in folded) {
                            put(move.from, Problem.EXISTS)
                        }
                    }
                }
                if (group.none { isVideoName(it.to.fileName.toString()) }) continue
                val videos = mutableMapOf<String, MutableList<Path>>()
                val subtitles = mutableMapOf<Path, String>()
                for (source in disk.paths) {
                    val name = (changes[source] ?: source).fileName.toString()
                    if (SubtitleFiles.mimeType(name) != null) subtitles[source] = name
                    else if (isVideoName(name)) videos.getOrPut(name.substringBeforeLast('.').lowercase()) { mutableListOf() }.add(source)
                }
                for ((source, name) in subtitles) {
                    val owners = owners(name, videos)
                    for (owner in owners) if (owner in changes &&
                        (owners.size > 1 || companions[owner].orEmpty().none { it.path == source })) {
                        put(owner, Problem.AMBIGUOUS)
                    }
                }
            }
        }
    }

    private fun isVideoName(name: String) = name.substringAfterLast('.', "").lowercase() in
        CommandFiles.KINDS.getValue("video") || MimeType.guessFromPath(name).isVideo

    private fun owners(name: String, videos: Map<String, List<Path>>): List<Path> =
        name.indices.filter { name[it] == '.' }.flatMap { videos[name.take(it).lowercase()].orEmpty() }

    private fun disk(folder: Path): Disk {
        val paths = Files.newDirectoryStream(folder).use { it.toCollection(linkedSetOf()) }
        val type = try { DuplicateStamp.fileSystemType(folder.toFile()) } catch (_: IOException) { "" } catch (_: RuntimeException) { "" }
        // Removable storage is often mounted through FUSE, hiding FAT/exFAT. Android's shared
        // storage provider also rejects FAT punctuation on the emulated volume.
        val fat = type in setOf("vfat", "exfat", "msdos", "fuse", "sdcardfs", "fuseblk") ||
            folder.toString().startsWith("/storage/") || folder.toString().startsWith("/sdcard/")
        return Disk(paths, fat, fat || !DuplicateStamp.reliableType(type))
    }

    fun realFolder(folder: Path): LinuxPath {
        folder as LinuxPath
        return try {
            folder.fileSystem.getPath(Syscall.realpath(folder.toByteString()))
        } catch (e: SyscallException) {
            throw e.toFileSystemException(folder.toString())
        }
    }

    // realpath gives only the endpoint. A link can walk through a selected folder and
    // back out of it, making the entire parent path disappear on the first rename.
    private fun crossesSelection(folder: LinuxPath, selected: Collection<FileSnapshot>): Boolean {
        if (realFolder(folder) == folder) return false
        val keys = selected.mapTo(hashSetOf()) { it.key }
        val names = ArrayDeque(folder.nameByteStrings.toList())
        var current = folder.root!!
        var links = 0
        while (names.isNotEmpty()) {
            val next = current.resolve(names.removeFirst()).normalize()
            val entry = FileSnapshot.read(next)
            if (entry.key in keys) return true
            if (entry.link) {
                if (++links > 40) return true
                val target = folder.fileSystem.getPath(next.readSymbolicLinkByteString())
                if (target.isAbsolute) current = folder.root!!
                names.addAll(0, target.nameByteStrings.toList())
            } else current = next
        }
        return false
    }

    fun read(paths: List<Path>): Selection {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || paths.isEmpty() || paths.any {
                it !is LinuxPath || !it.isAbsolute || it.parent == null || it.normalize() != it ||
                    (0 until it.nameCount).any { i -> it.getName(i).toString().equals(Trash.DIRECTORY_NAME, true) } || Trash.isSystemTrash(it.toString())
            }) throw IOException("Unsupported batch location")
        val disks = paths.map { it.parent!! }.distinct().associateWith(::disk)
        val attributes = paths.associateWith { path ->
            if (path !in disks.getValue(path.parent).paths) throw FileInUseException(path.toString())
            FileSnapshot.read(path)
        }.toMutableMap()
        val companions = mutableMapOf<Path, MutableList<CompanionFile>>()
        val ambiguous = hashSetOf<Path>()
        val selected = paths.toHashSet()
        // Compare the live selection only. Private recipes can be on internal storage.
        val first = attributes.values.first().key as LinuxFileKey
        val foldersOrLinks = attributes.values.any { it.directory || it.link }
        val groupProblem = when {
            attributes.values.any { !first.onSameDevice(it.key as LinuxFileKey) } -> Problem.MIXED_STORAGE
            foldersOrLinks && disks.size > 1 -> Problem.MIXED_FOLDERS
            foldersOrLinks && crossesSelection(disks.keys.single() as LinuxPath, attributes.values) -> Problem.AMBIGUOUS
            else -> null
        }
        if (groupProblem == null && disks.size > 1) {
            val real = disks.keys.associateWith(::realFolder)
            val aliases = real.values.groupingBy { it }.eachCount()
            ambiguous.addAll(paths.filter { aliases.getValue(real.getValue(it.parent)) > 1 })
        }
        fun attach(owner: Path, file: Path, suffix: String, subtitle: Boolean) {
            if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) return
            attributes.getOrPut(file) { FileSnapshot.read(file) }
            companions.getOrPut(owner) { mutableListOf() } += CompanionFile(file, suffix, subtitle)
        }
        for ((_, disk) in disks) {
            val videos = mutableMapOf<String, MutableList<Path>>()
            val subtitles = mutableListOf<Path>()
            val folded = if (disk.fold) disk.paths.filter(::exactName).groupBy {
                it.fileName.toString().uppercase()
            } else emptyMap()
            for (file in disk.paths) {
                if (Thread.interrupted()) throw InterruptedIOException()
                val name = file.fileName.toString()
                if (file in selected && ImageFileUnits.isPicture(name) &&
                    Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
                    file as LinuxPath
                    for (suffix in ImageFileUnits.endings) {
                        val edit = file.resolveSibling(file.fileNameByteString!! + suffix.toByteString())
                        if (disk.fold && exactName(edit)) {
                            val matches = folded[edit.fileName.toString().uppercase()].orEmpty()
                            if (matches.size > 1 || matches.isNotEmpty() && folded[name.uppercase()].orEmpty().size > 1) {
                                ambiguous.add(file)
                            } else matches.singleOrNull()?.let { attach(file, it, suffix, false) }
                        } else if (edit in disk.paths) attach(file, edit, suffix, false)
                    }
                }
                if (!exactName(file)) continue
                if (SubtitleFiles.mimeType(name) != null) {
                    subtitles.add(file)
                } else if (isVideoName(name)) {
                    videos.getOrPut(name.substringBeforeLast('.').lowercase()) { mutableListOf() }.add(file)
                }
            }
            // Index by stem and try only dot boundaries. A.de.srt may belong to A.mkv or A.de.mp4.
            for (file in subtitles) {
                val name = file.fileName.toString()
                val owners = owners(name, videos)
                for (owner in owners.filter { it in selected }) {
                    if (owners.size > 1) ambiguous.add(owner)
                    else if (Files.isRegularFile(owner, LinkOption.NOFOLLOW_LINKS)) {
                        attach(owner, file, name.drop(owner.fileName.toString().substringBeforeLast('.').length), true)
                    }
                }
            }
        }
        return Selection(paths, disks, attributes, companions, ambiguous, groupProblem)
    }

    // Private edits use a key derived from the final path, size and time. Their own renames
    // stay in Ordo's private folder, on the same filesystem even if the pictures are on SD.
    private fun privateEdits(move: Move, moves: MutableList<Move>, leaving: Set<Path>): Boolean {
        val store = ImageFileUnits.store
        if (!store.hasPrivateFiles()) return false
        val source = move.from.toFile().toPath()
        val target = move.to.toFile().toPath()
        var conflict = false
        fun collect(original: java.nio.file.Path, future: java.nio.file.Path) {
            if (store.privateFilesFor(future, original).isNotEmpty() && move.to !in leaving) conflict = true
            for ((ending, file) in store.privateFilesFor(original, original)) {
                val from = Paths.get(file.toString())
                val to = Paths.get(store.privateSidecarFor(future, original).toString() + ending)
                if (from != to) moves += Move(from, to, FileSnapshot.read(from), privateEdit = true)
            }
        }
        if (move.before.directory && store.mayHavePrivateFiles(source, target)) {
            java.nio.file.Files.walkFileTree(source, object : java.nio.file.SimpleFileVisitor<java.nio.file.Path>() {
                override fun visitFile(file: java.nio.file.Path, attrs: java.nio.file.attribute.BasicFileAttributes): java.nio.file.FileVisitResult {
                    if (Thread.interrupted()) throw InterruptedIOException()
                    if (attrs.isRegularFile && ImageFileUnits.isPicture(file.fileName.toString())) {
                        collect(file, target.resolve(source.relativize(file)))
                    }
                    return java.nio.file.FileVisitResult.CONTINUE
                }
            })
        } else if (!move.before.directory && (ImageFileUnits.isPicture(move.from) || ImageFileUnits.isPicture(move.to)) &&
            Files.isRegularFile(move.from, LinkOption.NOFOLLOW_LINKS)) collect(source, target)
        return conflict
    }

    fun apply(plan: Plan): Plan = RenameTransaction.execute(plan)
}
