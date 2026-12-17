/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.audio

import android.content.ComponentName
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.net.Uri
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.view.View
import android.widget.TextView
import androidx.appcompat.widget.Toolbar
import androidx.media3.common.Player
import androidx.media3.session.MediaSessionService
import androidx.recyclerview.widget.RecyclerView
import java.io.File
import java.time.Duration
import me.zhanghai.android.files.R
import me.zhanghai.android.files.player.AudioPlaybackService
import me.zhanghai.android.files.player.AudioPlaybackServicePlayingTest
import me.zhanghai.android.files.testing.useRobolectricApplication
import me.zhanghai.android.files.theme.night.NightModeHelper
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
 * The music player screen connected to the real playback service: a song another app shares plays, the controls drive
 * the session, and the queue sheet lists the songs and plays the one tapped.
 */
@RunWith(RobolectricTestRunner::class)
class AudioPlayerSessionTest {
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
    private val controllers = mutableListOf<ActivityController<AudioPlayerActivity>>()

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
    }

    @After
    fun tearDown() {
        controllers.forEach { runCatching { it.pause().stop().destroy() } }
        runCatching { service.destroy() }
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        wav.delete()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))

    private fun waitFor(what: String, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 20_000
        while (!condition()) {
            check(System.currentTimeMillis() < end) { "timed out: $what" }
            Thread.sleep(10)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(10))
        }
    }

    private fun song(name: String) = Uri.parse("content://$AUTHORITY/$name.wav")

    private fun launchShared(name: String = "Nachtfahrt"): AudioPlayerActivity {
        val intent = AudioPlayerActivity.createSessionIntent(context).setData(song(name))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val controller = Robolectric.buildActivity(AudioPlayerActivity::class.java, intent).setup()
        controllers += controller
        val activity = controller.get()
        waitFor("the song playing") { activity.queuePlayer()?.isPlaying == true }
        return activity
    }

    private fun AudioPlayerActivity.player(): Player = queuePlayer()!!

    private fun AudioPlayerActivity.addSongs(vararg names: String) {
        player().addMediaItems(names.map { AudioPlaybackService.mediaItem(song(it).toString(), "$it.wav") })
        waitFor("the queue") { player().mediaItemCount == names.size + 1 }
        idle()
    }

    private fun AudioPlayerActivity.openQueue(): RecyclerView {
        findViewById<Toolbar>(R.id.toolbar).menu.performIdentifierAction(R.id.actionQueue, 0)
        idle()
        val sheet = supportFragmentManager.findFragmentByTag(PlayerQueueSheet.TAG) as PlayerQueueSheet
        val list = (sheet.requireView() as android.view.ViewGroup).getChildAt(1) as RecyclerView
        list.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(4000, View.MeasureSpec.EXACTLY)
        )
        list.layout(0, 0, 1080, 4000)
        return list
    }

    private fun RecyclerView.row(position: Int): View {
        measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(4000, View.MeasureSpec.EXACTLY)
        )
        layout(0, 0, 1080, 4000)
        return findViewHolderForAdapterPosition(position)!!.itemView
    }

    private fun RecyclerView.titles(): List<String> =
        (0 until adapter!!.itemCount).map { row(it).findViewById<TextView>(R.id.title).text.toString() }

    @Test
    fun aSharedSongPlaysAndTheScreenShowsIt() {
        val activity = launchShared()
        waitFor("the title") { activity.findViewById<TextView>(R.id.title).text.toString() == "Nachtfahrt.wav" }
        assertEquals(activity.getString(R.string.audio_player_pause), activity.findViewById<View>(R.id.playPause).contentDescription)
        // A shared song is not Ordo's file: no tags to edit, nothing to delete.
        val menu = activity.findViewById<Toolbar>(R.id.toolbar).menu
        assertFalse(menu.findItem(R.id.actionEditTags).isVisible)
        assertFalse(menu.findItem(R.id.actionDelete).isVisible)
    }

    @Test
    fun theControlsDriveTheSession() {
        val activity = launchShared()
        activity.addSongs("Zwei")
        val player = activity.player()
        activity.findViewById<View>(R.id.next).performClick()
        waitFor("the second song") { player.currentMediaItemIndex == 1 }
        // The session grants "previous" a moment after the new index arrives.
        waitFor("previous allowed") { player.isCommandAvailable(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM) }
        activity.findViewById<View>(R.id.previous).performClick()
        waitFor("the first song") { player.currentMediaItemIndex == 0 }
        activity.findViewById<View>(R.id.shuffle).performClick()
        waitFor("shuffle") { player.shuffleModeEnabled }
        waitFor("shuffle shown") { activity.findViewById<View>(R.id.shuffle).isActivated }
        activity.findViewById<View>(R.id.shuffle).performClick()
        waitFor("shuffle off") { !player.shuffleModeEnabled }
        activity.findViewById<View>(R.id.repeat).performClick()
        waitFor("repeat all") { player.repeatMode == Player.REPEAT_MODE_ALL }
        activity.findViewById<View>(R.id.repeat).performClick()
        waitFor("repeat one") { player.repeatMode == Player.REPEAT_MODE_ONE }
        waitFor("repeat one shown") {
            activity.findViewById<View>(R.id.repeat).contentDescription == activity.getString(R.string.audio_player_repeat_one)
        }
        activity.findViewById<View>(R.id.repeat).performClick()
        waitFor("repeat off") { player.repeatMode == Player.REPEAT_MODE_OFF }
        activity.findViewById<View>(R.id.playPause).performClick()
        waitFor("paused") { !player.playWhenReady }
        waitFor("the play button") {
            activity.findViewById<View>(R.id.playPause).contentDescription == activity.getString(R.string.audio_player_play)
        }
    }

    @Test
    fun theQueueSheetListsTheSongsAndATapPlaysOne() {
        val activity = launchShared("Eins")
        activity.addSongs("Zwei", "Drei")
        val list = activity.openQueue()
        assertEquals(3, list.adapter!!.itemCount)
        assertEquals(listOf("Eins.wav", "Zwei.wav", "Drei.wav"), list.titles())
        // Exactly the playing row is marked.
        waitFor("the playing row marked") { (0 until 3).count { list.row(it).isSelected } == 1 }
        assertTrue(list.row(activity.player().currentMediaItemIndex).isSelected)
        list.row(2).performClick()
        waitFor("the third song") { activity.player().currentMediaItemIndex == 2 }
    }

    @Test
    fun theSecondTapDoesNotStackASecondQueue() {
        val activity = launchShared()
        activity.openQueue()
        activity.findViewById<Toolbar>(R.id.toolbar).menu.performIdentifierAction(R.id.actionQueue, 0)
        idle()
        assertEquals(1, activity.supportFragmentManager.fragments.count { it is PlayerQueueSheet })
    }

    companion object {
        private const val AUTHORITY = "test.songs"
        private lateinit var wav: File
    }
}
