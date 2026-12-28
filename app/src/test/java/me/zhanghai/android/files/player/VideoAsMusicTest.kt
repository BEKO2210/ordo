/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.player

import android.os.Bundle
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.Player
import androidx.media3.common.TrackGroup
import androidx.media3.common.Tracks
import androidx.media3.session.MediaSession
import me.zhanghai.android.files.R
import me.zhanghai.android.files.testing.useRobolectricApplication
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.shadows.ShadowToast

@RunWith(RobolectricTestRunner::class)
class VideoAsMusicTest {
    private lateinit var service: ServiceController<AudioPlaybackService>
    private val context get() = RuntimeEnvironment.getApplication()

    @Before fun setUp() {
        useRobolectricApplication()
        ShadowToast.reset()
        service = Robolectric.buildService(AudioPlaybackService::class.java).create()
    }

    @After fun tearDown() { service.destroy() }

    private fun player(): Player {
        val own = MediaSession.ControllerInfo.createTestOnlyControllerInfo(
            context.packageName, 1, android.os.Process.myUid(), 1, 1, false, Bundle.EMPTY, true)
        return service.get().onGetSession(own).player
    }

    private fun listener() = AudioPlaybackService::class.java.getDeclaredField("playerListener")
        .apply { isAccessible = true }.get(service.get()) as Player.Listener

    private fun track(mime: String) = Tracks.Group(
        TrackGroup(Format.Builder().setSampleMimeType(mime).build()), false,
        intArrayOf(C.FORMAT_HANDLED), booleanArrayOf(mime.startsWith("audio/")))

    @Test fun aVideoWithoutSoundPausesAndExplainsWhy() {
        val player = player()
        player.setMediaItems(listOf(AudioPlaybackService.mediaItem("file:///clips/Silent.mp4")))
        player.play()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(player.playWhenReady)
        listener().onTracksChanged(Tracks(listOf(track("video/avc"))))
        assertFalse(player.playWhenReady)
        assertEquals(context.getString(R.string.video_no_audio, "Silent.mp4"), ShadowToast.getTextOfLatestToast())
        player.play()
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(player.playWhenReady)
        listener().onTracksChanged(Tracks(listOf(track("video/avc"), track("audio/mp4a-latm"))))
        player.play()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(player.playWhenReady)
    }

    @Test fun aVideoWithSoundUsesTheAudioQueueAndNeverDecodesItsPicture() {
        val player = player()
        player.setMediaItems(listOf(AudioPlaybackService.mediaItem("file:///clips/Concert.mp4"),
            AudioPlaybackService.mediaItem("file:///music/Song.mp3")))
        player.play()
        shadowOf(Looper.getMainLooper()).idle()
        listener().onTracksChanged(Tracks(listOf(track("video/avc"), track("audio/mp4a-latm"))))
        assertTrue(player.playWhenReady)
        assertTrue(C.TRACK_TYPE_VIDEO in player.trackSelectionParameters.disabledTrackTypes)
        assertTrue(C.TRACK_TYPE_TEXT in player.trackSelectionParameters.disabledTrackTypes)
        assertFalse(C.TRACK_TYPE_AUDIO in player.trackSelectionParameters.disabledTrackTypes)
        assertEquals(2, player.mediaItemCount)
        assertTrue(player.hasNextMediaItem())
        assertEquals(0, ShadowToast.shownToastCount())
    }
}
