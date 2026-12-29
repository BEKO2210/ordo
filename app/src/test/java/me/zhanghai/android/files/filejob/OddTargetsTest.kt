/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import java.io.File
import java.io.IOException
import java.io.SyncFailedException
import java.nio.file.Files
import java8.nio.file.CopyOption
import java8.nio.file.LinkOption
import java8.nio.file.Path
import java8.nio.file.StandardCopyOption
import java8.nio.file.spi.FileSystemProvider
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.provider.common.PartFileJournal
import me.zhanghai.android.files.provider.common.copyTo
import me.zhanghai.android.files.provider.common.sync
import me.zhanghai.android.files.provider.common.toByteString
import me.zhanghai.android.files.provider.common.toJournalString
import me.zhanghai.android.files.provider.linux.LinuxFileSystemProvider
import me.zhanghai.android.files.provider.linux.SyscallLog
import me.zhanghai.android.files.provider.linux.nameOfDisk
import me.zhanghai.android.files.testing.DiskSteps
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Targets no test had thought of: pipes, folders where a file should go, and names that are no text. */
class OddTargetsTest : KillTestBase() {
    @Before
    fun installProvider() {
        runCatching { FileSystemProvider.installProvider(fs.provider()) }
    }

    private val File.foreign: Path
        get() = fs.path(this)

    /** By its bytes, as readdir() gives it; [linux] only knows text. */
    private val File.raw: Path
        get() = LinuxFileSystemProvider.fileSystem.getPath(nameOfDisk(path))

    private fun prompts() = ScriptedPrompts().apply { answerConflicts(FileJobConflictAction.MERGE_OR_REPLACE, true) }

    // Pipes, as cloud apps hand them out

    @Test(timeout = 60_000)
    fun aPipeTakesATextACopyAndAMove() {
        fs.writesThroughPipes = true
        val notes = put(card, "notes.txt")
        WriteFileJob(notes.foreign, bytes("new"), null).runJobOk()
        assertArrayEquals(bytes("new"), notes.readBytes())
        val picture = put(storage, "a.jpg")
        put(card, "a.jpg", 10)
        CopyFileJob(listOf(picture.linux), card.foreign).runJobOk(prompts())
        assertArrayEquals(picture.readBytes(), File(card, "a.jpg").readBytes())
        put(storage, "b.jpg")
        MoveFileJob(listOf(File(storage, "b.jpg").linux), card.foreign).runJobOk()
        assertArrayEquals(bytes("b.jpg"), File(card, "b.jpg").readBytes())
        assertEquals(setOf("a.jpg", "b.jpg", "notes.txt"), card.list()!!.toSet())
    }

    /** What cannot be synced is no error, but what could not be written is one. */
    @Test
    fun aSyncThatFailsKeepsTheSource() {
        val picture = put(storage, "a.jpg")
        val prompts = prompts().apply { answerErrors(FileJobErrorAction.NEGATIVE) }
        var failed = 0
        DiskSteps.watch({ if (it.method.endsWith(".sync") && failed++ == 0) it.fail(SyncFailedException("sync failed")) }) {
            MoveFileJob(listOf(picture.linux), card.foreign).runJob(prompts)
        }
        assertTrue(failed > 0)
        assertEquals(1, prompts.errors.size)
        assertArrayEquals(bytes("a.jpg"), picture.readBytes())
        assertEquals(emptyList<String>(), card.list()!!.toList())
    }

    // Folders

    @Test
    fun aFolderNeverMakesRoomForAFileOrALink() {
        val file = put(storage, "a.jpg", 10)
        val link = File(storage, "link").also { Files.createSymbolicLink(it.toPath(), File("a.jpg").toPath()) }
        val folder = File(card, "Trip")
        val kept = put(folder, "kept.jpg", 10)
        val options = arrayOf<CopyOption>(StandardCopyOption.REPLACE_EXISTING, LinkOption.NOFOLLOW_LINKS)
        val empty = File(card, "empty").apply { mkdirs() }
        for (source in listOf(file, link)) for (target in listOf(folder, empty)) {
            for ((from, to) in listOf(
                source.linux to target.linux, source.linux to target.foreign, source.foreign to target.linux,
                source.foreign to target.foreign
            )) {
                assertThrows("$from -> $to", IOException::class.java) { from.copyTo(to, *options) }
                assertEquals("$from -> $to", listOf("Trip", "empty"), card.list()!!.sorted())
                assertArrayEquals(bytes("kept.jpg", 10), kept.readBytes())
                assertTrue(empty.isDirectory)
            }
        }
    }

    // Names that are no text

    @Test
    fun aFolderAndAFileWhoseNameIsNoText() {
        // "é" as old Windows sticks and archives have it: the byte 0xE9.
        val target = File(storage, "caf\uF7E9").apply { mkdirs() }
        val old = put(target, "a.jpg").apply { writeBytes(bytes("old")) }
        val picture = put(card, "a.jpg")
        val rules = Rules(listOf(picture.readBytes()), listOf(old.readBytes()), check = {
            "neither the old nor the new file".takeIf { _ -> old.path !in it }
        })
        val disk = DiskSteps(listOf(storage, card, application.noBackupFilesDir))
        val start = disk.take()
        for (source in listOf(picture.foreign, picture.linux)) {
            val move = {
                MoveFileJob(listOf(source), target.raw).runJob(prompts().apply { answerErrors(FileJobErrorAction.NEGATIVE) })
                Unit
            }
            for (powerCut in listOf(false, true)) {
                start.putBack()
                killAtEveryStep(rules, powerCut, move)
            }
            start.putBack()
            failAtEveryStep(rules, move)
            start.putBack()
            move()
            assertEquals(listOf("caf\uF7E9"), storage.list()!!.toList())
            assertEquals(listOf("a.jpg"), target.list()!!.toList())
            assertFalse(picture.exists())
            assertArrayEquals(bytes("a.jpg"), old.readBytes())
            assertNoRecords()
        }
    }

    @Test
    fun aFileWhoseNameIsNoText() {
        val name = "n\uF7E4chste.jpg"
        val picture = put(storage, name)
        val rules = Rules(listOf(picture.readBytes()))
        val start = DiskSteps(listOf(storage, card, application.noBackupFilesDir)).take()
        for (powerCut in listOf(false, true)) {
            start.putBack()
            killAtEveryStep(rules, powerCut) { MoveFileJob(listOf(picture.raw), card.linux).runJobOk() }
            assertArrayEquals(bytes(name), File(card, name).readBytes())
        }
        // The other way through ForeignCopyMove.
        start.putBack()
        val foreign = put(card, "a.jpg")
        val target = File(storage, "copy \uF7E4.jpg")
        for (powerCut in listOf(false, true)) {
            target.writeBytes(bytes("old"))
            killAtEveryStep(Rules(rules.precious + foreign.readBytes(), listOf(bytes("old")), check = { files ->
                "neither the old nor the new file".takeIf { target.path !in files }
            }), powerCut) {
                foreign.foreign.copyTo(target.raw, StandardCopyOption.REPLACE_EXISTING)
            }
        }
        assertEquals(setOf(name, target.name), storage.list()!!.toSet())
    }

    @Test
    fun rawNamesNeverBorrowAnEditUnderTheirDecodedSpelling() {
        for (name in listOf("caf\uF7E9.jpg", "caf\uF7E9/p.jpg")) {
            val picture = put(storage, name)
            val other = File(picture.raw.toString() + ".ordo-edit.json")
            other.parentFile!!.mkdirs()
            other.writeText("somebody else's edit")
            val target = dir("out-${picture.name.length}", card)
            CopyFileJob(listOf(picture.raw), target.linux).runJobOk()
            assertEquals(listOf(picture.name), target.list()!!.toList())
            assertArrayEquals(picture.readBytes(), File(target, picture.name).readBytes())
            DeleteFileJob(listOf(picture.raw), permanently = true).runJobOk()
            assertFalse(picture.exists())
            assertEquals("somebody else's edit", other.readText())
        }
    }

    @Test
    fun explicitlySelectedFilesAllReachAFolderWithARawName() {
        val target = dir("caf\uF7E9", storage)
        val picture = put(card, "p.jpg")
        val edit = put(card, "p.jpg.ordo-edit.json")
        val selected = listOf(picture.linux, edit.linux)
        val expected = listOf(picture, edit).associate { it.name to it.readBytes() }

        MoveFileJob(selected, target.raw).runJobOk()

        assertEquals(expected.keys, target.list()!!.toSet())
        for ((name, bytes) in expected) assertArrayEquals(bytes, File(target, name).readBytes())
        assertTrue(card.list()!!.isEmpty())
    }

    private fun assertNoRecords() {
        for (name in listOf("part-files", "replaced-files")) {
            assertEquals(name, "", File(application.noBackupFilesDir, name).takeIf { it.exists() }?.readText().orEmpty())
        }
    }

    /** A part file that vanished must not come back empty and take the target's place. */
    @Test
    fun syncingMakesNoFile() {
        val missing = File(storage, "missing")
        assertThrows(IOException::class.java) { missing.sync() }
        assertFalse(missing.exists())
    }

    // The journals

    @Test
    fun aRecordGoesWhateverItsFolderIsCalledAndWhoeverMaySeeIt() {
        val file = File(folder.root, "journal")
        val journal = PartFileJournal(file)
        val odd = File(storage, "caf\uF7E9").apply { mkdirs() }
        SyscallLog.onlyForTheProvider = mapOf("/data/only-root" to dir("only-root").path)
        for (part in listOf(File(odd, ".a.ordo-part").raw, File("/data/only-root/.a.ordo-part").linux, File(card, ".a.ordo-part").linux)) {
            journal.record(part.toJournalString())
            journal.forget(part.toJournalString())
            assertEquals("$part", "", file.readText())
        }
        // Pulled out: this one has to wait.
        val out = File(folder.root, "no card/.a.ordo-part").linux.toJournalString()
        journal.record(out)
        journal.forget(out)
        assertEquals("$out\n", file.readText())
    }

    /** What is left in the journal of replaces after another one is done still leads to the only copy of a file. */
    @Test
    fun aPowerCutLeavesTheOtherRecords() {
        val folder = dir("journal")
        val file = File(folder, "replaced-files")
        fun record(name: String) = PartFileJournal.replaceRecord("$card/$name", "$card/.$name.ordo-bak")
        fun assertKeeps(what: String, action: (PartFileJournal) -> Unit) {
            file.writeText(record("a") + "\n" + record("b") + "\n")
            for (state in DiskSteps(listOf(folder), powerCut = true).record { action(PartFileJournal(file, true)) }) {
                state.putBack()
                assertTrue("$what, power cut before ${state.before}", record("b") in file.readText().lines())
            }
        }
        assertKeeps("forget") { journal ->
            journal.record(record("a"))
            journal.forget(record("a"))
        }
        assertKeeps("put back") { it.putBack({ path -> if ("b" in path.substringAfterLast('/').take(2)) null else false }) { _, _ -> } }
        assertEquals(record("b") + "\n", file.readText())
    }
}
