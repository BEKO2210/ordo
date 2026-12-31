/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.filejob

import android.system.OsConstants
import io.mockk.every
import io.mockk.mockkObject
import io.mockk.unmockkObject
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java.nio.file.Files
import java8.nio.file.Paths
import me.zhanghai.android.files.analysis.DuplicateStamp
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.filelist.BatchRename.Mode
import me.zhanghai.android.files.filelist.BatchRename.Rule
import me.zhanghai.android.files.provider.common.putBackReplacedFiles
import me.zhanghai.android.files.provider.common.replaceJournal
import me.zhanghai.android.files.provider.linux.SYSCALL_PACKAGE
import me.zhanghai.android.files.provider.linux.ShadowFolderSync
import me.zhanghai.android.files.provider.linux.ShadowSyscall
import me.zhanghai.android.files.provider.linux.SyscallLog
import me.zhanghai.android.files.provider.linux.syscall.SyscallException
import me.zhanghai.android.files.provider.root.RootStrategy
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.testing.DiskSteps
import me.zhanghai.android.files.testing.startJournalsAgain
import me.zhanghai.android.files.testing.useRobolectricApplication
import org.json.JSONArray
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast
import org.junit.Rule as JunitRule

@RunWith(RobolectricTestRunner::class)
@Config(shadows = [ShadowSyscall::class, ShadowFolderSync::class], instrumentedPackages = [SYSCALL_PACKAGE])
class RenameRecoveryTest {
    @get:JunitRule val folder = TemporaryFolder()
    private lateinit var dir: File
    private val journal get() = File(application.noBackupFilesDir, "replaced-files")
    private val record get() = if (journal.exists()) journal.readText() else ""
    private fun path(name: String) = Paths.get(File(dir, name).path)
    private fun write(name: String, text: String = name) = File(dir, name).apply {
        writeText(text)
        assertTrue(setLastModified(1_700_000_000_000L))
    }
    private fun snapshot() = dir.listFiles()!!.associate { it.name to it.readText() }
    private fun plan(vararg names: String) =
        RenameBatch.read(names.map(::path)).preview(Rule(Mode.NUMBER, "x"))

    @Before fun setUp() {
        useRobolectricApplication()
        SyscallLog.reset()
        Settings.ROOT_STRATEGY.putValue(RootStrategy.NEVER)
        startJournalsAgain()
        dir = folder.newFolder()
    }

    @After fun reset() {
        Thread.interrupted()
        SyscallLog.reset()
    }

    private fun remount() {
        SyscallLog.reset()
        startJournalsAgain()
        SyscallLog.volumes = listOf(dir.path)
        SyscallLog.inode = { it + 999_999L }
    }

    private class Killed : Error()

    private fun stopAtRename(n: Int, plan: RenameBatch.Plan) {
        var count = 0
        SyscallLog.before = { if (it.startsWith("rename ") && ++count == n) throw Killed() }
        assertThrows(Killed::class.java) { RenameBatch.apply(plan) }
        SyscallLog.reset()
    }

    @Test fun chainsRunFromTheFreeEndAndOnlyCyclesUseOneVisibleExtraName() {
        for (name in listOf("x03", "x02", "independent")) write(name)
        val moves = mutableListOf<String>()
        SyscallLog.before = { if (it.startsWith("rename ")) moves += it.replace("$dir/", "") }
        RenameBatch.apply(plan("x02", "x03", "independent"))
        assertEquals(listOf("rename x02 -> x01", "rename x03 -> x02", "rename independent -> x03"), moves)
        moves.clear()
        RenameBatch.apply(plan("x02", "x03", "x01"))
        assertEquals(4, moves.size)
        val initial = moves.first().removePrefix("rename ").substringBefore(" -> ")
        val spare = moves.first().substringAfter(" -> ")
        assertTrue(spare, initial in spare && !spare.startsWith('.') && "ordo" in spare.lowercase())
        assertTrue(moves.last().startsWith("rename $spare -> "))
    }

    @Test fun swapSurvivesNewDeviceAndInodeNumbersAtEveryDiskChange() = everyChange("x02", "x01")
    @Test fun singleRenameAtEveryDiskChange() = everyChange("one")
    @Test fun independentFilesAtEveryDiskChange() = everyChange("a", "b")
    @Test fun chainAtEveryDiskChange() = everyChange("x02", "x03", "x04")
    @Test fun cycleOfThreeAtEveryDiskChange() = everyChange("x02", "x03", "x01")
    @Test fun companionsAtEveryDiskChange() = everyChange("x02.jpg", "x01.jpg", "film.mkv")

    // Same size and timestamp on purpose. The bytes are the only difference after remount.
    private fun everyChange(vararg names: String) {
        for (name in names) {
            write(name)
            if (name.endsWith(".jpg")) {
                write("$name.ordo-edit.json")
                write("$name.ordo-edit.json.bak")
            }
            if (name.endsWith(".mkv")) write("film.de.srt")
        }
        val original = snapshot()
        val p = plan(*names)
        assertTrue(p.ready)
        val expected = p.moves.associate { it.to.fileName.toString() to original.getValue(it.from.fileName.toString()) }
        val disk = DiskSteps(listOf(dir, application.noBackupFilesDir))
        val before = disk.take()
        val states = disk.record { RenameBatch.apply(p) }.toMutableList()
        before.putBack(ageMillis = 0)
        remount()
        val second = plan(*names)
        states += DiskSteps(listOf(dir, application.noBackupFilesDir), powerCut = true).record {
            RenameBatch.apply(second)
        }
        assertEquals(expected, snapshot())
        assertTrue(states.size > names.size)
        val renames = SyscallLog.calls.count { it.startsWith("rename ") }
        var testedRecovery = false
        for (state in states) {
            state.putBack(ageMillis = 0)
            remount()
            val committed = "rename-batch:complete:" in record || "rename-batch:" !in record && snapshot() == expected
            if (!testedRecovery && !committed && snapshot() == expected) {
                testedRecovery = true
                // A second kill in the middle of recovery must be repeatable too.
                for (interrupted in disk.record { putBackReplacedFiles() }) {
                    interrupted.putBack(ageMillis = 0)
                    remount()
                    putBackReplacedFiles()
                    assertEquals(interrupted.before, original, snapshot())
                }
            }
            repeat(2) { putBackReplacedFiles() }
            assertEquals(state.before, if (committed) expected else original, snapshot())
            assertFalse(state.before, "rename-batch:" in record)
        }
        assertTrue("No crash after the last syscall", testedRecovery)
        // Also interrupt each syscall, including the last one of each component.
        for (cut in 1..renames) {
            before.putBack(ageMillis = 0)
            remount()
            var step = 0
            SyscallLog.before = { if (it.startsWith("rename ") && ++step == cut) throw InterruptedIOException() }
            assertThrows(InterruptedIOException::class.java) { RenameBatch.apply(plan(*names)) }
            assertEquals("cancel $cut", original, snapshot())
            assertFalse("rename-batch:" in record)
        }
    }

    @Test fun unsupportedDirectorySyncNeverCommitsAnUnsecuredRename() {
        write("x01")
        write("x02")
        val original = snapshot()
        for (errno in listOf(OsConstants.EINVAL, OsConstants.ENOTSUP, OsConstants.EACCES)) {
            SyscallLog.before = { if (it == "fsync $dir") throw SyscallException("fsync", errno) }
            assertThrows(IOException::class.java) { RenameBatch.apply(plan("x02", "x01")) }
            assertEquals(original, snapshot())
            assertFalse("rename-batch:complete:" in record)
            remount()
            putBackReplacedFiles()
            assertFalse("rename-batch:" in record)
        }
    }

    @Test fun completeWithALostLastDirectoryWriteCannotForgetASpare() {
        write("x01")
        write("x02")
        val p = plan("x02", "x01")
        var spare: File? = null
        var last: File? = null
        SyscallLog.before = { call ->
            if (call.startsWith("rename ")) {
                spare = File(call.removePrefix("rename ").substringBefore(" -> "))
                last = File(call.substringAfter(" -> "))
            }
            if (call.startsWith("fsync ") && "rename-batch:complete:" in record) throw Killed()
        }
        assertThrows(Killed::class.java) { RenameBatch.apply(p) }
        assertTrue(last!!.renameTo(spare!!))
        remount()
        putBackReplacedFiles()
        assertFalse(spare.exists())
        assertEquals(mapOf("x01" to "x02", "x02" to "x01"), snapshot())
        assertFalse("rename-batch:" in record)
    }

    @Test fun foreignSaveAtTheSpareAndReclaimedOriginalBothStayVisible() {
        write("x02")
        write("x01")
        val p = plan("x02", "x01")
        stopAtRename(2, p)
        val spare = dir.listFiles()!!.single { it.name !in setOf("x01", "x02") }
        val name = spare.readText()
        val replacement = write("other", "late save")
        Files.move(replacement.toPath(), spare.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        write(name, "new owner")
        remount()
        putBackReplacedFiles()
        assertEquals("new owner", File(dir, name).readText())
        assertEquals("late save", File(dir, "$name (2)").readText())
        assertEquals(3, snapshot().size)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertTrue(ShadowToast.getTextOfLatestToast().toString().contains("$name (2)"))
        assertFalse("rename-batch:" in record)
    }

    @Test fun parentSelectedThroughAnotherSpellingBlocksBothSelectionOrders() {
        val album = File(dir, "Album").apply { mkdir() }
        File(album, "a.txt").writeText("photo")
        Files.createSymbolicLink(File(dir, "alias").toPath(), album.toPath())
        for (paths in listOf(arrayOf("alias/a.txt", "Album"), arrayOf("Album", "alias/a.txt"))) {
            assertFalse(plan(*paths).ready)
        }
    }

    @Test fun foldedSidecarAndBackupKeepTheirActualSpellingOnUndo() {
        mockkObject(DuplicateStamp.Companion)
        try {
            every { DuplicateStamp.fileSystemType(any()) } returns "exfat"
            write("Photo.jpg")
            write("photo.jpg.ordo-edit.json")
            write("PHOTO.JPG.ORDO-EDIT.JSON.bak")
            val original = snapshot()
            val p = plan("Photo.jpg")
            assertEquals(3, p.moves.size)
            val undo = RenameBatch.apply(p)
            assertEquals("photo.jpg.ordo-edit.json", File(dir, "x01.jpg.ordo-edit.json").readText())
            RenameBatch.apply(undo)
            assertEquals(original, snapshot())
            write("Photo.jpg.ordo-edit.json")
            assertFalse(plan("Photo.jpg").ready)
        } finally {
            unmockkObject(DuplicateStamp.Companion)
        }
    }

    @Test fun pendingRenameBlocksTheVaultInBothDirections() {
        write("x01")
        write("x02")
        val p = plan("x02", "x01")
        val j = replaceJournal!!
        j.withVaultTarget(path("x02"), path("x02"), {}) {
            assertThrows(IOException::class.java) { RenameBatch.apply(p) }
        }
        stopAtRename(2, p)
        remount()
        for (name in (listOf("x01", "x02") + dir.list()!!).distinct()) {
            assertThrows(IOException::class.java) {
                j.withVaultTarget(path(name), path(name), {}) { fail("vault took $name") }
            }
        }
        putBackReplacedFiles()
        j.withVaultTarget(path("x02"), path("x02"), {}) {}
    }

    @Test fun failedSyncAfterTheLastMoveRollsBackAndKeepsTheRecordUntilSyncSucceeds() {
        write("x01")
        write("x02")
        val original = snapshot()
        var written = false
        SyscallLog.before = { call ->
            if (call.startsWith("rename ")) written = true
            if (written && call == "fsync $dir") throw SyscallException("fsync", OsConstants.EINVAL)
        }
        assertThrows(IOException::class.java) { RenameBatch.apply(plan("x02", "x01")) }
        assertEquals(original, snapshot())
        assertTrue("rename-batch:" in record)
        assertFalse("rename-batch:complete:" in record)
        remount()
        putBackReplacedFiles()
        assertEquals(original, snapshot())
        assertFalse("rename-batch:" in record)
    }

    @Test fun sameHeadersAndCoarseTimestampsStillDistinguishTheFinishedSwap() {
        val header = "z".repeat(70_000)
        write("x01", header + "a")
        write("x02", header + "b")
        val original = snapshot()
        var moves = 0
        SyscallLog.before = {
            if (it.startsWith("rename ")) ++moves
            if (moves >= 3 && it == "fsync $dir") throw Killed()
        }
        assertThrows(Killed::class.java) { RenameBatch.apply(plan("x02", "x01")) }
        remount()
        putBackReplacedFiles()
        assertEquals(original, snapshot())
    }

    @Test fun legacyCompleteAndReusedOriginalCannotLoseAHiddenSpare() {
        write(".ordo-rename-old", "unknown")
        write("a.jpg", "new owner")
        write("a (2).jpg", "also taken")
        val row = JSONArray(listOf("$dir/a.jpg", "$dir/.ordo-rename-old", "$dir/b.jpg", "old inode", false))
        journal.writeText("rename-batch:complete:" + JSONArray().put(row) + "\n")
        remount()
        putBackReplacedFiles()
        assertEquals(mapOf("a (3).jpg" to "unknown", "a.jpg" to "new owner", "a (2).jpg" to "also taken"), snapshot())
        assertFalse("rename-batch:" in record)
    }

    @Test fun retargetedParentLinkCannotMakeTheSpareAppearGone() {
        val album = folder.newFolder()
        val other = folder.newFolder()
        val alias = File(dir, "alias").toPath()
        Files.createSymbolicLink(alias, album.toPath())
        write("alias/x01", "one")
        write("alias/x02", "two")
        stopAtRename(2, plan("alias/x02", "alias/x01"))
        Files.delete(alias)
        Files.createSymbolicLink(alias, other.toPath())
        remount()
        putBackReplacedFiles()
        assertTrue("rename-batch:" in record)
        assertTrue(other.list()!!.isEmpty())
        Files.delete(alias)
        Files.createSymbolicLink(alias, album.toPath())
        putBackReplacedFiles()
        assertEquals(mapOf("x01" to "one", "x02" to "two"), album.listFiles()!!.associate { it.name to it.readText() })
        assertFalse("rename-batch:" in record)
    }

    @Test fun rescueFailureRetainsTheRecordAndUsesAFreeVisibleNameOnRetry() {
        write("x01")
        write("x02")
        stopAtRename(2, plan("x02", "x01"))
        val spare = dir.listFiles()!!.single { it.name != "x01" }
        write(spare.name, "new save")
        write("x02", "new owner")
        remount()
        SyscallLog.before = { if (it.startsWith("rename ")) throw SyscallException("rename", OsConstants.ENOSPC) }
        putBackReplacedFiles()
        assertTrue("rename-batch:" in record)
        assertEquals("new save", spare.readText())
        write("x02 (2)", "taken")
        remount()
        putBackReplacedFiles()
        assertEquals(mapOf("x01" to "x01", "x02" to "new owner", "x02 (2)" to "taken", "x02 (3)" to "new save"), snapshot())
        assertFalse("rename-batch:" in record)
    }

    @Test fun changedFileAtTheOnlyNewNameIsRescuedRatherThanSilentlyRolledBack() {
        write("one.txt")
        write("two.txt")
        stopAtRename(2, plan("one.txt", "two.txt"))
        write("x01.txt", "late save")
        remount()
        putBackReplacedFiles()
        assertEquals(mapOf("one (2).txt" to "late save", "two.txt" to "two.txt"), snapshot())
        assertFalse("rename-batch:" in record)
    }

    @Test fun evenTheLastCompletedRecordIsRetiredDurably() {
        write("one")
        var emptyAfterCommit = false
        var committed = false
        SyscallLog.before = { call ->
            if (call == "fsync ${application.noBackupFilesDir}") {
                if ("rename-batch:complete:" in record) committed = true
                if (committed && record.isEmpty()) emptyAfterCommit = true
            }
        }
        RenameBatch.apply(plan("one"))
        assertTrue("Directory sync for the empty journal after COMPLETE", emptyAfterCommit)
        assertEquals(mapOf("x01" to "one"), snapshot())
    }

    @Test fun theLongestMultibyteCycleUsesAReadableBoundedSpare() {
        val prefix = "ä".repeat(126) + "x"
        val names = listOf(prefix + "02", prefix + "01")
        names.forEach { write(it) }
        val original = snapshot()
        val p = RenameBatch.read(names.map(::path)).preview(Rule(Mode.NUMBER, prefix))
        stopAtRename(2, p)
        val spare = dir.list()!!.single { it !in names }
        assertTrue(spare.startsWith("ä".repeat(100)))
        assertTrue(spare.toByteArray().size <= 255)
        assertTrue(spare.contains("Ordo-"))
        remount()
        putBackReplacedFiles()
        assertEquals(original, snapshot())
        assertFalse("rename-batch:" in record)
    }
}
