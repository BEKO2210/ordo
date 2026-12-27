/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image

import java.io.File
import me.zhanghai.android.files.testing.NoJournal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Exporting a copy when the folder of the original is read-only. */
class ExportDirectoryTest {
    @get:Rule val noJournal = NoJournal()
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun aWritableSourceFolderKeepsTheCopyBesideTheOriginal() {
        val source = folder.newFolder("source")
        assertEquals(source, exportDirectory(source, File(folder.root, "Pictures")))
    }

    @Test
    fun aReadOnlySourceFolderFallsBackToTheOtherLocation() {
        val source = folder.newFolder("readonly")
        source.setWritable(false)
        try {
            // root ignores file modes: nothing to test there.
            assumeFalse(source.canWrite())
            val fallback = File(folder.root, "Pictures")
            assertEquals(fallback, exportDirectory(source, fallback))
            assertTrue(fallback.isDirectory)
        } finally {
            source.setWritable(true)
        }
    }

    @Test
    fun aMissingSourceFolderFallsBack() {
        val fallback = File(folder.root, "Pictures")
        assertEquals(fallback, exportDirectory(null, fallback))
    }

    @Test
    fun copiesAreNamedByWhatWasDoneAndCounted() {
        fun names(name: String, extension: String, vararg suffix: String) =
            (if (suffix.isEmpty()) exportFiles(folder.root, name, extension) else exportFiles(folder.root, name, extension, suffix[0]))
                .take(3).map { it.name }.toList()
        assertEquals(listOf("bild-bearbeitet.jpg", "bild-bearbeitet-2.jpg", "bild-bearbeitet-3.jpg"), names("bild", "jpg"))
        // The AI tools write their results as copies too; the original and its edit stay.
        assertEquals(listOf("bild-x4.png", "bild-x4-2.png", "bild-x4-3.png"), names("bild", "png", "x4"))
        // At most 255 bytes, with the number.
        assertEquals(
            listOf("ü".repeat(120) + "-bearbeitet.jpg", "ü".repeat(119) + "-bearbeitet-2.jpg", "ü".repeat(119) + "-bearbeitet-3.jpg"),
            names("ü".repeat(125), "jpg")
        )
    }
}
