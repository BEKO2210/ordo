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
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.provider.linux.LinuxCopyMove
import me.zhanghai.android.files.provider.linux.isLinuxPath
import me.zhanghai.android.files.provider.root.isRunningAsRoot
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.URI
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList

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
    private val live = CopyOnWriteArrayList<String>()

    // Called with the name lock held. Never wait here for a cleanup talking to a provider.
    fun hasPartUnder(folder: java.nio.file.Path): Boolean = live.any { record ->
        val path = when {
            record.startsWith("/") -> record
            record.startsWith("file:") -> URI.create(record).path ?: return@any false
            else -> return@any false
        }
        File(path).toPath().normalize().startsWith(folder)
    }

    /** Call before the part file is created. */
    fun record(path: String) {
        // A line break would split the record into two other paths, and a name that is not valid text comes back
        // from the record as another name: such a part file gets no record and is not cleaned up.
        if ('\n' in path || '\r' in path || '\uFFFD' in path) {
            return
        }
        // Register before creation, in the same critical section as a folder rename.
        if (!isSynced && (path.startsWith("/") || path.startsWith("file:"))) {
            LinuxCopyMove.withNameLock { live.add(path) }
        } else live.add(path)
        synchronized(this) {
            try {
                write(read() + path)
            } catch (e: IOException) {
                e.printStackTrace()
            }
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
        val isFolderGone = isFolderGone(path.substringAfter(SEPARATOR))
        synchronized(this) {
            if (!live.remove(path) || path in live || isFolderGone) {
                return
            }
            try {
                write(read() - path)
            } catch (e: IOException) {
                e.printStackTrace()
            }
        }
    }

    // The provider has the last word: java.io.File finds no folder only root can open, and none whose name is no text.
    private fun isFolderGone(path: String): Boolean =
        (path.startsWith("/") && File(path).parentFile?.exists() == false || path.startsWith("file:")) &&
            isThereOrNull(path) == null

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
     * tell now: that record stays for a later run, as does one whose [move] fails. With both files there the replace was
     * done, or somebody made a new file since: nothing is touched.
     */
    fun putBack(isThere: (String) -> Boolean?, move: (backup: String, target: String) -> Unit) {
        for (record in synchronized(this) { read() - live }) {
            if (record.startsWith(me.zhanghai.android.files.editor.image.ImageFileUnits.JOURNAL_PREFIX)) continue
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
                if (hasBackup == true && hasTarget == false) move(backup!!, target!!)
                restored = true
            } catch (e: IOException) {
                e.printStackTrace()
            } finally {
                synchronized(this) {
                    live.remove(record)
                    if (restored && record !in live) {
                        try {
                            write(read() - record)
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
        // Cannot be part of a path.
        private const val SEPARATOR = '\u0000'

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
        if (part.delete() || !part.exists()) partFileJournal?.forget(part.path) else partFileJournal?.release(part.path)
    }
}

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
            LinuxCopyMove.duringCleanup { backup.toJournalPath().moveTo(target.toJournalPath()) }
        }
    }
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
