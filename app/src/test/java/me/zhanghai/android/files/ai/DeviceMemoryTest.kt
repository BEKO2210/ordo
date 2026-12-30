/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ai

import android.app.ActivityManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class DeviceMemoryTest {
    /** What Android reports becomes the size on the box; the limits of the models read the same way. */
    @Test
    fun theSizeOnTheBox() {
        for ((reported, box) in listOf(
            2_800_000_000L to 3, 3_700_000_000L to 4, 3_950_000_000L to 4, 5_500_000_000L to 6, 7_500_000_000L to 8,
            7_900_000_000L to 8, 8_589_934_592L to 8, 10_800_000_000L to 12, 11_500_000_000L to 12, 15_600_000_000L to 16,
            23_000_000_000L to 24, 40_000_000_000L to 38,
            CommandModel.MIN_RAM_SMALL to 8, CommandModel.MIN_RAM to 10
        )) assertEquals("$reported", box, DeviceMemory.boxGigabytes(reported))
    }

    @Test
    fun onlyWhatIsReallyFreeCounts() {
        fun info(free: Long, low: Boolean = false) = ActivityManager.MemoryInfo().apply {
            totalMem = 12_000_000_000L; availMem = free; threshold = 500_000_000L; lowMemory = low
        }
        assertTrue(DeviceMemory.fits(info(3_000_000_000L), 2_500_000_000L))
        assertFalse(DeviceMemory.fits(info(2_999_999_999L), 2_500_000_000L))
        assertFalse(DeviceMemory.fits(info(9_000_000_000L, low = true), 1L))
    }
}
