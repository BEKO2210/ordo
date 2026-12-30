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
import me.zhanghai.android.files.filejob.FileJobService
import me.zhanghai.android.files.provider.document.resolver.DocumentResolver
import me.zhanghai.android.files.trash.Trash
import me.zhanghai.android.files.storage.VolumeAccess
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.provider.document.isDocumentPath
import me.zhanghai.android.files.provider.linux.LinuxCopyMove
import me.zhanghai.android.files.provider.linux.isLinuxPath
import me.zhanghai.android.files.provider.root.isRunningAsRoot
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.URI
import java.util.UUID

/**
 * Remembers the part files of copies in progress, so the ones a killed process left behind can be
 * deleted later. A copy records its part file before creating it and forgets it when it ends.
 * One record per line in [file]: an absolute Linux path, or the URI of a path elsewhere.
 */
internal class PartFileJournal(
    private val file: File,
    /** Its records survive a power cut too: they lead to a file that is nowhere else, not to one to delete. */
    private val isSynced: Boolean = false
) {
    // What copies of this process are writing now; the cleanup never touches these.
    private val live = mutableListOf<String>()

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
        return read().filterNotTo(linkedSetOf()) { it == record || it.startsWith(prefix) }
    }

    /** Call before the part file is created. */
    @Synchronized
    fun record(path: String) {
        // A line break would split the record into two other paths, and a name that is not valid text comes back
        // from the record as another name: such a part file gets no record and is not cleaned up.
        if ('\n' in path || '\r' in path || '\uFFFD' in path) {
            return
        }
        live += path
        try {
            write(read() + path)
        } catch (e: IOException) {
            e.printStackTrace()
        }
    }

    @Synchronized
    internal fun recordRequired(record: String) {
        require(record.none { it == '\n' || it == '\r' })
        val records = try {
            file.readLines().filterTo(linkedSetOf()) { it.isNotEmpty() }
        } catch (e: java.io.FileNotFoundException) {
            if (file.exists()) throw e
            emptySet()
        }
        write(records + record)
        live += record
    }

    internal fun recoverRecords(prefix: String, recover: (String) -> Unit) {
        for (record in synchronized(this) { (read() - live).filter { it.startsWith(prefix) } }) {
            val claimed = synchronized(this) {
                if (record in live) false else { live += record; true }
            }
            if (!claimed) continue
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
    fun forget(path: String) {
        // Outside the lock: this may ask the root process.
        val isFolderGone = isFolderGone(path.split(SEPARATOR).let { it.getOrElse(1) { _ -> path } })
        synchronized(this) {
            if (!live.remove(path) || path in live || isFolderGone) {
                return
            }
            try {
                write(if (isSynced) withoutRecord(path) else read() - path)
            } catch (e: IOException) {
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
        for (path in synchronized(this) { read() - live }) {
            val isPartFile = fileName(path)?.let { ForeignCopyMove.isPartFileName(it) } ?: false
            // Outside the lock: this may wait for a network timeout.
            val exists = if (isPartFile) exists(path) else false
            synchronized(this) {
                // A copy may have recorded the same path since; record() runs before the file is
                // created, so under this lock the file is either not live or not ours to delete.
                if (path in live || exists == null) {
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
                    write(read() - path)
                } catch (e: IOException) {
                    e.printStackTrace()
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
    fun putBack(isThere: (String) -> Boolean?, move: (backup: String, target: String) -> Unit) {
        for (record in synchronized(this) { read() - live }) {
            if (record.startsWith(SHORT_DOCUMENT) ||
                record.startsWith(PLACE) ||
                record.startsWith(me.zhanghai.android.files.editor.image.ImageFileUnits.JOURNAL_PREFIX)) continue
            val (target, backup) = record.split(SEPARATOR).takeIf { it.size == 2 } ?: listOf(null, null)
            val isBackup = target != null && backup != null && ForeignCopyMove.isBackupFileName(backup)
            // Outside the lock: this may wait for a network timeout.
            val hasBackup = if (isBackup) isThere(backup!!) else false
            val hasTarget = if (hasBackup == true) isThere(target!!) else false
            val claimed = synchronized(this) {
                if (record in live || hasBackup == null || hasTarget == null) false
                else {
                    live += record
                    true
                }
            }
            if (!claimed) continue
            var restored = false
            try {
                if (hasBackup == true && (hasTarget == false || removeShortDocument(record, target!!) ||
                        target.startsWith("document:"))) {
                    move(backup!!, target!!)
                }
                restored = true
            } catch (e: IOException) {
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

    private fun read(): Set<String> =
        try {
            file.readLines().filterTo(linkedSetOf()) { it.isNotEmpty() }
        } catch (e: IOException) {
            emptySet()
        }

    // Written whole and renamed, so a kill in between cannot leave half a path as a record. No fsync for part files: a
    // killed process loses nothing the system already holds, and after a power cut the worst case is one part file that
    // stays, which is cheaper than a disk flush for every file of a large copy.
    @Throws(IOException::class)
    private fun write(paths: Set<String>) {
        // Without a record left nothing can be lost.
        val sync = isSynced && paths.isNotEmpty()
        val temp = File(file.path + ".new")
        FileOutputStream(temp).use {
            it.write(paths.joinToString("") { path -> "$path\n" }.toByteArray())
            if (sync) it.fd.sync()
        }
        if (!temp.renameTo(file)) {
            throw IOException("Cannot rename $temp to $file")
        }
        if (sync) LinuxCopyMove.syncDirectoryOf(file.path)
    }

    companion object {
        private const val SHORT_DOCUMENT = "short-document:"
        internal const val PLACE = "place:"

        // Cannot be part of a path.
        internal const val SEPARATOR = '\u0000'

        fun replaceRecord(target: String, backup: String): String = target + SEPARATOR + backup
    }
}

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

/**
 * Lets [write] make a file under a name of its own in [directory] and give it its real name once it is whole. What is
 * left of it goes: at the end, or with the next start when the process is killed.
 */
internal inline fun <T> withPartFile(directory: File, extension: String = "tmp", write: (File) -> T): T {
    val part = File(directory, "${ForeignCopyMove.PART_PREFIX}${UUID.randomUUID()}.$extension")
    partFileJournal?.record(part.path)
    try {
        return write(part)
    } finally {
        if (part.delete() || !part.exists() || deleteThroughSystem(part)) partFileJournal?.forget(part.path) else partFileJournal?.release(part.path)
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
        me.zhanghai.android.files.editor.image.ImageFileUnits.recoverReplacements()
        inPlaceWrites.recover()
    } finally {
        replaceJournal?.putBack(::isThereOrNull) { backup, target ->
            // No REPLACE_EXISTING: a file that appeared meanwhile is never touched.
            LinuxCopyMove.duringCleanup {
                val home = target.toJournalPath()
                if (home.isDocumentPath) giveNameBack(home, backup.toJournalPath())
                else backup.toJournalPath().moveTo(home)
            }
        }
        replaceJournal?.recoverRecords(PartFileJournal.PLACE) { PlaceRecord.settle(it) }
    }
}

/**
 * A document that has another name or folder for a moment: [away] on its way to [home]. Recorded on the disk before the
 * step that brings it there; without the record there is no such step. After a kill the next start finishes the way.
 */
internal class PlaceRecord(home: Path, private val away: Path, stamp: String) {
    private val record = PartFileJournal.PLACE +
        listOf(home.toJournalString(), away.toJournalString(), stamp).joinToString(PartFileJournal.SEPARATOR.toString())

    @Throws(IOException::class)
    fun begin() = replaceJournal?.recordRequired(record)

    fun end() = replaceJournal?.forget(record)

    fun release() = replaceJournal?.release(record)

    /** After a failure nobody can explain, the document may be there all the same: the next start looks again. */
    fun endIfGone() = if (isThereOrNull(away.toJournalString()) == false) end() else release()

    companion object {
        /** What tells the document from another one that got the name meanwhile: neither changes with a name. */
        @Throws(IOException::class)
        fun stampOf(path: Path): String {
            val attributes = path.readAttributes(BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
            return if (attributes.isDirectory) "directory"
                else "${attributes.size()}:${attributes.lastModifiedTime().toMillis()}"
        }

        /** Throws when the card is not there now: the record stays then. */
        @Throws(IOException::class)
        internal fun settle(record: String) {
            val (home, away, stamp) = record.removePrefix(PartFileJournal.PLACE).split(PartFileJournal.SEPARATOR)
            val homePath = home.toJournalPath()
            val awayPath = away.toJournalPath()
            when (isThereOrNull(away)) {
                null -> throw IOException("Cannot reach $away")
                true -> if (stampOf(awayPath) == stamp) {
                    LinuxCopyMove.duringCleanup { giveNameBack(homePath, awayPath) }
                } else if (isThereOrNull(home) != true) {
                    // Somebody else's file has the name, and ours is nowhere: only its owner can look.
                    homePath.parent?.let { FileJobService.notifyInterrupted(application, it) }
                }
                false -> {}
            }
            replaceJournal?.forget(record)
        }
    }
}

/** Moves the document [away] to [home], or beside it as "Name (2)" when that name is taken by now. */
@Throws(IOException::class)
internal fun giveNameBack(home: Path, away: Path) {
    val name = home.fileName.toString()
    // The folder it came from may be deleted meanwhile: then it keeps its place and only gets its name.
    val folder = if ((home.parent as DocumentResolver.Path).let(DocumentResolver::isThere) == false) away.parent else home.parent
    val free = Trash.restoreTarget("/$name", 2) {
        DocumentResolver.isThere(folder.resolve(it.drop(1)) as DocumentResolver.Path)
            ?: throw IOException("Cannot reach $folder")
    }
    away.moveTo(folder.resolve(free.drop(1)))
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
