/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist

import org.junit.Assert.assertEquals
import org.junit.Test

class FirstCharacterTest {
    /** The bubble beside the scroll bar shows it: half an emoji is an empty box. */
    @Test
    fun anEmojiStaysWhole() {
        assertEquals("🎉", "🎉 party.jpg".takeFirstCodePoint())
        assertEquals("a", "abc".takeFirstCodePoint())
        assertEquals("", "".takeFirstCodePoint())
    }
}
