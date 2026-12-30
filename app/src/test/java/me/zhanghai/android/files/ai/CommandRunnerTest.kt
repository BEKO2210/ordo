/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ai

import me.zhanghai.android.files.testing.draws
import me.zhanghai.android.files.testing.legalName
import me.zhanghai.android.files.util.isValidNewFileName
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import me.zhanghai.android.files.provider.common.ForeignCopyMove
import me.zhanghai.android.files.provider.common.PartFileJournal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.attribute.FileTime

/** Device and inode as the JVM tells them; on a device [CommandFiles.fileKey] asks the system. */
internal fun jvmFileKey(file: File): Any? =
    Files.readAttributes(file.toPath(), BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS).fileKey()

class CommandRunnerTest {

    // Usually 2 s, but it writes and deletes 2,048 files: a GitHub runner with a slow disk needed more than 9 s.
    @Test(timeout = 60_000)
    fun copyAndMoveUndoPreserveEachFile() {
        val run = runner()
        draws(12616, generate = { legalName().toByteArray() }) { input ->
            val leaf = input.decodeToString()
            if (!leaf.isValidNewFileName) return@draws
            val from = File(download, leaf)
            val to = File(music, leaf)
            val bytes = kotlin.random.Random(input.contentHashCode()).nextBytes(input.size)
            try {
                from.writeBytes(bytes)
                check(from.setLastModified(1_700_000_000_000))
                val stamp = from.lastModified()
                val files = listOf(from)
                val copied = run.run(CommandPlan("copy", "Download", "Music"), download, music,
                    files, emptyMap(), snapshot(files))
                check(copied.done == 1 && from.lastModified() == stamp)
                check(from.readBytes().contentEquals(bytes) && to.readBytes().contentEquals(bytes))
                check(to.delete())
                val moved = move(files, runner = run)
                check(moved.done == 1 && !from.exists() && to.readBytes().contentEquals(bytes))
                check(run.undo(moved) == 1)
                check(!to.exists() && from.readBytes().contentEquals(bytes) && from.lastModified() == stamp)
                check(download.list()!!.single() == leaf && music.list()!!.isEmpty())
            } finally {
                for (dir in listOf(download, music)) dir.listFiles()!!.forEach { check(it.delete()) }
            }
        }
    }

    @get:Rule
    val temp = TemporaryFolder()

    private lateinit var root: File
    private lateinit var download: File
    private lateinit var music: File
    private lateinit var bin: File

    // A tiny stand-in for the shared trash: files move into bin/, the handle is the trashed file.
    private fun runner() = CommandRunner(root, false,
        trash = { f -> File(bin, f.name).let { t -> if (f.renameTo(t)) CommandRunner.Trashed(f, t) else null } },
        untrash = { e -> (e.handle as File).renameTo(e.original) }, fileKey = ::jvmFileKey)

    private fun snapshot(files: List<File>) = CommandFiles.snapshot(files, ::jvmFileKey)

    /** Another file under [file]'s name, with the same size and time: what size and time alone cannot tell apart. */
    private fun replaceByATwin(file: File, text: String) {
        val time = file.lastModified()
        assertEquals(file.length(), text.length.toLong())
        val twin = File(file.parentFile, "twin.tmp").apply { writeText(text) }
        assertTrue(twin.renameTo(file))
        file.setLastModified(time)
    }

    @Before
    fun setUp() {
        root = temp.newFolder("0")
        download = File(root, "Download").apply { mkdirs() }
        music = File(root, "Music").apply { mkdirs() }
        bin = temp.newFolder("bin")
    }

    private fun file(dir: File, name: String, text: String = name) = File(dir, name).apply { writeText(text) }

    @Test
    fun move_thenUndo_restoresEverything() {
        val a = file(download, "a.mp3")
        val b = file(download, "b.mp3")
        val journal = runner().run(CommandPlan("move", "Download", "Music"), download, music, listOf(a, b), emptyMap(), snapshot(listOf(a, b)))
        assertEquals(2, journal.done)
        assertFalse(a.exists())
        assertTrue(File(music, "a.mp3").exists())
        assertEquals(2, runner().undo(journal))
        assertTrue(a.exists() && b.exists())
        assertEquals(0, music.list()!!.size)
    }

    @Test
    fun aFileThatAppearedMeanwhileIsNeverReplaced() {
        val from = file(download, "from.mp3", "new")
        val target = file(music, "from.mp3", "keep")
        assertFalse(runner().moveTo(from, target))
        assertEquals("keep", target.readText())
        assertTrue(from.exists())
        assertTrue(target.delete())
        assertTrue(runner().moveTo(from, target))
        assertEquals("new", target.readText())
        assertFalse(from.exists())
        // Nothing to move: the name is given back.
        assertFalse(runner().moveTo(File(download, "gone.mp3"), File(music, "gone.mp3")))
        assertFalse(File(music, "gone.mp3").exists())
    }

    @Test
    fun undoContinuesAfterOneEntryThrows() {
        val a = file(download, "a.mp3")
        val b = file(download, "b.mp3")
        val journal = runner().run(
            CommandPlan("copy", "Download", "Music"), download, music, listOf(a, b), emptyMap(), snapshot(listOf(a, b))
        )
        var calls = 0
        val undoing = CommandRunner(
            root, false,
            trash = { f ->
                if (calls++ == 0) throw IllegalArgumentException("trash failed")
                File(bin, f.name).let { t -> if (f.renameTo(t)) CommandRunner.Trashed(f, t) else null }
            },
            untrash = { e -> (e.handle as File).renameTo(e.original) },
            fileKey = ::jvmFileKey
        )
        assertEquals(1, undoing.undo(journal))
        assertEquals(1, listOf(File(music, "a.mp3"), File(music, "b.mp3")).count { it.exists() })
    }

    /** A new destination two folders deep: undo takes both away again, not only the inner one. */
    @Test
    fun undo_removesEveryFolderTheCommandMade() {
        val a = file(download, "a.mp3")
        val deep = File(root, "Backup/Neu/2026")
        File(root, "Backup").mkdirs()
        val journal = runner().run(CommandPlan("copy", "Download", "Backup/Neu/2026"), download, deep, listOf(a), emptyMap(), snapshot(listOf(a)))
        assertTrue(File(deep, "a.mp3").exists())
        assertEquals(1, runner().undo(journal))
        assertFalse(File(root, "Backup/Neu").exists())
        assertTrue(File(root, "Backup").isDirectory)
    }

    @Test
    fun undo_toleratesSecondPrecisionTimes() {
        val a = file(download, "a.mp3")
        val journal = runner().run(CommandPlan("move", "Download", "Music"), download, music, listOf(a), emptyMap(), snapshot(listOf(a)))
        val moved = File(music, "a.mp3")
        // What shared storage on a phone does later: the same time, cut to whole seconds.
        moved.setLastModified(moved.lastModified() / 1000 * 1000)
        assertEquals(1, runner().undo(journal))
        assertTrue(a.exists())
    }

    @Test
    fun existingTarget_isSkippedAndNeverTouchedByUndo() {
        val a = file(download, "a.mp3", "new")
        val old = file(music, "a.mp3", "old")
        val journal = runner().run(CommandPlan("copy", "Download", "Music"), download, music, listOf(a), emptyMap(), snapshot(listOf(a)))
        assertEquals(1, journal.skipped)
        runner().undo(journal)
        assertEquals("old", old.readText())
    }

    /** A process killed in the middle leaves a file with a part name and a record, never one with the real name. */
    @Test
    fun aCopyIsWrittenUnderARecordedPartName() {
        val journal = mockk<PartFileJournal>(relaxed = true)
        val recorded = slot<String>()
        every { journal.record(capture(recorded)) } answers { assertEquals(0, music.list()!!.size) }
        val a = file(download, "a.txt", "whole")
        val run = CommandRunner(root, false, { null }, { false }, journal, fileKey = ::jvmFileKey)
            .run(CommandPlan("copy", "Download", "Music"), download, music, listOf(a), emptyMap(), snapshot(listOf(a)))
        assertEquals(1, run.done)
        assertTrue(ForeignCopyMove.isPartFileName(File(recorded.captured).name))
        assertEquals(music, File(recorded.captured).parentFile)
        assertEquals(listOf("a.txt"), music.list()!!.toList())
        assertEquals(a.lastModified(), File(music, "a.txt").lastModified())
        verify { journal.forget(recorded.captured) }
    }

    @Test
    fun copyUndo_leavesChangedCopyAlone() {
        val a = file(download, "a.txt")
        val journal = runner().run(CommandPlan("copy", "Download", "Music"), download, music, listOf(a), emptyMap(), snapshot(listOf(a)))
        val copy = File(music, "a.txt")
        copy.writeText("edited by the user afterwards")
        assertEquals(0, runner().undo(journal))
        assertTrue(copy.exists())
        assertTrue(a.exists())
    }

    @Test
    fun fileReplacedByFolderAfterPreview_isSkipped() {
        val a = File(download, "a.mp3").apply { mkdirs() }
        val journal = runner().run(CommandPlan("move", "Download", "Music"), download, music, listOf(a), emptyMap(), snapshot(listOf(a)))
        assertEquals(0, journal.done)
        assertEquals(1, journal.skipped)
    }

    @Test
    fun delete_goesToTrashAndComesBack() {
        val a = file(download, "a.pdf")
        val journal = runner().run(CommandPlan("delete", "Download"), download, null, listOf(a), emptyMap(), snapshot(listOf(a)))
        assertFalse(a.exists())
        assertEquals(1, runner().undo(journal))
        assertTrue(a.exists())
    }

    @Test
    fun organize_sortsIntoKindFolders() {
        val a = file(download, "a.mp3")
        val journal = runner().run(CommandPlan("organize", "Download", groupBy = "type"), download, null,
            listOf(a), mapOf("audio" to "Audio"), snapshot(listOf(a)))
        assertTrue(File(download, "Audio/a.mp3").exists())
        runner().undo(journal)
        assertTrue(a.exists())
    }

    @Test
    fun organizeUndo_removesTheFoldersItMadeButNoOthers() {
        val a = file(download, "a.mp3")
        val b = file(download, "b.pdf")
        val c = file(download, "c.jpg")
        val docs = File(download, "Documents").apply { mkdirs() }
        val kinds = mapOf("audio" to "Audio", "document" to "Documents", "image" to "Images")
        val journal = runner().run(CommandPlan("organize", "Download", groupBy = "type"), download, null,
            listOf(a, b, c), kinds, snapshot(listOf(a, b, c)))
        // Something else lands in a new folder after the command: that folder stays.
        file(File(download, "Images"), "later.jpg")
        assertEquals(3, runner().undo(journal))
        assertFalse(File(download, "Audio").exists())
        assertTrue(docs.isDirectory)
        assertTrue(File(download, "Images/later.jpg").exists())
        assertTrue(a.exists() && b.exists() && c.exists())
    }

    // Phase 0 gap: a file replaced since the preview (same name, other size or time) is another file; never touch it.
    @Test
    fun replacedSinceThePreview_isSkippedAndCounted() {
        val a = file(download, "ticket.pdf", "old ticket")
        val b = file(download, "keep.pdf")
        val seen = snapshot(listOf(a, b))
        a.writeText("a new ticket, bought later")
        val journal = runner().run(CommandPlan("delete", "Download"), download, null, listOf(a, b), emptyMap(), seen)
        assertTrue(a.exists())
        assertEquals("a new ticket, bought later", a.readText())
        assertEquals(1, journal.done)
        assertEquals(1, journal.changed)
        assertEquals(1, journal.skipped)
    }

    // #480: size and time were all that told a file from one put there since under the same name.
    @Test
    fun replacedByAFileOfTheSameSizeAndTime_isSkipped() {
        val a = file(download, "ticket.pdf", "old ticket")
        val seen = snapshot(listOf(a))
        replaceByATwin(a, "new ticket")
        val journal = runner().run(CommandPlan("delete", "Download"), download, null, listOf(a), emptyMap(), seen)
        assertEquals("new ticket", a.readText())
        assertEquals(0, journal.done)
        assertEquals(1, journal.changed)
    }

    @Test
    fun undo_leavesAFileOfTheSameSizeAndTimeAlone() {
        val a = file(download, "a.txt", "moved")
        val journal = runner().run(CommandPlan("move", "Download", "Music"), download, music, listOf(a), emptyMap(), snapshot(listOf(a)))
        val moved = File(music, "a.txt")
        replaceByATwin(moved, "other")
        assertEquals(0, runner().undo(journal))
        assertEquals("other", moved.readText())
        assertFalse(a.exists())
    }

    // Where the system tells no device and inode, size and time decide as before.
    @Test
    fun withoutAFileKey_moveAndUndoStillWork() {
        val a = file(download, "a.mp3")
        val blind = CommandRunner(root, false, { null }, { false }, fileKey = { null })
        val journal = blind.run(
            CommandPlan("move", "Download", "Music"), download, music, listOf(a), emptyMap(),
            CommandFiles.snapshot(listOf(a)) { null }
        )
        assertEquals(1, journal.done)
        assertEquals(1, blind.undo(journal))
        assertTrue(a.exists())
    }

    @Test
    fun sameSizeButNewerTime_isSkipped() {
        val a = file(download, "a.mp3")
        val seen = snapshot(listOf(a))
        a.setLastModified(a.lastModified() + 60_000)
        val journal = runner().run(CommandPlan("move", "Download", "Music"), download, music, listOf(a), emptyMap(), seen)
        assertEquals(0, journal.done)
        assertEquals(1, journal.changed)
        assertTrue(a.exists())
    }

    @Test
    fun fileMissingFromThePreview_isSkipped() {
        val a = file(download, "a.mp3")
        val journal = runner().run(CommandPlan("move", "Download", "Music"), download, music, listOf(a), emptyMap(), emptyMap())
        assertEquals(0, journal.done)
        assertTrue(a.exists())
    }

    private fun move(files: List<File>, source: File = download, target: File = music, runner: CommandRunner = runner()) =
        runner.run(CommandPlan("move", "Download", "Music"), source, target, files, emptyMap(), snapshot(files))

    /** What a file or folder is when the storage service fails under it: there, but its real path cannot be told. */
    private class Unreadable(path: String, var broken: Boolean = true) : File(path) {
        override fun getCanonicalPath(): String = if (broken) throw IOException("Transport endpoint is not connected") else super.getCanonicalPath()
        override fun getCanonicalFile(): File = File(canonicalPath)
    }

    @Test
    fun aFileThatCannotBeCheckedIsSkippedAndTheOthersStayUndoable() {
        val a = file(download, "a.mp3")
        val b = Unreadable(file(download, "b.mp3").path)
        val c = file(download, "c.mp3")
        val journal = move(listOf(a, b, c))
        assertEquals(2, journal.done)
        assertEquals(1, journal.skipped)
        assertEquals(2, runner().undo(journal))
        assertTrue(a.exists() && b.exists() && c.exists())
    }

    @Test
    fun aSourceThatCannotBeCheckedIsLeftAlone() {
        val a = file(download, "a.mp3")
        assertEquals(1, move(listOf(a), Unreadable(download.path)).skipped)
        assertTrue(a.exists())
    }

    @Test
    fun aTrashThatFailsInTheMiddleKeepsTheUndoOfTheFilesBefore() {
        val files = listOf("a.pdf", "b.pdf", "c.pdf").map { file(download, it) }
        val runner = CommandRunner(root, false,
            trash = { f ->
                check(f.name != "b.pdf")
                File(bin, f.name).let { t -> if (f.renameTo(t)) CommandRunner.Trashed(f, t) else null }
            },
            untrash = { e -> (e.handle as File).renameTo(e.original) }, fileKey = ::jvmFileKey)
        val journal = runner.run(CommandPlan("delete", "Download"), download, null, files, emptyMap(), snapshot(files))
        assertEquals(2, journal.done)
        assertEquals(1, journal.skipped)
        assertEquals(2, runner.undo(journal))
        assertTrue(files.all { it.exists() })
    }

    /** File.setLastModified() refuses a time before 1970 with an exception; File.lastModified() returns one. */
    @Test
    fun aFileDatedBefore1970IsCopiedLikeTheOthers() {
        val a = file(download, "a.jpg")
        val old = file(download, "b.jpg")
        Files.setLastModifiedTime(old.toPath(), FileTime.fromMillis(-86_400_000))
        assertTrue(old.lastModified() < 0)
        val files = listOf(a, old)
        val journal = runner().run(CommandPlan("copy", "Download", "Music"), download, music, files, emptyMap(), snapshot(files))
        assertEquals(2, journal.done)
        assertEquals("b.jpg", File(music, "b.jpg").readText())
        assertEquals(2, runner().undo(journal))
        assertEquals(0, music.list()!!.size)
    }

    @Test
    fun undoEndsWhenAFolderTheCommandMadeCannotBeChecked() {
        val a = file(download, "a.mp3")
        val target = Unreadable(File(root, "New").path, broken = false)
        val journal = move(listOf(a), target = target)
        target.broken = true
        assertEquals(1, runner().undo(journal))
        assertTrue(a.exists())
    }

    @Test
    fun moveUndo_makesTheSourceFolderAgainWhenItIsGone() {
        val project = File(download, "Project").apply { mkdirs() }
        val files = listOf(file(project, "a.pdf"), file(project, "b.pdf"))
        val journal = move(files, source = project)
        assertTrue(project.delete())
        assertEquals(2, runner().undo(journal))
        assertEquals("a.pdf", files[0].readText())
        assertTrue(files[1].exists())
    }

    @Test
    fun deleteUndo_makesTheSourceFolderAgainWhenItIsGone() {
        val project = File(download, "Project").apply { mkdirs() }
        val a = file(project, "a.pdf")
        val journal = runner().run(CommandPlan("delete", "Project"), project, null, listOf(a), emptyMap(), snapshot(listOf(a)))
        assertTrue(project.delete())
        assertEquals(1, runner().undo(journal))
        assertTrue(a.exists())
    }

    @Test
    fun copyUndoWithTheTrashOff_deletesOnlyWhatIsStillACopy() {
        val files = listOf("a.txt", "edited.txt", "gone.txt", "original.txt").map { file(download, it) }
        val off = CommandRunner(root, false, { null }, { false }, trashEnabled = { false }, fileKey = ::jvmFileKey)
        val journal = off.run(CommandPlan("copy", "Download", "Music"), download, music, files, emptyMap(), snapshot(files))
        assertEquals(4, journal.done)
        File(music, "edited.txt").writeText("edited by the user afterwards")
        assertTrue(files[2].delete())
        files[3].writeText("the original, changed afterwards")
        assertEquals(1, off.undo(journal))
        assertEquals(setOf("edited.txt", "gone.txt", "original.txt"), music.list()!!.toSet())
        assertEquals("a.txt", files[0].readText())
    }

    @Test
    fun copyUndoWithTheTrashOff_keepsACopyWhoseBytesDifferAtTheSameLength() {
        val files = listOf("copy.txt", "original.txt").map { file(download, it) }
        val off = CommandRunner(root, false, { null }, { false }, trashEnabled = { false }, fileKey = ::jvmFileKey)
        val journal = off.run(CommandPlan("copy", "Download", "Music"), download, music, files, emptyMap(), snapshot(files))
        val copy = File(music, "copy.txt")
        val time = copy.lastModified()
        copy.writeText("X".repeat(copy.length().toInt()))
        // Within the two seconds a storage may round to.
        assertTrue(copy.setLastModified(time))
        files[1].writeText("X".repeat(files[1].length().toInt()))
        assertEquals(0, off.undo(journal))
        assertEquals(setOf("copy.txt", "original.txt"), music.list()!!.toSet())
    }

    @Test
    fun undoThatBringsNothingBackLeavesNoEmptyFolder() {
        val project = File(download, "Project/Deep").apply { mkdirs() }
        val a = file(project, "a.pdf")
        val journal = runner().run(CommandPlan("delete", "Project"), project, null, listOf(a), emptyMap(), snapshot(listOf(a)))
        assertTrue(project.delete() && project.parentFile!!.delete())
        assertEquals(0, CommandRunner(root, false, { null }, { false }, fileKey = ::jvmFileKey).undo(journal))
        assertFalse(File(download, "Project").exists())
        assertTrue(download.exists())
    }
}
