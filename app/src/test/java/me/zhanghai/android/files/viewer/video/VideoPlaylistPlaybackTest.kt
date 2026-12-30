/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.video

import android.content.Intent
import android.os.Looper
import android.view.View
import android.widget.TextView
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import java.io.File
import java.net.URI
import java8.nio.file.Paths
import java8.nio.file.spi.FileSystemProvider
import me.zhanghai.android.files.R
import me.zhanghai.android.files.filejob.NioTestFileSystem
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.testing.useRobolectricApplication
import me.zhanghai.android.files.theme.night.NightModeHelper
import me.zhanghai.android.files.util.valueCompat
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController

@RunWith(RobolectricTestRunner::class)
class VideoPlaylistPlaybackTest {
    @get:Rule val temp = TemporaryFolder()
    private var screen: ActivityController<VideoPlayerActivity>? = null
    private val context get() = RuntimeEnvironment.getApplication()
    private fun path(file: File) = Paths.get(URI.create("nio-test://${file.absolutePath}"))
    private val activity get() = screen!!.get()
    private val player get() = activity.findViewById<PlayerView>(R.id.playerView).player as ExoPlayer
    private lateinit var oldPicture: String
    private lateinit var oldEnd: String
    private lateinit var oldResume: String

    @Before fun setUp() {
        useRobolectricApplication()
        NightModeHelper.initialize(context)
        if (FileSystemProvider.installedProviders().none { it.scheme == "nio-test" }) {
            FileSystemProvider.installProvider(NioTestFileSystem().provider())
        }
        oldPicture = Settings.VIDEO_PICTURE.valueCompat
        oldEnd = Settings.VIDEO_END.valueCompat
        oldResume = Settings.VIDEO_RESUME.valueCompat
        Settings.VIDEO_PICTURE.putValue("off")
        Settings.VIDEO_END.putValue("STOP")
        Settings.VIDEO_RESUME.putValue("ALWAYS")
    }

    @After fun tearDown() {
        screen?.pause()?.stop()?.destroy()
        Settings.VIDEO_PICTURE.putValue(oldPicture)
        Settings.VIDEO_END.putValue(oldEnd)
        Settings.VIDEO_RESUME.putValue(oldResume)
    }

    private fun await(condition: () -> Boolean) {
        val deadline = System.nanoTime() + 20_000_000_000L
        while (!condition()) {
            check(System.nanoTime() < deadline) { "Player state did not arrive" }
            shadowOf(Looper.getMainLooper()).idle()
            Thread.yield()
        }
    }

    private fun films(): List<File> = (0..2).map { index ->
        File(temp.root, "$index.mp4").apply {
            writeBytes(ByteArray(1000))
            VideoResumeStore(context).write(
                VideoResumeStore.key(path(this).toUri().toString(), length(), lastModified()),
                30_000L + index * 10_000, 120_000L)
        }
    }

    private fun launch(files: List<File>, start: Int = 0, shuffle: Boolean = false) {
        val intent = Intent(context, VideoPlayerActivity::class.java)
        VideoPlayerActivity.putExtras(intent, files.map(::path), start, playlist = true, shuffle = shuffle)
        screen = Robolectric.buildActivity(VideoPlayerActivity::class.java, intent).setup()
        await { activity.findViewById<PlayerView>(R.id.playerView).player != null }
    }

    private fun awaitResumeLookup(file: File) {
        await {
            val keys = VideoPlayerActivity::class.java.getDeclaredField("resumeKeys").apply { isAccessible = true }
                .get(activity) as Map<*, *>
            path(file).toUri().toString() in keys
        }
    }

    private fun traversal(): List<Int> {
        val result = mutableListOf<Int>()
        var index = player.currentTimeline.getFirstWindowIndex(true)
        while (index >= 0) {
            check(result.size < player.mediaItemCount)
            result += index
            index = player.currentTimeline.getNextWindowIndex(index, Player.REPEAT_MODE_OFF, true)
        }
        return result
    }

    @Test fun aSavedListPlaysThroughEvenWhenOrdinaryVideosStopAtTheirEnd() {
        val files = films()
        launch(files)
        assertFalse(player.pauseAtEndOfMediaItems)
        assertEquals(Player.REPEAT_MODE_OFF, player.repeatMode)
        await { player.currentPosition == 30_000L }
        player.seekToNextMediaItem()
        await { player.currentMediaItemIndex == 1 && player.currentPosition == 40_000L }
        assertTrue(player.hasPreviousMediaItem())
        player.seekToNextMediaItem()
        await { player.currentMediaItemIndex == 2 && player.currentPosition == 50_000L }
        assertFalse(player.hasNextMediaItem())
    }

    @Test fun shuffleStartsEveryVideoAtZeroAndKeepsItsWholeOrderAcrossRotation() {
        val files = films()
        launch(files, start = 1, shuffle = true)
        awaitResumeLookup(files[1])
        assertEquals(0L, player.currentPosition)
        assertFalse(activity.findViewById<View>(R.id.resumePill).isShown)
        val order = traversal()
        assertEquals(1, order.first())
        assertEquals(listOf(0, 1, 2), order.sorted())
        for (index in order.drop(1)) {
            player.seekToNextMediaItem()
            await { player.currentMediaItemIndex == index }
            awaitResumeLookup(files[index])
            assertEquals(0L, player.currentPosition)
        }
        screen!!.recreate()
        await { activity.findViewById<PlayerView>(R.id.playerView).player != null }
        assertTrue(player.shuffleModeEnabled)
        assertEquals(order, traversal())
        assertEquals(order.last(), player.currentMediaItemIndex)
        assertFalse(player.pauseAtEndOfMediaItems)
    }

    @Test fun repeatAllAndRepeatOneUseMusicModesWithoutResumingTheNextVideo() {
        val files = films()
        launch(files)
        await { player.currentPosition == 30_000L }
        activity.findViewById<View>(R.id.repeat).performClick()
        assertEquals(Player.REPEAT_MODE_ALL, player.repeatMode)
        // Said in words: off and all share one symbol.
        assertEquals(context.getString(R.string.audio_player_repeat_all),
            activity.findViewById<TextView>(R.id.hint).text.toString())
        player.seekToDefaultPosition(2)
        awaitResumeLookup(files[2])
        assertEquals(0L, player.currentPosition)
        assertTrue(player.hasNextMediaItem())
        player.seekToNextMediaItem()
        await { player.currentMediaItemIndex == 0 }
        assertEquals(0L, player.currentPosition)
        activity.findViewById<View>(R.id.repeat).performClick()
        assertEquals(Player.REPEAT_MODE_ONE, player.repeatMode)
        screen!!.recreate()
        await { activity.findViewById<PlayerView>(R.id.playerView).player != null }
        assertEquals(Player.REPEAT_MODE_ONE, player.repeatMode)
        activity.findViewById<View>(R.id.repeat).performClick()
        assertEquals(Player.REPEAT_MODE_OFF, player.repeatMode)
        assertFalse(player.pauseAtEndOfMediaItems)
    }

    @Test fun aRepeatModeChangedThroughTheSessionSurvivesRotation() {
        launch(films())
        player.repeatMode = Player.REPEAT_MODE_ALL
        screen!!.recreate()
        await { activity.findViewById<PlayerView>(R.id.playerView).player != null }
        assertEquals(Player.REPEAT_MODE_ALL, player.repeatMode)
        assertFalse(player.pauseAtEndOfMediaItems)
    }
}
