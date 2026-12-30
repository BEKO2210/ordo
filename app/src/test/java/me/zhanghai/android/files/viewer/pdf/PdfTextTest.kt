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
        val rows = text.rows(5, 12)
        assertEquals(2, rows.size)
        assertEquals(text.box(5).left, rows[0].left, 0.001f)
        assertEquals(text.box(8).right, rows[0].right, 0.001f)
        assertEquals(text.box(10).left, rows[1].left, 0.001f)
        assertEquals(text.box(11).right, rows[1].right, 0.001f)
        assertTrue(rows[0].bottom <= rows[1].top)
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
