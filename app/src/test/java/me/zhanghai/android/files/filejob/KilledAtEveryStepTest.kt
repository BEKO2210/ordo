/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import android.system.OsConstants
import java.io.File
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.provider.linux.SyscallLog
import me.zhanghai.android.files.provider.linux.syscall.SyscallException
import me.zhanghai.android.files.testing.DiskSteps
import me.zhanghai.android.files.trash.Trash
import me.zhanghai.android.files.vault.Vault
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.shadows.ShadowToast

/**
 * Every operation, stopped at every single step: the process is killed there, or that step fails, or everything does from
 * there on (a drive that was pulled out), or the user cancels. No file may be lost or half.
 */
class KilledAtEveryStepTest : KillTestBase() {
    private fun folder(parent: File): List<ByteArray> = listOf("Trip/a.jpg", "Trip/deep/b.jpg", "Trip/deep/c.jpg")
        .map { put(parent, it, 60_000).readBytes() }

    /** Replaces and merges everything, and leaves out what fails. */
    private fun prompts() = ScriptedPrompts().apply {
        answerConflicts(FileJobConflictAction.MERGE_OR_REPLACE, true)
        answerErrors(FileJobErrorAction.NEGATIVE)
    }

    private fun FileJob.go() {
        runJob(prompts())
    }

    /** [start] makes the files, [action] runs on them: stopped by a kill, then by every other fault. */
    private fun stopAtEveryStep(start: () -> Rules, action: () -> Unit) {
        val rules = start()
        val disk = DiskSteps(listOf(storage, card, application.noBackupFilesDir)).take()
        killAtEveryStep(rules, false, action)
        disk.putBack()
        killAtEveryStep(rules, true, action)
        disk.putBack()
        failAtEveryStep(rules, action)
        // And without any fault it does what it should.
        disk.putBack()
        action()
        assertEquals(null, ShadowToast.getTextOfLatestToast())
    }

    /** Else a green test would say nothing: a careless copy is noticed. */
    @Test
    fun theHarnessNoticesHalfAFileAndALostOne() {
        val source = put(storage, "a.jpg")
        val rules = Rules(listOf(source.readBytes()))

        val copy = assertThrows(AssertionError::class.java) {
            killAtEveryStep(rules) { source.copyTo(File(card, "a.jpg")) }
        }
        assertTrue(copy.message, "half a file" in copy.message!!)
        File(card, "a.jpg").delete()
        val move = assertThrows(AssertionError::class.java) {
            killAtEveryStep(rules) {
                val bytes = source.readBytes()
                source.delete()
                source.writeBytes(bytes)
            }
        }
        assertTrue(move.message, "is lost" in move.message!!)
        File(card, "a.jpg").delete()
        val failed = assertThrows(AssertionError::class.java) {
            failAtEveryStep(rules) { source.copyTo(File(card, "a.jpg")) }
        }
        assertTrue(failed.message, "half a file" in failed.message!!)
    }

    @Test
    fun copyToAnotherVolume() {
        stopAtEveryStep({ Rules(folder(storage), isSourceKept = true) }) {
            CopyFileJob(listOf(File(storage, "Trip").linux), card.linux).go()
        }
        assertEquals(6, listOf(storage, card).sumOf { it.walk().count { file -> file.isFile } })
    }

    @Test
    fun moveInsideAVolume() {
        val target = File(storage, "Pictures").apply { mkdirs() }
        stopAtEveryStep({ Rules(folder(storage)) }) {
            MoveFileJob(listOf(File(storage, "Trip").linux), target.linux).go()
        }
        assertTrue(File(target, "Trip/deep/c.jpg").isFile)
    }

    @Test
    fun moveToAnotherVolume() {
        stopAtEveryStep({ Rules(folder(storage)) }) { MoveFileJob(listOf(File(storage, "Trip").linux), card.linux).go() }
        assertEquals(listOf("Trip"), card.list()!!.toList())
        assertEquals(emptyList<String>(), storage.list()!!.toList())
    }

    @Test
    fun moveFromACard() {
        stopAtEveryStep({ Rules(folder(card)) }) { MoveFileJob(listOf(File(card, "Trip").linux), storage.linux).go() }
        assertEquals(listOf("Trip"), storage.list()!!.toList())
        assertEquals(emptyList<String>(), card.list()!!.toList())
    }

    /** What file systems and cards make trouble with: long, invisible, almost the same. */
    @Test
    fun namesOfEveryKind() {
        val names = listOf(
            "ü".repeat(127), "x".repeat(250) + ".jpg", " a ", "-rf", "a\\b", "50%.jpg", "%41.jpg", "🎉👨‍👩‍👧.jpg", ".hidden", "...",
            // One letter and two, and two files where the case counts.
            "caf\u00e9.jpg", "cafe\u0301.jpg", "Case.jpg", "case.jpg", "a.ordo-part", "two\nlines.jpg"
        )
        fun start() = Rules(names.map { put(storage, "Trip/$it", 9_000).readBytes() })
        stopAtEveryStep(::start) { MoveFileJob(listOf(File(storage, "Trip").linux), card.linux).go() }
        assertEquals(names.toSet(), File(card, "Trip").list()!!.toSet())
        card.listFiles()!!.forEach { it.deleteRecursively() }
        val rules = start()
        val files = names.map { File(storage, "Trip/$it").linux }
        killAtEveryStep(rules) { MoveToVaultJob(files).go() }
        killAtEveryStep(rules) { RestoreVaultJob(Vault.store.entries()).go() }
        assertEquals(names.toSet(), File(storage, "Trip").list()!!.toSet())
        killAtEveryStep(rules) { DeleteFileJob(files).go() }
        killAtEveryStep(rules) { RestoreTrashJob(Trash.entries()).go() }
        assertEquals(names.toSet(), File(storage, "Trip").list()!!.toSet())
    }

    /** One file of the name is there and gets replaced, another one there stays. */
    private fun mergeRules(target: File, isSourceKept: Boolean = false): Rules {
        val files = folder(storage)
        val old = put(target, "Trip/deep/b.jpg").apply { writeBytes(bytes("old b")) }
        val kept = put(target, "Trip/deep/kept.jpg")
        return Rules(files + kept.readBytes(), listOf(old.readBytes()), isSourceKept = isSourceKept, check = {
            "neither the old nor the new b.jpg".takeIf { _ -> old.path !in it }
        })
    }

    @Test
    fun moveIntoAFolderOnAnotherVolumeThatHasSomeOfTheFiles() {
        stopAtEveryStep({ mergeRules(card) }) { MoveFileJob(listOf(File(storage, "Trip").linux), card.linux).go() }
        assertEquals(emptyList<String>(), storage.list()!!.toList())
    }

    @Test
    fun moveIntoAFolderThatHasSomeOfTheFiles() {
        val target = File(storage, "Pictures")
        stopAtEveryStep({ mergeRules(target) }) { MoveFileJob(listOf(File(storage, "Trip").linux), target.linux).go() }
        assertEquals(listOf("Pictures"), storage.list()!!.toList())
    }

    @Test
    fun copyIntoAFolderThatHasSomeOfTheFiles() {
        stopAtEveryStep({ mergeRules(card, isSourceKept = true) }) {
            CopyFileJob(listOf(File(storage, "Trip").linux), card.linux).go()
        }
    }

    /** Some drivers for cards and sticks refuse to rename over a file: then the old one steps aside first. */
    @Test
    fun copyOverAFileWhereARenameReplacesNothing() {
        SyscallLog.before = {
            val (_, target) = (it.removePrefix("rename ").split(" -> ") + "").take(2)
            if (it.startsWith("rename ") && File(target).exists()) throw SyscallException("rename", OsConstants.EPERM)
        }
        stopAtEveryStep({ mergeRules(card, isSourceKept = true) }) {
            CopyFileJob(listOf(File(storage, "Trip").linux), card.linux).go()
        }
        assertArrayEquals(File(storage, "Trip/deep/b.jpg").readBytes(), File(card, "Trip/deep/b.jpg").readBytes())
    }

    @Test
    fun deleteForGood() {
        folder(storage)
        val kept = put(storage, "kept.jpg").readBytes()
        val files = File(storage, "Trip").walk().filter { it.isFile }.map { it.readBytes() }.toList()
        stopAtEveryStep({ Rules(listOf(kept), files) }) {
            DeleteFileJob(listOf(File(storage, "Trip").linux), permanently = true).go()
        }
        assertEquals(listOf("kept.jpg"), storage.list()!!.toList())
    }

    @Test
    fun rename() {
        stopAtEveryStep({ Rules(listOf(put(storage, "a.jpg").readBytes())) }) {
            RenameFileJob(File(storage, "a.jpg").linux, "b.jpg").go()
        }
        assertTrue(File(storage, "b.jpg").isFile)
    }

    @Test
    fun moveToTheTrash() {
        stopAtEveryStep({ Rules(folder(storage)) }) {
            // "Skip" is the first button of this question.
            DeleteFileJob(listOf(File(storage, "Trip").linux))
                .runJob(prompts().apply { answerErrors(FileJobErrorAction.POSITIVE) })
        }
        assertEquals(1, Trash.entries().size)
    }

    @Test
    fun putBackFromTheTrash() {
        val rules = Rules(folder(storage))
        DeleteFileJob(listOf(File(storage, "Trip").linux)).runJobOk()
        stopAtEveryStep({ rules }) { RestoreTrashJob(Trash.entries()).go() }
        assertTrue(File(storage, "Trip/deep/c.jpg").isFile)
    }

    private fun pictures(): List<File> = listOf("a.jpg", "b.jpg").map { put(storage, it) }

    @Test
    fun moveIntoTheVault() {
        stopAtEveryStep({ Rules(pictures().map { it.readBytes() }) }) {
            MoveToVaultJob(listOf("a.jpg", "b.jpg").map { File(storage, it).linux }).go()
        }
        assertEquals(2, Vault.store.entries().size)
    }

    /** The very first file: the vault's key is made with it. One that did not reach the disk opens nothing later. */
    @Test
    fun moveIntoTheFirstVault() {
        val picture = put(storage, "a.jpg")
        File(application.noBackupFilesDir, "vault.keyset").delete()
        stopAtEveryStep({ Rules(listOf(picture.readBytes())) }) {
            openVault()
            MoveToVaultJob(listOf(picture.linux)).go()
        }
        assertEquals(1, Vault.store.entries().size)
    }

    @Test
    fun takeOutOfTheVault() {
        val files = pictures()
        val rules = Rules(files.map { it.readBytes() })
        MoveToVaultJob(files.map { it.linux }).runJobOk()
        stopAtEveryStep({ rules }) { RestoreVaultJob(Vault.store.entries()).go() }
        assertTrue(files.all { it.isFile })
    }

    /** Everything that deletes its source on another volume. */
    @Test
    fun theNamesOfWhatWasMovedAreOnTheDiskAtTheEnd() {
        folder(storage)
        assertNamesAreSynced { MoveFileJob(listOf(File(storage, "Trip").linux), card.linux).runJobOk() }
        val pictures = pictures()
        MoveToVaultJob(pictures.map { it.linux }).runJobOk()
        assertNamesAreSynced { RestoreVaultJob(Vault.store.entries()).runJobOk() }
    }

    @Test
    fun saveInTheTextEditor() {
        val file = put(storage, "notes.txt")
        val new = bytes("new notes")
        stopAtEveryStep({
            Rules(emptyList(), listOf(file.readBytes(), new), check = {
                "neither the old nor the new text".takeIf { _ -> file.path !in it }
            })
        }) { WriteFileJob(file.linux, new, null).go() }
        assertArrayEquals(new, file.readBytes())
    }
}
