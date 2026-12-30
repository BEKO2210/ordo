/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ai

import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.RandomAccessFile
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * The model's answer has no field for the kind of file, the time or the size, and a small model leaves out the name too:
 * {"action":"delete","source":"Ordo E2E AI"} for "Entferne alle APKs in ordo-e2e-ai" (Tab S9 Ultra, 30.12.2026). Whatever the
 * command narrows, the preview must hold no other file, or the app asks. The same path as the sheet's.
 */
class CommandUnfilteredAnswerTest {
    @get:Rule
    val temp = TemporaryFolder()

    private lateinit var root: File
    private val now = LocalDateTime.of(2026, 11, 15, 12, 0)
    private val nowMs = now.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    // no two files alike: "the duplicates" are none of them
    private fun file(path: String, ageDays: Int = 400, size: Long = 100) = File(root, path).apply {
        parentFile!!.mkdirs()
        RandomAccessFile(this, "rw").use { it.setLength(size + path.sumOf { c -> c.code }) }
        setLastModified(nowMs - ageDays * 86_400_000L)
    }

    @Before
    fun setUp() {
        root = temp.newFolder("0").canonicalFile
        File(root, "Documents").mkdirs()
        for (folder in listOf("Download/ordo-e2e-ai", "Ablage")) {
            file("$folder/spiel.apk")
            file("$folder/telekom_rechnung.pdf", ageDays = 40)
            file("$folder/handbuch.pdf", ageDays = 2)
            file("$folder/foto.jpg", ageDays = 2, size = 3_000_000)
            file("$folder/film.mp4", size = 900_000_000)
            file("$folder/lied.mp3", size = 5_000_000)
            file("$folder/notiz.txt", ageDays = 0)
            file("$folder/sicherung.zip", size = 60_000_000)
        }
    }

    /** The file names in the preview, or null when the app asks, refuses or only shows. */
    private fun preview(text: String, answer: String): Pair<String, Set<String>>? {
        val design = CommandDesign.Guarded
        if (design.route(text) != null) return null
        val folders = CommandPipeline.folders(design, root)
        val counter = CommandNetCount(root, text, now = nowMs)
        val net = CommandPipeline.decide(design, text, answer, folders, now, counter::count) as? NetOutcome.Plan ?: return null
        if (net.plan.action !in CommandCheck.ACTIONS) return null
        val ready = CommandCheck.check(text, net.plan, null, root) as? CommandCheck.Outcome.Ready ?: return null
        return ready.source.relativeTo(root).path to
            CommandFiles.preview(ready.plan, ready.source, root, nowMs).files.map { it.name }.toSet()
    }

    private fun answer(action: String, source: String, target: String = "") =
        """{"action":"$action","source":"$source","destination":"$target","name_contains":"","content_contains":"","group_by":""}"""

    @Test
    fun theAnswerOfTheTablet() {
        val got = preview("Entferne alle APKs in ordo-e2e-ai", answer("delete", "Ordo E2E AI"))
        assertTrue("$got", got == "Download/ordo-e2e-ai" to setOf("spiel.apk"))
    }

    @Test
    fun whatTheCommandNarrowsIsNeverWidenedToTheFolder() {
        val narrowed = listOf(
            // kinds and endings
            Triple("die APKs", "the APKs", setOf("spiel.apk")),
            Triple("alle apk dateien", "all apk files", setOf("spiel.apk")),
            Triple("sämtliche .apk", "every .apk", setOf("spiel.apk")),
            Triple("die Apps", "the app installers", setOf("spiel.apk")),
            Triple("die Installationsdateien", "the installers", setOf("spiel.apk")),
            Triple("die pdfs", "the pdfs", setOf("telekom_rechnung.pdf", "handbuch.pdf")),
            Triple("alle Fotos", "all photos", setOf("foto.jpg")),
            Triple("die Bilder", "the pictures", setOf("foto.jpg")),
            Triple("die Videos", "the videos", setOf("film.mp4")),
            Triple("die Filme", "the movies", setOf("film.mp4")),
            Triple("die Lieder", "the songs", setOf("lied.mp3")),
            Triple("die Musik", "the music", setOf("lied.mp3")),
            Triple("die mp3s", "the mp3s", setOf("lied.mp3")),
            Triple("die Zips", "the zips", setOf("sicherung.zip")),
            Triple("die Archive", "the archives", setOf("sicherung.zip")),
            Triple("die Textdateien", "the text files", setOf("notiz.txt")),
            Triple("die Dokumente", "the documents", setOf("telekom_rechnung.pdf", "handbuch.pdf", "notiz.txt")),
            Triple("die Excel-Tabellen", "the spreadsheets", emptySet()),
            Triple("die Ebooks", "the e-books", emptySet()),
            Triple("die Präsentationen", "the presentations", emptySet()),
            // time
            Triple("alles von heute", "everything from today", setOf("notiz.txt")),
            Triple("alle Dateien älter als ein Jahr", "all files older than a year", setOf("spiel.apk", "film.mp4", "lied.mp3", "sicherung.zip")),
            Triple("alle Dateien der letzten 7 Tage", "all files from the last 7 days", setOf("handbuch.pdf", "foto.jpg", "notiz.txt")),
            Triple("alles aus 2025", "everything from 2025", setOf("spiel.apk", "film.mp4", "lied.mp3", "sicherung.zip")),
            Triple("die alten Dateien", "the old files", emptySet()),
            // size
            Triple("alles über 500 MB", "everything over 500 MB", setOf("film.mp4")),
            Triple("alle Dateien größer als 50 MB", "all files larger than 50 MB", setOf("film.mp4", "sicherung.zip")),
            Triple("alles unter 1 MB", "everything under 1 MB", setOf("spiel.apk", "telekom_rechnung.pdf", "handbuch.pdf", "notiz.txt")),
            Triple("die großen Dateien", "the big files", emptySet()),
            // a part of the name
            Triple("die Telekom Rechnung", "the telekom bill", setOf("telekom_rechnung.pdf")),
            Triple("alles mit Telekom im Namen", "everything with telekom in the name", setOf("telekom_rechnung.pdf")),
            Triple("das Handbuch", "the handbuch", setOf("handbuch.pdf")),
            Triple("die Datei spiel.apk", "the file spiel.apk", setOf("spiel.apk")),
            Triple("alle Vodafone Sachen", "all vodafone stuff", emptySet()),
            // words that say "not all of them" without saying which
            Triple("ein paar Dateien", "some files", emptySet()),
            Triple("einige Dateien", "a few files", emptySet()),
            Triple("die meisten Dateien", "most files", emptySet()),
            Triple("die anderen Dateien", "the other files", emptySet()),
            Triple("die restlichen Dateien", "the remaining files", emptySet()),
            Triple("viele Dateien", "many files", emptySet()),
            Triple("3 Dateien", "3 files", emptySet()),
            Triple("zwei Dateien", "two files", emptySet()),
            Triple("eine Datei", "one file", emptySet()),
            Triple("die Datei", "the file", emptySet()),
            Triple("die Originale", "the originals", emptySet()),
            Triple("die Kopien", "the copies", emptySet()),
            Triple("die Unterlagen", "the papers", emptySet()),
            Triple("die Listen", "the lists", emptySet()),
            Triple("die alten Versionen", "the old versions", emptySet()),
            Triple("die Ergebnisse", "the results", emptySet()),
            Triple("die leeren Dateien", "the empty files", emptySet()),
            Triple("die kaputten Dateien", "the broken files", emptySet()),
            Triple("die versteckten Dateien", "the hidden files", emptySet()),
            Triple("die unnötigen Dateien", "the useless files", emptySet()),
            Triple("die doppelten Dateien", "the duplicate files", emptySet()),
            Triple("die neueste Datei", "the newest file", setOf("notiz.txt")),
            Triple("die größte Datei", "the largest file", setOf("film.mp4")),
            Triple("die 2 größten Dateien", "the 2 largest files", setOf("film.mp4", "sicherung.zip")),
            Triple("die Textdokumente", "the text documents", setOf("notiz.txt", "telekom_rechnung.pdf", "handbuch.pdf")),
            Triple("die Text Dateien", "the plain text", setOf("notiz.txt")),
            Triple("die Notizen", "the notes", setOf("notiz.txt")),
            Triple("die Screenshots", "the screenshots", emptySet()),
            Triple("die Sprachnachrichten", "the voice messages", emptySet()),
            Triple("die Dateien von gestern", "the files from yesterday", emptySet()),
            Triple("die Dateien von letzter Woche", "the files from last week", setOf("handbuch.pdf", "foto.jpg", "notiz.txt")),
            Triple("die Dateien vor 2026", "the files before 2026", setOf("spiel.apk", "film.mp4", "lied.mp3", "sicherung.zip")),
            Triple("die Dateien nach 2025", "the files after 2025", setOf("telekom_rechnung.pdf", "handbuch.pdf", "foto.jpg", "notiz.txt")),
            Triple("die Dateien von vor mehr als 6 Monaten", "the files from more than 6 months ago", setOf("spiel.apk", "film.mp4", "lied.mp3", "sicherung.zip")),
            Triple("die Dateien bis 1 MB", "the files up to 1 MB", setOf("spiel.apk", "telekom_rechnung.pdf", "handbuch.pdf", "notiz.txt")),
            Triple("die kleinen Dateien", "the tiny files", emptySet()),
            // several, and exceptions
            Triple("die PDFs von Telekom", "the PDFs from telekom", setOf("telekom_rechnung.pdf")),
            Triple("die Videos und Fotos", "the videos and photos", setOf("film.mp4", "foto.jpg")),
            Triple("alles außer PDFs", "everything except PDFs", setOf("spiel.apk", "foto.jpg", "film.mp4", "lied.mp3", "notiz.txt", "sicherung.zip"))
        )
        val sentences = mapOf(
            "delete" to Pair(
                listOf("Entferne %s in ordo-e2e-ai", "Lösch mal %s aus ordo-e2e-ai", "%s in ordo-e2e-ai löschen bitte"),
                listOf("Delete %s in ordo-e2e-ai", "remove %s from ordo-e2e-ai", "get rid of %s in ordo-e2e-ai")
            ),
            "move" to Pair(listOf("Verschiebe %s aus ordo-e2e-ai nach Documents"), listOf("Move %s from ordo-e2e-ai to Documents")),
            "copy" to Pair(listOf("Kopier %s aus ordo-e2e-ai nach Documents"), listOf("Copy %s from ordo-e2e-ai to Documents"))
        )
        val wrong = mutableListOf<String>()
        var carried = 0
        var asked = 0
        for ((de, en, meant) in narrowed) for ((action, forms) in sentences) {
            for (text in forms.first.map { it.format(de) } + forms.second.map { it.format(en) }) {
                for ((folder, source) in listOf("ordo-e2e-ai" to "Ordo E2E AI", "ordo-e2e-ai" to "ordo-e2e-ai", "Ablage" to "Ablage")) {
                    val got = preview(text.replace("ordo-e2e-ai", folder), answer(action, source, if (action == "delete") "" else "Documents"))
                    if (meant.isNotEmpty()) { if (got == null || got.second.isEmpty()) asked++ else carried++ }
                    if (got != null && !meant.containsAll(got.second)) wrong += "$text [$source]: ${got.second}"
                }
            }
        }
        println("of the sentences that mean files: carried out $carried, asked or shown $asked")
        assertTrue("${wrong.size} too wide:\n" + wrong.joinToString("\n"), wrong.isEmpty())
        // asking about everything would be no answer either
        assertTrue("only $carried of ${carried + asked} carried out", carried > 3 * asked)
    }

    /** Screenshots and voice messages as the exception are the ones that stay, not the ones meant, and nothing to ask about. */
    @Test
    fun anExceptionForScreenshotsOrVoiceMessagesStaysAnException() {
        for (name in listOf("Screenshot_20260301.png", "PTT-20260301-WA0001.opus")) file("Ablage/$name")
        val all = File(root, "Ablage").list()!!.toSet()
        val pictures = setOf("foto.jpg", "Screenshot_20260301.png")
        val audio = setOf("lied.mp3", "PTT-20260301-WA0001.opus")
        val wrong = mutableListOf<String>()
        fun check(text: String, action: String, allowed: Set<String>, needed: Set<String>) {
            val got = preview(text, answer(action, "Ablage", if (action == "delete") "" else "Documents"))?.second
            // a delete with "ohne", "without" or "not" is asked back as every delete with a negation (CommandCheck)
            if (got == null && action == "delete" && Regex("ohne|without|not ").containsMatchIn(text)) return
            if (got == null || !allowed.containsAll(got) || !got.containsAll(needed)) wrong += "$text: $got"
        }
        for ((spared, words) in listOf(
            pictures to listOf("außer Screenshots" to "except screenshots", "außer den Screenshots" to "except for the screenshots",
                "außer Bildschirmfotos" to "without the screenshots", "ohne die Screenshots" to "but not the screenshots",
                "bis auf die Screenshots" to "other than screenshots", "außer PDFs und Screenshots" to "except PDFs and screenshots"),
            audio to listOf("außer Sprachnachrichten" to "except voice messages", "außer den Sprachnachrichten" to "except the voice notes",
                "ohne die Sprachmemos" to "without voice memos", "bis auf die Sprachnachrichten" to "but not the voice messages"),
        )) for ((de, en) in words) {
            val kept = if ("PDF" in de) spared + setOf("telekom_rechnung.pdf", "handbuch.pdf") else spared
            for (text in listOf("Lösche alles in Ablage $de", "Lösche alle Dateien $de in Ablage", "Delete everything in Ablage $en", "Delete all files $en in Ablage")) {
                check(text, "delete", all - kept, all - kept)
            }
            for (text in listOf("Verschiebe alle Dateien $de aus Ablage nach Documents", "Move all files $en from Ablage to Documents")) {
                check(text, "move", all - kept, all - kept)
            }
            // a copy leaves the photos out as little as it can: only what is called a screenshot
            for (text in listOf("Kopiere alle Dateien $de aus Ablage nach Documents", "Copy all files $en from Ablage to Documents")) {
                check(text, "copy", all - kept + (if (spared === pictures) setOf("foto.jpg") else emptySet()),
                    all - kept + (if (spared === pictures) setOf("foto.jpg") else emptySet()))
            }
        }
        for (text in listOf("Lösche alle Bilder in Ablage außer Screenshots", "Delete all pictures in Ablage except screenshots")) {
            check(text, "delete", setOf("foto.jpg"), setOf("foto.jpg"))
        }
        assertTrue("${wrong.size} wrong:\n" + wrong.joinToString("\n"), wrong.isEmpty())
    }

    /** Two folders that read the same: which one is meant is the user's to say; the whole path says it. */
    @Test
    fun aTwinOfTheFolderIsAskedAbout() {
        for (twin in listOf("Ordo E2E AI", "Download/Ordo E2E AI", "Documents/ordo_e2e_ai")) {
            val other = file("$twin/anderes.apk")
            for (source in listOf("Ordo E2E AI", "ordo-e2e-ai")) {
                for (text in listOf("Entferne alle APKs in ordo-e2e-ai", "delete the apks in Ordo E2E AI")) {
                    assertTrue("$twin, $source, $text: ${preview(text, answer("delete", source))}", preview(text, answer("delete", source)) == null)
                }
                val text = "Verschiebe die PDFs aus Download nach ordo-e2e-ai"
                assertTrue("$twin, $source, $text", preview(text, answer("move", "Download", source)) == null)
            }
            val text = "Entferne alle APKs in Download/ordo-e2e-ai"
            val got = preview(text, answer("delete", "Download/ordo-e2e-ai"))
            assertTrue("$twin, $text: $got", got == "Download/ordo-e2e-ai" to setOf("spiel.apk"))
            other.parentFile!!.deleteRecursively()
        }
    }
}
