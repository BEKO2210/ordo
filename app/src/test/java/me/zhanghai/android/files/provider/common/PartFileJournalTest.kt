/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.common

import java.io.File
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PartFileJournalTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val journalFile by lazy { File(folder.root, "part-files") }

    private fun records(): List<String> =
        if (journalFile.exists()) journalFile.readLines() else emptyList()

    /** A journal as the next process sees it: same file, nothing live. */
    private fun afterKill() = PartFileJournal(journalFile)

    // "This process" started a minute from now: every file the tests write counts as left over from before.
    private val later = System.currentTimeMillis() + 60_000

    private fun PartFileJournal.cleanUpFiles(unreachable: Set<String> = emptySet(), startedAt: Long = later) =
        cleanUp(
            startedAt,
            { File(it).name },
            { if (it in unreachable) null else File(it).exists() },
            { File(it).lastModified() },
            { if (!File(it).delete()) throw IOException("Cannot delete $it") }
        )

    private fun part(name: String = ".big.bin.ordo-part") = File(folder.root, name)

    @Test
    fun recordIsOnDiskBeforeThePartFileExists() {
        val part = part()
        PartFileJournal(journalFile).record(part.path)
        assertFalse(part.exists())
        assertEquals(listOf(part.path), records())
    }

    @Test
    fun forgetsAfterSuccessAndAfterFailure() {
        val journal = PartFileJournal(journalFile)
        val renamed = part(".a.ordo-part")
        val failed = part(".b.ordo-part")
        journal.record(renamed.path)
        journal.record(failed.path)
        journal.forget(renamed.path)
        assertEquals(listOf(failed.path), records())
        journal.forget(failed.path)
        assertEquals(emptyList<String>(), records())
    }

    @Test
    fun cleanUpDeletesTheLeftOverOfAKilledCopy() {
        val part = part().apply { writeText("half") }
        PartFileJournal(journalFile).record(part.path)
        afterKill().cleanUpFiles()
        assertFalse(part.exists())
        assertEquals(emptyList<String>(), records())
    }

    @Test
    fun cleanUpLeavesUnrecordedPartFilesAlone() {
        val recorded = part(".a.ordo-part").apply { writeText("half") }
        val foreign = part(".b.ordo-part").apply { writeText("not ours") }
        PartFileJournal(journalFile).record(recorded.path)
        afterKill().cleanUpFiles()
        assertFalse(recorded.exists())
        assertTrue(foreign.exists())
    }

    @Test
    fun cleanUpNeverDeletesARecordedPathWithoutAPartFileName() {
        val userFile = part("holiday.mp4").apply { writeText("precious") }
        val almost = part("notes.ordo-part").apply { writeText("precious") }
        journalFile.writeText("${userFile.path}\n${almost.path}\n")
        afterKill().cleanUpFiles()
        assertTrue(userFile.exists())
        assertTrue(almost.exists())
        assertEquals(emptyList<String>(), records())
    }

    @Test
    fun cleanUpKeepsTheRecordOfAnUnreachablePath() {
        val unreachable = "/storage/1234-ABCD/Download/.big.bin.ordo-part"
        val gone = part()
        journalFile.writeText("$unreachable\n${gone.path}\n")
        afterKill().cleanUpFiles(setOf(unreachable))
        assertEquals(listOf(unreachable), records())
    }

    @Test
    fun cleanUpKeepsTheRecordWhenDeletingFails() {
        val part = part()
        journalFile.writeText("${part.path}\n")
        afterKill().cleanUp(later, { File(it).name }, { true }, { 0L }, { throw IOException("read-only") })
        assertEquals(listOf(part.path), records())
    }

    @Test
    fun cleanUpNeverTouchesWhatThisProcessIsWriting() {
        val journal = PartFileJournal(journalFile)
        val part = part().apply { writeText("half, still growing") }
        journal.record(part.path)
        journal.cleanUpFiles()
        assertTrue(part.exists())
        assertEquals(listOf(part.path), records())
    }

    @Test
    fun aCopyThatTakesThePathDuringTheCleanUpKeepsItsFile() {
        val journal = afterKill()
        val part = part().apply { writeText("left over") }
        journalFile.writeText("${part.path}\n")
        // The new copy records the same name while the cleanup is still looking at the old file.
        journal.cleanUp(later, { File(it).name }, { journal.record(it); true }, { 0L }, { File(it).delete() })
        assertTrue(part.exists())
        assertEquals(listOf(part.path), records())
    }

    @Test
    fun aPathWrittenTwiceStaysLiveUntilBothAreDone() {
        val journal = PartFileJournal(journalFile)
        val part = part().apply { writeText("half") }
        journal.record(part.path)
        journal.record(part.path)
        journal.forget(part.path)
        journal.cleanUpFiles()
        assertTrue(part.exists())
        journal.forget(part.path)
        assertEquals(emptyList<String>(), records())
    }

    @Test
    fun aPathWithALineBreakIsNotRecorded() {
        PartFileJournal(journalFile).record("/a/b\n/c/.x.ordo-part")
        assertEquals(emptyList<String>(), records())
    }

    @Test
    fun aFileChangedSinceThisProcessStartedIsSomeonesCopyAndStays() {
        // Not in "live": the same file recorded under another spelling, or a copy of the root process.
        val part = part().apply { writeText("being written right now") }
        journalFile.writeText("${part.path}\n")
        afterKill().cleanUpFiles(startedAt = part.lastModified() - 10_000)
        assertTrue(part.exists())
        assertEquals(listOf(part.path), records())
    }

    @Test
    fun aFileWhoseTimeCannotBeReadStays() {
        val part = part().apply { writeText("left over") }
        journalFile.writeText("${part.path}\n")
        afterKill().cleanUp(later, { File(it).name }, { true }, { null }, { File(it).delete() })
        assertTrue(part.exists())
        assertEquals(listOf(part.path), records())
    }

    @Test
    fun namesThatDoNotSurviveTheRecordGetNone() {
        val journal = PartFileJournal(journalFile)
        journal.record("/a\r/b/.t.ordo-part")
        journal.record("/a/.t\uFFFD.ordo-part")
        assertEquals(emptyList<String>(), records())
    }
    @Test
    fun recoveryClaimsTheRecordWithoutHoldingTheJournalMonitorDuringTheMove() {
        val target = File(folder.root, "photo.jpg")
        val backup = File(folder.root, ".photo.jpg.ordo-bak").apply { writeText("only copy") }
        val record = PartFileJournal.replaceRecord(target.path, backup.path)
        journalFile.writeText("$record\n")
        val journal = afterKill()
        var moves = 0

        journal.putBack({ File(it).exists() }) { from, to ->
            assertFalse(Thread.holdsLock(journal))
            journal.putBack({ File(it).exists() }) { _, _ -> error("Already claimed") }
            val other = part(".other.ordo-part")
            journal.record(other.path)
            journal.forget(other.path)
            assertTrue(File(from).renameTo(File(to)))
            ++moves
        }

        assertEquals(1, moves)
        assertEquals("only copy", target.readText())
        assertTrue(records().isEmpty())
    }

    @Test
    fun aFailedRecoveryReleasesItsClaimForTheNextAttempt() {
        val target = File(folder.root, "photo.jpg")
        val backup = File(folder.root, ".photo.jpg.ordo-bak").apply { writeText("only copy") }
        val record = PartFileJournal.replaceRecord(target.path, backup.path)
        journalFile.writeText("$record\n")
        val journal = afterKill()
        journal.putBack({ File(it).exists() }) { _, _ -> throw IOException("Offline") }
        assertEquals(listOf(record), records())

        journal.putBack({ File(it).exists() }) { from, to -> assertTrue(File(from).renameTo(File(to))) }

        assertEquals("only copy", target.readText())
        assertTrue(records().isEmpty())
    }

    /** Two cleanups start at once: the second one read the list before the first one was done with the record. */
    @Test
    fun aRecordThatIsDoneIsNotDoneAgain() {
        val target = File(folder.root, "photo.jpg")
        val backup = File(folder.root, ".photo.jpg.ordo-bak").apply { writeText("only copy") }
        journalFile.writeText("${PartFileJournal.replaceRecord(target.path, backup.path)}\n")
        val journal = afterKill()
        val move = { from: String, to: String -> assertTrue(File(from).renameTo(File(to))) }
        var isFirst = true
        journal.putBack({
            if (isFirst) {
                isFirst = false
                journal.putBack({ path -> File(path).exists() }, move)
                assertTrue(target.delete())
                backup.writeText("of a running replace")
            }
            File(it).exists()
        }, move)
        assertEquals("of a running replace", backup.readText())
        assertFalse(target.exists())
    }

    @Test
    fun aJournalThatCannotBeReadIsNotAnEmptyOne() {
        val journal = PartFileJournal(journalFile, isSynced = true)
        fun record(name: String) = PartFileJournal.replaceRecord(part(name).path, part(".$name.ordo-bak").path)
        journal.recordRequired(record("a"))
        journal.record(record("b"))
        assertTrue(journalFile.setReadable(false))
        org.junit.Assume.assumeFalse("root reads everything", journalFile.canRead())
        journal.forget(record("b"))
        journal.record(record("c"))
        journal.putBack({ false }) { _, _ -> }
        journal.cleanUpFiles()
        journalFile.setReadable(true)
        assertTrue("${records()}", record("a") in records())
    }
}
