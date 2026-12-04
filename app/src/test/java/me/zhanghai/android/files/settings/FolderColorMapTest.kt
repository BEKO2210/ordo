/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.settings

import org.junit.Assert.*
import org.junit.Test

class FolderColorMapTest {
    @Test fun exactLookupAndResetNeverInherit() {
        val map = FolderColorMap()
        map.set("/parent", "red")
        assertNull(map.snapshot()["/parent/child"])
        map.set("/parent/child", "blue")
        map.set("/parent", null)
        assertEquals(mapOf("/parent/child" to "blue"), map.snapshot())
        map.set("/parent/child", "theme")
        assertTrue(map.snapshot().isEmpty())
        map.set("relative", "red")
        map.set("/invalid", "invalid")
        assertTrue(map.snapshot().isEmpty())
    }

    @Test fun renameMoveTrashRestoreAndPermanentDeleteTrackDescendantsOnlyAtPathBoundaries() {
        val map = FolderColorMap()
        map.set("/a", "red")
        map.set("/a/child", "green")
        map.set("/ab", "blue")
        map.move("/a", "/renamed")
        assertNull(map.snapshot()["/a"])
        assertEquals("green", map.snapshot()["/renamed/child"])
        map.move("/renamed", "/other/renamed")
        map.move("/other/renamed", "/.OrdoTrash/files/123")
        map.move("/.OrdoTrash/files/123", "/restored (1)")
        assertEquals("red", map.snapshot()["/restored (1)"])
        assertEquals("green", map.snapshot()["/restored (1)/child"])
        map.delete("/restored (1)")
        assertEquals(mapOf("/ab" to "blue"), map.snapshot())
    }

    @Test fun partialRecursiveMoveLeavesSkippedChildrenAtSource() {
        val map = FolderColorMap()
        map.set("/a", "red")
        map.set("/a/moved", "blue")
        map.set("/a/skipped", "green")
        map.move("/a/moved", "/b/moved")
        assertEquals("red", map.snapshot()["/a"])
        assertEquals("green", map.snapshot()["/a/skipped"])
        // The parent moves only once its final rmdir succeeds; children were processed individually.
        map.delete("/a/skipped")
        map.move("/a", "/b", descendants = false)
        assertEquals(mapOf("/b/moved" to "blue", "/b" to "red"), map.snapshot())
    }

    @Test fun replacingADirectoryDropsTheOldTargetsColorButMergingPreservesIt() {
        val map = FolderColorMap()
        map.set("/target", "red")
        map.move("/uncolored", "/target")
        assertTrue(map.snapshot().isEmpty())
        map.set("/target", "blue")
        map.move("/uncolored", "/target", descendants = false)
        assertEquals("blue", map.snapshot()["/target"])
        map.move("/target", "/target")
        assertEquals("blue", map.snapshot()["/target"])
    }

    @Test fun oldestIsDroppedAt500AndUpdatingRefreshesItsAge() {
        val map = FolderColorMap()
        repeat(500) { map.set("/folder$it", "blue") }
        map.set("/folder0", "blue")
        map.set("/folder500", "red")
        assertEquals(500, map.snapshot().size)
        assertNull(map.snapshot()["/folder1"])
        assertEquals("blue", map.snapshot()["/folder0"])
        assertEquals("red", map.snapshot()["/folder500"])
    }

    @Test fun pruningOnlyChecksDirectChildrenAndDropsTheirDescendants() {
        val map = FolderColorMap()
        map.set("/parent/gone/child", "blue")
        map.set("/parent/present/child", "red")
        map.set("/elsewhere", "green")
        val checked = mutableListOf<String>()
        map.prune("/parent") { checked += it; it == "/parent/present" }
        assertEquals(listOf("/parent/gone", "/parent/present"), checked)
        assertEquals(mapOf("/parent/present/child" to "red", "/elsewhere" to "green"), map.snapshot())
    }

    @Test fun publicStorageAliasesHaveTheSameKeyWithoutRealpathIo() {
        for (path in listOf("/sdcard/a/", "/storage/self/primary/a", "/storage/emulated/0/a")) {
            assertEquals("/storage/emulated/0/a", FolderColorMap.normalizePath(path, "/storage/emulated/0"))
        }
        assertEquals("/sdcard-other", FolderColorMap.normalizePath("/sdcard-other", "/storage/emulated/0"))
        assertEquals("/", FolderColorMap.normalizePath("/", "/storage/emulated/0"))
    }
}
