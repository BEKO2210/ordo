/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.common

import java8.nio.file.Files
import java8.nio.file.LinkOption
import java8.nio.file.NoSuchFileException
import java8.nio.file.Path
import java8.nio.file.Paths
import java8.nio.file.attribute.BasicFileAttributes
import android.os.Process
import android.os.SystemClock
import me.zhanghai.android.files.provider.content.resolver.ResolverException
import java8.nio.file.FileAlreadyExistsException
import me.zhanghai.android.files.provider.document.resolver.DocumentResolver
import me.zhanghai.android.files.trash.Trash
import me.zhanghai.android.files.storage.VolumeAccess
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.filejob.FileJobService
import me.zhanghai.android.files.filejob.RenameRoute
import me.zhanghai.android.files.filejob.RenameTransaction
import me.zhanghai.android.files.provider.document.isDocumentPath
import me.zhanghai.android.files.provider.linux.LinuxCopyMove
import me.zhanghai.android.files.provider.linux.isLinuxPath
import me.zhanghai.android.files.provider.root.isRunningAsRoot
import me.zhanghai.android.files.util.stackTraceWithoutMessages
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.URI
import java.util.UUID
import me.zhanghai.android.files.editor.image.ImageFileUnits
import org.json.JSONObject

/**
 * Remembers the part files of copies in progress, so the ones a killed process left behind can be
 * deleted later. A copy records its part file before creating it and forgets it when it ends.
 * One record per line in [file]: an absolute Linux path or a URI. [VAULT_PART] marks records
 * whose loss could leave decrypted data behind, including on subsequent rewrites of this file.
 */
internal class PartFileJournal(
    private val file: File,
    /** Its records survive a power cut too: they lead to a file that is nowhere else, not to one to delete. */
    private val isSynced: Boolean = false
) {
    // What copies of this process are writing now; the cleanup never touches these.
    private val live = mutableListOf<String>()

    // A card can be read by its local name and replaced through its document tree.
    // Hold both names until unlink. Never wait for the provider or encryption under the monitor.
    private val vaultTargets = mutableSetOf<String>()

    private fun targetOf(record: String): String? = when {
        record.startsWith(SHORT_DOCUMENT) || record.startsWith(REPORTED) || record.startsWith(RenameTransaction.PREFIX) -> null
        record.startsWith(ImageFileUnits.JOURNAL_PREFIX) -> try {
            JSONObject(record.substringAfter(':')).getString("target")
        } catch (e: org.json.JSONException) {
            throw PendingReplacementException(e)
        }
        else -> record.removePrefix(KEPT).substringBefore(SEPARATOR)
    }

    // A rename has multiple names, none of which is a disposable replacement backup.
    private fun batch(record: String): RenameTransaction.Targets? {
        if (!record.startsWith(RenameTransaction.PREFIX)) return null
        return try {
            RenameTransaction.Targets(RenameRoute.decode(record))
        } catch (e: Exception) {
            throw PendingReplacementException(e)
        }
    }

    private fun matchesTarget(record: String, keys: Set<String>): Boolean {
        val batch = batch(record) ?: return targetOf(record)?.lowercase() in keys
        return keys.any { it in batch }
    }

    private fun checkRenames(record: String, previous: Set<String>) {
        val next = batch(record)
        val target = targetOf(record)
        for (old in previous) {
            val pending = batch(old)
            val conflict = when {
                next != null && pending != null -> next.overlaps(pending)
                next != null -> targetOf(old)?.let { it in next } == true
                else -> pending != null && target != null && target in pending
            }
            if (conflict) throw PendingReplacementException()
        }
    }

    private fun checkVault(record: String) {
        if (vaultTargets.isNotEmpty() && matchesTarget(record, vaultTargets)) {
            throw FileInUseException(record.substringBefore(SEPARATOR))
        }
    }

    /** Claim before inspecting a backup. A legacy name could belong to the user: never guess or delete it. */
    fun withVaultTarget(path: Path, writable: Path, keep: (Path) -> Unit, move: () -> Unit) {
        val names = setOf(path.toJournalString(), path.toUri().toString(), writable.toJournalString())
        val keys = names.mapTo(mutableSetOf()) { it.lowercase() }
        val records = synchronized(this) {
            fun matches(record: String) = matchesTarget(record, keys)
            if (keys.any { it in vaultTargets } || live.any(::matches)) throw FileInUseException(path.toString())
            val found = try {
                read().filter(::matches)
            } catch (e: IOException) {
                throw PendingReplacementException(e)
            }
            if (found.any { it.startsWith(RenameTransaction.PREFIX) }) throw PendingReplacementException()
            vaultTargets.addAll(keys)
            live.addAll(found)
            found
        }
        try {
            // Validate all associations before touching any file. Only ImageFileUnits can settle
            // an image and its edits together. A different case can mean a different file.
            val backups = records.mapNotNull { record ->
                if (targetOf(record) !in names || record.startsWith(ImageFileUnits.JOURNAL_PREFIX)) {
                    throw PendingReplacementException()
                }
                vaultBackup(path, record)
            }
            for (backup in backups.distinct()) keep(backup)
            // A failed journal write must stop us before the original goes away.
            synchronized(this) {
                for (record in records) write(withoutRecord(record))
            }
            move()
        } finally {
            synchronized(this) {
                records.forEach { live.remove(it) }
                vaultTargets.removeAll(keys)
            }
        }
    }

    private fun vaultBackup(path: Path, record: String): Path? {
        val name = record.substringAfter(SEPARATOR, "")
        if (!ForeignCopyMove.isBackupFileName(name)) throw PendingReplacementException()
        val away = try {
            name.toJournalPath()
        } catch (e: RuntimeException) {
            throw PendingReplacementException(e)
        }
        val found = if (away.isDocumentPath && ForeignCopyMove.isAwayFile(away)) {
            try {
                DocumentResolver.findAway(away as DocumentResolver.Path) ?: return null
            } catch (e: ResolverException) {
                throw PendingReplacementException(e)
            }
        } else when (isThereOrNull(name)) {
            false -> return null
            true -> away
            null -> throw PendingReplacementException()
        }
        val local = VolumeAccess.directPath(found)
        if (!local.isLinuxPath || local.parent != path.parent || local == path ||
            !uniqueBackup(path.fileName.toString(), away.fileName.toString()) ||
            !local.readAttributes(BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS).isRegularFile) {
            throw PendingReplacementException()
        }
        return local
    }

    // Linux keeps the original name before the random suffix when it fits. On cards only the suffix remains.
    private fun uniqueBackup(target: String, backup: String) =
        ForeignCopyMove.isAwayFile(backup) || ForeignCopyMove.isAwayFile(backup.removePrefix(".$target"))

    // Only a failed transfer needs this extra record. Tie it to the active backup, since
    // a path-based document URI can be reused by an entirely different file on restart.
    internal fun rememberShortDocument(target: Path, copy: FileSnapshot) {
        val name = target.toJournalString()
        val record = synchronized(this) {
            live.singleOrNull { it.startsWith(name + SEPARATOR) ||
                it.startsWith(me.zhanghai.android.files.editor.image.ImageFileUnits.JOURNAL_PREFIX) &&
                    org.json.JSONObject(it.substringAfter(':')).optString("target") == name }
        } ?: return
        val stamp = documentStamp(target, copy) ?: return
        synchronized(this) {
            if (record in live) {
                val marker = SHORT_DOCUMENT + record + SEPARATOR + stamp
                recordRequired(marker)
                release(marker)
            }
        }
    }

    private fun documentStamp(target: Path, copy: FileSnapshot): String? {
        val size = copy.state?.first ?: return null
        val time = copy.state.second?.toMillis() ?: return null
        val content = target.newInputStream().use { fingerprint(it, size) }
        if (!content.startsWith("$size:")) return null
        copy.check(target)
        return "${copy.key}$SEPARATOR$time$SEPARATOR$content"
    }

    /** Whether the file at the target of [record] is a copy that broke off, for [removeShortDocument]. */
    @Synchronized
    internal fun hasShortDocument(record: String): Boolean =
        read().any { it.startsWith(SHORT_DOCUMENT + record + SEPARATOR) }

    internal fun removeShortDocument(record: String, target: String): Boolean {
        val prefix = SHORT_DOCUMENT + record + SEPARATOR
        val stamp = synchronized(this) { read().singleOrNull { it.startsWith(prefix) } }
            ?.removePrefix(prefix) ?: return false
        val path = target.toJournalPath()
        if (!path.isDocumentPath) return false
        return InPlaceWriteJournal.withReservation(path) {
            val copy = FileSnapshot.read(path)
            if (!stamp.startsWith("${copy.key}$SEPARATOR") || documentStamp(path, copy) != stamp) {
                return@withReservation false
            }
            Files.delete(path)
            true
        }
    }

    private fun withoutRecord(record: String): Set<String> {
        val prefix = SHORT_DOCUMENT + record + SEPARATOR
        return read().filterNotTo(linkedSetOf()) { it == record || it == REPORTED + record || it.startsWith(prefix) }
    }

    @Synchronized
    private fun markReported(record: String): Boolean =
        (REPORTED + record !in read()).also { if (it) write(read() + (REPORTED + record)) }

    /** Whether [path] is where a file or folder of this process stepped aside to: its way home is recorded already. */
    @Synchronized
    fun isAway(path: String): Boolean = live.any { it.endsWith(SEPARATOR + path) }

    /** Call before the part file is created. */
    @Synchronized
    fun record(path: String) {
        checkVault(path)
        // A line break would split the record into two other paths, and a name that is not valid text comes back
        // from the record as another name: such a part file gets no record and is not cleaned up.
        if ('\n' in path || '\r' in path || '\uFFFD' in path) {
            return
        }
        val previous = if (isSynced) read().also { checkRenames(path, it) } else null
        live += path
        try {
            write((previous ?: read()) + path)
        } catch (e: IOException) {
            e.printStackTrace()
        }
    }

    @Synchronized
    internal fun recordRequired(record: String, installed: () -> Unit = {}) {
        checkVault(record)
        require(record.none { it == '\n' || it == '\r' })
        val previous = read()
        if (isSynced) checkRenames(record, previous)
        try {
            write(previous + record, installed = installed)
        } catch (e: IOException) {
            // Directory sync may fail after rename. No part will be created, so don't leave a
            // cleanup instruction for a name that somebody else could use later.
            if ((record.startsWith(VAULT_PART) || record.startsWith(RenameTransaction.PREFIX)) && record !in previous) {
                try {
                    if (record in read()) write(previous, retiringRename = record.startsWith(RenameTransaction.PREFIX))
                } catch (rollback: IOException) {
                    e.addSuppressed(rollback)
                }
            }
            throw e
        }
        live += record
    }

    /** Returns the key to forget or release. A failed sync must stop the restore before creation. */
    internal fun recordVaultPart(part: Path): String =
        (VAULT_PART + part.toJournalString()).also { recordRequired(it) }

    /** Change the phase of a claimed operation before making any change in the next phase. */
    @Synchronized
    internal fun updateRequired(record: String, updated: String, installed: (() -> Unit)? = null) {
        val index = live.indexOf(record)
        if (index < 0) throw IOException("Journal entry no longer claimed")
        write(withoutRecord(record) + updated) {
            if (installed != null) {
                live[index] = updated
                installed()
            }
        }
        live[index] = updated
    }

    internal fun recoverRecords(prefix: String, recover: (String) -> Unit) {
        for (record in pending().filter { it.startsWith(prefix) }) {
            if (!claim(record)) continue
            try {
                recover(record)
            } catch (e: Exception) {
                if (e is java.io.InterruptedIOException) throw e
                // Keep the record until the provider is available again.
                e.printStackTrace()
            } finally {
                release(record)
            }
        }
    }

    /**
     * Call when the part file is gone: renamed over its target, or deleted. On a card that was pulled out nothing is
     * there, not even the folder: that record stays, for the part file is there again with the card.
     */
    fun forget(path: String) = finish(path, false)

    /** Remember a local leftover for the vault, without ever restoring it over a later deletion. */
    fun keepBackup(record: String) = finish(record, true)

    private fun finish(path: String, keep: Boolean) {
        // Outside the lock: this may ask the root process.
        val isFolderGone = isFolderGone(path.substringAfter(SEPARATOR).removePrefix(VAULT_PART))
        synchronized(this) {
            if (!live.remove(path) || path in live || isFolderGone) {
                return
            }
            try {
                val remaining = if (isSynced) withoutRecord(path) else read() - path
                write(if (keep) remaining + (KEPT + path) else remaining,
                    retiringRename = path.startsWith(RenameTransaction.PREFIX))
            } catch (e: IOException) {
                if (path.startsWith(RenameTransaction.PREFIX)) throw e
                e.printStackTrace()
            }
        }
    }

    // The provider has the last word: java.io.File finds no folder only root can open, and none whose name is no text.
    private fun isFolderGone(path: String): Boolean =
        (path.startsWith("/") && File(path).parentFile?.exists() == false || path.startsWith("file:") ||
            // A record that leads to a file that is nowhere else. Part files on a card just wait there for the next start.
            isSynced && path.startsWith("document:")) && isThereOrNull(path) == null

    /** Call when this process gives up on [path] but its file may be there: the record stays for [putBack]. */
    @Synchronized
    fun release(path: String) {
        live.remove(path)
    }

    /**
     * Deletes the recorded part files that no copy of this process is writing. [exists] returns null
     * when it cannot tell now (storage not mounted, server unreachable): that record stays for a later
     * run, as does one whose [delete] fails. Nothing is deleted unless [fileName] is a part file name.
     *
     * [lastModified] guards what [live] cannot see: the same file under another spelling (/sdcard/…, a file: URI)
     * and copies of the root process. A file changed since this process started ([startedAt]) is being written by
     * someone, not left behind by a killed process: it stays, and so does its record.
     */
    fun cleanUp(
        startedAt: Long,
        fileName: (String) -> String?,
        exists: (String) -> Boolean?,
        lastModified: (String) -> Long?,
        delete: (String) -> Unit
    ) {
        for (record in pending()) {
            val path = record.removePrefix(VAULT_PART)
            val isPartFile = fileName(path)?.let { ForeignCopyMove.isPartFileName(it) } ?: false
            // Outside the lock: this may wait for a network timeout.
            val exists = if (isPartFile) exists(path) else false
            synchronized(this) {
                // A copy may have recorded the same path since; record() runs before the file is
                // created, so under this lock the file is either not live or not ours to delete.
                // A normal copy and a restore can use the same part name. Check both kinds of claim.
                if (record !in pending() || path in live || VAULT_PART + path in live || exists == null) {
                    return@synchronized
                }
                try {
                    if (exists) {
                        // Two seconds: file systems such as FAT keep times that coarse.
                        val modified = lastModified(path)
                        if (modified == null || modified > startedAt - 2000) {
                            return@synchronized
                        }
                        delete(path)
                    }
                    write(read() - record)
                } catch (e: Exception) {
                    // This may be a restore from the vault. Keep its record and never log its name.
                    System.err.println(e.stackTraceWithoutMessages())
                }
            }
        }
    }

    /**
     * For a journal of replaces ([replaceRecord]): puts the old file back under its name where a replace was cut off
     * after the old file had stepped aside and before the new one took its place. [isThere] returns null when it cannot
     * tell now: that record stays for a later run, as does one whose [move] fails. With both files there the target
     * stays unless it still matches a recorded short document.
     */
    fun putBack(
        isThere: (String) -> Boolean?, report: (backup: String, target: String) -> Unit = { _, _ -> },
        move: (backup: String, target: String) -> Unit
    ) {
        for (record in pending()) {
            if (record.startsWith(SHORT_DOCUMENT) || record.startsWith(REPORTED) ||
                record.startsWith(RenameTransaction.PREFIX) ||
                record.startsWith(me.zhanghai.android.files.editor.image.ImageFileUnits.JOURNAL_PREFIX)) continue
            val (target, backup) = record.removePrefix(KEPT).split(SEPARATOR).takeIf { it.size == 2 } ?: listOf(null, null)
            val isBackup = target != null && backup != null && ForeignCopyMove.isBackupFileName(backup)
            // Nobody else uses such a name: whatever has it goes home, see giveNameBack.
            val isAway = isBackup && target!!.startsWith("document:") && ForeignCopyMove.isAwayFile(backup!!)
            // Outside the lock: this may wait for a network timeout.
            val hasBackup = if (isBackup) isAway || isThere(backup!!) ?: continue else false
            if (hasBackup && record.startsWith(KEPT)) continue
            val hasTarget = if (hasBackup) isAway || isThere(target!!) ?: continue else false
            if (!claim(record)) continue
            if (hasBackup && hasTarget && (target!!.startsWith("/") || target.startsWith("file:")) &&
                uniqueBackup(target.substringAfterLast('/'), backup!!.substringAfterLast('/'))) {
                keepBackup(record)
                continue
            }
            var restored = false
            try {
                if (hasBackup && (!hasTarget || removeShortDocument(record, target!!) || isAway)) {
                    move(backup!!, target!!)
                } else if (hasBackup && target!!.startsWith("document:")) {
                    // Of a version before 1.5.3: the name does not prove whose file that is. Its owner decides, told once.
                    if (markReported(record)) report(backup!!, target)
                    continue
                }
                restored = true
            } catch (e: Exception) {
                // One record that does not work must not keep the others from going home.
                e.printStackTrace()
            } finally {
                synchronized(this) {
                    live.remove(record)
                    if (restored && record !in live) {
                        try {
                            write(withoutRecord(record))
                        } catch (e: IOException) {
                            e.printStackTrace()
                        }
                    }
                }
            }
        }
    }

    /** Throws when it cannot be read: written back as an empty journal it would lose the way to every file in it. */
    @Throws(IOException::class)
    private fun read(): Set<String> =
        try {
            file.readLines().filterTo(linkedSetOf()) { it.isNotEmpty() }
        } catch (e: java.io.FileNotFoundException) {
            // Only a list of the folder without it means there is none; exists() is false for every error as well.
            if (file.parentFile?.list()?.contains(file.name) != false) throw e
            emptySet()
        }

    /** The records nobody in this process works on; none while the journal cannot be read. */
    @Synchronized
    private fun pending(): Set<String> =
        try {
            read() - live
        } catch (e: IOException) {
            e.printStackTrace()
            emptySet()
        }

    /** False when another thread has [record] in hand, or is done with it since the list was read. */
    @Synchronized
    private fun claim(record: String): Boolean = (record in pending()).also { if (it) live += record }

    // Ordinary copies alone do not need a flush per file. While even one vault part is on
    // the list, every replacement of the journal must preserve it across power loss.
    @Throws(IOException::class)
    private fun write(paths: Set<String>, retiringRename: Boolean = false, installed: () -> Unit = {}) {
        val vault = paths.any { it.startsWith(VAULT_PART) }
        // An older rename instruction must not reappear after later changes to the same names,
        // including when the completed batch was the last record.
        val sync = retiringRename || vault || isSynced && paths.isNotEmpty()
        val temp = File(file.path + ".new")
        FileOutputStream(temp).use {
            it.write(paths.joinToString("") { path -> "$path\n" }.toByteArray())
            if (sync) it.fd.sync()
        }
        if (!temp.renameTo(file)) {
            throw IOException("Cannot rename $temp to $file")
        }
        installed()
        if (sync) LinuxCopyMove.syncDirectoryOf(file.path,
            requireSync = retiringRename || vault || paths.any { it.startsWith(RenameTransaction.PREFIX) })
    }

    companion object {
        private const val VAULT_PART = "vault-part:"
        private const val KEPT = "kept-backup:"
        private const val SHORT_DOCUMENT = "short-document:"
        private const val REPORTED = "reported:"

        // Cannot be part of a path.
        private const val SEPARATOR = '\u0000'

        fun replaceRecord(target: String, backup: String): String = target + SEPARATOR + backup
    }
}

internal class PendingReplacementException(cause: Throwable? = null) : IOException(cause)

/** Null in the root process, which has no app storage: its copies are not recorded. */
internal val partFileJournal: PartFileJournal? by lazy {
    if (isRunningAsRoot) {
        null
    } else {
        PartFileJournal(File(application.noBackupFilesDir, "part-files"))
    }
}

/** The replaces in progress whose old file has stepped aside ([ForeignCopyMove.backupFile]). Null in the root process. */
internal val replaceJournal: PartFileJournal? by lazy {
    if (isRunningAsRoot) {
        null
    } else {
        PartFileJournal(File(application.noBackupFilesDir, "replaced-files"), true)
    }
}

private fun newPartFile(directory: File, extension: String) =
    File(directory, "${ForeignCopyMove.PART_PREFIX}${UUID.randomUUID()}.$extension")

/** [publish] writes the decrypted recipe and renames it to [target]. Only then sync its directory. */
internal fun withVaultPartFile(target: File, publish: (File) -> Unit) {
    val part = newPartFile(target.parentFile!!, "tmp")
    val journal = partFileJournal ?: throw IOException("No part file journal")
    val record = journal.recordVaultPart(Paths.get(part.path))
    var synced = false
    try {
        try {
            publish(part)
        } catch (e: Throwable) {
            try {
                if (part.delete() || deleteThroughSystem(part)) {
                    LinuxCopyMove.syncDirectoryOf(part.path)
                    synced = true
                }
            } catch (cleanup: Exception) {
                e.addSuppressed(cleanup)
            }
            throw e
        }
        LinuxCopyMove.syncDirectoryOf(target.path)
        synced = true
    } finally {
        // A failed sync after a rename can bring the old part name back after a power cut.
        if (synced) journal.forget(record) else journal.release(record)
    }
}

/**
 * Lets [write] make a file under a name of its own in [directory] and give it its real name once it is whole. What is
 * left of it goes: at the end, or with the next start when the process is killed.
 */
internal inline fun <T> withPartFile(directory: File, extension: String = "tmp", write: (File) -> T): T {
    val part = newPartFile(directory, extension)
    val journal = partFileJournal
    journal?.record(part.path)
    try {
        return write(part)
    } finally {
        if (part.delete() || !part.exists() || deleteThroughSystem(part)) journal?.forget(part.path)
        else journal?.release(part.path)
    }
}

/** Whether [part] is gone from an SD card that only the system may change (VolumeAccess). */
internal fun deleteThroughSystem(part: File): Boolean = VolumeAccess.volumeOf(part) != null &&
    VolumeAccess.systemPath(Paths.get(part.path))?.let { runCatching { it.delete() }.isSuccess } == true

/**
 * Before a file takes the place of another one: after a power cut its name may be on the disk without its content. Opened
 * for reading, which syncs as well: opened for writing, one that is gone would be made anew, empty.
 */
internal fun File.sync() = FileInputStream(this).use { it.fd.sync() }

/**
 * How a part file is recorded: a local file always by its plain path, so the copies that reach it through
 * different code record the same text. Only a name that is no line of text goes in as a URI.
 */
internal fun Path.toJournalString(): String =
    toString().takeIf { isLinuxPath && it.none { char -> char == '\n' || char == '\r' || char == '\uFFFD' } }
        ?: toUri().toString()

// When this process started, as a wall-clock time: what a file's modification time is compared with.
internal val processStartedAt: Long
    get() = System.currentTimeMillis() - (SystemClock.elapsedRealtime() - Process.getStartElapsedRealtime())

internal fun String.toJournalPath(): Path =
    if (startsWith("/")) Paths.get(this) else Paths.get(URI.create(this))

@Throws(IOException::class)
private fun Path.isThere(): Boolean =
    try {
        Files.readAttributes(this, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
        true
    } catch (e: NoSuchFileException) {
        false
    }

/** After a failure: [path] may still be there, on a drive or a server that cannot be reached now. */
internal fun PartFileJournal.forgetIfGone(path: String) =
    if (isThereOrNull(path) == false) forget(path) else release(path)

// Null when it cannot tell: gone, but only if its folder is there: an unmounted card has neither.
private fun isThereOrNull(path: String): Boolean? =
    try {
        val journalPath = path.toJournalPath()
        when {
            journalPath.isThere() -> true
            journalPath.parent?.isThere() == true -> false
            else -> null
        }
    } catch (e: Exception) {
        null
    }

/** Puts back the files whose replace an earlier, killed process or a lost connection cut off. May block on I/O. */
internal fun putBackReplacedFiles() {
    try {
        RenameTransaction.recover()
        me.zhanghai.android.files.editor.image.ImageFileUnits.recoverReplacements()
        inPlaceWrites.recover()
    } finally {
        replaceJournal?.putBack(::isThereOrNull, { backup, target ->
            FileJobService.notifyOlderVersion(application, target.toJournalPath(), backup.toJournalPath())
        }) { backup, target ->
            // No REPLACE_EXISTING: a file that appeared meanwhile is never touched.
            val home = target.toJournalPath()
            val away = backup.toJournalPath()
            if (home.isDocumentPath && ForeignCopyMove.isAwayFile(away)) giveNameBack(home, away)
            else LinuxCopyMove.duringCleanup { away.moveTo(home) }
        }
    }
}

/**
 * Gives the document at [away] the name [home], or one beside it as "Name (2)" when that is taken by now. [away] is a name
 * of [ForeignCopyMove.awayFile] from a record: whatever has it is Ordo's, also when it was edited or the provider changed
 * the end of the name. Nothing happens when it is not there; when nobody can tell, this throws.
 */
@Throws(IOException::class)
internal fun giveNameBack(home: Path, away: Path) = LinuxCopyMove.duringCleanup {
    try {
        val found = DocumentResolver.findAway(away as DocumentResolver.Path) ?: return@duringCleanup
        val free = Trash.restoreTarget("/${home.fileName}", 2) {
            DocumentResolver.exists(found.resolveSibling(it.drop(1)) as DocumentResolver.Path)
        }
        found.moveTo(found.resolveSibling(free.drop(1)))
    } catch (e: ResolverException) {
        throw e.toFileSystemException(away.toString())
    }
}

/** [giveNameBack] after a step that failed; returns what is left to the next start, whose [record] stays then. */
internal fun takeBack(record: String, home: Path, away: Path): IOException? =
    try {
        // A broken copy that could not be deleted has the name: the next start removes it first.
        if (replaceJournal?.hasShortDocument(record) == true && !home.notExists()) {
            throw FileAlreadyExistsException(home.toString())
        }
        giveNameBack(home, away)
        replaceJournal?.forget(record)
        null
    } catch (e: IOException) {
        replaceJournal?.release(record)
        e
    }

/** Deletes the part files that copies of an earlier, killed process left behind. May block on I/O. */
internal fun cleanUpLeftOverPartFiles() {
    partFileJournal?.cleanUp(
        processStartedAt,
        // shortcut: a record that cannot be resolved (server removed for good) is kept and retried
        // on every start; add an expiry if such records ever pile up.
        { runCatching { it.toJournalPath().fileName?.toString() }.getOrNull() ?: "" },
        ::isThereOrNull,
        {
            try {
                Files.readAttributes(it.toJournalPath(), BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
                    .lastModifiedTime().toMillis()
            } catch (e: Exception) {
                null
            }
        },
        { Files.delete(it.toJournalPath()) }
    )
}
