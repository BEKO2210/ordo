/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.text

import android.net.Uri
import java.net.IDN

/** A link of a text from anyone, as it is asked about: [host] is where it leads, whatever the rest of the address looks like. */
internal class TextLink(val uri: Uri, val address: String, val host: String?) {
    companion object {
        /** Null for an address that cannot be shown as it is, or leads nowhere a browser or mail app goes. */
        fun of(address: String): TextLink? {
            if (UNSEEN.containsMatchIn(address)) return null
            val uri = Uri.parse(address).normalizeScheme()
            if (uri.scheme == "mailto") return TextLink(uri, address, null)
            if (uri.scheme != "http" && uri.scheme != "https") return null
            val host = uri.host?.takeIf { it.isNotEmpty() } ?: return null
            if (host.all { it.code < 128 }) return TextLink(uri, address, host)
            // Letters of other scripts can look like Latin ones: the name the network knows tells them apart.
            val ascii = try { IDN.toASCII(host, IDN.ALLOW_UNASSIGNED) } catch (e: IllegalArgumentException) { return null }
            return TextLink(uri, address, "$ascii ($host)")
        }

        fun isUnseen(address: String): Boolean = address.isEmpty() || UNSEEN.containsMatchIn(address)

        // Same as in utils/text-editor/src/preview.js: controls, what turns text around or has no width, spaces; and "\", which a browser reads as "/".
        private val UNSEEN = Regex("""[\p{C}\p{Z}\\\\]""")
    }
}
