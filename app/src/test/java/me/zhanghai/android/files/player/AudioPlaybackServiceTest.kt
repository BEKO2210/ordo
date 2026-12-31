/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.player

import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioFormat
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.PlayerTransferState
import androidx.media3.common.TrackSelectionParameters.AudioOffloadPreferences
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.ListenableFuture
import io.mockk.every
import io.mockk.mockk
import java.io.File
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutionException
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import java8.nio.file.Paths
import me.zhanghai.android.files.testing.busyWorkers
import me.zhanghai.android.files.testing.idleMainUntil
import me.zhanghai.android.files.testing.useRobolectricApplication
import me.zhanghai.android.files.player.cast.CastClient
import me.zhanghai.android.files.player.cast.CastPlayer
import me.zhanghai.android.files.player.cast.CastProtocol
import me.zhanghai.android.files.player.output.MixerOption
import me.zhanghai.android.files.player.output.OutputPlan
import me.zhanghai.android.files.vault.VaultTraces
import me.zhanghai.android.files.viewer.FilePlaceStore
import me.zhanghai.android.files.viewer.text.TextMemory
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.shadows.AudioDeviceInfoBuilder

/**
 * Ordo Music's playback service without audio output: what it keeps of the queue, how the sleep timer fades and
 * pauses, resuming audiobooks, and who may control it. Requests go to the session callback as Media3 would hand them
 * over from a connected controller.
 */
@RunWith(RobolectricTestRunner::class)
class AudioPlaybackServiceTest {
    private val context = RuntimeEnvironment.getApplication()
    private val store = PlaybackStateStore(context)
    private lateinit var controller: ServiceController<AudioPlaybackService>
    private val own by lazy { controllerInfo(context.packageName, trusted = false) }
    private val tempFiles = mutableListOf<File>()

    @Before
    fun setUp() {
        useRobolectricApplication()
    }

    @After
    fun tearDown() {
        if (::controller.isInitialized) runCatching { controller.destroy() }
        tempFiles.forEach { it.delete() }
    }

    private fun startService(): MediaSession {
        controller = Robolectric.buildService(AudioPlaybackService::class.java).create()
        idle()
        return session()
    }

    private fun session(): MediaSession = controller.get().onGetSession(own)

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun idleFor(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    private fun controllerInfo(packageName: String, trusted: Boolean) =
        MediaSession.ControllerInfo.createTestOnlyControllerInfo(
            // Its process and user: only Ordo's own user is Ordo.
            packageName, 1, if (packageName == RuntimeEnvironment.getApplication().packageName) Process.myUid() else 10_999,
            1_000_000, 1, trusted, Bundle.EMPTY, true
        )

    // Media3 keeps the session's callback to itself; it is what a connected controller's requests reach.
    private fun MediaSession.callback(): MediaSession.Callback {
        val impl = MediaSession::class.java.getDeclaredField("impl").apply { isAccessible = true }.get(this)
        return Class.forName("androidx.media3.session.MediaSessionImpl").getDeclaredField("callback")
            .apply { isAccessible = true }.get(impl) as MediaSession.Callback
    }

    private fun until(condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 5_000
        while (!condition()) {
            check(System.currentTimeMillis() < end) { "timed out\n${busyWorkers()}" }
            Thread.sleep(5)
            idle()
        }
    }

    private fun <T> ListenableFuture<T>.await(): T {
        until { isDone }
        return get()
    }

    private fun command(
        session: MediaSession,
        action: String,
        args: Bundle = Bundle.EMPTY,
        from: MediaSession.ControllerInfo = own
    ): SessionResult = session.callback().onCustomCommand(session, from, SessionCommand(action, Bundle.EMPTY), args).await()

    private fun soundStatus(session: MediaSession): Bundle =
        command(session, AudioPlayerCommands.ACTION_GET_SOUND_STATUS).extras

    private fun sleep(session: MediaSession, minutes: Int, endOfTrack: Boolean = false) {
        val args = Bundle().apply {
            putInt(AudioPlayerCommands.EXTRA_SLEEP_MINUTES, minutes)
            putBoolean(AudioPlayerCommands.EXTRA_END_OF_TRACK, endOfTrack)
        }
        assertEquals(SessionResult.RESULT_SUCCESS, command(session, AudioPlayerCommands.ACTION_SLEEP_TIMER, args).resultCode)
    }

    private fun item(uri: String) = AudioPlaybackService.mediaItem(uri, "title")

    private fun tempFile(): File = File.createTempFile("book", ".m4b").also { tempFiles += it }

    @Test
    fun theQueueIsKeptWithoutForeignItemsAndTheModesSurviveARestart() {
        store.writeModes(PlaybackStateStore.Modes(true, Player.REPEAT_MODE_ALL))
        val player = startService().player
        assertTrue(player.shuffleModeEnabled)
        assertEquals(Player.REPEAT_MODE_ALL, player.repeatMode)
        assertFalse(AudioPlaybackService.hasItem.value!!)

        player.setMediaItems(
            listOf(item("smb://nas/a.mp3"), item("content://media/external/audio/7"), item("smb://nas/b.mp3")),
            2, 7_000L
        )
        idle()
        assertTrue(AudioPlaybackService.hasItem.value!!)
        val saved = store.read()!!
        // The content:// song of another app is not kept: its permission ends with that app's task.
        assertEquals(listOf("smb://nas/a.mp3", "smb://nas/b.mp3"), saved.paths)
        assertEquals(1, saved.currentIndex)
        assertEquals(7_000L, saved.positionMs)

        player.repeatMode = Player.REPEAT_MODE_ONE
        player.shuffleModeEnabled = false
        idle()
        assertEquals(PlaybackStateStore.Modes(false, Player.REPEAT_MODE_ONE), store.readModes())

        // Jumping to another song saves where the queue stands.
        player.seekTo(0, 3_000L)
        idle()
        assertEquals(0, store.read()!!.currentIndex)
        controller.get().onTaskRemoved(null)
        assertEquals(3_000L, store.read()!!.positionMs)

        controller.destroy()
        assertFalse(AudioPlaybackService.hasItem.value!!)
        assertEquals(listOf("smb://nas/a.mp3", "smb://nas/b.mp3"), store.read()!!.paths)
    }

    @Test
    fun aQueueOfOnlyForeignItemsLeavesNoSavedQueue() {
        store.writeQueue(listOf("smb://nas/old.mp3"))
        val player = startService().player
        player.setMediaItems(listOf(item("content://media/external/audio/7")))
        idle()
        assertNull(store.read())
    }

    @Test
    fun theSystemControlsShowTheSongsTitleOnceItIsKnown() {
        val player = startService().player
        player.setMediaItem(
            MediaItem.Builder().setMediaId("smb://nas/a.mp3").setUri("smb://nas/a.mp3")
                .setMediaMetadata(MediaMetadata.Builder().setDisplayTitle("a.mp3").setTitle("Song").build()).build()
        )
        idle()
        assertEquals("Song", player.mediaMetadata.displayTitle.toString())
        player.setMediaItem(item("smb://nas/b.mp3"))
        idle()
        assertEquals("title", player.mediaMetadata.displayTitle.toString())
    }

    @Test
    fun theSleepTimerFadesOutAndPauses() {
        val session = startService()
        val player = session.player
        player.setMediaItems(listOf(item("smb://nas/a.mp3")))
        player.play()
        idle()
        sleep(session, 1)
        val status = soundStatus(session)
        assertTrue(status.getBoolean(AudioPlayerCommands.EXTRA_SLEEP_ACTIVE))
        assertEquals(1, status.getInt(AudioPlayerCommands.EXTRA_SLEEP_MINUTES))
        assertFalse(status.getBoolean(AudioPlayerCommands.EXTRA_END_OF_TRACK))
        assertTrue(status.getLong(AudioPlayerCommands.EXTRA_SLEEP_REMAINING_MS) in 1..60_000)

        idleFor(45_000L)
        assertEquals(1f, player.volume)
        // The last ten seconds fade out.
        idleFor(10_000L)
        assertTrue(player.volume in 0.3f..0.7f)
        assertTrue(player.playWhenReady)
        idleFor(6_000L)
        assertFalse(player.playWhenReady)
        assertFalse(soundStatus(session).getBoolean(AudioPlayerCommands.EXTRA_SLEEP_ACTIVE))
        // The next song is heard at full volume again.
        assertEquals(1f, player.volume)
    }

    @Test
    fun theSleepTimerCanBeChangedToEndOfTrackAndCancelled() {
        val session = startService()
        session.player.setMediaItems(listOf(item("smb://nas/a.mp3")))
        idle()
        sleep(session, 30)
        sleep(session, 0, endOfTrack = true)
        var status = soundStatus(session)
        assertTrue(status.getBoolean(AudioPlayerCommands.EXTRA_SLEEP_ACTIVE))
        assertTrue(status.getBoolean(AudioPlayerCommands.EXTRA_END_OF_TRACK))
        assertEquals(0, status.getInt(AudioPlayerCommands.EXTRA_SLEEP_MINUTES))
        assertEquals(0L, status.getLong(AudioPlayerCommands.EXTRA_SLEEP_REMAINING_MS))
        // The length of the song is not known yet: nothing fades.
        idleFor(1_000L)
        assertEquals(1f, session.player.volume)

        sleep(session, 0)
        status = soundStatus(session)
        assertFalse(status.getBoolean(AudioPlayerCommands.EXTRA_SLEEP_ACTIVE))
        assertFalse(status.getBoolean(AudioPlayerCommands.EXTRA_END_OF_TRACK))
    }

    @Test
    fun closeEmptiesTheSessionButKeepsTheSavedQueue() {
        val session = startService()
        session.player.setMediaItems(listOf(item("smb://nas/a.mp3"), item("smb://nas/b.mp3")), 1, 0L)
        idle()
        sleep(session, 10)
        assertEquals(SessionResult.RESULT_SUCCESS, command(session, AudioPlayerCommands.ACTION_CLOSE).resultCode)
        assertEquals(0, session.player.mediaItemCount)
        assertTrue(shadowOf(controller.get()).isStoppedBySelf)
        assertEquals(listOf("smb://nas/a.mp3", "smb://nas/b.mp3"), store.read()!!.paths)
        assertFalse(soundStatus(session).getBoolean(AudioPlayerCommands.EXTRA_SLEEP_ACTIVE))
    }

    @Test
    fun clearingTheQueueForgetsTheSavedOneButNotThePlaceInABook() {
        val book = tempFile().toURI().toString()
        LongFormPositionStore(context).save(book, 1_500_000L, 3_600_000L, System.currentTimeMillis())
        val session = startService()
        val songs = listOf(item("smb://nas/a.mp3"), item(book))
        session.player.setMediaItems(songs, 0, 0L)
        idle()
        assertEquals(2, store.read()!!.paths.size)
        val args = Bundle().apply { putBoolean(AudioPlayerCommands.EXTRA_CLEAR_QUEUE, true) }
        assertEquals(SessionResult.RESULT_SUCCESS, command(session, AudioPlayerCommands.ACTION_CLOSE, args).resultCode)
        idle()
        assertEquals(0, session.player.mediaItemCount)
        assertNull(store.read())
        assertEquals(1_500_000L, LongFormPositionStore(context).read().single { it.pathUri == book }.positionMs)
        // The same songs again are saved again.
        session.player.setMediaItems(songs, 0, 0L)
        idle()
        assertEquals(2, store.read()!!.paths.size)
    }

    private fun clearQueue(session: MediaSession) {
        val args = Bundle().apply { putBoolean(AudioPlayerCommands.EXTRA_CLEAR_QUEUE, true) }
        assertEquals(SessionResult.RESULT_SUCCESS, command(session, AudioPlayerCommands.ACTION_CLOSE, args).resultCode)
        idle()
    }

    @Test
    fun undoSkipsAVaultedSongAndKeepsTheLocalShuffleOrderAndPosition() {
        val session = startService()
        val song = tempFile()
        val player = AudioPlaybackService::class.java.getDeclaredField("player")
            .apply { isAccessible = true }.get(controller.get()) as androidx.media3.exoplayer.ExoPlayer
        val paths = listOf(tempFile().mediaId(), song.mediaId(), tempFile().mediaId(), tempFile().mediaId())
        player.setMediaItems(paths.map(::item), 2, 9_000L)
        player.shuffleModeEnabled = true
        player.setShuffleOrder(androidx.media3.exoplayer.source.ShuffleOrder.DefaultShuffleOrder(intArrayOf(3, 1, 2, 0), 1L))
        clearQueue(session)
        goIntoTheVault(song)
        command(session, AudioPlayerCommands.ACTION_UNDO_CLEAR)
        idle()
        val saved = store.read()!!
        assertEquals(paths - song.mediaId(), saved.paths)
        assertEquals(1 to 9_000L, saved.currentIndex to saved.positionMs)
        assertFalse(player.playWhenReady)
        assertEquals(2, player.previousMediaItemIndex)
        assertEquals(0, player.nextMediaItemIndex)
    }

    @Test
    fun undoContinuesInPlayOrderWhenTheCurrentSongMovedToTheVault() {
        val session = startService()
        val song = tempFile()
        val paths = listOf(song.mediaId(), tempFile().mediaId(), tempFile().mediaId())
        val tv = PlayerTransferState.Builder().setMediaItems(paths.map(::item)).setCurrentMediaItemIndex(0)
            .setCurrentPosition(17_000L).setShuffleModeEnabled(true).build()
        onTv(session, tv, intArrayOf(0, 2, 1)) { cast ->
            clearQueue(session)
            goIntoTheVault(song)
            command(session, AudioPlayerCommands.ACTION_UNDO_CLEAR)
            assertEquals(paths[2], cast.currentMediaItem!!.mediaId)
            assertEquals(0L, cast.currentPosition)
            idle() // The command has returned, but Media3 still has to deliver onEvents to the store.
            assertEquals(paths.drop(1), store.read()?.paths)
            clearQueue(session)
            paths.drop(1).forEach { AudioPlaybackService.forget(context, setOf(it), fromPlayer = false) }
            idle()
            assertFalse(AudioPlaybackService.canUndoClear.value!!)
        }
    }

    @Test
    fun aNewQueueEndsUndoEvenIfPlaybackStopsAgain() {
        val session = startService()
        session.player.setMediaItem(item("smb://nas/a.mp3"))
        checkReplacementQueue(session)
    }

    @Test
    fun aNewQueueOnTvEndsUndoEvenIfPlaybackStopsAgain() {
        val session = startService()
        val tv = PlayerTransferState.Builder().setMediaItems(listOf(item("smb://nas/a.mp3")))
            .setCurrentMediaItemIndex(0).setCurrentPosition(0L).build()
        onTv(session, tv, null) { checkReplacementQueue(session) }
    }

    private fun checkReplacementQueue(session: MediaSession) {
        clearQueue(session)
        assertTrue(AudioPlaybackService.canUndoClear.value!!)
        // No idle between these commands: onEvents will only see the empty player.
        session.player.setMediaItem(item("smb://nas/b.mp3"), 7_000L)
        session.player.clearMediaItems()
        assertFalse(AudioPlaybackService.canUndoClear.value!!)
        command(session, AudioPlayerCommands.ACTION_UNDO_CLEAR)
        assertEquals(0, session.player.mediaItemCount)
        idle()
        assertFalse(AudioPlaybackService.canUndoClear.value!!)
        assertEquals(listOf("smb://nas/b.mp3"), store.read()!!.paths)
        assertEquals(7_000L, store.read()!!.positionMs)
    }

    @Test
    fun seekingBackToAChapterDoesNotEraseItsStoredPlace() {
        val ch1 = tempFile().toURI().toString()
        val ch3 = tempFile().toURI().toString()
        LongFormPositionStore(context).save(ch3, 1_500_000L, 3_600_000L, System.currentTimeMillis())
        val session = startService()
        session.player.setMediaItems(listOf(item(ch1), item(ch3)), 1, 0L)
        idle()
        assertEquals(
            1_500_000L,
            LongFormPositionStore(context).read().single { it.pathUri == ch3 }.positionMs
        )
    }

    @Test
    fun anAudiobookContinuesWhereItStoppedAndCanStartOver() {
        val book = tempFile().toURI().toString()
        LongFormPositionStore(context).save(book, 600_000L, 3_600_000L, System.currentTimeMillis())
        val session = startService()
        val callback = session.callback()

        val result = callback.onSetMediaItems(session, own, listOf(item(book)), C.INDEX_UNSET, C.TIME_UNSET).await()
        assertEquals(0, result.startIndex)
        assertEquals(600_000L, result.startPositionMs)

        session.player.setMediaItems(result.mediaItems, result.startIndex, result.startPositionMs)
        idle()
        // Every connected app reads the extras: the file is named by a key, never by its path.
        assertEquals(AudioPlayerCommands.resumeKey(book), session.sessionExtras.getString(AudioPlayerCommands.EXTRA_RESUMED_KEY))
        assertFalse(session.sessionExtras.keySet().any { session.sessionExtras.get(it).toString().contains(book) })
        assertEquals(600_000L, session.sessionExtras.getLong(AudioPlayerCommands.EXTRA_RESUMED_POSITION_MS))

        // "From the beginning": another song's request changes nothing, this one's goes to 0 and forgets the place.
        val args = Bundle().apply { putString(AudioPlayerCommands.EXTRA_MEDIA_ID, "smb://nas/other.mp3") }
        command(session, AudioPlayerCommands.ACTION_RESTART_FROM_BEGINNING, args)
        assertEquals(600_000L, session.player.currentPosition)
        args.putString(AudioPlayerCommands.EXTRA_MEDIA_ID, book)
        command(session, AudioPlayerCommands.ACTION_RESTART_FROM_BEGINNING, args)
        idle()
        assertEquals(0L, session.player.currentPosition)
        assertNull(session.sessionExtras.getString(AudioPlayerCommands.EXTRA_RESUMED_KEY))
        val again = callback.onSetMediaItems(session, own, listOf(item(book)), C.INDEX_UNSET, C.TIME_UNSET).await()
        assertEquals(C.TIME_UNSET, again.startPositionMs)
    }

    @Test
    fun aDeletedAudiobookStartsAtItsRequestedPositionAndIsForgotten() {
        val file = tempFile()
        val book = file.toURI().toString()
        LongFormPositionStore(context).save(book, 600_000L, 3_600_000L, System.currentTimeMillis())
        file.delete()
        val session = startService()
        val result = session.callback().onSetMediaItems(session, own, listOf(item(book)), 0, 0L).await()
        assertEquals(0L, result.startPositionMs)
        assertEquals(0, result.startIndex)
        until { LongFormPositionStore(context).read().none { it.pathUri == book } }
    }

    @Test
    fun anExplicitStartIsKept() {
        val book = tempFile().toURI().toString()
        LongFormPositionStore(context).save(book, 600_000L, 3_600_000L, System.currentTimeMillis())
        val session = startService()
        // A restored queue starts at its own saved position, not at the audiobook's.
        val result = session.callback().onSetMediaItems(session, own, listOf(item(book)), 0, 42_000L).await()
        assertEquals(42_000L, result.startPositionMs)
    }

    @Test
    fun aDelayedResumptionCannotRestoreASongThatWasForgottenMeanwhile() {
        val session = startService()
        val io = AudioPlaybackService::class.java.getDeclaredField("ioExecutor")
            .apply { isAccessible = true }.get(controller.get()) as java.util.concurrent.ExecutorService
        val song = tempFile().mediaId()
        val kept = "smb://nas/kept.mp3"
        store.writeQueue(listOf(song, "content://expired", kept))
        val release = java.util.concurrent.CountDownLatch(1)
        io.execute { check(release.await(10, java.util.concurrent.TimeUnit.SECONDS)) }
        val result = try {
            session.callback().onPlaybackResumption(session, own, true).also { store.forget(song) }
        } finally {
            release.countDown()
        }
        val resumed = result.await()
        assertEquals(listOf(kept), store.read()?.paths)
        assertEquals(listOf(kept), resumed.mediaItems.map { it.mediaId })
    }

    @Test
    fun resumingRestoresOnlyWhatIsStillThere() {
        val session = startService()
        val callback = session.callback()
        var resumed = callback.onPlaybackResumption(session, own, true).await()
        assertTrue(resumed.mediaItems.isEmpty())

        // A content:// item cannot be opened any more; the queue moves on to the next one that is left.
        store.writeQueue(listOf("smb://nas/a.mp3", "content://media/external/audio/7", "smb://nas/b.mp3"))
        store.writePosition(1, 9_000L)
        resumed = callback.onPlaybackResumption(session, own, true).await()
        assertEquals(listOf("smb://nas/a.mp3", "smb://nas/b.mp3"), resumed.mediaItems.map { it.mediaId })
        assertEquals(1, resumed.startIndex)
        assertEquals(listOf("smb://nas/a.mp3", "smb://nas/b.mp3"), store.read()!!.paths)

        // Nothing left at all: the saved queue goes.
        store.writeQueue(listOf("content://media/external/audio/7"))
        resumed = callback.onPlaybackResumption(session, own, true).await()
        assertTrue(resumed.mediaItems.isEmpty())
        assertNull(store.read())
    }

    /** What MoveToVaultJob does once [file] is gone. */
    private fun goIntoTheVault(file: File) {
        VaultTraces(Paths.get(file.path)).remove()
        idle()
    }

    private fun File.mediaId() = Paths.get(path).toUri().toString()

    @Test
    fun aViewerDeletionStopsTheOpenBookFromResavingWhileItWaitsForTheResult() {
        val player = startService().player
        val book = tempFile()
        val positions = LongFormPositionStore(context)
        @Suppress("UNCHECKED_CAST")
        val marked = AudioPlaybackService::class.java.getDeclaredField("markedLongForm")
            .apply { isAccessible = true }.get(controller.get()) as MutableMap<String, Boolean>
        marked[book.mediaId()] = true
        val ready = AudioPlaybackService::class.java.getDeclaredField("longFormEntries").apply { isAccessible = true }
        until { ready.get(controller.get()) != null }
        player.setMediaItems(listOf(item(book.mediaId())), 0, 60_000L)
        until { positions.read().any { it.positionMs == 60_000L } }
        assertTrue(book.delete())
        me.zhanghai.android.files.vault.DeletedFiles(fromPlayer = true).use {
            it.deleted(Paths.get(book.path), false)
        }
        idle()
        player.seekTo(120_000L)
        idle()
        FilePlaceStore.drain()
        assertTrue(positions.read().isEmpty())
        assertNull(store.read())
    }

    @Test
    fun aRunningBookSavesOnlyAtItsNewNameAndTheVaultCanStillForgetIt() {
        val player = startService().player
        val old = tempFile()
        val renamed = tempFile()
        val positions = LongFormPositionStore(context)
        @Suppress("UNCHECKED_CAST")
        val marked = AudioPlaybackService::class.java.getDeclaredField("markedLongForm")
            .apply { isAccessible = true }.get(controller.get()) as MutableMap<String, Boolean>
        marked[old.mediaId()] = true
        val ready = AudioPlaybackService::class.java.getDeclaredField("longFormEntries").apply { isAccessible = true }
        until { ready.get(controller.get()) != null }
        player.setMediaItems(listOf(item(old.mediaId())), 0, 60_000L)
        until { positions.read().any { it.positionMs == 60_000L } }
        assertTrue(old.renameTo(renamed))
        TextMemory.moved(Paths.get(old.path), Paths.get(renamed.path))
        player.seekTo(120_000L)
        until { positions.read().any { it.positionMs == 120_000L } }
        FilePlaceStore.drain()
        assertEquals(renamed.mediaId(), positions.read().single().pathUri)
        goIntoTheVault(renamed)
        FilePlaceStore.drain()
        assertTrue(positions.read().isEmpty())
    }

    @Test
    fun vaultRenameBackRemovesTheSongFromLiveAndSavedQueues() {
        val player = startService().player
        val a = tempFile()
        val b = tempFile()
        val next = tempFile().mediaId()
        player.setMediaItems(listOf(item(a.mediaId()), item(next)))
        idle()
        TextMemory.moved(Paths.get(a.path), Paths.get(b.path))
        TextMemory.moved(Paths.get(b.path), Paths.get(a.path))
        goIntoTheVault(a)
        assertEquals(1, player.mediaItemCount)
        assertEquals(next, player.currentMediaItem!!.mediaId)
        assertEquals(listOf(next), store.read()!!.paths)
    }

    @Test
    fun vaultRenameReusedPathCannotHideAQueuedSong() {
        val player = startService().player
        val a = tempFile()
        val b = tempFile()
        val next = tempFile().mediaId()
        player.setMediaItems(listOf(item(a.mediaId()), item(next)))
        idle()
        TextMemory.moved(Paths.get(a.path), Paths.get(b.path))
        player.addMediaItem(item(a.mediaId()))
        idle()
        goIntoTheVault(a)
        assertEquals(1, player.mediaItemCount)
        assertEquals(next, player.currentMediaItem!!.mediaId)
        assertEquals(listOf(next), store.read()!!.paths)
    }

    @Test
    fun vaultRenameNewQueueAtTheSamePathDoesNotInheritTheOldName() {
        val player = startService().player
        val a = tempFile()
        val b = tempFile()
        val next = tempFile().mediaId()
        player.setMediaItem(item(a.mediaId()))
        idle()
        TextMemory.moved(Paths.get(a.path), Paths.get(b.path))
        player.setMediaItems(listOf(item(a.mediaId()), item(next)))
        idle()
        goIntoTheVault(b)
        assertEquals(2, player.mediaItemCount)
        assertEquals(a.mediaId(), player.currentMediaItem!!.mediaId)
        assertEquals(listOf(a.mediaId(), next), store.read()!!.paths)
    }

    @Test
    fun vaultRenameReplacingTheOnlySongAlsoUpdatesTheSavedPath() {
        val player = startService().player
        val a = tempFile()
        val b = tempFile()
        player.setMediaItem(item(a.mediaId()))
        idle()
        TextMemory.moved(Paths.get(a.path), Paths.get(b.path))
        FilePlaceStore.drain()
        assertEquals(listOf(b.mediaId()), store.read()!!.paths)
        // The new item has the same ID, even the list of IDs is unchanged.
        player.setMediaItem(item(a.mediaId()))
        idle()
        goIntoTheVault(b)
        assertEquals(a.mediaId(), player.currentMediaItem?.mediaId)
        assertEquals(listOf(a.mediaId()), store.read()?.paths)
    }

    @Test
    fun vaultMoveAlsoRemovesARenamedTrackFromUndo() {
        val session = startService()
        val song = tempFile()
        val renamed = tempFile()
        val other = tempFile().mediaId()
        session.player.setMediaItems(listOf(item(song.mediaId()), item(other)))
        clearQueue(session)
        TextMemory.moved(Paths.get(song.path), Paths.get(renamed.path))
        goIntoTheVault(renamed)
        command(session, AudioPlayerCommands.ACTION_UNDO_CLEAR)
        idle()
        assertEquals(listOf(other), store.read()!!.paths)
    }

    @Test
    fun vaultMoveAlsoPrunesTheQueueWaitingForItsPlayer() {
        val song = tempFile()
        val renamed = tempFile()
        val other = Paths.get(tempFile().path)
        val token = AudioQueueRequests.register(AudioQueueRequests.Request(listOf(Paths.get(song.path), other), 1))
        try {
            TextMemory.moved(Paths.get(song.path), Paths.get(renamed.path))
            goIntoTheVault(renamed)
            val pending = AudioQueueRequests.from(token)!!
            assertEquals(listOf(other), pending.paths)
            assertEquals(0, pending.startIndex)
        } finally {
            AudioQueueRequests.release(token)
        }
    }

    @Test
    fun vaultMoveFindsARenamedSongInTheSavedQueueWithoutAService() {
        val song = tempFile()
        val renamed = tempFile()
        store.writeQueue(listOf(song.mediaId(), "smb://nas/other.mp3"))
        store.writePosition(1, 9000L)
        TextMemory.moved(Paths.get(song.path), Paths.get(renamed.path))
        goIntoTheVault(renamed)
        assertEquals(listOf("smb://nas/other.mp3"), store.read()!!.paths)
        assertEquals(9000L, store.read()!!.positionMs)
    }

    @Test
    fun vaultMoveRemovesARenamedSongFromPhoneAndTv() {
        val song = tempFile()
        val renamed = tempFile()
        val session = startService()
        val phone = session.player
        val next = "smb://nas/other.mp3"
        phone.setMediaItems(listOf(item(song.mediaId()), item(next)))
        idle()
        onTv(session, PlayerTransferState.fromPlayer(phone), null) { tv ->
            TextMemory.moved(Paths.get(song.path), Paths.get(renamed.path))
            goIntoTheVault(renamed)
            for (queue in listOf(phone, tv)) {
                assertEquals(1, queue.mediaItemCount)
                assertEquals(next, queue.currentMediaItem!!.mediaId)
            }
            assertEquals(listOf(next), store.read()!!.paths)
        }
    }

    @Test
    fun aSongInTheVaultLeavesTheSavedQueueAndThePlaceStays() {
        val song = tempFile()
        store.writeQueue(listOf("smb://nas/a.mp3", song.mediaId(), "smb://nas/b.mp3"))
        store.writePosition(2, 9_000L)
        goIntoTheVault(song)
        val left = store.read()!!
        assertEquals(listOf("smb://nas/a.mp3", "smb://nas/b.mp3"), left.paths)
        assertEquals(1 to 9_000L, left.currentIndex to left.positionMs)

        // It was the current one: on with the next, from its beginning.
        store.writeQueue(listOf("smb://nas/a.mp3", song.mediaId(), "smb://nas/b.mp3"))
        store.writePosition(1, 9_000L)
        goIntoTheVault(song)
        assertEquals(1 to 0L, store.read()!!.let { it.currentIndex to it.positionMs })

        store.writeQueue(listOf(song.mediaId()))
        goIntoTheVault(song)
        assertNull(store.read())
    }

    @Test
    fun aSongInTheVaultLeavesTheRunningQueueWhichGoesOnWithTheNext() {
        val song = tempFile()
        val session = startService()
        val player = session.player
        player.setMediaItems(
            listOf(item("smb://nas/a.mp3"), item(song.mediaId()), item("smb://nas/b.mp3")), 1, 7_000L
        )
        idle()
        assertTrue(song.mediaId() in store.read()!!.paths)

        goIntoTheVault(song)

        assertEquals(listOf("smb://nas/a.mp3", "smb://nas/b.mp3"), List(2) { player.getMediaItemAt(it).mediaId })
        assertEquals("smb://nas/b.mp3", player.currentMediaItem!!.mediaId)
        assertFalse(shadowOf(controller.get()).isStoppedBySelf)
        assertEquals(listOf("smb://nas/a.mp3", "smb://nas/b.mp3"), store.read()!!.paths)
        // Neither does a later save bring it back.
        player.seekTo(0, 3_000L)
        idle()
        assertEquals(listOf("smb://nas/a.mp3", "smb://nas/b.mp3") to 0, store.read()!!.let { it.paths to it.currentIndex })
    }

    private fun onTv(session: MediaSession, state: PlayerTransferState, order: IntArray?, check: (CastPlayer) -> Unit) {
        val phone = session.player
        val cast = CastPlayer(mockk<CastClient>(relaxed = true)) {
            CastPlayer.Prepared(CastProtocol.Track("http://127.0.0.1/a.ogg", "audio/ogg", null, null, null, null),
                MediaMetadata.EMPTY)
        }
        try {
            cast.start(state, MediaMetadata.EMPTY, null, null, order)
            session.player = cast
            val listener = AudioPlaybackService::class.java.getDeclaredField("castPhaseListener")
                .apply { isAccessible = true }.get(controller.get()) as () -> Unit
            listener()
            check(cast)
        } finally {
            session.player = phone
            cast.release()
        }
    }

    @Test
    fun clearingOnTvDoesNotSaveThePhonesOldChapterOverTheTvPosition() {
        val session = startService()
        val book = "smb://nas/book.m4b"
        val items = listOf(item(book), item("smb://nas/next.mp3"))
        @Suppress("UNCHECKED_CAST")
        val marked = AudioPlaybackService::class.java.getDeclaredField("markedLongForm")
            .apply { isAccessible = true }.get(controller.get()) as MutableMap<String, Boolean>
        marked[book] = true
        val positions = LongFormPositionStore(context)
        val ready = AudioPlaybackService::class.java.getDeclaredField("longFormEntries").apply { isAccessible = true }
        until { ready.get(controller.get()) != null }
        session.player.setMediaItems(items, 0, 600_000L)
        until { positions.read().any { it.pathUri == book && it.positionMs == 600_000L } }
        // The TV reached minute 30 and went on to the next chapter. The phone still stands at minute 10.
        val tv = PlayerTransferState.Builder().setMediaItems(items).setCurrentMediaItemIndex(1).build()
        onTv(session, tv, null) {
            positions.save(book, 1_800_000L, 3_600_000L, System.currentTimeMillis())
            clearQueue(session)
            val io = AudioPlaybackService::class.java.getDeclaredField("ioExecutor")
                .apply { isAccessible = true }.get(controller.get()) as java.util.concurrent.ExecutorService
            io.submit {}.get(5, java.util.concurrent.TimeUnit.SECONDS)
            assertEquals(1_800_000L, positions.read().single { it.pathUri == book }.positionMs)
        }
    }

    @Test
    fun undoOnTvKeepsBothTheOriginalQueueAndItsShuffleOrder() {
        val session = startService()
        val paths = listOf("smb://nas/a.mp3", "smb://nas/b.mp3", "smb://nas/c.mp3")
        val state = PlayerTransferState.Builder().setMediaItems(paths.map(::item)).setCurrentMediaItemIndex(0)
            .setCurrentPosition(17_000L).setPlayWhenReady(true).setShuffleModeEnabled(true).build()
        val order = intArrayOf(2, 0, 1)
        onTv(session, state, order) { cast ->
            clearQueue(session)
            assertNull(store.read())
            command(session, AudioPlayerCommands.ACTION_UNDO_CLEAR)
            idle()
            assertTrue(AudioPlaybackService.hasItem.value!!)
            assertEquals(order.toList(), cast.handBack().second!!.toList())
            assertEquals(paths, store.read()!!.paths)
            assertEquals(0 to 17_000L, store.read()!!.let { it.currentIndex to it.positionMs })
            assertTrue(cast.playWhenReady)
            cast.shuffleModeEnabled = false
            assertEquals(paths, List(3) { cast.getMediaItemAt(it).mediaId })
        }
    }

    @Test(timeout = 30_000)
    fun castingPersistsTheTvQueueAndPosition() {
        val session = startService()
        val first = item("smb://nas/a.mp3")
        val second = item("smb://nas/b.mp3")
        val original = session.player
        original.setMediaItems(listOf(first, second), 1, 0L)
        idle()

        val loads = AtomicInteger()
        val client = mockk<CastClient>(relaxed = true)
        every { client.load(any(), any(), any()) } answers { loads.incrementAndGet(); 42 }
        val cast = CastPlayer(client) {
            CastPlayer.Prepared(
                CastProtocol.Track("http://127.0.0.1/a.ogg", "audio/ogg", null, null, null, null),
                MediaMetadata.EMPTY
            )
        }
        val transfer = PlayerTransferState.Builder()
            .setMediaItems(listOf(first, second))
            .setCurrentMediaItemIndex(1)
            .setCurrentPosition(0L)
            .setPlayWhenReady(true)
            .build()
        cast.start(transfer, MediaMetadata.EMPTY, null, null, null)
        idleMainUntil { loads.get() == 1 }
        session.player = cast
        val phaseListener = AudioPlaybackService::class.java.getDeclaredField("castPhaseListener")
            .apply { isAccessible = true }.get(controller.get()) as () -> Unit
        phaseListener()

        val third = item("smb://nas/c.mp3")
        cast.addMediaItems(listOf(third))
        cast.onMediaStatus(CastProtocol.MediaStatus(1, "PLAYING", null, 15.0, 3_600.0, 42))
        idleMainUntil {
            store.read()?.let { it.paths.size == 3 && it.positionMs in 15_000L..15_999L } == true
        }

        val saved = store.read()!!
        assertEquals(listOf("smb://nas/a.mp3", "smb://nas/b.mp3", "smb://nas/c.mp3"), saved.paths)
        assertEquals(1, saved.currentIndex)
        assertTrue(saved.positionMs in 15_000L..15_999L)
        session.player = original
        cast.release()
    }

    @Test
    fun aLongFormPositionStaysPendingWhileItsStoreIsNotReady() {
        startService()
        val service = controller.get()
        AudioPlaybackService::class.java.getDeclaredField("longFormEntries")
            .apply { isAccessible = true }.set(service, null)
        val pending = AudioPlaybackService::class.java.getDeclaredField("pendingLongForm")
            .apply { isAccessible = true }.get(service) as PendingLongFormPositions
        val mediaId = "content://media/external/audio/1"

        AudioPlaybackService::class.java.getDeclaredMethod(
            "saveLongForm", String::class.java, Long::class.javaPrimitiveType, Long::class.javaPrimitiveType
        ).apply { isAccessible = true }.invoke(service, mediaId, 60_000L, 3_600_000L)

        assertTrue(pending.take(mediaId) != null)
    }

    @Test
    fun manyDistinctTracksDoNotAccumulateInTheLongFormCaches() {
        startService()
        val service = controller.get()
        AudioPlaybackService::class.java.getDeclaredField("longFormEntries")
            .apply { isAccessible = true }.set(service, null)
        val saveLongForm = AudioPlaybackService::class.java.getDeclaredMethod(
            "saveLongForm", String::class.java, Long::class.javaPrimitiveType, Long::class.javaPrimitiveType
        ).apply { isAccessible = true }

        repeat(600) { saveLongForm.invoke(service, "smb://nas/$it.mp3", 1_000L, 60_000L) }

        val marked = AudioPlaybackService::class.java.getDeclaredField("markedLongForm")
            .apply { isAccessible = true }.get(service) as Map<*, *>
        val lookups = AudioPlaybackService::class.java.getDeclaredField("markedLookups")
            .apply { isAccessible = true }.get(service) as Set<*>
        assertTrue(marked.size <= 512)
        assertTrue(lookups.isEmpty())
    }

    @Test
    fun loudnessWaitsForTheMeasurementAndRetriesOnReenableWithoutRestartingOnEveryTap() {
        val saved = AudioSettingsStore.read()
        val release = CountDownLatch(1)
        try {
            AudioSettingsStore.write(AudioSettings())
            val session = startService()
            val service = controller.get()
            val player = session.player
            val chain = AudioPlaybackService::class.java.getDeclaredField("klang")
                .apply { isAccessible = true }.get(service) as KlangProcessors
            val attempts = AtomicInteger()
            val analysis = mockk<LoudnessAnalysis>()
            every { analysis.cachedOrMeasure(any()) } answers {
                when (attempts.incrementAndGet()) {
                    1 -> { release.await(); null }
                    2 -> ReplayGainInfo(2f)
                    else -> error("unexpected new measurement")
                }
            }
            AudioPlaybackService::class.java.getDeclaredField("loudness\$delegate")
                .apply { isAccessible = true }.set(service, lazyOf(analysis))
            fun apply(enabled: Boolean, db: Float) {
                AudioSettingsStore.write(AudioSettings(normalizationEnabled = enabled, normalizationPreampDb = db))
                command(session, AudioPlayerCommands.ACTION_APPLY_SETTINGS)
                idle()
            }

            player.setMediaItem(item(Uri.fromFile(tempFile()).toString()))
            idle()
            apply(true, 6f)
            until { attempts.get() == 1 }
            assertEquals(AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_DISABLED,
                player.trackSelectionParameters.audioOffloadPreferences.audioOffloadMode)
            assertEquals(0f, chain.truePeak.gainDb, 0f)
            apply(true, 7f)
            assertEquals(0f, chain.truePeak.gainDb, 0f)
            release.countDown()
            until { chain.truePeak.gainDb == 7f }
            apply(true, 6f)
            assertEquals(6f, chain.truePeak.gainDb, 0f)
            assertEquals(1, attempts.get())
            apply(false, 6f)
            assertEquals(0f, chain.truePeak.gainDb, 0f)
            apply(true, 6f)
            until { chain.truePeak.gainDb == 3f }
            player.setMediaItem(item("content://other/song"))
            idle()
            assertEquals(6f, chain.truePeak.gainDb, 0f)
            assertEquals(2, attempts.get())
        } finally {
            release.countDown()
            AudioSettingsStore.write(saved)
        }
    }

    @Test
    fun aLoudnessResultQueuedAfterDestroyDoesNotTouchTheService() {
        startService()
        val service = controller.get()
        val file = tempFile()
        val player = AudioPlaybackService::class.java.getDeclaredField("player")
            .apply { isAccessible = true }.get(service) as androidx.media3.exoplayer.ExoPlayer
        player.setMediaItem(AudioPlaybackService.mediaItem(Uri.fromFile(file).toString(), "Song"))
        idle()
        val captured = AtomicReference<Runnable?>()
        val capturedHandler = mockk<Handler>(relaxed = true)
        every { capturedHandler.post(any()) } answers { captured.set(firstArg()); true }
        AudioPlaybackService::class.java.getDeclaredField("handler")
            .apply { isAccessible = true }.set(service, capturedHandler)
        val analysis = mockk<LoudnessAnalysis>()
        every { analysis.cachedOrMeasure(any()) } returns ReplayGainInfo(-1f, 0.5f)
        AudioPlaybackService::class.java.getDeclaredField("loudness\$delegate")
            .apply { isAccessible = true }.set(service, lazyOf(analysis))
        AudioPlaybackService::class.java.getDeclaredField("soundSettings")
            .apply { isAccessible = true }.set(service, AudioSettings(normalizationEnabled = true))

        AudioPlaybackService::class.java.getDeclaredMethod("measureLoudnessIfUntagged")
            .apply { isAccessible = true }.invoke(service)
        idleMainUntil { captured.get() != null }
        AudioPlaybackService::class.java.getDeclaredField("destroyed")
            .apply { isAccessible = true }.setBoolean(service, true)

        captured.get()!!.run()

        val measuring = AudioPlaybackService::class.java.getDeclaredField("measuring")
            .apply { isAccessible = true }.get(service)
        val replayGain = AudioPlaybackService::class.java.getDeclaredField("replayGain")
            .apply { isAccessible = true }.get(service)
        assertTrue(measuring != null)
        assertNull(replayGain)
    }

    /** Not in the queue, but the service knows its place from its start: back from the vault it begins at the beginning. */
    @Test
    fun anAudiobookInTheVaultIsForgottenByAPlayerThatPlaysSomethingElse() {
        val book = tempFile()
        LongFormPositionStore(context).save(book.mediaId(), 600_000L, 3_600_000L, System.currentTimeMillis())
        val session = startService()
        val callback = session.callback()
        fun start() = callback.onSetMediaItems(session, own, listOf(item(book.mediaId())), C.INDEX_UNSET, C.TIME_UNSET)
            .await().startPositionMs
        assertEquals(600_000L, start())
        session.player.setMediaItems(listOf(item("smb://nas/a.mp3")))
        idle()

        goIntoTheVault(book)

        assertEquals(C.TIME_UNSET, start())
        assertEquals(1, session.player.mediaItemCount)
    }

    @Test
    fun theOnlySongInTheVaultEndsPlaybackAndIsSavedAgainOnceItIsBack() {
        val song = tempFile()
        val session = startService()
        session.player.setMediaItems(listOf(item(song.mediaId())))
        idle()

        goIntoTheVault(song)

        assertEquals(0, session.player.mediaItemCount)
        assertTrue(shadowOf(controller.get()).isStoppedBySelf)
        assertNull(store.read())

        // Restored and played before the service ended.
        session.player.setMediaItems(listOf(item(song.mediaId())))
        idle()
        assertEquals(listOf(song.mediaId()), store.read()!!.paths)
    }

    @Test
    fun otherAppsOnlyControlPlayback() {
        val session = startService()
        val callback = session.callback()
        val other = controllerInfo("com.example.remote", trusted = false)

        val ownConnection = callback.onConnect(session, own)
        assertTrue(ownConnection.availableSessionCommands.contains(AudioPlayerCommands.SLEEP_TIMER))
        assertTrue(ownConnection.availableSessionCommands.contains(AudioPlayerCommands.CLOSE))
        val otherConnection = callback.onConnect(session, other)
        assertFalse(otherConnection.availableSessionCommands.contains(AudioPlayerCommands.CLOSE))
        assertTrue(ownConnection.availableSessionCommands.contains(AudioPlayerCommands.UNDO_CLEAR))
        assertFalse(otherConnection.availableSessionCommands.contains(AudioPlayerCommands.UNDO_CLEAR))
        assertTrue(otherConnection.availablePlayerCommands.contains(Player.COMMAND_PLAY_PAUSE))
        assertFalse(otherConnection.availablePlayerCommands.contains(Player.COMMAND_CHANGE_MEDIA_ITEMS))
        assertFalse(otherConnection.availablePlayerCommands.contains(Player.COMMAND_SET_SHUFFLE_MODE))

        assertEquals(
            SessionResult.RESULT_ERROR_PERMISSION_DENIED,
            command(session, AudioPlayerCommands.ACTION_CLOSE, from = other).resultCode
        )
        assertEquals(SessionResult.RESULT_ERROR_NOT_SUPPORTED, command(session, "unknown").resultCode)

        // A file URI from another app is never opened with Ordo's file access.
        expectFailure<SecurityException>(callback.onAddMediaItems(session, other, listOf(item("file:///data/x.mp3"))))
        expectFailure<SecurityException>(
            callback.onSetMediaItems(session, other, listOf(item("file:///data/x.mp3")), 0, 0L)
        )
        // A search ("play X") needs a trusted controller such as the Assistant.
        val search = MediaItem.Builder()
            .setRequestMetadata(MediaItem.RequestMetadata.Builder().setSearchQuery("Beatles").build()).build()
        expectFailure<SecurityException>(callback.onAddMediaItems(session, other, listOf(search)))
        val assistant = controllerInfo("com.google.android.googlequicksearchbox", trusted = true)
        // Nothing in the (empty) library matches: the request fails so the Assistant says so.
        expectFailure<NoSuchElementException>(callback.onSetMediaItems(session, assistant, listOf(search), 0, 0L))
        expectFailure<NoSuchElementException>(callback.onAddMediaItems(session, assistant, listOf(search)))

        // Ordo's own screen hands over its items unchanged.
        val items = listOf(item("smb://nas/a.mp3"))
        assertEquals(items, callback.onAddMediaItems(session, own, items).await())
    }

    /** The queue names every file with its full path, for a server with the user: no other app gets to read it. */
    @Test
    fun onlyOrdoTheSystemAndTrustedAppsReadTheQueue() {
        val session = startService()
        val callback = session.callback()
        fun readsQueue(controller: MediaSession.ControllerInfo) =
            callback.onConnect(session, controller).availablePlayerCommands.let {
                it.contains(Player.COMMAND_GET_TIMELINE) || it.contains(Player.COMMAND_GET_CURRENT_MEDIA_ITEM)
            }
        assertFalse(readsQueue(controllerInfo("com.example.other", trusted = false)))
        assertTrue(readsQueue(own))
        assertTrue(readsQueue(controllerInfo("com.example.car", trusted = true)))
        // Bluetooth and headsets.
        val legacy = MediaSession.ControllerInfo.createTestOnlyControllerInfo(
            "com.android.bluetooth", 0, 1_002, MediaSession.ControllerInfo.LEGACY_CONTROLLER_VERSION, 0, false,
            Bundle.EMPTY, true
        )
        assertTrue(readsQueue(legacy))
    }

    @Test
    fun theOwnScreenCanReadTheSoundStatusAndApplySettings() {
        val session = startService()
        assertEquals(
            SessionResult.RESULT_SUCCESS, command(session, AudioPlayerCommands.ACTION_APPLY_SETTINGS).resultCode
        )
        val status = soundStatus(session)
        assertFalse(status.getBoolean(AudioPlayerCommands.EXTRA_SONG_BIT_PERFECT))
        assertFalse(status.getBoolean(AudioPlayerCommands.EXTRA_SLEEP_ACTIVE))
    }

    @Test
    fun aControllerSpeedIsClampedRememberedAndRestored() {
        val saved = AudioSettingsStore.read()
        try {
            AudioSettingsStore.write(saved.copy(speed = 1f))
            val session = startService()
            val callback = session.callback()
            val other = controllerInfo("com.example.car", trusted = true)
            assertTrue(
                callback.onConnect(session, other).availablePlayerCommands
                    .contains(Player.COMMAND_SET_SPEED_AND_PITCH)
            )

            session.player.setPlaybackSpeed(2.5f)
            assertEquals(2.5f, session.player.playbackParameters.speed, 0f)
            until { AudioSettingsStore.read().speed == 2.5f }
            assertEquals(
                AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_DISABLED,
                session.player.trackSelectionParameters.audioOffloadPreferences.audioOffloadMode
            )

            session.player.setPlaybackSpeed(4f)
            assertEquals(3f, session.player.playbackParameters.speed, 0f)
            until { AudioSettingsStore.read().speed == 3f }

            session.player.setPlaybackSpeed(0.1f)
            assertEquals(0.5f, session.player.playbackParameters.speed, 0f)
            until { AudioSettingsStore.read().speed == 0.5f }

            controller.destroy()
            val restarted = startService()
            assertEquals(0.5f, restarted.player.playbackParameters.speed, 0f)
        } finally {
            AudioSettingsStore.write(saved)
        }
    }

    @Test
    fun bitPerfectIgnoresASpeedChangeFromAController() {
        val saved = AudioSettingsStore.read()
        try {
            AudioSettingsStore.write(saved.copy(speed = 2.5f, bitPerfectUsb = true))
            val session = startService()
            val service = controller.get()
            val hiRes = AudioPlaybackService::class.java.getDeclaredField("hiRes")
                .apply { isAccessible = true }.get(service)
            hiRes.javaClass.getDeclaredField("plan").apply { isAccessible = true }.set(
                hiRes,
                OutputPlan.BitPerfect(MixerOption(48_000, AudioFormat.ENCODING_PCM_16BIT, 2, true))
            )
            AudioPlaybackService::class.java.getDeclaredMethod("publishOutput")
                .apply { isAccessible = true }.invoke(service)
            assertTrue(session.sessionExtras.getBoolean(AudioPlayerCommands.EXTRA_SONG_BIT_PERFECT))

            session.player.setPlaybackSpeed(2f)

            assertEquals(1f, session.player.playbackParameters.speed, 0f)
            assertEquals(2.5f, AudioSettingsStore.read().speed, 0f)
        } finally {
            AudioSettingsStore.write(saved)
        }
    }

    @Test
    fun headphonesComingAndGoingAreReportedToTheSoundSheet() {
        val session = startService()
        assertFalse(soundStatus(session).getBoolean(AudioPlayerCommands.EXTRA_HEADPHONES))
        val audio = shadowOf(context.getSystemService(AudioManager::class.java))
        val headphones = AudioDeviceInfoBuilder.newBuilder().setType(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP).build()
        audio.addOutputDevice(headphones, true)
        idle()
        assertTrue(soundStatus(session).getBoolean(AudioPlayerCommands.EXTRA_HEADPHONES))
        audio.removeOutputDevice(headphones, true)
        idle()
        assertFalse(soundStatus(session).getBoolean(AudioPlayerCommands.EXTRA_HEADPHONES))
    }

    @Test
    fun aPlayingQueueIsSavedAndPausedThroughTheSession() {
        val session = startService()
        val player = session.player
        player.setMediaItems(listOf(item("smb://nas/a.mp3"), item("smb://nas/b.mp3")))
        player.play()
        idle()
        assertTrue(player.playWhenReady)
        player.pause()
        idle()
        assertFalse(player.playWhenReady)
        player.playWhenReady = true
        idle()
        assertTrue(player.playWhenReady)
        player.stop()
        idle()
        assertEquals(Player.STATE_IDLE, player.playbackState)
        // "Play next": right after the current song.
        player.addMediaItems(1, listOf(item("smb://nas/n.mp3")))
        idle()
        assertEquals("smb://nas/n.mp3", player.getMediaItemAt(1).mediaId)
        assertEquals(listOf("smb://nas/a.mp3", "smb://nas/n.mp3", "smb://nas/b.mp3"), store.read()!!.paths)
    }

    @Test
    fun mediaItemsAreNamedAfterTheirFile() {
        fun title(pathUri: String, known: String? = null) =
            AudioPlaybackService.mediaItem(pathUri, known).mediaMetadata.displayTitle.toString()
        assertEquals("b.mp3", title("smb://nas/music/b.mp3"))
        assertEquals("7", title("content://media/external/audio/7"))
        assertEquals("Known", title("content://x/1", "Known"))
        assertEquals("smb://nas/music/b.mp3", AudioPlaybackService.mediaItem("smb://nas/music/b.mp3").mediaId)
    }

    private inline fun <reified T : Throwable> expectFailure(future: ListenableFuture<*>) {
        try {
            future.await()
            fail("expected ${T::class.java.simpleName}")
        } catch (e: ExecutionException) {
            assertTrue(e.cause.toString(), e.cause is T)
        }
    }
}
