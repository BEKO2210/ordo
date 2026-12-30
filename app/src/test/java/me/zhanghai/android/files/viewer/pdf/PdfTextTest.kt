/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.pdf

import java.nio.ByteBuffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** What Ordo makes of the characters of a page, which the isolated process only reports. */
@RunWith(RobolectricTestRunner::class)
class PdfTextTest {
    private fun text(chars: String) = PdfText.read(chars.length, ByteBuffer.allocateDirect(PDF_TEXT_BYTES).also { fakeText(chars, it) })

    private fun PdfText.found(query: String) = find(query, 100).map { chars.substring(it.first, it.last + 1) }

    /** The middle of a character. */
    private fun PdfText.place(index: Int) = box(index).let { it.centerX() to it.centerY() }

    @Test fun aLongPressTakesTheWord() {
        val text = text("Der Müller, weg\nzweite Zeile\nบ้านสวย")
        fun word(index: Int) = text.word(index).let { text.chars.substring(it.first, it.last + 1) }
        assertEquals("Müller", word(6))
        assertEquals("Der", word(0))
        assertEquals("Zeile", word(text.chars.indexOf("Zeile") + 4))
        assertEquals("z", 'z', word(text.chars.indexOf("zweite")).first())
        // Far into a long page the neighbourhood is enough.
        val long = text("wort ".repeat(2000))
        assertEquals(5005 until 5009, long.word(5007))
    }

    @Test fun aPlaceBelongsToItsOwnRowAndToTheNearerSideOfTheLetter() {
        val text = text("kurz\neine lange Zeile")
        val (x, y) = text.place(2)
        assertEquals(2, text.boundary(x - 0.005f, y, 1.4f))
        assertEquals(3, text.boundary(x + 0.005f, y, 1.4f))
        // To the right of the short line, above the end of the long one.
        assertEquals(4, text.boundary(0.9f, y, 1.4f))
        assertEquals(0, text.boundary(0f, y, 1.4f))
        assertEquals(text.chars.length, text.boundary(1f, 1f, 1.4f))
        assertEquals(0, text("").boundary(0.5f, 0.5f, 1.4f))
        assertEquals(-1, text("\n").at(0.5f, 0.5f, 1.4f))
    }

    @Test fun inArabicTheRightSideOfALetterIsBeforeIt() {
        val text = text("سلام")
        val (x, y) = text.place(1)
        assertEquals(1, text.boundary(x + 0.005f, y, 1.4f))
        assertEquals(2, text.boundary(x - 0.005f, y, 1.4f))
    }

    @Test fun bothHalvesOfASignStayTogether() {
        // As ordopdf.c writes it: two units in one box.
        val data = ByteBuffer.allocateDirect(PDF_TEXT_BYTES).also { fakeText("a😀b", it) }
        val units = data.duplicate().order(java.nio.ByteOrder.nativeOrder()).asCharBuffer()
        for (k in 0..3) units.put(PDF_MAX_CHARS + 8 + k, units.get(PDF_MAX_CHARS + 4 + k))
        val text = PdfText.read(4, data)
        val (x, y) = text.place(1)
        assertEquals(1, text.boundary(x - 0.005f, y, 1.4f))
        assertEquals(3, text.boundary(x + 0.005f, y, 1.4f))
        assertEquals(listOf("😀"), text.found("😀"))
    }

    @Test fun everyRowHasOneBoxAndTheRowsStayApart() {
        val text = text("eins zwei\ndrei")
        val rows = text.Part(5, 12).rows()
        assertEquals(2, rows.size)
        assertEquals(text.box(5).left, rows[0].left, 0.001f)
        assertEquals(text.box(8).right, rows[0].right, 0.001f)
        assertEquals(text.box(10).left, rows[1].left, 0.001f)
        assertEquals(text.box(11).right, rows[1].right, 0.001f)
        assertTrue(rows[0].bottom <= rows[1].top)
    }

    /** A page made to hold up the screen: every finger's move and every frame looks at it. */
    @Test(timeout = 20_000) fun aPageOfAHundredThousandLettersFollowsTheFinger() {
        val letters = "ab c".repeat(PDF_MAX_CHARS / 4)
        val random = java.util.Random(1)
        val places = CharArray(letters.length * 4)
        for (i in letters.indices) {
            val x = random.nextInt(60_000)
            val y = random.nextInt(60_000)
            listOf(x, y, x + 500, y + 800).forEachIndexed { k, v -> places[i * 4 + k] = v.toChar() }
        }
        val text = PdfText(letters, places)
        val start = System.nanoTime()
        repeat(1000) {
            val end = text.at(random.nextFloat(), random.nextFloat(), 1.4f)
            text.Part(0, end + 1).run { firstRow; lastRow; around() }
        }
        val ms = (System.nanoTime() - start) / 1_000_000
        assertTrue("$ms ms for 1000 moves", ms < 1_000)
    }

    @Test fun theNearestBoxIsTheSameAsOneByOne() {
        val random = java.util.Random(2)
        val boxes = List(1000) {
            val x = random.nextFloat()
            val y = random.nextFloat()
            if (it % 9 == 0) android.graphics.RectF() else android.graphics.RectF(x, y, x + 0.01f, y + 0.02f)
        }
        val all = PdfBoxes.of(boxes)
        repeat(300) {
            val x = random.nextFloat() * 1.4f - 0.2f
            val y = random.nextFloat() * 1.4f - 0.2f
            fun distance(i: Int) = boxes[i].run { maxOf(left - x, x - right, 0f) + 20 * maxOf(top - y, y - bottom, 0f) }
            assertEquals(boxes.indices.filterNot { boxes[it].isEmpty }.minOf(::distance), distance(all.nearest(x, y, 20f)), 0f)
        }
        assertEquals(-1, PdfBoxes.of(List(100) { android.graphics.RectF() }).nearest(0f, 0f, 1f))
        val around = all.around(3, 900)!!
        assertEquals(boxes.subList(3, 900).filterNot { it.isEmpty }.maxOf { it.right }, around.right, 0f)
        assertEquals(boxes.subList(3, 900).filterNot { it.isEmpty }.minOf { it.top }, around.top, 0f)
    }

    @Test fun onlyWhatIsSeenIsDrawnAndNeverEndlesslyMuch() {
        val rows = PdfBoxes.of(List(20_000) { android.graphics.RectF(0f, it / 20_000f, 1f, (it + 0.5f) / 20_000f) })
        val page = android.graphics.RectF(0f, 0f, 100f, 100f)
        fun drawn(top: Float, bottom: Float, from: Int = 0, to: Int = rows.size) = rows.draw(
            android.graphics.Canvas(), android.graphics.Paint(), page, android.graphics.RectF(0f, top, 1f, bottom), from, to
        )
        assertEquals(100, drawn(0.5f, 0.505f))
        assertEquals(PdfBoxes.MAX_DRAWN, drawn(0f, 1f))
        assertEquals(7, drawn(0f, 1f, 3, 10))
        assertEquals(0, drawn(0f, 1f, 3, 3))
    }

    @Test fun aPartOverManyRowsHasItsTwoEndsAndTheWholeRowsBetween() {
        val text = text("eins\n\nzwei drei\nvier\nfünf")
        fun letters(start: Int, end: Int) = text.Part(start, end).rows().map { row ->
            text.chars.indices.filter { i -> !text.boxes.isEmpty(i) && row.contains(text.box(i).centerX(), text.box(i).centerY()) }
                .joinToString("") { text.chars[it].toString() }
        }
        assertEquals(listOf("ns", "zwei drei", "vier", "fü"), letters(2, text.chars.length - 2))
        assertEquals(listOf("wei"), letters(7, 10))
        assertEquals(listOf("eins", "zwei"), letters(0, 10))
        assertEquals(emptyList<String>(), letters(4, 6))
    }

    @Test fun whatIsCopiedHasPlainLineBreaksAndWholeWords() {
        assertEquals("ganze Wörter\nund Zeilen", text("gan­ze Wörter\r\nund Zeilen").plain())
    }

    @Test fun theSearchLooksPastCaseAccentsLigaturesAndLineBreaks() {
        val text = text("Die ﬁnale Größe\r\nder Straße, Müller und MÜLLER, wun­derbar, 東京 ３５")
        assertEquals(listOf("ﬁnale"), text.found("FINALE"))
        assertEquals(listOf("Größe\r\nder"), text.found("größe  der"))
        assertEquals(listOf("Müller", "MÜLLER"), text.found("Müller"))
        assertEquals(2, text.found("muller").size)
        assertEquals(listOf("wun­derbar"), text.found("wunderbar"))
        assertEquals(listOf("東京 ３５"), text.found("東京 35"))
        assertEquals(emptyList<String>(), text.found("  "))
        assertEquals(emptyList<String>(), text.found("Strasse"))
    }

    @Test fun theSearchFindsArabicWithAndWithoutItsVowels() =
        assertEquals(listOf("كِتَاب"), text("هذا كِتَاب").found("كتاب"))

    @Test fun theSearchEndsAtItsLimit() = assertEquals(3, text("a".repeat(500)).find("a", 3).size)

    @Test fun onlySpacesAreNoText() {
        assertTrue(text(" \r\n­ ").isBlank)
        assertFalse(text(" x ").isBlank)
    }

    @Test fun aCountOrBoxesThatCannotBeAreRefused() {
        val data = ByteBuffer.allocateDirect(PDF_TEXT_BYTES)
        for (count in listOf(-1, PDF_MAX_CHARS + 1, Int.MAX_VALUE)) {
            assertThrows(IllegalArgumentException::class.java) { PdfText.read(count, data) }
        }
        assertThrows(IllegalArgumentException::class.java) { PdfText.read(1, ByteBuffer.allocateDirect(10)) }
        // The process may write the edges the wrong way round.
        val units = data.duplicate().order(java.nio.ByteOrder.nativeOrder()).asCharBuffer()
        listOf(0, 65535, 0, 0, 0).forEachIndexed { i, v -> units.put(if (i == 0) 0 else PDF_MAX_CHARS + i - 1, if (i == 0) 'x' else v.toChar()) }
        val box = PdfText.read(1, data).box(0)
        assertTrue(box.left <= box.right && box.top <= box.bottom)
    }
}
