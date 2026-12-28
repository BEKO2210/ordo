/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.video

import me.zhanghai.android.files.player.AudioQueueRequests
import me.zhanghai.android.files.testing.useRobolectricApplication
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java8.nio.file.Paths

/** After a delete the token may still list the removed file; the saved media id must win over the live index. */
@RunWith(RobolectricTestRunner::class)
class VideoLaunchQueueTest {
    @Before
    fun setUp() = useRobolectricApplication()

    @Test
    fun savedMediaIdWinsOverAnIndexThatBelongsToTheShortenedPlaylist() {
        val ids = listOf("file:///a.mp4", "file:///b.mp4", "file:///c.mp4")
        // Deleted A: live playlist is B,C with index 0, but the token still has A,B,C.
        assertEquals(1, VideoPlayerActivity.resolveSavedIndex(ids, savedIndex = 0, savedMediaId = "file:///b.mp4"))
        assertEquals(0, VideoPlayerActivity.resolveSavedIndex(ids, savedIndex = 0, savedMediaId = null))
        assertEquals(2, VideoPlayerActivity.resolveSavedIndex(ids, savedIndex = 99, savedMediaId = "file:///c.mp4"))
    }

    @Test
    fun updatingTheTokenDropsADeletedFilmSoARecreateCannotOpenIt() {
        val a = Paths.get("/Movies/a.mp4")
        val b = Paths.get("/Movies/b.mp4")
        val token = AudioQueueRequests.register(AudioQueueRequests.Request(listOf(a, b), 0))
        AudioQueueRequests.update(token) { request ->
            AudioQueueRequests.Request(
                request.paths.filter { it.toUri().toString() != a.toUri().toString() },
                request.startIndex,
                request.uris
            )
        }
        assertEquals(listOf(b), AudioQueueRequests.from(token)!!.paths)
        AudioQueueRequests.release(token)
        assertNull(AudioQueueRequests.from(token))
    }
}
