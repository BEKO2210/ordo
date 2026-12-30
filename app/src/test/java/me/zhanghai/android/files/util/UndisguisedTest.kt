/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UndisguisedTest {
    private fun shown(name: String) = name.undisguised().removeSurrounding("\u2066", "\u2069")

    @Test
    fun signsThatTurnBreakOrHideAreShown() {
        for (code in (0x202A..0x202E) + (0x2066..0x2069) + listOf(0x200E, 0x200F, 0x061C, 0x2028, 0x2029, 0x200B, 0xFEFF, 0xE0041) +
            (0x00..0x1F) + (0x7F..0x9F)) {
            assertEquals(code.toString(16), "rechnung\uFFFDfdp.apk", shown("rechnung${String(Character.toChars(code))}fdp.apk"))
        }
    }

    @Test
    fun anHonestNameStaysAsItIsButStandsAlone() {
        for (name in listOf("a.pdf", "Übung 1 (2).txt", "写真.jpg", "صورة.png", "\uD83D\uDC69\u200D\uD83D\uDCBB.png", "می\u200Cخواهم.txt")) {
            assertEquals("\u2066$name\u2069", name.undisguised())
        }
    }

    @Test
    fun aLongNameKeepsItsEnding() {
        val long = shown("invoice.pdf" + " ".repeat(200) + ".apk")
        assertTrue(long, long.startsWith("invoice.pdf") && long.endsWith(".apk") && '…' in long)
        assertEquals(101, long.length)
        // Never half an emoji.
        val emoji = shown("\uD83D\uDE00".repeat(120) + ".apk")
        assertFalse(emoji, Regex("[\\uD800-\\uDBFF](?![\\uDC00-\\uDFFF])").containsMatchIn(emoji))
        assertTrue(emoji.endsWith(".apk"))
    }
}
