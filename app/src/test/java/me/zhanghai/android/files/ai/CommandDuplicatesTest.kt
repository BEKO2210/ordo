/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ai

import me.zhanghai.android.files.ai.CommandCheck.Outcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * "Lösche die doppelten Dateien im Download": the on-device model (Qwen3.5-4B Q4_0, ordo-memory-lab 15.11.2026)
 * answers with the whole Download folder, because the plan has no field for duplicates. The app must narrow it.
 */
class CommandDuplicatesTest {
    @get:Rule
    val temp = TemporaryFolder()

    private lateinit var root: File
    private lateinit var download: File

    // Exactly what the model planned in the benchmark: delete, Download, no filter at all.
    private val modelPlan = CommandPlan("delete", "Download")

    @Before
    fun setUp() {
        root = temp.newFolder("0")
        download = File(root, "Download").apply { mkdirs() }
        file("Rechnung.pdf", "invoice", 1_000_000)
        file("Rechnung (1).pdf", "invoice", 2_000_000)
        file("setup.apk", "apk", 5_000_000)
        file("setup (1).apk", "apk", 5_000_000)
        file("setup (2).apk", "apk", 6_000_000)
        file("Foto.jpg", "photo", 1_000_000)
        // Same size as Foto.jpg, other content: not a duplicate.
        file("Scan.jpg", "phot0", 1_000_000)
    }

    private fun file(name: String, content: String, modified: Long) =
        File(download, name).apply { writeText(content); setLastModified(modified) }

    private fun names(files: List<File>) = files.map { it.name }

    @Test
    fun duplicateWording_narrowsTheWholeFolderPlanToExtraCopies() {
        val outcome = CommandCheck.check("Lösche die doppelten Dateien im Download", modelPlan, null, root)
        outcome as Outcome.Ready
        assertTrue(outcome.plan.duplicates)
        val files = CommandFiles.collect(outcome.plan, outcome.source)
        // Keep the oldest in this one folder, just like the analysis.
        assertEquals(listOf("Rechnung (1).pdf", "setup (1).apk", "setup (2).apk"), names(files))
        assertFalse(CommandCheck.needsSecondConfirm(outcome.plan, outcome.source, root, files.size))
    }

    @Test
    fun executionUsesOnlyPreviewedExtrasAndSkipsTheGroupWhoseKeeperChanged() {
        val plan = modelPlan.copy(duplicates = true)
        val preview = CommandFiles.preview(plan, download, root)
        val stamps = CommandFiles.snapshot(preview.files) { null }
        val keep = File(download, "setup.apk")
        keep.writeText("new")
        val bin = temp.newFolder("bin")
        val runner = CommandRunner(root, false, trash = { file ->
            val to = File(bin, file.name)
            if (file.renameTo(to)) CommandRunner.Trashed(file, to) else null
        }, untrash = { (it.handle as File).renameTo(it.original) }, fileKey = { null })
        fun execute() = runner.run(plan, download, null, preview.files, emptyMap(), stamps, preview.duplicates)
        val journal = execute()
        assertEquals(2, journal.changed)
        assertEquals(listOf("Rechnung (1).pdf"), journal.trashed.map { it.original.name })
        assertEquals("apk", File(download, "setup (2).apk").readText())
        assertEquals("apk", File(download, "setup (1).apk").readText())
        assertEquals("new", keep.readText())
        assertEquals(1, runner.undo(journal))
        assertEquals("invoice", File(download, "Rechnung (1).pdf").readText())
        assertTrue(File(download, "Rechnung.pdf").delete())
        assertEquals(0, execute().done)
        assertTrue(File(download, "Rechnung (1).pdf").exists())
    }

    @Test
    fun duplicateMoveCannotTouchTheLastFileOrAnUnpreviewedPath() {
        val plan = modelPlan.copy(action = "move", duplicates = true, limit = 1)
        val preview = CommandFiles.preview(plan, download, root)
        val stamps = CommandFiles.snapshot(preview.files) { null }
        val destination = File(root, "Archive")
        val runner = CommandRunner(root, false, { null }, { false }, fileKey = { null })
        val extra = preview.files.single()
        assertEquals("Rechnung (1).pdf", extra.name)
        assertEquals(0, runner.run(plan, download, destination, preview.files + File(download, "Foto.jpg"),
            emptyMap(), stamps, preview.duplicates).done)
        assertTrue(File(download, "Rechnung.pdf").delete())
        assertEquals(0, runner.run(plan, download, destination, preview.files, emptyMap(), stamps, preview.duplicates).done)
        assertTrue(extra.exists())
        assertFalse(destination.exists())
    }

    @Test
    fun duplicateCommandUsesTheVerifiedBytesEvenWhenPreviewKeysExpired() {
        val plan = modelPlan.copy(duplicates = true)
        val preview = CommandFiles.preview(plan, download, root)
        val stamps = CommandFiles.snapshot(preview.files) { "old" }
        val bin = temp.newFolder("bin")
        val runner = CommandRunner(root, false, trash = { file ->
            val to = File(bin, file.name)
            if (file.renameTo(to)) CommandRunner.Trashed(file, to) else null
        }, untrash = { false }, fileKey = { "current" })
        val result = runner.run(plan, download, null, preview.files, emptyMap(), stamps, preview.duplicates)
        assertEquals(3, result.done)
        assertTrue(File(download, "setup.apk").exists())
        assertTrue(File(download, "Rechnung.pdf").exists())
    }

    @Test
    fun duplicateCommandUsesTheSameFolderPriorityAndNeverPicksAndroidMedia() {
        val own = File(download, "original").apply { writeText("same"); setLastModified(30_000) }
        val app = File(root, "Telegram/forward").apply { parentFile!!.mkdirs(); writeText("same"); setLastModified(10_000) }
        val chat = File(root, "Android/media/app/file").apply { parentFile!!.mkdirs(); writeText("same") }
        assertEquals(listOf(app), CommandFiles.extraCopies(listOf(chat, app, own)))
        assertTrue(CommandFiles.extraCopies(listOf(chat, own)).isEmpty())
    }

    @Test
    fun otherDuplicateWords_narrowToo() {
        listOf("Lösch die doppelt heruntergeladenen Sachen im Download", "Entferne die Duplikate aus Download",
            "delete the duplicates in Download", "remove duplicate files from downloads",
            "Lösche mehrfach geladene Dateien im Download").forEach { text ->
            val outcome = CommandCheck.check(text, modelPlan, null, root)
            assertTrue(text, (outcome as Outcome.Ready).plan.duplicates)
        }
    }

    @Test
    fun duplicatesWithoutAFolder_askForTheFolderAndStayNarrowed() {
        val text = "Lösch die doppelt heruntergeladenen Sachen"
        assertTrue(CommandCheck.check(text, CommandPlan("delete", "."), null, root) is Outcome.AskFolder)
        // The user picks the folder; the sheet checks the same sentence again.
        val outcome = CommandCheck.check(text, CommandPlan("delete", download.path), null, root) as Outcome.Ready
        assertEquals(3, CommandFiles.collect(outcome.plan, outcome.source).size)
    }

    @Test
    fun folderWithoutDuplicates_selectsNothing() {
        val clean = File(root, "Documents").apply { mkdirs() }
        File(clean, "a.txt").writeText("a")
        File(clean, "b.txt").writeText("b")
        val outcome = CommandCheck.check("Lösche die Duplikate in Documents", CommandPlan("delete", "Documents"),
            null, root) as Outcome.Ready
        assertTrue(CommandFiles.collect(outcome.plan, outcome.source).isEmpty())
    }

    @Test
    fun noDuplicateWord_noNarrowing() {
        val delete = CommandCheck.check("Lösche alles im Download", modelPlan, null, root)
        assertFalse((delete as Outcome.Ready).plan.duplicates)
        // "Kopiere" must not read as "Kopie" (copy of a file).
        val copy = CommandCheck.check("Kopiere alle Dateien aus Download nach Backup",
            CommandPlan("copy", "Download", "Backup"), null, root)
        assertFalse((copy as Outcome.Ready).plan.duplicates)
    }

    @Test
    fun wholeTopLevelFolderOrManyFiles_needASecondConfirmation() {
        val all = CommandFiles.collect(modelPlan, download)
        assertEquals(7, all.size)
        assertTrue(CommandCheck.needsSecondConfirm(modelPlan, download, root, all.size))
        assertTrue(CommandCheck.needsSecondConfirm(CommandPlan("delete", "."), root, root, 1))
        // A filter, a subfolder or a move keep the single confirmation...
        assertFalse(CommandCheck.needsSecondConfirm(modelPlan.copy(extensions = listOf("apk")), download, root, 3))
        val nested = File(download, "Alt").apply { mkdirs() }
        assertFalse(CommandCheck.needsSecondConfirm(modelPlan, nested, root, 10))
        assertFalse(CommandCheck.needsSecondConfirm(modelPlan.copy(action = "move"), download, root, 500))
        // ...unless the delete takes more than MANY_FILES files.
        assertTrue(CommandCheck.needsSecondConfirm(modelPlan.copy(extensions = listOf("apk")), nested, root,
            CommandCheck.MANY_FILES + 1))
    }

    @Test fun duplicateCommandIgnoresFiftyMatchingEditsAndOrphanBackups() {
        val source = File(root, "Photos").apply { mkdir() }
        repeat(50) {
            File(source, "$it.jpg").writeText("same")
            File(source, "$it.jpg.ordo-edit.json").writeText("same edit")
            File(source, "lost$it.jpg.ordo-edit.json.bak").writeText("same backup")
        }
        assertTrue(CommandFiles.collect(modelPlan.copy(duplicates = true), source).isEmpty())
    }

    @Test fun lateEditDuringTrashPreparationCountsAsChangedAndPreservesBothPictures() {
        val source = File(root, "Photos").apply { mkdir() }
        val original = File(source, "a.jpg").apply { writeText("same"); setLastModified(1_000_000) }
        val extra = File(source, "b.jpg").apply { writeText("same"); setLastModified(2_000_000) }
        val plan = CommandPlan("delete", "Photos", duplicates = true)
        val preview = CommandFiles.preview(plan, source, root)
        assertEquals(listOf(extra), preview.files)
        val runner = CommandRunner(root, false, trash = { error("Unchecked move") }, untrash = { false },
            checkedTrash = { _, check ->
                File(original.path + ".ordo-edit.json").writeText("new")
                assertFalse(check())
                null
            })
        val result = runner.run(plan, source, null, preview.files, emptyMap(),
            CommandFiles.snapshot(preview.files) { null }, preview.duplicates)
        assertEquals(0, result.done)
        assertEquals(1, result.changed)
        assertTrue(original.exists() && extra.exists())
    }

    @Test fun commandReportsReadBytesAndCancellationPreservesEarlierUndo() {
        val plan = modelPlan.copy(duplicates = true)
        var previewBytes = 0L
        val preview = CommandFiles.preview(plan, download, root, onBytes = { previewBytes += it })
        assertEquals(2L * "invoice".length + 3L * "apk".length + 2L * "photo".length, previewBytes)
        var active = true
        assertTrue(CommandFiles.preview(plan, download, root, active = { active },
            onBytes = { active = false }).files.isEmpty())
        val bin = temp.newFolder("bin")
        val runner = CommandRunner(root, false, trash = { file ->
            val to = File(bin, file.name)
            if (file.renameTo(to)) CommandRunner.Trashed(file, to) else null
        }, untrash = { (it.handle as File).renameTo(it.original) }, fileKey = { null })
        var read = 0L
        try {
            val journal = runner.run(plan, download, null, preview.files, emptyMap(),
                CommandFiles.snapshot(preview.files) { null }, preview.duplicates) {
                read += it
                if (bin.list()!!.isNotEmpty()) Thread.currentThread().interrupt()
            }
            assertTrue(journal.cancelled)
            assertEquals(1, journal.done)
            assertEquals(0, journal.changed)
            assertTrue(read > 2L * "invoice".length)
            assertEquals(1, runner.undo(journal))
            assertTrue(preview.files.all { it.exists() })
        } finally {
            Thread.interrupted()
        }
    }
}
