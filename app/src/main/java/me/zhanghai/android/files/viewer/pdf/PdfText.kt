/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.pdf

import android.graphics.RectF
import android.os.Parcelable
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.BreakIterator
import java.text.Normalizer
import kotlinx.parcelize.Parcelize

/** What is selected on a page, from 0, by the characters of [PdfText]. */
@Parcelize
internal class PdfSelection(val page: Int, val start: Int, val end: Int) : Parcelable

/** More characters of a page than this are left out: 1 MB with their boxes, twelve times the fullest page of the ISO standard for PDF. */
internal const val PDF_MAX_CHARS = 100_000
internal const val PDF_TEXT_BYTES = PDF_MAX_CHARS * 10

/**
 * The characters of a page and where they stand, as the service wrote them (ordopdf.c, text). Nothing in it is trusted:
 * a box is four numbers of 16 bits, so that it cannot leave the page, and [chars] is only shown, copied and searched.
 * Places are parts of the page from 0 to 1.
 */
internal class PdfText(val chars: String, private val boxes: CharArray) {
    init { require(boxes.size == chars.length * 4) }

    val isBlank = chars.all { it.isWhitespace() || it == SOFT_HYPHEN }

    fun edges(index: Int): List<Float> {
        fun part(i: Int) = boxes[index * 4 + i].code / 65535f
        return listOf(minOf(part(0), part(2)), minOf(part(1), part(3)), maxOf(part(0), part(2)), maxOf(part(1), part(3)))
    }

    fun box(index: Int) = edges(index).let { (left, top, right, bottom) -> RectF(left, top, right, bottom) }

    /** Spaces and line breaks that the text needs but the page only shows as a gap. */
    private fun isShown(index: Int) = boxes[index * 4] != boxes[index * 4 + 2]

    /** The character nearest to a place, a row before another one; [aspect] is height by width. */
    fun at(x: Float, y: Float, aspect: Float): Int {
        var best = -1
        var least = Float.MAX_VALUE
        for (i in chars.indices) if (isShown(i)) {
            val box = box(i)
            val distance = maxOf(box.left - x, x - box.right, 0f) + ROW_WEIGHT * aspect * maxOf(box.top - y, y - box.bottom, 0f)
            if (distance < least) {
                least = distance
                best = i
            }
        }
        return best
    }

    fun isRightToLeft(index: Int) = Character.getDirectionality(chars[index]).let {
        it == Character.DIRECTIONALITY_RIGHT_TO_LEFT || it == Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC
    }

    /** Between which characters a place is, by the number of the one after it. */
    fun boundary(x: Float, y: Float, aspect: Float): Int {
        val i = at(x, y, aspect)
        if (i < 0) return 0
        val isBehind = x > box(i).centerX() != isRightToLeft(i)
        return if (isBehind) next(i) else i
    }

    /** Behind this character, whose two halves have the same box. */
    private fun next(index: Int) =
        if (index + 1 < chars.length && Character.isSurrogatePair(chars[index], chars[index + 1])) index + 2 else index + 1

    fun word(index: Int): IntRange {
        // The rules only look at the neighbourhood, and a page can be long.
        val from = (index - WORD_ROOM).coerceAtLeast(0)
        val words = BreakIterator.getWordInstance()
        words.setText(chars.substring(from, (index + WORD_ROOM).coerceAtMost(chars.length)))
        val at = index - from
        val start = if (words.isBoundary(at)) at else words.preceding(at)
        return from + start until from + words.following(at)
    }

    /** One box for each row from [start] until [end]. */
    fun rows(start: Int, end: Int): List<RectF> {
        val rows = mutableListOf<RectF>()
        var row: RectF? = null
        for (i in start until end) {
            if (chars[i] == '\n') row = null
            if (!isShown(i)) continue
            val box = box(i)
            val overlap = if (row == null) 0f else minOf(row.bottom, box.bottom) - maxOf(row.top, box.top)
            if (row != null && overlap * 2 > minOf(row.height(), box.height())) row.union(box) else row = box.also { rows += it }
        }
        return rows
    }

    /** As it goes to the clipboard and to TalkBack. */
    fun plain(start: Int = 0, end: Int = chars.length) =
        chars.substring(start, end).filter { it != '\r' && it != SOFT_HYPHEN }

    /** What [query] matches: large and small letters, accents, ligatures and line breaks make no difference. */
    fun find(query: String, limit: Int): List<IntRange> {
        val wanted = Folded(query).text.trim()
        if (wanted.isEmpty()) return emptyList()
        val folded = Folded(chars)
        val found = mutableListOf<IntRange>()
        var at = folded.text.indexOf(wanted)
        while (at >= 0 && found.size < limit) {
            found += folded.source[at] until next(folded.source[at + wanted.length - 1])
            at = folded.text.indexOf(wanted, at + wanted.length)
        }
        return found
    }

    companion object {
        const val SOFT_HYPHEN = '­'
        private const val ROW_WEIGHT = 20
        private const val WORD_ROOM = 200

        fun read(count: Int, data: ByteBuffer): PdfText {
            require(count in 0..PDF_MAX_CHARS && data.capacity() == PDF_TEXT_BYTES)
            val units = data.order(ByteOrder.nativeOrder()).asCharBuffer()
            val chars = CharArray(count).also { units.get(it) }
            units.position(PDF_MAX_CHARS)
            return PdfText(String(chars), CharArray(count * 4).also { units.get(it) })
        }
    }
}

/** A text as the search compares it; [source] says for each character which one it comes from. */
private class Folded(chars: String) {
    val text: String
    val source: IntArray

    init {
        val out = StringBuilder(chars.length)
        var from = IntArray(chars.length + 16)
        fun add(c: Char, i: Int) {
            if (out.length == from.size) from = from.copyOf(from.size * 2)
            from[out.length] = i
            out.append(c)
        }
        for ((i, c) in chars.withIndex()) when {
            c == PdfText.SOFT_HYPHEN -> {}
            c.isWhitespace() || c == ' ' -> if (out.isEmpty() || out.last() != ' ') add(' ', i)
            c.code < 0x80 -> add(c.lowercaseChar(), i)
            // Without its surroundings half a sign cannot be taken apart.
            c.isSurrogate() -> add(c, i)
            else -> for (part in Normalizer.normalize(c.toString(), Normalizer.Form.NFKD)) {
                if (part !in ACCENTS && part !in ARABIC_VOWELS) add(part.lowercaseChar(), i)
            }
        }
        text = out.toString()
        source = from
    }

    private companion object {
        val ACCENTS = '̀'..'ͯ'
        val ARABIC_VOWELS = 'ً'..'ٟ'
    }
}
