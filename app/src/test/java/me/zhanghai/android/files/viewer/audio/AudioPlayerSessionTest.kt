/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.audio

import android.content.ComponentName
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.media.AudioDeviceInfo
import android.media.AudioTrack
import android.net.Uri
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.View
import android.widget.TextView
import androidx.annotation.OptIn
import androidx.appcompat.widget.Toolbar
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.core.view.children
import androidx.core.view.isVisible
import androidx.core.os.bundleOf
import java8.nio.file.spi.FileSystemProvider
import me.zhanghai.android.files.filejob.NioTestFileSystem
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import io.mockk.mockk
import java.io.File
import java.lang.reflect.Proxy
import java.time.Duration
import me.zhanghai.android.files.R
import me.zhanghai.android.files.filelist.putPlayerQueue
import me.zhanghai.android.files.player.AudioPlayerCommands
import me.zhanghai.android.files.player.AudioPlaybackService
import me.zhanghai.android.files.player.AudioPlaybackServicePlayingTest
import me.zhanghai.android.files.provider.content.ContentFileSystemProvider
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.testing.assertActions
import me.zhanghai.android.files.testing.busyWorkers
import me.zhanghai.android.files.testing.idleMainUntil
import me.zhanghai.android.files.testing.openMore
import me.zhanghai.android.files.testing.tapAction
import me.zhanghai.android.files.testing.useRobolectricApplication
import me.zhanghai.android.files.theme.night.NightModeHelper
import me.zhanghai.android.files.util.valueCompat
import me.zhanghai.android.files.viewer.FilePlaceStore
import me.zhanghai.android.files.viewer.text.TextMemory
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
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.AudioDeviceInfoBuilder
import org.robolectric.shadows.ShadowAudioTrack
import org.robolectric.shadows.ShadowDialog

/**
 * The music player screen connected to the real playback service: a song another app shares plays, the controls drive
 * the session, and the queue sheet lists the songs and plays the one tapped.
 */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [AudioPlayerSessionTest.ClockedAudioTrack::class])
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
            check(System.currentTimeMillis() < end) { "timed out: $what\n${players()}\n${busyWorkers()}" }
            Thread.sleep(10)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(10))
        }
    }

    /** Where a start stopped: on the screen's side or on the service's. */
    private fun players(): String {
        val player = AudioPlaybackService::class.java.getDeclaredField("player").apply { isAccessible = true }
        return mapOf("screen" to controllers.lastOrNull()?.get()?.queuePlayer(), "service" to player.get(service.get()) as Player)
            .map { (side, it) ->
                "$side: " + it?.run {
                    "playWhenReady $playWhenReady, state $playbackState, suppressed $playbackSuppressionReason, " +
                        "$mediaItemCount songs, error $playerError"
                }
            }.joinToString("\n")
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

    @Test
    fun fileListSelectionPlaysInOrderAfterShuffleAndRepeatOne() {
        if (FileSystemProvider.installedProviders().none { it.scheme == "content" }) {
            FileSystemProvider.installProvider(ContentFileSystemProvider)
        }
        val player = launchShared().player()
        player.shuffleModeEnabled = true
        player.repeatMode = Player.REPEAT_MODE_ONE
        waitFor("the old modes") { player.shuffleModeEnabled && player.repeatMode == Player.REPEAT_MODE_ONE }
        val paths = listOf("first", "second").map { java8.nio.file.Paths.get(java.net.URI.create(song(it).toString())) }
        val intent = Intent(context, AudioPlayerActivity::class.java)
        intent.putPlayerQueue(paths, 0, playlist = true)
        controllers += Robolectric.buildActivity(AudioPlayerActivity::class.java, intent).setup()
        waitFor("the selection") { player.mediaItemCount == 2 }
        assertFalse(player.shuffleModeEnabled)
        assertEquals(Player.REPEAT_MODE_OFF, player.repeatMode)
        assertEquals(1, player.nextMediaItemIndex)
    }

    private fun AudioPlayerActivity.lyricsView(): PlayerLyricsView {
        fun find(view: View): PlayerLyricsView? {
            if (view is PlayerLyricsView) return view
            if (view is android.view.ViewGroup) for (i in 0 until view.childCount) find(view.getChildAt(i))?.let { return it }
            return null
        }
        return find(window.decorView)!!
    }

    private fun AudioPlayerActivity.addSongs(vararg names: String) {
        player().addMediaItems(names.map { AudioPlaybackService.mediaItem(song(it).toString(), "$it.wav") })
        waitFor("the queue") { player().mediaItemCount == names.size + 1 }
        idle()
    }

    private fun AudioPlayerActivity.openQueue(): RecyclerView {
        findViewById<Toolbar>(R.id.toolbar).openMore().tapAction(R.id.actionQueue)
        idle()
        val sheet = supportFragmentManager.findFragmentByTag(PlayerQueueSheet.TAG) as PlayerQueueSheet
        val list = (sheet.requireView() as android.view.ViewGroup).children.last() as RecyclerView
        list.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(4000, View.MeasureSpec.EXACTLY)
        )
        list.layout(0, 0, 1080, 4000)
        return list
    }

    private fun clickInSheet(text: String) {
        val root = ShadowDialog.getLatestDialog()!!.window!!.decorView
        fun find(view: View): View? = when {
            view is TextView && view.text.toString() == text -> view
            view is android.view.ViewGroup -> (0 until view.childCount)
                .firstNotNullOfOrNull { find(view.getChildAt(it)) }
            else -> null
        }
        var view = checkNotNull(find(root)) { "no \"$text\" in the sheet" }
        while (!view.isClickable) view = view.parent as View
        view.performClick()
        idle()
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
    fun aServerThatGoesAwayWhileItPlaysIsNamed() {
        val activity = launchShared()
        val text = context.getString(R.string.video_network_reconnecting)
        fun shown(): Boolean = arrayListOf<View>().also {
            activity.window.decorView.findViewsWithText(it, text, View.FIND_VIEWS_WITH_TEXT)
        }.isNotEmpty()
        fun player(uri: String, state: Int) = Proxy.newProxyInstance(
            Player::class.java.classLoader, arrayOf(Player::class.java)
        ) { _, method, _ ->
            when (method.name) {
                "getCurrentMediaItem" -> AudioPlaybackService.mediaItem(uri, "song")
                "getPlaybackState" -> state
                "getPlayWhenReady" -> true
                "isPlaying" -> false
                "getCurrentPosition" -> 5_000L
                else -> error(method.name)
            }
        } as Player
        fun after(seconds: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(seconds))
        activity.player().pause()
        waitFor("the pause") { !activity.player().playWhenReady }
        idle()

        activity.updateReconnecting(player("file:///sdcard/song.mp3", Player.STATE_BUFFERING))
        after(4)
        assertFalse(shown())
        activity.updateReconnecting(player("smb://nas/song.mp3", Player.STATE_BUFFERING))
        // A short wait is no news.
        after(2)
        assertFalse(shown())
        after(2)
        assertTrue(shown())
        activity.updateReconnecting(player("smb://nas/song.mp3", Player.STATE_READY))
        after(1)
        assertFalse(shown())
    }

    @Test
    fun aSharedSongPlaysAndTheScreenShowsIt() {
        val activity = launchShared()
        waitFor("the title") { activity.findViewById<TextView>(R.id.title).text.toString() == "Nachtfahrt.wav" }
        assertEquals(activity.getString(R.string.audio_player_pause), activity.findViewById<View>(R.id.playPause).contentDescription)
        // A shared song is not Ordo's file: no tags to edit, nothing to delete.
        activity.findViewById<Toolbar>(R.id.toolbar).openMore().apply {
            assertActions(R.id.actionQueue)
            dismiss()
        }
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

    // ShadowAudioTrack counts every frame written as already played. Even launchShared can miss
    // playback before it pauses, seeks or changes the queue. Limit the 44.1 kHz WAV to the test clock.
    @Implements(AudioTrack::class)
    class ClockedAudioTrack : ShadowAudioTrack() {
        private var startMs = SystemClock.elapsedRealtime()

        @Implementation
        override fun flush() {
            super.flush()
            startMs = SystemClock.elapsedRealtime()
        }

        @Implementation
        override fun getPlaybackHeadPosition(): Int {
            val frames = (SystemClock.elapsedRealtime() - startMs) * 44_100 / 1_000
            return minOf(super.getPlaybackHeadPosition(), frames.toInt())
        }
    }

    /** #632: the playing song could not be taken out, so the queue was never empty. */
    @Test
    fun clearingTheQueueTakesThePlayingSongTooAndUndoBringsAllBack() {
        val design = Settings.DESIGN.valueCompat
        val player = service.get().onGetSession(mockk(relaxed = true)).player
        val second = song("Zwei").toString()
        try {
            for (name in listOf("classic", "golden")) {
                Settings.DESIGN.putValue(name)
                val activity = launchShared("Eins")
                activity.addSongs("Zwei", "Drei")
                activity.player().seekTo(1, 5_000L)
                waitFor("the second song on screen and in the service") {
                    activity.player().run { currentMediaItemIndex == 1 && isPlaying } &&
                        player.currentMediaItem?.mediaId == second && player.isPlaying && player.currentPosition >= 5_000L
                }
                val list = activity.openQueue()

                // Check which song the service actually removed after the fade, separately from Undo.
                var removed: Player.PositionInfo? = null
                val listener = object : Player.Listener {
                    override fun onPositionDiscontinuity(
                        oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int
                    ) {
                        if (reason == Player.DISCONTINUITY_REASON_REMOVE) removed = oldPosition
                    }
                }
                player.addListener(listener)
                clickInSheet(context.getString(R.string.music_queue_clear))
                waitFor("an empty queue") { activity.player().mediaItemCount == 0 }
                player.removeListener(listener)
                assertEquals("$name at clear", second, removed?.mediaItem?.mediaId)
                val undo = context.getString(R.string.trash_undo_action)
                waitFor("the way back") { sheetTexts().containsAll(listOf(context.getString(R.string.music_queue_cleared), undo)) }
                assertEquals(0, list.adapter!!.itemCount)
                assertFalse(activity.isFinishing)

                clickInSheet(undo)
                waitFor("the queue again") { activity.player().run { mediaItemCount == 3 && isPlaying } }
                assertEquals(name, second, player.currentMediaItem?.mediaId)
                assertEquals(name, 1, activity.player().currentMediaItemIndex)
                assertTrue(activity.player().currentPosition >= 5_000L)
                assertEquals(listOf("Eins.wav", "Zwei.wav", "Drei.wav"), list.titles())

                clickInSheet(context.getString(R.string.music_queue_clear))
                waitFor("empty once more") { activity.player().mediaItemCount == 0 && undo in sheetTexts() }
                (activity.supportFragmentManager.findFragmentByTag(PlayerQueueSheet.TAG) as PlayerQueueSheet).dialog!!.cancel()
                idle()
                assertTrue("$name: an empty player closes", activity.isFinishing)
                controllers.removeAt(controllers.lastIndex).pause().stop().destroy()
            }
        } finally {
            Settings.DESIGN.putValue(design)
        }
    }

    @Test
    fun undoSurvivesRotationWithTheQueueSheetOpen() {
        val activity = launchShared("Eins")
        activity.addSongs("Zwei")
        activity.openQueue()
        clickInSheet(context.getString(R.string.music_queue_clear))
        val undo = context.getString(R.string.trash_undo_action)
        waitFor("undo") { undo in sheetTexts() }
        val controller = controllers.single()
        controller.recreate()
        val restored = controller.get()
        waitFor("the sheet and controller") { restored.queuePlayer() != null && undo in sheetTexts() }
        assertFalse(restored.isFinishing)
        clickInSheet(undo)
        waitFor("both songs playing again") { restored.player().run { mediaItemCount == 2 && isPlaying } }
    }

    private fun sheetTexts(): List<String> {
        fun texts(view: View): List<String> = when (view) {
            is TextView -> listOf(view.text.toString())
            is android.view.ViewGroup -> view.children.flatMap { texts(it) }.toList()
            else -> emptyList()
        }
        return texts(ShadowDialog.getLatestDialog()!!.window!!.decorView)
    }

    /** #631: a cross named "Close" read as the end of the music; it only leads back to the list. */
    @Test
    fun theButtonAtTheTopLeadsBackAndTheMusicPlaysOn() {
        val design = Settings.DESIGN.valueCompat
        try {
            for (name in listOf("classic", "golden")) {
                Settings.DESIGN.putValue(name)
                // Both designs share a service. The previous song can still be playing while the new one loads.
                val activity = launchShared(name)
                val player = service.get().onGetSession(mockk(relaxed = true)).player
                val id = song(name).toString()
                waitFor("$name playing in the service") { player.currentMediaItem?.mediaId == id && player.isPlaying }
                val toolbar = activity.findViewById<Toolbar>(R.id.toolbar)
                assertEquals(name, context.getString(R.string.video_player_back), toolbar.navigationContentDescription)
                assertEquals(name, R.drawable.expand_more_icon_24dp, shadowOf(toolbar.navigationIcon).createdFromResId)
                (0 until toolbar.childCount).map(toolbar::getChildAt)
                    .single { it.contentDescription == toolbar.navigationContentDescription }.performClick()
                assertTrue(name, activity.isFinishing)
                controllers.removeAt(controllers.lastIndex).pause().stop().destroy()
                idle()
                assertEquals(name, id, player.currentMediaItem?.mediaId)
                assertTrue(name, player.isPlaying)
            }
        } finally {
            Settings.DESIGN.putValue(design)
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
    fun aTitleThatShowsNothingGivesWayToTheFileName() {
        val activity = launchShared("Eins")
        val item = AudioPlaybackService.mediaItem(song("Zwei").toString(), "Zwei.wav")
        activity.player().addMediaItem(
            item.buildUpon().setMediaMetadata(item.mediaMetadata.buildUpon().setTitle("\uFEFF ").build()).build()
        )
        waitFor("the queue") { activity.player().mediaItemCount == 2 }
        assertEquals(listOf("Eins.wav", "Zwei.wav"), activity.openQueue().titles())
        activity.player().seekToNextMediaItem()
        waitFor("the title") { activity.findViewById<TextView>(R.id.title).text.toString() == "Zwei.wav" }
    }

    @Test
    fun favouritingAnOpenSongAfterARenameUsesItsNewName() {
        val activity = launchShared()
        val old = java8.nio.file.Paths.get(wav.path)
        val renamed = File(wav.parent, "renamed-${wav.name}")
        val lists = PlaylistStore.music()
        try {
            val menu = activity.findViewById<Toolbar>(R.id.toolbar).menu
            activity.player().setMediaItem(AudioPlaybackService.mediaItem(old.toUri().toString()))
            waitFor("the favourite button") { menu.findItem(R.id.actionFavorite).isVisible }
            assertTrue(wav.renameTo(renamed))
            TextMemory.moved(old, java8.nio.file.Paths.get(renamed.path))
            FilePlaceStore.drain()
            menu.performIdentifierAction(R.id.actionFavorite, 0)
            waitFor("a favourite") { lists.read(PlaylistStore.FAVORITES_FILE).isNotEmpty() }
            assertEquals(listOf(renamed.path), lists.read(PlaylistStore.FAVORITES_FILE))
        } finally {
            lists.delete(PlaylistStore.FAVORITES_FILE)
            renamed.delete()
        }
    }

    @Test
    fun aSidecarLrcOffersTheLyricsAndBackClosesThem() {
        if (FileSystemProvider.installedProviders().none { it.scheme == "nio-test" }) {
            FileSystemProvider.installProvider(NioTestFileSystem().provider())
        }
        val folder = java.nio.file.Files.createTempDirectory("lyrics").toFile()
        val song = File(folder, "Lied.wav").apply { writeBytes(wav.readBytes()) }
        File(folder, "Lied.lrc").writeText("[00:00.50]Erste Zeile\n[00:20.00]Zweite Zeile")
        val activity = launchShared()
        val player = activity.player()
        // Read through a test file system: Ordo's own Linux provider needs Android's native code.
        player.setMediaItem(AudioPlaybackService.mediaItem("nio-test://${song.absolutePath}"))
        player.prepare()
        player.play()
        val toolbar = activity.findViewById<Toolbar>(R.id.toolbar)
        waitFor("the lyrics offered") { activity.findViewById<View>(R.id.lyricsChip).isVisible }
        toolbar.openMore().tapAction(R.id.actionLyrics)
        idle()
        val lyrics = activity.lyricsView()
        assertTrue(lyrics.isVisible)
        val lines = (lyrics.getChildAt(0) as RecyclerView).adapter!!
        assertEquals(2, lines.itemCount)
        activity.onBackPressedDispatcher.onBackPressed()
        idle()
        assertFalse(activity.isFinishing)
        waitFor("the lyrics closed") { !lyrics.isVisible }
        folder.deleteRecursively()
    }

    @Test
    fun theSleepTimerFromTheSoundSheetRunsInTheSession() {
        val intent = AudioPlayerActivity.withSoundSheet(
            AudioPlayerActivity.createSessionIntent(context).setData(song("Abend"))
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
            sleepTimer = true
        )
        val controller = Robolectric.buildActivity(AudioPlayerActivity::class.java, intent).setup()
        controllers += controller
        val activity = controller.get()
        waitFor("the song playing") { activity.queuePlayer()?.isPlaying == true }
        val sheet = activity.supportFragmentManager.findFragmentByTag(AudioSoundSettingsSheet.TAG) as AudioSoundSettingsSheet
        val fifteen = sheet.requireView().findViewById<com.google.android.material.button.MaterialButton>(R.id.sleepOption1)
        fifteen.performClick()
        var status: AudioPlayerActivity.SoundStatus? = null
        waitFor("the timer running") {
            activity.querySoundStatus { status = it }
            status?.sleepActive == true
        }
        assertEquals(15, status!!.sleepMinutes)
        assertFalse(status!!.sleepAtEndOfTrack)
        waitFor("the button checked") { fifteen.isChecked }
        // "Off" ends it again.
        sheet.requireView().findViewById<View>(R.id.sleepOption0).performClick()
        status = null
        waitFor("the timer off") {
            activity.querySoundStatus { status = it }
            status?.sleepActive == false
        }
    }

    @Test
    fun theSpeedChoiceSetsThreeTimesAndKeepsItForTheNextSong() {
        val saved = me.zhanghai.android.files.player.AudioSettingsStore.read()
        try {
            me.zhanghai.android.files.player.AudioSettingsStore.write(saved.copy(speed = 1f))
            val activity = launchShared()
            val player = activity.player()
            player.pause()
            waitFor("paused") { !player.isPlaying }
            val button = activity.findViewById<MaterialButton>(R.id.speed)
            assertEquals("1×", button.text.toString())

            button.performClick()
            idle()
            assertTrue(ShadowDialog.getLatestDialog()?.isShowing == true)
            clickInSheet("3×")
            idleMainUntil { player.playbackParameters.speed == 3f && button.text.toString() == "3×" }
            assertTrue(button.isActivated)
            assertEquals(
                activity.getString(
                    R.string.audio_sound_picture,
                    activity.getString(R.string.audio_sound_speed),
                    "3×"
                ),
                button.contentDescription.toString()
            )
            assertEquals(3f, me.zhanghai.android.files.player.AudioSettingsStore.read().speed, 0f)

            activity.addSongs("Danach")
            player.seekToNextMediaItem()
            idleMainUntil { player.currentMediaItem?.mediaMetadata?.displayTitle?.toString() == "Danach.wav" }
            assertEquals(3f, player.playbackParameters.speed, 0f)
        } finally {
            me.zhanghai.android.files.player.AudioSettingsStore.write(saved)
        }
    }

    @Test
    fun speedChangesFromTheSoundSheetAndControllerKeepButtonAndRemainingTimeRight() {
        val saved = me.zhanghai.android.files.player.AudioSettingsStore.read()
        try {
            me.zhanghai.android.files.player.AudioSettingsStore.write(saved.copy(speed = 1f))
            val activity = launchShared()
            val player = activity.player()
            player.pause()
            waitFor("paused") { !player.isPlaying }
            // Not on the edge of a second: 45 ms of play before the pause made 8.00 s left into 7.98.
            player.seekTo(9_500L)
            val button = activity.findViewById<MaterialButton>(R.id.speed)
            val remaining = activity.findViewById<TextView>(R.id.remaining)
            idleMainUntil { remaining.text.toString() == "−0:20" }
            assertEquals("1×", button.text.toString())
            assertFalse(button.isActivated)

            player.setPlaybackSpeed(3f)
            idleMainUntil { button.text.toString() == "3×" && remaining.text.toString() == "−0:06" }
            assertTrue(button.isActivated)
            assertEquals(3f, me.zhanghai.android.files.player.AudioSettingsStore.read().speed, 0f)

            activity.findViewById<Toolbar>(R.id.toolbar).menu
                .performIdentifierAction(R.id.actionSound, 0)
            idle()
            val sheet = activity.supportFragmentManager
                .findFragmentByTag(AudioSoundSettingsSheet.TAG) as AudioSoundSettingsSheet
            val option6 = sheet.requireView().findViewById<MaterialButton>(R.id.speedOption6)
            // The player tells of a change before the service has stored it: the sheet must not read the old one.
            sheet.refreshSettings(2.5f)
            assertTrue(option6.isChecked)
            assertEquals(3f, me.zhanghai.android.files.player.AudioSettingsStore.read().speed, 0f)
            player.setPlaybackSpeed(2.5f)
            idleMainUntil { option6.isChecked && button.text.toString() == "2.5×" &&
                remaining.text.toString() == "−0:08" }
            sheet.requireView().findViewById<View>(R.id.speedOption4).performClick()
            idleMainUntil { player.playbackParameters.speed == 1.5f && button.text.toString() == "1.5×" &&
                remaining.text.toString() == "−0:13" }
            sheet.dismissNow()

            player.setPlaybackSpeed(1f)
            idleMainUntil { button.text.toString() == "1×" && !button.isActivated &&
                remaining.text.toString() == "−0:20" }
        } finally {
            me.zhanghai.android.files.player.AudioSettingsStore.write(saved)
        }
    }

    @OptIn(UnstableApi::class)
    @Test
    fun bitPerfectShowsOneTimesDimmedAndExplainsWhySpeedIsOff() {
        val activity = launchShared()
        val session = AudioPlaybackService::class.java.getDeclaredField("mediaSession")
            .apply { isAccessible = true }.get(service.get()) as MediaSession
        session.setSessionExtras(
            bundleOf(AudioPlayerCommands.EXTRA_SONG_BIT_PERFECT to true)
        )
        val button = activity.findViewById<MaterialButton>(R.id.speed)
        idleMainUntil {
            button.text.toString() == "1×" &&
                button.contentDescription?.toString() == activity.getString(R.string.audio_player_speed_bit_perfect_off)
        }
        assertFalse(button.isActivated)
        assertTrue(button.alpha < 1f)
        assertEquals(activity.getString(R.string.audio_player_speed_bit_perfect_off), button.contentDescription.toString())

        button.performClick()
        idle()
        assertTrue(activity.textView(R.string.audio_sound_bypassed) != null)
    }

    @Test
    fun theSecondTapDoesNotStackASecondQueue() {
        val activity = launchShared()
        activity.openQueue()
        activity.findViewById<Toolbar>(R.id.toolbar).openMore().tapAction(R.id.actionQueue)
        idle()
        assertEquals(1, activity.supportFragmentManager.fragments.count { it is PlayerQueueSheet })
    }

    private fun soundSheet(): Pair<AudioPlayerActivity, View> {
        val intent = AudioPlayerActivity.withSoundSheet(
            AudioPlayerActivity.createSessionIntent(context).setData(song("Abend"))
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
            sleepTimer = false
        )
        val controller = Robolectric.buildActivity(AudioPlayerActivity::class.java, intent).setup()
        controllers += controller
        val activity = controller.get()
        waitFor("the song playing") { activity.queuePlayer()?.isPlaying == true }
        val sheet = activity.supportFragmentManager.findFragmentByTag(AudioSoundSettingsSheet.TAG) as AudioSoundSettingsSheet
        return activity to sheet.requireView()
    }

    // Robolectric's AudioTrack only knows getRoutedDevice(), which the boost reads before API 36.
    @Test @Config(sdk = [34])
    fun volumeBoostFollowsTheLocalPlayerAndOnlyOptedInTracks() {
        // The boost needs a known output. HDMI neither asks like headphones nor remembers its level like the speaker.
        ShadowAudioTrack.setRoutedDevice(
            AudioDeviceInfoBuilder.newBuilder().setType(AudioDeviceInfo.TYPE_HDMI).build()
        )
        val (activity, sheet) = soundSheet()
        val player = activity.player()
        activity.addSongs("Morgen", "Mittag")
        val plus = sheet.findViewById<View>(R.id.boostPlus)
        val label = sheet.findViewById<TextView>(R.id.boostValue)
        fun checkPercent(value: Int) {
            val text = activity.getString(R.string.audio_sound_percent, value)
            waitFor("volume $text") {
                label.text == text && activity.findViewById<Toolbar>(R.id.toolbar)
                    .menu.findItem(R.id.actionSound).title == activity.soundLabel(R.string.audio_sound_title, value)
            }
        }
        waitFor("the player's PCM output") { plus.isShown && plus.isEnabled }
        checkPercent(100)
        plus.performClick()
        checkPercent(110)
        player.pause()
        waitFor("paused") { !player.isPlaying }
        player.seekTo(500L)
        idle()
        checkPercent(110)
        player.seekToNextMediaItem()
        checkPercent(100)
        plus.performClick()
        checkPercent(110)
        sheet.findViewById<View>(R.id.boostFollowing).performClick()
        player.seekToNextMediaItem()
        waitFor("third song") { player.currentMediaItemIndex == 2 }
        idle()
        checkPercent(110)
        player.setMediaItem(AudioPlaybackService.mediaItem(song("Neu").toString(), "Neu.wav"))
        checkPercent(100)
        ShadowAudioTrack.setRoutedDevice(null)
    }

    @Test
    fun everyEffectCardSwitchesOnAndStepsItsValue() {
        val saved = me.zhanghai.android.files.player.AudioSettingsStore.read()
        try {
            val (_, sheet) = soundSheet()
            val cards = listOf(
                R.id.bassCard, R.id.crossfeedCard, R.id.widthCard, R.id.reverbCard, R.id.warmthCard, R.id.clarityCard,
                R.id.highsCard
            )
            for (id in cards) {
                val card = sheet.findViewById<View>(id)
                val name = sheet.resources.getResourceEntryName(id)
                card.findViewById<android.widget.CompoundButton>(R.id.toggle).isChecked = true
                idle()
                val stepper = card.findViewById<View>(R.id.stepper)
                val value = stepper.findViewById<TextView>(R.id.stepValue)
                // From the lowest step up once and back: every value has a step above it.
                repeat(6) { stepper.findViewById<View>(R.id.stepMinus).performClick() }
                idle()
                val lowest = value.text.toString()
                stepper.findViewById<View>(R.id.stepPlus).performClick()
                idle()
                assertTrue("$name: $lowest", value.text.toString() != lowest)
                stepper.findViewById<View>(R.id.stepMinus).performClick()
                idle()
                assertEquals(name, lowest, value.text.toString())
            }
            val stored = me.zhanghai.android.files.player.AudioSettingsStore.read()
            assertTrue(stored.bassBoostEnabled && stored.crossfeedEnabled && stored.widthEnabled && stored.reverbEnabled)
            assertTrue(stored.warmthEnabled && stored.clarityEnabled && stored.highsEnabled)
        } finally {
            me.zhanghai.android.files.player.AudioSettingsStore.write(saved)
        }
    }

    @Test
    fun aWideLandscapeScreenSplitsTheSoundSheetIntoTwoPanes() {
        org.robolectric.RuntimeEnvironment.setQualifiers("w900dp-h500dp-land")
        val (_, sheet) = soundSheet()
        val left = sheet.findViewById<View>(R.id.klangLeftPane)
        val right = sheet.findViewById<View>(R.id.klangRightPane)
        assertTrue(left != null && right != null)
        // The equalizer on the left, the effects on the right.
        assertTrue((right as android.view.ViewGroup).findViewById<View>(R.id.bassCard) != null)
        assertTrue((left as android.view.ViewGroup).findViewById<View>(R.id.bassCard) == null)
    }

    @Test
    fun theSeekBarSeeksOnATapOrAHoldButNotOnASwipe() {
        val activity = launchShared()
        val player = activity.player()
        player.pause()
        waitFor("paused with a length") { !player.isPlaying && player.duration > 0 }
        val bar = activity.findViewById<PlayerSeekSlider>(R.id.seekBar)
        fun at(share: Float) = bar.trackSidePadding + bar.trackWidth * share
        fun inRange(share: Float) = (player.currentPosition - player.duration * share).let { kotlin.math.abs(it) } <
            player.duration / 10

        // A swipe that starts on the bar is a scroll of the screen.
        player.seekTo(0)
        waitFor("at the start") { player.currentPosition == 0L }
        var down = android.os.SystemClock.uptimeMillis()
        touch(bar, android.view.MotionEvent.ACTION_DOWN, at(0.2f), down)
        touch(bar, android.view.MotionEvent.ACTION_MOVE, at(0.5f), down)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(PlayerSeekSlider.HOLD_MS * 2))
        touch(bar, android.view.MotionEvent.ACTION_UP, at(0.5f), down)
        idle()
        assertEquals(0L, player.currentPosition)

        // A quick tap seeks where it lifted.
        down = android.os.SystemClock.uptimeMillis()
        touch(bar, android.view.MotionEvent.ACTION_DOWN, at(0.8f), down)
        touch(bar, android.view.MotionEvent.ACTION_UP, at(0.8f), down)
        waitFor("at 80 %") { inRange(0.8f) }

        // Held still, the thumb is grabbed (and widens), follows the finger and seeks on the lift.
        val restWidth = bar.thumbWidth
        down = android.os.SystemClock.uptimeMillis()
        touch(bar, android.view.MotionEvent.ACTION_DOWN, at(0.3f), down)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(PlayerSeekSlider.HOLD_MS + 20))
        assertTrue(bar.isGrabbed)
        assertEquals(restWidth * 2, bar.thumbWidth)
        touch(bar, android.view.MotionEvent.ACTION_MOVE, at(0.4f), down)
        touch(bar, android.view.MotionEvent.ACTION_UP, at(0.4f), down)
        assertFalse(bar.isGrabbed)
        assertEquals(restWidth, bar.thumbWidth)
        waitFor("at 40 %") { inRange(0.4f) }
    }

    private fun touch(view: View, action: Int, x: Float, downTime: Long = android.os.SystemClock.uptimeMillis()) {
        val now = android.os.SystemClock.uptimeMillis()
        val event = android.view.MotionEvent.obtain(downTime, now, action, x, view.height / 2f, 0)
        view.dispatchTouchEvent(event)
        event.recycle()
    }

    private fun AudioPlayerActivity.textView(text: Int): TextView? {
        fun find(view: View): TextView? = when {
            view is TextView && view.text.toString() == getString(text) -> view
            view is android.view.ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { find(view.getChildAt(it)) }
            else -> null
        }
        return find(window.decorView)
    }

    private fun doubleTap(view: View, x: Float) {
        repeat(2) {
            val down = android.os.SystemClock.uptimeMillis()
            touch(view, android.view.MotionEvent.ACTION_DOWN, x, down)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
            touch(view, android.view.MotionEvent.ACTION_UP, x, down)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(40))
        }
    }

    @Test
    fun aDoubleTapOnTheCoverJumpsTenSecondsAndSaysSo() {
        val activity = launchShared()
        val player = activity.player()
        player.pause()
        player.seekTo(15_000)
        waitFor("paused at 15 s") { !player.isPlaying && player.currentPosition == 15_000L && player.duration > 0 }
        val cover = activity.findViewById<View>(R.id.artworkCard)
        doubleTap(cover, cover.width * 0.9f)
        waitFor("10 s ahead") { player.currentPosition == 25_000L }
        // A bubble on that side names the jump.
        assertTrue(activity.textView(R.string.audio_player_seek_forward) != null)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400))
        doubleTap(cover, cover.width * 0.1f)
        waitFor("back at 15 s") { player.currentPosition == 15_000L }
        assertTrue(activity.textView(R.string.audio_player_seek_back) != null)
    }

    @Test
    fun aSwipeAcrossTheCoverChangesTheSong() {
        val activity = launchShared()
        activity.addSongs("Zwei")
        val player = activity.player()
        val cover = activity.findViewById<View>(R.id.artworkCard)
        fun swipe(from: Float, to: Float) {
            val down = android.os.SystemClock.uptimeMillis()
            touch(cover, android.view.MotionEvent.ACTION_DOWN, cover.width * from, down)
            for (step in 1..5) {
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
                touch(cover, android.view.MotionEvent.ACTION_MOVE, cover.width * (from + (to - from) * step / 5), down)
            }
            touch(cover, android.view.MotionEvent.ACTION_UP, cover.width * to, down)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600))
        }
        swipe(0.9f, 0.1f)
        waitFor("the next song") { player.currentMediaItemIndex == 1 }
        waitFor("previous allowed") { player.isCommandAvailable(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM) }
        // The cover is back in its place for the new song.
        waitFor("the cover settled") { cover.translationX == 0f && cover.alpha == 1f }
        swipe(0.1f, 0.9f)
        waitFor("the first song again") { player.currentMediaItemIndex == 0 }
        // A short drag springs back and changes nothing.
        swipe(0.5f, 0.4f)
        assertEquals(0, player.currentMediaItemIndex)
        waitFor("the cover settled") { cover.translationX == 0f }
    }

    @Test
    fun theOpenQueueFollowsTheNewControllerAfterScreenOffAndOn() {
        val activity = launchShared("Eins")
        val list = activity.openQueue()
        var changes = 0
        list.adapter!!.registerAdapterDataObserver(object : RecyclerView.AdapterDataObserver() {
            override fun onChanged() { changes++ }
        })
        // Screen off and on (#411): the sheet starts again before the activity's new controller has connected.
        controllers.single().pause().stop()
        controllers.single().start().resume()
        waitFor("the new controller") { activity.queuePlayer() != null }
        changes = 0
        activity.addSongs("Zwei")
        waitFor("the list told about the new song") { changes > 0 }
        assertEquals(2, list.adapter!!.itemCount)
    }

    @Test
    fun rotatingDuringADeleteDoesNotPrepareTheStoppedSongAgain() {
        if (FileSystemProvider.installedProviders().none { it.scheme == "nio-test" }) {
            FileSystemProvider.installProvider(NioTestFileSystem().provider())
        }
        val directory = java.nio.file.Files.createTempDirectory("audio-delete-rotation").toFile()
        val file = File(directory, "a.wav").apply { writeBytes(wav.readBytes()) }
        val path = java8.nio.file.Paths.get(java.net.URI.create("nio-test://${file.absolutePath}"))
        val fs = path.fileSystem as NioTestFileSystem
        val activity = launchShared()
        activity.player().apply {
            setMediaItem(AudioPlaybackService.mediaItem(path.toUri().toString()))
            prepare()
            pause()
        }
        idleMainUntil { activity.player().playbackState == Player.STATE_READY && !activity.player().playWhenReady }
        val entered = java.util.concurrent.CountDownLatch(1)
        val release = java.util.concurrent.CountDownLatch(1)
        fs.beforeDelete = {
            if (it == path) {
                entered.countDown()
                check(release.await(20, java.util.concurrent.TimeUnit.SECONDS))
                throw java8.nio.file.AccessDeniedException(it.toString())
            }
        }
        try {
            activity.findViewById<Toolbar>(R.id.toolbar).openMore().tapAction(R.id.actionDelete)
            shadowOf(Looper.getMainLooper()).idle()
            (org.robolectric.shadows.ShadowDialog.getLatestDialog() as androidx.appcompat.app.AlertDialog)
                .getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick()
            idleMainUntil { entered.count == 0L && activity.player().playbackState == Player.STATE_IDLE }
            val controller = controllers.single()

            controller.recreate()
            val restored = controller.get()
            idleMainUntil { restored.queuePlayer() != null }

            assertEquals(Player.STATE_IDLE, restored.player().playbackState)
            assertEquals(path.toUri().toString(), restored.player().currentMediaItem!!.mediaId)
            assertTrue(file.exists())
            org.robolectric.shadows.ShadowToast.reset()
            release.countDown()
            idleMainUntil { org.robolectric.shadows.ShadowToast.shownToastCount() == 1 }
            assertTrue(file.exists())
            assertEquals(1, restored.player().mediaItemCount)
            assertEquals(path.toUri().toString(), restored.player().currentMediaItem!!.mediaId)
            assertFalse(restored.player().playWhenReady)
        } finally {
            release.countDown()
            fs.beforeDelete = {}
            directory.deleteRecursively()
        }
    }

    @Test
    fun aFailedDeleteWhileStoppedKeepsTheServiceQueueAndPosition() {
        if (FileSystemProvider.installedProviders().none { it.scheme == "nio-test" }) {
            FileSystemProvider.installProvider(NioTestFileSystem().provider())
        }
        val directory = java.nio.file.Files.createTempDirectory("audio-delete").toFile()
        val files = listOf("a.wav", "b.wav", "c.wav").map { File(directory, it).apply { writeBytes(wav.readBytes()) } }
        val paths = files.map { java8.nio.file.Paths.get(java.net.URI.create("nio-test://${it.absolutePath}")) }
        val fs = paths[0].fileSystem as NioTestFileSystem
        val activity = launchShared()
        val player = activity.player()
        player.setMediaItems(paths.map { AudioPlaybackService.mediaItem(it.toUri().toString()) }, 0, 7_000)
        player.prepare()
        player.pause()
        awaitDeleteState { player.currentPosition == 7_000L && !player.playWhenReady }
        val entered = java.util.concurrent.CountDownLatch(1)
        val release = java.util.concurrent.CountDownLatch(1)
        fs.beforeDelete = { path ->
            if (path == paths[0]) {
                entered.countDown()
                check(release.await(10, java.util.concurrent.TimeUnit.SECONDS))
                throw java8.nio.file.AccessDeniedException(path.toString())
            }
        }
        try {
            org.robolectric.shadows.ShadowToast.reset()
            activity.findViewById<Toolbar>(R.id.toolbar).openMore().tapAction(R.id.actionDelete)
            shadowOf(Looper.getMainLooper()).idle()
            (org.robolectric.shadows.ShadowDialog.getLatestDialog() as androidx.appcompat.app.AlertDialog)
                .getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick()
            awaitDeleteState { entered.count == 0L }
            controllers.single().pause().stop()
            release.countDown()
            val deletion = androidx.lifecycle.ViewModelProvider(activity)[me.zhanghai.android.files.viewer.ViewerDeleteViewModel::class.java]
            awaitDeleteState { deletion.results.value.orEmpty().isNotEmpty() ||
                org.robolectric.shadows.ShadowToast.getTextOfLatestToast() != null }
            controllers.single().start().resume()
            awaitDeleteState { activity.queuePlayer() != null && org.robolectric.shadows.ShadowToast.getTextOfLatestToast() != null }
            val restored = activity.player()
            assertEquals(paths.map { it.toUri().toString() }, (0 until restored.mediaItemCount).map { restored.getMediaItemAt(it).mediaId })
            assertEquals(paths[0].toUri().toString(), restored.currentMediaItem!!.mediaId)
            assertEquals(7_000L, restored.currentPosition)
            assertFalse(restored.playWhenReady)
            assertTrue(files[0].exists())
        } finally {
            release.countDown()
            fs.beforeDelete = {}
            directory.deleteRecursively()
        }
    }

    private fun awaitDeleteState(condition: () -> Boolean) {
        val end = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(15)
        while (!condition()) {
            check(System.nanoTime() < end) { "Delete did not complete" }
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
    }

    companion object {
        private const val AUTHORITY = "test.songs"
        private lateinit var wav: File
    }
}
