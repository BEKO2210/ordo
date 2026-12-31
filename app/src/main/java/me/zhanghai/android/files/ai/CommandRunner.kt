/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ai

import java.io.DataInputStream
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java.util.UUID
import me.zhanghai.android.files.analysis.DuplicateSelection
import me.zhanghai.android.files.editor.image.ImageFileUnits
import me.zhanghai.android.files.provider.common.exactName
import me.zhanghai.android.files.filejob.isJobCancel
import me.zhanghai.android.files.provider.common.PartFileJournal
import me.zhanghai.android.files.provider.linux.LinuxCopyMove
import me.zhanghai.android.files.trash.isLink

/**
 * Carries out a confirmed plan file by file and writes down exactly what happened, so undo only reverses
 * what this command did. Every file and folder is checked again right before it is touched: the preview
 * may be minutes old and another app may have changed or replaced things since.
 */
class CommandRunner internal constructor(
    private val root: File,
    private val cameraNamed: Boolean,
    /** Moves a file to the trash; returns how to put it back, or null when it could not be trashed. */
    private val trash: (File) -> Trashed?,
    /** Puts a trashed file back; true on success. */
    private val untrash: (Trashed) -> Boolean,
    /** Remembers a copy in progress, so the half file of a killed one is deleted later. */
    private val partFiles: PartFileJournal? = null,
    /** With the trash off, undoing a copy deletes it. */
    private val trashEnabled: () -> Boolean = { true },
    private val checkedTrash: (File, () -> Boolean) -> Trashed? = { file, check ->
        val finalCheck = (check as? DuplicateSelection.Check)?.prepare() ?: check
        ImageFileUnits.withCheckedNames { if (finalCheck()) trash(file) else null }
    },
    private val fileKey: (File) -> Any? = CommandFiles::fileKey,
    private val transfer: ((File, File, Boolean, () -> Unit) -> Unit)? = null,
    private val deleteFile: (File) -> Boolean = File::delete,
    /** Told of every file that has a new place, undo included. */
    private val onMoved: (from: File, to: File) -> Unit = { _, _ -> }
) {
    /** A file this command placed somewhere, as it was right after, to recognise it on undo. */
    data class Placed(val from: File, val to: File, val seen: CommandFiles.Seen)

    data class Trashed(val original: File, val handle: Any)

    data class Journal(
        val action: String,
        val placed: List<Placed>,
        val trashed: List<Trashed>,
        val skipped: Int,
        /** Part of [skipped]: files that are no longer what the preview showed, so maybe not the same file. */
        val changed: Int = 0,
        /** Folders this command made (an organize group, a new destination); undo removes them when empty. */
        val created: List<File> = emptyList(),
        val cancelled: Boolean = false
    ) {
        val done: Int get() = placed.size + trashed.size
    }

    /** [seen] holds each file as it was at preview time ([CommandFiles.snapshot]); a file not in it is skipped. */
    internal fun run(
        plan: CommandPlan, source: File, destination: File?, files: List<File>, kindNames: Map<String, String>,
        seen: Map<String, CommandFiles.Seen>, duplicates: DuplicateSelection? = null,
        onBytes: (Long) -> Unit = {}
    ): Journal {
        val placed = mutableListOf<Placed>()
        val trashed = mutableListOf<Trashed>()
        var skipped = 0
        var changed = 0
        val created = mutableListOf<File>()
        val sourceOk = isSafeDir(source)
        fun perform(file: File, stillSafe: DuplicateSelection.Check? = null): Boolean {
            if (!sourceOk || !isSafeFile(file, source)) {
                skipped++
                return false
            }
            // Still there is not enough: a file replaced since the preview has the same name but is another file.
            // DuplicateSelection already checks live identities and the full preview digest.
            val snapshot = seen[file.path]
            if (snapshot == null || stillSafe == null && !snapshot.matches(file, fileKey)) {
                skipped++
                changed++
                return false
            }
            var changedSinceHash = false
            val check = stillSafe?.observing { changedSinceHash = !it }
            val ok = try {
                when (plan.action) {
                    "delete" -> (if (check == null) trash(file) else checkedTrash(file, check))
                        ?.also { trashed += it } != null
                    "move", "copy", "organize" -> {
                        val target = when (plan.action) {
                            "organize" -> File(source, CommandFiles.organizeFolder(file, plan.groupBy, kindNames))
                            else -> destination
                        }
                        // every level that is new, the outer one first: "Backup/Neu/2026" may make two folders
                        val fresh = generateSequence(target) { it.parentFile }.takeWhile { !it.exists() }.toList().asReversed()
                        val ok = target != null &&
                            place(file, target, plan.action == "copy", check)?.also { placed += it } != null
                        created += fresh.filter { it.isDirectory }
                        ok
                    }
                    else -> false
                }
            } catch (e: Exception) {
                if (stillSafe != null && e is InterruptedIOException && e.isJobCancel()) throw e
                // Whatever is wrong with this file, the journal of those before it must reach Undo.
                e.printStackTrace()
                false
            }
            if (!ok) {
                skipped++
                if (changedSinceHash) changed++
            }
            return ok
        }
        if (plan.duplicates) {
            val chosen = files.associateBy { it.path }
            if (duplicates != null && duplicates.root == root.path &&
                duplicates.outgoing.map { it.path }.toSet() == chosen.keys) {
                try {
                    duplicates.run(onBytes) { file, _, check -> perform(chosen.getValue(file.path), check) }
                } catch (_: InterruptedIOException) {
                    // Preserve Undo for completed changes. Unstarted files have not failed validation.
                    return Journal(plan.action, placed, trashed, skipped, changed, created, cancelled = true)
                }
            }
            val blocked = files.size - placed.size - trashed.size - skipped
            skipped += blocked
            changed += blocked
        } else {
            for (file in ImageFileUnits.withoutCompanionFiles(files)) perform(file)
        }
        return Journal(plan.action, placed, trashed, skipped, changed, created)
    }

    /** Reverses [journal]; files that changed or were replaced since are left alone. Returns the count. */
    fun undo(journal: Journal): Int {
        var undone = 0
        for (entry in journal.placed.asReversed()) {
            val ok = try {
                val to = entry.to
                if (!to.isFile || !entry.seen.matches(to, fileKey)) false
                else if (journal.action == "copy") {
                    // For good only while the original holds the same: otherwise the copy may be the last one.
                    if (trashEnabled()) trash(to) != null
                    else ImageFileUnits.deleteUnchangedCopy(entry.from, to, deleteFile) {
                        entry.seen.matches(to, fileKey) && hasSameContent(entry.from, to)
                    }
                } else {
                    putBack(entry.from) { moveTo(to, entry.from) }
                }
            } catch (e: Exception) {
                // Same as run(): one bad entry must not stop the rest or crash Undo.
                e.printStackTrace()
                false
            }
            if (ok) undone++
        }
        for (entry in journal.trashed.asReversed()) {
            val ok = try {
                putBack(entry.original) { untrash(entry) }
            } catch (e: Exception) {
                e.printStackTrace()
                false
            }
            if (ok) undone++
        }
        // Only empty: a file put there since, or one undo left alone, keeps its folder.
        for (dir in journal.created.asReversed()) {
            try {
                if (isSafeDir(dir) && dir.list()?.isEmpty() == true) dir.delete()
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
        return undone
    }

    /**
     * Runs [move] when nothing is at [original] now. Its folder is made again when it is gone, as the trash screen does,
     * and goes again when the file does not come back.
     */
    private fun putBack(original: File, move: () -> Boolean): Boolean {
        if (original.exists()) return false
        val made = generateSequence(original.parentFile) { it.parentFile }.takeWhile { !it.exists() }.toList()
        val isBack = (made.isEmpty() || made.first().mkdirs()) && move()
        // The inner one first; delete() leaves a folder that is not empty.
        if (!isBack) made.forEach { it.delete() }
        return isBack
    }

    private fun hasSameContent(a: File, b: File): Boolean = try {
        a.isFile && a.length() == b.length() && a.inputStream().use { first ->
            DataInputStream(b.inputStream()).use { second ->
                val one = ByteArray(1 shl 16)
                val two = ByteArray(one.size)
                generateSequence { first.read(one).takeIf { it > 0 } }.all { count ->
                    second.readFully(two, 0, count)
                    (0 until count).all { one[it] == two[it] }
                } && second.read() == -1
            }
        }
    } catch (e: IOException) {
        false
    }

    private fun place(file: File, dir: File, copy: Boolean, stillSafe: DuplicateSelection.Check?): Placed? {
        if (!dir.isDirectory && !dir.mkdirs() || !isSafeDir(dir)) return null
        val target = File(dir, file.name)
        // Never overwrite: an existing file of the same name is skipped and stays untouched.
        if (target.exists()) return null
        val length = file.length()
        val before = stillSafe?.prepare()
        if (!copy) {
            val moved = if (before == null) moveTo(file, target)
                else ImageFileUnits.withCheckedNames { before() && moveTo(file, target) }
            if (!moved) return null
        } else {
            if (before != null && !ImageFileUnits.withCheckedNames(before)) return null
            val original = CommandFiles.Seen(length, file.lastModified(), fileKey(file))
            fun copyFile() {
                val part = File(dir, ".ordo-part-${UUID.randomUUID()}")
                partFiles?.record(part.path)
                try {
                    file.copyTo(part)
                    part.setLastModified(original.modified.coerceAtLeast(0))
                    val publish = stillSafe?.prepare()
                    ImageFileUnits.withCheckedNames {
                        if (publish?.invoke() == false || !original.matches(file, fileKey) ||
                            !isSafeDir(dir) || part.length() != length || !moveFile(part, target)) {
                            throw IOException("Cannot place $file")
                        }
                    }
                } finally {
                    if (part.delete() || !part.exists()) partFiles?.forget(part.path) else partFiles?.release(part.path)
                }
            }
            if (transfer == null) copyFile() else transfer.invoke(file, target, false, ::copyFile)
        }
        // The length from before it was placed: what somebody appends right after is theirs, and undo leaves it alone.
        return Placed(file, target, CommandFiles.Seen(length, target.lastModified(), fileKey(target)))
    }

    /**
     * Renames [from] to [target], never over a file that appeared there meanwhile: rename() replaces one, so the name is
     * taken first (O_EXCL). Shared storage has no hard links, which would do it in one step.
     */
    private fun moveFile(from: File, target: File): Boolean = LinuxCopyMove.withNameLock {
        when {
            !target.createNewFile() -> false
            from.renameTo(target) -> true
            else -> {
                target.delete()
                false
            }
        }
    }

    internal fun moveTo(from: File, target: File): Boolean = try {
        val isMoved = if (transfer == null) moveFile(from, target) else {
            transfer.invoke(from, target, true) { if (!moveFile(from, target)) throw IOException("Cannot move $from") }
            !from.exists()
        }
        if (isMoved) onMoved(from, target)
        isMoved
    } catch (e: IOException) {
        if (e is InterruptedIOException && e.isJobCancel()) throw e
        e.printStackTrace()
        false
    }

    // Where the real path cannot be told (storage gone or failing), nothing is safe to touch.
    private fun isSafeDir(dir: File): Boolean = try {
        dir.isDirectory && !dir.isLink() && !CommandCheck.isProtected(dir, root, cameraNamed)
    } catch (e: IOException) {
        false
    }

    /** A plain file, no link, still directly inside [source]. */
    private fun isSafeFile(file: File, source: File): Boolean = try {
        exactName(file.path) && file.isFile && !file.isLink() &&
            file.canonicalFile.parentFile == source.canonicalFile
    } catch (e: IOException) {
        false
    }
}
