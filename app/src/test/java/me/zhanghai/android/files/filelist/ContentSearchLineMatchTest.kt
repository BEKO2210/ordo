/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist

import java.io.ByteArrayInputStream
import java.io.InputStream
import java.io.InterruptedIOException
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ContentSearchLineMatchTest {
    @Test
    fun findsAMatchInsideAHugeSingleLine() {
        val needle = "ordo-find-me"
        val line = "x".repeat(100_000) + needle + "y".repeat(1000)
        val search = ContentSearch(needle, useRegex = false, searchContent = true)
        assertTrue(search.contentMatches(ByteArrayInputStream(line.toByteArray())))
    }

    @Test
    fun missesWhenHugeLineHasNoNeedle() {
        val search = ContentSearch("ordo-missing", useRegex = false, searchContent = true)
        val line = "z".repeat(100_000)
        assertFalse(search.contentMatches(ByteArrayInputStream(line.toByteArray())))
    }

    @Test
    fun literalMatchMayCrossAPieceBoundary() {
        val needle = "ordo-find-me"
        val line = "x".repeat(8 * 1024 - 3) + needle
        val search = ContentSearch(needle, useRegex = false, searchContent = true)

        assertTrue(search.contentMatches(ByteArrayInputStream(line.toByteArray())))
    }

    @Test(timeout = 10_000)
    fun aCancelledLiteralSearchStopsBetweenPieces() {
        val input = InterruptOnSecondReadInputStream(20 * 1024 * 1024)
        val search = ContentSearch("needle", useRegex = false, searchContent = true)

        assertThrows(InterruptedIOException::class.java) { search.contentMatches(input) }
        assertTrue(input.bytesRead < 1024 * 1024)
    }

    @Test
    fun regularExpressionsStillMatchWholeLines() {
        val search = ContentSearch("needle.*end", useRegex = true, searchContent = true)

        assertTrue(search.contentMatches(ByteArrayInputStream("needle end".toByteArray())))
        assertFalse(search.contentMatches(ByteArrayInputStream("needle\nend".toByteArray())))
    }

    private class InterruptOnSecondReadInputStream(private val size: Int) : InputStream() {
        private var reads = 0
        var bytesRead = 0
            private set

        override fun read(): Int {
            if (!prepareRead()) return -1
            ++bytesRead
            return 'x'.code
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (!prepareRead()) return -1
            val count = minOf(length, size - bytesRead)
            buffer.fill('x'.code.toByte(), offset, offset + count)
            bytesRead += count
            return count
        }

        private fun prepareRead(): Boolean {
            if (bytesRead == size) {
                return false
            }
            if (reads++ > 0) {
                Thread.currentThread().interrupt()
            }
            return true
        }
    }
}
