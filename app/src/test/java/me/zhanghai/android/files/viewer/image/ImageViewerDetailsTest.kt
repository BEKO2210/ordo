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
}
