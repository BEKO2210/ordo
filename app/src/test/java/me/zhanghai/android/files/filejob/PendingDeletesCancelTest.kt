/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java8.nio.file.Path
import me.zhanghai.android.files.testing.idleMainUntil
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

/**
 * Cancel must not finish PendingDeletes while the worker may still delete; the worker's finally does.
 */
class PendingDeletesCancelTest : FileJobTestBase() {
    @Test
    fun cancelAfterEnterLeavesPendingDeletesToTheWorkerFinally() {
        val doomed = file("doomed.txt", "x")
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val job = object : FileJob() {
            override fun run() {
                started.countDown()
                release.await()
                doomed.delete()
            }
        }
        shadowOf(RuntimeEnvironment.getApplication().mainLooper).idle()
        PendingDeletes.start(job, listOf(doomed.path()))
        assertEquals(setOf(doomed.path()), PendingDeletes.paths)

        val future = java.util.concurrent.Executors.newSingleThreadExecutor().submit {
            job.entered.set(true)
            try {
                job.runOn(controller.get())
            } finally {
                PendingDeletes.finish(job)
            }
        }
        assertTrue(started.await(5, TimeUnit.SECONDS))

        // stopJobLocked after enter: cancel, do not finish here.
        future.cancel(true)
        assertTrue(job.entered.get())
        assertEquals(setOf(doomed.path()), PendingDeletes.paths)

        release.countDown()
        runCatching { future.get(5, TimeUnit.SECONDS) }
        idleMainUntil { PendingDeletes.paths.isEmpty() }
        assertEquals(emptySet<Path>(), PendingDeletes.paths)
    }

    @Test
    fun cancelBeforeEnterFinishesPendingDeletesAtOnce() {
        val doomed = file("queued.txt", "x")
        val job = object : FileJob() {
            override fun run() {}
        }
        PendingDeletes.start(job, listOf(doomed.path()))
        assertEquals(setOf(doomed.path()), PendingDeletes.paths)
        assertFalse(job.entered.get())
        // stopJobLocked when the task never entered.
        PendingDeletes.finish(job)
        shadowOf(RuntimeEnvironment.getApplication().mainLooper).idle()
        assertEquals(emptySet<Path>(), PendingDeletes.paths)
    }
}
