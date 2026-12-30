/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.text

import android.icu.text.IDNA
import android.net.Uri

/**
 * A link of a text from anyone, as it is asked about. [host] is where it leads, with its port, whatever the rest of the address looks like. [uri] is put
 * together from that host, so what is shown and what is opened cannot differ. Null for a mail address.
 */
internal class TextLink(val uri: Uri, val host: String?) {
    companion object {
        /** Null for an address that leads nowhere a browser or mail app goes, or that could be read in more than one way ([isUnclear]). */
        fun of(address: String): TextLink? {
            if (UNSEEN.containsMatchIn(address)) return null
            if (address.startsWith("mailto:", ignoreCase = true)) return TextLink(Uri.parse(address).normalizeScheme(), null)
            // Taken apart here: Android and browsers do not agree about odd addresses, and these are refused.
            val (scheme, name, port, rest) = ADDRESS.matchEntire(address)?.destructured ?: return null
            val host: String
            var written: String? = null
            if (name.startsWith("[")) {
                host = name.lowercase()
            } else {
                val info = IDNA.Info()
                host = RULES.nameToASCII(name, StringBuilder(), info).toString()
                // Letters of other scripts can look like Latin ones: the name the network knows tells them apart.
                if (info.hasErrors()) return null
                // A browser also takes "2130706433" for an address in numbers, which nobody can read.
                if (NUMBER.matches(host.substringAfterLast('.')) && !IPV4.matches(host)) return null
                if ("xn--" in host) written = RULES.nameToUnicode(host, StringBuilder(), IDNA.Info()).toString()
            }
            return TextLink(Uri.parse("${scheme.lowercase()}://$host$port$rest"), host + port + written?.let { " ($it)" }.orEmpty())
        }

        /** Whether [address] is one for a browser, but hides where it leads. Nothing at all is what the page says for it. */
        fun isUnclear(address: String): Boolean = address.isEmpty() || WEB.containsMatchIn(address)

        // Same as in utils/text-editor/src/preview.js: controls, what turns text around or has no width, spaces; and "\", which a browser reads as "/".
        private val UNSEEN = Regex("""[\p{C}\p{Z}\\]""")
        private val WEB = Regex("^https?:", RegexOption.IGNORE_CASE)

        // No "@": what is written before one looks like the host. No "%": a browser reads it as the sign it stands for.
        private val ADDRESS = Regex("""(https?)://(\[[0-9a-f:.]+]|[^/?#@%:\[\]]+)(:[0-9]{1,5})?([/?#].*)?""", RegexOption.IGNORE_CASE)

        private val NUMBER = Regex("0x[0-9a-f]*|[0-9]+")
        private val IPV4 = Regex("""(0|[1-9][0-9]{0,2})(\.(0|[1-9][0-9]{0,2})){3}""")

        // As browsers make the name the network knows (UTS 46), not by the older rules of java.net.IDN: "faß.de" is another host than "fass.de".
        private val RULES = IDNA.getUTS46Instance(
            IDNA.NONTRANSITIONAL_TO_ASCII or IDNA.NONTRANSITIONAL_TO_UNICODE or IDNA.CHECK_BIDI or IDNA.CHECK_CONTEXTJ or IDNA.USE_STD3_RULES
        )
    }
}
