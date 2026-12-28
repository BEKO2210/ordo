/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import java.io.File
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import me.zhanghai.android.files.provider.common.PublishingLocks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConcurrentMoveFileJobTest : FileJobTestBase() {
    @Test(timeout = 60_000)
    fun twoMovesToOneNameThroughAFolderAliasAskInsteadOfReplacing() {
        val first = file("a/photo.jpg", "first")
        val second = file("b/photo.jpg", "second")
        val target = dir("target")
        val alias = File(folder.root, "alias")
        Files.createSymbolicLink(alias.toPath(), target.toPath())
        val checked = CountDownLatch(1)
        val release = CountDownLatch(1)
        fs.beforeMove = { source, _ ->
            if (source == first.path()) {
                checked.countDown()
                assertTrue(release.await(20, TimeUnit.SECONDS))
            }
        }
        val prompts = ScriptedPrompts().apply { answerConflicts(FileJobConflictAction.SKIP) }
        val one = FutureTask { MoveFileJob(listOf(first.path()), target.path()).runJobOk() }
        val two = FutureTask { MoveFileJob(listOf(second.path()), alias.path()).runJobOk(prompts) }
        val firstThread = Thread(one)
        val secondThread = Thread(two)
        firstThread.start()
        try {
            assertTrue(checked.await(20, TimeUnit.SECONDS))
            secondThread.start()
            val lock = PublishingLocks.lockFor(File(target, "photo.jpg").path())
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20)
            while (!lock.hasQueuedThread(secondThread) && !two.isDone && System.nanoTime() < deadline) {
                Thread.yield()
            }
            assertTrue(lock.hasQueuedThread(secondThread) || two.isDone)
        } finally {
            release.countDown()
        }
        one.get(20, TimeUnit.SECONDS)
        two.get(20, TimeUnit.SECONDS)
        assertEquals("first", File(target, "photo.jpg").readText())
        assertFalse(first.exists())
        assertEquals("second", second.readText())
        assertEquals(listOf("photo.jpg"), prompts.conflicts)
        assertTrue(prompts.errors.isEmpty())
    }
}
