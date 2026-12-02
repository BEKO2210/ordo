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

    private fun PartFileJournal.cleanUpFiles(unreachable: Set<String> = emptySet()) =
        cleanUp(
            { File(it).name },
            { if (it in unreachable) null else File(it).exists() },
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
        afterKill().cleanUp({ File(it).name }, { true }, { throw IOException("read-only") })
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
        journal.cleanUp({ File(it).name }, { journal.record(it); true }, { File(it).delete() })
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
}
