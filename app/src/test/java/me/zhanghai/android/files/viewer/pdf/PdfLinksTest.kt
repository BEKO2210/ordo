/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.pdf

import android.graphics.RectF
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Links, contents, page shapes and parts of pages, whatever the isolated process reports. */
@RunWith(RobolectricTestRunner::class)
class PdfLinksTest {
    private fun units(vararg values: Any): ByteBuffer {
        val all = values.flatMap { if (it is String) it.map(Char::code) else listOf(it as Int) }
        return ByteBuffer.allocate(all.size * 2).order(ByteOrder.nativeOrder()).apply { all.forEach { putChar(it.toChar()) } }.also { it.rewind() }
    }

    @Test fun onlyTheWebAndMailLeadOutAndNothingIsHidden() {
        for ((address, wanted) in listOf(
            "https://ordo.example/a?b=c#d" to "https://ordo.example/a?b=c#d", "HTTP://ordo.example" to "http://ordo.example",
            "mailto:a@ordo.example?subject=x&attach=/sdcard/a" to "mailto:a@ordo.example"
        )) assertEquals(address, wanted, PdfPageLink.safeAddress(address))
        for (address in listOf(
            "", "ordo.example", "javascript:alert(1)", "file:///sdcard/a.pdf", "content://com.beko2210.ordo/x", "intent://a#Intent;end",
            "tel:110", "https://", "https:///a", "http:ordo", "mailto:", "mailto:?to=a@b", "https://ordo.example/a b", "https://ordo.example\n.evil",
            "https://ordo.example\\@evil.example", "https://оrdo.example", "https://ordo.example/\u202Efdp"
        )) assertNull(address, PdfPageLink.safeAddress(address))
    }

    @Test fun aLinkNeedsAPlaceAndATargetThatExist() {
        val web = "https://a.b"
        val data = units(
            1, 2, 3, 4, 1, 0, // to the first page
            1, 2, 3, 4, 9, 0, // to a page that is not there
            1, 2, 3, 4, 0, web.length, web,
            1, 2, 3, 4, 0, 4, "tel:",
            3, 2, 1, 4, 1, 0, // the wrong way round
            1, 2, 3, 4, 0, 500, "short" // longer than the message
        )
        val links = PdfPageLink.read(1000, data, 3)
        assertEquals(listOf(0 to null, null to web), links.map { it.page to it.address })
        assertEquals(2 / 65535f, links[0].place.top, 0f)
        assertEquals(1, PdfPageLink.read(1, data, 3).size)
        assertEquals(0, PdfPageLink.read(5, units(1, 2, 3), 3).size)
    }

    @Test fun aHeadingKeepsItsWordsAndOnlyAPageThatExists() {
        val headings = PdfHeading.read(99, units(0, 2, 5, "Erste", 700, 9, 3, "a\nb", 1, 1, 60, "zu kurz"), 3)
        assertEquals(listOf(Triple(0, "Erste", 1), Triple(15, "a b", null)), headings.map { Triple(it.level, it.title, it.page) })
    }

    @Test fun aPageOfNoShapeCountsAsA4() {
        val shapes = pdfShapes(units(100, 200, 0, 5, 5, 0, 60000, 1, 1, 60000))
        assertEquals(listOf(2f, 1.414f, 1.414f, 1.414f, 1.414f), shapes.toList())
    }

    @Test fun aPartIsWhatIsSeenAndNeverMoreThanThePage() {
        assertEquals(PdfPart(500, 250, 250, 1000, 1000, 2000), PdfPart.of(RectF(0.25f, 0.5f, 0.75f, 0.625f), 1000f, 2000f))
        assertEquals(PdfPart(1000, 2000, 0, 0, 1000, 2000), PdfPart.of(RectF(-3f, -3f, 3f, 3f), 1000f, 2000f))
        assertNull(PdfPart.of(RectF(1.5f, 0f, 2f, 1f), 1000f, 2000f))
        assertEquals(RectF(0.25f, 0.5f, 0.75f, 0.625f), PdfPart(500, 250, 250, 1000, 1000, 2000).place)
    }
}
