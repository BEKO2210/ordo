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
import me.zhanghai.android.files.provider.common.PartFileJournal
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

    @Test fun changedFileAtTheOnlyNewNameStaysThereAndBothNamesAreReported() {
        write("one.txt")
        write("two.txt")
        stopAtRename(2, plan("one.txt", "two.txt"))
        write("x01.txt", "late save")
        remount()
        putBackReplacedFiles()
        assertEquals(mapOf("x01.txt" to "late save", "two.txt" to "two.txt"), snapshot())
        assertFalse(File(dir, "one.txt").exists())
        assertReported()
        val message = ShadowToast.getTextOfLatestToast().toString()
        assertTrue(message, "one.txt" in message && "x01.txt" in message)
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

    @Test fun liveRescueNeverTakesAnotherPicturesNameOrItsRecipe() {
        for (name in listOf("Photo (2).jpg", "Photo (2).jpg.ordo-edit.json", "Photo.jpg", "c.jpg")) write(name)
        val original = snapshot()
        SyscallLog.before = { call ->
            if (call.endsWith(" -> $dir/x03.jpg")) {
                write("Photo.jpg", "new owner")
                throw InterruptedIOException()
            }
        }
        assertThrows(InterruptedIOException::class.java) {
            RenameBatch.apply(plan("Photo (2).jpg", "Photo.jpg", "c.jpg"))
        }
        assertEquals(original + mapOf("Photo.jpg" to "new owner", "Photo (3).jpg" to "Photo.jpg"), snapshot())
    }

    @Test fun recoveryReservesOtherNamesEvenWithDifferentCaseAndSubtitles() {
        for (name in listOf("Film.mkv", "film (2).mkv", "film (2).de.srt", "end.mkv")) write(name)
        val original = snapshot()
        stopAtRename(4, plan("Film.mkv", "film (2).mkv", "end.mkv"))
        write("Film.mkv", "new owner")
        remount()
        putBackReplacedFiles()
        assertEquals(original + mapOf("Film.mkv" to "new owner", "Film (3).mkv" to "Film.mkv"), snapshot())
    }

    @Test fun rescueAlsoExcludesAnAlreadyVacatedDestination() {
        val names = listOf("PhotoZa.jpg", "PhotoZZa (2).jpg", "cZa.jpg")
        names.forEach { write(it) }
        val original = snapshot()
        val p = RenameBatch.read(names.map(::path)).preview(Rule(Mode.REPLACE, "Za", "a"))
        SyscallLog.before = { call ->
            if (call.endsWith(" -> $dir/ca.jpg")) {
                write("PhotoZa.jpg", "new owner")
                throw InterruptedIOException()
            }
        }
        assertThrows(InterruptedIOException::class.java) { RenameBatch.apply(p) }
        assertEquals(original + mapOf("PhotoZa.jpg" to "new owner", "PhotoZa (3).jpg" to "PhotoZa.jpg"), snapshot())
    }

    @Test fun mixedParentsWithAFolderOrAnIntermediateLinkAreRejectedBeforeTheFirstMove() {
        val real = File(dir, "real").apply { mkdir() }
        File(dir, "unrelated").mkdir()
        write("real/a.txt")
        Files.createSymbolicLink(File(dir, "link1").toPath(), real.toPath())
        Files.createSymbolicLink(File(dir, "link2").toPath(), File(dir, "link1").toPath())
        for (special in listOf("link1", "unrelated")) {
            for (names in listOf(arrayOf(special, "link2/a.txt"), arrayOf("link2/a.txt", special))) {
                val p = plan(*names)
                assertFalse(p.ready)
                assertTrue(p.rows.any { it.problem?.name == "MIXED_FOLDERS" })
                assertThrows(IOException::class.java) { RenameBatch.apply(p) }
            }
        }
        assertFalse(SyscallLog.calls.any { it.startsWith("rename ") })
        assertTrue(record.isEmpty())
        assertTrue(plan("link1", "unrelated").ready)
    }

    @Test fun offlineFolderDoesNotPreventLiveRollbackElsewhere() {
        val card = File(dir, "card").apply { mkdir() }
        val offline = File(dir, "offline")
        write("a.txt")
        write("card/b.txt")
        val p = plan("a.txt", "card/b.txt")
        SyscallLog.before = {
            if (it.endsWith(" -> $card/x02.txt")) {
                assertTrue(card.renameTo(offline))
                throw InterruptedIOException()
            }
        }
        assertThrows(InterruptedIOException::class.java) { RenameBatch.apply(p) }
        assertEquals("a.txt", File(dir, "a.txt").readText())
        assertTrue(offline.renameTo(card))
        remount()
        putBackReplacedFiles()
        assertFalse("rename-batch:" in record)
    }

    @Test fun offlineFolderDoesNotPreventRecoveryElsewhereOrReplayItLater() {
        val card = File(dir, "card").apply { mkdir() }
        val offline = File(dir, "offline")
        write("a.txt")
        write("card/b.txt")
        write("c.txt")
        stopAtRename(3, plan("card/b.txt", "a.txt", "c.txt"))
        assertTrue(card.renameTo(offline))
        remount()
        putBackReplacedFiles()
        assertEquals("a.txt", File(dir, "a.txt").readText())
        assertTrue("rename-batch:" in record)
        assertTrue(File(dir, "a.txt").renameTo(File(dir, "x02.txt")))
        assertTrue(offline.renameTo(card))
        remount()
        putBackReplacedFiles()
        assertEquals("a.txt", File(dir, "x02.txt").readText())
        assertEquals("card/b.txt", File(card, "b.txt").readText())
        assertFalse("rename-batch:" in record)
    }

    private fun assertReported() {
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertNotNull("The user needs to know", ShadowToast.getTextOfLatestToast())
    }

    @Test fun missingFirstTargetDoesNotHideTheRestOfAnActiveChain() {
        for (name in listOf("x02", "x03", "last")) write(name)
        stopAtRename(3, plan("x02", "x03", "last"))
        assertTrue(File(dir, "x01").renameTo(File(dir, "taken")))
        remount()
        putBackReplacedFiles()
        assertEquals(mapOf("taken" to "x02", "x03" to "x03", "last" to "last"), snapshot())
        assertReported()
    }

    @Test fun aHoleInTheMiddleOfACycleDoesNotHideItsLastMove() {
        for (name in listOf("x02", "x03", "x01")) write(name)
        stopAtRename(4, plan("x02", "x03", "x01"))
        assertTrue(File(dir, "x02").renameTo(File(dir, "taken")))
        remount()
        putBackReplacedFiles()
        assertEquals(mapOf("taken" to "x03", "x02" to "x02", "x01" to "x01"), snapshot())
        assertReported()
    }

    @Test fun changedFirstTargetAndReclaimedLastSourceDoNotHideAKnownMove() {
        for (name in listOf("x02", "x03", "last")) write(name)
        stopAtRename(3, plan("x02", "x03", "last"))
        write("x01", "edited")
        write("x03", "late")
        remount()
        putBackReplacedFiles()
        assertEquals(mapOf("x01" to "edited", "x03" to "late", "x03 (2)" to "x03", "last" to "last"), snapshot())
        assertReported()
    }

    private fun leaveComplete(vararg names: String) {
        SyscallLog.before = { call ->
            if (call.startsWith("fsync ") && "rename-batch:complete:" in record) throw Killed()
        }
        assertThrows(Killed::class.java) { RenameBatch.apply(plan(*names)) }
        remount()
    }

    @Test fun completeWithoutSpareNeverReplaysAChainWithIdenticalHeaders() {
        val common = "a".repeat(70_000)
        write("x02", common + "2")
        write("x03", common + "3")
        leaveComplete("x02", "x03")
        assertTrue(File(dir, "x01").delete())
        putBackReplacedFiles()
        assertEquals(listOf("x02"), dir.list()!!.toList())
        assertEquals(common + "3", File(dir, "x02").readText())
        assertFalse(SyscallLog.calls.any { it.startsWith("rename ") })
        assertFalse("rename-batch:" in record)
    }

    @Test fun completeNeverReplaysASwapReversedByItsOwner() {
        write("x01")
        write("x02")
        leaveComplete("x02", "x01")
        val other = File(dir, "other")
        assertTrue(File(dir, "x01").renameTo(other))
        assertTrue(File(dir, "x02").renameTo(File(dir, "x01")))
        assertTrue(other.renameTo(File(dir, "x02")))
        putBackReplacedFiles()
        assertEquals(mapOf("x01" to "x01", "x02" to "x02"), snapshot())
        assertFalse(SyscallLog.calls.any { it.startsWith("rename ") })
        assertFalse("rename-batch:" in record)
    }

    @Test fun failedRemovalOfCompleteIsReportedAndCannotRepeatTheRename() {
        write("a.txt")
        var failed = false
        DiskSteps.watch({ call ->
            if (call.renameTarget == journal && "rename-batch:complete:" in record) {
                failed = true
                call.fail(IOException("full"))
            }
        }) { RenameBatch.apply(plan("a.txt")) }
        assertTrue(failed)
        assertTrue(File(dir, "x01.txt").renameTo(File(dir, "a.txt")))
        remount()
        putBackReplacedFiles()
        assertEquals(mapOf("a.txt" to "a.txt"), snapshot())
        assertReported()
        assertFalse("rename-batch:" in record)
    }

    @Test fun failedRemovalAfterRollbackCannotUndoALaterManualRename() {
        write("a.txt")
        write("b.txt")
        var rejectWrites = false
        SyscallLog.before = { call ->
            if (call.endsWith(" -> $dir/x02.txt")) {
                rejectWrites = true
                throw InterruptedIOException()
            }
        }
        DiskSteps.watch({ call ->
            if (rejectWrites && call.renameTarget == journal) call.fail(IOException("full"))
        }) {
            assertThrows(InterruptedIOException::class.java) { RenameBatch.apply(plan("a.txt", "b.txt")) }
        }
        assertTrue(File(dir, "a.txt").renameTo(File(dir, "x01.txt")))
        remount()
        putBackReplacedFiles()
        assertEquals(mapOf("x01.txt" to "a.txt", "b.txt" to "b.txt"), snapshot())
        assertReported()
        assertFalse("rename-batch:" in record)
    }

    @Test fun failureToSyncIntentLeavesNoInstructionForALaterManualRename() {
        write("a.txt")
        SyscallLog.before = { call ->
            if (call == "fsync ${application.noBackupFilesDir}" && "rename-batch:" in record) {
                throw SyscallException("fsync", OsConstants.EIO)
            }
        }
        assertThrows(IOException::class.java) { RenameBatch.apply(plan("a.txt")) }
        assertTrue(File(dir, "a.txt").renameTo(File(dir, "x01.txt")))
        remount()
        putBackReplacedFiles()
        assertEquals(mapOf("x01.txt" to "a.txt"), snapshot())
        assertFalse("rename-batch:" in record)
    }

    @Test fun leftoverActiveAfterFailedRecoveryCleanupCannotRenameAgain() {
        write("a.txt")
        write("b.txt")
        stopAtRename(2, plan("a.txt", "b.txt"))
        remount()
        DiskSteps.watch({ call ->
            if (call.renameTarget == journal) call.fail(IOException("full"))
        }) { putBackReplacedFiles() }
        assertTrue(File(dir, "a.txt").renameTo(File(dir, "x01.txt")))
        remount()
        putBackReplacedFiles()
        assertEquals(mapOf("x01.txt" to "a.txt", "b.txt" to "b.txt"), snapshot())
        assertReported()
        assertFalse("rename-batch:" in record)
    }

    @Test fun retainedChildBackupBlocksItsFolderButNotASiblingWithTheSamePrefix() {
        File(dir, "Album").mkdir()
        File(dir, "Albums").mkdir()
        val backup = write("Album/.photo.jpg.ordo-bak-12345678-2222-3333-4444-123456789012")
        val key = PartFileJournal.replaceRecord(File(dir, "Album/photo.jpg").path, backup.path)
        val j = replaceJournal!!
        j.recordRequired(key)
        j.keepBackup(key)
        val reverse = RenameBatch.apply(plan("Albums"))
        RenameBatch.apply(reverse)
        assertThrows(IOException::class.java) { RenameBatch.apply(plan("Album")) }
        assertTrue(backup.isFile)
    }

    @Test fun claimedVaultChildBlocksFolderButNotAPrefixSibling() {
        File(dir, "Album").mkdir()
        File(dir, "Albums").mkdir()
        write("Album/secret.jpg")
        val child = path("Album/secret.jpg")
        replaceJournal!!.withVaultTarget(child, child, {}) {
            RenameBatch.apply(plan("Albums")).let(RenameBatch::apply)
            assertThrows(IOException::class.java) { RenameBatch.apply(plan("Album")) }
        }
        assertTrue(File(dir, "Album/secret.jpg").exists())
    }

    @Test fun pendingFolderSwapProtectsChildrenOfBothNamesAndTheSpare() {
        for (name in listOf("x01", "x02", "x010")) {
            File(dir, name).mkdir()
            write("$name/secret.jpg")
        }
        stopAtRename(3, plan("x02", "x01"))
        remount()
        val spare = dir.list()!!.single { "Ordo-" in it }
        val j = replaceJournal!!
        val sibling = path("x010/secret.jpg")
        j.withVaultTarget(sibling, sibling, {}) {}
        for (name in listOf("x02", "x01", spare)) {
            val child = path("$name/secret.jpg")
            assertThrows(IOException::class.java) {
                j.withVaultTarget(child, child, {}) { fail("vault claimed $child") }
            }
        }
        putBackReplacedFiles()
        assertEquals("x02/secret.jpg", File(dir, "x02/secret.jpg").readText())
    }

    @Test fun liveRollbackAcceptsAnUnchangedFileAfterInodeEviction() {
        write("a.txt")
        write("b.txt")
        val original = snapshot()
        SyscallLog.before = {
            if (it.endsWith(" -> $dir/x02.txt")) {
                SyscallLog.inode = { inode -> inode + 8_000_000L }
                throw InterruptedIOException()
            }
        }
        assertThrows(InterruptedIOException::class.java) { RenameBatch.apply(plan("a.txt", "b.txt")) }
        assertEquals(original, snapshot())
        assertFalse("rename-batch:" in record)
    }

    @Test fun matchingFilesAtBothPublicNamesStayPutWithAWarning() {
        write("a.txt")
        write("b.txt")
        stopAtRename(2, plan("a.txt", "b.txt"))
        write("a.txt")
        val before = snapshot()
        remount()
        putBackReplacedFiles()
        assertEquals(before, snapshot())
        assertFalse(SyscallLog.calls.any { it.startsWith("rename ") })
        assertReported()
        val message = ShadowToast.getTextOfLatestToast().toString()
        assertTrue(message, "a.txt" in message && "x01.txt" in message)
        assertFalse("rename-batch:" in record)
    }

    @Test fun completeDirectRenameOnlyNeedsJournalCleanupEvenWhenTheFolderIsOffline() {
        write("a.txt")
        leaveComplete("a.txt")
        val offline = File(folder.root, "offline")
        assertTrue(dir.renameTo(offline))
        putBackReplacedFiles()
        assertFalse("rename-batch:" in record)
        assertTrue(File(offline, "x01.txt").exists())
        assertFalse(SyscallLog.calls.any { it.startsWith("rename ") })
    }

    @Test fun anUnclearStepDoesNotLetAnIdenticalPrefixClaimItsNeighbour() {
        val header = "z".repeat(70_000)
        write("x02", header + "a")
        write("x03", header + "b")
        write("other")
        stopAtRename(3, plan("x02", "x03", "other"))
        assertTrue(File(dir, "x01").delete())
        write("x03", "new owner")
        remount()
        putBackReplacedFiles()
        assertTrue(File(dir, "x03 (2)").isFile)
        assertEquals(header + "b", File(dir, "x03 (2)").readText())
        assertEquals("new owner", File(dir, "x03").readText())
        assertFalse(File(dir, "x02").exists())
        assertReported()
    }

    @Test fun unreadableVisibleTargetStaysAndDoesNotStopOtherSteps() {
        for (name in listOf("a.txt", "b.txt", "c.txt")) write(name)
        stopAtRename(3, plan("a.txt", "b.txt", "c.txt"))
        remount()
        SyscallLog.before = {
            if (it == "open $dir/x02.txt") throw SyscallException("open", OsConstants.EACCES)
        }
        putBackReplacedFiles()
        assertEquals(mapOf("a.txt" to "a.txt", "x02.txt" to "b.txt", "c.txt" to "c.txt"), snapshot())
        assertReported()
        val message = ShadowToast.getTextOfLatestToast().toString()
        assertTrue(message, "b.txt" in message && "x02.txt" in message)
        assertFalse("rename-batch:" in record)
    }

    @Test fun failedTicketDeletionAfterRollbackCannotAuthorizeASecondRollback() {
        write("a.txt")
        write("b.txt")
        stopAtRename(2, plan("a.txt", "b.txt"))
        remount()
        var failed = false
        DiskSteps.watch({ call ->
            if (call.method == "io.File.delete") {
                failed = true
                call.fail(IOException("cannot remove"))
            }
        }) { putBackReplacedFiles() }
        assertTrue(failed)
        assertReported()
        assertTrue(File(dir, "a.txt").renameTo(File(dir, "x01.txt")))
        remount()
        putBackReplacedFiles()
        assertEquals(mapOf("x01.txt" to "a.txt", "b.txt" to "b.txt"), snapshot())
        assertFalse("rename-batch:" in record)
        assertFalse(application.noBackupFilesDir.list()!!.any { it.startsWith("rename-") })
    }

    @Test fun oldActiveWithoutARollbackTicketCannotUndoALaterManualRename() {
        write("a.txt")
        val route = RenameRoute.order(plan("a.txt").moves, emptyMap()).single().encode()
        route.getJSONArray(0).remove(2) // Previous header had only the spare and the parent.
        journal.writeText("rename-batch:active:" + JSONArray().put(route) + "\n")
        assertTrue(File(dir, "a.txt").renameTo(File(dir, "x01.txt")))
        remount()
        putBackReplacedFiles()
        assertEquals(mapOf("x01.txt" to "a.txt"), snapshot())
        assertReported()
        val message = ShadowToast.getTextOfLatestToast().toString()
        assertTrue(message, "a.txt" in message && "x01.txt" in message)
        assertFalse("rename-batch:" in record)
    }

    @Test fun completeSwapWithNoRemainingSpareOnlyCleansTheJournal() {
        write("x01")
        write("x02")
        leaveComplete("x02", "x01")
        SyscallLog.before = {
            if (it == "fsync $dir") throw SyscallException("fsync", OsConstants.ENOTSUP)
        }
        putBackReplacedFiles()
        assertEquals(mapOf("x01" to "x02", "x02" to "x01"), snapshot())
        assertFalse(SyscallLog.calls.any { it.startsWith("rename ") })
        assertFalse("rename-batch:" in record)
    }

    @Test fun failedRemovalOfAnUnsyncedIntentIsReportedAndCannotUndoAManualRename() {
        write("a.txt")
        var rejectWrites = false
        SyscallLog.before = {
            if (it == "fsync ${application.noBackupFilesDir}" && "rename-batch:" in record) {
                rejectWrites = true
                throw SyscallException("fsync", OsConstants.EIO)
            }
        }
        DiskSteps.watch({ call ->
            if (rejectWrites && call.renameTarget == journal) call.fail(IOException("full"))
        }) {
            assertThrows(IOException::class.java) { RenameBatch.apply(plan("a.txt")) }
        }
        assertTrue("rename-batch:active:" in record)
        assertReported()
        assertTrue(File(dir, "a.txt").renameTo(File(dir, "x01.txt")))
        remount()
        putBackReplacedFiles()
        assertEquals(mapOf("x01.txt" to "a.txt"), snapshot())
        assertFalse("rename-batch:" in record)
    }

    @Test fun differentVolumesAreRejectedBeforeAnyMoveButFoldersOnOneCardWork() {
        val card = File(dir, "card").apply { mkdir() }
        File(card, "other").mkdir()
        val second = File(dir, "second").apply { mkdir() }
        for (name in listOf("phone", "card/a", "card/other/b", "second/c")) write(name)
        val earlier = plan("phone", "card/a")
        assertTrue(earlier.ready)
        SyscallLog.volumes = listOf(card.path, second.path)
        for (first in listOf("phone", "second/c")) {
            val mixed = plan(first, "card/a")
            assertFalse(mixed.ready)
            assertTrue(mixed.rows.all { it.problem?.name == "MIXED_STORAGE" })
            assertThrows(IOException::class.java) { RenameBatch.apply(mixed) }
        }
        assertThrows(IOException::class.java) { RenameBatch.apply(earlier) }
        assertFalse(SyscallLog.calls.any { it.startsWith("rename ") })
        assertTrue(record.isEmpty())
        RenameBatch.apply(plan("card/a", "card/other/b")).let(RenameBatch::apply)
        assertEquals("card/a", File(card, "a").readText())
        assertEquals("card/other/b", File(card, "other/b").readText())
    }

    @Test fun revokedRollbackDoesNotReserveNamesAfterItsParentDisappears() {
        write("a")
        write("b")
        stopAtRename(2, plan("a", "b"))
        remount()
        DiskSteps.watch({ if (it.method == "io.File.delete") it.fail(IOException("busy")) }) {
            putBackReplacedFiles()
        }
        assertTrue("rename-batch:active:" in record)
        assertTrue(dir.renameTo(File(folder.root, "gone")))
        remount()
        putBackReplacedFiles()
        assertFalse("rename-batch:" in record)
        assertFalse(application.noBackupFilesDir.list()!!.any { it.startsWith("rename-") })
        assertFalse(SyscallLog.calls.any { it.startsWith("rename ") })
    }

    @Test fun completeSwapWithoutSpareReleasesNamesAfterTheParentLinkDisappears() {
        val album = folder.newFolder()
        val alias = File(dir, "alias").toPath()
        Files.createSymbolicLink(alias, album.toPath())
        write("alias/x01")
        write("alias/x02")
        leaveComplete("alias/x02", "alias/x01")
        Files.delete(alias)
        putBackReplacedFiles()
        assertFalse("rename-batch:" in record)
        assertFalse(SyscallLog.calls.any { it.startsWith("rename ") })
        val photo = Paths.get(File(album, "x01").path)
        replaceJournal!!.withVaultTarget(photo, photo, {}) {}
    }

    @Test fun completeSwapWithARealSpareBehindABrokenLinkStillKeepsItsJournal() {
        val album = folder.newFolder()
        val alias = File(dir, "alias").toPath()
        Files.createSymbolicLink(alias, album.toPath())
        write("alias/x01")
        write("alias/x02")
        leaveComplete("alias/x02", "alias/x01")
        val route = RenameRoute.decode(record).single()
        val spare = route.spare!!.toFile()
        assertTrue(route.entries.first().to.toFile().renameTo(spare))
        Files.delete(alias)
        putBackReplacedFiles()
        assertTrue("rename-batch:complete:" in record)
        assertTrue(File(album, spare.name).isFile)
        Files.createSymbolicLink(alias, album.toPath())
        putBackReplacedFiles()
        assertFalse("rename-batch:" in record)
        assertEquals(setOf("x01", "x02"), album.list()!!.toSet())
    }

    @Test fun parentPathThroughTheSelectedFolderIsRejected() {
        val a = File(dir, "a").apply { mkdir() }
        File(dir, "b").mkdir()
        Files.createSymbolicLink(File(a, "link").toPath(), dir.toPath())
        assertTrue(plan("a/link/b").ready)
        val p = plan("a/link/a", "a/link/b")
        assertFalse(p.ready)
        assertThrows(IOException::class.java) { RenameBatch.apply(p) }
        assertFalse(SyscallLog.calls.any { it.startsWith("rename ") })
        assertTrue(record.isEmpty())
    }

    @Test fun intermediateLinkTargetCannotHideTheSelectedFolder() {
        val a = File(dir, "a").apply { mkdir() }
        Files.createSymbolicLink(File(a, "up").toPath(), java.nio.file.Paths.get(".."))
        Files.createSymbolicLink(File(dir, "alias").toPath(), java.nio.file.Paths.get("a/up"))
        assertFalse(plan("alias/a").ready)
        assertTrue(plan("a").ready)
    }

    @Test fun completeSwapReleasesNamesWhenTheParentHasBecomeARegularFile() {
        write("x01")
        write("x02")
        leaveComplete("x02", "x01")
        assertTrue(dir.renameTo(File(folder.root, "moved")))
        dir.writeText("new file")
        SyscallLog.before = {
            // The Linux driver distinguishes a replaced parent from a missing one.
            if (it.startsWith("lstat $dir/")) throw SyscallException("lstat", OsConstants.ENOTDIR)
        }
        putBackReplacedFiles()
        assertFalse("rename-batch:" in record)
        assertEquals("new file", dir.readText())
        assertFalse(SyscallLog.calls.any { it.startsWith("rename ") })
    }

    private fun swapOnCard() {
        SyscallLog.volumes = listOf(dir.path)
        assertTrue(File(dir, "Album").mkdir())
        write("Album/x01", "one")
        write("Album/x02", "two")
        leaveComplete("Album/x02", "Album/x01")
    }

    @Test fun completeSwapWaitsForTheCardAndThenRestoresItsSpare() {
        swapOnCard()
        val route = RenameRoute.decode(record).single()
        val spare = route.spare!!.toFile()
        assertTrue(route.entries.first().to.toFile().renameTo(spare))
        val unplugged = File(folder.root, "unplugged")
        assertTrue(dir.renameTo(unplugged))
        putBackReplacedFiles()
        assertTrue("rename-batch:complete:" in record)
        assertTrue(dir.parentFile!!.canRead())
        assertTrue(unplugged.renameTo(dir))
        remount()
        putBackReplacedFiles()
        assertFalse(spare.exists())
        assertEquals("one", File(dir, "Album/x02").readText())
        assertEquals("two", File(dir, "Album/x01").readText())
        assertFalse("rename-batch:" in record)
    }

    @Test fun completeSwapReleasesADeletedFolderOnAReadableCard() {
        swapOnCard()
        assertTrue(File(dir, "Album").deleteRecursively())
        putBackReplacedFiles()
        assertFalse("rename-batch:" in record)
        assertFalse(SyscallLog.calls.any { it.startsWith("rename ") })
    }

    @Test fun completeSwapWaitsUntilThePhysicalFolderCanBeRead() {
        swapOnCard()
        SyscallLog.before = {
            if (it == "opendir $dir/Album") throw SyscallException("opendir", OsConstants.EACCES)
        }
        putBackReplacedFiles()
        assertTrue("rename-batch:complete:" in record)
        remount()
        putBackReplacedFiles()
        assertFalse("rename-batch:" in record)
    }

    @Test fun revokedSwapDoesNotForgetASpareOnAnUnpluggedCard() {
        SyscallLog.volumes = listOf(dir.path)
        write("x01")
        write("x02")
        stopAtRename(2, plan("x02", "x01"))
        val route = RenameRoute.decode(record).single()
        File(application.noBackupFilesDir, "rename-${route.ticket}").writeText("")
        val unplugged = File(folder.root, "unplugged")
        assertTrue(dir.renameTo(unplugged))
        remount()
        putBackReplacedFiles()
        assertTrue("rename-batch:active:" in record)
        assertTrue(unplugged.renameTo(dir))
        putBackReplacedFiles()
        assertEquals(setOf("x01", "x02"), snapshot().values.toSet())
        assertFalse(route.spare!!.toFile().exists())
        assertFalse("rename-batch:" in record)
    }

    @Test fun previousSwapRecordCanReleaseADeletedFolderOnlyAfterTheCardReturns() {
        val card = "/storage/ABCD-9876"
        val album = "$card/Album"
        val header = JSONArray(listOf("$album/spare", album, java.util.UUID.randomUUID().toString()))
        val row = JSONArray(listOf("$album/a", "$album/b", "old stamp", false))
        journal.writeText("rename-batch:complete:" + JSONArray().put(JSONArray().put(header).put(row)) + "\n")
        remount()
        putBackReplacedFiles()
        assertTrue("rename-batch:complete:" in record)
        SyscallLog.onlyForTheProvider = mapOf(card to dir.path)
        putBackReplacedFiles()
        assertFalse("rename-batch:" in record)
    }
}
