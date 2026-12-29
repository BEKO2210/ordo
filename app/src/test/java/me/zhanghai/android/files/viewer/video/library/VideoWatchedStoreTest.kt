/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.video.library

import android.net.Uri
import me.zhanghai.android.files.testing.useRobolectricApplication
import me.zhanghai.android.files.viewer.video.VideoResumeStore
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class VideoWatchedStoreTest {
    @Before
    fun setUp() {
        useRobolectricApplication()
    }

    @Test
    fun progressNearTheEndWritesTheWatchedMarkOnce() {
        val context = RuntimeEnvironment.getApplication()
        val store = VideoWatchedStore(context)
        val uri = Uri.parse("file:///sdcard/Movies/film.mp4")
        val resumeKey = VideoResumeStore.key(uri.toString(), 10_000, 100)
        val hour = 3_600_000L
        store.onProgress(resumeKey, (hour * 0.96).toLong(), hour)
        store.set(store.all().keys, true, nowMs = 1L)
        store.onProgress(resumeKey, (hour * 0.99).toLong(), hour)
        assertEquals(1, store.all().size)
        assertEquals(1L, store.all().values.single())
    }

    @Test
    fun watchingAnEpisodeAgainMovesItsWatchedTimestampForward() {
        val context = RuntimeEnvironment.getApplication()
        val store = VideoWatchedStore(context)
        val uri = Uri.parse("file:///sdcard/Movies/series.mp4")
        val resumeKey = VideoResumeStore.key(uri.toString(), 10_000, 100)
        val hour = 3_600_000L
        store.onProgress(resumeKey, (hour * 0.96).toLong(), hour)
        store.set(store.all().keys, true, nowMs = 1L)

        store.onProgress(resumeKey, hour / 2, hour)
        store.onProgress(resumeKey, (hour * 0.96).toLong(), hour)

        assertEquals(true, store.all().values.single() > 1L)
    }
}
