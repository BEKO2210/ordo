/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.text

import android.icu.text.BreakIterator
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.io.InterruptedIOException
import java.nio.charset.Charset
import java.nio.charset.CoderMalfunctionError
import java.util.BitSet
import java.util.Locale
import okio.buffer
import okio.source

internal const val MAX_READ_BYTES = 16L shl 20
internal class ReadLimitExceeded : IOException()

/** Headers can be missing or out of date. Even a growing stream is read only up to the first excess byte. */
internal fun readTextInput(input: InputStream, charset: Charset): Pair<ByteArray, LargeText?> {
    val limited = object : FilterInputStream(input) {
        var left = MAX_READ_BYTES
        override fun read(bytes: ByteArray, off: Int, len: Int): Int {
            val n = super.read(bytes, off, minOf(len, left.toInt() + 1))
            if (n > 0) left -= n
            if (left < 0) throw ReadLimitExceeded()
            return n
        }
    }
    val source = limited.source().buffer()
    if (!source.request(TextEditorViewModel.MAX_FILE_SIZE + 1)) return source.readByteArray() to null
    // The buffered prefix is consumed first. No additional copy of the large file, including for a vault entry.
    return ByteArray(0) to LargeText.read(source.inputStream(), charset)
}

/** The only copy of a large text. Neither a single long line nor a search with millions of hits needs a large layout. */
internal class LargeText private constructor(val blocks: List<Block>) {
    class Block(val start: Int, val text: String)

    fun blockAt(offset: Int): Int {
        val index = blocks.binarySearchBy(offset) { it.start }
        return if (index >= 0) index else (-index - 2).coerceAtLeast(0)
    }

    /** Literal, non-overlapping matches across blocks. One bit per possible start, even in a file of one repeated letter. */
    fun find(query: String, matchCase: Boolean): BitSet {
        val hits = BitSet()
        if (query.isEmpty()) return hits
        fun folded(c: Char) = if (matchCase) c else c.uppercaseChar().lowercaseChar()
        val pattern = CharArray(query.length) { folded(query[it]) }
        val prefix = IntArray(query.length)
        var matched = 0
        for (i in 1 until pattern.size) {
            while (matched > 0 && pattern[i] != pattern[matched]) matched = prefix[matched - 1]
            if (pattern[i] == pattern[matched]) matched++
            prefix[i] = matched
        }
        matched = 0
        for (block in blocks) {
            if (Thread.interrupted()) throw InterruptedIOException()
            for (i in block.text.indices) {
                val c = folded(block.text[i])
                while (matched > 0 && c != pattern[matched]) matched = prefix[matched - 1]
                if (c == pattern[matched]) matched++
                if (matched == pattern.size) {
                    hits.set(block.start + i + 1 - matched)
                    matched = 0
                }
            }
        }
        return hits
    }

    companion object {
        const val BLOCK = 2048

        fun read(input: InputStream, charset: Charset): LargeText {
            val reader = InputStreamReader(input, charset)
            val breaks = BreakIterator.getCharacterInstance(Locale.ROOT)
            val buffer = CharArray(BLOCK + 128)
            val blocks = ArrayList<Block>()
            var used = 0
            var start = 0
            while (true) {
                if (Thread.interrupted()) throw InterruptedIOException()
                val count = try {
                    reader.read(buffer, used, buffer.size - used)
                } catch (e: CoderMalfunctionError) {
                    throw IOException(e)
                }
                if (count < 0) {
                    if (used > 0) blocks += Block(start, String(buffer, 0, used))
                    return LargeText(blocks)
                }
                used += count
                if (used < buffer.size) continue
                // Prefer a line break. For a long line leave a complete grapheme for the next row.
                val newline = (BLOCK - 1 downTo BLOCK / 2).firstOrNull { buffer[it] == '\n' }
                val end = if (newline != null) newline + 1 else {
                    breaks.setText(String(buffer))
                    breaks.preceding(BLOCK + 1).takeIf { it > 0 }
                        ?: throw IOException("Text cluster exceeds display limit")
                }
                blocks += Block(start, String(buffer, 0, end))
                start += end
                buffer.copyInto(buffer, 0, end, used)
                used -= end
            }
        }
    }
}
