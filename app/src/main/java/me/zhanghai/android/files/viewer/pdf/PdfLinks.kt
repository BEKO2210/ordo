/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.pdf

import android.graphics.RectF
import android.net.Uri
import java.net.IDN
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.CharBuffer

internal const val PDF_LINK_BYTES = 128 * 1024
private const val MAX_HEADINGS = 10_000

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

        /**
         * The address as it is shown and as it is opened, letter for letter, or null when it leads nowhere. Only the web and
         * mail; what programs could read differently from what it looks like is refused instead of explained.
         */
        fun safeAddress(address: String): String? {
            // In the file it is a row of bytes; newer programs write UTF-8 into it.
            if (address.any { it > '\u00FF' }) return null
            val text = address.toByteArray(Charsets.ISO_8859_1).toString(Charsets.UTF_8)
            if (text.any { it <= ' ' || it == '\u007F' || it == '\\' || it == '\uFFFD' || it.isWhitespace() || Character.getType(it) in HIDDEN }) return null
            WEB.matchEntire(text)?.destructured?.let { (scheme, host, port, rest) ->
                val name = safeHost(host) ?: return null
                return scheme.lowercase() + "://" + name + port + Uri.encode(rest, "!#$%&'()*+,/:;=?@[]~")
            }
            val mail = text.takeIf { it.startsWith("mailto:", ignoreCase = true) } ?: return null
            // Subject, copies and attachments are not the document's to choose. Whom it goes to is read as a mail app does.
            val recipients = Uri.decode(mail.substring("mailto:".length).substringBefore('?')).split(',')
            if (recipients.size > MAX_RECIPIENTS || !recipients.all(MAIL::matches)) return null
            return "mailto:" + recipients.joinToString(",") { Uri.encode(it, "@") }
        }

        /** Letters of other scripts as the "xn--" that is really asked for; no name that is a number in disguise. */
        private fun safeHost(host: String): String? {
            if (IPV6.matches(host)) return host.lowercase()
            val ascii = try {
                IDN.toASCII(host).lowercase()
            } catch (_: IllegalArgumentException) {
                return null
            }
            if (ascii.length > 253 || !HOST.matches(ascii)) return null
            // Browsers read 0x7f.1 and 2130706433 as 127.0.0.1.
            val last = ascii.removeSuffix(".").substringAfterLast('.')
            val isNumber = last.all(Char::isDigit) || last.startsWith("0x")
            return ascii.takeIf { !isNumber || IPV4.matches(it) }
        }

        // Without a user before the host, which only serves to look like another one, and without a percent sign in it.
        private val WEB = Regex("(https?)://([^/?#@%:\\[\\]]+|\\[[^/?#@%\\[\\]]+])(:[0-9]{1,5}|)([/?#].*|)", RegexOption.IGNORE_CASE)
        private val HOST = Regex("[a-z0-9_-]+(\\.[a-z0-9_-]+)*\\.?")
        private val IPV4 = Regex("((25[0-5]|2[0-4][0-9]|1[0-9]{2}|[1-9]?[0-9])(\\.|$)){4}")
        private val IPV6 = Regex("\\[[0-9A-Fa-f:.]+]")
        private val MAIL = Regex("[A-Za-z0-9.!#$'*+/=^_`{|}~-]{1,64}@[A-Za-z0-9-]+(\\.[A-Za-z0-9-]+)+")
        private const val MAX_RECIPIENTS = 10
        private val HIDDEN = setOf(Character.CONTROL, Character.FORMAT, Character.SURROGATE, Character.PRIVATE_USE, Character.UNASSIGNED).map { it.toInt() }
    }
}

/** An entry of the table of contents; [page] is null when it leads nowhere. */
internal class PdfHeading(val level: Int, val title: String, val page: Int?) {
    companion object {
        /** See ordopdf.c, outline. */
        fun read(count: Int, data: ByteBuffer, pages: Int): List<PdfHeading> {
            val units = data.order(ByteOrder.nativeOrder()).asCharBuffer()
            val headings = mutableListOf<PdfHeading>()
            for (i in 0 until minOf(count, MAX_HEADINGS)) {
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
