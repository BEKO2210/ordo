/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.file

import me.zhanghai.android.files.testing.useRobolectricApplication
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-rUS")
class FileSizeTest {
    @Before
    fun setUp() {
        useRobolectricApplication()
    }

    @Test
    fun aByteCountPastTheIntRangeKeepsThePluralForm() {
        val context = RuntimeEnvironment.getApplication()
        assertEquals("1 byte", FileSize(1).formatInBytes(context))
        assertEquals("2 bytes", FileSize(2).formatInBytes(context))
        // 2^32 + 1 wraps to 1 when the quantity is taken as an Int.
        val wrappedOne = (1L shl 32) + 1
        assertEquals("4,294,967,297 bytes", FileSize(wrappedOne).formatInBytes(context))
    }
}
