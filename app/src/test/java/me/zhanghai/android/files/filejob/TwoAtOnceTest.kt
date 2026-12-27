/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import java.io.File
import me.zhanghai.android.files.trash.Trash
import me.zhanghai.android.files.vault.Vault
import org.junit.Test

/**
 * Two operations on the same files, and files another app changes meanwhile: the second one runs through at every single
 * step of the first. Whatever comes of it, no file is lost or half.
 */
class TwoAtOnceTest : KillTestBase() {
    private val trip: File
        get() = File(storage, "Trip")

    private fun folder(leftovers: Boolean = false): Rules =
        Rules(listOf("Trip/a.jpg", "Trip/deep/b.jpg").map { put(storage, it, 60_000).readBytes() }, leftovers = leftovers)

    private fun FileJob.go() {
        runJob(ScriptedPrompts().apply {
            answerConflicts(FileJobConflictAction.MERGE_OR_REPLACE, true)
            answerErrors(FileJobErrorAction.NEGATIVE)
        })
    }

    private fun both(rules: Rules, first: () -> Unit, second: () -> Unit) {
        during("the second one", rules, first, second)
        during("the first one", rules, second, first)
    }

    /**
     * [meanwhile] at every step of [action], but not between its last look at a file and the delete right after: without
     * locks nothing can notice what happens in that moment.
     */
    private fun during(what: String, rules: Rules, action: () -> Unit, meanwhile: () -> Unit) =
        atEveryStep(what, rules, false, action) { call, isFirst ->
            if (isFirst && !("unlink" in call.method && ".ordo-" !in "$call")) meanwhile()
        }

    @Test
    fun copyAndTrash() = both(folder(), { CopyFileJob(listOf(trip.linux), card.linux).go() }) {
        DeleteFileJob(listOf(trip.linux)).go()
    }

    @Test
    fun moveAndTrash() = both(folder(), { MoveFileJob(listOf(trip.linux), card.linux).go() }) {
        DeleteFileJob(listOf(trip.linux)).go()
    }

    @Test
    fun twoMovesToDifferentPlaces() {
        val pictures = File(storage, "Pictures").apply { mkdirs() }
        both(folder(), { MoveFileJob(listOf(trip.linux), card.linux).go() }) {
            MoveFileJob(listOf(trip.linux), pictures.linux).go()
        }
    }

    @Test
    fun twoMovesToTheSamePlace() {
        val move = { MoveFileJob(listOf(trip.linux), card.linux).go() }
        during("the same move", folder(), move, move)
    }

    @Test
    fun moveAndRename() = both(folder(), { MoveFileJob(listOf(trip.linux), card.linux).go() }) {
        RenameFileJob(File(trip, "a.jpg").linux, "c.jpg").go()
    }

    /** The second one takes the first one's part file along, under a name no record knows: hidden, and no loss. */
    @Test
    fun moveThereAndBack() = both(folder(leftovers = true), { MoveFileJob(listOf(trip.linux), card.linux).go() }) {
        MoveFileJob(listOf(File(card, "Trip").linux), storage.linux).go()
    }

    @Test
    fun puttingBackFromTheTrashTwice() {
        val rules = folder()
        DeleteFileJob(listOf(trip.linux)).runJobOk()
        val entries = Trash.entries()
        val putBack = { RestoreTrashJob(entries).go() }
        during("the same again", rules, putBack, putBack)
    }

    /** What is thrown away for good may go, but nothing else, and no half file may come back. */
    @Test
    fun puttingBackWhileTheTrashIsEmptied() {
        val gone = folder().precious
        val kept = put(storage, "kept.jpg").readBytes()
        DeleteFileJob(listOf(trip.linux)).runJobOk()
        val entries = Trash.entries()
        both(Rules(listOf(kept), gone), { RestoreTrashJob(entries).go() }) {
            DeleteFileJob(entries.flatMap { listOf(it.file.linux, it.infoFile.linux) }, permanently = true).go()
        }
    }

    @Test
    fun intoTheVaultTwice() {
        val picture = put(storage, "a.jpg")
        val hide = { MoveToVaultJob(listOf(picture.linux)).go() }
        during("the same again", Rules(listOf(picture.readBytes())), hide, hide)
    }

    @Test
    fun intoTheVaultAndIntoTheTrash() {
        val picture = put(storage, "a.jpg")
        both(Rules(listOf(picture.readBytes())), { MoveToVaultJob(listOf(picture.linux)).go() }) {
            DeleteFileJob(listOf(picture.linux)).go()
        }
    }

    @Test
    fun outOfTheVaultTwice() {
        val picture = put(storage, "a.jpg")
        val rules = Rules(listOf(picture.readBytes()))
        MoveToVaultJob(listOf(picture.linux)).runJobOk()
        val entries = Vault.store.entries()
        val putBack = { RestoreVaultJob(entries).go() }
        during("the same again", rules, putBack, putBack)
    }

    /** A recording or a download writes on: what it wrote last must be somewhere, not only what was copied. */
    private fun changedMeanwhile(move: (File) -> Unit) {
        val file = put(storage, "a.jpg")
        val old = file.readBytes()
        val more = bytes("more", 1000)
        var hasMore = false
        atEveryStep("written on", Rules(emptyList(), listOf(old, old + more), check = { files ->
            "what was written meanwhile is lost".takeIf { hasMore && files.values.none { it.contentEquals(old + more) } }
        }), false, { hasMore = false; move(file) }) { call, isFirst ->
            // As in during().
            if (isFirst && file.exists() && !("unlink" in call.method && file.path in "$call")) {
                file.appendBytes(more)
                hasMore = true
            }
        }
    }

    @Test
    fun aFileWrittenOnWhileItMovesToAnotherVolume() = changedMeanwhile { MoveFileJob(listOf(it.linux), card.linux).go() }

    @Test
    fun aFileWrittenOnWhileItMovesIntoTheVault() = changedMeanwhile { MoveToVaultJob(listOf(it.linux)).go() }

    @Test
    fun aFileWrittenOnWhileItMovesIntoTheTrash() = changedMeanwhile { DeleteFileJob(listOf(it.linux)).go() }
}
