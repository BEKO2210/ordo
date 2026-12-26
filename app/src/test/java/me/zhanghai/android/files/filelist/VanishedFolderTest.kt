/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist

import java.io.IOException
import java8.nio.file.NoSuchFileException
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VanishedFolderTest {
    private val dir = "/storage/emulated/0/.trash-storage/Pictures/Test"

    @Test
    fun missingOpenFolderIsVanished() {
        assertTrue(isVanishedFolder(NoSuchFileException(dir), dir))
    }

    @Test
    fun otherFailuresStay() {
        assertFalse(isVanishedFolder(NoSuchFileException("$dir/child.jpg"), dir))
        assertFalse(isVanishedFolder(IOException(dir), dir))
        assertFalse(isVanishedFolder(null, dir))
        val card = "/storage/1A2B-3C4D"
        assertFalse("nothing to see above a card", isVanishedFolder(NoSuchFileException(card), card))
        val onServer = "/storage/backups"
        assertTrue(isVanishedFolder(NoSuchFileException(onServer), onServer, isLocal = false))
        assertTrue(isVanishedFolder(NoSuchFileException("$card/DCIM"), "$card/DCIM"))
    }
}
