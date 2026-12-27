/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.player

import android.os.Bundle
import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaSession
import java.io.File
import java.time.Duration
import java8.nio.file.spi.FileSystemProvider
import me.zhanghai.android.files.provider.ftp.FtpFileSystemProvider
import me.zhanghai.android.files.provider.sftp.SftpFileSystemProvider
import me.zhanghai.android.files.provider.smb.SmbFileSystemProvider
import me.zhanghai.android.files.provider.webdav.WebDavFileSystemProvider
import me.zhanghai.android.files.testing.RealServer
import me.zhanghai.android.files.testing.RealServerRunner
import me.zhanghai.android.files.testing.useRobolectricApplication
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController

/** Music from a real server whose connection breaks while it plays. */
@RunWith(RealServerRunner::class)
class RealServerPlaybackTest(kind: String) {
    private val server = RealServer(kind)
    private lateinit var controller: ServiceController<AudioPlaybackService>
    private lateinit var player: Player

    @Before
    fun setUp() {
        useRobolectricApplication()
        installTestFileSystem()
        // The player finds a song by its address. Once per JVM.
        listOf(SftpFileSystemProvider, SmbFileSystemProvider, WebDavFileSystemProvider, FtpFileSystemProvider).forEach {
            runCatching { FileSystemProvider.installProvider(it) }
        }
        controller = Robolectric.buildService(AudioPlaybackService::class.java).create()
        shadowOf(Looper.getMainLooper()).idle()
        val own = MediaSession.ControllerInfo.createTestOnlyControllerInfo(
            RuntimeEnvironment.getApplication().packageName, 0, 10_000, 1_000_000, 1, false, Bundle.EMPTY, true
        )
        player = controller.get().onGetSession(own).player
    }

    @After
    fun tearDown() {
        if (::controller.isInitialized) runCatching { controller.destroy() }
        server.close()
    }

    private fun pass(ms: Long) {
        Thread.sleep(10)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
    }

    private fun until(what: String, seconds: Int = 60, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + seconds * 1_000
        while (!condition()) {
            check(System.currentTimeMillis() < end) {
                "timed out: $what (state ${player.playbackState}, error ${player.playerError?.cause}, at " +
                    "${player.currentPosition} of ${player.bufferedPosition} loaded, loading ${player.isLoading})"
            }
            pass(10)
        }
    }

    private fun song(name: String): MediaItem =
        AudioPlaybackService.mediaItem(server.path(name).toUri().toString(), name)

    private fun put(name: String, seconds: Int) =
        File(server.folder, name).writeBytes(AudioPlaybackServicePlayingTest.tone(seconds))

    @Test
    fun musicGoesOnAfterTheWifiWasAwayForAWhile() {
        put("long.wav", 300)
        player.setMediaItem(song("long.wav"))
        player.prepare()
        player.play()
        until("plays") { player.isPlaying }
        server.cutAfter(2_000_000)
        until("runs dry") { !player.isPlaying }
        // Half a minute without a network.
        val back = System.currentTimeMillis() + 30_000
        while (System.currentTimeMillis() < back) pass(10)
        assertNull(player.playerError)
        assertEquals(Player.STATE_BUFFERING, player.playbackState)
        val loaded = player.bufferedPosition
        server.cutAfter(Long.MAX_VALUE)
        // Robolectric's audio output does not start again after it ran dry, so this looks at what is loaded; that the
        // music is heard again was checked on an emulator whose network was off for 90 s.
        until("loads again") { player.bufferedPosition > loaded + 10_000 }
        assertNull(player.playerError)
    }

    @Test
    fun aServerThatIsAwayFromTheStartIsReportedSoon() {
        put("song.wav", 5)
        player.setMediaItem(song("song.wav"))
        server.cutAfter(0)
        player.prepare()
        player.play()
        until("error") { player.playerError != null }
        assertEquals(Player.STATE_IDLE, player.playbackState)

        // Also for a song that was heard before and is picked again.
        server.cutAfter(Long.MAX_VALUE)
        player.prepare()
        until("plays") { player.isPlaying }
        server.cutAfter(0)
        server.drop()
        player.setMediaItem(song("song.wav"))
        player.prepare()
        until("second error", seconds = 20) { player.playerError != null }
    }

    @Test
    fun aSongThatIsGoneIsSkippedAtOnce() {
        put("song.wav", 300)
        player.setMediaItems(listOf(song("gone.wav"), song("song.wav")))
        val errors = mutableListOf<Int>()
        player.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                errors += error.errorCode
            }
        })
        val start = System.currentTimeMillis()
        player.prepare()
        player.play()
        until("next song") { player.isPlaying && player.currentMediaItemIndex == 1 }
        assertEquals(listOf(PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND), errors)
        assertTrue("took ${System.currentTimeMillis() - start} ms", System.currentTimeMillis() - start < 2_500)
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun kinds() = RealServer.KINDS
    }
}
