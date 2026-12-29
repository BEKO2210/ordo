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
import me.zhanghai.android.files.editor.image.ImageFileUnits
import me.zhanghai.android.files.provider.common.PartFileJournal
import me.zhanghai.android.files.provider.common.moveTo
import me.zhanghai.android.files.provider.linux.LinuxCopyMove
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
        val prompts = ScriptedPrompts().apply {
            onConflict = { _, _ ->
                assertFalse(LinuxCopyMove.nameLock.isHeldByCurrentThread)
                ConflictResult(FileJobConflictAction.SKIP, null, false)
            }
        }
        val one = FutureTask { MoveFileJob(listOf(first.path()), target.path()).runJobOk() }
        val two = FutureTask { MoveFileJob(listOf(second.path()), alias.path()).runJobOk(prompts) }
        val firstThread = Thread(one)
        val secondThread = Thread(two)
        firstThread.start()
        try {
            assertTrue(checked.await(20, TimeUnit.SECONDS))
            secondThread.start()
            val name = File(alias, second.name).path()
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20)
            while (!ImageFileUnits.queuedForRename(name, secondThread) && !two.isDone && System.nanoTime() < deadline) {
                Thread.yield()
            }
            assertTrue(ImageFileUnits.queuedForRename(name, secondThread))
            assertFalse(LinuxCopyMove.nameLock.isLocked)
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
    @Test(timeout = 60_000)
    fun recoveryAndPublishingCanBothFinishWhenTheirLocksOverlap() {
        val target = File(folder.root, "recovered.jpg")
        val backup = file(".recovered.jpg.ordo-bak", "only copy")
        val record = PartFileJournal.replaceRecord(target.path, backup.path)
        val journalFile = file("replaced-files", "$record\n")
        val journal = PartFileJournal(journalFile)
        val locked = CountDownLatch(1)
        val recovering = CountDownLatch(1)
        val publisher = FutureTask {
            LinuxCopyMove.withNameLock {
                locked.countDown()
                assertTrue(recovering.await(20, TimeUnit.SECONDS))
                val other = File(folder.root, ".other.ordo-bak")
                val otherRecord = PartFileJournal.replaceRecord(File(folder.root, "other").path, other.path)
                journal.record(otherRecord)
                journal.forget(otherRecord)
            }
        }
        val recovery = FutureTask {
            assertTrue(locked.await(20, TimeUnit.SECONDS))
            journal.putBack({ File(it).exists() }) { from, to ->
                recovering.countDown()
                assertFalse(Thread.holdsLock(journal))
                File(from).path().moveTo(File(to).path())
            }
        }
        val publisherThread = Thread(publisher)
        val recoveryThread = Thread(recovery)
        publisherThread.start()
        recoveryThread.start()
        try {
            publisher.get(20, TimeUnit.SECONDS)
            recovery.get(20, TimeUnit.SECONDS)
            assertEquals("only copy", target.readText())
            assertTrue(journalFile.readText().isEmpty())
        } finally {
            recovering.countDown()
            publisherThread.interrupt()
            recoveryThread.interrupt()
        }
    }

}
