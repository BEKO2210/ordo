/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.video.picture

import kotlinx.coroutines.runBlocking
import me.zhanghai.android.files.testing.useRobolectricApplication
import org.junit.After
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class PictureProbeTest {
    @Before
    fun setUp() {
        useRobolectricApplication()
    }

    @After
    fun tearDown() {
        PictureProbe.probeReaderForTest = null
    }

    @Test
    fun aSlowProbeReturnsNullWithoutWaitingForTheRead() {
        PictureProbe.probeReaderForTest = { _, _ ->
            // Like the extractor's native read: an interrupt does not end it.
            val end = System.nanoTime() + 2_000_000_000
            while (System.nanoTime() < end) try { Thread.sleep(20) } catch (_: InterruptedException) {}
            PicturePolicy.Probe(1920, 1080, hdr = false, drm = false)
        }
        val context = RuntimeEnvironment.getApplication()
        val mediaId = "file:///tmp/slow-probe-${System.nanoTime()}.mp4"
        val start = System.currentTimeMillis()
        val probe = runBlocking { PictureProbe.probe(context, mediaId) }
        val elapsed = System.currentTimeMillis() - start
        assertNull(probe)
        assertTrue("timed out on the caller, did not wait for the IO read", elapsed < 1_500)
    }
}
