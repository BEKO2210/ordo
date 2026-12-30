/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HiddenFromViewMapTest {
    @Test fun addRemoveMoveDeleteAndCap() {
        val map = HiddenFromViewMap()
        map.add("/a")
        map.add("/a/child")
        assertEquals(setOf("/a", "/a/child"), map.snapshot())
        map.remove("/a")
        assertEquals(setOf("/a/child"), map.snapshot())
        map.move("/a/child", "/b/child")
        assertFalse("/a/child" in map.snapshot())
        assertTrue("/b/child" in map.snapshot())
        map.delete("/b")
        assertTrue(map.snapshot().isEmpty())
    }

    @Test fun refusesNewPathWhenFull() {
        val map = HiddenFromViewMap(limit = 2)
        assertTrue(map.add("/first"))
        assertTrue(map.add("/second"))
        assertFalse(map.add("/third"))
        assertEquals(setOf("/first", "/second"), map.snapshot())
        assertTrue(map.add("/first"))
        assertEquals(setOf("/second", "/first"), map.snapshot())
    }

    @Test fun aSelectionIsHiddenAsAWholeOrNotAtAll() {
        val map = HiddenFromViewMap(limit = 3)
        assertTrue(map.addAll(listOf("/a", "/b")))
        assertFalse(map.addAll(listOf("/c", "/d")))
        assertEquals(setOf("/a", "/b"), map.snapshot())
        assertTrue(map.addAll(listOf("/a", "/c")))
        assertEquals(setOf("/a", "/b", "/c"), map.snapshot())
    }

    @Test fun renameMoveDeleteTrashAndRestoreKeepEntries() {
        val map = HiddenFromViewMap()
        map.add("/storage/emulated/0/Docs/report.pdf")
        map.add("/storage/emulated/0/Docs/.private/secret.txt")
        map.move("/storage/emulated/0/Docs/report.pdf", "/storage/emulated/0/Docs/annual.pdf")
        assertTrue("/storage/emulated/0/Docs/annual.pdf" in map.snapshot())
        map.move(
            "/storage/emulated/0/Docs",
            "/storage/emulated/0/Archive/Docs",
            descendants = true
        )
        assertTrue("/storage/emulated/0/Archive/Docs/annual.pdf" in map.snapshot())
        assertTrue("/storage/emulated/0/Archive/Docs/.private/secret.txt" in map.snapshot())
        map.delete("/storage/emulated/0/Archive/Docs/.private/secret.txt")
        assertFalse("/storage/emulated/0/Archive/Docs/.private/secret.txt" in map.snapshot())
        val trashRoot = "/storage/emulated/0/.OrdoTrash/files"
        map.move("/storage/emulated/0/Archive/Docs/annual.pdf", "$trashRoot/123-report.pdf")
        assertTrue("$trashRoot/123-report.pdf" in map.snapshot())
        map.move("$trashRoot/123-report.pdf", "/storage/emulated/0/Docs/annual.pdf")
        assertTrue("/storage/emulated/0/Docs/annual.pdf" in map.snapshot())
    }

    @Test fun finishDirectoryMoveToExistingTargetDropsSourceOnly() {
        val map = HiddenFromViewMap()
        map.add("/left/item")
        map.add("/right/item")
        map.finishDirectoryMove("/left", "/right", targetCreated = false)
        assertFalse("/left/item" in map.snapshot())
        assertTrue("/right/item" in map.snapshot())
    }
}
