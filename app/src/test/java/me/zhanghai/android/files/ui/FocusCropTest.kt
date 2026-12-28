/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FocusCropTest {
    @Test
    fun portraitKeepsTheUpperThirdWhileLandscapeKeepsTheMiddle() {
        assertEquals(FocusCropTransform(1f, 0f, -50f), focusCropTransform(100, 300, 100, 100))
        assertEquals(FocusCropTransform(1f, -100f, 0f), focusCropTransform(300, 100, 100, 100))
        assertEquals(FocusCropTransform(2f, 0f, 0f), focusCropTransform(100, 150, 200, 300))
    }

    @Test
    fun focusIsClampedSoNoEmptyEdgeAppears() {
        val crop = focusCropTransform(100, 120, 100, 100)
        assertEquals(0f, crop.y)
        for (height in 1..1000) {
            val transform = focusCropTransform(100, height, 200, 150)
            assertTrue(transform.x <= 0f && transform.y <= 0f)
            assertTrue(transform.x + 100 * transform.scale >= 200f - 0.001f)
            assertTrue(transform.y + height * transform.scale >= 150f - 0.001f)
        }
    }

    @Test
    fun unmeasuredAndMissingImagesHaveAnIdentityTransform() {
        for (sizes in listOf(listOf(0, 100, 50, 50), listOf(100, 0, 50, 50), listOf(100, 100, 0, 50), listOf(100, 100, 50, 0))) {
            assertEquals(FocusCropTransform(1f, 0f, 0f), focusCropTransform(sizes[0], sizes[1], sizes[2], sizes[3]))
        }
    }
}
