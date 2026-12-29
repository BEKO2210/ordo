/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import java.io.File
import java.io.IOException
import java8.nio.file.Path
import java8.nio.file.StandardCopyOption
import java8.nio.file.spi.FileSystemProvider
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.provider.common.FileSnapshot
import me.zhanghai.android.files.provider.common.ForeignCopyMove
import me.zhanghai.android.files.provider.common.PartFileJournal
import me.zhanghai.android.files.provider.common.cleanUpLeftOverPartFiles
import me.zhanghai.android.files.provider.common.putBackReplacedFiles
import me.zhanghai.android.files.provider.common.replaceJournal
import me.zhanghai.android.files.provider.common.moveTo
import me.zhanghai.android.files.provider.common.toJournalString
import me.zhanghai.android.files.testing.DiskSteps
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.robolectric.RuntimeEnvironment

/**
 * [KilledAtEveryStepTest] for a target that is no local folder: a network drive or another app's folder goes through
 * ForeignCopyMove, which replaces by stepping aside. [NioTestFileSystem] stands for all of them.
 */
class KilledForeignTest : KillTestBase() {
    // The next start finds its part files by their URI.
    @Before
    fun installProvider() {
        runCatching { FileSystemProvider.installProvider(fs.provider()) }
    }

    private val File.foreign: Path
        get() = fs.path(this)

    private fun FileJob.go() {
        runJob(ScriptedPrompts().apply {
            answerConflicts(FileJobConflictAction.MERGE_OR_REPLACE, true)
            answerErrors(FileJobErrorAction.NEGATIVE)
        })
    }

    private fun stopAtEveryStep(source: File, target: File, isSourceKept: Boolean = false, action: () -> Unit) {
        val files = listOf("Trip/a.jpg", "Trip/deep/b.jpg").map { put(source, it, 60_000).readBytes() }
        val old = put(target, "Trip/deep/b.jpg").apply { writeBytes(bytes("old b")) }
        val rules = Rules(files, listOf(old.readBytes()), isSourceKept = isSourceKept, check = {
            "neither the old nor the new b.jpg".takeIf { _ -> old.path !in it }
        })
        val disk = DiskSteps(listOf(storage, card, application.noBackupFilesDir)).take()
        killAtEveryStep(rules, false, action)
        disk.putBack()
        killAtEveryStep(rules, true, action)
        disk.putBack()
        failAtEveryStep(rules, action)
        disk.putBack()
        action()
        assertEquals(listOf("a.jpg", "b.jpg", "deep"), File(target, "Trip").walk().drop(1).map { it.name }.sorted().toList())
    }

    @Test
    fun copyToANetworkDrive() =
        stopAtEveryStep(storage, card, isSourceKept = true) { CopyFileJob(listOf(File(storage, "Trip").linux), card.foreign).go() }

    @Test
    fun moveToANetworkDrive() =
        stopAtEveryStep(storage, card) { MoveFileJob(listOf(File(storage, "Trip").linux), card.foreign).go() }

    @Test
    fun moveFromANetworkDrive() =
        stopAtEveryStep(card, storage) { MoveFileJob(listOf(File(card, "Trip").foreign), storage.linux).go() }

    @Test
    fun cancellationBeforePublicationRemovesOnlyOurPartAndRestoresTheFlag() {
        val target = File(storage, "new.pdf")
        val unrelated = File(storage, ".new.pdf.ordo-part").apply { writeText("mine") }
        val failure = runCatching {
            ForeignCopyMove.createThroughPart(target.linux) {
                File(it.toString()).writeText("complete")
                Thread.currentThread().interrupt()
            }
        }
        assertTrue(Thread.interrupted())
        assertTrue(failure.exceptionOrNull() is java.io.InterruptedIOException)
        assertEquals("mine", unrelated.readText())
        assertFalse(target.exists())
        assertEquals(listOf(unrelated), storage.listFiles()!!.filter { ".new.pdf.ordo-part" in it.name })
    }

    @Test
    fun cancellationDoesNotBlockRollingBackAPictureOrReturningABackup() {
        val source = put(card, "source.jpg")
        val target = put(storage, "new.jpg")
        val published = FileSnapshot.read(target.linux)
        val failure = IOException("delete refused")
        try {
            Thread.currentThread().interrupt()
            ForeignCopyMove.removeCopyIfSafe(source.foreign, target.linux, published, failure)
            assertTrue(Thread.interrupted())
            assertTrue(source.exists())
            assertFalse(target.exists())
            assertTrue(failure.suppressed.isEmpty())

            val backup = File(ForeignCopyMove.backupFile(target.linux).toString()).apply { writeText("old") }
            val entry = PartFileJournal.replaceRecord(target.path, backup.path)
            checkNotNull(replaceJournal).apply {
                record(entry)
                release(entry)
            }
            Thread.currentThread().interrupt()
            putBackReplacedFiles()
            assertTrue(Thread.interrupted())
            assertEquals("old", target.readText())
            assertFalse(backup.exists())
        } finally {
            Thread.interrupted()
        }
    }

    @Test
    fun aMoveCleansItsProbeAfterATransientDeleteFailure() {
        val journal = File(RuntimeEnvironment.getApplication().noBackupFilesDir, "part-files")
        for (toNetwork in listOf(true, false)) {
            val source = put(if (toNetwork) storage else card, "photo.jpg")
            val target = put(if (toNetwork) card else storage, "photo.jpg").apply { writeText("old") }
            val expected = source.readBytes()
            var failed = false
            DiskSteps.watch({ call ->
                if (!failed && call.method.endsWith(".unlink") && ".photo.jpg.ordo-part-" in call.toString()) {
                    failed = true
                    call.fail(IOException("No space left on device"))
                }
            }) {
                val from = if (toNetwork) source.linux else source.foreign
                val to = if (toNetwork) target.foreign else target.linux
                from.moveTo(to, StandardCopyOption.REPLACE_EXISTING)
            }
            assertTrue("The probe delete must fail", failed)
            assertFalse(source.exists())
            assertArrayEquals(expected, target.readBytes())
            assertEquals(listOf("photo.jpg"), target.parentFile!!.list()!!.toList())
            assertEquals("", journal.readText())
        }
    }

    @Test
    fun anUnremovableMoveProbeStaysRecordedUntilCleanup() {
        val appStorage = RuntimeEnvironment.getApplication().noBackupFilesDir
        val journal = File(appStorage, "part-files")
        val source = put(storage, "photo.jpg")
        val target = put(card, "photo.jpg").apply { writeText("old") }
        val expected = source.readBytes()
        var probe: Path? = null
        var attempts = 0
        fs.beforeDelete = { path ->
            if (path.fileName.toString().startsWith(".photo.jpg.ordo-part-")) {
                probe = path
                ++attempts
                throw IOException("No space left on device")
            }
        }

        source.linux.moveTo(target.foreign, StandardCopyOption.REPLACE_EXISTING)

        assertEquals(2, attempts)
        assertFalse(source.exists())
        assertArrayEquals(expected, target.readBytes())
        val part = File(probe!!.toString())
        assertTrue(part.exists())
        assertEquals(listOf(probe!!.toJournalString()), journal.readLines())

        fs.beforeDelete = {}
        DiskSteps(listOf(storage, card, appStorage)).take().putBack()
        startAgain()
        cleanUpLeftOverPartFiles()

        assertFalse(part.exists())
        assertArrayEquals(expected, target.readBytes())
        assertEquals("", journal.readText())
    }

    @Test
    fun saveOnANetworkDrive() {
        val file = put(card, "notes.txt")
        val new = bytes("new notes")
        val rules = Rules(emptyList(), listOf(file.readBytes(), new), check = {
            "neither the old nor the new text".takeIf { _ -> file.path !in it }
        })
        val disk = DiskSteps(listOf(storage, card, application.noBackupFilesDir)).take()
        killAtEveryStep(rules) { WriteFileJob(file.foreign, new, null).go() }
        disk.putBack()
        killAtEveryStep(rules, true) { WriteFileJob(file.foreign, new, null).go() }
        disk.putBack()
        failAtEveryStep(rules) { WriteFileJob(file.foreign, new, null).go() }
    }
}
