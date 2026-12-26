/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.common

import java.io.InterruptedIOException
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WalkFileTreeSearchableTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun searchMatchesNamesIgnoringCaseAtAllDepths() {
        folder.newFile("Needle-one.txt")
        val child = folder.newFolder("child")
        child.resolve("other-NEEDLE.bin").writeText("x")
        child.resolve("miss.txt").writeText("x")
        val batches = mutableListOf<List<String>>()
        WalkFileTreeSearchable.search(JvmTestFileSystems.path(folder.root), "needle", 0) {
            batches += it.map { path -> path.fileName.toString() }
        }
        assertEquals(setOf("Needle-one.txt", "other-NEEDLE.bin"), batches.flatten().toSet())
        assertFalse(batches.flatten().contains(folder.root.name))
    }

    /** A Mac writes "ü" as "u" and a combining mark; a keyboard types one character. */
    @Test fun findsANameFromAMac() {
        folder.newFile("Bu\u0308cher.pdf")
        val found = mutableListOf<String>()
        WalkFileTreeSearchable.search(JvmTestFileSystems.path(folder.root), "b\u00fcch", 0) { paths ->
            found += paths.map { it.fileName.toString() }
        }
        assertEquals(listOf("Bu\u0308cher.pdf"), found)
    }

    @Test fun interruptedSearchThrowsAndClearsInterruptStatus() {
        folder.newFile("file.txt")
        Thread.currentThread().interrupt()
        try {
            assertThrows(InterruptedIOException::class.java) {
                WalkFileTreeSearchable.search(JvmTestFileSystems.path(folder.root), "file", 0) {}
            }
            assertFalse(Thread.currentThread().isInterrupted)
        } finally {
            Thread.interrupted()
        }
    }
}
