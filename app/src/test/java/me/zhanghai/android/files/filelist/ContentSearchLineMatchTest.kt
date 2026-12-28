/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

class ContentSearchLineMatchTest {
    @Test
    fun findsAMatchInsideAHugeSingleLine() {
        val needle = "ordo-find-me"
        val line = "x".repeat(100_000) + needle + "y".repeat(1000)
        val search = ContentSearch(needle, useRegex = false, searchContent = true)
        assertTrue(search.contentMatches(ByteArrayInputStream(line.toByteArray())))
    }

    @Test
    fun missesWhenHugeLineHasNoNeedle() {
        val search = ContentSearch("ordo-missing", useRegex = false, searchContent = true)
        val line = "z".repeat(100_000)
        assertFalse(search.contentMatches(ByteArrayInputStream(line.toByteArray())))
    }
}
