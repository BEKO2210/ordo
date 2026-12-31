/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.common

import android.app.PendingIntent
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.security.MessageDigest
import java.util.Properties
import java.util.concurrent.ConcurrentHashMap
import java8.nio.file.Path
import java8.nio.file.Paths
import java8.nio.file.attribute.BasicFileAttributes
import java8.nio.file.attribute.FileTime
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.NotificationIds
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.app.backgroundActivityStartNotificationTemplate
import me.zhanghai.android.files.app.mainExecutor
import me.zhanghai.android.files.filelist.FileListActivity
import me.zhanghai.android.files.provider.linux.LinuxCopyMove
import me.zhanghai.android.files.provider.linux.LinuxPath
import me.zhanghai.android.files.provider.linux.isLinuxPath
import me.zhanghai.android.files.util.showToast

internal class InPlaceWriteJournal(private val directory: File) {
    private val live = ConcurrentHashMap.newKeySet<String>()
    private val notified = ConcurrentHashMap.newKeySet<String>()

    // Recovery and a new save must exclude each other for this name, even during long reads.
    fun <T> withTarget(target: Path, action: () -> T): T = withReservation(target, action)

    fun write(
        target: Path, content: ByteArray, checkExpected: () -> Unit = {}, writeTo: (Path) -> Unit
    ) = withTarget(target) {
        recoverTarget(target)
        if (!directory.isDirectory && !directory.mkdirs()) throw IOException("Cannot create $directory")
        LinuxCopyMove.syncDirectoryOf(directory.path, requireSync = true)
        val backup = synchronized(live) {
            File.createTempFile("save-", ".old", directory).also { live += it.name }
        }
        val record = File(directory, backup.name + ".record")
        var prepared = false
        var failure: Throwable? = null
        try {
            val before = FreshFileAttributes.read { target.readAttributes(BasicFileAttributes::class.java) }
            val available = directory.usableSpace
            if (target.isLinuxPath && before.size() > available) throw IOException("ENOSPC")
            val size = target.newInputStream().use { input ->
                FileOutputStream(backup).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var size = 0L
                    while (true) {
                        if (Thread.interrupted()) throw InterruptedIOException()
                        val read = input.read(buffer)
                        if (read < 0) break
                        size += read
                        if (size > available) throw IOException("ENOSPC")
                        if (size > MAX_SIZE) throw IOException("Too large to be written in place: $target")
                        output.write(buffer, 0, read)
                    }
                    output.fd.sync()
                    size
                }
            }
            val after = FreshFileAttributes.read { target.readAttributes(BasicFileAttributes::class.java) }
            if (before.fileKey() != after.fileKey() || target.isLinuxPath &&
                (before.size() != size || after.size() != size ||
                    before.lastModifiedTime() != after.lastModifiedTime())) {
                throw FileInUseException(target.toString())
            }
            val oldHash = FileInputStream(backup).use { fingerprint(it) }
            fun checkBackup() {
                if (target.newInputStream().use { fingerprint(it, size) } != oldHash) {
                    throw FileInUseException(target.toString())
                }
            }
            checkBackup()
            val fields = Properties().apply {
                setProperty("target", target.toJournalString())
                setProperty("size", size.toString())
                setProperty("time", after.lastModifiedTime().toMillis().toString())
                setProperty("old", oldHash)
                setProperty("new", content.inputStream().use { fingerprint(it) })
            }
            writeRecord(record, fields)
            prepared = true
            try {
                // The backup itself may already contain an edit made since the editor checked the file.
                checkExpected()
                LinuxCopyMove.withLocalNameLock(target) {
                    val current = FreshFileAttributes.read { target.readAttributes(BasicFileAttributes::class.java) }
                    if (after.fileKey() != current.fileKey()) throw FileInUseException(target.toString())
                    if (after.size() != current.size() || after.lastModifiedTime() != current.lastModifiedTime()) {
                        if (target.isLinuxPath) throw FileInUseException(target.toString())
                        checkBackup()
                    }
                }
            } catch (e: Exception) {
                // We haven't opened the destination for writing. Never restore over this change.
                LinuxCopyMove.duringCleanup { finish(record, backup) }
                throw e
            }
            try {
                writeTo(target)
                verify(target, fields.getProperty("new")) { finish(record, backup) }
            } catch (e: Exception) {
                try {
                    LinuxCopyMove.duringCleanup { restore(target, record, backup, fields, content) }
                } catch (restore: Exception) {
                    e.addSuppressed(restore)
                    keep(record, backup, fields, e)
                }
                throw e
            }
        } catch (e: Throwable) {
            failure = e
            throw e
        } finally {
            live -= backup.name
            if (!prepared && !record.exists() && !backup.delete() && backup.exists()) {
                val cleanup = IOException("Cannot remove $backup")
                if (failure != null) failure.addSuppressed(cleanup) else throw cleanup
            }
        }
    }

    fun recover(resolve: (String) -> Path = { it.toJournalPath() }) {
        if (!directory.exists()) return
        val records = directory.listFiles() ?: throw IOException("Cannot read $directory")
        for (record in records.filter { it.name.endsWith(".old.record") }) {
            val backup = File(directory, record.name.removeSuffix(".record"))
            if (backup.name in live) continue
            try {
                val fields = readRecord(record)
                val target = resolve(fields.getProperty("target"))
                if (writing.containsKey(target.reservationKey())) continue
                withTarget(target) {
                    if (backup.name !in live && record.exists()) {
                        synchronized(live) { live += backup.name }
                        try {
                            val currentFields = readRecord(record)
                            if (currentFields.getProperty("kept") == "true") {
                                notifyKept(backup)
                            } else {
                                try {
                                    restore(target, record, backup, currentFields)
                                } catch (e: Exception) {
                                    if (e is InterruptedIOException && e !is SocketTimeoutException) throw e
                                    keep(record, backup, currentFields, e)
                                    e.printStackTrace()
                                }
                            }
                        } finally {
                            live -= backup.name
                        }
                    }
                }
            } catch (e: Exception) {
                if (e is InterruptedIOException && e !is SocketTimeoutException) throw e
                e.printStackTrace()
                if (backup.exists()) {
                    try {
                        notifyKept(backup)
                    } catch (notification: Exception) {
                        notification.printStackTrace()
                    }
                }
            }
        }
        synchronized(live) {
            for (backup in records.filter { it.name.endsWith(".old") && it.name !in live }) {
                if (File(directory, backup.name + ".record").exists()) continue
                if (!backup.delete() && backup.exists()) throw IOException("Cannot remove $backup")
                val temporary = File(directory, backup.name + ".record.new")
                if (!temporary.delete() && temporary.exists()) throw IOException("Cannot remove $temporary")
            }
        }
    }

    fun recoverTarget(target: Path) {
        if (!directory.exists()) return
        val records = directory.listFiles() ?: throw IOException("Cannot read $directory")
        for (record in records.filter { it.name.endsWith(".old.record") }) {
            val backup = File(directory, record.name.removeSuffix(".record"))
            if (backup.name in live) continue
            val fields = readRecord(record)
            if (fields.getProperty("kept") != "true" && fields.getProperty("target") == target.toJournalString()) {
                synchronized(live) { live += backup.name }
                try {
                    restore(target, record, backup, fields)
                } finally {
                    live -= backup.name
                }
            }
        }
    }

    /** The copies that a cut-off save left behind, each with its record. */
    private fun kept(): List<Pair<File, Properties>> = directory.listFiles().orEmpty().filter { it.name.endsWith(".old.record") }
        .map { it to readRecord(it) }.filter { (_, fields) -> fields.getProperty("kept") == "true" }

    /** Hands every kept copy of [target], known by [isIt] under any name, to [take] and deletes it then: beside a file of the vault it would show what is in it. */
    fun takeKept(target: Path, isIt: (Path) -> Boolean, take: (InputStream) -> Unit) = withTarget(target) {
        recoverTarget(target)
        for ((record, fields) in kept()) {
            if (!isIt(fields.getProperty("target").toJournalPath())) continue
            val backup = File(directory, record.name.removeSuffix(".record"))
            if (backup.exists()) FileInputStream(backup).use(take)
            finish(record, backup)
            NotificationManagerCompat.from(application).cancel(backup.path, NotificationIds.FILE_JOB_INTERRUPTED)
        }
    }

    /** The copies kept of what was moved belong to it under its new name, which [renamed] tells; null for what was not moved. */
    fun renameKept(renamed: (Path) -> Path?) {
        for ((record, fields) in kept()) try {
            val target = renamed(fields.getProperty("target").toJournalPath()) ?: continue
            fields.setProperty("target", target.toJournalString())
            writeRecord(record, fields)
        } catch (e: IOException) {
            e.printStackTrace()
        }
    }

    private fun restore(
        target: Path, record: File, backup: File, fields: Properties, written: ByteArray? = null
    ) {
        val limit = maxOf(fields.getProperty("size").toLong(), fields.getProperty("new").substringBefore(':').toLong())
        val seen = FileSnapshot.existing(target)
        val current = try {
            target.newInputStream().use { fingerprint(it, limit) }
        } catch (_: java8.nio.file.NoSuchFileException) {
            null
        }
        if (current != fields.getProperty("new") && current != fields.getProperty("old")) {
            val size = current?.substringBefore(':')?.toLong()
            val isOurPartialWrite = written != null && size != null && size < written.size &&
                written.inputStream(0, size.toInt()).use { fingerprint(it) } == current
            if (!isOurPartialWrite) {
                // A partial save and a later external edit cannot be distinguished after a crash.
                keep(record, backup, fields, IOException("Target changed: $target"))
                return
            }
            if (FileInputStream(backup).use { fingerprint(it) } != fields.getProperty("old")) {
                throw IOException("Cannot read the complete recovery copy: $backup")
            }
            FileInputStream(backup).use { input ->
                LinuxCopyMove.withLocalNameLock(target) {
                    if (seen == null) throw FileInUseException(target.toString())
                    seen.checkWritten(target) {
                        if (target.newInputStream().use { fingerprint(it, limit) } != current) {
                            throw FileInUseException(target.toString())
                        }
                    }
                    target.newOutputStream()
                }.use { output ->
                    input.copyTo(output)
                    ForeignCopyMove.syncIfLocal(output)
                }
            }
            verify(target, fields.getProperty("old")) {
                try {
                    target.setLastModifiedTime(FileTime.fromMillis(fields.getProperty("time").toLong()))
                } catch (_: UnsupportedOperationException) {
                    // Some document providers cannot set modification times.
                }
                finish(record, backup)
            }
        } else {
            verify(target, checkNotNull(current)) { finish(record, backup) }
        }
    }

    private fun verify(target: Path, expected: String, finish: () -> Unit) {
        val before = FileSnapshot.read(target)
        val size = expected.substringBefore(':').toLong()
        fun checkContent() {
            if (target.newInputStream().use { fingerprint(it, size) } != expected) {
                throw IOException("Incomplete write: $target")
            }
        }
        checkContent()
        if (target is LinuxPath) LinuxCopyMove.syncFile(target.toByteString())
        LinuxCopyMove.withLocalNameLock(target) {
            before.checkWritten(target, ::checkContent)
            finish()
        }
    }

    private fun keep(record: File, backup: File, fields: Properties, cause: Exception) {
        var journalFailed = false
        try {
            fields.setProperty("kept", "true")
            writeRecord(record, fields)
        } catch (e: Exception) {
            cause.addSuppressed(e)
            journalFailed = true
        }
        try {
            notifyKept(backup)
        } catch (e: Exception) {
            cause.addSuppressed(e)
        }
        if (journalFailed) throw JournalException(cause)
    }

    private fun finish(record: File, backup: File) {
        if (!record.delete() && record.exists()) throw IOException("Cannot remove $record")
        LinuxCopyMove.syncDirectoryOf(record.path, requireSync = true)
        if (!backup.delete() && backup.exists()) throw IOException("Cannot remove $backup")
    }

    private fun readRecord(record: File): Properties = Properties().apply {
        FileInputStream(record).use { load(it) }
    }

    private fun writeRecord(record: File, fields: Properties) {
        val temporary = File(record.path + ".new")
        FileOutputStream(temporary).use {
            fields.store(it, null)
            it.fd.sync()
        }
        if (!temporary.renameTo(record)) throw IOException("Cannot rename $temporary to $record")
        LinuxCopyMove.syncDirectoryOf(record.path, requireSync = true)
    }

    private fun notifyKept(backup: File) {
        if (!notified.add(backup.path)) return
        try {
            val context = application
            val message = context.getString(R.string.file_job_write_recovery_kept_format, backup.path)
            mainExecutor.execute { context.showToast(message, Toast.LENGTH_LONG) }
            val notification = backgroundActivityStartNotificationTemplate.createBuilder(context)
                .setOngoing(false)
                .setOnlyAlertOnce(true)
                .setContentTitle(context.getString(R.string.file_job_write_error_title))
                .setContentText(message)
                .setStyle(NotificationCompat.BigTextStyle().bigText(message))
                .setContentIntent(PendingIntent.getActivity(
                    context, backup.path.hashCode(), FileListActivity.createPrivateLaunchIntent(Paths.get(directory.path)),
                    PendingIntent.FLAG_IMMUTABLE
                ))
                .build()
            NotificationManagerCompat.from(context).notify(backup.path, NotificationIds.FILE_JOB_INTERRUPTED, notification)
        } catch (e: Exception) {
            notified -= backup.path
            throw e
        }
    }

    private class JournalException(cause: Exception) : IOException(cause)

    companion object {
        private val writing = ConcurrentHashMap<Path, Thread>()

        // Normalize only the reservation key. The provider still resolves the original path.
        private fun Path.reservationKey() = if (this is ByteStringListPath<*>) normalize() else this

        fun <T> withReservation(target: Path, action: () -> T): T {
            val key = target.reservationKey()
            val owner = LinuxCopyMove.withNameLock { writing.putIfAbsent(key, Thread.currentThread()) }
            if (owner == Thread.currentThread()) return action()
            if (owner != null) throw FileInUseException(target.toString())
            try {
                return action()
            } finally {
                writing.remove(key)
            }
        }

        fun hasWriterUnder(folder: java.nio.file.Path) =
            writing.isNotEmpty() && hasWriterUnder(Paths.get(folder.toString()))

        fun hasWriterUnder(folder: Path) = writing.keys.any {
            it.isLinuxPath && it.startsWith(folder) && (it != folder || writing[it] != Thread.currentThread())
        }

        fun requireAvailable(path: Path) {
            val owner = writing[path.reservationKey()]
            if (owner != null && owner != Thread.currentThread()) throw FileInUseException(path.toString())
        }

        private const val MAX_SIZE = 16L * 1024 * 1024
    }
}

internal val inPlaceWrites: InPlaceWriteJournal by lazy {
    InPlaceWriteJournal(File(application.noBackupFilesDir, "in-place-writes"))
}

internal fun fingerprint(input: InputStream, limit: Long = Long.MAX_VALUE): String {
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(64 * 1024)
    var size = 0L
    while (true) {
        if (Thread.interrupted()) throw InterruptedIOException()
        val read = input.read(buffer)
        if (read < 0) break
        size += read
        if (size > limit) throw IOException("File exceeds the recorded size")
        digest.update(buffer, 0, read)
    }
    return "$size:" + digest.digest().joinToString("") { "%02x".format(it) }
}
