/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.pdf

import android.graphics.RectF
import android.net.Uri
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.CharBuffer

internal const val PDF_LINK_BYTES = 128 * 1024

/** The rest of a list whose entries do not fit where they should is not read. */
private fun CharBuffer.word(length: Int): String? =
    if (length > remaining()) null else CharArray(length).also { get(it) }.concatToString()

/** A part of a page that leads to [page], from 0, or to [address], which has passed [safeAddress]. */
internal class PdfPageLink(val place: RectF, val page: Int?, val address: String?) {
    companion object {
        /** What the isolated process wrote (ordopdf.c, links); one that leads nowhere is left out. */
        fun read(count: Int, data: ByteBuffer, pages: Int): List<PdfPageLink> {
            val units = data.order(ByteOrder.nativeOrder()).asCharBuffer()
            val links = mutableListOf<PdfPageLink>()
            for (i in 0 until count) {
                if (units.remaining() < 6) break
                val (left, top, right, bottom) = List(4) { units.get().code / 65535f }
                val page = units.get().code - 1
                val address = units.word(units.get().code) ?: break
                val target = page.takeIf { it in 0 until pages }
                val safe = if (target == null) safeAddress(address) else null
                if (left < right && top < bottom && (target != null || safe != null)) {
                    links += PdfPageLink(RectF(left, top, right, bottom), target, safe)
                }
            }
            return links
        }

        /** Only the web and mail, and only plain ASCII without spaces or backslashes, which programs read differently; everything else leads nowhere. */
        fun safeAddress(address: String): String? {
            if (address.any { it.code !in 0x21..0x7E || it == '\\' }) return null
            val uri = Uri.parse(address).normalizeScheme()
            return when (uri.scheme) {
                "http", "https" -> uri.toString().takeIf { !uri.host.isNullOrEmpty() }
                // Subject, copies and attachments are not the document's to choose.
                "mailto" -> uri.encodedSchemeSpecificPart.substringBefore('?').takeIf { '@' in it }?.let { "mailto:$it" }
                else -> null
            }
        }
    }
}

/** An entry of the table of contents; [page] is null when it leads nowhere. */
internal class PdfHeading(val level: Int, val title: String, val page: Int?) {
    companion object {
        /** See ordopdf.c, outline. */
        fun read(count: Int, data: ByteBuffer, pages: Int): List<PdfHeading> {
            val units = data.order(ByteOrder.nativeOrder()).asCharBuffer()
            val headings = mutableListOf<PdfHeading>()
            for (i in 0 until count) {
                if (units.remaining() < 3) break
                val level = units.get().code.coerceAtMost(15)
                val page = (units.get().code - 1).takeIf { it in 0 until pages }
                val title = units.word(units.get().code) ?: break
                headings += PdfHeading(level, title.map { if (it < ' ') ' ' else it }.joinToString("").trim(), page)
            }
            return headings
        }
    }
}
