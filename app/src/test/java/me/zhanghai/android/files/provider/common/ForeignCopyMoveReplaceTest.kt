/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.common

import android.system.Os
import io.mockk.Runs
import io.mockk.every
import io.mockk.just
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import java.io.File
import java.io.IOException
import java8.nio.file.NoSuchFileException
import java8.nio.file.StandardCopyOption
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Replacing a file on a network provider must never lose the old file before the new one is complete. */
class ForeignCopyMoveReplaceTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val fileSystem = JvmTestFileSystems.newFileSystem()

    // The journal lives in app storage, which a plain JVM test does not have.
    @Before
    fun noJournal() {
        mockkStatic("me.zhanghai.android.files.provider.common.PartFileJournalKt")
        every { partFileJournal } returns null
        every { replaceJournal } returns null
    }

    @After
    fun tearDown() {
        unmockkAll()
    }

    private fun path(file: File) = fileSystem.getPath(file.absolutePath)

    private fun options(progress: MutableList<Long>? = null) =
        CopyOptions(true, false, false, true, 0, progress?.let { list -> { list += it } })

    private fun leftovers() = folder.root.list()!!.filter { it.contains(".ordo-") }

    @Test(timeout = 10_000)
    fun anotherFileAtTheConfirmedNameSurvivesPublication() {
        val source = folder.newFile("source.txt").apply { writeText("copy") }
        val target = folder.newFile("target.txt").apply { writeText("old") }
        val other = folder.newFile("other.txt").apply {
            writeText("new")
            assertTrue(setLastModified(target.lastModified()))
        }
        val swap = ProgressCopyOption(60_000) {
            java.nio.file.Files.move(other.toPath(), target.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        }

        assertThrows(FileInUseException::class.java) {
            ForeignCopyMove.copy(path(source), path(target), StandardCopyOption.REPLACE_EXISTING, swap)
        }
        assertEquals("new", target.readText())
        assertEquals("copy", source.readText())
        assertEquals(emptyList<String>(), leftovers())
    }

    @Test(timeout = 10_000)
    fun networkReplacementChecksTheNameAfterWritingThePart() {
        val target = folder.newFile("target.txt").apply { writeText("old") }
        assertThrows(FileInUseException::class.java) {
            ForeignCopyMove.copyReplacing(path(target), options()) { part, _ ->
                File(part.toString()).writeText("copy")
                target.writeText("somebody else's")
            }
        }
        assertEquals("somebody else's", target.readText())
        assertEquals(emptyList<String>(), leftovers())
    }

    @Test(timeout = 10_000)
    fun aNameThatOnlyChangesInCaseIsChangedThroughANameInBetween() {
        val source = folder.newFile("Foto.jpg").apply { writeText("picture") }
        assertTrue(ForeignCopyMove.renameInOtherCase(path(source), path(File(folder.root, "foto.jpg"))))
        assertEquals(listOf("foto.jpg"), folder.root.list()!!.toList())
        assertEquals("picture", File(folder.root, "foto.jpg").readText())
    }

    /** Two files on a server that tells upper from lower case: neither may replace the other. */
    @Test(timeout = 10_000)
    fun aSecondFileWithTheNameInOtherCaseIsNotTouched() {
        val source = folder.newFile("Foto.jpg").apply { writeText("one") }
        val other = folder.newFile("foto.jpg").apply { writeText("two") }
        assertFalse(ForeignCopyMove.renameInOtherCase(path(source), path(other)))
        assertFalse(ForeignCopyMove.renameInOtherCase(path(source), path(File(folder.newFolder("sub"), "foto.jpg"))))
        assertEquals("one", source.readText())
        assertEquals("two", other.readText())
        assertEquals(emptyList<String>(), leftovers())
    }

    @Test(timeout = 10_000)
    fun aFailedCopyKeepsTheTarget() {
        val target = folder.newFile("target.txt").apply { writeText("old") }
        assertThrows(IOException::class.java) {
            ForeignCopyMove.copyReplacing(path(target), options()) { part, _ ->
                File(part.toString()).writeText("ha")
                throw IOException("Connection lost")
            }
        }
        assertEquals("old", target.readText())
        assertEquals(emptyList<String>(), leftovers())
    }

    @Test(timeout = 10_000)
    fun aCompleteCopyReplacesTheTarget() {
        val target = folder.newFile("target.txt").apply { writeText("old") }
        ForeignCopyMove.copyReplacing(path(target), options()) { part, partOptions ->
            // The provider writes a new file, so it must not be told to replace one.
            assertFalse(partOptions.replaceExisting)
            File(part.toString()).writeText("new")
        }
        assertEquals("new", target.readText())
        assertEquals(emptyList<String>(), leftovers())
    }

    @Test(timeout = 10_000)
    fun moveReplacingPutsTheSourceInPlace() {
        val source = folder.newFile("source.txt").apply { writeText("new") }
        val target = folder.newFile("target.txt").apply { writeText("old") }
        val progress = mutableListOf<Long>()
        ForeignCopyMove.moveReplacing(path(source), path(target), 3, options(progress))
        assertFalse(source.exists())
        assertEquals("new", target.readText())
        assertEquals(listOf(3L), progress)
        assertEquals(emptyList<String>(), leftovers())
    }

    @Test(timeout = 10_000)
    fun anUploadFailingOnCloseKeepsTheTargetAndLeavesNoPartFile() {
        val sourceFile = folder.newFile("source.txt").apply { writeText("new") }
        val targetFile = folder.newFile("target.txt").apply { writeText("old") }
        val targetFileSystem = JvmTestFileSystems.newFileSystem()
        targetFileSystem.testProvider.failCloseAfterWrite = true
        assertThrows(IOException::class.java) {
            ForeignCopyMove.copy(
                path(sourceFile), targetFileSystem.getPath(targetFile.absolutePath),
                StandardCopyOption.REPLACE_EXISTING
            )
        }
        assertEquals("old", targetFile.readText())
        assertEquals(emptyList<String>(), leftovers())
    }

    @Test(timeout = 10_000)
    fun anUploadFailingOnCloseLeavesNoTruncatedFile() {
        val sourceFile = folder.newFile("source.txt").apply { writeText("new") }
        val targetFile = File(folder.root, "target.txt")
        val targetFileSystem = JvmTestFileSystems.newFileSystem()
        targetFileSystem.testProvider.failCloseAfterWrite = true
        assertThrows(IOException::class.java) {
            ForeignCopyMove.copy(path(sourceFile), targetFileSystem.getPath(targetFile.absolutePath))
        }
        assertFalse(targetFile.exists())
    }

    @Test(timeout = 10_000)
    fun aFailedNewFileCopyLeavesNothingUnderTheRealNameEvenWhenDeleteFails() {
        val sourceFile = folder.newFile("source.txt").apply { writeText("new") }
        val targetFile = File(folder.root, "target.txt")
        val targetFileSystem = JvmTestFileSystems.newFileSystem()
        targetFileSystem.testProvider.failCloseAfterWrite = true
        targetFileSystem.testProvider.failDelete = true
        assertThrows(IOException::class.java) {
            ForeignCopyMove.copy(path(sourceFile), targetFileSystem.getPath(targetFile.absolutePath))
        }
        assertFalse(targetFile.exists())
    }

    @Test(timeout = 10_000)
    fun aMoveKeepsTheSourceWhenTheTargetCannotBeSynced() {
        // The system tells a write error only once: asked again, it says nothing.
        mockkStatic(Os::class)
        every { Os.fsync(any()) } just Runs
        val sourceFile = folder.newFile("source.txt").apply { writeText("new") }
        val targetFile = File(folder.root, "target.txt")
        val targetFileSystem = JvmTestFileSystems.newFileSystem()
        targetFileSystem.testProvider.failSync = true
        assertThrows(IOException::class.java) {
            ForeignCopyMove.move(path(sourceFile), targetFileSystem.getPath(targetFile.absolutePath))
        }
        assertEquals("new", sourceFile.readText())
        assertFalse(targetFile.exists())
        assertEquals(emptyList<String>(), leftovers())
    }

    @Test(timeout = 10_000)
    fun aCopyDoesNotWaitForSync() {
        val sourceFile = folder.newFile("source.txt").apply { writeText("new") }
        val targetFile = File(folder.root, "target.txt")
        val targetFileSystem = JvmTestFileSystems.newFileSystem()
        targetFileSystem.testProvider.failSync = true
        ForeignCopyMove.copy(path(sourceFile), targetFileSystem.getPath(targetFile.absolutePath))
        assertEquals("new", targetFile.readText())
        assertEquals(emptyList<String>(), leftovers())
    }

    @Test(timeout = 10_000)
    fun aMoveThatReplacedAFileKeepsBothWhenTheSourceCannotBeDeleted() {
        val sourceFile = folder.newFile("source.txt").apply { writeText("new") }
        val targetFile = folder.newFile("target.txt").apply { writeText("old") }
        fileSystem.testProvider.failDelete = true
        assertThrows(IOException::class.java) {
            ForeignCopyMove.move(
                path(sourceFile), JvmTestFileSystems.newFileSystem().getPath(targetFile.absolutePath),
                StandardCopyOption.REPLACE_EXISTING
            )
        }
        // The old file is replaced already: taking the copy back would leave nothing under its name.
        assertEquals("new", targetFile.readText())
        assertEquals("new", sourceFile.readText())
    }

    @Test(timeout = 10_000)
    fun aMoveToAFreeNameTakesItsCopyBackWhenTheSourceCannotBeDeleted() {
        val sourceFile = folder.newFile("source.txt").apply { writeText("new") }
        val targetFile = File(folder.root, "target.txt")
        fileSystem.testProvider.failDelete = true
        assertThrows(IOException::class.java) {
            ForeignCopyMove.move(
                path(sourceFile), JvmTestFileSystems.newFileSystem().getPath(targetFile.absolutePath)
            )
        }
        assertEquals("new", sourceFile.readText())
        assertFalse(targetFile.exists())
    }

    @Test(timeout = 10_000)
    fun theCopyStaysWhenTheSourceIsGoneAlthoughItsDeleteReportedAnError() {
        val sourceFile = folder.newFile("source.txt").apply { writeText("only copy") }
        val targetFile = File(folder.root, "target.txt")
        fileSystem.testProvider.failAfterDelete = true
        assertThrows(IOException::class.java) {
            ForeignCopyMove.move(
                path(sourceFile), JvmTestFileSystems.newFileSystem().getPath(targetFile.absolutePath)
            )
        }
        assertFalse(sourceFile.exists())
        assertEquals("only copy", targetFile.readText())
    }

    @Test(timeout = 10_000)
    fun theCopyStaysWhenAnotherFileTookTheNameOfTheVanishedSource() {
        val sourceFile = folder.newFile("source.txt").apply { writeText("only copy") }
        val targetFile = File(folder.root, "target.txt")
        fileSystem.testProvider.beforeDelete = {
            sourceFile.writeText("somebody else's")
            throw NoSuchFileException(sourceFile.path)
        }
        assertThrows(NoSuchFileException::class.java) {
            ForeignCopyMove.move(
                path(sourceFile), JvmTestFileSystems.newFileSystem().getPath(targetFile.absolutePath)
            )
        }
        assertEquals("only copy", targetFile.readText())
    }

    /** Somebody else's file takes the name while the copy runs: it stays, and the copy's part file goes. */
    @Test(timeout = 10_000)
    fun aNewFileThatAppearsDuringTheCopyIsNotReplaced() {
        val source = folder.newFile("source.txt").apply { writeText("mine") }
        val target = File(folder.newFolder("target"), "file.txt")
        val sourceFileSystem = JvmTestFileSystems.newFileSystem()
        sourceFileSystem.testProvider.openInput = {
            target.writeText("somebody else's")
            source.inputStream()
        }
        assertThrows(java8.nio.file.FileAlreadyExistsException::class.java) {
            ForeignCopyMove.copy(sourceFileSystem.getPath(source.absolutePath), path(target))
        }
        assertEquals("somebody else's", target.readText())
        assertEquals(listOf("file.txt"), target.parentFile!!.list()!!.toList())
    }

    /** The same file through a linked folder: "replace it with itself" must not end in deleting it. */
    @Test(timeout = 10_000)
    fun movingAFileOntoItselfUnderAnotherPathKeepsIt() {
        val file = folder.newFile("file.txt").apply { writeText("only copy") }
        val link = File(folder.root, "link")
        java.nio.file.Files.createSymbolicLink(link.toPath(), folder.root.toPath())
        val alias = File(link, "file.txt")
        assertThrows(IOException::class.java) {
            ForeignCopyMove.moveReplacing(path(alias), path(file), 9, options())
        }
        assertEquals("only copy", file.readText())
        assertThrows(IOException::class.java) {
            ForeignCopyMove.move(
                path(alias), JvmTestFileSystems.newFileSystem().getPath(file.absolutePath), *options().toArray()
            )
        }
        assertEquals("only copy", file.readText())
        assertEquals(emptyList<String>(), leftovers())
    }

    @Test(timeout = 10_000)
    fun anOlderBackupBesideAMissingTargetIsNotDeleted() {
        val source = folder.newFile("source.txt").apply { writeText("new") }
        val target = File(folder.root, "target.txt")
        // What a replace cut off between its two renames leaves behind: the only copy of the old file.
        val backup = File(ForeignCopyMove.backupFile(path(target)).toString()).apply { writeText("old") }
        ForeignCopyMove.moveReplacing(path(source), path(target), 3, options())
        assertEquals("new", target.readText())
        assertEquals("old", backup.readText())
    }

    private val journalFile by lazy { File(folder.newFolder("journal"), "replaced-files") }

    /** What the next start of the app does. */
    private fun putBack(isThere: (String) -> Boolean? = { path -> File(path).exists() }) =
        PartFileJournal(journalFile).putBack({ isThere(it.toFilePath()) }) { backup, target ->
            java.nio.file.Files.move(File(backup.toFilePath()).toPath(), File(target.toFilePath()).toPath())
        }

    private fun String.toFilePath() = if (startsWith("/")) this else java.net.URI.create(this).path

    /** The connection dies after the old file has stepped aside: neither the new file nor the old one gets its name. */
    @Test(timeout = 10_000)
    fun aReplaceCutOffBetweenItsRenamesIsPutBackLater() {
        every { replaceJournal } returns PartFileJournal(journalFile)
        val target = folder.newFile("my file.txt").apply { writeText("old") }
        var moves = 0
        fileSystem.testProvider.beforeMove = { if (++moves > 1) throw IOException("Connection lost") }
        val error = assertThrows(IOException::class.java) {
            ForeignCopyMove.copyReplacing(path(target), options()) { part, _ -> File(part.toString()).writeText("new") }
        }
        assertFalse(target.exists())
        // The user learns where the old file is.
        assertTrue(error.message!!, ".my file.txt.ordo-bak" in error.message!!)

        // Unreachable: the record waits.
        putBack { null }
        assertFalse(target.exists())
        putBack()
        assertEquals("old", target.readText())
        assertEquals("", journalFile.readText())
    }

    @Test(timeout = 10_000)
    fun aFinishedReplaceAndAFileMadeSinceAreNotTouched() {
        every { replaceJournal } returns PartFileJournal(journalFile)
        val target = folder.newFile("target.txt").apply { writeText("old") }
        ForeignCopyMove.copyReplacing(path(target), options()) { part, _ -> File(part.toString()).writeText("new") }
        assertEquals("", journalFile.readText())

        val backup = File(folder.root, ".target.txt.ordo-bak").apply { writeText("older") }
        journalFile.writeText(PartFileJournal.replaceRecord(target.path, backup.path) + "\n")
        putBack()
        assertEquals("new", target.readText())
        assertEquals("older", backup.readText())
        assertEquals("", journalFile.readText())
    }

    @Test(timeout = 10_000)
    fun aRecordWithoutABackupNameMovesNothing() {
        val foreign = folder.newFile("precious.txt").apply { writeText("precious") }
        val target = File(folder.root, "target.txt")
        journalFile.writeText(PartFileJournal.replaceRecord(target.path, foreign.path) + "\n" + foreign.path + "\n")
        putBack()
        assertTrue(foreign.exists())
        assertFalse(target.exists())
    }
}
