/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import java.io.File
import java8.nio.file.Path
import java8.nio.file.spi.FileSystemProvider
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.testing.DiskSteps
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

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
