/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ai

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
}
