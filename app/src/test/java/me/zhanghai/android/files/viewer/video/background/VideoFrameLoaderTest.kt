/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.video.background

import java.util.concurrent.ExecutionException
import me.zhanghai.android.files.testing.useRobolectricApplication
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class VideoFrameLoaderTest {
    @Before
    fun setUp() {
        useRobolectricApplication()
    }

    @Test
    fun afterReleaseBitmapLoadsFailWithoutCrashingTheCaller() {
        val loader = VideoFrameLoader(RuntimeEnvironment.getApplication()) { null }
        loader.release()
        val future = loader.decodeBitmap(byteArrayOf(0xFF.toByte(), 0xD8.toByte()))
        assertThrows(ExecutionException::class.java) { future.get() }
    }
}
