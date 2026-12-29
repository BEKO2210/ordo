/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.trash

import io.mockk.every
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkObject
import io.mockk.unmockkStatic
import java.io.IOException
import java8.nio.file.Path
import java8.nio.file.Paths
import androidx.lifecycle.SavedStateHandle
import me.zhanghai.android.files.R
import me.zhanghai.android.files.analysis.AnalysisActivity
import me.zhanghai.android.files.analysis.AnalysisState
import me.zhanghai.android.files.analysis.AnalysisViewModel
import me.zhanghai.android.files.analysis.DuplicateSelection
import me.zhanghai.android.files.filejob.AnalysisFileJob
import me.zhanghai.android.files.analysis.StorageAnalysis
import me.zhanghai.android.files.filejob.DuplicateFileJob
import me.zhanghai.android.files.filejob.DeleteFileJob
import me.zhanghai.android.files.filejob.FileJobErrorAction
import me.zhanghai.android.files.filejob.FileJobService
import me.zhanghai.android.files.filejob.FileJobTestBase
import me.zhanghai.android.files.filejob.ScriptedPrompts
import me.zhanghai.android.files.testing.idleMainUntil
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class TrashUndoTest : FileJobTestBase() {
    @Before
    fun mapStorage() {
        mockkStatic(Paths::class)
        every { Paths.get(any<String>(), *anyVararg<String>()) } answers { fs.getPath(firstArg()) }
        mockkObject(Trash)
        every { Trash.isEnabled } returns true
        every { Trash.canTrash(any()) } returns true
        every { Trash.rootOf(any()) } answers {
            firstArg<String>().takeIf { it.startsWith(folder.root.path + "/") }?.let { folder.root.path }
        }
    }

    @After
    fun unmapStorage() {
        unmockkObject(Trash)
        unmockkStatic(Paths::class)
    }

    private fun duplicateJob(vararg remove: java.io.File, permanent: Boolean = false): DuplicateFileJob {
        val scan = StorageAnalysis.scan(folder.root, { false }) {}
        val paths = remove.map { it.path }.toSet()
        val selection = DuplicateSelection(folder.root.path, StorageAnalysis.duplicates(scan), paths)
        return DuplicateFileJob(selection, if (permanent) paths else emptySet())
    }

    @Test
    fun duplicateJobMovesOnlyChosenPathsAndRestoresEqualNamesWithoutReplacingAnything() {
        val keep = file("Download/base.apk", "same")
        val one = file("WhatsApp/base.apk", "same")
        val two = file("Telegram/base.apk", "same")
        val untouched = file("other/base.apk", "different")
        val job = duplicateJob(one, two)
        job.runJobOk()
        assertEquals(setOf(one.path, two.path), job.removed)
        assertEquals(2, job.entries.map { it.file }.distinct().size)
        assertEquals(setOf(one.path, two.path), job.entries.map { it.originalPath }.toSet())
        assertEquals("same", keep.readText())
        assertEquals("different", untouched.readText())
        one.writeText("new")
        var restored: List<Path>? = null
        FileJobService.restoreFromTrash(job.entries, controller.get()) { restored = it }
        idleMainUntil { restored != null }
        assertEquals(2, restored!!.size)
        assertEquals("new", one.readText())
        assertEquals("same", java.io.File(one.parentFile, "base (1).apk").readText())
        assertEquals("same", two.readText())
        assertEquals("same", keep.readText())
    }

    @Test
    fun duplicateJobNeverFallsBackToDeletionOrDescendsIntoAReplacementFolder() {
        val keep = file("Download/base.apk", "same")
        val path = file("WhatsApp/base.apk", "same")
        val job = duplicateJob(path)
        every { Trash.moveToTrashEntry(path.path(), any()) } throws IOException("full")
        job.runJobOk()
        assertTrue(job.removed.isEmpty())
        assertEquals(1, job.failures)
        val permanent = duplicateJob(path, permanent = true)
        assertTrue(path.delete())
        val nested = file("WhatsApp/base.apk/important")
        permanent.runJobOk()
        assertTrue(permanent.removed.isEmpty())
        assertTrue(nested.exists())
        assertTrue(keep.exists())
    }

    @Test
    fun finalCheckRunsAfterTrashPreparationAndRemovesTheUnusedRecord() {
        val source = file("Download/base.apk", "same")
        val result = runCatching {
            Trash.moveToTrashEntry(source.path()) {
                assertEquals(1, Trash.infoDir(folder.root.path).list()!!.size)
                false
            }
        }
        assertTrue(result.exceptionOrNull() is IOException)
        assertEquals("same", source.readText())
        assertTrue(Trash.infoDir(folder.root.path).list()!!.isEmpty())
    }

    @Test
    fun duplicateUndoOutsideTrashNeedsTheKeptBytesAndAFreeName() {
        val keep = file("Download/base.apk", "same")
        val path = file("Android/media/app/base.apk", "same")
        val job = duplicateJob(path, permanent = true)
        job.runJobOk()
        assertEquals(setOf(path.path), job.removed)
        assertFalse(path.exists())
        assertEquals("same", keep.readText())
        path.writeText("occupied")
        assertEquals(0, job.recreateCopies())
        assertEquals("occupied", path.readText())
        assertTrue(path.delete())
        assertEquals(1, job.recreateCopies())
        assertEquals("same", path.readText())
        assertTrue(path.delete())
        keep.writeText("edit")
        assertEquals(0, job.recreateCopies())
        assertFalse(path.exists())
    }

    @Test
    fun mixedDuplicateJobSeparatesPermanentDeletesFromUndoableTrashEntries() {
        val keep = file("DCIM/base.apk", "same")
        val download = file("Download/base.apk", "same")
        val chat = file("Android/media/app/base.apk", "same")
        every { Trash.canTrash(chat.path()) } returns false
        val job = DuplicateFileJob(duplicateJob(download, chat).selection, setOf(chat.path))
        job.runJobOk()
        assertEquals(setOf(download.path, chat.path), job.removed)
        assertEquals(download.path, job.entries.single().originalPath)
        assertEquals("same", keep.readText())
        assertFalse(chat.exists())
        assertFalse(download.exists())
        assertEquals(1, job.recreateCopies())
        assertEquals("same", chat.readText())
        assertFalse(download.exists())
    }

    @Test
    fun mixedAnalysisPageCannotRetryAnUnsafeGroupAsIndividualFiles() {
        val keep = file("Download/keep.apk", "same")
        val duplicate = file("WhatsApp/sent.apk", "same")
        val other = file("Download/other.apk", "different")
        val selection = duplicateJob(duplicate).selection
        val individual = StorageAnalysis.scan(folder.root, { false }) {}.single { it.path == other.path }
        val job = DuplicateFileJob(selection, emptySet(), listOf(individual))
        assertTrue(keep.delete())
        job.runJobOk()
        assertEquals(setOf(other.path), job.removed)
        assertEquals(setOf(duplicate.path), job.skipped)
        assertEquals("same", duplicate.readText())
        assertFalse(other.exists())
    }

    @Test
    fun analysisWaitsForResultsLeavesFailuresAndRestoresOnlySuccessfulTrashMoves() {
        val good = file("Download/good.txt")
        val permanent = file("Android/media/app/remove.txt")
        val changed = file("Download/changed.txt")
        val failed = file("Download/failed.txt")
        val vm = AnalysisViewModel(SavedStateHandle(mapOf(AnalysisActivity.EXTRA_ROOT to folder.root.path)))
        idleMainUntil { vm.state.value is AnalysisState.Done }
        fun paths() = (vm.state.value as AnalysisState.Done).result.files.map { it.path }.toSet()
        val scan = (vm.state.value as AnalysisState.Done).result
        val job = AnalysisFileJob(scan.root, scan.files, setOf(permanent.path))
        changed.appendText("changed since scan")
        every { Trash.moveToTrashEntry(failed.path(), any()) } throws IOException("ENOSPC")
        vm.deleteFiles(job, controller.get())
        assertEquals(scan.files.map { it.path }.toSet(), paths())
        idleMainUntil { vm.deleteResult.value === job }
        assertEquals(setOf(good.path, permanent.path), job.removed)
        assertEquals(setOf(changed.path, failed.path), paths())
        assertEquals(R.string.analysis_skipped, vm.problems[changed.path])
        assertEquals(R.string.file_job_reason_full, vm.problems[failed.path])
        assertEquals(1, job.undoCount)
        vm.undoDelete(job, controller.get())
        idleMainUntil { vm.deleteBusy.value == false && vm.state.value is AnalysisState.Done }
        assertEquals(setOf(good.path, changed.path, failed.path), paths())
        assertFalse(permanent.exists())
        assertTrue(good.exists())
        assertEquals(false, vm.undoFailed.value)
    }

    @Test
    fun analysisNeverRemovesAFilledFolderOrAFileReplacedWithADirectory() {
        val empty = dir("empty")
        val target = file("was-file")
        val folders = mutableListOf<me.zhanghai.android.files.analysis.ScannedFile>()
        val scan = StorageAnalysis.scan(folder.root, { false }, folders) {}
        val child = file("empty/now-full")
        assertTrue(target.delete())
        val other = file("was-file/child")
        val folderJob = AnalysisFileJob(folder.root.path, folders, setOf(empty.path), folders = true)
        val fileJob = AnalysisFileJob(folder.root.path, scan, emptySet())
        folderJob.runJobOk()
        fileJob.runJobOk()
        assertEquals(setOf(empty.path), folderJob.skipped)
        assertEquals(setOf(target.path), fileJob.skipped)
        assertTrue(child.exists())
        assertTrue(other.exists())
    }

    @Test
    fun undoRestoresOnlyThisActionIncludingFoldersAndUsesTheExistingConflictRule() {
        val older = file("older.txt", "older")
        val olderEntry = Trash.moveToTrashEntry(older.path())
        val a = file("docs/a.txt", "original")
        val album = dir("album")
        file("nested/photo.txt", "photo", album)
        val job = DeleteFileJob(listOf(a.path(), album.path()))
        job.runJobOk()
        assertFalse(a.exists())
        assertFalse(album.exists())
        val journal = job.trashJournal()
        assertEquals(2, journal.done)
        assertEquals(setOf(a.path, album.path), journal.trashed.map { it.original.path }.toSet())
        file("docs/a.txt", "new occupant")
        var restored: List<Path>? = null
        val undo = TrashUndo { restored = it }
        undo.offer(journal)
        undo.undo(journal, controller.get())
        undo.undo(journal, controller.get()) // One tap cannot schedule the entries twice.
        idleMainUntil { !undo.state.value!!.keepsViewerOpen }
        assertEquals("new occupant", a.readText())
        assertEquals("original", java.io.File(a.parentFile, "a (1).txt").readText())
        assertEquals(mapOf("nested" to "/", "nested/photo.txt" to "photo"), tree(album))
        assertEquals(setOf("a (1).txt", "album"), restored!!.map { it.fileName.toString() }.toSet())
        assertTrue(olderEntry.file.exists())
        assertTrue(journal.trashed.all { !(it.handle as TrashEntry).infoFile.exists() })
    }

    @Test
    fun partialCancellationReportsOnlyTheEntriesAlreadyInTrash() {
        val first = file("first.txt")
        val failed = file("failed.txt")
        val later = file("later.txt")
        every { Trash.moveToTrashEntry(failed.path()) } throws IOException("full")
        val job = DeleteFileJob(listOf(first.path(), failed.path(), later.path()))
        job.runJob(ScriptedPrompts().apply { answerErrors(FileJobErrorAction.NEGATIVE) })
        assertEquals(listOf(first.path), job.trashJournal().trashed.map { it.original.path })
        assertTrue(failed.exists())
        assertTrue(later.exists())
    }

    @Test
    fun mixedTrashPermanentAndSkippedItemsCountOnlySuccessfulTrashMoves() {
        val kept = file("kept.txt")
        val skipped = file("skipped.txt")
        val permanent = file("remote.txt")
        every { Trash.canTrash(permanent.path()) } returns false
        every { Trash.moveToTrashEntry(skipped.path()) } throws IOException("full")
        val job = DeleteFileJob(listOf(kept.path(), skipped.path(), permanent.path()))
        job.runJobOk(ScriptedPrompts().apply { answerErrors(FileJobErrorAction.POSITIVE) })
        assertEquals(1, job.trashJournal().done)
        assertEquals(kept.path, job.trashJournal().trashed.single().original.path)
        assertTrue(skipped.exists())
        assertFalse(permanent.exists())
    }

    @Test
    fun permanentDeleteDisabledTrashAndFailedTrashFallbackDoNotOfferUndo() {
        val permanent = file("permanent.txt")
        val permanentJob = DeleteFileJob(listOf(permanent.path()), permanently = true)
        permanentJob.runJobOk()
        assertEquals(0, permanentJob.trashJournal().done)
        assertFalse(permanent.exists())

        every { Trash.isEnabled } returns false
        val disabled = file("disabled.txt")
        val disabledJob = DeleteFileJob(listOf(disabled.path()))
        disabledJob.runJobOk()
        assertEquals(0, disabledJob.trashJournal().done)
        assertFalse(disabled.exists())

        every { Trash.isEnabled } returns true
        every { Trash.moveToTrashEntry(any()) } throws IOException("full")
        val fallback = file("fallback.txt")
        val fallbackJob = DeleteFileJob(listOf(fallback.path()))
        fallbackJob.runJobOk(ScriptedPrompts().apply { answerErrors(FileJobErrorAction.NEUTRAL) })
        val undo = TrashUndo()
        undo.offer(fallbackJob.trashJournal())
        assertFalse(fallback.exists())
        assertNull(undo.state.value!!.journal)
    }

    @Test
    fun completionCallbackPublishesTheExactJournalOnTheMainThread() {
        val a = file("callback.txt")
        val undo = TrashUndo()
        FileJobService.delete(listOf(a.path()), controller.get(), finished = undo::offer)
        idleMainUntil { undo.state.value!!.journal != null }
        assertFalse(a.exists())
        assertEquals(a.path, undo.state.value!!.journal!!.trashed.single().original.path)
    }

    @Test
    fun dismissingAnOlderSnackbarDoesNotDiscardTheNextAction() {
        val first = DeleteFileJob(listOf(file("first.txt").path())).also { it.runJobOk() }.trashJournal()
        val second = DeleteFileJob(listOf(file("second.txt").path())).also { it.runJobOk() }.trashJournal()
        val undo = TrashUndo()
        undo.offer(first)
        undo.offer(second)
        undo.dismiss(first)
        assertSame(second, undo.state.value!!.journal)
        undo.dismiss(second)
        assertFalse(undo.state.value!!.keepsViewerOpen)
    }
}
