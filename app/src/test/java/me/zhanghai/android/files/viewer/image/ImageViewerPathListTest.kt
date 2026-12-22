/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.image

import java8.nio.file.Paths
import java8.nio.file.spi.FileSystemProvider
import me.zhanghai.android.files.provider.linux.LinuxFileSystemProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test

class ImageViewerPathListTest {
    // Else the test only passes after one that did this.
    @Before
    fun installFileSystem() {
        runCatching { FileSystemProvider.installDefaultProvider(LinuxFileSystemProvider) }
    }

    private fun p(name: String) = Paths.get("/tmp/$name")

    @Test
    fun insertAtMiddle() {
        val (list, focus) = mergeRestoredImagePaths(
            listOf(p("a"), p("c"), p("d")),
            listOf(p("b")),
            listOf(1)
        )
        assertEquals(listOf(p("a"), p("b"), p("c"), p("d")), list)
        assertEquals(1, focus)
    }

    @Test
    fun insertIntoEmptyList() {
        val (list, focus) = mergeRestoredImagePaths(emptyList(), listOf(p("a")), listOf(0))
        assertEquals(listOf(p("a")), list)
        assertEquals(0, focus)
    }

    @Test
    fun clampsIndexAboveSize() {
        val (list, focus) = mergeRestoredImagePaths(listOf(p("a")), listOf(p("b")), listOf(99))
        assertEquals(listOf(p("a"), p("b")), list)
        assertEquals(1, focus)
    }

    @Test
    fun clampsNegativeIndex() {
        val (list, focus) = mergeRestoredImagePaths(listOf(p("a")), listOf(p("b")), listOf(-3))
        assertEquals(listOf(p("b"), p("a")), list)
        assertEquals(0, focus)
    }

    @Test
    fun emptyRestoredKeepsCurrentAndFocusAtEnd() {
        val current = listOf(p("a"), p("b"))
        val (list, focus) = mergeRestoredImagePaths(current, emptyList(), emptyList())
        assertEquals(current, list)
        assertEquals(1, focus)
    }

    @Test
    fun mismatchedSizesThrows() {
        assertThrows(IllegalArgumentException::class.java) {
            mergeRestoredImagePaths(listOf(p("a")), listOf(p("b"), p("c")), listOf(0))
        }
    }
}