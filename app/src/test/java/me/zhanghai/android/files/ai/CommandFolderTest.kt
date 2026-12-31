/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import java.io.File
import java.time.LocalDateTime

@RunWith(Parameterized::class)
class CommandFolderTest(@Suppress("unused") private val name: String, private val design: CommandDesign) {
    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun designs() = listOf(
            // A fixed name: an object's default toString() changes with every run, and CI then misses the test.
            arrayOf("guarded", CommandDesign.Guarded), arrayOf("small", CommandDesign.Small), arrayOf("kr", CommandDesign.KR)
        )
    }

    @get:Rule val temp = TemporaryFolder()
    private lateinit var root: File
    private val sources = listOf("Reisefotos", "Urlaubsbilder", "Kundenvideos", "Musikfotos")
    private val targets = listOf("Pictures", "Movies", "Download")

    @Before
    fun setUp() {
        root = temp.newFolder("0").canonicalFile
        for (path in targets + listOf("Android/Pictures", "Android/Download", ".versteckt/Pictures",
            "android/Privat", "Archiv/Pictures", "Archiv/Download", "Archiv/Reisefotos")) {
            File(root, path).mkdirs()
        }
        for (source in sources + "Ablage") {
            val dir = File(root, source).apply { mkdirs() }
            for (file in listOf("eins.jpg", "zwei.png", "film.mp4", "lied.mp3")) File(dir, file).createNewFile()
        }
    }

    @Test
    fun protectedFoldersAreNeverCandidates() {
        val folders = CommandPipeline.folders(design, root)
        assertTrue("$folders", folders.none { CommandCheck.isProtected(File(root, it), root, false) })
        assertTrue(CommandCheck.askFolders("Unbekannt", root).none { CommandCheck.isProtected(it, root, false) })
    }

    private fun move(text: String, source: String, target: String) =
        plan(text, """{"action":"move","source":"$source","destination":"$target","kinds":["image"]}""")

    private fun plan(text: String, answer: String): CommandPlan? {
        val folders = CommandPipeline.folders(design, root)
        val net = CommandPipeline.decide(design, text, answer, folders, LocalDateTime.of(2026, 12, 30, 12, 0),
            CommandNetCount(root, text)::count, root)
        return if (net == null) CommandPipeline.plan(design, text, answer, folders) else (net as? NetOutcome.Plan)?.plan
    }

    @Test
    fun galaxyA15WithOnlyOneSource() {
        assertTrue(File(root, "Archiv/Reisefotos").delete())
        for (target in listOf("Pictures", "Movies")) {
            val text = "Verschiebe alle Fotos aus Reisefotos nach $target"
            assertEquals(text, CommandPlan("move", "Reisefotos", target, listOf("image")),
                move(text, "Reisefotos", target))
        }
    }

    @Test
    fun whatsAppMediaIsOnlyAvailableForReading() {
        val images = "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images"
        File(root, images).mkdirs()
        val folders = CommandPipeline.folders(design, root)
        assertTrue(images !in folders)
        val text = "Show all photos in WhatsApp Images"
        val answer = """{"action":"show","source":"WhatsApp Images"}"""
        val plan = requireNotNull(plan(text, answer))
        assertEquals("show", plan.action)
        assertEquals(listOf(File(root, images)), CommandCheck.showSources(plan.source, root))
    }

    @Test
    fun topLevelFolderWins() {
        for (target in targets) {
            val text = "Move all photos from Ablage to $target"
            assertEquals(text, target, move(text, "Ablage", target)?.destination)
        }
    }

    @Test
    fun aProtectedMatchAloneCannotSupplyTheDestination() {
        val text = "Move all photos from Ablage to Privat"
        assertEquals("Privat", move(text, "Ablage", "Privat")?.destination)
        assertTrue(CommandCheck.resolveAll("Privat", null, root).isEmpty())
    }

    @Test
    fun compoundTargetIsNotAFilterEither() {
        for (text in listOf("Verschiebe alle Fotos aus Ablage nach Urlaubsbilder", "Move all photos from Ablage to Urlaubsbilder")) {
            assertEquals(text, CommandPlan("move", "Ablage", "Urlaubsbilder", listOf("image")),
                move(text, "Ablage", "Urlaubsbilder"))
        }
    }

    @Test
    fun explicitlyProtectedPathsAreNeverRedirected() {
        for (target in listOf("Android/Pictures", "Android/Download", ".versteckt/Pictures")) {
            // The model can also shorten the protected path to a perfectly ordinary name.
            for (answer in listOf(target, target.substringAfterLast('/'))) {
                val text = "Move all photos from Ablage to $target"
                val plan = move(text, "Ablage", answer) ?: continue
                assertTrue("$text ($answer)", CommandCheck.check(text, plan, null, root) is CommandCheck.Outcome.Refused)
            }
        }
    }

    @Test
    fun theSameWordOutsideTheFolderStillNarrowsTheFiles() {
        File(root, "Ablage/Reise.jpg").createNewFile()
        val text = "Verschiebe die Reisefotos aus Ablage nach Pictures"
        val plan = requireNotNull(move(text, "Ablage", "Pictures"))
        val ready = CommandCheck.check(text, plan, null, root) as CommandCheck.Outcome.Ready
        assertEquals(listOf("Reise.jpg"), CommandFiles.preview(ready.plan, ready.source, root).files.map { it.name })
    }

    @Test
    fun folderWordsDoNotFilterThePreview() {
        val wrong = mutableListOf<String>()
        for (source in sources) for (target in targets) {
            for (text in listOf("Verschiebe alle Fotos aus $source nach $target", "Move all photos from $source to $target")) {
                val plan = move(text, source, target)
                val ready = plan?.let { CommandCheck.check(text, it, null, root) } as? CommandCheck.Outcome.Ready
                val files = ready?.let { CommandFiles.preview(it.plan, it.source, root).files.map { file -> file.name }.toSet() }
                if (plan != CommandPlan("move", source, target, listOf("image")) ||
                    ready?.destination != File(root, target) || files != setOf("eins.jpg", "zwei.png")) {
                    wrong += "$text -> $plan, $files"
                }
            }
        }
        assertTrue("${wrong.size} wrong\n" + wrong.joinToString("\n"), wrong.isEmpty())
    }
}
