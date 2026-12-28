/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import me.zhanghai.android.files.util.WakeWifiLock
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A job waiting for an answer must release the wake/Wi-Fi lock until it continues. */
class WakeWifiWaitingTest : FileJobTestBase() {
    @Test
    fun beginWaitingDropsTheLockWhileAJobIsStillListedAsRunning() {
        val service = controller.get()
        val lock = FileJobService::class.java.getDeclaredField("wakeWifiLock").run {
            isAccessible = true
            get(service) as WakeWifiLock
        }
        val waiting = CountDownLatch(1)
        val release = CountDownLatch(1)
        val prompts = ScriptedPrompts().apply {
            onError = { _, _ ->
                waiting.countDown()
                assertFalse(lock.isAcquired)
                assertTrue(release.await(5, TimeUnit.SECONDS))
                ErrorResult(FileJobErrorAction.NEGATIVE, false)
            }
        }
        val source = file("src/a.txt", "a")
        val target = dir("target")
        fs.beforeRead = {
            fs.beforeRead = null
            throw java.io.IOException("once")
        }
        val copy = CopyFileJob(listOf(source.path()), target.path()).also { it.prompts = prompts }
        FileJobService::class.java.getDeclaredMethod("startJob", FileJob::class.java)
            .apply { isAccessible = true }
            .invoke(service, copy)

        assertTrue(waiting.await(5, TimeUnit.SECONDS))
        release.countDown()
        val running = FileJobService::class.java.getDeclaredField("runningJobs").apply {
            isAccessible = true
        }
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (System.nanoTime() < deadline) {
            @Suppress("UNCHECKED_CAST")
            if (copy !in (running.get(service) as Map<*, *>)) break
            Thread.sleep(20)
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        }
        assertFalse(lock.isAcquired)
    }
}
