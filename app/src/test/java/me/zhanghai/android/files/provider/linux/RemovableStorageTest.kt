/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.linux

import java.io.File
import java.io.IOException
import java.nio.file.Files
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class RemovableStorageTest {
    @Test
    fun onlyCardsAndSticksAreRemovable() {
        assertTrue(LinuxCopyMove.isRemovable("/storage/6133-6564/DCIM/a.jpg"))
        assertTrue(LinuxCopyMove.isRemovable("/mnt/media_rw/6133-6564/a.jpg"))
        assertFalse(LinuxCopyMove.isRemovable("/storage/emulated/0/a.jpg"))
        assertFalse(LinuxCopyMove.isRemovable("/storage/self/primary/a.jpg"))
        assertFalse(LinuxCopyMove.isRemovable("/data/user/0/app/a.jpg"))
    }

    @Test
    fun syncingAMissingFolderFailsSoAMoveKeepsItsSource() {
        val folder = Files.createTempDirectory("sync").toFile()
        try {
            LinuxCopyMove.syncDirectoryOf(File(folder, "a.jpg").path)
            org.junit.Assert.assertThrows(java.io.IOException::class.java) {
                LinuxCopyMove.syncDirectoryOf(File(folder, "missing/a.jpg").path)
            }
            // A name that is no text cannot be looked up as one: its move goes on, as ever.
            LinuxCopyMove.syncDirectoryOf(File(folder, "caf\uFFFD/a.jpg").path)
        } finally {
            folder.deleteRecursively()
        }
    }
}
