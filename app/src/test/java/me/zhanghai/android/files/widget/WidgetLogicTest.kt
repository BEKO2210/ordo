/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.widget

import me.zhanghai.android.files.player.LongFormPositionStore.Entry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WidgetLogicTest {
    @Test
    fun sizesFollowTheLaunchersCells() {
        // 2x1, 4x1, 2x2 and 4x2 on a typical phone grid.
        assertEquals(WidgetSize.SMALL, widgetSize(140f, 60f, MUSIC_LARGE_MIN_HEIGHT_DP))
        assertEquals(WidgetSize.ROW, widgetSize(320f, 60f, MUSIC_LARGE_MIN_HEIGHT_DP))
        assertEquals(WidgetSize.LARGE, widgetSize(140f, 160f, MUSIC_LARGE_MIN_HEIGHT_DP))
        assertEquals(WidgetSize.LARGE, widgetSize(320f, 160f, MUSIC_LARGE_MIN_HEIGHT_DP))
        // Too low for the tall audiobook card: its row layout instead of a clipped card.
        assertEquals(WidgetSize.SMALL, widgetSize(140f, 145f, AUDIOBOOK_LARGE_MIN_HEIGHT_DP))
    }

    @Test
    fun resumeTakesTheNewestUnfinishedLocalBook() {
        val entries = listOf(
            Entry("file:///old.m4b", 600_000L, 3_600_000L, 1L),
            Entry("file:///finished.mp3", 3_595_000L, 3_600_000L, 5L),
            Entry("sftp://server/book.mp3", 600_000L, 3_600_000L, 4L),
            Entry("file:///just-started.mp3", 5_000L, 3_600_000L, 3L),
            Entry("file:///gone.mp3", 600_000L, 3_600_000L, 2L)
        )
        assertEquals("file:///old.m4b", pickResume(entries) { it != "file:///gone.mp3" }?.pathUri)
        assertEquals("file:///gone.mp3", pickResume(entries) { true }?.pathUri)
        assertNull(pickResume(entries) { false })
        assertNull(pickResume(emptyList()) { true })
    }

    @Test
    fun progressAndTime() {
        assertEquals(250, progressPermille(900_000L, 3_600_000L))
        assertEquals(1_000, progressPermille(4_000_000L, 3_600_000L))
        assertEquals(-1, progressPermille(900_000L, 0L))
        assertEquals("15:00 / 1:00:00", positionText(900_000L, 3_600_000L))
        assertEquals("15:00", positionText(900_000L, 0L))
    }

    @Test
    fun folderShowsNewestVisibleFilesAndCountsWithoutHidden() {
        val entries = listOf(
            FolderEntry("b.txt", false, 10L, 1L),
            FolderEntry("Sub", true, 99L, 0L),
            FolderEntry(".nomedia", false, 100L, 0L),
            FolderEntry("a.jpg", false, 50L, 1L),
            FolderEntry("C.pdf", false, 10L, 1L)
        )
        assertEquals(listOf("a.jpg", "b.txt", "C.pdf"), recentFiles(entries, 10).map { it.name })
        assertEquals(listOf("a.jpg"), recentFiles(entries, 1).map { it.name })
        assertEquals(FolderCounts(1, 3), folderCounts(entries))
    }
}
