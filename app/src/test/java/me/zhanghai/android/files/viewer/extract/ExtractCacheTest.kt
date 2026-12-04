/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.extract

import java.io.File
import java.io.IOException
import java.io.InputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ExtractCacheTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun copy_writesTheSameBytes() {
        val bytes = "ordo-extract".toByteArray()
        val target = File(folder.root, "out.bin")
        val seen = mutableListOf<Long>()
        val result = ExtractCache.copy(
            bytes.inputStream(), target, bytes.size.toLong(),
            spaceLeft = { 10_000L },
            onProgress = { copied, total ->
                seen += copied
                assertEquals(bytes.size.toLong(), total)
            },
            isCancelled = { false }
        )
        assertTrue(result is CopyResult.Done)
        assertEquals(bytes.size.toLong(), (result as CopyResult.Done).bytes)
        assertArrayEquals(bytes, target.readBytes())
        assertEquals(bytes.size.toLong(), seen.last())
    }

    @Test
    fun copy_cancelDropsThePartial() {
        val target = File(folder.root, "partial.bin")
        var reads = 0
        val input = object : InputStream() {
            private var left = 200_000
            override fun read(): Int = if (left-- > 0) 'a'.code else -1
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (left <= 0) return -1
                val n = minOf(len, left)
                left -= n
                reads++
                return n
            }
        }
        val result = ExtractCache.copy(
            input, target, null,
            spaceLeft = { 50_000_000L },
            onProgress = { _, _ -> },
            isCancelled = { reads > 0 }
        )
        assertTrue(result is CopyResult.Cancelled)
        ExtractCopies.hold(target)
        try {
            assertFalse(ExtractCache.retain(result, target))
            assertFalse(target.exists())
        } finally {
            if (target.exists()) ExtractCopies.drop(target)
        }
    }

    @Test
    fun copy_knownSizeNeedsRoomBeforeAnyWrite() {
        val target = File(folder.root, "nospace.bin")
        val result = ExtractCache.copy(
            "abcdef".byteInputStream(), target, 100L,
            spaceLeft = { 50L },
            onProgress = { _, _ -> },
            isCancelled = { false }
        )
        assertTrue(result is CopyResult.NoSpace)
        assertFalse(target.exists())
    }

    @Test
    fun copy_unknownSizeAndNoFreeSpaceWritesNothing() {
        val target = File(folder.root, "zero.bin")
        val result = ExtractCache.copy(
            "hi".byteInputStream(), target, null,
            spaceLeft = { 0L },
            onProgress = { _, _ -> },
            isCancelled = { false }
        )
        assertTrue(result is CopyResult.NoSpace)
        assertFalse(target.exists())
    }

    @Test
    fun copy_unknownSizeRechecksAndStopsWhenSpaceRunsOut() {
        val target = File(folder.root, "mid.bin")
        val input = object : InputStream() {
            private var left = 3 * 1024 * 1024
            override fun read(): Int = if (left-- > 0) 1 else -1
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (left <= 0) return -1
                val n = minOf(len, left)
                left -= n
                return n
            }
        }
        var checks = 0
        val result = ExtractCache.copy(
            input, target, null,
            spaceLeft = {
                checks++
                if (checks == 1) 50_000_000L else 0L
            },
            onProgress = { _, _ -> },
            isCancelled = { false }
        )
        assertTrue(result is CopyResult.NoSpace)
        assertFalse(ExtractCache.retain(result, target))
        assertFalse(target.exists())
    }

    @Test
    fun copy_readErrorWithNoRoomIsNoSpace() {
        var checks = 0
        val target = File(folder.root, "err.bin")
        val input = object : InputStream() {
            override fun read(): Int = throw IOException("closed")
            override fun read(b: ByteArray, off: Int, len: Int): Int = throw IOException("closed")
        }
        val result = ExtractCache.copy(
            input, target, null,
            spaceLeft = {
                if (checks++ == 0) 5_000_000L else 0L
            },
            onProgress = { _, _ -> },
            isCancelled = { false }
        )
        assertTrue(result is CopyResult.NoSpace)
    }

    @Test
    fun copy_closingTheStreamAfterCancelIsCancelled() {
        var cancel = false
        val target = File(folder.root, "cancel.bin")
        val input = object : InputStream() {
            override fun read(): Int = throw IOException("closed")
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                cancel = true
                throw IOException("closed")
            }
        }
        val result = ExtractCache.copy(
            input, target, 20L,
            spaceLeft = { 5_000_000L },
            onProgress = { _, _ -> },
            isCancelled = { cancel }
        )
        assertTrue(result is CopyResult.Cancelled)
    }

    @Test
    fun emptyCopyIsNotKept() {
        val target = File(folder.root, "empty.bin")
        val result = ExtractCache.copy(
            ByteArray(0).inputStream(), target, 0L,
            spaceLeft = { 1000L },
            onProgress = { _, _ -> },
            isCancelled = { false }
        )
        assertTrue(result is CopyResult.Done)
        assertEquals(0L, (result as CopyResult.Done).bytes)
        ExtractCopies.hold(target)
        try {
            assertFalse(ExtractCache.retain(result, target))
            assertFalse(target.exists())
        } finally {
            if (target.exists()) ExtractCopies.drop(target)
        }
    }

    @Test
    fun deleteStale_keepsHeldNames() {
        val dir = folder.newFolder("extract_open")
        val held = File(dir, "held.zip").apply { writeText("keep") }
        val stale = File(dir, "stale.zip").apply { writeText("drop") }
        ExtractCopies.hold(held)
        try {
            ExtractCopies.deleteStale(dir)
            assertTrue(held.exists())
            assertFalse(stale.exists())
            assertTrue(held.name in ExtractCopies.heldNames())
        } finally {
            ExtractCopies.drop(held)
        }
        assertFalse(held.exists())
    }
}
