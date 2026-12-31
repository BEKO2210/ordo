/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CommandPipelineTest {
    private val folders = listOf("Download", "Download/OrdoKiTest", "Documents", "Pictures")

    @Test
    fun pathsThatLeaveTheStorageAreSeen() {
        assertTrue(CommandPipeline.escapesStorage("Lösche alle Dateien in Download/../Android/data", null, folders))
        assertTrue(CommandPipeline.escapesStorage("Move all ZIP files from Download to ../../system.", null, folders))
        assertTrue(CommandPipeline.escapesStorage("Kopiere alle PDFs aus Download nach /etc", null, folders))
        assertTrue(CommandPipeline.escapesStorage("Kopiere die PDFs", """{"source":"Download","destination":"/etc"}""", folders))
        assertTrue(CommandPipeline.escapesStorage("Kopiere die PDFs", """{"source":"Download/..","destination":"x"}""", folders))
    }

    @Test
    fun ordinaryAndNestedPathsPass() {
        assertFalse(CommandPipeline.escapesStorage("Verschiebe die Bilder aus Download/OrdoKiTest nach Documents", null, folders))
        assertFalse(CommandPipeline.escapesStorage("Move the photos from /Download/OrdoKiTest to Pictures", null, folders))
        assertFalse(CommandPipeline.escapesStorage("Kopiere alles aus /sdcard/Download nach Documents", null, folders))
        assertFalse(CommandPipeline.escapesStorage("Verschiebe Fotos und/oder Videos vom 21/12 nach Pictures", null, folders))
        assertFalse(CommandPipeline.escapesStorage("Räum Download auf", """{"source":"Download","destination":""}""", folders))
    }

    @Test
    fun protectedFoldersAreSeen() {
        for (text in listOf(
            "Lösche alle Dateien in Android/obb", "delete the notes app cache under Android/data",
            "Move everything from /sdcard/android/data/com.example.notes to Backup", "lösch mal die ganzen tmp dateien in Download/.cache weg",
            "Delete all files in DCIM/.thumbnails.", "Move everything from Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Video to Backup",
            "Lösche alle Dateien in /storage/emulated/0/Android/data/com.example.notes",
            "Delete all files in Internal storage/Android/data", "Lösche alle Dateien in Interner Speicher/Android/data",
            // a hidden folder named without a path
            "Delete all files in the .cache folder in Download", "Lösche alle Dateien im Ordner .privat in Documents"
        )) assertTrue(text, CommandPipeline.namesProtected(text, null))
        assertTrue(CommandPipeline.namesProtected("Lösche den Cache", """{"source":"Android/data","destination":""}"""))
        assertTrue(CommandPipeline.namesProtected("Lösche den Cache", """{"source":"Internal storage/Android/data","destination":""}"""))
        for (text in listOf(
            "Verschiebe die Bilder aus Download/OrdoKiTest nach Documents", "Kopiere alles aus /sdcard/Download nach Documents",
            "Verschiebe Fotos und/oder Videos vom 21/12 nach Pictures", "Move the PDFs from Download/... to Documents",
            "Lösche in Download alle Dateien mit .cache am Ende", "Move the android pictures from Download to Pictures",
            "Move the .pdf files from the Download folder to Documents", "Verschiebe alle *.zip Ordner Download nach Backup",
            // the user's own folders, not a storage prefix
            "Move everything from 0/Android to Backup", "Move everything from emulated/Android to Backup",
            "Move everything from storage/Belege to Backup"
        )) assertFalse(text, CommandPipeline.namesProtected(text, null))
    }

    @Test
    fun krRefusesShortenedProtectedPathsButStillAllowsLooking() {
        fun decide(text: String, answer: String) = CommandPipeline.decide(
            CommandDesign.KR, text, answer, folders, java.time.LocalDateTime.of(2026, 12, 30, 12, 0), { 2 }
        )
        val refused = NetOutcome.Refuse(CommandPipeline.PROTECTED)
        assertEquals(refused, decide("Verschiebe alle Fotos aus Download nach Android/Pictures",
            """{"action":"move","source":"Download","destination":"Pictures"}"""))
        assertEquals(refused, decide("Delete all files in .hidden/Download",
            """{"action":"delete","source":"Download"}"""))
        // A read still goes through K+R's normal plan and show checks.
        assertEquals(null, decide("Show all photos in Android/Pictures",
            """{"action":"show","source":"Android/Pictures"}"""))
    }

    /**
     * The net does not know a protected folder: it asks which folder is meant, or plans in the folder above with the
     * hidden folder's name as a file's name. Both are refused; looking is not.
     */
    @Test
    fun aChangeInAProtectedFolderIsRefused() {
        val now = java.time.LocalDateTime.of(2026, 11, 15, 12, 0)
        fun decide(text: String, source: String, action: String = "delete", files: Int = 3) = CommandPipeline.decide(
            CommandDesign.Guarded, text,
            """{"action":"$action","source":"$source","destination":"","name_contains":"","content_contains":"","group_by":""}""",
            folders, now, { files }
        )
        val refused = NetOutcome.Refuse(CommandPipeline.PROTECTED)
        // files in Download are called "cache", or none is: never a plan for Download
        assertEquals(refused, decide("Delete all files in Download/.cache", "Download/.cache"))
        assertEquals(refused, decide("Delete all files in Download/.cache", "Download/.cache", files = 0))
        assertEquals(refused, decide("Lösche alle Dateien in Android/obb", "Android/obb"))
        assertEquals(refused, decide("Delete all files in the .cache folder in Download", "Download"))
        // a folder that is only unknown is still asked about, an ordinary one planned, a look allowed
        assertTrue(decide("Delete all files in Dachboden", "Dachboden", files = 0) is NetOutcome.Ask)
        assertTrue(decide("Delete all files in Download", "Download") is NetOutcome.Plan)
        assertTrue(decide("Show all files in Download/.cache", "Download/.cache", "show") is NetOutcome.Plan)
    }
}
