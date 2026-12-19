/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.image

import java.io.FileNotFoundException
import java.io.IOException
import java8.nio.file.NoSuchFileException
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageMissingFileTest {
    @Test
    fun aMissingFileAnywhereInTheChainIsMissing() {
        assertTrue(isMissingFile(NoSuchFileException("/sdcard/a.jpg")))
        assertTrue(isMissingFile(IllegalStateException("decode", FileNotFoundException("/sdcard/a.jpg"))))
    }

    @Test
    fun otherErrorsKeepTheirText() {
        assertFalse(isMissingFile(IOException("broken")))
    }
}
