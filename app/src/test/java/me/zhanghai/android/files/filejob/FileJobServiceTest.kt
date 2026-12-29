/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import android.app.NotificationManager
import android.content.Context
import java.io.File
import java.io.InterruptedIOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import me.zhanghai.android.files.app.NotificationIds
import me.zhanghai.android.files.provider.common.PosixFileModeBit
import me.zhanghai.android.files.provider.common.PosixGroup
import me.zhanghai.android.files.provider.common.PosixUser
import me.zhanghai.android.files.testing.idleMainUntil
import me.zhanghai.android.files.testing.resetFileJobService
import me.zhanghai.android.files.testing.runStartedFileJobs
import me.zhanghai.android.files.vault.Vault
import me.zhanghai.android.files.vault.clearVault
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

/** Jobs started the way the app starts them: on the service's worker threads, cancelled by interrupting them. */
class FileJobServiceTest : FileJobTestBase() {
    private val context: Context
        get() = RuntimeEnvironment.getApplication()

    private val big = ByteArray(300_000) { it.toByte() }

    private fun awaitIdle() = idleMainUntil { FileJobService.runningJobCount == 0 }

    /** Starts copying a big file and holds the job inside it until the thread is interrupted. */
    private fun startBlockedCopy(finished: () -> Unit): Pair<File, File> {
        val source = File(dir("src"), "big.bin").apply { writeBytes(big) }
        val target = dir("target")
        val inside = CountDownLatch(1)
        fs.beforeRead = {
            inside.countDown()
            try {
                Thread.sleep(10_000)
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
        FileJobService.copy(listOf(source.path()), target.path(), context, finished)
        assertTrue(inside.await(5, TimeUnit.SECONDS))
        return source to target
    }

    @Test
    fun copyRunsOnTheWorkerAndReportsTheEnd() {
        val source = file("src/a.txt")
        val target = dir("target")
        var finished = false

        FileJobService.copy(listOf(source.path()), target.path(), context) { finished = true }
        idleMainUntil { finished && FileJobService.runningJobCount == 0 }

        assertEquals(mapOf("a.txt" to "src/a.txt"), tree(target))
    }

    /** Waiting for a slow server: the service must be in the foreground before the user leaves Ordo. */
    @Test
    fun aJobThatHasNothingToShowYetStillGetsANotification() {
        val source = file("src/a.txt")
        val target = dir("target")
        val inside = CountDownLatch(1)
        val goOn = CountDownLatch(1)
        fs.beforeRead = { }
        val job = object : FileJob() {
            override fun run() {
                inside.countDown()
                goOn.await(10, TimeUnit.SECONDS)
            }
        }
        // Starts the service.
        FileJobService.copy(listOf(source.path()), target.path(), context) {}
        idleMainUntil { FileJobService.runningJobCount == 0 }
        FileJobService::class.java.getDeclaredMethod("startJob", FileJob::class.java).apply { isAccessible = true }
            .invoke(controller.get(), job)
        assertTrue(inside.await(5, TimeUnit.SECONDS))
        shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(1_100))
        assertEquals(job.id, shadowOf(controller.get()).lastForegroundNotificationId)
        goOn.countDown()
        awaitIdle()
    }

    /** Android 12+ refuses a foreground start from the background: the job goes on with a plain notification. */
    @Test
    fun aRefusedForegroundStartDoesNotEndTheJob() {
        val service = io.mockk.mockk<android.app.Service>(relaxed = true)
        io.mockk.every { service.startForeground(any(), any()) } throws IllegalStateException("not allowed")
        val manager = me.zhanghai.android.files.util.ForegroundNotificationManager(service)
        val notification = android.app.Notification.Builder(context, "file_job").build()
        manager.notify(7, notification)
        val posted = context.getSystemService(NotificationManager::class.java)
        assertNotNull(shadowOf(posted).getNotification(7))
        manager.cancel(7)
        assertEquals(null, shadowOf(posted).getNotification(7))
    }

    @Test
    fun cancelFromTheNotificationStopsTheCopyWithoutAHalfFile() {
        var finished = false
        val (source, target) = startBlockedCopy { finished = true }
        // The progress notification carries the job id, its cancel button sends it to FileJobReceiver.
        val jobId = shadowOf(controller.get()).lastForegroundNotificationId

        FileJobReceiver().onReceive(context, FileJobReceiver.createIntent(jobId))
        idleMainUntil { finished && FileJobService.runningJobCount == 0 }

        assertEquals(emptyMap<String, String>(), tree(target))
        assertArrayEquals(big, source.readBytes())
    }

    @Test
    fun timeoutStopsTheServiceTellsTheUserAndCancelsTheCopy() {
        var finished = false
        val (source, target) = startBlockedCopy { finished = true }
        val service = controller.get()

        service.onTimeout(1, 0)
        controller.destroy()
        idleMainUntil { finished }

        assertTrue(service.isTimedOut)
        val notificationManager = context.getSystemService(NotificationManager::class.java)
        assertNotNull(shadowOf(notificationManager).getNotification(NotificationIds.FILE_JOB_TIMEOUT))
        assertEquals(emptyMap<String, String>(), tree(target))
        assertArrayEquals(big, source.readBytes())
        controller = Robolectric.buildService(FileJobService::class.java).create()
    }

    private val notificationManager: NotificationManager
        get() = context.getSystemService(NotificationManager::class.java)

    private fun shownIds() = notificationManager.activeNotifications.map { it.id }

    /** Reports progress, stays in a read that does not see the interrupt, then reports once more. */
    private class StubbornJob : FileJob() {
        val posted = CountDownLatch(1)
        val release = CountDownLatch(1)
        val postedLate = CountDownLatch(1)

        override fun run() {
            progress()
            posted.countDown()
            while (true) {
                try {
                    release.await()
                    break
                } catch (e: InterruptedException) {
                    // Like a blocking read on a dead network share.
                }
            }
            progress()
            postedLate.countDown()
            throw InterruptedIOException()
        }

        fun progress() = postNotification("Copying", null, null, null, 0, 0, true, true)
    }

    private fun start(job: FileJob) {
        FileJobService::class.java.getDeclaredMethod("startJob", FileJob::class.java).apply { isAccessible = true }
            .invoke(controller.get(), job)
    }

    @Test
    fun cancelRemovesTheNotificationAtOnceAndDropsTheProgressStillInFlight() {
        val job = StubbornJob()
        start(job)
        assertTrue(job.posted.await(5, TimeUnit.SECONDS))
        assertEquals(listOf(job.id), shownIds())

        FileJobReceiver().onReceive(context, FileJobReceiver.createIntent(job.id))
        assertEquals(emptyList<Int>(), shownIds())
        job.release.countDown()
        assertTrue(job.postedLate.await(5, TimeUnit.SECONDS))

        assertEquals(emptyList<Int>(), shownIds())
    }

    @Test
    fun destroyedServiceLeavesNoNotificationWhileAJobStillReportsProgress() {
        val job = StubbornJob()
        start(job)
        assertTrue(job.posted.await(5, TimeUnit.SECONDS))

        controller.destroy()
        assertEquals(emptyList<Int>(), shownIds())
        job.release.countDown()
        assertTrue(job.postedLate.await(5, TimeUnit.SECONDS))

        assertEquals(emptyList<Int>(), shownIds())
        controller = Robolectric.buildService(FileJobService::class.java).create()
    }

    @Test
    fun finishedJobDropsAProgressUpdateThatComesLate() {
        val job = StubbornJob()
        job.release.countDown()
        job.runOn(controller.get())
        assertEquals(emptyList<Int>(), shownIds())

        job.progress()

        assertEquals(emptyList<Int>(), shownIds())
    }

    @Test
    fun normallyFinishingCopyShowsItsProgressAndLeavesNoNotification() {
        val source = File(dir("src"), "big.bin").apply { writeBytes(big) }
        val target = dir("target")
        var shownWhileCopying = emptyList<Int>()
        fs.beforeRead = { shownWhileCopying = shownIds() }
        var finished = false

        FileJobService.copy(listOf(source.path()), target.path(), context) { finished = true }
        idleMainUntil { finished && FileJobService.runningJobCount == 0 }

        assertEquals(1, shownWhileCopying.size)
        assertArrayEquals(big, File(target, "big.bin").readBytes())
        assertEquals(emptyList<Int>(), shownIds())
        val service = shadowOf(controller.get())
        assertTrue(service.isForegroundStopped)
        assertTrue(service.notificationShouldRemoved)
    }

    @Test
    fun progressLeftByAKilledProcessGoesAtProcessStartAndWhenTheServiceStartsButResultsStay() {
        controller.destroy()
        fun leaveBehind() {
            notificationManager.notify(77, fileJobNotificationTemplate.createBuilder(context).build())
            notificationManager.notify(
                NotificationIds.FILE_JOB_TIMEOUT,
                fileJobNotificationTemplate.createBuilder(context).setOngoing(false).build()
            )
        }

        leaveBehind()
        FileJobService.cancelStaleNotifications(context)
        assertEquals(listOf(NotificationIds.FILE_JOB_TIMEOUT), shownIds())

        leaveBehind()
        controller = Robolectric.buildService(FileJobService::class.java).create()
        assertEquals(listOf(NotificationIds.FILE_JOB_TIMEOUT), shownIds())
        assertTrue(shadowOf(controller.get()).isForegroundStopped)
    }

    @Test
    fun jobStartedBeforeTheServiceRunsOnceItIsCreated() {
        controller.destroy()
        val created = File(folder.root, "new.txt")

        FileJobService.create(created.path(), false, context)

        val started = shadowOf(RuntimeEnvironment.getApplication()).nextStartedService
        assertEquals(FileJobService::class.java.name, started.component!!.className)
        assertFalse(created.exists())
        controller = Robolectric.buildService(FileJobService::class.java).create()
        awaitIdle()
        idleMainUntil { created.exists() }
    }

    @Test
    fun failedJobAssertionStillDestroysTheServiceBeforeTheNextJob() {
        controller.destroy()
        val failure = AssertionError("failed job assertion")
        assertSame(failure, assertThrows(AssertionError::class.java) {
            runStartedFileJobs { throw failure }
        })

        val created = File(folder.root, "after-failure.txt")
        FileJobService.create(created.path(), false, context)
        val started = shadowOf(RuntimeEnvironment.getApplication()).nextStartedService
        assertEquals(FileJobService::class.java.name, started?.component?.className)
        assertFalse(created.exists())
        runStartedFileJobs()
        assertTrue(created.exists())
    }

    @Test
    fun resettingQueuedDeleteClearsPendingPathsWithoutRunningItOrOfferingUndo() {
        controller.destroy()
        val original = file("still-here.txt")
        var offeredUndo = false
        FileJobService.delete(listOf(original.path()), context, finished = { offeredUndo = true })
        assertEquals(setOf(original.path()), PendingDeletes.paths)

        resetFileJobService()
        runStartedFileJobs()

        assertTrue(original.exists())
        assertTrue(PendingDeletes.paths.isEmpty())
        assertFalse(offeredUndo)
    }

    @Test
    fun everyEntryPointRunsItsJob() {
        val a = file("a.txt", "a")
        FileJobService.rename(a.path(), "b.txt", context)
        awaitIdle()
        val b = File(folder.root, "b.txt")
        assertEquals("a", b.readText())

        FileJobService.create(File(folder.root, "dir").path(), true, context)
        awaitIdle()
        FileJobService.move(listOf(b.path()), File(folder.root, "dir").path(), context)
        awaitIdle()
        val moved = File(folder.root, "dir/b.txt")
        assertTrue(moved.exists())

        FileJobService.save(moved.path(), File(folder.root, "saved.txt").path(), context)
        awaitIdle()
        var written: Boolean? = null
        FileJobService.write(File(folder.root, "w.txt").path(), "w".toByteArray(), context) { written = it }
        awaitIdle()
        idleMainUntil { written == true }

        val ownerOnly = setOf(PosixFileModeBit.OWNER_READ, PosixFileModeBit.OWNER_WRITE)
        FileJobService.setMode(moved.path(), ownerOnly, false, false, context)
        awaitIdle()
        val uid = java.nio.file.Files.getAttribute(moved.toPath(), "unix:uid") as Int
        val gid = java.nio.file.Files.getAttribute(moved.toPath(), "unix:gid") as Int
        FileJobService.setOwner(moved.path(), PosixUser(uid, null), false, context)
        FileJobService.setGroup(moved.path(), PosixGroup(gid, null), false, context)
        awaitIdle()

        clearVault()
        FileJobService.moveToVault(listOf(File(folder.root, "saved.txt").path()), context)
        awaitIdle()
        assertEquals(listOf("saved.txt"), Vault.store.entries().map { it.name })
        clearVault()

        FileJobService.delete(listOf(File(folder.root, "dir").path()), context, permanently = true)
        awaitIdle()
        idleMainUntil { !File(folder.root, "dir").exists() }

        assertEquals(mapOf("w.txt" to "w"), tree(folder.root))
    }

    @Test
    fun cancelledBeforeServiceStartClearsPendingAndReportsOnlyCancellation() {
        controller.destroy()
        val source = file("same.bin")
        val file = me.zhanghai.android.files.analysis.ScannedFile(source.path, source.length(), source.lastModified())
        val job = AnalysisFileJob(folder.root.path, listOf(file), setOf(file.path))
        var calls = 0
        FileJobService.deleteAnalysisFiles(job, context) { calls++ }
        FileJobService.cancelJob(job.id)
        controller = Robolectric.buildService(FileJobService::class.java).create()
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals(1, calls)
        assertTrue(job.cancelled)
        assertEquals(context.getString(me.zhanghai.android.files.R.string.analysis_cancelled),
            me.zhanghai.android.files.analysis.analysisMessage(context, job))
        assertTrue(source.exists())
        assertTrue(PendingDeletes.paths.isEmpty())
    }
}
