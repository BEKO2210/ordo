/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.trash

import android.app.Notification
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.ViewModelProvider
import androidx.recyclerview.widget.RecyclerView
import io.mockk.every
import io.mockk.spyk
import me.zhanghai.android.files.coil.VideoThumbnailFetcher
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkObject
import io.mockk.unmockkStatic
import java.io.File
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import java8.nio.file.Path
import java8.nio.file.Paths
import androidx.lifecycle.SavedStateHandle
import me.zhanghai.android.files.R
import me.zhanghai.android.files.analysis.AnalysisActivity
import me.zhanghai.android.files.analysis.AnalysisFragment
import me.zhanghai.android.files.analysis.confirmationRows
import me.zhanghai.android.files.file.asFileSize
import me.zhanghai.android.files.provider.common.ForeignCopyMove
import me.zhanghai.android.files.provider.common.PartFileJournal
import me.zhanghai.android.files.provider.common.toJournalString
import me.zhanghai.android.files.provider.linux.LinuxCopyMove
import me.zhanghai.android.files.testing.startJournalsAgain
import me.zhanghai.android.files.settings.Settings
import org.robolectric.Robolectric
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLog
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
        assertEquals(controller.get().resources.getQuantityString(R.plurals.duplicate_deleted_many, 2, 2),
            me.zhanghai.android.files.analysis.analysisMessage(controller.get(), job))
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
                assertTrue(LinuxCopyMove.nameLock.isHeldByCurrentThread)
                assertTrue(Thread.holdsLock(me.zhanghai.android.files.editor.image.EditRecipeStore.operationLock))
                assertEquals(1, Trash.infoDir(folder.root.path).list()!!.size)
                false
            }
        }
        assertTrue(result.exceptionOrNull() is IOException)
        assertEquals("same", source.readText())
        assertTrue(Trash.infoDir(folder.root.path).list()!!.isEmpty())
    }

    @Test
    fun keeperChangedWhileWaitingForNameLockCannotBeUsedForTrashOrPermanentDeletion() {
        val keep = file("Download/base.apk", "same")
        val target = file("WhatsApp/base.apk", "same")
        for (permanent in listOf(false, true)) {
            keep.writeText("same")
            val job = duplicateJob(target, permanent = permanent)
            val started = CountDownLatch(1)
            val worker = LinuxCopyMove.withNameLock {
                val worker = thread {
                    started.countDown()
                    job.runOn(controller.get())
                }
                assertTrue(started.await(5, TimeUnit.SECONDS))
                idleMainUntil { LinuxCopyMove.nameLock.hasQueuedThread(worker) || !worker.isAlive }
                assertTrue(LinuxCopyMove.nameLock.hasQueuedThread(worker))
                if (!permanent) assertEquals(1, Trash.infoDir(folder.root.path).list()!!.size)
                val time = keep.lastModified()
                keep.writeText("edit")
                assertTrue(keep.setLastModified(time))
                worker
            }
            worker.join(10_000)
            assertFalse(worker.isAlive)
            assertEquals(setOf(target.path), job.skipped)
            assertEquals("same", target.readText())
            assertTrue(Trash.infoDir(folder.root.path).list().orEmpty().isEmpty())
        }
    }

    @Test
    fun cancelWhileQueuedEndsTheJobWithoutAnErrorOrASecondMove() {
        file("Download/base.apk", "same")
        val a = file("Telegram/base.apk", "same")
        val b = file("WhatsApp/base.apk", "same")
        val job = duplicateJob(a, b)
        var finished = false
        LinuxCopyMove.withNameLock {
            FileJobService.deleteAnalysisFiles(job, controller.get()) { finished = true }
            idleMainUntil { LinuxCopyMove.nameLock.hasQueuedThreads() && Trash.infoDir(folder.root.path).exists() }
            FileJobService.cancelJob(job.id)
            idleMainUntil { finished }
        }
        assertTrue(job.cancelled)
        assertTrue(job.failed.isEmpty())
        assertTrue(job.removed.isEmpty())
        assertTrue(Trash.infoDir(folder.root.path).list()!!.isEmpty())
        assertTrue(a.exists() && b.exists())
    }

    @Test
    fun verificationNotificationOffersCancelAndReportsBytesRead() {
        file("Download/original", "same")
        val target = file("WhatsApp/extra", "same")
        val service = controller.get()
        val manager = spyk(service.notificationManager)
        val notifications = mutableListOf<Notification>()
        every { manager.notify(any(), any()) } answers {
            notifications += secondArg<Notification>()
            callOriginal()
        }
        FileJobService::class.java.getDeclaredField("notificationManager").apply { isAccessible = true }
            .set(service, manager)
        duplicateJob(target).runJobOk()
        assertTrue(notifications.any { note ->
            service.getString(R.string.duplicate_checking) in note.texts() &&
                4L.asFileSize().formatHumanReadable(service) in note.texts() &&
                note.actions.orEmpty().any { it.title == service.getString(android.R.string.cancel) }
        })
    }

    @Test
    fun undoRechecksTheKeeperBeforeCopyingAndRunsAsANotifiedJob() {
        val keep = file("DCIM/keep", "same")
        val target = file("Android/media/app/sent", "same")
        val job = duplicateJob(target, permanent = true)
        job.runJobOk()
        val notices = recordNotificationTexts()
        val service = controller.get()
        var restored: Int? = null
        var opened = false
        fs.beforeRead = { opened = true }
        LinuxCopyMove.withNameLock {
            FileJobService.undoAnalysisFiles(job, service) { restored = it }
            idleMainUntil { LinuxCopyMove.nameLock.hasQueuedThreads() }
            assertTrue(service.getString(R.string.restore_notification_title) in notices)
            assertTrue(FileJobService.runningJobCount > 0)
            keep.writeText("edit")
        }
        idleMainUntil { restored != null }
        assertEquals(0, restored)
        assertFalse(opened)
        assertFalse(target.exists())
    }

    @Test
    fun undoHoldsTheNameLockAndDoesNotPublishACorruptCopy() {
        val keep = file("DCIM/keep", "same")
        val target = file("Android/media/app/sent", "same")
        val job = duplicateJob(target, permanent = true)
        job.runJobOk()
        var checked = false
        fs.beforeRead = {
            assertTrue(LinuxCopyMove.nameLock.isHeldByCurrentThread)
            // Change the source between its verification and copying. Length stays the same.
            keep.writeText("edit")
            checked = true
        }
        var hashed = 0L
        assertEquals(0, job.recreateCopies(onBytes = {
            // Both full reads leave the name lock free. The actual copy above still holds it.
            assertFalse(LinuxCopyMove.nameLock.isHeldByCurrentThread)
            hashed += it
        }))
        assertEquals(2 * keep.length(), hashed)
        assertTrue(checked)
        assertFalse(target.exists())
        assertTrue(target.parentFile!!.list()!!.isEmpty())
    }

    @Test
    fun mixedConfirmationRunsTheJobAndOffersUndoOnTheNextScreenAfterLeavingAnalysis() {
        Settings.MOTION.putValue("off")
        val keep = file("DCIM/original.bin", "same")
        val download = file("Download/extra.bin", "same")
        val chat = file("Android/media/app/sent.bin", "same")
        every { Trash.canTrash(chat.path()) } returns false
        val intent = AnalysisActivity.createIntent(controller.get(), folder.root.path, "duplicates")
        val origin = Robolectric.buildActivity(AnalysisActivity::class.java, intent).setup()
        val activity = origin.get()
        val fragment = activity.supportFragmentManager.fragments.filterIsInstance<AnalysisFragment>().single()
        val vm = ViewModelProvider(fragment)[AnalysisViewModel::class.java]
        idleMainUntil { vm.state.value is AnalysisState.Done }
        val recycler = fragment.requireView().findViewById<RecyclerView>(R.id.recyclerView)
        fun select(name: String) {
            recycler.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(4000, View.MeasureSpec.EXACTLY))
            recycler.layout(0, 0, 1080, 4000)
            val row = (0 until recycler.childCount).map { recycler.getChildAt(it) }
                .single { it.findViewById<TextView?>(R.id.nameText)?.text?.toString() == name }
            assertTrue(row.performLongClick())
        }
        select(download.name)
        select(chat.name)
        assertEquals(setOf(chat.path, download.path), vm.selectedPaths)
        fragment.requireView().findViewById<View>(R.id.deleteButton).performClick()
        idleMainUntil { ShadowDialog.getLatestDialog()?.isShowing == true }
        val dialog = ShadowDialog.getLatestDialog()
        assertEquals(activity.resources.getQuantityString(R.plurals.duplicate_mixed, 2, 2),
            dialog.findViewById<TextView>(androidx.appcompat.R.id.alertTitle)!!.text.toString())
        val rows = dialog.confirmationRows()
        assertEquals(listOf(keep.name, chat.name, download.name), rows.take(3).map {
            it.findViewById<TextView>(R.id.nameText).text.toString()
        })
        assertTrue(rows[0].contentDescription.contains(activity.getString(R.string.duplicate_kept)))
        assertTrue(rows[1].contentDescription.contains(activity.getString(R.string.analysis_permanent)))
        assertTrue(rows[1].contentDescription.contains("app"))
        assertTrue(rows[2].contentDescription.contains(activity.getString(R.string.trash_title)))
        assertTrue(rows[2].contentDescription.contains("Download"))
        assertEquals(activity.getString(R.string.duplicate_undo_brief), rows.last().contentDescription)
        val next = Robolectric.buildActivity(AppCompatActivity::class.java)
        next.get().setTheme(R.style.Theme_MaterialFiles)
        LinuxCopyMove.withNameLock {
            dialog.findViewById<View>(android.R.id.button1)!!.performClick()
            idleMainUntil { vm.deleteBusy.value == true }
            val line = fragment.requireView().findViewById<TextView>(R.id.selectionText)
            assertEquals(activity.getString(R.string.duplicate_checking), line.text.toString())
            assertEquals(View.VISIBLE, fragment.requireView().findViewById<View>(R.id.actionBar).visibility)
            origin.pause().stop().destroy()
            next.setup()
        }
        try {
            val screen = next.get()
            fun result(): TextView? = screen.findViewById<TextView>(com.google.android.material.R.id.snackbar_text)
            idleMainUntil { result() != null }
            assertEquals(screen.resources.getQuantityString(R.plurals.duplicate_deleted_mixed, 2, 2, 1),
                checkNotNull(result()).text.toString())
            assertEquals("same", keep.readText())
            assertFalse(chat.exists() || download.exists())
            assertEquals(download.path, vm.deleteResult.value!!.entries.single().originalPath)
            val undo = screen.findViewById<TextView>(com.google.android.material.R.id.snackbar_action)
            assertEquals(screen.getString(R.string.trash_undo_action), undo.text.toString())
            undo.performClick()
            idleMainUntil { vm.deleteBusy.value == false && vm.deleteResult.value == null }
            assertEquals(false, vm.undoFailed.value)
            for (file in listOf(keep, download, chat)) assertEquals("same", file.readText())
            assertTrue(Trash.infoDir(folder.root.path).list()!!.isEmpty())
        } finally {
            next.pause().stop().destroy()
        }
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
    fun mixedCoarseDuplicatesUseTheJournalOnlyForPermanentDeletion() {
        startJournalsAgain()
        val keep = file("DCIM/base.apk", "same")
        val first = file("Download/base.apk", "same")
        val second = file("Telegram/base.apk", "same")
        val paths = setOf(first.path, second.path)
        val scan = StorageAnalysis.scan(folder.root, { false }) {}
        val selection = DuplicateSelection(folder.root.path, StorageAnalysis.duplicates(scan), paths) { false }
        val permanent = selection.outgoing.first().path
        val job = DuplicateFileJob(selection, setOf(permanent))
        val journal = File(controller.get().noBackupFilesDir, "replaced-files")
        var staged: Path? = null
        fs.beforeMove = { from, to ->
            if (from.toString() == permanent) {
                assertEquals(from.parent, to.parent)
                assertTrue(ForeignCopyMove.isBackupFileName(to.toJournalString()))
                assertTrue(PartFileJournal.replaceRecord(from.toJournalString(), to.toJournalString()) in journal.readLines())
                staged = to
            }
        }
        fs.beforeDelete = { assertNotEquals(permanent, it.toString()) }
        job.runJobOk()
        assertNotNull(staged)
        assertFalse(staged!!.toFile().exists())
        assertTrue(journal.readText().isEmpty())
        assertTrue(job.failed.isEmpty())
        assertTrue(job.skipped.isEmpty())
        val message = me.zhanghai.android.files.analysis.analysisMessage(controller.get(), job)
        assertFalse(message.contains(controller.get().getString(R.string.duplicate_unsafe)))
        assertEquals(paths, job.removed)
        assertFalse(File(permanent).exists())
        assertEquals("same", keep.readText())
        assertEquals((paths - permanent).single(), job.entries.single().originalPath)
        assertEquals("same", job.entries.single().file.readText())
        assertEquals(1, job.recreateCopies())
        assertEquals("same", File(permanent).readText())
    }

    private fun coarseJob(target: File): DuplicateFileJob {
        startJournalsAgain()
        every { Trash.isEnabled } returns false
        val paths = setOf(target.path)
        val scan = StorageAnalysis.scan(folder.root, { false }) {}
        val selection = DuplicateSelection(folder.root.path, StorageAnalysis.duplicates(scan), paths) { false }
        return DuplicateFileJob(selection, paths)
    }

    @Test
    fun fullFatDirectoryAllowsOnlyAShortVerifiedTemporaryName() {
        val keep = file("Download/a", "same")
        val target = file("Telegram/b", "same")
        val job = coarseJob(target)
        val unlinked = mutableListOf<Path>()
        fs.beforeMove = { _, to ->
            if (!Regex("""[A-Z0-9]{1,8}[.][A-Z0-9]{1,3}""").matches(to.fileName.toString())) throw IOException("ENOSPC")
        }
        fs.beforeDelete = {
            assertFalse(target.exists())
            assertEquals(target.parentFile, it.toFile().parentFile)
            assertEquals("same", it.toFile().readText())
            unlinked.add(it)
        }
        job.runJobOk()
        assertTrue(ForeignCopyMove.isBackupFileName(unlinked.single().toJournalString()))
        assertTrue(target.parentFile!!.list()!!.isEmpty())
        assertEquals("same", keep.readText())
        assertEquals(setOf(target.path), job.removed)
        assertTrue(job.entries.isEmpty())
        assertEquals(1, job.undoCount)
    }

    @Test
    fun fullCardOrUnwritableJournalStillAllowsProvenDeletion() {
        val keep = file("Download/a", "same")
        val target = file("Telegram/b", "same")
        val temp = File(controller.get().noBackupFilesDir, "replaced-files.new")
        for (fullJournal in listOf(false, true)) {
            target.writeText("same")
            val job = coarseJob(target)
            if (fullJournal) assertTrue(temp.mkdir())
            fs.beforeMove = { _, _ ->
                assertFalse(fullJournal)
                throw IOException("ENOSPC")
            }
            fs.beforeDelete = { assertEquals(target.path(), it) }
            try {
                job.runJobOk()
                assertFalse(target.exists())
                assertEquals("same", keep.readText())
                assertEquals(setOf(target.path), job.removed)
                assertEquals(1, job.undoCount)
            } finally {
                if (fullJournal) assertTrue(temp.delete())
            }
        }
    }

    @Test
    fun fullCardNeverAllowsDeletionWithoutMatchingBytes() {
        val keep = file("Download/a", "same")
        val target = file("Telegram/b", "same")
        val job = coarseJob(target)
        fs.beforeMove = { _, _ ->
            keep.writeText("edit")
            throw IOException("ENOSPC")
        }
        fs.beforeDelete = { fail("Unexpected unlink of $it") }
        job.runJobOk()
        assertEquals(setOf(target.path), job.skipped)
        assertEquals("same", target.readText())
        assertEquals("edit", keep.readText())
    }

    @Test
    fun aSameLengthRewriteAfterStagingRestoresTheChangedBytesOrTheSpare() {
        val keep = file("Download/a", "same")
        val target = file("Telegram/b", "same")
        for (changeKeeper in listOf(false, true)) {
            keep.writeText("same")
            target.writeText("same")
            val job = coarseJob(target)
            fs.afterMove = { path ->
                if (path != target.path()) {
                    assertFalse(target.exists())
                    val changed = if (changeKeeper) keep else path.toFile()
                    val time = java.nio.file.Files.getLastModifiedTime(changed.toPath())
                    changed.writeText("edit")
                    java.nio.file.Files.setLastModifiedTime(changed.toPath(), time)
                }
            }
            fs.beforeDelete = { fail("Unexpected unlink of $it") }
            job.runJobOk()
            assertEquals(setOf(target.path), job.skipped)
            assertTrue(job.removed.isEmpty())
            assertEquals(0, job.undoCount)
            assertEquals(if (changeKeeper) "edit" else "same", keep.readText())
            assertEquals(if (changeKeeper) "same" else "edit", target.readText())
            assertEquals(listOf("b"), target.parentFile!!.list()!!.toList())
        }
    }

    @Test
    fun cancellingAfterTheJournaledRenamePutsTheDuplicateBack() {
        val keep = file("Download/a", "same")
        val target = file("Telegram/b", "same")
        val job = coarseJob(target)
        fs.afterMove = { if (it != target.path()) Thread.currentThread().interrupt() }
        try {
            job.runJobOk()
            assertTrue(job.cancelled)
        } finally {
            Thread.interrupted()
        }
        assertTrue(job.removed.isEmpty())
        assertEquals("same", keep.readText())
        assertEquals("same", target.readText())
        assertEquals(listOf("b"), target.parentFile!!.list()!!.toList())
        assertTrue(File(controller.get().noBackupFilesDir, "replaced-files").readText().isEmpty())
    }

    @Test
    fun failedRollbackKeepsTheJournalAndNeverOverwritesANewOccupant() {
        val keep = file("Download/a", "same")
        val target = file("Telegram/b", "same")
        val job = coarseJob(target)
        lateinit var backup: Path
        fs.afterMove = {
            backup = it
            target.writeText("new")
        }
        job.runJobOk()
        assertEquals("new", target.readText())
        assertEquals("same", keep.readText())
        assertEquals("same", backup.toFile().readText())
        assertTrue(job.removed.isEmpty())
        assertTrue(target.delete())
        val journal = PartFileJournal(File(controller.get().noBackupFilesDir, "replaced-files"))
        journal.putBack({ it == backup.toJournalString() }) { from, to ->
            assertEquals(backup.toJournalString(), from)
            assertEquals(target.path().toJournalString(), to)
            assertTrue(backup.toFile().renameTo(target))
        }
        assertEquals("same", target.readText())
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
    fun trashMovesClearTheVideoCacheOnceIncludingNestedVideos() {
        val album = dir("album")
        file("nested/a.mp4", parent = album)
        val clip = file("b.mp4")
        mockkObject(VideoThumbnailFetcher.Companion)
        try {
            DeleteFileJob(listOf(album.path(), clip.path())).runJobOk()
            assertFalse(clip.exists())
            assertFalse(album.exists())
            io.mockk.verify(exactly = 1) { VideoThumbnailFetcher.clearCache() }
        } finally {
            unmockkObject(VideoThumbnailFetcher.Companion)
        }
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

    @Test
    fun eachAnalysisResultCanUndoItsOwnFilesAfterAnotherDeletion() {
        val first = file("Download/a.txt", "a")
        val second = file("Download/b.txt", "b")
        val vm = AnalysisViewModel(SavedStateHandle(mapOf(AnalysisActivity.EXTRA_ROOT to folder.root.path)))
        idleMainUntil { vm.state.value is AnalysisState.Done }
        fun delete(file: java.io.File): AnalysisFileJob {
            val scan = (vm.state.value as AnalysisState.Done).result
            val job = AnalysisFileJob(scan.root, listOf(scan.files.single { it.path == file.path }), emptySet())
            vm.deleteFiles(job, controller.get())
            idleMainUntil { vm.deleteResult.value === job }
            return job
        }
        val a = delete(first)
        val b = delete(second)
        vm.undoDelete(a, controller.get())
        idleMainUntil { vm.deleteBusy.value == false && vm.state.value is AnalysisState.Done }
        assertEquals("a", first.readText())
        assertFalse(second.exists())
        assertSame(b, vm.deleteResult.value)
        vm.undoDelete(a, controller.get())
        assertEquals(true, vm.undoFailed.value)
        vm.undoDelete(b, controller.get())
        idleMainUntil { vm.deleteBusy.value == false && vm.state.value is AnalysisState.Done }
        assertEquals("b", second.readText())
        assertEquals(false, vm.undoFailed.value)
    }

    @Test
    fun singleResultNamesTheVerifiedKeeperBeforeTheWarning() {
        val keep = file("DCIM/keeper", "same")
        val target = file("WhatsApp/target", "same")
        val other = file("Telegram/other", "different")
        file("DCIM/other", "different")
        val job = duplicateJob(target, other, permanent = true)
        other.writeText("changed")
        job.runJobOk()
        val message = me.zhanghai.android.files.analysis.analysisMessage(controller.get(), job)
        assertEquals(controller.get().getString(R.string.duplicate_deleted, keep.name, "DCIM"),
            message.lineSequence().first())
        assertTrue(message.contains(controller.get().getString(R.string.duplicate_unsafe)))
        assertTrue(message.contains(keep.name))
        job.resultShown()
    }

    @Test
    fun permanentRemovalLeavesAWarningUntilTheResultIsShown() {
        file("DCIM/keep", "same")
        val target = file("Android/media/app/extra", "same")
        val job = duplicateJob(target, permanent = true)
        val directory = java.io.File(controller.get().noBackupFilesDir, "running-jobs")
        val marker = java.io.File(directory, "delete-${job.id}")
        job.runJobOk()
        assertFalse(target.exists())
        assertTrue(marker.isFile)
        assertEquals(0L, marker.length())
        job.resultShown()
        assertFalse(marker.exists())
    }

    @Test
    fun anUnwritableMarkerDoesNotStopPermanentCleanup() {
        file("DCIM/keep", "same")
        val target = file("Android/media/app/extra", "same")
        val job = duplicateJob(target, permanent = true)
        val marker = java.io.File(controller.get().noBackupFilesDir, "running-jobs/delete-${job.id}")
        assertTrue(marker.mkdirs())
        try {
            job.runJobOk()
            assertEquals(setOf(target.path), job.removed)
            assertFalse(target.exists())
            assertTrue(job.failed.isEmpty())
        } finally {
            marker.delete()
        }
    }

    @Test
    fun undoRetriesWhenAndroidUpdatesTheCompletedPartsChangeTime() {
        file("Download/OrdoFall.apk", "same")
        val target = file("Android/media/app/OrdoFall.apk", "same")
        val job = duplicateJob(target, permanent = true)
        job.runJobOk()
        var reads = 0
        assertEquals(1, job.recreateCopies(onBytes = {
            val part = target.parentFile!!.listFiles()!!.singleOrNull()
            if (part != null && ++reads == 1) {
                Thread.sleep(12)
                assertTrue(part.setExecutable(true, true))
            }
        }))
        assertTrue(reads >= 2)
        assertEquals("same", target.readText())
        assertEquals(listOf(target), target.parentFile!!.listFiles()!!.toList())
    }

    @Test
    fun undoDiscardsAnUnstablePartAfterFiveRetries() {
        val keep = file("Download/OrdoFall.apk", "same")
        val target = file("Android/media/app/OrdoFall.apk", "same")
        val job = duplicateJob(target, permanent = true)
        job.runJobOk()
        var reads = 0
        assertEquals(0, job.recreateCopies(onBytes = {
            target.parentFile!!.listFiles()!!.singleOrNull()?.let { part ->
                assertTrue(++reads <= 6)
                Thread.sleep(12)
                assertTrue(part.setExecutable(reads % 2 == 1, true))
            }
        }))
        assertEquals(6, reads)
        assertTrue(target.parentFile!!.list()!!.isEmpty())
        assertEquals("same", keep.readText())
    }

    @Test
    fun failedUndoLogsTheStageWithoutNamesOrExceptionMessages() {
        val keep = file("Download/private-source.apk", "same")
        val target = file("Android/media/app/private-target.apk", "same")
        val job = duplicateJob(target, permanent = true)
        job.runJobOk()
        fun expect(reason: String, onBytes: (Long) -> Unit = {}) {
            val count = ShadowLog.getLogsForTag("DuplicateFileJob").size
            assertEquals(0, job.recreateCopies(onBytes))
            val log = ShadowLog.getLogsForTag("DuplicateFileJob").drop(count).single()
            assertTrue(log.msg, log.msg.contains(reason))
            assertFalse(log.msg.contains("private-"))
            assertNull(log.throwable)
        }
        target.writeText("occupied")
        expect("destination occupied")
        assertTrue(target.delete())
        expect("before opening") { target.writeText("occupied") }
        assertTrue(target.delete())
        fs.beforeRead = { throw IOException(keep.path) }
        expect("I/O failure")
        fs.beforeRead = { throw SecurityException(target.path) }
        expect("access denied")
        fs.beforeRead = { keep.writeText("edit") }
        expect("temporary copy")
        keep.writeText("same")
        fs.beforeRead = {}
        expect("before rename") {
            if (target.parentFile!!.listFiles()!!.isNotEmpty()) target.writeText("occupied")
        }
        assertEquals("occupied", target.readText())
    }

    @Test
    fun undoChecksBothNamesAgainAfterHashingTheTemporaryCopy() {
        val keep = file("DCIM/keep", "same")
        val target = file("Android/media/app/extra", "same")
        val job = duplicateJob(target, permanent = true)
        job.runJobOk()
        var bytes = 0L
        assertEquals(0, job.recreateCopies(onBytes = {
            bytes += it
            if (bytes == 8L) keep.writeText("edit")
        }))
        assertTrue(bytes >= 8)
        assertFalse(target.exists())
        assertTrue(target.parentFile!!.list()!!.isEmpty())
    }
}
