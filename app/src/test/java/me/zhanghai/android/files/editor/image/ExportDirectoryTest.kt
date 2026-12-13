/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Exporting a copy when the folder of the original is read-only. */
class ExportDirectoryTest {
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
}
