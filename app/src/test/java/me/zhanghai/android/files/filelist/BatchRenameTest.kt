/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist

import org.junit.Assert.assertEquals
import org.junit.Test

class BatchRenameTest {
    @Test
    fun keepsExtensionAndNumbers() {
        val names = BatchRename.newNames(
            listOf(
                "a.tar.gz" to false, "b.tar.xz" to false, "plain.txt" to false,
                "README" to false, ".hidden" to false, "folder.txt" to true
            ),
            "Urlaub_{n}"
        )
        assertEquals(
            listOf(
                "Urlaub_01.tar.gz", "Urlaub_02.tar.xz", "Urlaub_03.txt",
                "Urlaub_04", "Urlaub_05.hidden", "Urlaub_06"
            ),
            names
        )
    }

    @Test
    fun appendsNumberWithoutPlaceholderAndPadsToCount() {
        val files = (1..120).map { "f$it.txt" to false }
        val names = BatchRename.newNames(files, "Rom", 1)
        assertEquals("Rom 001.txt", names.first())
        assertEquals("Rom 120.txt", names.last())
    }

    @Test
    fun aPreviewHasTheNamesTheFilesWillGet() {
        val files = (1..120).map { "f$it.txt" to false }
        assertEquals(listOf("Rom 001.txt", "Rom 002.txt"), BatchRename.newNames(files, "Rom", count = 2))
    }

    @Test(timeout = 5_000)
    fun thousandsOfFilesAreCheckedAtOnce() {
        val names = (1..50_000).map { "a rather long name of a picture $it.jpg" }
        assertEquals(null, BatchRename.conflict(names.mapIndexed { i, name -> name to "Rom $i.jpg" }, names))
    }

    @Test
    fun customStart() {
        assertEquals(listOf("x 09", "x 10"), BatchRename.newNames(listOf("a" to true, "b" to true), "x", 9))
    }

    @Test
    fun conflictFindsInvalidAndExistingTargets() {
        val taken = setOf("Urlaub 01.jpg", "case_01.txt")
        assertEquals(null, BatchRename.conflict(listOf("a.jpg" to "Urlaub 02.jpg"), taken))
        assertEquals(null, BatchRename.conflict(listOf("Urlaub 01.jpg" to "Urlaub 01.jpg"), taken))
        assertEquals(null, BatchRename.conflict(listOf("case_01.txt" to "CASE_01.txt"), taken))
        assertEquals(
            BatchRename.Conflict.EXISTS,
            BatchRename.conflict(listOf("a.jpg" to "Urlaub 01.jpg"), taken)
        )
        assertEquals(
            BatchRename.Conflict.EXISTS,
            BatchRename.conflict(listOf("a.txt" to "CASE_01.txt"), taken)
        )
        assertEquals(
            BatchRename.Conflict.INVALID,
            BatchRename.conflict(listOf("a.mp3" to "AC/DC 01.mp3"), taken)
        )
        assertEquals(BatchRename.Conflict.INVALID, BatchRename.conflict(listOf("a" to ""), taken))
        assertEquals(
            BatchRename.Conflict.INVALID,
            BatchRename.conflict(listOf("a" to "ä".repeat(128)), taken)
        )
    }

    @Test
    fun namesReleasedByThisBatchAllowChainsAndSwaps() {
        assertEquals(null, BatchRename.conflict(listOf("01" to "02", "02" to "03"), setOf("01", "02")))
        assertEquals(null, BatchRename.conflict(listOf("a" to "b", "b" to "a"), setOf("a", "b")))
    }

    @Test
    fun twoDestinationsCannotShareANameEvenIfTheFolderWasEmpty() {
        assertEquals(BatchRename.Conflict.EXISTS, BatchRename.conflict(
            listOf("a" to "Foto", "b" to "FOTO"), emptyList()))
        assertEquals(BatchRename.Conflict.EXISTS, BatchRename.conflict(
            listOf("a" to "b", "b" to "b"), listOf("a", "b")))
    }

    @Test
    fun blankNamesAreUnsafeEvenWhenTheFileSystemAcceptsSpaces() {
        assertEquals(BatchRename.Conflict.INVALID, BatchRename.conflict(listOf("a" to "  "), emptyList()))
    }
}
