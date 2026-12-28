/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageAiDownloadSpaceTest {
    @Test
    fun spaceCoversDownloadAndPrivateCopy() {
        assertEquals(2 * 183_123_818L + 50_000_000L, spaceForDownloadAndCopy(183_123_818L))
        assertTrue(spaceForDownloadAndCopy(100L) > 100L + 50_000_000L)
    }
}
