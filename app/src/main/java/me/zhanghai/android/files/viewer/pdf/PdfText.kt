/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.pdf

import android.graphics.Canvas
import android.graphics.Paint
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
internal class PdfText(val chars: String, edges: CharArray) {
    init { require(edges.size == chars.length * 4) }

    /** One for each character; spaces and line breaks that the page only shows as a gap have none. */
    val boxes = PdfBoxes(FloatArray(edges.size) {
        val first = edges[it xor 2]
        val here = edges[it]
        // The process may have written the edges the wrong way round.
        (if (it % 4 < 2) minOf(here, first) else maxOf(here, first)).code / 65535f
    })

    val isBlank = chars.all { it.isWhitespace() || it == SOFT_HYPHEN }

    /** Where each row begins, and where the last one ends. */
    private val rowStarts: IntArray
    /** The box around each row. */
    val rows: PdfBoxes

    init {
        val starts = IntArray(chars.length + 2)
        val around = FloatArray((chars.length + 1) * 4)
        // The row that is being filled; it has no width until a character stands in it.
        var row = 0
        fun begin(at: Int) {
            row++
            starts[row] = at
        }
        for (i in chars.indices) {
            if (!boxes.isEmpty(i)) {
                val (left, top, right, bottom) = boxes.edges(i)
                val hasRow = around[row * 4] < around[row * 4 + 2]
                val overlap = minOf(around[row * 4 + 3], bottom) - maxOf(around[row * 4 + 1], top)
                if (hasRow && overlap * 2 <= minOf(around[row * 4 + 3] - around[row * 4 + 1], bottom - top)) begin(i)
                val isFirst = around[row * 4] >= around[row * 4 + 2]
                around[row * 4] = if (isFirst) left else minOf(around[row * 4], left)
                around[row * 4 + 1] = if (isFirst) top else minOf(around[row * 4 + 1], top)
                around[row * 4 + 2] = if (isFirst) right else maxOf(around[row * 4 + 2], right)
                around[row * 4 + 3] = if (isFirst) bottom else maxOf(around[row * 4 + 3], bottom)
            }
            if (chars[i] == '\n') begin(i + 1)
        }
        starts[row + 1] = chars.length
        rowStarts = starts.copyOf(row + 2)
        rows = PdfBoxes(around.copyOf((row + 1) * 4))
    }

    fun box(index: Int) = boxes[index]

    /** The character nearest to a place, a row before another one; [aspect] is height by width. */
    fun at(x: Float, y: Float, aspect: Float): Int = boxes.nearest(x, y, ROW_WEIGHT * aspect)

    fun isRightToLeft(index: Int) = chars[index].isRtl()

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

    private fun rowOf(index: Int) = rowStarts.binarySearch(index).let { found ->
        // Of rows without a character the last one that begins there.
        if (found < 0) -found - 2 else (found until rowStarts.size - 1).takeWhile { rowStarts[it] == index }.last()
    }.coerceIn(0, rows.size - 1)

    /** A part of the text as it is marked: a part of its first and of its last row, and whole rows between them. */
    inner class Part(val start: Int, val end: Int) {
        private val first = rowOf(start)
        private val last = rowOf((end - 1).coerceAtLeast(start))
        private val ends = PdfBoxes.of(listOfNotNull(
            boxes.around(start, minOf(end, rowStarts[first + 1])),
            if (last > first) boxes.around(rowStarts[last], end) else null
        ))
        val firstRow get() = ends.takeIf { it.size > 0 }?.get(0)
        val lastRow get() = ends.takeIf { it.size > 0 }?.get(ends.size - 1)
        val startsRightToLeft = isRightToLeft(start until end)
        val endsRightToLeft = isRightToLeft((start until end).reversed())

        private fun isRightToLeft(places: IntProgression) =
            places.asSequence().take(WORD_ROOM).firstOrNull { chars[it].isLetter() }?.let(::isRightToLeft) == true

        fun around(): RectF? = listOfNotNull(ends.around(0, ends.size), rows.around(first + 1, last)).reduceOrNull { all, one -> all.apply { union(one) } }

        /** One box for each row, for a few of them. */
        fun rows(): List<RectF> =
            listOfNotNull(firstRow) + (first + 1 until last).filterNot(rows::isEmpty).map(rows::get) + listOfNotNull(lastRow.takeIf { ends.size > 1 })

        fun draw(canvas: Canvas, paint: Paint, page: RectF, seen: RectF) =
            ends.draw(canvas, paint, page, seen) + rows.draw(canvas, paint, page, seen, first + 1, maxOf(first + 1, last))
    }

    /** As it goes to the clipboard and to TalkBack. */
    fun plain(start: Int = 0, end: Int = chars.length) =
        chars.substring(start, end).filter { it != '\r' && it != SOFT_HYPHEN }

    /**
     * A phrase can start or end inside a word whose letters PDFium returned backwards.
     * Its first and last source offsets alone would then mark letters outside the match.
     */
    inner class Match(val first: Int, val last: Int, private val places: IntArray?) {
        fun rows(): List<RectF> {
            if (places == null) return Part(first, last + 1).rows()
            val marks = linkedMapOf<Int, RectF>()
            for (i in places) if (!boxes.isEmpty(i)) marks.getOrPut(rowOf(i)) { RectF() }.union(box(i))
            return marks.values.toList()
        }
    }

    /** What [query] matches: large and small letters, accents, ligatures and line breaks make no difference. */
    fun find(query: String, limit: Int): List<Match> {
        val wanted = Folded(query).text.trim()
        if (wanted.isEmpty()) return emptyList()
        val rtl = wanted.any { it.isRtlLetter() }
        val folded = Folded(chars, if (rtl) boxes else null)
        val found = mutableListOf<Match>()
        var at = folded.text.indexOf(wanted)
        while (at >= 0 && found.size < limit) {
            val end = at + wanted.length
            val places = if (rtl) folded.source.copyOfRange(at, end) else null
            val first = places?.minOrNull() ?: folded.source[at]
            val last = places?.maxOrNull() ?: folded.source[end - 1]
            found += Match(first, next(last) - 1, places)
            at = folded.text.indexOf(wanted, end)
        }
        // PdfSearch restores a hit by its original offset on the page.
        if (rtl) found.sortBy { it.first }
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
private class Folded(chars: String, boxes: PdfBoxes? = null) {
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
        fun fold(i: Int) {
            val c = chars[i]
            when {
                c.isWhitespace() || c == ' ' -> if (out.isEmpty() || out.last() != ' ') add(' ', i)
                c.code < 0x80 -> add(c.lowercaseChar(), i)
                c.ignoredInSearch() -> {}
                // Without its surroundings half a sign cannot be taken apart.
                c.isSurrogate() -> add(c, i)
                else -> for (part in Normalizer.normalize(c.toString(), Normalizer.Form.NFKD)) {
                    if (part !in ACCENTS && part !in ARABIC_VOWELS) add(part.lowercaseChar(), i)
                }
            }
        }
        if (boxes == null) {
            for (i in chars.indices) fold(i)
        } else {
            chars.inReadingOrder(boxes, ::fold)
        }
        text = out.toString()
        source = from
    }

    private companion object {
        val ACCENTS = '̀'..'ͯ'
        val ARABIC_VOWELS = 'ً'..'ٟ'
    }
}

private fun Char.isRtl() = Character.getDirectionality(this).let {
    it == Character.DIRECTIONALITY_RIGHT_TO_LEFT || it == Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC
}

private fun Char.isRtlLetter() = isLetter() && isRtl()

// Soft hyphen, Arabic elongation and bidi formatting have no letters of their own.
private fun Char.ignoredInSearch() = this == PdfText.SOFT_HYPHEN || this == '\u0640' || this == '\u061c' ||
    this == '\u200e' || this == '\u200f' || this in '\u202a'..'\u202e' || this in '\u2066'..'\u2069'

/**
 * PDFium can give one word in visual order and the next in logical order, even on the same line.
 * Only order the letters of each RTL word, before decomposing ligatures. Equal boxes keep their order.
 */
private fun String.inReadingOrder(boxes: PdfBoxes, emit: (Int) -> Unit) {
    fun wordEnd(start: Int): Int {
        var i = start
        while (i < length && (this[i].isRtlLetter() || this[i].ignoredInSearch() ||
                this[i].category == CharCategory.NON_SPACING_MARK)) i++
        return i
    }
    // Even real word spaces may have no box. Only bridge a blank when the two pieces touch,
    // allowing a small fraction of a letter height for the gaps between glyphs.
    fun joined(start: Int, gap: Int): Boolean {
        if (gap + 1 >= length || this[gap] != ' ' || !boxes.isEmpty(gap) || !this[gap + 1].isRtlLetter()) return false
        val a = boxes.around(start, gap) ?: return false
        val b = boxes.around(gap + 1, wordEnd(gap + 1)) ?: return false
        return minOf(a.bottom, b.bottom) > maxOf(a.top, b.top) &&
            maxOf(a.left, b.left) - minOf(a.right, b.right) <= minOf(a.height(), b.height()) / 16
    }

    val word = ArrayList<Int>()
    var i = 0
    while (i < length) {
        if (!this[i].isRtlLetter()) {
            emit(i++)
            continue
        }
        word.clear()
        do {
            val start = i
            i = wordEnd(start)
            for (k in start until i) word.add(k)
            if (!joined(start, i)) break
            i++
        } while (true)
        if (word.size > 1 && word.none { boxes.isEmpty(it) && this[it].isRtlLetter() }) {
            word.sortByDescending { boxes.centerX(it) }
        }
        word.forEach(emit)
    }
}
