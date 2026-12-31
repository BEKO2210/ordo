/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.text

import java.io.ByteArrayInputStream
import java.io.InputStream
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class LargeTextTest {
    @Test
    fun exactByteLimitsEvenWhenAStreamOutgrowsItsReportedSize() {
        val editable = ByteArray(1 shl 20) { 'x'.code.toByte() }
        val (bytes, small) = readTextInput(editable.inputStream(), Charsets.UTF_8)
        assertArrayEquals(editable, bytes)
        assertNull(small)
        val (empty, large) = readTextInput((editable + 120.toByte()).inputStream(), Charsets.UTF_8)
        assertTrue(empty.isEmpty())
        assertEquals(1 + editable.size, large!!.find("x", true).cardinality())
        var read = 0L
        val growing = object : InputStream() {
            override fun read(): Int = error("unbounded read")
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                read += len
                check(read <= MAX_READ_BYTES + 1)
                b.fill(65, off, off + len)
                return len
            }
        }
        assertThrows(ReadLimitExceeded::class.java) { readTextInput(growing, Charsets.UTF_8) }
        assertEquals(MAX_READ_BYTES + 1, read)
    }

    @Test
    fun noSplitInsideAnEmojiCombiningMarkOrWindowsNewlineAndSearchCrossesTheJoin() {
        for (cluster in listOf("💡", "👩🏽‍💻", "a\u0301", "\r\n", "🇩🇪")) {
            for (inside in 1 until cluster.length) {
                val prefix = "A".repeat(LargeText.BLOCK - inside)
                val text = prefix + cluster + "end" + "b".repeat(2200)
                val input = object : ByteArrayInputStream(text.toByteArray()) {
                    override fun read(b: ByteArray, off: Int, len: Int) = super.read(b, off, minOf(len, 7))
                }
                val large = LargeText.read(input, Charsets.UTF_8)
                assertEquals(text, large.blocks.joinToString("") { it.text })
                assertTrue(cluster, large.blocks.any { cluster in it.text })
                assertEquals(prefix.lastIndex, large.find("a" + cluster + "END", false).nextSetBit(0))
                assertEquals(-1, large.find("a" + cluster + "END", true).nextSetBit(0))
                for ((i, part) in large.blocks.withIndex()) {
                    assertEquals(i, large.blockAt(part.start))
                    assertTrue(part.text.length <= LargeText.BLOCK + 128)
                }
            }
        }
    }
}
