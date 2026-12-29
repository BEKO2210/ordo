/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.filejob

import android.system.OsConstants
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java8.nio.file.StandardCopyOption
import me.zhanghai.android.files.ai.CommandFiles
import me.zhanghai.android.files.ai.CommandPlan
import me.zhanghai.android.files.ai.CommandRunner
import me.zhanghai.android.files.analysis.DuplicateSelection
import me.zhanghai.android.files.analysis.StorageAnalysis
import me.zhanghai.android.files.editor.image.EditRecipe
import me.zhanghai.android.files.editor.image.EditRecipeStore
import me.zhanghai.android.files.editor.image.ExposureOperation
import me.zhanghai.android.files.editor.image.ImageFileUnits
import me.zhanghai.android.files.provider.common.FileInUseException
import me.zhanghai.android.files.provider.common.copyTo
import me.zhanghai.android.files.provider.common.delete
import me.zhanghai.android.files.provider.common.inPlaceWrites
import me.zhanghai.android.files.provider.common.partFileJournal
import me.zhanghai.android.files.trash.Trash
import me.zhanghai.android.files.provider.common.moveTo
import me.zhanghai.android.files.provider.linux.LinuxCopyMove
import me.zhanghai.android.files.provider.linux.SyscallLog
import me.zhanghai.android.files.provider.linux.syscall.SyscallException
import me.zhanghai.android.files.testing.DiskSteps
import org.junit.Assert.*
import org.junit.Test

class CopyConcurrencyTest : KillTestBase() {
    private val edit = EditRecipe(listOf(ExposureOperation(1f)))
    private val data = bytes("movie", 1_200_000)

    private fun whileWriting(directory: File, action: () -> Unit) {
        val other = file("other.jpg", "photo", storage)
        val renamed = File(storage, "renamed.jpg")
        val paused = CountDownLatch(1)
        val resume = CountDownLatch(1)
        val copy = FutureTask {
            DiskSteps.watch({
                if (paused.count != 0L && directory.listFiles().orEmpty().any { file ->
                        ".ordo-part" in file.name && file.length() in 1L until data.size.toLong()
                    }) {
                    paused.countDown()
                    assertTrue(resume.await(15, TimeUnit.SECONDS))
                }
            }, action)
        }
        Thread(copy).start()
        try {
            assertTrue("No partial write observed", paused.await(10, TimeUnit.SECONDS))
            val unrelated = FutureTask {
                other.linux.moveTo(renamed.linux)
                ImageFileUnits.store.save(renamed.toPath(), edit)
            }
            Thread(unrelated).start()
            unrelated.get(1, TimeUnit.SECONDS)
            assertEquals(edit, ImageFileUnits.store.load(renamed.toPath())!!.recipe)
        } finally {
            resume.countDown()
            copy.get(15, TimeUnit.SECONDS)
        }
    }

    private fun fromServer(name: String, edited: Boolean) {
        val source = File(card, name).apply { writeBytes(data) }
        val target = File(storage, name)
        if (edited) ImageFileUnits.store.save(source.toPath(), edit)
        whileWriting(storage) { fs.path(source).copyTo(target.linux) }
        assertArrayEquals(data, target.readBytes())
        if (edited) assertEquals(edit, ImageFileUnits.store.load(target.toPath())!!.recipe)
    }

    @Test fun plainCopy() = fromServer("movie.mp4", false)
    @Test fun pictureCopy() = fromServer("photo.jpg", false)
    @Test fun editedPictureCopy() = fromServer("photo.jpg", true)

    @Test fun aFailedReplacementStillHasItsEditAfterAnAttemptToMoveItsAlbum() {
        val album = dir("album", storage)
        val parent = dir("nested", album)
        val picture = file("old.jpg", "old", parent)
        val incoming = file("new.jpg", "new", card)
        val sidecar = ImageFileUnits.store.save(picture.toPath(), edit).toFile()
        var attempted = false
        fs.beforeRead = {
            if (it == fs.path(incoming)) {
                assertFalse(sidecar.exists())
                val attempt = FutureTask {
                    assertThrows(FileInUseException::class.java) { Trash.moveToTrashEntry(album.linux) }
                    assertThrows(FileInUseException::class.java) { parent.linux.moveTo(File(storage, "new").linux) }
                    assertThrows(FileInUseException::class.java) { album.linux.delete() }
                    dir("album2", storage).linux.moveTo(File(storage, "sibling").linux)
                }
                Thread(attempt).start()
                attempt.get(10, TimeUnit.SECONDS)
                attempted = true
                throw java.io.IOException("offline")
            }
        }
        assertThrows(java.io.IOException::class.java) {
            fs.path(incoming).copyTo(picture.linux, StandardCopyOption.REPLACE_EXISTING)
        }
        assertTrue(attempted)
        assertEquals("old", picture.readText())
        assertTrue(sidecar.exists())
        assertEquals(edit, ImageFileUnits.store.load(picture.toPath())!!.recipe)
    }

    @Test fun reservationsProtectAnEmptyParentBeforeCreationAndReleaseItAfterwards() {
        val album = dir("album", storage)
        val renamed = File(storage, "renamed")
        val picture = File(album, "nested/new.jpg")
        fun blocked() {
            assertThrows(FileInUseException::class.java) { album.linux.moveTo(renamed.linux) }
            assertThrows(FileInUseException::class.java) { album.linux.delete() }
        }
        EditRecipeStore.replacing.add(picture.toPath())
        try { blocked() } finally { EditRecipeStore.replacing.remove(picture.toPath()) }
        inPlaceWrites.withTarget(picture.linux) { blocked() }
        album.linux.moveTo(renamed.linux)
        assertTrue(renamed.isDirectory)
    }

    @Test fun aLeftoverPartRecordDoesNotBlockItsParents() {
        val album = dir("album", storage)
        val record = File(album, "nested/.video.ordo-part").path
        val journal = checkNotNull(partFileJournal)
        journal.record(record)
        try {
            val renamed = File(storage, "renamed")
            album.linux.moveTo(renamed.linux)
            assertTrue(renamed.isDirectory)
        } finally {
            journal.forget(record)
        }
    }

    @Test fun aBusyFolderCanBeSkippedRetriedOrCancelledDuringDeleteAndMove() {
        for (move in listOf(false, true)) {
            for (answer in listOf(FileJobErrorAction.NEGATIVE, FileJobErrorAction.POSITIVE, FileJobErrorAction.NEUTRAL)) {
                val album = dir("album-$move-$answer", storage)
                val child = file("note.txt", "keep", album)
                val next = file("next-$move-$answer.txt", "next", storage)
                val paths = listOf(album.linux, next.linux)
                val job = if (move) MoveFileJob(paths, fs.path(card)) else DeleteFileJob(paths, permanently = true)
                val reservation = File(album, "pending.jpg").toPath()
                val prompts = ScriptedPrompts().apply {
                    onError = { _, _ ->
                        assertEquals(1, errors.size)
                        if (answer == FileJobErrorAction.POSITIVE) EditRecipeStore.replacing.remove(reservation)
                        ErrorResult(answer, false)
                    }
                }
                EditRecipeStore.replacing.add(reservation)
                try { job.runJobOk(prompts) } finally { EditRecipeStore.replacing.remove(reservation) }
                assertEquals(1, prompts.errors.size)
                assertEquals(answer == FileJobErrorAction.NEUTRAL, job.cancelled)
                assertEquals(job.cancelled, next.exists())
                assertEquals(answer != FileJobErrorAction.POSITIVE, child.exists())
                if (move) {
                    assertEquals(!job.cancelled, File(card, next.name).exists())
                    assertEquals(answer == FileJobErrorAction.POSITIVE, File(card, album.name).exists())
                }
            }
        }
    }

    @Test fun noProviderCallDuringMoveHoldsEitherLocalLock() {
        fun unlocked() {
            assertFalse(LinuxCopyMove.nameLock.isHeldByCurrentThread)
            assertFalse(Thread.holdsLock(EditRecipeStore.operationLock))
        }
        fs.beforeDelete = { unlocked() }
        fs.beforeReadAttributes = { unlocked() }
        fs.beforeMove = { _, _ -> unlocked() }
        fs.beforeRead = { unlocked() }
        for (name in listOf("plain.txt", "edited.jpg")) {
            val source = file(name, "new", card)
            val target = file(name, "old", storage)
            if (name.endsWith("jpg")) ImageFileUnits.store.save(source.toPath(), edit)
            fs.path(source).moveTo(target.linux, StandardCopyOption.REPLACE_EXISTING)
            assertFalse(source.exists())
            assertEquals("new", target.readText())
            target.linux.moveTo(fs.path(source))
            assertFalse(target.exists())
            assertEquals("new", source.readText())
            if (name.endsWith("jpg")) assertEquals(edit, ImageFileUnits.store.load(source.toPath())!!.recipe)
        }
    }

    @Test fun lateCloudSizeIsCheckedBeforeTheEditFollows() {
        for (short in listOf(false, true)) {
            val source = file("photo-$short.jpg", "photo", storage)
            ImageFileUnits.store.save(source.toPath(), edit)
            val target = File(card, source.name)
            val sidecar = File(target.path + EditRecipeStore.SUFFIX)
            var rechecked = false
            var late = false
            fs.beforeRead = {
                if (it == fs.path(target)) {
                    assertFalse(sidecar.exists())
                    rechecked = true
                }
            }
            fs.afterMove = {
                if (it == fs.path(target)) {
                    late = true
                    if (short) target.writeText("ph")
                }
            }
            fs.wrapAttributes = { attributes ->
                if (late) {
                    late = false
                    object : java8.nio.file.attribute.BasicFileAttributes by attributes { override fun size() = 0L }
                } else attributes
            }
            if (short) assertThrows(java.io.IOException::class.java) { source.linux.moveTo(fs.path(target)) }
            else source.linux.moveTo(fs.path(target))
            assertTrue(rechecked)
            assertEquals(short, source.exists())
            assertEquals(!short, sidecar.exists())
            assertEquals(edit, ImageFileUnits.store.load((if (short) source else target).toPath())!!.recipe)
        }
    }

    @Test fun stagingAnEditAndItsBackupDoesNotLockOtherPictures() {
        val picture = file("original.jpg", "picture", storage)
        File(picture.path + EditRecipeStore.SUFFIX).writeBytes(data)
        var synced = false
        DiskSteps.watch({ call ->
            if (call.method == "io.FileDescriptor.sync") {
                assertFalse(Thread.holdsLock(EditRecipeStore.operationLock))
                synced = true
            }
        }) { ImageFileUnits.store.save(picture.toPath(), edit, keepBackup = true) }
        assertTrue(synced)
        assertArrayEquals(data, File(picture.path + EditRecipeStore.SUFFIX + ".bak").readBytes())
    }

    @Test fun editedRenameStagesTheRecipeWithoutBlockingOtherNames() {
        val source = file("original.jpg", "picture", storage)
        File(source.path + EditRecipeStore.SUFFIX).writeBytes(data)
        val target = File(storage, "new.jpg")
        whileWriting(storage) { source.linux.moveTo(target.linux, StandardCopyOption.ATOMIC_MOVE) }
        assertFalse(source.exists())
        assertArrayEquals(data, File(target.path + EditRecipeStore.SUFFIX).readBytes())
    }

    @Test fun refusedLocalPartRenameDoesNotStartAnotherCopyUnderTheLock() {
        val source = File(card, "movie.mp4").apply { writeBytes(data) }
        val target = File(storage, source.name)
        var attempts = 0
        SyscallLog.before = { call ->
            if (call.startsWith("rename ") && call.endsWith(" -> $target")) {
                ++attempts
                throw SyscallException("rename", OsConstants.EXDEV)
            }
        }
        try {
            assertThrows(java.io.IOException::class.java) { fs.path(source).copyTo(target.linux) }
        } finally {
            SyscallLog.before = {}
        }
        assertEquals(1, attempts)
        assertFalse(target.exists())
        assertArrayEquals(data, source.readBytes())
    }

    @Test fun crossDeviceMove() {
        val source = File(storage, "film.mp4").apply { writeBytes(data) }
        whileWriting(card) { source.linux.moveTo(File(card, source.name).linux) }
        assertFalse(source.exists())
        assertArrayEquals(data, File(card, source.name).readBytes())
    }

    @Test fun duplicateCommandCopy() {
        val folder = dir("Download", storage)
        val destination = dir("Archive", storage)
        for (name in listOf("a.bin", "b.bin")) File(folder, name).writeBytes(data)
        val plan = CommandPlan("copy", "Download", duplicates = true)
        val preview = CommandFiles.preview(plan, folder, storage)
        val runner = CommandRunner(storage, false, { null }, { false }, transfer = ImageFileUnits::transferLocal)
        whileWriting(destination) {
            val result = runner.run(plan, folder, destination, preview.files, emptyMap(),
                CommandFiles.snapshot(preview.files), preview.duplicates)
            assertEquals(1, result.done)
        }
        assertArrayEquals(data, destination.listFiles()!!.single().readBytes())
    }

    @Test fun permanentUndo() {
        val folder = dir("copies", storage)
        File(folder, "a.bin").writeBytes(data)
        val removed = File(folder, "b.bin").apply { writeBytes(data) }
        val groups = StorageAnalysis.duplicates(StorageAnalysis.scan(folder, { false }) {})
        val paths = setOf(removed.path)
        val job = DuplicateFileJob(DuplicateSelection(storage.path, groups, paths), paths)
        job.runJobOk()
        job.resultShown()
        assertFalse(removed.exists())
        whileWriting(folder) { assertEquals(1, job.recreateCopies()) }
        assertArrayEquals(data, removed.readBytes())
    }

    @Test fun aChangedServerEditCannotBeAttachedToTheCopiedPicture() {
        val source = file("remote.jpg", "old picture", card)
        val target = File(storage, source.name)
        val sidecar = File(source.path + EditRecipeStore.SUFFIX).apply { writeText("old edit") }
        fs.afterOpenRead = {
            if (it == fs.path(source)) sidecar.writeText("a new edit for another version")
        }
        val errors = mutableListOf<java.io.IOException>()
        ImageFileUnits.reporting({ _, error -> errors.add(error) }) {
            fs.path(source).copyTo(target.linux)
        }
        assertTrue(errors.isNotEmpty())
        assertFalse(File(target.path + EditRecipeStore.SUFFIX).exists())
        assertEquals("a new edit for another version", sidecar.readText())
    }

    @Test fun duplicateCommandRehashesCoarseTimestampsOutsideBothLocks() {
        val folder = dir("Download", storage)
        file("a.txt", "same", folder)
        val extra = file("b.txt", "same", folder)
        val groups = StorageAnalysis.duplicates(StorageAnalysis.scan(folder, { false }) {})
        val selection = DuplicateSelection(storage.path, groups, setOf(extra.path)) { false }
        val runner = CommandRunner(storage, false, { null }, { false })
        val plan = CommandPlan("copy", "Download", duplicates = true)
        var read = 0L
        val result = runner.run(plan, folder, dir("copies", storage), listOf(extra), emptyMap(),
            CommandFiles.snapshot(listOf(extra)), selection) {
            assertFalse(LinuxCopyMove.nameLock.isHeldByCurrentThread)
            assertFalse(Thread.holdsLock(EditRecipeStore.operationLock))
            read += it
        }
        assertTrue(read >= 4 * extra.length())
        assertEquals(1, result.done)
    }

    @Test fun aReplacedTargetCannotTakeTheEditOrCostTheSourceOfAMove() {
        val source = file("original.jpg", "picture", storage)
        ImageFileUnits.store.save(source.toPath(), edit)
        val target = File(card, "copy.jpg")
        fs.afterMove = {
            if (it == fs.path(target)) {
                val replacement = file("other.jpg", "another", card)
                assertTrue(replacement.renameTo(target))
            }
        }
        val errors = mutableListOf<java.io.IOException>()
        ImageFileUnits.reporting({ _, error -> errors.add(error) }) {
            try {
                source.linux.moveTo(fs.path(target))
            } catch (e: java.io.IOException) {
                errors.add(e)
            }
        }
        assertTrue(errors.isNotEmpty())
        assertEquals("another", target.readText())
        assertFalse(File(target.path + EditRecipeStore.SUFFIX).exists())
        assertEquals("picture", source.readText())
        assertEquals(edit, ImageFileUnits.store.load(source.toPath())!!.recipe)
    }

    @Test fun replacementDoesNotOverwriteANewOccupantDuringTheCopy() {
        val source = File(card, "incoming.jpg").apply { writeBytes(data) }
        val target = file("existing.jpg", "old", storage)
        ImageFileUnits.store.save(source.toPath(), edit)
        fs.afterOpenRead = {
            if (it == fs.path(source)) {
                assertTrue(target.delete())
                target.writeText("somebody else's picture")
            }
        }
        assertThrows(java.io.IOException::class.java) {
            fs.path(source).copyTo(target.linux, StandardCopyOption.REPLACE_EXISTING)
        }
        assertEquals("somebody else's picture", target.readText())
        assertFalse(File(target.path + EditRecipeStore.SUFFIX).exists())
        assertArrayEquals(data, source.readBytes())
    }
}
