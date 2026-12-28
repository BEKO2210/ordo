/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import android.net.Uri
import android.os.Environment
import android.os.Looper
import android.provider.DocumentsContract
import io.mockk.every
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import java8.nio.file.Paths
import me.zhanghai.android.files.R
import me.zhanghai.android.files.backup.BackupStatus
import me.zhanghai.android.files.backup.BackupStatusLiveData
import me.zhanghai.android.files.app.defaultSharedPreferences
import me.zhanghai.android.files.backup.deleteUnfinishedBackup
import me.zhanghai.android.files.backup.markBackupFinished
import me.zhanghai.android.files.backup.markBackupUnfinished
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.robolectric.Shadows.shadowOf

/**
 * What backup, restore check and restore report to the backup screen when they stop before the archive is written
 * or read: nothing to back up, a backup file that cannot be opened, cancel and the time limit, and a screen that
 * moved on.
 */
class BackupRestoreJobTest : FileJobTestBase() {
    private lateinit var storage: File

    @Before
    fun setUp() {
        mockkStatic(Paths::class)
        every { Paths.get(any<String>(), *anyVararg<String>()) } answers { fs.getPath(firstArg()) }
        @Suppress("DEPRECATION")
        storage = Environment.getExternalStorageDirectory().apply { mkdirs() }
        BackupStatusLiveData.value = BackupStatus.Idle
    }

    @After
    fun tearDown() {
        unmockkStatic(Paths::class)
        BackupStatusLiveData.value = BackupStatus.Idle
        storage.listFiles()?.forEach { it.deleteRecursively() }
    }

    private fun status(): BackupStatus {
        shadowOf(Looper.getMainLooper()).idle()
        return BackupStatusLiveData.value!!
    }

    private fun missingUri(name: String): Uri = Uri.fromFile(File(folder.root, name))

    /** Runs [job] the way FileJobService.backup() starts it: the screen already shows this job. */
    private fun BackupJob.runShown() {
        BackupStatusLiveData.value = BackupStatus.Running(id, -1, null)
        runJobOk()
    }

    private fun backup(vararg folders: File, target: Uri = missingUri("backup.zip")): BackupJob =
        BackupJob(folders.map { it.path() }, includeVault = false, target = target, password = null)

    @Test(timeout = 60_000)
    fun startAfterAKillDeletesOnlyTheRecordedHalfBackup() {
        mockkStatic(DocumentsContract::class)
        try {
            every { DocumentsContract.deleteDocument(any(), any()) } answers { File(secondArg<Uri>().path!!).delete() }
            val half = file("half.zip", "PK\u0003\u0004 cut off")
            val complete = File(folder.root, "complete.zip").apply {
                ZipOutputStream(outputStream()).use { it.putNextEntry(ZipEntry("a.txt")); it.write(1) }
            }
            val other = file("other.zip", "not recorded")

            markBackupUnfinished(Uri.fromFile(half))
            deleteUnfinishedBackup()
            assertFalse(half.exists())

            // Cut off after a ZIP it holds: the end of that one is not the end of the backup.
            val withZip = File(folder.root, "with-zip.zip").apply {
                writeBytes("PK\u0003\u0004".toByteArray() + complete.readBytes() + " cut off".toByteArray())
            }
            markBackupUnfinished(Uri.fromFile(withZip))
            deleteUnfinishedBackup()
            assertFalse(withZip.exists())

            // The same when the inner ZIP's end record is the last thing the cut-off backup wrote.
            val withZipAtEnd = File(folder.root, "with-zip-at-end.zip").apply {
                writeBytes("PK\u0003\u0004".toByteArray() + complete.readBytes())
            }
            markBackupUnfinished(Uri.fromFile(withZipAtEnd))
            deleteUnfinishedBackup()
            assertFalse(withZipAtEnd.exists())

            // An address made up to look like two: the second is not deleted.
            val victim = file("victim.zip", "PK\u0003\u0004 cut off")
            markBackupUnfinished(Uri.parse("content://evil/a\n${Uri.fromFile(victim)}\",\"${Uri.fromFile(victim)}"))
            deleteUnfinishedBackup()
            assertTrue(victim.exists())

            // As 1.3.8 wrote it.
            val older = file("older.zip", "PK\u0003\u0004 cut off")
            defaultSharedPreferences.edit().putString("backup_unfinished_target", Uri.fromFile(older).toString()).commit()
            deleteUnfinishedBackup()
            assertFalse(older.exists())

            // A provider may also refuse without an exception: tried again at the next start.
            val refused = file("refused.zip", "PK\u0003\u0004 cut off")
            markBackupUnfinished(Uri.fromFile(refused))
            every { DocumentsContract.deleteDocument(any(), any()) } returns false
            deleteUnfinishedBackup()
            every { DocumentsContract.deleteDocument(any(), any()) } answers { File(secondArg<Uri>().path!!).delete() }
            deleteUnfinishedBackup()
            assertFalse(refused.exists())

            // The stick it lies on is not plugged in at the next start: the one after that deletes it.
            val away = file("away.zip", "PK\u0003\u0004 cut off")
            val pulledOut = File(folder.root, "pulled-out")
            markBackupUnfinished(Uri.fromFile(away))
            assertTrue(away.renameTo(pulledOut))
            deleteUnfinishedBackup()
            // A backup elsewhere in the meantime does not make Ordo forget it.
            val elsewhere = file("elsewhere.zip", "whole")
            markBackupUnfinished(Uri.fromFile(elsewhere))
            markBackupFinished(Uri.fromFile(elsewhere))
            assertTrue(pulledOut.renameTo(away))
            deleteUnfinishedBackup()
            assertFalse(away.exists())

            // A kill right after the backup was closed: the record is still there, the ZIP is whole.
            markBackupUnfinished(Uri.fromFile(complete))
            deleteUnfinishedBackup()
            assertTrue(complete.exists())

            // A whole ZIP64 backup stays too, even though its 32-bit end-record fields are saturated.
            val zip64 = File(folder.root, "zip64.zip")
            writeZip64Archive(zip64)
            markBackupUnfinished(Uri.fromFile(zip64))
            deleteUnfinishedBackup()
            assertTrue(zip64.exists())

            // A finished backup leaves no record behind.
            markBackupUnfinished(Uri.fromFile(other))
            markBackupFinished(Uri.fromFile(other))
            deleteUnfinishedBackup()
            assertTrue(other.exists())
        } finally {
            unmockkStatic(DocumentsContract::class)
        }
    }

    private fun writeZip64Archive(file: File) {
        val standard = java.io.ByteArrayOutputStream().also { output ->
            ZipOutputStream(output).use { zip ->
                zip.putNextEntry(ZipEntry("a.txt"))
                zip.write(1)
            }
        }.toByteArray()
        val endOffset = standard.size - 22
        val source = ByteBuffer.wrap(standard).order(ByteOrder.LITTLE_ENDIAN)
        val entries = source.getShort(endOffset + 10).toLong() and 0xFFFFL
        val centralSize = source.getInt(endOffset + 12).toLong() and 0xFFFFFFFFL
        val centralOffset = source.getInt(endOffset + 16).toLong() and 0xFFFFFFFFL
        val base = standard.copyOf(endOffset)
        val zip64Offset = base.size.toLong()
        val archive = ByteBuffer.allocate(base.size + 56 + 20 + 22).order(ByteOrder.LITTLE_ENDIAN)
        archive.put(base)
        archive.putInt(0x06064b50)
        archive.putLong(44)
        archive.putShort(45)
        archive.putShort(45)
        archive.putInt(0)
        archive.putInt(0)
        archive.putLong(entries)
        archive.putLong(entries)
        archive.putLong(centralSize)
        archive.putLong(centralOffset)
        archive.putInt(0x07064b50)
        archive.putInt(0)
        archive.putLong(zip64Offset)
        archive.putInt(1)
        archive.putInt(0x06054b50)
        archive.putShort(0)
        archive.putShort(0)
        archive.putShort(0xFFFF.toShort())
        archive.putShort(0xFFFF.toShort())
        archive.putInt(-1)
        archive.putInt(-1)
        archive.putShort(0)
        file.writeBytes(archive.array())
    }

    @Test
    fun nothingToBackUpFailsWithoutDetail() {
        val empty = File(storage, "Empty").apply { mkdirs() }

        backup(empty).runShown()

        val failed = status() as BackupStatus.Failed
        assertNull(failed.detail)
        assertNull(failed.message)
        assertEquals(false, failed.isLarge)
    }

    @Test
    fun appDataAndNamesTheRestoreRefusesAreNeverBackedUp() {
        // Only files a restore would refuse: app data and a name with a backslash.
        file("Android/data/app/a.txt", parent = storage)
        file("Docs/bad\\name.txt", parent = storage)

        backup(storage).runShown()

        assertNull((status() as BackupStatus.Failed).detail)
    }

    @Test
    fun cancelledBackupReturnsTheScreenToIdle() {
        file("DCIM/a.jpg", parent = storage)
        val job = backup(File(storage, "DCIM"))
        BackupStatusLiveData.value = BackupStatus.Running(job.id, -1, null)

        Thread.currentThread().interrupt()
        job.runJobOk()

        assertTrue(status() is BackupStatus.Idle)
    }

    @Test
    fun backupStoppedByTheTimeLimitSaysSo() {
        file("DCIM/a.jpg", parent = storage)
        controller.get().onTimeout(0, 0)
        val job = backup(File(storage, "DCIM"))
        BackupStatusLiveData.value = BackupStatus.Running(job.id, -1, null)

        Thread.currentThread().interrupt()
        job.runJobOk()

        assertEquals(string(R.string.file_job_timeout_message), (status() as BackupStatus.Failed).message)
    }

    @Test
    fun backupWhoseScreenMovedOnPostsNothing() {
        val job = backup(File(storage, "Empty").apply { mkdirs() })
        BackupStatusLiveData.value = BackupStatus.Running(job.id + 1, -1, null)

        job.runJobOk()

        // Its progress may still arrive (the screen ignores a job it no longer shows), its result does not.
        assertFalse(status() is BackupStatus.Failed)
    }

    @Test
    fun checkOfABackupThatCannotBeOpenedFailsWithAReadError() {
        val source = missingUri("gone.zip")
        val job = RestorePreviewJob(source, null)
        BackupStatusLiveData.value = BackupStatus.RestoreChecking(job.id, source)

        job.runJobOk()

        val failed = status() as BackupStatus.RestoreFailed
        assertEquals(source, failed.source)
        assertEquals(false, failed.passwordRequired)
        assertEquals(string(R.string.restore_error_read_archive), failed.message)
    }

    @Test
    fun checkWhoseScreenMovedOnPostsNothing() {
        val source = missingUri("gone.zip")
        val job = RestorePreviewJob(source, null)
        BackupStatusLiveData.value = BackupStatus.RestoreChecking(job.id + 1, source)

        job.runJobOk()

        assertEquals(job.id + 1, (status() as BackupStatus.RestoreChecking).jobId)
    }

    @Test
    fun cancelledCheckReturnsTheScreenToIdle() {
        val source = missingUri("gone.zip")
        val job = RestorePreviewJob(source, null)
        BackupStatusLiveData.value = BackupStatus.RestoreChecking(job.id, source)

        Thread.currentThread().interrupt()
        job.runJobOk()

        assertTrue(status() is BackupStatus.Idle)
    }

    private fun restore(source: Uri) = RestoreBackupJob(source, null, 1, 1, 0)

    @Test
    fun restoreOfABackupThatCannotBeOpenedFailsAndRestoresNothing() {
        val source = missingUri("gone.zip")

        restore(source).runJobOk()

        val failed = status() as BackupStatus.RestoreFailed
        assertEquals(source, failed.source)
        assertEquals(string(R.string.restore_error_write), failed.message)
        assertEquals(listOf(0, 0, 0), listOf(failed.restored, failed.skipped, failed.failed))
    }

    @Test
    fun cancelledRestoreSaysItWasCancelled() {
        Thread.currentThread().interrupt()
        restore(missingUri("gone.zip")).runJobOk()

        assertEquals(string(R.string.restore_error_cancelled), (status() as BackupStatus.RestoreFailed).message)
    }

    @Test
    fun restoreStoppedByTheTimeLimitSaysSo() {
        controller.get().onTimeout(0, 0)

        Thread.currentThread().interrupt()
        restore(missingUri("gone.zip")).runJobOk()

        assertEquals(
            string(R.string.file_job_timeout_message), (status() as BackupStatus.RestoreFailed).message
        )
    }
}
