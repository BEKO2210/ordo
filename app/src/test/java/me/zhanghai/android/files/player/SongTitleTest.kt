/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SongTitleTest {
    @Test
    fun aTagWithNothingToSeeIsNoTitle() {
        for (tag in listOf(null, "", "   ", "\t\n", "\u0000\u0000", "﻿", "​ ", "ㅤ")) {
            assertNull("\"$tag\"", visibleTitle(tag))
            assertEquals("07 Nachtfahrt", songTitle(tag, "/Music/07 Nachtfahrt.mp3"))
        }
    }

    @Test
    fun aTitleLosesOnlyTheBlanksAroundIt() {
        assertEquals("Nacht fahrt", visibleTitle(" \u0000Nacht fahrt﻿\n"))
        for (title in listOf("7", "…", "?", "夜", "ليل", "🎵")) assertEquals(title, songTitle(title, "/Music/a.mp3"))
    }

    @Test
    fun aFileWithoutANameBeforeItsEndingKeepsTheEnding() {
        assertEquals(".mp3", songTitle("", "/Music/.mp3"))
        assertEquals("song", songTitle(null, "/Music/song"))
    }
}
