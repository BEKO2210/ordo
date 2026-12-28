/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import me.zhanghai.android.files.util.WakeWifiLock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** While every job waits for an answer the phone may sleep; one that works keeps it awake. */
class WakeWifiWaitingTest : FileJobTestBase() {
    private class WorkingJob : FileJob() {
        val started = CountDownLatch(1)
        val end = CountDownLatch(1)

        override fun run() {
            started.countDown()
            end.await(10, TimeUnit.SECONDS)
        }
    }

    @Test
    fun onlyAJobThatWorksKeepsThePhoneAwake() {
        val service = controller.get()
        val lock = FileJobService::class.java.getDeclaredField("wakeWifiLock").apply { isAccessible = true }
            .get(service) as WakeWifiLock
        val start = FileJobService::class.java.getDeclaredMethod("startJob", FileJob::class.java)
            .apply { isAccessible = true }
        val asking = WorkingJob()
        val working = WorkingJob()
        start.invoke(service, asking)
        assertTrue(asking.started.await(5, TimeUnit.SECONDS))
        assertEquals(true, lock.isAcquired)
        service.beginWaiting(asking)
        assertEquals("nothing to do until the answer", false, lock.isAcquired)
        start.invoke(service, working)
        assertEquals("another job works", true, lock.isAcquired)
        service.endWaiting(asking)
        asking.end.countDown()
        working.end.countDown()
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (lock.isAcquired && System.nanoTime() < end) Thread.sleep(10)
        assertEquals("all done", false, lock.isAcquired)
    }
}
