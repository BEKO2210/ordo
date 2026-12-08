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
        // Phone grid: 2x1, 4x1, 2x2, 2x4 and 4x2.
        for (sizes in listOf(MUSIC_SIZES, AUDIOBOOK_SIZES)) {
            assertEquals(WidgetSize.SMALL, pickSize(sizes, 140f, 60f))
            assertEquals(WidgetSize.ROW, pickSize(sizes, 330f, 70f))
            assertEquals(WidgetSize.SQUARE, pickSize(sizes, 160f, 180f))
            assertEquals(WidgetSize.TALL, pickSize(sizes, 160f, 320f))
            assertEquals(WidgetSize.WIDE, pickSize(sizes, 330f, 180f))
            assertEquals(WidgetSize.BIG, pickSize(sizes, 330f, 260f))
        }
        // Galaxy Tab S9 Ultra sizes reported by One UI (07.12.2026).
        assertEquals(WidgetSize.BIG, pickSize(MUSIC_SIZES, 640f, 280f))
        assertEquals(WidgetSize.BIG, pickSize(AUDIOBOOK_SIZES, 640f, 280f))
        assertEquals(WidgetSize.BIG, pickSize(MUSIC_SIZES, 800f, 500f))
        assertEquals(WidgetSize.BIG, pickSize(AUDIOBOOK_SIZES, 800f, 500f))
        // Too low for a tall card: a row, not a clipped card; smaller than every layout: the smallest.
        assertEquals(WidgetSize.ROW, pickSize(MUSIC_SIZES, 330f, 120f))
        assertEquals(WidgetSize.ROW, pickSize(AUDIOBOOK_SIZES, 330f, 145f))
        assertEquals(WidgetSize.SMALL, pickSize(MUSIC_SIZES, 80f, 30f))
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
