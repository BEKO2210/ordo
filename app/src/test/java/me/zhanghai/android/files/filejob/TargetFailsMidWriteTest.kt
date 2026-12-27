/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import java.io.File
import java.nio.file.Files
import kotlin.random.Random
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * #446: the target stops taking bytes in the middle of a file, as a volume that fills up, a card that is pulled or a
 * share that drops does. Afterwards every file is whole in exactly one place, a file that was to be replaced still has
 * its old content, and no half file is left.
 */
class TargetFailsMidWriteTest : FileJobTestBase() {
    /** The target on a second volume: a move there is a copy, then a delete of the source. */
    private val otherVolume = NioTestFileSystem()

    private val content = listOf("1.bin", "2.bin", "3.bin").associateWith { Random(it.hashCode()).nextBytes(50_000) }

    private fun source(): File = dir("src").also { content.forEach { (name, bytes) -> File(it, name).writeBytes(bytes) } }

    private fun File.sources() = content.keys.map { File(this, it).path() }

    /** The [nth] file opened for writing on the other volume fails after 10,000 of its 50,000 bytes. */
    private fun failTheWriteOf(nth: Int) {
        var opened = 0
        otherVolume.wrapOutput = { _, stream ->
            if (++opened == nth) FailingAfter(stream, 10_000, "No space left on device") else stream
        }
    }

    private fun skipErrors() = ScriptedPrompts().apply { answerErrors(FileJobErrorAction.NEGATIVE) }

    private fun assertWhole(name: String, dir: File) = assertArrayEquals(name, content.getValue(name), File(dir, name).readBytes())

    private fun names(dir: File) = dir.list()!!.sorted()

    @Test(timeout = 60_000)
    fun aMoveKeepsTheFileItsTargetHadNoRoomFor() {
        val source = source()
        val target = dir("target")
        failTheWriteOf(2)

        val prompts = MoveFileJob(source.sources(), otherVolume.path(target)).runJobOk(skipErrors())

        assertEquals(1, prompts.errors.size)
        // Each file in one place, whole; nothing with another name beside them.
        assertEquals(listOf("2.bin"), names(source))
        assertEquals(listOf("1.bin", "3.bin"), names(target))
        assertWhole("2.bin", source)
        assertWhole("1.bin", target)
        assertWhole("3.bin", target)
    }

    @Test(timeout = 60_000)
    fun aCopyLeavesNoHalfFileWhereItsTargetHadNoRoom() {
        val source = source()
        val target = dir("target")
        failTheWriteOf(2)

        val prompts = CopyFileJob(source.sources(), otherVolume.path(target)).runJobOk(skipErrors())

        assertEquals(1, prompts.errors.size)
        assertEquals(content.keys.sorted(), names(source))
        content.keys.forEach { assertWhole(it, source) }
        assertEquals(listOf("1.bin", "3.bin"), names(target))
        assertWhole("1.bin", target)
        assertWhole("3.bin", target)
    }

    @Test(timeout = 60_000)
    fun aMoveOverAnExistingFileKeepsTheOldOneWhenTheNewOneDoesNotFit() {
        val source = source()
        val target = dir("target")
        File(target, "2.bin").writeText("the old file")
        failTheWriteOf(1)
        val prompts = skipErrors().apply { answerConflicts(FileJobConflictAction.MERGE_OR_REPLACE) }

        MoveFileJob(listOf(File(source, "2.bin").path()), otherVolume.path(target)).runJobOk(prompts)

        assertEquals(listOf("2.bin"), prompts.conflicts)
        assertEquals(1, prompts.errors.size)
        assertEquals(listOf("2.bin"), names(target))
        assertEquals("the old file", File(target, "2.bin").readText())
        assertWhole("2.bin", source)
    }

    @Test(timeout = 60_000)
    fun tryAgainMovesTheFileOnceTheTargetTakesItAgain() {
        val source = source()
        val target = dir("target")
        failTheWriteOf(2)
        val prompts = ScriptedPrompts().apply { answerErrors(FileJobErrorAction.POSITIVE) }

        MoveFileJob(source.sources(), otherVolume.path(target)).runJobOk(prompts)

        assertEquals(1, prompts.errors.size)
        assertEquals(emptyList<String>(), names(source))
        assertEquals(content.keys.sorted(), names(target))
        content.keys.forEach { assertWhole(it, target) }
    }

    @Test(timeout = 60_000)
    fun stoppingAtTheErrorLeavesTheRestWhereItWas() {
        val source = source()
        val target = dir("target")
        failTheWriteOf(2)
        val prompts = ScriptedPrompts().apply { answerErrors(FileJobErrorAction.NEUTRAL) }

        MoveFileJob(source.sources(), otherVolume.path(target)).runJobOk(prompts)

        assertEquals(1, prompts.errors.size)
        assertEquals(listOf("2.bin", "3.bin"), names(source))
        assertEquals(listOf("1.bin"), names(target))
        assertWhole("2.bin", source)
        assertWhole("3.bin", source)
        assertWhole("1.bin", target)
    }

    /** FAT, exFAT and most cloud folders know no links, which only shows once the name is free. */
    @Test(timeout = 60_000)
    fun aLinkTheTargetCannotHoldLeavesTheFileItWasToReplace() {
        val link = File(dir("src"), "notes.txt")
        Files.createSymbolicLink(link.toPath(), File("elsewhere").toPath())
        val target = dir("target")
        File(target, "notes.txt").writeText("the old file")
        otherVolume.knowsLinks = false
        val prompts = skipErrors().apply { answerConflicts(FileJobConflictAction.MERGE_OR_REPLACE) }

        CopyFileJob(listOf(link.path()), otherVolume.path(target)).runJobOk(prompts)

        assertEquals(1, prompts.errors.size)
        assertEquals(mapOf("notes.txt" to "the old file"), tree(target))
        otherVolume.knowsLinks = true
        CopyFileJob(listOf(link.path()), otherVolume.path(target)).runJobOk(prompts)
        assertEquals("elsewhere", Files.readSymbolicLink(File(target, "notes.txt").toPath()).toString())
        assertEquals(listOf("notes.txt"), names(target))
    }
}
