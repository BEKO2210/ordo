/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.image

import me.zhanghai.android.files.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** When a drag opens the details, and which names the details' rename takes. */
class ImageViewerDetailsTest {
    @Test
    fun aSwipeUpAtTheFitScaleOpensTheDetails() {
        assertTrue(isDetailsSwipe(dx = 0f, dy = -48f, threshold = 48f, atFitScale = true))
        assertTrue(isDetailsSwipe(dx = 20f, dy = -100f, threshold = 48f, atFitScale = true))
    }

    @Test
    fun aZoomedPictureKeepsTheDragForPanning() {
        assertFalse(isDetailsSwipe(dx = 0f, dy = -300f, threshold = 48f, atFitScale = false))
    }

    @Test
    fun shortDownwardAndSidewaysDragsDoNotOpen() {
        assertFalse(isDetailsSwipe(dx = 0f, dy = -47f, threshold = 48f, atFitScale = true))
        assertFalse(isDetailsSwipe(dx = 0f, dy = 200f, threshold = 48f, atFitScale = true))
        // A diagonal stays a page turn: up must be at least twice the sideways distance.
        assertFalse(isDetailsSwipe(dx = 60f, dy = -100f, threshold = 48f, atFitScale = true))
        assertFalse(isDetailsSwipe(dx = -60f, dy = -100f, threshold = 48f, atFitScale = true))
        assertTrue(isDetailsSwipe(dx = 50f, dy = -100f, threshold = 48f, atFitScale = true))
    }

    @Test
    fun theExtensionIsKept() {
        assertEquals("Holiday.jpg", detailsNewName("Holiday", "jpg"))
        assertEquals("README", detailsNewName("README", ""))
        // Unchanged: the same full name, which the sheet does not rename.
        assertEquals("IMG_1.png", detailsNewName("IMG_1", "png"))
    }

    @Test
    fun emptyAndSlashNamesAreRefused() {
        assertEquals(R.string.file_name_error_empty, detailsNameError("", detailsNewName("", "jpg")))
        assertEquals(R.string.file_name_error_invalid, detailsNameError("a/b", detailsNewName("a/b", "jpg")))
        assertEquals(R.string.file_name_error_invalid, detailsNameError("..", detailsNewName("..", "")))
        assertEquals(R.string.file_name_error_invalid, detailsNameError("x".repeat(260), detailsNewName("x".repeat(260), "jpg")))
        assertNull(detailsNameError("Holiday", detailsNewName("Holiday", "jpg")))
    }

    @Test
    fun theSheetLaidOutAtTopZeroCountsOnlyItsOwnHeight() {
        // The photo shrank to nothing on the S21: the layout pass reported the sheet at top 0.
        assertEquals(1090, visibleSheetHeight(2400, 0, 1090))
        assertEquals(1090, visibleSheetHeight(2400, 1310, 1090))
        assertEquals(400, visibleSheetHeight(2400, 2000, 1090))
        assertEquals(0, visibleSheetHeight(2400, 2500, 1090))
    }

    @Test
    fun aPictureThatFitsAboveTheSheetMovesUpWithoutShrinking() {
        // 2400 tall pager, toolbar to 256, sheet 1090: room 1054 centred at 783.
        assertEquals(1f to -417f, detailsFit(2400f, 256f, 1090f, 720f))
        val (scale, shift) = detailsFit(2400f, 256f, 1090f, 2108f)
        assertEquals(0.5f, scale, 0.001f)
        assertEquals(-417f, shift, 0.001f)
        assertEquals(1f to 0f, detailsFit(2400f, 256f, 0f, 720f))
    }
}
