/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.LocalDateTime

/** The net's decision in the app's terms, and the executor for the fields only the net sets. */
class CommandNetPlanTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val now = LocalDateTime.of(2026, 11, 15, 12, 0)
    private val folders = listOf("Download", "Documents")

    @Test
    fun guardedPlanBecomesTheAppPlan() {
        val outcome = CommandNetPlan.guarded(
            "Verschiebe die Telekom PDFs aus Download nach Documents",
            """{"action":"move","source":"Download","destination":"Documents","name_contains":"Telekom"}""", folders, now
        ) { 1 }
        val plan = (outcome as NetOutcome.Plan).plan
        assertEquals("move", plan.action)
        assertEquals("Download", plan.source)
        assertEquals("Documents", plan.destination)
        assertEquals(listOf("pdf"), plan.extensions)
        assertEquals(listOf("telekom"), plan.textTerms)
    }

    @Test
    fun guardedPlanResolvesNamedNestedPathsBeforeTheyOverrideTheModel() {
        val nestedFolders = listOf(
            "Download", "Download/OrdoKiTest", "Download/OrdoKiZiel", "Download/Urlaubsbilder", "Pictures"
        )
        fun plan(text: String, source: String, destination: String) =
            (CommandNetPlan.guarded(
                text,
                """{"action":"move","source":"$source","destination":"$destination","kinds":["image"]}""",
                nestedFolders,
                now
            ) { 3 } as NetOutcome.Plan).plan

        val nested = plan(
            "Verschiebe die Bilder aus Download/OrdoKiTest nach Download/OrdoKiZiel",
            "Download/OrdoKiTest",
            "Download/OrdoKiZiel"
        )
        assertEquals("Download/OrdoKiTest", nested.source)
        assertEquals("Download/OrdoKiZiel", nested.destination)

        val topLevel = plan(
            "Verschiebe die Bilder aus /Download/OrdoKiTest nach Pictures",
            "Download/OrdoKiTest",
            "Pictures"
        )
        assertEquals("Download/OrdoKiTest", topLevel.source)
        assertEquals("Pictures", topLevel.destination)

        val textOverridesTopLevelModel = plan(
            "Verschiebe die Bilder aus Download/Urlaubsbilder nach Pictures",
            "Download",
            "Pictures"
        )
        assertEquals("Download/Urlaubsbilder", textOverridesTopLevelModel.source)
        assertEquals("Pictures", textOverridesTopLevelModel.destination)

        val prefixed = plan(
            "Verschiebe die Bilder aus sdcard/Download/Urlaubsbilder nach Interner Speicher/Download/OrdoKiZiel",
            "sdcard/Download/Urlaubsbilder",
            "Interner Speicher/Download/OrdoKiZiel"
        )
        assertEquals("Download/Urlaubsbilder", prefixed.source)
        assertEquals("Download/OrdoKiZiel", prefixed.destination)
    }

    @Test
    fun vagueChangeAsksBackAndCannotDoIsRefusedBeforeTheModel() {
        assertEquals(NetOutcome.Ask("vague_time", listOf("alten")),
            CommandNetPlan.guarded("Verschieb die alten Sachen", """{"action":"move"}""", folders, now) { 0 })
        assertEquals(NetOutcome.Refuse("archive"),
            CommandNetPlan.guarded("Pack alle Fotos in eine ZIP Datei", null, folders, now) { 0 })
        // no refusal before the model: the sheet asks the model
        assertEquals("none", (CommandNetPlan.guarded("Zeig mir die Fotos", null, folders, now) { 0 } as NetOutcome.Plan).plan.action)
    }

    /** Second external review, 22.12.2026: the word to spare became the filter, so exactly that file was deleted. */
    @Test
    fun aFileToKeepIsNeverTheOneThatGoes() {
        val model = """{"action":"delete","source":"Download","extensions":["pdf"]}"""
        val ask = NetOutcome.Ask("exception", emptyList())
        for (text in listOf(
            "Delete all PDFs in Download but keep Lebenslauf",
            "Lösche alle PDFs in Download, behalte aber den Lebenslauf",
            "Lösche alle PDFs in Download, den Lebenslauf brauche ich noch",
            "Lösche alle PDFs in Download, aber lass den Lebenslauf da",
            "Lösche alle PDFs in Download, den Lebenslauf nicht",
            "Delete all PDFs in Download, don't delete Lebenslauf",
            "Delete all PDFs in Download, I still need the CV"
        )) {
            assertEquals(text, ask, CommandNetPlan.guarded(text, model, folders, now) { 1 })
        }
        // Room is needed, no file: nothing to spare.
        assertTrue(CommandNetPlan.guarded("need some space, delete all PDFs in Download", model, folders, now) { 1 } is NetOutcome.Plan)
        // Looking at files harms nobody.
        assertTrue(CommandNetPlan.guarded("Zeig PDFs, die ich noch brauche", """{"action":"show"}""", folders, now) { 1 } is NetOutcome.Plan)
    }

    /** "kannst du …?" asks for it to be done; "kann ich …?" asks whether one may (#522). */
    @Test
    fun aRequestPutAsAQuestionIsCarriedOut() {
        val model = """{"action":"delete","source":"Download","extensions":["pdf"]}"""
        fun action(text: String) = (CommandNetPlan.guarded(text, model, folders, now) { 1 } as? NetOutcome.Plan)?.plan?.action
        for (text in listOf(
            "Kannst du die PDFs in Download löschen?", "could you please delete the PDFs in Download?",
            "Die PDFs in Download brauch ich nicht mehr"
        )) assertEquals(text, "delete", action(text))
        for (text in listOf(
            "Kann ich die PDFs in Download löschen?", "Kannst du mir sagen, ob ich die PDFs in Download löschen kann?",
            "Welche PDFs in Download brauch ich nicht mehr?"
        )) assertNotEquals(text, "delete", action(text))
    }

    /**
     * The net takes an unknown word for part of a file's name and asks back when no file has it. A word that only stresses,
     * or slang for a file, is then left out; any other unknown word is still asked about (#522).
     */
    @Test
    fun aFillerWordIsLeftOutWhenNoFileHasIt() {
        fun model(action: String, group: String = "") =
            """{"action":"$action","source":"Download","destination":"${if (action == "organize") "" else "Documents"}","name_contains":"","content_contains":"","group_by":"$group"}"""
        // no file is called like one of [words]; the plan carries their stems ("monst")
        fun without(vararg words: String): (CommandPlan) -> Int = { p ->
            if ((p.nameTerms + p.textTerms).any { term -> words.any { it.startsWith(term) } }) 0 else 3
        }
        fun read(text: String, action: String, group: String = "", count: (CommandPlan) -> Int) =
            CommandNetPlan.guarded(text, model(action, group), folders, now, count)

        assertTrue(read("move the finished PDFs from Download to Documents", "move", count = without("finished")) is NetOutcome.Ask)
        for (text in listOf("move the monster PDFs from Download to Documents", "die PDF-Klopper aus Download nach Documents verschieben")) {
            val plan = (read(text, "move", count = without("monster", "klopper")) as? NetOutcome.Plan)?.plan
            assertEquals(text, "move", plan?.action)
            assertEquals(text, listOf("pdf"), plan?.extensions)
            assertEquals(text, emptyList<String>(), plan?.textTerms)
        }
        // the exception stays when "everything" goes
        val rest = read("move everything except PDFs from Download to Documents", "move", count = without("everything"))
        assertEquals(listOf("pdf"), (rest as? NetOutcome.Plan)?.plan?.excludeExtensions)
        for (text in listOf("Bring Ordnung in den Ordner Download", "Tidy up the Download folder")) {
            val plan = (read(text, "organize", "type", without("bring", "up")) as? NetOutcome.Plan)?.plan
            assertEquals(text, "organize" to "Download", plan?.action to plan?.source)
        }
        // a thank-you is no reason to ask, also when every file is meant
        val all = read("move all files from Download to Documents obviously", "move", count = without("obviously"))
        assertEquals("Download", (all as? NetOutcome.Plan)?.plan?.source)
        // a name spelt out stays, also when no file has it: never every file instead
        for (text in listOf(
            "move the file named Bring from Download to Documents", "move \"Up\" from Download to Documents",
            "verschiebe die Datei namens Klopper aus Download nach Documents", "move _Bring from Download to Documents",
            "move \"A, Bring\" from Download to Documents", "move 'Bring' from Download to Documents",
            // no name spelt out, but without the word every file would go
            "move the Klopper from Download to Documents"
        )) assertTrue(text, read(text, "move", count = without("bring", "up", "klopper")) is NetOutcome.Ask)
        // a file is called that: then it is the file meant
        val named = read("move the monster PDFs from Download to Documents", "move") { 3 }
        assertEquals(listOf("monst"), (named as? NetOutcome.Plan)?.plan?.textTerms)
        // a folder with the filler in its name keeps it: only the word in front of "PDFs" goes. The same command with
        // another unknown word asks, so the plan comes from the second reading.
        val tree = listOf("Notes", "Notes Monster", "Documents")
        fun notes(word: String) = CommandNetPlan.guarded("move the $word PDFs from Notes Monster to Documents",
            """{"action":"move","source":"Notes Monster","destination":"Documents","name_contains":"","content_contains":"","group_by":""}""",
            tree, now, without("monster", "finished"))
        assertTrue(notes("finished") is NetOutcome.Ask)
        assertEquals("Notes Monster", (notes("monster") as? NetOutcome.Plan)?.plan?.source)
        // Tuned counts no files, so it keeps asking
        assertTrue(CommandNetPlan.tuned("move the monster PDFs from Download to Documents",
            """{"action":"move","source":"Download","destination":"Documents"}""", folders, now) is NetOutcome.Ask)
        // the exception stays: only the word behind it goes
        val spared = read("move the mp3 files from Download to Documents, except the podcasts obviously", "move") { p ->
            10 - 4 * p.excludeTerms.count { it.startsWith("podcast") }
        }
        assertEquals(listOf("podcast"), (spared as? NetOutcome.Plan)?.plan?.excludeTerms)

        // "loose" is only what lies in the folder itself: tidying up takes that anyway, a move would take the subfolders too
        val tidy = read("sort the loose files in Download by type", "organize", "type", without("loose"))
        assertEquals("organize", (tidy as? NetOutcome.Plan)?.plan?.action)
        assertTrue(read("move the loose PDFs from Download to Documents", "move", count = without("loose")) is NetOutcome.Ask)
    }

    /** A model that reads "Pack … nach …" as deleting still names the target; the whole name counts, not its first word. */
    @Test
    fun aMisreadMoveKeepsTheWholeNameOfItsNewFolder() {
        val outcome = CommandNetPlan.guarded("Pack alle Dateien älter als 6 Monate aus Documents nach Old Stuff",
            """{"action":"delete","source":"Documents","destination":"Old Stuff","name_contains":"","content_contains":"","group_by":""}""",
            folders + "Old", now) { 3 }
        val plan = (outcome as NetOutcome.Plan).plan
        assertEquals("move", plan.action)
        assertEquals("Old Stuff", plan.destination)
    }

    /** "to the application documents" describes a folder that should be there; none is called that, so it is asked for. */
    @Test
    fun aDescribedTargetIsAskedFor() {
        fun read(text: String, target: String) = CommandNetPlan.guarded(text,
            """{"action":"move","source":"Download","destination":"$target","name_contains":"","content_contains":"","group_by":""}""",
            folders, now) { 3 }
        assertEquals(NetOutcome.Ask("unknown_folder", listOf("application documents")),
            read("move my Excel files from Download to the application documents", "application documents"))
        // the user's spelling decides, not the model's
        assertEquals(NetOutcome.Ask("unknown_folder", listOf("application documents")),
            read("move my Excel files from Download to the application documents", "Application Documents"))
        // a name of its own is a new folder, and so is one said to be a folder's
        for ((text, target) in listOf(
            "move my Excel files from Download to the summer photos folder" to "summer photos",
            "move my Excel files from Download to the Best of Italy" to "Best of Italy",
            "Verschiebe die Excel-Dateien aus Download nach Steuer 2026" to "Steuer 2026"
        )) assertEquals(text, target, (read(text, target) as? NetOutcome.Plan)?.plan?.destination)
    }

    /**
     * A target typed as a path is where the files go, whatever the model makes of it: "music/flac" shortened to "Music"
     * would put the right files into a folder nobody named.
     */
    @Test
    fun aTargetTypedAsAPathIsKeptOrAskedFor() {
        val tree = listOf("Archiv", "Archiv/Rechnungen", "Documents", "Documents/Bank", "Documents/Rechnungen", "Download",
            "Music", "Music/Nova Kern", "Pictures")
        fun read(text: String, source: String, target: String, action: String = "copy") = CommandNetPlan.guarded(text,
            """{"action":"$action","source":"$source","destination":"$target","name_contains":"","content_contains":"","group_by":""}""",
            tree, now) { 3 }
        for ((text, model, expected) in listOf(
            Triple("die flac tracks von nova kern nach music/flac kopieren", "Music", "Music/flac"),
            Triple("die flac tracks von nova kern nach music/flac kopieren", "music/flac", "Music/flac"),
            Triple("copy the flac tracks of nova kern to Musik/flac", "Musik/flac", "Music/flac"),
            Triple("die flac tracks von nova kern nach dokumente/bank kopieren", "Documents", "Documents/Bank"),
            Triple("copy the flac tracks of nova kern into bank/2026", "Bank", "Documents/Bank/2026"),
            Triple("copy the flac tracks of nova kern to /sdcard/Backup/Nova, please", "Backup", "Backup/Nova"),
            Triple("kopiere die flac tracks von nova kern nach Dokumente/Lieder 2026", "Dokumente/Lieder 2026", "Documents/Lieder 2026"),
            Triple("kopiere die flac tracks von nova kern nach \"Musik/Meine Besten\"", "Musik", "Music/Meine Besten")
        )) assertEquals(text, expected, (read(text, "Nova Kern", model) as? NetOutcome.Plan)?.plan?.destination)
        for ((text, model) in listOf(
            // the model dropped a word of the name: which part is the folder's name is the user's to say
            "kopiere die flac tracks von nova kern nach Dokumente/Lieder Sommer" to "Dokumente",
            // two folders of that name, a slip in the folder above, and two targets
            "kopiere die flac tracks von nova kern nach rechnungen/2026" to "Archiv/Rechnungen",
            "kopiere die flac tracks von nova kern nach Documentt/2026" to "Documents",
            "copy the flac tracks of nova kern to Music/A and to Music/B" to "Music/A"
        )) assertTrue(text, read(text, "Nova Kern", model) is NetOutcome.Ask)
        // a path that is the source, or no path at all, changes nothing
        assertEquals("Documents", (read("move the pdfs from Archiv/Rechnungen to Documents", "Archiv/Rechnungen", "Documents", "move")
            as? NetOutcome.Plan)?.plan?.destination)
    }

    /** Who asks for a new folder never gets the files put into one that is there, or a new one somewhere else. */
    @Test
    fun aNewFolderThatLostItsNameOrPlaceIsAskedFor() {
        val tree = listOf("Documents", "Documents/Gehalt", "Documents/Steuer 2025", "Download", "Music")
        fun read(text: String, target: String, source: String = "Download") = CommandNetPlan.guarded(text,
            """{"action":"copy","source":"$source","destination":"$target","name_contains":"","content_contains":"","group_by":""}""",
            tree, now) { 3 }
        val under = "kopier die pdfs aus downloads in einen neuen ordner unter documents, nenn ihn Scans"
        for ((text, target) in listOf(
            under to "Documents", under to "Scans",
            "copy the pdfs from downloads into a new folder inside Documents and call it Scans" to "Documents",
            "copy the pdfs from downloads into a new subfolder of Documents" to "Documents",
            "kopier die pdfs aus downloads in nen Unterordner 2026 im Gehalt Ordner" to "Documents/Gehalt"
        )) assertTrue("$text -> $target", read(text, target) !is NetOutcome.Plan || (read(text, target) as NetOutcome.Plan).plan.action == "show")
        for ((text, target) in listOf(
            "copy the pdfs from Download to a new folder Scans" to "Scans",
            "copy the pdfs from Download into a new folder Documents/Scans" to "Documents/Scans",
            "copy the pdfs from Download into a new Music/Downloaded folder" to "Music/Downloaded",
            // it is there by now, and it is the one the user named
            "kopiere die PDFs aus Download in den neuen Ordner Steuer 2025" to "Documents/Steuer 2025"
        )) assertEquals(text, target, (read(text, target) as? NetOutcome.Plan)?.plan?.destination)
        // the source is the new one: nothing to make
        assertEquals("Documents", (read("copy the pdfs from the new folder Music to Documents", "Documents", "Music") as? NetOutcome.Plan)?.plan?.destination)
    }

    /** A slip in a folder's name, or the folder said with the one it lies in, is put right when the net is stuck (#522). */
    @Test
    fun aMisspeltFolderIsFound() {
        fun model(source: String) =
            """{"action":"move","source":"$source","destination":"Documents","name_contains":"","content_contains":"","group_by":""}"""
        val tree = listOf("Download", "Download/Uni", "Download/Uni/Semester3", "Documents", "Pictures", "Pictures/Screenshots")
        // no file is called like a word the net takes for a name
        fun read(text: String, source: String) =
            CommandNetPlan.guarded(text, model(source), tree, now) { p -> if ((p.nameTerms + p.textTerms).isEmpty()) 3 else 0 }
        for ((text, typed, folder) in listOf(
            Triple("move the PDFs from my downlaods to Documents", "downlaods", "Download"),
            Triple("verschiebe die PDFs aus den screnshots nach Documents", "screnshots", "Pictures/Screenshots"),
            Triple("move the PDFs from uni semester 3 to Documents", "uni semester 3", "Download/Uni/Semester3"),
            Triple("move the PDFs from Download/Uni/Semester3 to Documents", "Download/Uni/Semester3", "Download/Uni/Semester3")
        )) assertEquals(text, folder, (read(text, typed) as? NetOutcome.Plan)?.plan?.source)
        // another word, or more than one slip, is still asked about
        for ((text, typed) in listOf(
            "move the PDFs from my Dachboden to Documents" to "Dachboden", "move the PDFs from my donwlaods to Documents" to "donwlaods",
            // a file's name is no folder
            "move downlaods_2024.pdf to Documents" to "", "move the PDFs named downlaods in Download to Documents" to "Download"
        )) assertTrue(text, read(text, typed) is NetOutcome.Ask)
        // two folders of that name: the net would take the nearer one, so the question stays
        assertTrue(CommandNetPlan.guarded("move the PDFs from uni semester 3 to Documents", model("uni semester 3"),
            tree + "Documents/Semester3", now) { p -> if ((p.nameTerms + p.textTerms).isEmpty()) 3 else 0 } is NetOutcome.Ask)
    }

    /** "aber nix von Telekom" spares the Telekom files or asks; they are never the ones that go (#522). */
    @Test
    fun nothingFromSomebodySparesTheirFiles() {
        val model = """{"action":"delete","source":"Download","destination":"","name_contains":"Telekom","content_contains":"","group_by":""}"""
        for (text in listOf(
            "Lösche alle PDFs in Download, aber nix von Telekom", "Lösche alle PDFs in Download aber nichts von Telekom",
            "delete all PDFs in Download but nothing from Telekom", "Lösche alle PDFs in Download, aber nix mit Telekom",
            "delete all PDFs in Download but none with Telekom in the name",
            "Lösche alle PDFs in Download, aber nichts, was von Telekom ist", "Lösche alle PDFs in Download, aber nichts in Telekom",
            "delete all PDFs in Download but nothing which is from Telekom"
        )) {
            val outcome = CommandNetPlan.guarded(text, model, folders, now) { p -> 10 - 4 * p.excludeTerms.size - 6 * p.nameTerms.size }
            assertTrue("$text: $outcome", outcome is NetOutcome.Ask ||
                (outcome as NetOutcome.Plan).plan.let { it.excludeTerms.any { t -> t.startsWith("telekom") } && it.nameTerms.isEmpty() })
        }
    }

    /** "Nothing" may be a folder, or part of a name in quotes; as a word of the command it still makes the app ask. */
    @Test
    fun aFolderCalledNothingIsNoNegation() {
        fun read(text: String) = CommandNetPlan.guarded(text,
            """{"action":"move","source":"Nothing","destination":"Documents","name_contains":"","content_contains":"","group_by":""}""",
            listOf("Nothing", "Documents"), now) { 3 }
        assertEquals("Nothing", (read("move the PDFs from Nothing to Documents") as? NetOutcome.Plan)?.plan?.source)
        assertTrue(read("move the PDFs from Nothing to Documents, but nothing with Telekom") is NetOutcome.Ask)
    }

    /** Going on without a word is offered, never done, and not when the word may be what matters (#522). */
    @Test
    fun goingOnWithoutAWordIsOfferedOnlyWhereItIsHarmless() {
        fun ask(text: String, action: String, name: String = "", files: (CommandPlan) -> Int = { p ->
            if ((p.nameTerms + p.textTerms).any { !it.startsWith("podcast") }) 0 else if (p.nameTerms.isEmpty() && p.extensions.isEmpty()) 5 else 2
        }) = CommandNetPlan.guarded(text,
            """{"action":"$action","source":"Download","destination":"${if (action == "delete") "" else "Documents"}","name_contains":"$name","content_contains":"","group_by":""}""",
            folders, now, files) as NetOutcome.Ask

        val offered = ask("lösch die podcast folgen in Download", "delete", "podcast")
        assertEquals(listOf("folgen"), offered.without?.leftOut)
        assertEquals("delete" to listOf("podcast"), offered.without?.plan?.let { it.action to it.nameTerms })

        for ((text, action) in listOf(
            // whose files go, which way a time points, a name spelt out, an exception
            "lösch die podcast mp3 von Vodafone in Download" to "delete",
            "lösch die podcast mp3 von der Telekom in Download" to "delete",
            "lösch die podcast mp3 der Telekom in Download" to "delete",
            "delete the podcast mp3 from my Vodafone in Download" to "delete",
            "delete Vodafone's podcast mp3 in Download" to "delete",
            "delete the podcast mp3 in Download named Vodafone" to "delete",
            "lösch die podcast folgen in Download, aber behalte die neuen" to "delete",
            // the check refuses this delete, so the button would lead nowhere
            "delete the podcast folgen in Download, except" to "delete",
            // nothing else narrows the command
            "move the thingies from Download to Documents" to "move"
        )) assertNull(text, ask(text, action, if ("podcast" in text) "podcast" else "").without)
        // no file is left without it either
        assertNull(ask("lösch die podcast folgen in Download", "delete", "podcast") { 0 }.without)
        // the folder holds nothing but podcasts: without the word every file would go
        val onlyPodcasts = { p: CommandPlan -> if ((p.nameTerms + p.textTerms).any { !it.startsWith("podcast") }) 0 else 2 }
        assertNull(ask("lösch die podcast folgen in Download", "delete", "podcast", onlyPodcasts).without)
        // a move can be undone and loses nothing
        assertEquals(listOf("folgen"),
            ask("verschiebe die podcast folgen aus Download nach Documents", "move", "podcast", onlyPodcasts).without?.leftOut)
    }

    /** What the question recommends must work, in the whole path up to the files. */
    @Test
    fun exceptSparesTheFileOrAsks() {
        val root = tmp.newFolder("except")
        val download = File(root, "Download").apply { mkdirs() }
        listOf("Lebenslauf.pdf", "Handbuch.pdf", "Rechnung.pdf", "foto.jpg").forEach { File(download, it).writeText(it) }
        val model = """{"action":"delete","source":"Download","content_contains":"Lebenslauf"}"""
        fun decide(text: String) =
            CommandNetPlan.guarded(text, model, listOf("Download"), now, CommandNetCount(root, text)::count)
        for (text in listOf(
            "Lösche alle PDFs in Download außer Lebenslauf", "Delete all PDFs in Download except Lebenslauf"
        )) {
            val plan = (decide(text) as NetOutcome.Plan).plan
            val ready = CommandCheck.check(text, plan, null, root) as CommandCheck.Outcome.Ready
            assertEquals(text, listOf("Handbuch.pdf", "Rechnung.pdf"),
                CommandFiles.collect(ready.plan, ready.source).map { it.name }.sorted())
        }
        // Read only up to the comma or the preposition: the rest must never become what is deleted.
        for (text in listOf(
            "Lösche alles in Download außer Fotos, PDFs", "Delete everything in Download except photos, PDFs",
            "Lösche alle PDFs in Download außer Rechnungen von Vodafone", "Lösche alles in Download außer PDFs, Videos",
            "Lösche alles in Download außer Fotos; Lebenslauf", "Delete all PDFs in Download except Rechnung with Vodafone",
            "Lösche alles in Download außer Fotos sowie PDFs"
        )) {
            assertTrue(text, decide(text) is NetOutcome.Ask)
        }
        // No file is called that: the one meant would go with the others.
        assertEquals(NetOutcome.Ask("no_reading", listOf("Zeugnis")), decide("Lösche alle PDFs in Download außer Zeugnis"))
        // Without a read exception, or with a second negation, a delete is still refused.
        val bare = CommandPlan("delete", "Download", extensions = listOf("pdf"))
        val spared = bare.copy(excludeTerms = listOf("lebenslauf"))
        for ((text, plan) in listOf(
            "Lösche alle PDFs in Download außer Lebenslauf" to bare,
            "Lösche die PDFs in Download nicht, außer Lebenslauf" to spared
        )) {
            assertTrue(text, CommandCheck.check(text, plan, null, root) is CommandCheck.Outcome.Refused)
        }
    }

    /** Nothing from Vodafone is there: then no other invoice may go either. */
    @Test
    fun aDeleteNeverLeavesOutAWord() {
        val text = "Lösche alle Rechnungen von Vodafone in Download"
        val outcome = CommandNetPlan.guarded(text, """{"action":"delete","source":"Download","name_contains":"Rechnung"}""", folders, now) {
            if (it.nameTerms.any { term -> term.startsWith("vodafon") }) 0 else 4
        }
        assertEquals(NetOutcome.Ask("no_reading", listOf("Vodafone")), outcome)
    }

    @Test
    fun aNewFolderKeepsItsWholeName() {
        val tree = folders + "Documents/Steuer" + "Documents/Steuer 2025" + "Download/Uni"
        fun plan(text: String, destination: String) = (CommandNetPlan.guarded(
            text, """{"action":"move","source":"Download","destination":"$destination","kinds":["image"]}""", tree, now
        ) { 3 } as NetOutcome.Plan).plan
        for ((text, name) in listOf(
            "Verschiebe alle Bilder aus Download nach Steuer 2026" to "Steuer 2026",
            "Verschiebe alle Bilder aus Download in den Ordner Steuer 2026" to "Steuer 2026",
            "Move all pictures from Download to Urlaub Italien" to "Urlaub Italien",
            "Verschiebe alle Bilder aus Download nach Backup/Uni" to "Backup/Uni"
        )) {
            val plan = plan(text, name)
            assertEquals(text, name, plan.destination)
            // No part of the name is left over as a filter.
            assertEquals(text, listOf("", ""), listOf(plan.dateFrom, plan.dateTo))
            assertEquals(text, emptyList<String>(), plan.nameTerms + plan.textTerms)
        }
        assertEquals("Documents/Steuer", plan("Verschiebe alle Bilder aus Download nach Steuer", "Steuer").destination)
        assertEquals("Documents/Steuer 2025", plan("Verschiebe alle Bilder aus Download nach Steuer 2025", "Steuer 2025").destination)
    }

    @Test
    fun theLastMonthIsThirtyDaysAndLastMonthTheCalendarMonth() {
        fun dates(text: String, tree: List<String> = folders) = (CommandNetPlan.guarded(
            text, """{"action":"copy","source":"Download","destination":"Documents"}""", tree, now
        ) { 3 } as NetOutcome.Plan).plan.let { it.dateFrom to it.dateTo }
        assertEquals("2026-10-16" to "", dates("copy the PDFs in Download from the last month into Documents"))
        assertEquals("2026-11-08" to "", dates("copy the PDFs in Download from The Past Week into Documents"))
        assertEquals("2026-10-01" to "2026-11-01", dates("copy the PDFs in Download from last month into Documents"))
        // another date in the command still counts
        assertEquals("2026-10-16" to "2026-11-01",
            dates("copy the PDFs in Download from the last month before 2026-11-01 into Documents"))
        // a week of a named month is a date, not a span up to now
        assertNotEquals("2026-11-08" to "", dates("copy the PDFs in Download from the last week of October into Documents"))
        // a folder of that name is no time
        val named = folders + "The Last Month"
        assertEquals("" to "", dates("copy the PDFs in The Last Month into Documents", named))
        // ... and takes the time from no command that does not name it
        assertEquals("2026-11-08" to "", dates("copy the PDFs in The Last Month from the past week into Documents", named))
        assertEquals("2026-10-16" to "",
            dates("copy the PDFs in Download from the last month into Documents", folders + "Download/The Past Week"))
    }

    /** "this year's PDFs", with or without the apostrophe, are not the PDFs of every year (#522). */
    @Test
    fun aPossessiveTimeIsATime() {
        fun dates(text: String, tree: List<String> = folders) = (CommandNetPlan.guarded(
            text, """{"action":"copy","source":"Download","destination":"Documents"}""", tree, now
        ) { 3 } as NetOutcome.Plan).plan.let { it.dateFrom to it.dateTo }
        for ((typed, plain) in listOf(
            "this year's" to "this year", "this years" to "this year", "This Year’s" to "this year",
            "last month's" to "last month", "last weeks" to "last week", "yesterday's" to "yesterday", "today's" to "today"
        )) {
            val meant = dates("copy the PDFs in Download from $plain into Documents")
            assertNotEquals(plain, "" to "", meant)
            assertEquals(typed, meant, dates("copy $typed PDFs from Download into Documents"))
        }
        val year = dates("copy the PDFs in Download from this year into Documents")
        assertEquals(year, dates("copy the PDFs in Download since the beginning of the year into Documents"))
        assertEquals(year, dates("kopiere die PDFs in Download seit Jahresanfang nach Documents"))
        assertEquals("" to "", dates("kopiere die Datei \"Seit Jahresanfang\" aus Download nach Documents"))
        // a folder of that name is no time, and neither is a file's name spelt out
        assertEquals("" to "", dates("copy the PDFs in This Years into Documents", folders + "This Years"))
        for (name in listOf("named This Year's Budget", "'This Year's Budget'", "\"Plan; This Year's Budget\"")) {
            assertEquals(name, "" to "", dates("copy the file $name from Download into Documents"))
        }
        // ... but a name before it does not hide a time
        assertEquals("2026-10-16" to "", dates("copy PDFs named Budget in Download from the last month into Documents"))
    }

    @Test
    fun anAnswerThatIsNoJsonIsNone() {
        assertNull(CommandNetPlan.raw("{not json"))
        val outcome = CommandNetPlan.tuned("Zeig mir die Fotos", "{not json", folders, now)
        assertEquals("none", (outcome as NetOutcome.Plan).plan.action)
    }

    @Test
    fun guardedIsTheDefaultAndTodayOnlyADebugPick() {
        // release: always Guarded; debug: DebugAiActivity may override it
        assertEquals(CommandDesign.Guarded, CommandDesign.select(pick = null, showKr = false))
        assertEquals(CommandDesign.Today, CommandDesign.select(pick = "today", showKr = false))
        assertEquals(CommandDesign.Tuned, CommandDesign.select(pick = "tuned", showKr = false))
        assertEquals(CommandDesign.KR, CommandDesign.select(pick = null, showKr = true))
        assertNull(CommandDesign.Today.decide("x", "{}", folders, now) { 0 })
        assertEquals(42_485_408L, CommandDesign.Tuned.adapter.size)
    }

    /** Real model answers from the emulator run: a delete without a filter in the raw plan gets "apk" from the words. */
    @Test
    fun deleteCommandsSelectExactlyWhatWasSaid() {
        val root = tmp.newFolder("phone")
        val download = File(root, "Download").apply { mkdirs() }
        listOf("spiel.apk", "app2.apk", "handbuch.pdf", "foto.jpg", "film.mp4", "klein.mp4", "text.txt")
            .forEach { File(download, it).writeText(it) }
        fun decide(text: String, answer: String) =
            (CommandNetPlan.guarded(text, answer, listOf("Download"), now, CommandNetCount(root, text)::count) as NetOutcome.Plan).plan
        fun files(plan: CommandPlan) = CommandFiles.collect(plan, download).map { it.name }.sorted()
        val apks = decide("Löschen alle APKs in Download", """{"action":"delete","source":"Download"}""")
        assertEquals(listOf("apk"), apks.extensions)
        assertEquals(listOf("app2.apk", "spiel.apk"), files(apks))
        val english = decide("Delete the APK files in Download", """{"action":"delete","source":"Download","name_contains":"APK"}""")
        assertEquals(listOf("app2.apk", "spiel.apk"), files(english))
        val all = decide("Löschen alles im Download Ordner", """{"action":"delete","source":"Download"}""")
        assertEquals(7, files(all).size)
        // a whole top-level folder without a filter: the second confirmation, as before
        assertTrue(CommandCheck.needsSecondConfirm(all, download, root, 7))
        assertTrue(!CommandCheck.needsSecondConfirm(apks, download, root, 2))
    }

    @Test
    fun filterWordsAreShownAsTyped() {
        val text = "Lösch die Steuererklärung vom Straßenfest, die Rechnug und den Vertrag, nicht den alten Vertrag"
        assertEquals("Steuererklärung", CommandNetPlan.typed(text, CommandNet.stem("steuererklärung")))
        assertEquals("Straßenfest", CommandNetPlan.typed(text, CommandNet.stem("straßenfest")))
        assertEquals("Rechnug", CommandNetPlan.typed(text, CommandNet.stem("rechnug")))   // a typo stays the user's word
        assertEquals("Vertrag", CommandNetPlan.typed(text, CommandNet.stem("vertrag")))   // twice: the first
        // a compound: the part that is the word, never the whole compound (that would read narrower than the filter)
        assertEquals("Bewerbung", CommandNetPlan.typed("zeig die Bewerbungsfotos", "bewerbung"))
        assertEquals("Rechnung", CommandNetPlan.typed("lösch die Handyrechnung", CommandNet.stem("rechnung")))
        assertEquals("Rechnungen", CommandNetPlan.typed("zeig alle Stromrechnungen", CommandNet.stem("rechnungen")))
        assertEquals("Rechnung", CommandNetPlan.typed("die Rechnung und noch eine Rechnung", "rechnung"))   // exact, twice
        assertEquals("xyz", CommandNetPlan.typed(text, "xyz"))
    }

    /** Three text words, one file: read and folded once; the budget is charged once per file, as in the count. */
    @Test
    fun aFileIsReadOnceForAllItsWords() {
        val dir = tmp.newFolder("text")
        File(dir, "a.txt").writeText("Steuer Versicherung Telekom")
        val plan = CommandPlan("show", "", textTerms = listOf("steur", "versicherung", "telekom"))
        val before = CommandFiles.textReads.get()
        assertEquals(listOf("a.txt"), CommandFiles.collect(plan, dir).map { it.name })
        assertEquals(1, CommandFiles.textReads.get() - before)
    }

    /** 4 x 18 MB of text with three words: within the 200 MB budget per file, over it if charged per word. */
    @Test
    fun previewAndCountAgreeOnTheTextBudget() {
        val dir = tmp.newFolder("budget")
        val body = ("Steuer Versicherung Telekom " + "x".repeat(1000) + "\n").repeat(18_000).toByteArray()
        repeat(4) { File(dir, "n$it.txt").writeBytes(body) }
        val plan = CommandPlan("delete", dir.path, textTerms = listOf("steur", "versicherung", "telekom"))
        assertEquals(4, CommandFiles.collect(plan, dir).size)
        assertEquals(4, CommandNetCount(dir.parentFile!!, "").count(plan))
    }

    @Test
    fun notFoundOnlyForAnAddOn() {
        val adapter = CommandDesign.Tuned.adapter
        assertTrue(CommandModel.failed(adapter, 404).notFound)
        // the model keeps today's error text, whatever the server answers
        assertTrue(!CommandModel.failed(CommandModel.parts(CommandDesign.Today).single(), 404).notFound)
        assertTrue(!CommandModel.failed(adapter, 500).notFound)
    }

    @Test
    fun limitChipNamesTheSort() {
        assertEquals(me.zhanghai.android.files.R.plurals.ai_filter_limit_oldest, CommandSheetFragment.limitPlurals("oldest"))
        assertEquals(me.zhanghai.android.files.R.plurals.ai_filter_limit_smallest, CommandSheetFragment.limitPlurals("smallest"))
        assertEquals(me.zhanghai.android.files.R.plurals.ai_filter_limit_size, CommandSheetFragment.limitPlurals("size"))
        assertEquals(me.zhanghai.android.files.R.plurals.ai_filter_limit_newest, CommandSheetFragment.limitPlurals("newest"))
        assertEquals(me.zhanghai.android.files.R.plurals.ai_filter_limit_newest, CommandSheetFragment.limitPlurals(""))
        // and the words say it, in both languages
        val res = File(System.getProperty("user.dir")!!).let { if (File(it, "src").isDirectory) it else File(it, "app") }
        for ((dir, words) in listOf("values" to listOf("largest", "oldest", "smallest", "newest"),
                "values-de" to listOf("größte", "älteste", "kleinste", "neueste"))) {
            val xml = File(res, "src/main/res/$dir/ai_strings.xml").readText()
            for ((sort, word) in listOf("size", "oldest", "smallest", "newest").zip(words)) {
                val name = if (sort == "size") "size" else sort
                val block = Regex("<plurals name=\"ai_filter_limit_$name\">(.*?)</plurals>", RegexOption.DOT_MATCHES_ALL)
                    .find(xml)!!.groupValues[1]
                assertTrue("$dir $sort: $block", block.contains(word))
            }
        }
    }

    @Test
    fun goldenCounterReadsTextLikeTheApp() {
        assertEquals(CommandFiles.TEXT_EXTENSIONS, CommandNetGolden.LabPhone.TEXT_EXTENSIONS)
    }

    /** A show whose four words find nothing together: rules2 counts every subset (15), the folders are read once. */
    @Test
    fun eachFolderIsListedOncePerDecision() {
        val root = tmp.newFolder("root")
        File(root, "Download").mkdirs()
        File(root, "Documents/Arbeit").mkdirs()
        File(root, "Download/telekom_rechnung.pdf").writeText("x")
        File(root, "Documents/Arbeit/vertrag.txt").writeText("steuer")
        val counter = CommandNetCount(root, "zeig mir telekom rechnung vertrag steuer")
        val outcome = CommandNetPlan.guarded("zeig mir telekom rechnung vertrag steuer", """{"action":"show"}""",
            listOf("Download", "Documents", "Documents/Arbeit"), now, counter::count)
        assertTrue(outcome.toString(), outcome is NetOutcome.Plan)
        assertEquals("root, Download, Documents, Documents/Arbeit: each read once", 4, counter.listings)
        // a change reads its one folder once
        val change = CommandNetCount(root, "verschieb die telekom rechnung vertrag aus download nach documents")
        CommandNetPlan.guarded("verschieb die telekom rechnung vertrag aus download nach documents",
            """{"action":"move","source":"Download","destination":"Documents"}""", listOf("Download", "Documents"), now,
            change::count)
        assertEquals(1, change.listings)
    }

    @Test
    fun aSubsetSearchOver50000FilesIsQuick() {
        val root = tmp.newFolder("big")
        for (d in 0 until 50) {
            val dir = File(root, "Ordner$d").apply { mkdirs() }
            for (f in 0 until 1000) File(dir, "datei_${d}_$f.txt").createNewFile()
        }
        val text = "zeig mir telekom rechnung vertrag steuer versicherung"
        val counter = CommandNetCount(root, text)
        val started = System.nanoTime()
        val outcome = CommandNetPlan.guarded(text, """{"action":"show"}""", (0 until 50).map { "Ordner$it" }, now, counter::count)
        val ms = (System.nanoTime() - started) / 1_000_000
        println("subset search over 50,000 files: $ms ms, ${counter.listings} listings, $outcome")
        assertEquals(51, counter.listings)
        assertTrue("took $ms ms", ms < 60_000)
    }

    @Test
    fun termsAreFoldedAndSortsWork() {
        val dir = tmp.newFolder("d")
        fun file(name: String, bytes: Int, time: Long) = File(dir, name).apply { writeBytes(ByteArray(bytes)); setLastModified(time) }
        file("München_Urlaub.jpg", 30, 3_000_000L)
        file("Muenchen_Plan.pdf", 10, 1_000_000L)
        file("Berlin.jpg", 20, 2_000_000L)
        fun names(plan: CommandPlan) = CommandFiles.collect(plan, dir).map { it.name }
        assertEquals(listOf("Muenchen_Plan.pdf", "München_Urlaub.jpg"),
            names(CommandPlan("show", "", nameTerms = listOf("munchen"), sort = "oldest")))
        assertEquals(listOf("Berlin.jpg"), names(CommandPlan("show", "", excludeTerms = listOf("munchen"))))
        assertEquals(listOf("Muenchen_Plan.pdf", "Berlin.jpg", "München_Urlaub.jpg"), names(CommandPlan("show", "", sort = "smallest")))
        // the net's stems are folded ("Steuer" -> "steur"); the file's text is folded the same way
        File(dir, "notiz.txt").apply { writeText("Steuer 2025 Belege"); setLastModified(4_000_000L) }
        assertEquals(listOf("notiz.txt"), names(CommandPlan("show", "", textTerms = listOf(CommandNet.stem("Steuer")))))

    }
}
