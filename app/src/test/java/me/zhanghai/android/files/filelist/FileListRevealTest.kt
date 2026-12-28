/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist

import java8.nio.file.Paths
import java8.nio.file.attribute.BasicFileAttributes
import java.text.Collator
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.player.installTestFileSystem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FileListRevealTest {
    init {
        installTestFileSystem()
    }

    private val attributes = object : BasicFileAttributes {
        override fun lastModifiedTime() = java8.nio.file.attribute.FileTime.fromMillis(0)
        override fun lastAccessTime() = lastModifiedTime()
        override fun creationTime() = lastModifiedTime()
        override fun isRegularFile() = true
        override fun isDirectory() = false
        override fun isSymbolicLink() = false
        override fun isOther() = false
        override fun size() = 1L
        override fun fileKey(): Any? = null
    }

    private fun file(path: String, hidden: Boolean = false): FileItem {
        val parsed = Paths.get(path)
        return FileItem(
            parsed, Collator.getInstance().getCollationKey(parsed.fileName.toString()), attributes,
            null, null, hidden, MimeType.GENERIC
        )
    }

    @Test fun scrollDurationStaysBetweenSixAndNineHundredMs() {
        assertEquals(600, FileListRevealTiming.scrollDurationMs(0))
        assertTrue(FileListRevealTiming.scrollDurationMs(5) in 600..900)
        assertEquals(900, FileListRevealTiming.scrollDurationMs(100))
    }

    @Test fun blinkTimingValuesAreFixed() {
        assertEquals(350L, FileListRevealTiming.FADE_IN_MS)
        assertEquals(150L, FileListRevealTiming.HOLD_MS)
        assertEquals(450L, FileListRevealTiming.FADE_OUT_MS)
        assertEquals(200L, FileListRevealTiming.PAUSE_MS)
        assertEquals(1500L, FileListRevealTiming.STEADY_FILL_MS)
    }

    @Test fun farScrollUsesAWaypointBeforeTheTarget() {
        assertNull(revealWaypointIndex(0, 10, 5))
        assertEquals(85, revealWaypointIndex(0, 100, 10))
        assertEquals(25, revealWaypointIndex(40, 10, 10))
    }

    @Test fun centerOffsetPutsTheRowInTheMiddle() {
        assertEquals(120, centerScrollOffset(400, 40, 60, 80))
    }

    @Test fun fullyVisibleMeansInsideTheViewport() {
        assertTrue(isRowFullyVisible(50, 130, 40, 360))
        assertFalse(isRowFullyVisible(30, 130, 40, 360))
        assertFalse(isRowFullyVisible(50, 370, 40, 360))
    }

    @Test fun hiddenFileInFolderIsNotReadyWhenFilteredOut() {
        val visible = listOf(file("/a/visible.txt"))
        val all = listOf(file("/a/visible.txt"), file("/a/.hidden.txt", hidden = true))
        assertEquals(FocusRevealOutcome.HIDDEN, focusRevealOutcome(Paths.get("/a/.hidden.txt"), visible, all))
    }

    @Test fun missingFileIsReported() {
        val files = listOf(file("/a/one.txt"))
        assertEquals(FocusRevealOutcome.MISSING, focusRevealOutcome(Paths.get("/a/gone.txt"), files, files))
    }

    @Test fun visibleTargetIsReady() {
        val files = listOf(file("/a/one.txt"))
        assertEquals(FocusRevealOutcome.READY, focusRevealOutcome(Paths.get("/a/one.txt"), files, files))
    }
}