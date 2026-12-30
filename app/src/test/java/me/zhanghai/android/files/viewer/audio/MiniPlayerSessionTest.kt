/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.audio

import android.content.ComponentName
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.net.Uri
import android.os.Looper
import android.os.ParcelFileDescriptor
import me.zhanghai.android.files.app.AppActivity
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.Player
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import java.io.File
import java.time.Duration
import java8.nio.file.Paths
import me.zhanghai.android.files.vault.VaultTraces
import me.zhanghai.android.files.viewer.text.TextMemory
import me.zhanghai.android.files.R
import me.zhanghai.android.files.databinding.MusicMiniPlayerBinding
import me.zhanghai.android.files.player.AudioPlaybackService
import me.zhanghai.android.files.player.AudioPlaybackServicePlayingTest
import me.zhanghai.android.files.player.PlaybackStateStore
import me.zhanghai.android.files.testing.busyWorkers
import me.zhanghai.android.files.testing.useRobolectricApplication
import me.zhanghai.android.files.theme.night.NightModeHelper
import me.zhanghai.android.files.settings.Settings
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.android.controller.ServiceController

/**
 * The mini player bar of Ordo Music on the real playback service: what it shows for the song in the session, its
 * buttons, the saved queue while the session is empty, and the closable bar that ends playback.
 */
@RunWith(RobolectricTestRunner::class)
class MiniPlayerSessionTest {
    class SongProvider : ContentProvider() {
        override fun onCreate() = true
        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor =
            ParcelFileDescriptor.open(wav, ParcelFileDescriptor.MODE_READ_ONLY)
        override fun getType(uri: Uri) = "audio/wav"
        override fun query(uri: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?) = null
        override fun insert(uri: Uri, values: ContentValues?) = null
        override fun delete(uri: Uri, s: String?, a: Array<String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, s: String?, a: Array<String>?) = 0
    }

    private val context = RuntimeEnvironment.getApplication()
    private lateinit var service: ServiceController<AudioPlaybackService>
    /** The app's own theme set-up, as every screen hosting the bar has it. */
    class HostActivity : AppActivity()

    private lateinit var activityController: ActivityController<HostActivity>
    private lateinit var views: MusicMiniPlayerBinding
    private val players = mutableListOf<MiniPlayer>()
    private val shown = mutableListOf<MiniPlayer.Now?>()

    @Before
    fun setUp() {
        useRobolectricApplication()
        NightModeHelper.initialize(context)
        wav = File.createTempFile("song", ".wav").apply { writeBytes(AudioPlaybackServicePlayingTest.tone(seconds = 30)) }
        Robolectric.setupContentProvider(SongProvider::class.java, AUTHORITY)
        service = Robolectric.buildService(AudioPlaybackService::class.java).create()
        val component = ComponentName(context, AudioPlaybackService::class.java)
        val binder = service.get().onBind(Intent(MediaSessionService.SERVICE_INTERFACE).setComponent(component))
        shadowOf(context).setComponentNameAndServiceForBindService(component, binder)
        activityController = Robolectric.buildActivity(HostActivity::class.java).setup()
        views = MusicMiniPlayerBinding.inflate(activityController.get().layoutInflater)
        activityController.get().setContentView(views.root)
        views.root.isVisible = false
    }

    @After
    fun tearDown() {
        players.forEach { runCatching { it.stop() } }
        runCatching { activityController.pause().stop().destroy() }
        runCatching { service.destroy() }
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        wav.delete()
    }

    private fun waitFor(what: String, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 20_000
        while (!condition()) {
            check(System.currentTimeMillis() < end) { "timed out: $what\n${busyWorkers()}" }
            Thread.sleep(10)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(10))
        }
    }

    private fun sessionPlayer(): Player {
        val own = MediaSession.ControllerInfo.createTestOnlyControllerInfo(
            context.packageName, 0, 10_000, 1_000_000, 1, false, android.os.Bundle.EMPTY, true
        )
        return service.get().onGetSession(own)!!.player
    }

    private fun play(vararg names: String): Player {
        val player = sessionPlayer()
        player.setMediaItems(names.map { AudioPlaybackService.mediaItem("content://$AUTHORITY/$it.wav", it) })
        player.prepare()
        player.play()
        waitFor("playing") { player.isPlaying }
        return player
    }

    private fun miniPlayer(
        closable: Boolean = false,
        saved: PlaybackStateStore.State? = null,
        lookup: (String?) -> MusicSong? = { null }
    ): MiniPlayer {
        val activity = activityController.get()
        return MiniPlayer(activity, activity.lifecycleScope, views, closable, lookup, { saved }) { shown += it }
            .also { players += it; it.start() }
    }

    @Test
    fun vaultMoveAdvancesThePlayingMiniPlayerAfterRename() {
        val path = Paths.get(wav.path)
        val changed = path.resolveSibling("new.wav")
        val session = sessionPlayer()
        // The provider supplies real WAV data. The queue uses Ordo's path as its media ID.
        val first = AudioPlaybackService.mediaItem("content://$AUTHORITY/secret.wav", "Secret")
            .buildUpon().setMediaId(path.toUri().toString()).build()
        session.setMediaItems(listOf(first, AudioPlaybackService.mediaItem("content://$AUTHORITY/other.wav", "Other")))
        session.prepare()
        session.play()
        miniPlayer(closable = true)
        waitFor("first song") { session.isPlaying && views.miniTitle.text.toString() == "Secret" }
        TextMemory.moved(path, changed)
        VaultTraces(changed).remove()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, session.mediaItemCount)
        waitFor("next song") { session.isPlaying && views.miniTitle.text.toString() == "Other" }
    }

    @Test
    fun thePlayingSongShowsWithItsControls() {
        val session = play("Nachtfahrt", "Zweites")
        val bar = miniPlayer()
        waitFor("the bar") { views.root.isVisible && views.miniTitle.text.toString() == "Nachtfahrt" }
        assertEquals(context.getString(R.string.audio_player_unknown_artist), views.miniArtist.text.toString())
        assertEquals(
            context.getString(R.string.music_now_playing, "Nachtfahrt", views.miniArtist.text),
            views.root.contentDescription
        )
        assertEquals(context.getString(R.string.audio_player_pause), views.playPause.contentDescription)
        assertTrue(views.next.isEnabled)
        assertEquals("Nachtfahrt", shown.last()!!.title.toString())

        views.next.performClick()
        waitFor("the next song") { session.currentMediaItemIndex == 1 }
        waitFor("its title") { views.miniTitle.text.toString() == "Zweites" }
        assertFalse(views.next.isEnabled)
        views.playPause.performClick()
        waitFor("paused") { !session.playWhenReady }
        waitFor("the play button") { views.playPause.contentDescription == context.getString(R.string.audio_player_play) }
        assertTrue(bar.controller != null)
    }

    /** The song's own title tag holds nothing to see: the bar and the notification name the file, as without a tag. */
    @Test
    fun aTitleThatShowsNothingGivesWayToTheFileName() {
        val session = sessionPlayer()
        val item = AudioPlaybackService.mediaItem("content://$AUTHORITY/Nachtfahrt.wav", "Nachtfahrt.wav")
        session.setMediaItem(
            item.buildUpon().setMediaMetadata(item.mediaMetadata.buildUpon().setTitle("\uFEFF ").build()).build()
        )
        session.prepare()
        session.play()
        waitFor("playing") { session.isPlaying }
        miniPlayer()
        waitFor("the bar") { views.root.isVisible && views.miniTitle.text.toString() == "Nachtfahrt.wav" }
        // Lock screen and quick settings read these.
        assertNull(session.mediaMetadata.title)
        assertEquals("Nachtfahrt.wav", session.mediaMetadata.displayTitle.toString())
        waitFor("the notification") { shadowOf(service.get()).lastForegroundNotification != null }
        assertEquals(
            "Nachtfahrt.wav",
            shadowOf(service.get()).lastForegroundNotification.extras.getCharSequence(android.app.Notification.EXTRA_TITLE).toString()
        )
    }

    @Test
    fun aTapOnTheBarOpensThePlayer() {
        play("Nachtfahrt")
        miniPlayer()
        waitFor("the bar") { views.root.isVisible }
        views.root.performClick()
        val started = shadowOf(activityController.get()).nextStartedActivity
        assertEquals(AudioPlayerActivity::class.java.name, started.component!!.className)
    }

    @Test
    fun theLibrarysTagsWinOverTheFileName() {
        Settings.DESIGN.putValue("golden")
        try {
            play("track01")
            val song = MusicSong(
                path = "/sdcard/Music/track01.wav", title = "Morgenlicht", artist = "Ensemble", album = "Platte",
                albumId = 1, durationMs = 30_000, track = 1, mimeType = "audio/wav", artUri = null
            )
            miniPlayer(lookup = { song })
            waitFor("the bar") { views.miniTitle.text.toString() == "Morgenlicht" }
            assertEquals("Ensemble", views.miniArtist.text.toString())
            // What the cover is painted from: the title in the new design.
            assertEquals("Morgenlicht", shown.last()!!.album)
        } finally {
            Settings.DESIGN.putValue("classic")
        }
    }

    @Test
    fun anEmptySessionShowsTheSavedQueuePaused() {
        sessionPlayer()
        val saved = PlaybackStateStore.State(listOf("file:///sdcard/Music/a.mp3", "file:///sdcard/Music/b.mp3"), 1, 5_000)
        miniPlayer(saved = saved)
        waitFor("the bar") { views.root.isVisible }
        assertEquals("b.mp3", views.miniTitle.text.toString())
        assertEquals(context.getString(R.string.audio_player_play), views.playPause.contentDescription)
        assertFalse(views.next.isEnabled)
    }

    @Test
    fun nothingToShowHidesTheBar() {
        sessionPlayer()
        val bar = miniPlayer()
        waitFor("connected") { bar.controller != null }
        assertFalse(views.root.isVisible)
        assertNull(shown.last())
    }

    @Test
    fun theClosableBarEndsPlaybackAndHides() {
        val session = play("Nachtfahrt")
        miniPlayer(closable = true)
        assertTrue(views.close.isVisible)
        assertFalse(views.next.isVisible)
        waitFor("the bar") { views.root.isVisible && views.root.alpha == 1f }
        views.close.performClick()
        waitFor("hidden") { !views.root.isVisible }
        waitFor("the session emptied") { session.mediaItemCount == 0 }
        assertNull(shown.last())
    }

    companion object {
        private const val AUTHORITY = "test.minisongs"
        private lateinit var wav: File
    }
}
