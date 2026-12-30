/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.pdf

import java.io.FileDescriptor
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** ordopdf.c with the real PDFium of the same version, built for this computer (buildPdfiumHost). */
class PdfiumTest {
    @get:Rule val folder = TemporaryFolder()

    private fun <T> open(bytes: ByteArray, use: (Long) -> T): T {
        val file = folder.newFile().apply { writeBytes(bytes) }
        return RandomAccessFile(file, "r").use { input ->
            val document = PdfiumNative.open(input.fd.number())
            try { use(document) } finally { if (document != 0L) PdfiumNative.close(document) }
        }
    }

    private fun size(document: Long, page: Int) =
        PdfiumNative.openPage(document, page).let { (it ushr 32).toInt() to it.toInt() }

    /** The page's pixels as 0xRRGGBBAA by x and y. */
    private fun draw(document: Long, width: Int, height: Int, color: Int = -1): (Int, Int) -> String {
        val pixels = ByteBuffer.allocateDirect(width * height * 4)
        assertTrue(PdfiumNative.draw(document, pixels, width, height, color))
        return { x, y -> "%08x".format(pixels.getInt((y * width + x) * 4)) }
    }

    @Test fun pagesAreCountedAndMeasuredAsTheyAreShown() = open(
        pdf(page(""), page("", "/Rotate 90"), page("", "/CropBox [10 20 60 100]"), page("", "/MediaBox [0 0 .2 .2]"))
    ) {
        assertEquals(4, PdfiumNative.pageCount(it))
        assertEquals(listOf(100 to 200, 200 to 100, 50 to 80, 1 to 1), (0..3).map { page -> size(it, page) })
        assertEquals(0L, PdfiumNative.openPage(it, 4))
        assertEquals(0L, PdfiumNative.openPage(it, -1))
    }

    @Test fun aPageIsDrawnWithItsColoursTheRightWayUp() = open(pdf(page(RED_TOP_LEFT), page(RED_TOP_LEFT, "/Rotate 90"))) {
        size(it, 0)
        val upright = draw(it, 50, 100)
        assertEquals("ff0000ff", upright(2, 2))
        assertEquals("ffffffff", upright(47, 2))
        assertEquals("ffffffff", upright(2, 97))
        size(it, 1)
        val turned = draw(it, 100, 50)
        assertEquals("ffffffff", turned(2, 2))
        assertEquals("ff0000ff", turned(97, 2))
    }

    @Test fun theBackgroundKeepsRedAndBlueApart() = open(pdf(page(""))) {
        size(it, 0)
        assertEquals("112233ff", draw(it, 10, 20, 0xFF112233.toInt())(5, 5))
    }

    @Test fun aFieldWithoutAPictureOfItsOwnStillShowsItsValue() = open(FORM) {
        size(it, 0)
        val pixel = draw(it, 200, 400)
        assertTrue((20 until 180).any { x -> (300 until 380).any { y -> pixel(x, y) != "ffffffff" } })
    }

    @Test fun aPageIsDrawnOnceAndOnlyIntoEnoughMemory() = open(pdf(page(""))) {
        val pixels = ByteBuffer.allocateDirect(10 * 20 * 4 - 1)
        assertFalse(PdfiumNative.draw(it, pixels, 10, 20, -1))
        size(it, 0)
        for ((width, height) in listOf(10 to 20, 0 to 5, 5 to -1, Int.MAX_VALUE to Int.MAX_VALUE)) {
            assertFalse(PdfiumNative.draw(it, pixels, width, height, -1))
        }
        draw(it, 10, 20)
        assertFalse(PdfiumNative.draw(it, ByteBuffer.allocateDirect(800), 10, 20, -1))
    }

    @Test fun damagedAndEncryptedFilesDoNotOpen() {
        val good = pdf(page(RED_TOP_LEFT))
        open(good) { assertNotEquals(0L, it) }
        for (bytes in listOf(ByteArray(0), "%PDF-1.4\nnot a pdf".toByteArray(), good.copyOf(40), ENCRYPTED)) {
            open(bytes) { assertEquals(0L, it) }
        }
        assertEquals(0L, PdfiumNative.open(-1))
    }

    private fun text(document: Long, page: Int): PdfText {
        val out = ByteBuffer.allocateDirect(PDF_TEXT_BYTES)
        return PdfText.read(PdfiumNative.text(document, page, out, PDF_MAX_CHARS), out)
    }

    @Test fun theBoxesLieAroundTheLettersOnUprightAndTurnedPages() = open(
        pdf(page(HELLO, FONT), page(HELLO, "$FONT /Rotate 90"), page(HELLO, "$FONT /CropBox [0 100 100 200]"))
    ) {
        for (page in 0..2) {
            val (width, height) = size(it, page).let { (w, h) -> w * 4 to h * 4 }
            val pixel = draw(it, width, height)
            val text = text(it, page)
            assertEquals("page $page", "HHH HHH", text.chars)
            val shown = PixelBoxes(text, width, height)
            for (y in 0 until height) for (x in 0 until width) if (pixel(x, y) != "ffffffff") {
                assertTrue("page $page: ink at $x, $y is in no box", shown.contains(x, y))
            }
            for (i in text.chars.indices) if (text.chars[i] != ' ') {
                assertTrue("page $page: box $i is empty", shown.pixels(i).any { (x, y) -> pixel(x, y) != "ffffffff" })
            }
        }
    }

    @Test fun aWordDividedAtTheEndOfALineIsOneWord() =
        open(pdf(page("BT /F 12 Tf 10 150 Td (wonder-) Tj 0 -14 Td (ful day) Tj ET", FONT))) {
            val text = text(it, 0)
            assertEquals("wonderful day", text.plain())
            assertEquals(1, text.find("Wonderful", 10).size)
        }

    @Test fun textStaysWithinItsRoomAndAPageWithoutAnyHasNone() = open(pdf(page(HELLO, FONT), page(RED_TOP_LEFT))) {
        val out = ByteBuffer.allocateDirect(3 * 10)
        assertEquals(3, PdfiumNative.text(it, 0, out, 3))
        assertEquals(-1, PdfiumNative.text(it, 0, out, 4))
        assertEquals(-1, PdfiumNative.text(it, 0, out, 0))
        assertEquals(-1, PdfiumNative.text(it, 2, out, 3))
        assertTrue(text(it, 1).isBlank)
        // Reading the text of a page leaves none open to draw.
        size(it, 0)
        text(it, 1)
        assertFalse(PdfiumNative.draw(it, ByteBuffer.allocateDirect(800), 10, 20, -1))
    }

    /** Boxes without RectF, which plain Java does not have. */
    private class PixelBoxes(private val text: PdfText, private val width: Int, private val height: Int) {
        fun pixels(i: Int): List<Pair<Int, Int>> = edges(i).let { (l, t, r, b) -> (t..b).flatMap { y -> (l..r).map { x -> x to y } } }
        fun contains(x: Int, y: Int) = text.chars.indices.any { i -> edges(i).let { (l, t, r, b) -> x in l..r && y in t..b } }
        private fun edges(i: Int) = text.edges(i).let { (l, t, r, b) ->
            listOf((l * width).toInt() - 1, (t * height).toInt() - 1, (r * width).toInt() + 1, (b * height).toInt() + 1)
                .mapIndexed { k, v -> v.coerceIn(0, (if (k % 2 == 0) width else height) - 1) }
        }
    }

    private companion object {
        const val HELLO = "BT /F 12 Tf 10 150 Td (HHH HHH) Tj ET"
        const val FONT = "/Resources << /Font << /F << /Type /Font /Subtype /Type1 /BaseFont /Helvetica >> >> >>"
        const val RED_TOP_LEFT = "1 0 0 rg 0 150 50 50 re f"
        const val FIELD = "/Type /Annot /Subtype /Widget /FT /Tx /T (a) /V (WWWW) /DA (/Helv 24 Tf 0 g) /Rect [10 10 90 50]"
        val FORM = pdf(
            page("", "/Annots [<< $FIELD /F 4 >>]"),
            root = "/AcroForm << /Fields [] /NeedAppearances true /DR << /Font << /Helv << /Type /Font /Subtype /Type1 " +
                "/BaseFont /Helvetica >> >> >> /DA (/Helv 24 Tf 0 g) >>"
        )
        val ENCRYPTED = pdf(
            page(""), trailer = "/Encrypt << /Filter /Standard /V 1 /R 2 /P -4 /O <${"41".repeat(32)}> /U <${"42".repeat(32)}> >> " +
                "/ID [<00> <00>]"
        )
    }
}

/** The number behind an open file, which Java keeps to itself. */
private fun FileDescriptor.number(): Int {
    val access = Class.forName("jdk.internal.access.SharedSecrets").getMethod("getJavaIOFileDescriptorAccess").invoke(null)
    return Class.forName("jdk.internal.access.JavaIOFileDescriptorAccess").getMethod("get", FileDescriptor::class.java)
        .invoke(access, this) as Int
}

/** Dictionary entries and contents of a page of 100 by 200 points. */
internal fun page(contents: String, entries: String = ""): Pair<String, String> =
    (if ("/MediaBox" in entries) entries else "/MediaBox [0 0 100 200] $entries") to contents

/** A small valid PDF. */
internal fun pdf(vararg pages: Pair<String, String>, root: String = "", trailer: String = ""): ByteArray {
    val kids = pages.indices.joinToString(" ") { "${3 + 2 * it} 0 R" }
    val objects = listOf("<< /Type /Catalog /Pages 2 0 R $root >>", "<< /Type /Pages /Count ${pages.size} /Kids [$kids] >>") +
        pages.flatMapIndexed { i, (entries, contents) ->
            listOf(
                "<< /Type /Page /Parent 2 0 R /Contents ${4 + 2 * i} 0 R $entries >>",
                "<< /Length ${contents.length} >>\nstream\n$contents\nendstream"
            )
        }
    val text = StringBuilder("%PDF-1.7\n")
    val offsets = objects.mapIndexed { i, body -> text.length.also { text.append("${i + 1} 0 obj\n$body\nendobj\n") } }
    val start = text.length
    text.append("xref\n0 ${objects.size + 1}\n0000000000 65535 f \n")
    offsets.forEach { text.append("%010d 00000 n \n".format(it)) }
    text.append("trailer\n<< /Size ${objects.size + 1} /Root 1 0 R $trailer >>\nstartxref\n$start\n%%EOF\n")
    return text.toString().toByteArray(Charsets.ISO_8859_1)
}
