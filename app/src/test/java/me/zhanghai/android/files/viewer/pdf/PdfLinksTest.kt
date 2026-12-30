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

    /** As the bytes of the file come. */
    private fun safe(address: String) = PdfPageLink.safeAddress(address.toByteArray().toString(Charsets.ISO_8859_1))

    @Test fun onlyTheWebAndMailLeadOutAndNothingIsHidden() {
        for ((address, wanted) in listOf(
            "https://ordo.example/a?b=c#d" to "https://ordo.example/a?b=c#d", "HTTP://Ordo.Example" to "http://ordo.example",
            "https://ordo.example:8443/a%20b" to "https://ordo.example:8443/a%20b", "https://ordo.example?q" to "https://ordo.example?q",
            // Letters of another script are shown as what is really asked for.
            "https://оrdo.example/ä" to "https://xn--rdo-red.example/%C3%A4", "https://bücher.example" to "https://xn--bcher-kva.example",
            "https://192.168.2.1/a" to "https://192.168.2.1/a", "http://[::1]:80/" to "http://[::1]:80/",
            "https://ordo.example/a@b" to "https://ordo.example/a@b"
        )) assertEquals(address, wanted, safe(address))
        for (address in listOf(
            "", "ordo.example", "javascript:alert(1)", "file:///sdcard/a.pdf", "content://com.beko2210.ordo/x", "intent://a#Intent;end",
            "tel:110", "https://", "https:///a", "http:ordo", "https:/evil.example", "https://ordo.example/a b", "https://ordo.example\n.evil",
            "https://ordo.example\\@evil.example", "https://ordo.example/\u202Efdp", "https://ordo.example/\u200B",
            // Somebody else's name before the real host, and a host that is only spelled out by whoever opens it.
            "https://ordo.example@evil.example/", "https://ordo.example:pw@evil.example/", "https://%D0%BErdo.example/", "https://ordo%2Eexample/",
            "https://${"a".repeat(150)}@%D0%BErdo.example/${"b".repeat(150)}", "https://a..b", "https://.", "https://ordo.example:port/",
            "https://2130706433/", "https://0x7f.1/", "https://127.1/", "https://192.168.02.1/", "https://${"a".repeat(64)}.example"
        )) assertNull(address, safe(address))
        assertNull(PdfPageLink.safeAddress("https://\u00D0rdo.example"))
    }

    @Test fun aMailGoesOnlyToThoseWhoAreShown() {
        for ((address, wanted) in listOf(
            "mailto:a@ordo.example?subject=x&attach=/sdcard/a&bcc=b@evil.example" to "mailto:a@ordo.example",
            "mailto:a%23b@ordo.example" to "mailto:a%23b@ordo.example",
            "mailto:a+b@ordo.example" to "mailto:a%2Bb@ordo.example",
            "MAILTO:a@ordo.example,b@ordo.example" to "mailto:a@ordo.example,b@ordo.example",
            "mailto:a@ordo.example%2Cb@evil.example" to "mailto:a@ordo.example,b@evil.example"
        )) assertEquals(address, wanted, safe(address))
        for (address in listOf(
            "mailto:", "mailto:?to=a@b.example", "mailto:a@ordo.example%3Fbcc=b@evil.example", "mailto:a@ordo.example%0Ab@evil.example",
            "mailto:a@ordo.example,", "mailto:a", "mailto:a@b@c.example", "mailto:%22a%22@ordo.example", "mailto:" + (1..11).joinToString(",") { "a$it@ordo.example" }
        )) assertNull(address, safe(address))
    }

    @Test fun theContentsEndSomewhere() {
        val many = units(*Array(3 * 20_000) { 0 })
        assertEquals(10_000, PdfHeading.read(20_000, many, 3).size)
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
