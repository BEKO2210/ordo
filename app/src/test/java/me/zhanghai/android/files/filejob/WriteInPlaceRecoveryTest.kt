/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import android.net.Uri
import android.os.Looper
import android.system.ErrnoException
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.spyk
import io.mockk.unmockkStatic
import java.io.File
import java.io.IOException
import java.net.URI
import java.util.Properties
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit
import java8.nio.file.AccessDeniedException
import me.zhanghai.android.files.R
import me.zhanghai.android.files.backup.BackupStatus
import me.zhanghai.android.files.backup.BackupStatusLiveData
import me.zhanghai.android.files.filelist.FileListActivity
import me.zhanghai.android.files.filelist.FileListLaunchActivity
import me.zhanghai.android.files.filelist.FileListOrigin
import me.zhanghai.android.files.provider.common.DelegateOutputStream
import me.zhanghai.android.files.provider.common.InPlaceWriteJournal
import me.zhanghai.android.files.provider.common.inPlaceWrites
import me.zhanghai.android.files.provider.linux.ShadowFolderSync
import me.zhanghai.android.files.provider.linux.ShadowSyscall
import me.zhanghai.android.files.provider.linux.SYSCALL_PACKAGE
import me.zhanghai.android.files.provider.linux.SyscallLog
import me.zhanghai.android.files.testing.idleMainUntil
import me.zhanghai.android.files.theme.night.NightModeHelper
import me.zhanghai.android.files.util.extraPath
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode

@Config(shadows = [ShadowFolderSync::class, ShadowSyscall::class], instrumentedPackages = [SYSCALL_PACKAGE])
@LooperMode(LooperMode.Mode.PAUSED)
class WriteInPlaceRecoveryTest : FileJobTestBase() {
    private lateinit var recovery: File

    @Before
    fun prepareRecovery() {
        SyscallLog.reset()
        val executor = FileJobService::class.java.getDeclaredField("executorService").apply { isAccessible = true }
            .get(controller.get()) as ExecutorService
        executor.shutdown()
        assertTrue(executor.awaitTermination(20, TimeUnit.SECONDS))
        recovery = File(RuntimeEnvironment.getApplication().noBackupFilesDir, "test-in-place")
        assertTrue(recovery.mkdirs() || recovery.isDirectory)
        mockkStatic("me.zhanghai.android.files.provider.common.InPlaceWriteJournalKt")
        every { inPlaceWrites } returns InPlaceWriteJournal(recovery)
        fs.beforeCreate = { throw AccessDeniedException(it.toString()) }
    }

    @After
    fun removeRecovery() {
        SyscallLog.reset()
        unmockkStatic("me.zhanghai.android.files.provider.common.InPlaceWriteJournalKt")
        if (::recovery.isInitialized) recovery.deleteRecursively()
    }

    @Test
    fun backupVerificationAndInPlaceWriteLeaveOtherNamesFree() {
        val target = file("saved.txt", "original")
        fs.beforeRead = { assertFalse(me.zhanghai.android.files.provider.linux.LinuxCopyMove.nameLock.isHeldByCurrentThread) }
        fs.wrapOutput = { _, output ->
            assertFalse(me.zhanghai.android.files.provider.linux.LinuxCopyMove.nameLock.isHeldByCurrentThread)
            output
        }
        WriteFileJob(target.path(), "modified".toByteArray(), null).runJobOk()
        assertEquals("modified", target.readText())
        assertTrue(backups().isEmpty())
    }

    @Test
    fun lateTimeDuringBackupOrBeforeWriteAcceptsOnlyMatchingBytes() {
        for (read in 1..2) {
            val target = file("late-$read.txt", "original")
            var reads = 0
            fs.beforeRead = {
                if (++reads == read) assertTrue(target.setLastModified(target.lastModified() + 60_000))
            }
            inPlaceWrites.write(target.path(), "modified".toByteArray()) { target.writeText("modified") }
            assertEquals("modified", target.readText())
            assertTrue(backups().isEmpty())
        }
    }

    @Test
    fun anEditAfterBackupVerificationStillPreventsWriting() {
        val target = file("changed.txt", "original")
        var stats = 0
        fs.beforeReadAttributes = {
            if (++stats == 3) {
                val time = target.lastModified()
                target.writeText("external")
                assertTrue(target.setLastModified(time + 60_000))
            }
        }
        assertThrows(IOException::class.java) {
            inPlaceWrites.write(target.path(), "modified".toByteArray()) { target.writeText("modified") }
        }
        assertEquals("external", target.readText())
    }

    @Test
    fun lateMetadataAfterCloseNeedsOneMoreMatchingRead() {
        val target = file("cloud.txt", "original")
        var reads = 0
        fs.beforeRead = {
            if (target.readText() == "modified") {
                ++reads
                assertTrue(target.setLastModified(target.lastModified() + 60_000))
            }
        }
        inPlaceWrites.write(target.path(), "modified".toByteArray()) { target.writeText("modified") }
        assertEquals(2, reads)
        assertTrue(backups().isEmpty())
    }

    @Test
    fun lateMetadataDuringRollbackStillRestoresTheVerifiedPartialWrite() {
        val target = file("cloud.txt", "original")
        var partialReads = 0
        fs.beforeRead = {
            if (target.readText() == "mod") {
                ++partialReads
                assertTrue(target.setLastModified(target.lastModified() + 60_000))
            }
        }
        assertThrows(IOException::class.java) {
            inPlaceWrites.write(target.path(), "modified".toByteArray()) {
                target.writeText("mod")
                throw IOException("short write")
            }
        }
        assertEquals(2, partialReads)
        assertEquals("original", target.readText())
        assertTrue(backups().isEmpty())
    }

    @Test
    fun providerStatsDuringSaveAndRollbackNeverHoldTheNameLock() {
        val target = file("cloud.txt", "original")
        fs.beforeReadAttributes = {
            assertFalse(me.zhanghai.android.files.provider.linux.LinuxCopyMove.nameLock.isHeldByCurrentThread)
        }
        assertThrows(IOException::class.java) {
            inPlaceWrites.write(target.path(), "modified".toByteArray()) {
                target.writeText("mod")
                throw IOException("short write")
            }
        }
        assertEquals("original", target.readText())
        assertTrue(backups().isEmpty())
    }

    private fun restart() = InPlaceWriteJournal(recovery).recover { fs.path(File(URI(it).path)) }

    private fun backups() = recovery.listFiles()!!.filter { it.name.endsWith(".old") }

    @Test
    fun aKilledSaveKeepsBothThePartialFileAndTheSyncedOriginalOnTheNextStart() {
        val target = file("note.txt", "original")
        val originalTime = target.lastModified()
        fs.wrapOutput = { _, output ->
            assertEquals("original", backups().single().readText())
            val record = recovery.listFiles()!!.single { it.name.endsWith(".record") }
            val fields = Properties().apply { record.inputStream().use { load(it) } }
            assertEquals("8", fields.getProperty("size"))
            assertTrue(fields.getProperty("target").contains("note.txt"))
            assertEquals(originalTime.toString(), fields.getProperty("time"))
            object : DelegateOutputStream(output) {
                override fun write(bytes: ByteArray, offset: Int, length: Int) {
                    output.write(bytes, offset, minOf(3, length))
                    throw Killed()
                }
            }
        }

        assertThrows(Killed::class.java) {
            WriteFileJob(target.path(), "modified".toByteArray(), null).runJob()
        }
        assertEquals("mod", target.readText())
        fs.wrapOutput = { _, output -> output }

        restart()

        assertEquals("mod", target.readText())
        assertEquals("original", backups().single().readText())
        val fields = Properties().apply {
            recovery.listFiles()!!.single { it.name.endsWith(".record") }.inputStream().use { load(it) }
        }
        assertEquals("true", fields.getProperty("kept"))
    }

    @Test
    @Config(sdk = [25])
    fun androidSevenRecoveryNotificationOpensThePrivateBackupDirectory() {
        val context = RuntimeEnvironment.getApplication()
        NightModeHelper.initialize(context)
        val backup = File(recovery, "save-test.old").apply { writeText("original") }
        val target = file("note.txt", "mod")
        File(recovery, "save-test.old.record").writeText("target=${target.toURI()}\nkept=true\n")
        restart()

        val manager = context.getSystemService(android.app.NotificationManager::class.java)
        val notification = manager.activeNotifications.single { it.tag == backup.path }.notification
        val intent = shadowOf(notification.contentIntent).savedIntent
        assertEquals(FileListLaunchActivity::class.java.name, intent.component!!.className)
        val launch = Robolectric.buildActivity(FileListLaunchActivity::class.java, intent).create()
        try {
            idleMainUntil { launch.get().isFinishing }
            val opened = checkNotNull(shadowOf(launch.get()).nextStartedActivity)
            assertEquals(FileListActivity::class.java.name, opened.component!!.className)
            assertTrue(FileListOrigin.admit(opened).second)
            assertEquals(recovery.path, opened.extraPath.toString())
        } finally {
            launch.destroy()
        }
    }

    @Test
    fun aKilledSaveKeepsTheCompleteNewContentEvenWhenItsSizeDidNotChange() {
        val target = file("note.txt", "original")
        fs.wrapOutput = { _, output ->
            object : DelegateOutputStream(output) {
                override fun close() {
                    super.close()
                    throw Killed()
                }
            }
        }

        assertThrows(Killed::class.java) {
            WriteFileJob(target.path(), "modified".toByteArray(), null).runJob()
        }
        fs.wrapOutput = { _, output -> output }
        restart()

        assertEquals("modified", target.readText())
        assertTrue(recovery.list()!!.isEmpty())
    }

    @Test
    fun aFailedRollbackKeepsTheCopyAndNeverOverwritesALaterSave() {
        val target = file("note.txt", "original")
        fs.wrapOutput = { _, output -> FailingAfter(output, 3) }
        val prompts = ScriptedPrompts().apply { answerErrors(FileJobErrorAction.NEGATIVE) }

        WriteFileJob(target.path(), "modified".toByteArray(), null).runJobOk(prompts)

        assertEquals(1, prompts.errors.size)
        val backup = backups().single()
        assertEquals("original", backup.readText())
        target.writeText("a later save")
        fs.wrapOutput = { _, output -> output }
        restart()
        assertEquals("a later save", target.readText())
        assertEquals("original", backup.readText())
        val manager = RuntimeEnvironment.getApplication().getSystemService(android.app.NotificationManager::class.java)
        assertTrue(manager.activeNotifications.any {
            it.notification.extras.getCharSequence(android.app.Notification.EXTRA_TEXT).toString().contains(backup.path)
        })
    }

    @Test
    fun noRoomForTheRecoveryCopyFailsBeforeOpeningTheOriginalForWriting() {
        val target = file("note.txt", "original")
        val fullDirectory = spyk(recovery)
        every { fullDirectory.usableSpace } returns 1L
        every { inPlaceWrites } returns InPlaceWriteJournal(fullDirectory)
        var opened = false
        fs.wrapOutput = { _, output -> opened = true; output }
        val prompts = ScriptedPrompts().apply {
            onError = { _, message ->
                assertTrue(message.contains(RuntimeEnvironment.getApplication().getString(R.string.file_job_reason_full)))
                ErrorResult(FileJobErrorAction.NEGATIVE, false)
            }
        }

        WriteFileJob(target.path(), "modified".toByteArray(), null).runJobOk(prompts)

        assertFalse(opened)
        assertEquals("original", target.readText())
        assertEquals(1, prompts.errors.size)
    }

    @Test
    fun anUnsyncedJournalNeverAllowsTheOriginalToBeOpenedForWriting() {
        val target = file("note.txt", "original")
        var opened = false
        fs.wrapOutput = { _, output -> opened = true; output }
        SyscallLog.before = {
            if (it == "fsync ${recovery.path}") throw ErrnoException("fsync", android.system.OsConstants.EINVAL)
        }
        val prompts = ScriptedPrompts().apply { answerErrors(FileJobErrorAction.NEGATIVE) }

        WriteFileJob(target.path(), "modified".toByteArray(), null).runJobOk(prompts)

        assertFalse(opened)
        assertEquals("original", target.readText())
        assertEquals(1, prompts.errors.size)
        assertEquals("original", backups().single().readText())
    }

    @Test
    fun aRecoveryFailureFinishesTheSaveCallbackAndBackupScreensWithoutStartingTheirWork() {
        val target = file("note.txt", "original")
        val journal = mockk<InPlaceWriteJournal>()
        every { journal.recover(any()) } throws IOException("Recovery unavailable")
        every { inPlaceWrites } returns journal
        val completed = mutableListOf<Boolean>()

        WriteFileJob(target.path(), "modified".toByteArray(), { completed += it }).runJob()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(listOf(false), completed)
        assertEquals("original", target.readText())
        val uri = Uri.fromFile(target)
        val jobs = listOf(
            BackupJob(listOf(target.path()), false, uri, null),
            RestorePreviewJob(uri, null),
            RestoreBackupJob(uri, null, 1, 8, 0)
        )
        try {
            for (job in jobs) {
                BackupStatusLiveData.value = when (job) {
                    is BackupJob -> BackupStatus.Running(job.id, -1, null)
                    is RestorePreviewJob -> BackupStatus.RestoreChecking(job.id, uri)
                    else -> BackupStatus.RestoreRunning(job.id, 0, null)
                }
                job.runJob()
                shadowOf(Looper.getMainLooper()).idle()
                val status = BackupStatusLiveData.value
                assertTrue(status is BackupStatus.Failed || status is BackupStatus.RestoreFailed)
                assertEquals("original", target.readText())
            }
        } finally {
            BackupStatusLiveData.value = BackupStatus.Idle
        }
    }

    @Test
    fun recoveryNeverOverwritesAnUnknownLaterVersionOrRecreatesADeletedFile() {
        for (replacement in listOf<String?>("external", "new", null)) {
            val target = file("note-${replacement ?: "deleted"}.txt", "original")
            fs.wrapOutput = { _, output ->
                object : DelegateOutputStream(output) {
                    override fun write(bytes: ByteArray, offset: Int, length: Int) {
                        output.write(bytes, offset, minOf(3, length))
                        throw Killed()
                    }
                }
            }
            assertThrows(Killed::class.java) {
                WriteFileJob(target.path(), "modified".toByteArray(), null).runJob()
            }
            if (replacement == null) assertTrue(target.delete()) else target.writeText(replacement)
            fs.wrapOutput = { _, output -> output }

            restart()

            if (replacement == null) assertFalse(target.exists()) else assertEquals(replacement, target.readText())
            assertTrue(backups().all { it.readText() == "original" })
        }
        assertEquals(3, backups().size)
    }

    @Test
    fun unreliableMetadataCannotAcceptARecoveryCopyOfAnEarlierVersion() {
        val target = file("note.txt", "original")
        fs.wrapAttributes = { attributes ->
            object : java8.nio.file.attribute.BasicFileAttributes by attributes,
                me.zhanghai.android.files.provider.common.ReportedFileMetadata {
                override val reportedSize: Long? = null
                override val hasLastModifiedTime: Boolean = false
                override fun size() = 0L
                override fun lastModifiedTime() = java8.nio.file.attribute.FileTime.fromMillis(0)
            }
        }
        var firstRead = true
        fs.wrapInput = { input ->
            if (!firstRead) input else {
                firstRead = false
                object : java.io.FilterInputStream(input) {
                    override fun close() {
                        super.close()
                        target.writeText("external")
                    }
                }
            }
        }
        var opened = false
        fs.wrapOutput = { _, output -> opened = true; output }
        val prompts = ScriptedPrompts().apply { answerErrors(FileJobErrorAction.NEGATIVE) }

        WriteFileJob(target.path(), "modified".toByteArray(), null).runJobOk(prompts)

        assertFalse(opened)
        assertEquals("external", target.readText())
        assertEquals(1, prompts.errors.size)
        assertTrue(backups().isEmpty())
    }

    @Test
    fun aRecordThatCannotBeMarkedKeptDoesNotBlockTheRemainingRecoveryRecords() {
        val first = file("first.txt", "original")
        val second = file("second.txt", "original")
        fs.wrapOutput = { _, output ->
            object : DelegateOutputStream(output) {
                override fun close() {
                    super.close()
                    throw Killed()
                }
            }
        }
        for (target in listOf(first, second)) {
            assertThrows(Killed::class.java) {
                WriteFileJob(target.path(), "modified".toByteArray(), null).runJob()
            }
        }
        first.writeText("external")
        fs.wrapOutput = { _, output -> output }
        val failedRecord = recovery.listFiles()!!.filter { it.name.endsWith(".record") }.single {
            Properties().apply { it.inputStream().use { load(it) } }.getProperty("target").contains("first.txt")
        }
        val laterRecord = recovery.listFiles()!!.single { it.name.endsWith(".record") && it != failedRecord }
        val directory = spyk(recovery)
        every { directory.listFiles() } returns arrayOf(failedRecord, laterRecord)
        var syncFailures = 2
        SyscallLog.before = {
            if (it == "fsync ${recovery.path}" && syncFailures-- > 0) {
                throw ErrnoException("fsync", android.system.OsConstants.EIO)
            }
        }
        mockkStatic(androidx.core.app.NotificationManagerCompat::class)
        try {
            every { androidx.core.app.NotificationManagerCompat.from(any()) } throws IllegalStateException("Unavailable")
            InPlaceWriteJournal(directory).recover { fs.path(File(URI(it).path)) }
        } finally {
            unmockkStatic(androidx.core.app.NotificationManagerCompat::class)
        }

        assertEquals("external", first.readText())
        assertEquals("modified", second.readText())
        assertFalse(laterRecord.exists())
        assertEquals("original", File(recovery, failedRecord.name.removeSuffix(".record")).readText())
    }

    private class Killed : Error()
}
