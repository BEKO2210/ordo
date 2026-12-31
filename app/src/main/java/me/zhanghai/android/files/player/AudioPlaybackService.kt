/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.player

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.ContentResolver
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.WorkerThread
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.PlayerTransferState
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.TrackSelectionParameters.AudioOffloadPreferences
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.ShuffleOrder
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import androidx.core.content.ContextCompat
import androidx.core.os.bundleOf
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.media3.common.PlaybackException
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import java.net.URI
import java.util.IdentityHashMap
import java.util.concurrent.Callable
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.FutureTask
import androidx.media3.session.SessionCommands
import java8.nio.file.Paths
import me.zhanghai.android.files.R
import me.zhanghai.android.files.about.RateOrdo
import me.zhanghai.android.files.player.cast.CastManager
import me.zhanghai.android.files.trash.Trash
import me.zhanghai.android.files.viewer.FilePlaceStore
import me.zhanghai.android.files.viewer.MediaMemory
import me.zhanghai.android.files.viewer.MediaNames
import me.zhanghai.android.files.player.cast.CastPlayback
import me.zhanghai.android.files.player.cast.CastPlayer
import me.zhanghai.android.files.player.headphones.HeadphoneOutput
import me.zhanghai.android.files.player.output.HiResOutput
import me.zhanghai.android.files.player.output.OutputPlan
import me.zhanghai.android.files.player.output.OutputPolicy
import me.zhanghai.android.files.viewer.PathChanges
import me.zhanghai.android.files.viewer.audio.AudioPlayerActivity
import me.zhanghai.android.files.viewer.audio.MusicCatalog
import me.zhanghai.android.files.viewer.audio.MusicFilter
import me.zhanghai.android.files.viewer.audio.MusicLibrary
import me.zhanghai.android.files.viewer.audio.MusicSelection
import me.zhanghai.android.files.viewer.audio.isMarkedLongFormBlocking
import me.zhanghai.android.files.viewer.audio.queryMusicBlocking
import me.zhanghai.android.files.viewer.video.sound.VideoSpatial
import me.zhanghai.android.files.launcher.BuiltInApp
import me.zhanghai.android.files.launcher.LauncherIcons
import java8.nio.file.NoSuchFileException

@UnstableApi
class AudioPlaybackService : MediaSessionService() {
    private lateinit var player: ExoPlayer
    private lateinit var mediaSession: MediaSession
    private var mediaNotificationProvider: DefaultMediaNotificationProvider? = null
    private lateinit var stateStore: PlaybackStateStore
    // Opened on first use, which is on the I/O executor.
    private val playHistory: PlayHistoryStore by lazy { PlayHistoryStore(applicationContext) }
    // The song last counted (play history, rating hint); a pause and resume of the same song is not a new play.
    private var lastCountedMediaId: String? = null
    // The store is opened and used only on the I/O executor; player callbacks decide from this main-thread copy.
    private var longForm: LongFormPositionStore? = null
    private var longFormEntries: List<LongFormPositionStore.Entry>? = null
    private val longFormReady = mutableListOf<() -> Unit>()
    // What MediaStore says about a file (audiobook or podcast), asked once per file on the I/O executor.
    private val markedLongForm = HashMap<String, Boolean>()
    private val markedLookups = HashSet<String>()
    private val pendingLongForm = PendingLongFormPositions()
    // The track that just continued at its stored position: its start is not saved over the stored one.
    private var resumingMediaId: String? = null
    private var resumedMediaId: String? = null
    private var resumedPositionMs = 0L
    private var resumedAtMs = 0L
    private var trackedMediaId: String? = null
    private var trackedDurationMs = 0L
    private var destroyed = false
    private lateinit var soundEffects: SoundEffectController
    private val klang = KlangProcessors()
    private val boost get() = klang.truePeak.boost
    private lateinit var boostOutput: VolumeBoostOutput
    // Surround layouts the system's spatializer renders itself; Ordo's virtual surround leaves those alone.
    private var spatialChannels: Set<Int> = emptySet()
    private val spatial by lazy {
        VideoSpatial(this, handler) {
            spatialChannels = it
            applyKlang()
        }
    }
    private lateinit var hiRes: HiResOutput
    // The AudioTrack runs offloaded (decoded in the audio DSP); from Media3's onAudioTrackInitialized.
    private var offloaded = false
    private var outputLabel: String? = null
    private var outputBitPerfect = false
    private lateinit var audioFocusController: AudioFocusController
    private val handler = Handler(Looper.getMainLooper())
    private val ioExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private var lastQueue: List<String>? = null
    // Index in the player's queue to index in the persisted queue, or -1 for items that are never persisted.
    private var persistedIndices = IntArray(0)
    private var soundSettings = AudioSettings()
    private var replayGain: ReplayGainInfo? = null
    private val loudness: LoudnessAnalysis by lazy { LoudnessAnalysis(applicationContext) }
    // The item whose loudness is being measured, so a late result for an earlier song is dropped.
    private var measuring: java.io.File? = null
    // A pre-amp tap must not start another attempt after a timeout. Retry on replay or re-enabling.
    private var attemptedPath: String? = null
    private var measurement: java.util.concurrent.Future<*>? = null
    // Its own low-priority thread: a slow or hostile file never holds up playback, saving or restoring the queue.
    private val loudnessExecutor: ExecutorService = Executors.newSingleThreadExecutor { task ->
        Thread({
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
            task.run()
        }, "ordo-loudness")
    }
    private var sleepDeadlineElapsedMs: Long? = null
    private var sleepSelectionMinutes = 0
    private var sleepAtEndOfTrack = false
    private var sleepVolume = 1f
    private var focusVolume = 1f
    private var transportVolume = 1f
    private val activePlayer: Player
        get() = if (::mediaSession.isInitialized) mediaSession.player else player
    // Gentle play, pause and stop (TransportFader); a pulled-out headphone still pauses at once.
    private val fader = TransportFader(
        { SystemClock.uptimeMillis() }, { action, delay -> handler.postDelayed(action, delay) },
        { handler.removeCallbacks(it) }
    ) {
        transportVolume = it
        if (::player.isInitialized) updatePlayerVolume()
    }
    private var pausedForDisconnectedHeadphones = false
    private val savePosition = object : Runnable {
        override fun run() {
            persistPosition()
            if (::player.isInitialized && activePlayer.isPlaying) {
                handler.postDelayed(this, POSITION_SAVE_INTERVAL_MS)
            }
        }
    }
    private val sleepTimer = object : Runnable {
        override fun run() {
            if (!::mediaSession.isInitialized) return
            // The session's player: while casting that is the TV (CastManager), and the phone's is paused already.
            val heard = mediaSession.player
            val deadline = sleepDeadlineElapsedMs
            sleepVolume = when {
                deadline != null -> SleepTimerSchedule.volume(deadline, SystemClock.elapsedRealtime())
                sleepAtEndOfTrack -> SleepTimerSchedule.endOfTrackVolume(heard.duration, heard.currentPosition)
                else -> 1f
            }
            updatePlayerVolume()
            if (sleepVolume <= 0f) {
                // Local pause must not fade in from transportVolume 1 while sleepVolume is still 0.
                if (CastManager.phase == CastManager.Phase.CASTING) heard.pause()
                else {
                    audioFocusController.onUserPause()
                    fader.immediate { player.pause() }
                }
                cancelSleepTimer()
            } else if (deadline != null || sleepAtEndOfTrack) {
                handler.postDelayed(this, SLEEP_UPDATE_INTERVAL_MS)
            }
        }
    }

    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            // playWhenReady, not isPlaying: while buffering, the music would otherwise go on aloud afterwards.
            if (intent.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY && player.playWhenReady) {
                boost.reset()
                pausedForDisconnectedHeadphones = true
                // At once, no fade: the speaker must not keep playing aloud for another 120 ms.
                fader.immediate { player.pause() }
            }
        }
    }

    private val audioDeviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
            boostOutput.refresh()
            // The headphone crossfeed follows the route: on with headphones, off on the speaker; a USB DAC may
            // switch bit-perfect on.
            applySoundSettings()
            if (!soundSettings.resumeOnHeadphones || !pausedForDisconnectedHeadphones) return
            if (addedDevices.any(HeadphoneOutput::isHeadphones)) {
                pausedForDisconnectedHeadphones = false
                // Another player (a film in Ordo Video, another app) started meanwhile: the headphones are for it.
                // Paused, this service holds no audio focus, so it never heard of that one.
                if (!getSystemService(AudioManager::class.java).isMusicActive) player.play()
            }
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
            boostOutput.refresh()
            // Also gives the mixer back when the USB DAC is gone.
            applySoundSettings()
        }
    }

    private var missingInARow = 0
    private var silentVideo: String? = null

    // This queue was heard already: a server that is away now had its connection cut, and the music waits for it. One
    // that never answered is reported soon. Read by the player's own threads too.
    @Volatile
    private var hasPlayed = false

    private val playerListener = object : Player.Listener {
        override fun onTracksChanged(tracks: androidx.media3.common.Tracks) {
            if (tracks.groups.any { it.type == C.TRACK_TYPE_AUDIO }) {
                silentVideo = null
                return
            }
            if (!tracks.groups.any { it.type == C.TRACK_TYPE_VIDEO }) return
            silentVideo = player.currentMediaItem?.mediaId
            pauseSilentVideo()
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (playWhenReady && silentVideo != null && silentVideo == player.currentMediaItem?.mediaId) pauseSilentVideo()
        }

        override fun onTimelineChanged(timeline: Timeline, reason: Int) {
            if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) missingInARow = 0
            if (activePlayer !is CastPlayer) persistReplacementQueue(timeline)
        }

        /** A song that was deleted, moved or renamed since it was queued does not end the music: on with the next. */
        override fun onPlayerError(error: PlaybackException) {
            val isMissing = generateSequence<Throwable>(error) { it.cause }
                .any { it is NoSuchFileException || it is java.io.FileNotFoundException }
            // Counted, or a repeated queue of missing songs would never stop.
            if (!isMissing || !player.hasNextMediaItem() || ++missingInARow >= player.mediaItemCount) return
            player.seekToNextMediaItem()
            player.prepare()
        }

        override fun onAudioSessionIdChanged(audioSessionId: Int) {
            // Media3 explicitly reports replacement AudioTrack sessions here; effects must follow the new ID.
            // https://developer.android.com/reference/androidx/media3/common/Player.Listener#onAudioSessionIdChanged(int)
            soundEffects.attach(audioSessionId)
        }

        // Paused (after its fade), stopped, ended or waiting after a seek: nothing is heard, the effects may switch.
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            // Playing again by any means ends the pause for unplugged headphones: a later Bluetooth connection must
            // not start music the user paused by hand meanwhile.
            if (isPlaying) {
                pausedForDisconnectedHeadphones = false
                missingInARow = 0
                hasPlayed = true
            }
            soundEffects.setAudible(isPlaying)
            // Ordo's video player may have set the mixer for a film meanwhile; take it back for this song.
            // Paused, Ordo Video gets a normal mixer.
            // Buffering after a seek keeps the mixer: the AudioTrack reopens with it (GE-7).
            if (isPlaying) hiRes.onConfigure(hiRes.track)
            else if (!player.playWhenReady || player.playbackState != Player.STATE_BUFFERING) hiRes.suspend()
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int
        ) {
            // The phone still holds the chapter it handed to the TV, at the old position.
            if (activePlayer !is CastPlayer) saveLeftLongForm(oldPosition, newPosition, reason)
        }

        override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
            val bypassed = ::hiRes.isInitialized && hiRes.plan is OutputPlan.BitPerfect
            val speed = constrainedSpeed(playbackParameters.speed)
            if (playbackParameters.speed != speed) {
                player.playbackParameters = PlaybackParameters(speed, playbackParameters.pitch)
                return
            }
            if (bypassed) return
            val stored = AudioSettingsStore.read()
            if (stored.speed != speed) AudioSettingsStore.write(stored.copy(speed = speed))
            if (soundSettings.speed != speed) {
                soundSettings = soundSettings.copy(speed = speed)
                applyOffload()
            }
        }

        override fun onEvents(player: Player, events: Player.Events) {
            if (events.contains(Player.EVENT_TIMELINE_CHANGED)) {
                persistQueue()
            }
            if (events.containsAny(
                    Player.EVENT_TIMELINE_CHANGED,
                    Player.EVENT_MEDIA_ITEM_TRANSITION,
                    Player.EVENT_POSITION_DISCONTINUITY,
                    Player.EVENT_PLAY_WHEN_READY_CHANGED,
                    Player.EVENT_PLAYBACK_STATE_CHANGED
                )) {
                persistPosition()
            }
            if (events.containsAny(
                    Player.EVENT_REPEAT_MODE_CHANGED,
                    Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED
                )) {
                stateStore.writeModes(
                    PlaybackStateStore.Modes(player.shuffleModeEnabled, player.repeatMode)
                )
            }
            if (events.contains(Player.EVENT_IS_PLAYING_CHANGED)) {
                handler.removeCallbacks(savePosition)
                persistPosition()
                if (player.isPlaying) handler.postDelayed(savePosition, POSITION_SAVE_INTERVAL_MS)
            }
            if (events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION)) lastCountedMediaId = null
            if (events.containsAny(Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_IS_PLAYING_CHANGED)) {
                countPlay()
            }
            if (events.containsAny(Player.EVENT_TRACKS_CHANGED, Player.EVENT_MEDIA_ITEM_TRANSITION)) {
                if (events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION)) {
                    attemptedPath = null
                    replayGain = null
                }
                replayGain = ReplayGainMetadata.fromTracks(player.currentTracks) ?: replayGain
                measureLoudnessIfUntagged()
                applyEffects()
            }
            if (events.contains(Player.EVENT_PLAY_WHEN_READY_CHANGED)) {
                if (player.playWhenReady) audioFocusController.requestForPlayback()
                else {
                    audioFocusController.onPlaybackPaused()
                    // Paused while buffering: isPlaying was already false, so onIsPlayingChanged did not suspend.
                    if (!events.contains(Player.EVENT_IS_PLAYING_CHANGED)) hiRes.suspend()
                }
            }
            if (events.contains(Player.EVENT_PLAYBACK_STATE_CHANGED) &&
                (player.playbackState == Player.STATE_ENDED || player.playbackState == Player.STATE_IDLE)) boost.reset()
            if (events.contains(Player.EVENT_PLAYBACK_STATE_CHANGED) &&
                player.playbackState == Player.STATE_ENDED && sleepAtEndOfTrack) {
                cancelSleepTimer()
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED || mediaItem == null) boost.reset()
            else if (!boost.state.following) boost.nextItem()
            if (mediaItem?.mediaId != silentVideo) silentVideo = null
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED) hasPlayed = false
            // The user jumped in the queue (next, previous, a tap): a book continues where it stopped. A new queue is
            // handled in onSetMediaItems and a restored one has its own position; when the queue moves on by itself
            // (AUTO) the next file starts at 0 and nothing is seeked.
            if (mediaItem != null && reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK) {
                // Until the stored place is read: this item stands at 0 now, and that must not be written over it.
                resumingMediaId = mediaItem.mediaId
                resumeFromStoreAfterFileCheck(
                    mediaItem.mediaId, player.currentPosition, storedId = queueNames.current(mediaItem),
                    isWanted = { player.currentMediaItem?.mediaId == mediaItem.mediaId }
                ) { position ->
                    if (position == null && resumingMediaId == mediaItem.mediaId) resumingMediaId = null
                    if (position != null && player.currentMediaItem?.mediaId == mediaItem.mediaId) {
                        player.seekTo(position)
                    }
                }
            }
            if (mediaItem?.mediaId == resumedMediaId) {
                publishResumeIfCurrent()
            } else {
                resumedMediaId = null
                resumedAtMs = 0L
                publishExtras()
            }
            // The Wi-Fi lock only for files on a server: with the screen off it keeps Wi-Fi out of power saving.
            player.setWakeMode(
                if (mediaItem?.localConfiguration?.uri?.scheme == "file") C.WAKE_MODE_LOCAL else C.WAKE_MODE_NETWORK
            )
            // Repeat-one starts the same song again (REASON_REPEAT) and never ends: that is the end of the track too.
            if (sleepAtEndOfTrack && (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO ||
                    reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT)) {
                player.pause()
                cancelSleepTimer()
            }
        }
    }

    private fun pauseSilentVideo() {
        player.pause()
        android.widget.Toast.makeText(applicationContext,
            getString(R.string.video_no_audio, player.mediaMetadata.shownTitle.orEmpty()),
            android.widget.Toast.LENGTH_LONG).show()
    }

    /**
     * A song that starts to play counts once: for the rating hint, and in Ordo Music's history (`content://` songs
     * of other apps never get there).
     */
    private fun countPlay() {
        val mediaId = player.currentMediaItem?.mediaId ?: return
        if (!player.isPlaying || mediaId == lastCountedMediaId) return
        lastCountedMediaId = mediaId
        val now = System.currentTimeMillis()
        ioExecutor.execute { RateOrdo.recordSuccess(applicationContext) }
        val name = player.currentMediaItem?.let(queueNames::current) ?: return
        if (isOwnMediaId(name)) MediaMemory.save(name) { playHistory.record(it, now) }
    }

    override fun onCreate() {
        super.onCreate()
        ioExecutor.execute {
            val store = LongFormPositionStore(applicationContext)
            val entries = store.read()
            handler.post {
                if (destroyed) return@post
                longForm = store
                longFormEntries = entries
                pendingLongForm.drain().forEach { (mediaId, pending) ->
                    saveLongForm(mediaId, pending.positionMs, pending.durationMs)
                }
                longFormReady.toList().also { longFormReady.clear() }.forEach { it() }
            }
        }
        // The application context already resolved its preferences folder; the service's own would check it on the
        // main thread again.
        // The player needs shuffle and repeat before its first item, so the few-KB file is read here. It is usually
        // warm already (AppInitializers.preloadStartPreferences); on a cold start the service can win that race.
        val readPolicy = android.os.StrictMode.allowThreadDiskReads()
        stateStore = try { PlaybackStateStore(applicationContext).also { it.readModes() } } finally {
            android.os.StrictMode.setThreadPolicy(readPolicy)
        }
        soundSettings = AudioSettingsStore.read()
        // A platform effect is only ever switched in silence, or inside a short dip while music plays.
        soundEffects = SoundEffectController(handler) { action ->
            if (::player.isInitialized && player.isPlaying) fader.duck(action) else fader.immediate(action)
        }
        boostOutput = VolumeBoostOutput(getSystemService(AudioManager::class.java), handler, boost) {
            soundEffects.volumeBoosted = it.state.percent > VolumeBoost.NORMAL
            if (running === this) boostData.value = it
        }
        applyKlang()
        hiRes = HiResOutput(this, allowsBitPerfect = true).apply {
            // The song went bit-perfect or not: its stages follow (the platform effects too).
            onChanged = {
                handler.post {
                    publishOutput()
                    if (::player.isInitialized) applySoundSettings()
                }
            }
        }
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()
        val modes = stateStore.readModes()
        player = ExoPlayer.Builder(this)
            .setRenderersFactory(AudioRenderersFactory(this, klang.chain, hiRes))
            .setMediaSourceFactory(
                DefaultMediaSourceFactory(PathDataSource.Factory(this)).setLoadErrorHandlingPolicy(
                    ServerRetryPolicy { if (hasPlayed) SERVER_RETRIES else 0 }
                )
            )
            .setAudioAttributes(audioAttributes, false)
            // Ordo handles this broadcast itself so it can remember that headphones caused the pause.
            // https://developer.android.com/media/optimize/audio-focus#becoming-noisy
            .setHandleAudioBecomingNoisy(false)
            // Holds the Wi-Fi lock too, so SFTP/SMB/WebDAV/FTP playback survives the screen turning off; local files
            // switch to WAKE_MODE_LOCAL in onMediaItemTransition.
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
            .apply {
                trackSelectionParameters = trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true)
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                    .build()
                // The modes of the last session are restored here, not from a session callback.
                shuffleModeEnabled = modes.shuffleEnabled
                repeatMode = modes.repeatMode
                addListener(playerListener)
                addAnalyticsListener(object : AnalyticsListener {
                    override fun onAudioTrackInitialized(
                        eventTime: AnalyticsListener.EventTime,
                        audioTrackConfig: AudioSink.AudioTrackConfig
                    ) {
                        offloaded = audioTrackConfig.offload
                        if (offloaded) boost.path(VolumeBoost.Path.OFFLOAD)
                        publishOutput()
                    }

                    override fun onAudioTrackReleased(
                        eventTime: AnalyticsListener.EventTime,
                        audioTrackConfig: AudioSink.AudioTrackConfig
                    ) {
                        offloaded = false
                        publishOutput()
                    }
                })
            }
        audioFocusController = AudioFocusController(this, player, handler) {
            focusVolume = it
            updatePlayerVolume()
        }.apply { setBehavior(soundSettings.focusBehavior) }
        applySoundSettings()
        ContextCompat.registerReceiver(
            this,
            noisyReceiver,
            IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
            ContextCompat.RECEIVER_EXPORTED
        )
        getSystemService(AudioManager::class.java).registerAudioDeviceCallback(audioDeviceCallback, handler)
        // The system volume lands in Settings.System; its observer tells "full sound when quiet" the new level.
        contentResolver.registerContentObserver(android.provider.Settings.System.CONTENT_URI, true, volumeObserver)
        spatial.start()
        // Play, pause and stop from the notification, the lock screen, headphone buttons or Ordo's own screen come
        // through here and fade instead of cutting the wave off mid-way (an audible crack). Seeks need nothing:
        // Media3 ramps the first 20 ms of every new AudioTrack itself.
        val sessionPlayer = object : ForwardingPlayer(player) {
            override fun play() = fader.fadeIn { player.play() }

            override fun pause() {
                audioFocusController.onUserPause()
                if (player.isPlaying) fader.fadeOutThen { player.pause() }
                else fader.immediate { player.pause() }
            }

            override fun stop() = if (player.isPlaying) fader.fadeOutThen { player.stop() }
            else fader.immediate { player.stop() }

            override fun setPlayWhenReady(playWhenReady: Boolean) = if (playWhenReady) play() else pause()
            override fun setPlaybackSpeed(speed: Float) = super.setPlaybackSpeed(constrainedSpeed(speed))
            override fun setPlaybackParameters(playbackParameters: PlaybackParameters) =
                super.setPlaybackParameters(
                    PlaybackParameters(constrainedSpeed(playbackParameters.speed), playbackParameters.pitch)
                )

            // "Play next" with shuffle on: the songs follow the current one in the shuffle order too.
            override fun addMediaItems(index: Int, mediaItems: List<MediaItem>) {
                val next = index == player.currentMediaItemIndex + 1
                super.addMediaItems(index, mediaItems)
                if (next) keepPlayNextInShuffle(player, index, mediaItems.size)
            }

            // The file name is only the display title until the file's own title tag is read; the system media
            // controls prefer the display title, so they showed "song.mp3" instead of the song's name.
            override fun getMediaMetadata(): MediaMetadata {
                val metadata = super.getMediaMetadata()
                val title = visibleTitle(metadata.title)
                return metadata.buildUpon().setTitle(title).setDisplayTitle(title ?: metadata.displayTitle).build()
            }
        }
        // Media3's own takes the tag alone, so a song without one had no name in the notification.
        val notificationProvider = object : DefaultMediaNotificationProvider(this) {
            override fun getNotificationContentTitle(metadata: MediaMetadata): CharSequence? = metadata.shownTitle
        }.apply {
            setSmallIcon(
                LauncherIcons.monochromeIconRes(
                    BuiltInApp.MUSIC.aliasPrefix!!, LauncherIcons.chosenStyle(this@AudioPlaybackService)
                )!!
            )
        }
        mediaNotificationProvider = notificationProvider
        setMediaNotificationProvider(notificationProvider)
        mediaSession = MediaSession.Builder(this, sessionPlayer)
            .setCallback(SessionCallback())
            .setSessionActivity(
                PendingIntent.getActivity(
                    this,
                    0,
                    AudioPlayerActivity.createSessionIntent(this),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
            )
            .build()
        CastManager.attach(this, mediaSession)
        CastManager.addListener(castPhaseListener)
        running = this
        boostData.value = boost
    }

    private fun refreshMediaNotificationIcon() {
        val provider = mediaNotificationProvider ?: return
        provider.setSmallIcon(
            LauncherIcons.monochromeIconRes(
                BuiltInApp.MUSIC.aliasPrefix!!, LauncherIcons.chosenStyle(this)
            )!!
        )
        setMediaNotificationProvider(provider)
    }

    // "End of track" while casting: the TV's songs move on in the cast player, which playerListener never hears.
    private val castSleepListener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            if (sleepAtEndOfTrack && (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO ||
                    reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT)) {
                mediaSession.player.pause()
                cancelSleepTimer()
            }
        }
    }
    private val castPersistenceListener = object : Player.Listener {
        override fun onTimelineChanged(timeline: Timeline, reason: Int) {
            if (activePlayer is CastPlayer) persistReplacementQueue(timeline)
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int
        ) {
            if (activePlayer is CastPlayer) saveLeftLongForm(oldPosition, newPosition, reason)
        }

        override fun onEvents(player: Player, events: Player.Events) {
            if (events.contains(Player.EVENT_TIMELINE_CHANGED)) persistQueue()
            if (events.containsAny(
                    Player.EVENT_TIMELINE_CHANGED,
                    Player.EVENT_MEDIA_ITEM_TRANSITION,
                    Player.EVENT_POSITION_DISCONTINUITY,
                    Player.EVENT_PLAY_WHEN_READY_CHANGED,
                    Player.EVENT_PLAYBACK_STATE_CHANGED
                )) {
                persistPosition()
            }
            if (events.containsAny(
                    Player.EVENT_REPEAT_MODE_CHANGED,
                    Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED
                )) {
                stateStore.writeModes(PlaybackStateStore.Modes(player.shuffleModeEnabled, player.repeatMode))
            }
            if (events.contains(Player.EVENT_IS_PLAYING_CHANGED)) {
                handler.removeCallbacks(savePosition)
                persistPosition()
                if (player.isPlaying) handler.postDelayed(savePosition, POSITION_SAVE_INTERVAL_MS)
            }
        }
    }
    private val castPhaseListener: () -> Unit = {
        boost.cast(mediaSession.player is CastPlayer)
        mediaSession.player.takeIf { it is CastPlayer }?.let {
            it.addListener(castSleepListener)
            it.addListener(castPersistenceListener)
        } ?: run {
            persistQueue()
            persistPosition()
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession =
        mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        persistPosition()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        if (running === this) {
            running = null
            boostData.value = null
            queueNames.retain(clearedQueue?.state?.mediaItems.orEmpty().asSequence())
        }
        hasItemData.value = false
        // Ends casting first, so the session holds the local player again when it is released.
        if (::boostOutput.isInitialized) boostOutput.release()
        CastManager.removeListener(castPhaseListener)
        CastManager.detach()
        if (::hiRes.isInitialized) hiRes.onChanged = null
        handler.removeCallbacksAndMessages(null)
        measurement?.cancel(true)
        measuring = null
        runCatching { unregisterReceiver(noisyReceiver) }
        contentResolver.unregisterContentObserver(volumeObserver)
        spatial.stop()
        getSystemService(AudioManager::class.java).unregisterAudioDeviceCallback(audioDeviceCallback)
        if (::audioFocusController.isInitialized) audioFocusController.abandon()
        if (::soundEffects.isInitialized) soundEffects.release()
        if (::player.isInitialized) {
            persistPosition()
            destroyed = true
            player.removeListener(playerListener)
        }
        if (::hiRes.isInitialized) hiRes.release()
        if (::mediaSession.isInitialized) mediaSession.release()
        if (::player.isInitialized) player.release()
        ioExecutor.shutdown()
        loudnessExecutor.shutdownNow()
        super.onDestroy()
    }

    private fun applySoundSettings() {
        val stored = AudioSettingsStore.read()
        hiRes.wantsBitPerfect = stored.bitPerfectUsb
        val rebuild = hiRes.refresh()
        // This song goes bit-perfect: Klang, effects, levelling, limiter gain, speed and silence skipping are bypassed.
        // A song the DAC cannot take unchanged plays normally, with its effects.
        soundSettings = if (hiRes.plan is OutputPlan.BitPerfect) OutputPolicy.bypassed(stored) else stored
        applyKlang()
        audioFocusController.setBehavior(soundSettings.focusBehavior)
        // A pitch of 1 keeps pitch unchanged while Sonic time-stretches playback.
        // https://developer.android.com/reference/androidx/media3/common/PlaybackParameters
        player.playbackParameters = PlaybackParameters(soundSettings.speed, 1f)
        // https://developer.android.com/reference/androidx/media3/exoplayer/ExoPlayer#setSkipSilenceEnabled(boolean)
        player.skipSilenceEnabled = soundSettings.skipSilence
        measureLoudnessIfUntagged()
        applyEffects()
        applyOffload()
        if (rebuild) rebuildAudio()
    }

    private fun constrainedSpeed(speed: Float): Float =
        if (::hiRes.isInitialized && hiRes.plan is OutputPlan.BitPerfect) 1f else AudioSettings.clampSpeed(speed)

    /**
     * Offload saves battery but decodes past Ordo's stages, so only while none is on; gapless is required, so an
     * album never gets gaps from it.
     * https://developer.android.com/reference/androidx/media3/common/TrackSelectionParameters.AudioOffloadPreferences
     */
    private fun applyOffload() {
        val mode = if (OutputPolicy.offloadAllowed(soundSettings, hiRes.bitPerfectMode)) {
            AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_ENABLED
        } else AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_DISABLED
        if (player.trackSelectionParameters.audioOffloadPreferences.audioOffloadMode == mode) return
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setAudioOffloadPreferences(
                AudioOffloadPreferences.Builder()
                    .setAudioOffloadMode(mode)
                    .setIsGaplessSupportRequired(true)
                    .build()
            )
            .build()
    }

    /**
     * Bit-perfect went on or off: decoders and sink are set up anew, so the decoder hands over float (hi-res, exact)
     * or 16-bit as the chosen sink needs. Position and play state stay.
     */
    private fun rebuildAudio() {
        if (player.playbackState == Player.STATE_IDLE || player.mediaItemCount == 0) return
        player.stop()
        player.prepare()
    }

    /** "Bit-perfekt · 24/96" or "Offload" for the player's badge, through the session extras. */
    private fun publishOutput() {
        if (!::mediaSession.isInitialized) return
        val plan = hiRes.plan
        val track = hiRes.track
        val bitPerfect = plan is OutputPlan.BitPerfect
        val label = when {
            plan is OutputPlan.BitPerfect && track != null -> getString(
                R.string.audio_output_bit_perfect_format,
                OutputPolicy.label(hiRes.source.bits?.takeUnless { hiRes.source.lossy }, track.sampleRate)
            )
            offloaded -> getString(R.string.audio_output_offload)
            else -> null
        }
        if (label == outputLabel && bitPerfect == outputBitPerfect) return
        outputLabel = label
        outputBitPerfect = bitPerfect
        publishExtras()
    }

    private fun publishExtras() {
        if (!::mediaSession.isInitialized) return
        mediaSession.setSessionExtras(
            bundleOf(
                AudioPlayerCommands.EXTRA_OUTPUT to outputLabel,
                AudioPlayerCommands.EXTRA_SONG_BIT_PERFECT to outputBitPerfect,
                AudioPlayerCommands.EXTRA_RESUMED_KEY to resumedMediaId?.let { AudioPlayerCommands.resumeKey(it) },
                AudioPlayerCommands.EXTRA_RESUMED_POSITION_MS to resumedPositionMs,
                AudioPlayerCommands.EXTRA_RESUMED_AT to resumedAtMs
            )
        )
    }

    /** Publishes a pending resume only once the player actually reports its item as current. */
    private fun publishResumeIfCurrent() {
        if (!LongFormPositionStore.shouldPublishResume(
                resumedMediaId, player.currentMediaItem?.mediaId, resumedAtMs
            )) return
        resumedAtMs = System.currentTimeMillis()
        publishExtras()
    }

    /**
     * Volume levelling without tags: a local file is measured once after ITU-R BS.1770 in the background
     * ([LoudnessAnalysis], cached); the gain then glides in like any other change.
     */
    private fun measureLoudnessIfUntagged() {
        val uri = player.currentMediaItem?.localConfiguration?.uri
        val path = uri?.takeIf {
            it.scheme == ContentResolver.SCHEME_FILE && soundSettings.normalizationEnabled && replayGain == null
        }?.path
        if (measuring != null && measuring?.path != path) {
            measurement?.cancel(true)
            measuring = null
        }
        if (path == null) {
            attemptedPath = null
            return
        }
        if (measuring != null || attemptedPath == path) return
        val file = java.io.File(path)
        measuring = file
        attemptedPath = path
        // The cache lookup stats the file, so it runs here too, off the main thread.
        measurement = loudnessExecutor.submit(Runnable {
            val result = loudness.cachedOrMeasure(file)
            handler.post {
                // A new attempt at the same path has a different request object.
                if (destroyed || measuring !== file) return@post
                measuring = null
                if (player.currentMediaItem?.localConfiguration?.uri == uri && replayGain == null) {
                    replayGain = result
                    applyEffects()
                }
            }
        })
    }

    /** Platform effects and the chain's loudness gain, from the settings and this song's level. */
    private fun applyEffects() {
        soundEffects.apply(soundSettings, replayGain)
        klang.setLoudness(soundSettings, replayGain, measuring != null)
    }

    private fun updatePlayerVolume() {
        player.volume = (sleepVolume * focusVolume * transportVolume).coerceIn(0f, 1f)
    }

    private fun setSleepTimer(minutes: Int, endOfTrack: Boolean) {
        handler.removeCallbacks(sleepTimer)
        sleepDeadlineElapsedMs = minutes.takeIf { it > 0 }
            ?.let { SleepTimerSchedule.deadline(SystemClock.elapsedRealtime(), it) }
        sleepSelectionMinutes = minutes.takeIf { it > 0 } ?: 0
        sleepAtEndOfTrack = endOfTrack
        sleepVolume = 1f
        updatePlayerVolume()
        if (sleepDeadlineElapsedMs != null || sleepAtEndOfTrack) handler.post(sleepTimer)
    }

    private fun cancelSleepTimer() {
        handler.removeCallbacks(sleepTimer)
        sleepDeadlineElapsedMs = null
        sleepSelectionMinutes = 0
        sleepAtEndOfTrack = false
        sleepVolume = 1f
        updatePlayerVolume()
    }

    private val volumeObserver = object : android.database.ContentObserver(handler) {
        override fun onChange(selfChange: Boolean) {
            // "Full sound when quiet" follows the volume.
            applyKlang()
        }
    }

    /** Ordo's chain for the current route and volume (headphones, loudness shelves, virtual surround). */
    private fun applyKlang() {
        val audioManager = getSystemService(AudioManager::class.java)
        klang.apply(
            soundSettings, headphonesConnected(), HeadphoneOutput.attenuationDb(audioManager), spatialChannels
        )
    }

    private fun headphonesConnected(): Boolean =
        HeadphoneOutput.headphones(getSystemService(AudioManager::class.java)) != null

    /** `content://` items come from an external launch; their URI grant ends with that task, so they are not kept. */
    private fun isPersistable(item: MediaItem): Boolean {
        val scheme = item.localConfiguration?.uri?.scheme
        return scheme != null && scheme != ContentResolver.SCHEME_CONTENT
    }

    // A new queue ends Undo even if stopped again before Media3 delivers the batched onEvents.
    private fun persistReplacementQueue(timeline: Timeline) {
        if (clearedQueue == null || timeline.isEmpty) return
        persistQueue()
        persistPosition()
    }

    private fun persistQueue() {
        if (!::player.isInitialized) return
        val state = persistedState()
        hasItemData.value = state.items.isNotEmpty()
        if (state.items.isEmpty()) return
        if (clearedQueue != null) clearedQueue = null
        // The paused phone queue can still contain a song already removed on the TV.
        if (activePlayer !is CastPlayer) queueNames.retain(state.items.asSequence())
        val count = state.items.size
        val indices = IntArray(count)
        val paths = ArrayList<String>(count)
        for (index in 0 until count) {
            val item = state.items[index]
            val name = queueNames.current(item)?.let(MediaMemory::current)
            if (isPersistable(item) && name != null && "/${Trash.DIRECTORY_NAME}/" !in name) {
                indices[index] = paths.size
                paths += name
            } else {
                indices[index] = -1
            }
        }
        persistedIndices = indices
        if (paths == lastQueue) return
        lastQueue = paths
        if (paths.isEmpty()) stateStore.clearQueue() else stateStore.writeQueue(paths)
    }

    private fun persistPosition() {
        if (!::player.isInitialized) return
        val state = persistedState()
        if (state.items.isEmpty()) return
        persistLongFormPosition(state)
        val index = persistedIndices.getOrNull(state.currentIndex) ?: return
        if (index < 0) return
        stateStore.writePosition(index, state.positionMs.coerceAtLeast(0L))
    }

    private data class PersistedState(val items: List<MediaItem>, val currentIndex: Int, val positionMs: Long)

    private fun persistedState(): PersistedState {
        val cast = if (::mediaSession.isInitialized) mediaSession.player as? CastPlayer else null
        if (cast != null) {
            val state = cast.handBack().first
            return PersistedState(state.mediaItems, state.currentMediaItemIndex, state.currentPosition)
        }
        return PersistedState(
            (0 until player.mediaItemCount).map(player::getMediaItemAt),
            player.currentMediaItemIndex,
            player.currentPosition
        )
    }

    private fun isOwnMediaId(mediaId: String): Boolean = !mediaId.startsWith("content:")

    private fun localFileExists(mediaId: String): Boolean =
        try {
            val uri = URI.create(mediaId)
            uri.scheme != "file" || pathUriExists(mediaId)
        } catch (_: Exception) {
            true
        }

    /** Writes the position of the playing track when it is an audiobook, a podcast or 20 minutes long. */
    private fun persistLongFormPosition(state: PersistedState = persistedState()) {
        if (destroyed) return
        val mediaId = state.items.getOrNull(state.currentIndex)?.mediaId?.takeIf { isOwnMediaId(it) } ?: return
        val duration = activePlayer.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: 0L
        trackedMediaId = mediaId
        trackedDurationMs = duration
        val position = state.positionMs.coerceAtLeast(0L)
        if (resumingMediaId == mediaId) {
            if (position <= LongFormPositionStore.RESUME_MIN_MS) return
            resumingMediaId = null
        }
        val name = queueNames.current(state.items[state.currentIndex]) ?: return
        saveLongForm(name, position, duration)
    }

    private fun followPositions(changes: PathChanges) {
        longFormEntries = longFormEntries?.let { LongFormPositionStore.follow(it, changes) }
        val marked = markedLongForm.mapNotNull { (id, value) -> changes.after(id)?.let { it to value } }
        markedLongForm.clear()
        markedLongForm.putAll(marked)
        for ((id, position) in pendingLongForm.drain()) {
            val name = changes.after(id) ?: continue
            pendingLongForm.put(name, position.positionMs, position.durationMs)
            if (name != id) lookUpMarked(name)
        }
    }

    private fun saveLongForm(mediaId: String, positionMs: Long, durationMs: Long) {
        val marked = markedLongForm[mediaId]
        if (marked == null) {
            pendingLongForm.put(mediaId, positionMs, durationMs)
            lookUpMarked(mediaId)
        }
        if (!LongFormPositionStore.isLongForm(marked == true, durationMs)) return
        val entries = longFormEntries ?: return
        pendingLongForm.remove(mediaId)
        val now = System.currentTimeMillis()
        longFormEntries = LongFormPositionStore.update(entries, mediaId, positionMs, durationMs, now)
        MediaMemory.save(mediaId) { longForm?.save(it, positionMs, durationMs, now) }
    }

    // The answer comes later: save the latest position seen for that item, not the first or whatever plays by then.
    private fun lookUpMarked(mediaId: String) {
        if (mediaId.startsWith("content:") || !markedLookups.add(mediaId)) return
        val path = runCatching { URI.create(mediaId) }.getOrNull()?.takeIf { it.scheme == "file" }?.path
        if (path == null) {
            rememberMarkedLongForm(mediaId, false)
            markedLookups.remove(mediaId)
            pendingLongForm.remove(mediaId)
            return
        }
        ioExecutor.execute {
            val marked = isMarkedLongFormBlocking(applicationContext, path)
            handler.post {
                markedLookups.remove(mediaId)
                if (destroyed) return@post
                rememberMarkedLongForm(mediaId, marked)
                val pending = pendingLongForm.take(mediaId)
                if (!marked || pending == null) return@post
                if (longFormEntries == null) {
                    pendingLongForm.put(mediaId, pending.positionMs, pending.durationMs)
                    return@post
                }
                if (mediaId == activePlayer.currentMediaItem?.let(queueNames::current)) persistLongFormPosition()
                else saveLongForm(mediaId, pending.positionMs, pending.durationMs)
            }
        }
    }

    private fun rememberMarkedLongForm(mediaId: String, marked: Boolean) {
        markedLongForm.remove(mediaId)
        markedLongForm[mediaId] = marked
        while (markedLongForm.size > MAX_MARKED_LONG_FORM) {
            markedLongForm.remove(markedLongForm.keys.first())
        }
    }

    private fun saveLeftLongForm(
        oldPosition: Player.PositionInfo,
        newPosition: Player.PositionInfo,
        reason: Int
    ) {
        val item = oldPosition.mediaItem ?: return
        val old = item.mediaId.takeIf(::isOwnMediaId) ?: return
        val name = queueNames.current(item) ?: return
        val duration = if (old == trackedMediaId) trackedDurationMs else 0L
        if (reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION) {
            // Heard to the end: stored as finished, it never resumes.
            val end = duration.takeIf { it > 0 } ?: oldPosition.positionMs
            saveLongForm(name, end, end)
        } else if (LongFormPositionStore.leftMediaItem(
                old, newPosition.mediaItem?.mediaId, oldPosition.mediaItemIndex, newPosition.mediaItemIndex
            ) && !(old == resumingMediaId && oldPosition.positionMs <= LongFormPositionStore.RESUME_MIN_MS)) {
            saveLongForm(name, oldPosition.positionMs, duration)
        }
    }

    /**
     * The position a long-form track started from [startMs] (its beginning) goes on at, or null. Tells the screens
     * through the session extras so they can offer "From the beginning".
     */
    private fun resumeFromStore(
        mediaId: String,
        startMs: Long,
        slackMs: Long = LongFormPositionStore.FROM_START_SLACK_MS,
        storedId: String = mediaId
    ): Long? {
        if (!isOwnMediaId(mediaId)) return null
        val entry = longFormEntries?.find { it.pathUri == storedId }
        val position = LongFormPositionStore.resumeStart(entry, startMs, slackMs)
            ?: return null
        resumingMediaId = mediaId
        resumedMediaId = mediaId
        resumedPositionMs = position
        resumedAtMs = 0L
        publishResumeIfCurrent()
        return position
    }

    /** Drops the stored position of [mediaId] and plays it from 0 (the "From the beginning" action). */
    private fun restartFromBeginning(mediaId: String) {
        if (player.currentMediaItem?.mediaId != mediaId) return
        resumingMediaId = null
        resumedMediaId = null
        resumedAtMs = 0L
        publishExtras()
        player.currentMediaItem?.let(queueNames::current)?.let {
            pendingLongForm.remove(it)
            forgetLongForm(it)
        }
        player.seekTo(0L)
    }

    private fun forgetLongForm(mediaId: String) {
        longFormEntries = longFormEntries?.filter { it.pathUri != mediaId }
        MediaMemory.save(mediaId) { longForm?.forget(it) }
    }

    /**
     * Continue with the remaining tracks, or stop when the last one is gone.
     */
    private fun takeOut(mediaIds: Set<String>) {
        var isRemoved = false
        // While casting, the TV has a queue of its own.
        for (queue in setOf(player, mediaSession.player)) {
            if (queue is CastPlayer && queue.currentMediaItem?.mediaId in mediaIds) {
                queue.stop()
                CastManager.revokeStream()
            }
            for (index in queue.mediaItemCount - 1 downTo 0) {
                if (queue.getMediaItemAt(index).mediaId !in mediaIds) continue
                queue.removeMediaItem(index)
                isRemoved = true
            }
        }
        // Also known from the start of the service without being in the queue; and leaving a long track saved its place.
        mediaIds.forEach(pendingLongForm::remove)
        longFormEntries = longFormEntries?.filter { it.pathUri !in mediaIds }
        if (!isRemoved) return
        // Removing the current track may have enqueued a final position.
        FilePlaceStore.enqueue { longForm?.forget(mediaIds) }
        lastQueue = null
        if (mediaSession.player.mediaItemCount == 0) {
            player.stop()
            cancelSleepTimer()
            stopSelf()
        }
    }

    private fun whenLongFormReady(action: () -> Unit) {
        if (longFormEntries != null) action() else longFormReady += action
    }

    private fun resumeFromStoreAfterFileCheck(
        mediaId: String,
        startMs: Long,
        slackMs: Long = LongFormPositionStore.FROM_START_SLACK_MS,
        storedId: String? = mediaId,
        // Asked when the file has been looked at: by then the user may be somewhere else in the queue.
        isWanted: () -> Boolean = { true },
        result: (Long?) -> Unit
    ) {
        if (storedId == null || mediaId.isEmpty() || !isOwnMediaId(mediaId)) {
            result(null)
            return
        }
        whenLongFormReady {
            ioExecutor.execute {
                val exists = localFileExists(storedId)
                handler.post {
                    if (destroyed) return@post
                    if (!exists) forgetLongForm(storedId)
                    result(if (exists && isWanted()) resumeFromStore(mediaId, startMs, slackMs, storedId) else null)
                }
            }
        }
    }

    /** Drops queue entries whose file is gone and moves the start to the next one that is left. */
    private fun restorableState(state: PlaybackStateStore.State):
        MediaSession.MediaItemsWithStartPosition {
        val restored = restorableState(state, ::exists)
        if (restored == null) {
            stateStore.clearQueue()
            return MediaSession.MediaItemsWithStartPosition(emptyList(), C.INDEX_UNSET, C.TIME_UNSET)
        }
        if (restored.paths.size != state.paths.size) {
            stateStore.writeQueue(restored.paths)
            stateStore.writePosition(restored.currentIndex, restored.positionMs)
        }
        return MediaSession.MediaItemsWithStartPosition(
            restored.paths.map(::mediaItem), restored.currentIndex, restored.positionMs
        )
    }

    private fun exists(pathUri: String): Boolean = pathUriExists(pathUri)

    private inner class SessionCallback : MediaSession.Callback {
        // Only Ordo's own player screen may hand the session items to open: their URIs are read with Ordo's own
        // file access. Everyone else, the media notification and external controllers included, only controls playback.
        private fun isOwnController(
            session: MediaSession,
            controller: MediaSession.ControllerInfo
        ): Boolean =
            controller.packageName == packageName && controller.uid == android.os.Process.myUid() &&
                !session.isMediaNotificationController(controller)

        // After a song, Android can keep this session as the media button session while a video plays: its keys
        // then arrive here, not at OrdoMediaButtonReceiver, and belong to the video (Tab S9, 17.12.2026, #303). The
        // buttons of the music notification come the same way and stay with the music.
        override fun onMediaButtonEvent(
            session: MediaSession,
            controllerInfo: MediaSession.ControllerInfo,
            intent: Intent
        ): Boolean = !session.isMediaNotificationController(controllerInfo) &&
            OrdoMediaButtonReceiver.sendToVideo(this@AudioPlaybackService, intent)

        // The queue holds full paths, with the user name for a server. The system, Bluetooth and headsets come through
        // the platform's session, which asks for a permission of its own.
        private fun mayReadQueue(session: MediaSession, controller: MediaSession.ControllerInfo): Boolean =
            controller.isTrusted || session.isMediaNotificationController(controller) ||
                controller.controllerVersion == MediaSession.ControllerInfo.LEGACY_CONTROLLER_VERSION

        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo
        ): MediaSession.ConnectionResult {
            val builder = MediaSession.ConnectionResult.AcceptedResultBuilder(session, controller)
            if (isOwnController(session, controller)) {
                builder.setAvailableSessionCommands(
                    MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
                        .add(AudioPlayerCommands.APPLY_SETTINGS)
                        .add(AudioPlayerCommands.GET_SOUND_STATUS)
                        .add(AudioPlayerCommands.SLEEP_TIMER)
                        .add(AudioPlayerCommands.CLOSE)
                        .add(AudioPlayerCommands.UNDO_CLEAR)
                        .add(AudioPlayerCommands.RESTART_FROM_BEGINNING)
                        .build()
                )
            }
            if (!isOwnController(session, controller)) {
                builder
                    .setAvailableSessionCommands(SessionCommands.Builder().build())
                    .setAvailablePlayerCommands(
                        if (mayReadQueue(session, controller)) PLAYBACK_COMMANDS else FOREIGN_PLAYBACK_COMMANDS
                    )
            }
            return builder.build()
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle
        ): ListenableFuture<SessionResult> {
            if (!isOwnController(session, controller)) {
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_ERROR_PERMISSION_DENIED))
            }
            return when (customCommand.customAction) {
                AudioPlayerCommands.ACTION_APPLY_SETTINGS -> {
                    applySoundSettings()
                    Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }
                AudioPlayerCommands.ACTION_GET_SOUND_STATUS -> {
                    val status = soundEffects.status
                    Futures.immediateFuture(
                        SessionResult(
                            SessionResult.RESULT_SUCCESS,
                            bundleOf(
                                AudioPlayerCommands.EXTRA_EQ_AVAILABLE to status.equalizerAvailable,
                                AudioPlayerCommands.EXTRA_DP to status.usingDynamicsProcessing,
                                AudioPlayerCommands.EXTRA_INPUT_GAIN_AVAILABLE to status.inputGainAvailable,
                                AudioPlayerCommands.EXTRA_LEGACY_BANDS to status.legacyBandCount,
                                AudioPlayerCommands.EXTRA_BASS_AVAILABLE to status.bassBoostAvailable,
                                AudioPlayerCommands.EXTRA_CLARITY_AVAILABLE to status.clarityAvailable,
                                AudioPlayerCommands.EXTRA_HEADPHONES to headphonesConnected(),
                                AudioPlayerCommands.EXTRA_HIGHS_CUTOFF to klang.highs.detectedCutoffHz,
                                AudioPlayerCommands.EXTRA_QUIET_BASS_DB to klang.headphones.quiet.let {
                                    if (it.effectEnabled) it.bassDb else 0f
                                },
                                AudioPlayerCommands.EXTRA_SONG_BIT_PERFECT to (hiRes.plan is OutputPlan.BitPerfect),
                                AudioPlayerCommands.EXTRA_SONG_NOT_BIT_PERFECT to
                                    (hiRes.bitPerfectMode && hiRes.track != null &&
                                        hiRes.plan !is OutputPlan.BitPerfect),
                                AudioPlayerCommands.EXTRA_SLEEP_ACTIVE to
                                    (sleepDeadlineElapsedMs != null || sleepAtEndOfTrack),
                                AudioPlayerCommands.EXTRA_SLEEP_MINUTES to sleepSelectionMinutes,
                                AudioPlayerCommands.EXTRA_END_OF_TRACK to sleepAtEndOfTrack,
                                AudioPlayerCommands.EXTRA_SLEEP_REMAINING_MS to
                                    (sleepDeadlineElapsedMs?.let { it - SystemClock.elapsedRealtime() } ?: 0L)
                                        .coerceAtLeast(0L)
                            )
                        )
                    )
                }
                AudioPlayerCommands.ACTION_SLEEP_TIMER -> {
                    setSleepTimer(
                        args.getInt(AudioPlayerCommands.EXTRA_SLEEP_MINUTES),
                        args.getBoolean(AudioPlayerCommands.EXTRA_END_OF_TRACK)
                    )
                    Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }
                AudioPlayerCommands.ACTION_CLOSE ->
                    closePlayback(args.getBoolean(AudioPlayerCommands.EXTRA_CLEAR_QUEUE))
                AudioPlayerCommands.ACTION_UNDO_CLEAR -> {
                    undoClear()
                    Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }
                AudioPlayerCommands.ACTION_RESTART_FROM_BEGINNING -> {
                    args.getString(AudioPlayerCommands.EXTRA_MEDIA_ID)?.let(::restartFromBeginning)
                    Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }
                else -> Futures.immediateFuture(SessionResult(SessionResult.RESULT_ERROR_NOT_SUPPORTED))
            }
        }

        // After the fade-out the session is emptied and the service ends, so the notification goes with it. The saved
        // queue stays, as after a stop from the notification, unless the user clears it; the places in audiobooks stay.
        private fun closePlayback(clearQueue: Boolean): ListenableFuture<SessionResult> {
            val result = SettableFuture.create<SessionResult>()
            val generation = clearGeneration
            val close = {
                val before = if (clearQueue && generation == clearGeneration && activePlayer.mediaItemCount > 0) {
                    rememberQueue()
                } else null
                persistLongFormPosition()
                player.stop()
                player.clearMediaItems()
                if (clearQueue) {
                    // While casting, the TV has a queue of its own.
                    mediaSession.player.clearMediaItems()
                    lastQueue = null
                    stateStore.clearQueue()
                    clearedQueue = before
                }
                cancelSleepTimer()
                result.set(SessionResult(SessionResult.RESULT_SUCCESS))
                stopSelf()
            }
            if (player.isPlaying) fader.fadeOutThen(close) else fader.immediate(close)
            return result
        }

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: List<MediaItem>
        ): ListenableFuture<List<MediaItem>> =
            if (isOwnController(mediaSession, controller)) {
                Futures.immediateFuture(mediaItems)
            } else {
                val query = searchQuery(controller, mediaItems)
                    ?: return Futures.immediateFailedFuture(SecurityException("Controller may not change the queue"))
                Futures.submit(Callable { searchResults(query) }, ioExecutor)
            }

        /**
         * "Play X" from the Assistant or another controller arrives as one item with only a search query (Media3's
         * playFromSearch). Ordo answers with its own files; a URI from outside is never opened. Only trusted
         * controllers (system apps such as the Assistant) may search, so no app can list the library by guessing.
         */
        private fun searchQuery(controller: MediaSession.ControllerInfo, mediaItems: List<MediaItem>): String? =
            mediaItems.singleOrNull()?.takeIf { controller.isTrusted && it.localConfiguration == null }
                ?.requestMetadata?.searchQuery

        // Nothing found fails the request, so the caller says so instead of silence.
        private fun searchResults(query: String): List<MediaItem> {
            val songs = MusicLibrary(
                queryMusicBlocking(this@AudioPlaybackService), false, java.text.Collator.getInstance()
            ).songs
            // "Play music" without a name: everything, shuffled.
            val found = if (query.isBlank()) MusicLibrary.shuffled(songs)
            else MusicSelection.select(MusicCatalog(songs), MusicFilter(query = query))
            if (found.isEmpty()) throw NoSuchElementException("No song matches the search")
            return found.slice(queueWindow(found.size, 0)).map { mediaItem(Paths.get(it.path).toUri().toString()) }
        }

        override fun onSetMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: List<MediaItem>,
            startIndex: Int,
            startPositionMs: Long
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> =
            if (isOwnController(mediaSession, controller)) {
                // A long-form track started from its beginning continues at its stored position from the first
                // sample; an explicit start (a restored queue) stays as it is.
                SettableFuture.create<MediaSession.MediaItemsWithStartPosition>().also { result ->
                    val first = mediaItems.getOrNull(if (startIndex == C.INDEX_UNSET) 0 else startIndex)
                    resumeFromStoreAfterFileCheck(first?.mediaId.orEmpty(), startPositionMs, 0L) { resumed ->
                        val start = resumed ?: startPositionMs
                        val index = if (startIndex == C.INDEX_UNSET) 0 else startIndex
                        result.set(
                            MediaSession.MediaItemsWithStartPosition(
                                mediaItems, if (start != startPositionMs) index else startIndex, start
                            )
                        )
                    }
                }
            } else {
                val query = searchQuery(controller, mediaItems)
                    ?: return Futures.immediateFailedFuture(SecurityException("Controller may not change the queue"))
                Futures.submit(Callable {
                    MediaSession.MediaItemsWithStartPosition(searchResults(query), 0, 0L)
                }, ioExecutor)
            }

        // Restores only Ordo's own persisted queue, and only what still exists.
        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            isForPlayback: Boolean
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val state = stateStore.read()
            if (state == null) {
                return Futures.immediateFuture(
                    MediaSession.MediaItemsWithStartPosition(
                        emptyList(), C.INDEX_UNSET, C.TIME_UNSET
                    )
                )
            }
            return Futures.submit(Callable { restorableState(state) }, ioExecutor)
        }
    }

    // Cast exposes the play order in its timeline. handBack also knows the original list and its current index.
    private fun rememberQueue(): ClearedQueue {
        val cast = activePlayer as? CastPlayer
        if (cast != null) {
            val (state, order) = cast.handBack()
            return ClearedQueue(state.buildUpon().setPlayWhenReady(cast.playWhenReady).build(), order)
        }
        val timeline = player.currentTimeline
        val order = if (player.shuffleModeEnabled) {
            CastPlayback.traversal(timeline.getFirstWindowIndex(true)) {
                timeline.getNextWindowIndex(it, Player.REPEAT_MODE_OFF, true)
            }
        } else null
        return ClearedQueue(PlayerTransferState.fromPlayer(player), order)
    }

    private fun undoClear() {
        val before = clearedQueue ?: return
        if (activePlayer.mediaItemCount != 0) return
        clearedQueue = null
        val state = before.state
        val cast = activePlayer as? CastPlayer
        if (cast != null) {
            cast.start(state, state.mediaItems[state.currentMediaItemIndex].mediaMetadata, null, null, before.order)
        } else {
            // Set the position directly, including zero. A controller start at zero resumes an audiobook.
            player.shuffleModeEnabled = state.shuffleModeEnabled
            player.repeatMode = state.repeatMode
            player.setMediaItems(state.mediaItems, state.currentMediaItemIndex, state.currentPosition)
            before.order?.let { player.setShuffleOrder(ShuffleOrder.DefaultShuffleOrder(it, System.nanoTime())) }
            player.prepare()
            activePlayer.playWhenReady = state.playWhenReady
        }
    }

    private class ClearedQueue(val state: PlayerTransferState, val order: IntArray?) {
        fun without(removed: Set<String>): ClearedQueue? {
            val items = state.mediaItems
            val kept = items.indices.filter { items[it].mediaId !in removed }
            if (kept.size == items.size) return this
            if (kept.isEmpty()) return null
            val old = state.currentMediaItemIndex
            val newIndex = IntArray(items.size) { -1 }
            kept.forEachIndexed { i, previous -> newIndex[previous] = i }
            // If the current song went into the vault, continue with the next one in play order.
            val playOrder = order ?: IntArray(items.size) { it }
            val next = playOrder.drop(playOrder.indexOf(old)).firstOrNull { newIndex[it] >= 0 }
                ?: playOrder.last { newIndex[it] >= 0 }
            val remaining = state.buildUpon().setMediaItems(kept.map { items[it] })
                .setCurrentMediaItemIndex(newIndex[next])
                .setCurrentPosition(if (next == old) state.currentPosition else 0L)
                .build()
            return ClearedQueue(remaining, order?.map { newIndex[it] }?.filter { it >= 0 }?.toIntArray())
        }
    }

    companion object {
        // Main thread only. The last controller can unbind during rotation, taking the service with it.
        private val undoAvailable = MutableLiveData(false)
        internal val canUndoClear: LiveData<Boolean> get() = undoAvailable
        private var clearedQueue: ClearedQueue? = null
            set(value) {
                field = value
                undoAvailable.value = value != null
            }

        // The user can dismiss the sheet while its clear command is still fading out.
        private var clearGeneration = 0
        internal fun discardClearedQueue() {
            ++clearGeneration
            clearedQueue = null
        }

        // Local UI only. Never expose a way to increase the gain to external media controllers.
        private val boostData = MutableLiveData<VolumeBoost?>()
        internal val volumeBoost: LiveData<VolumeBoost?> get() = boostData

        private val hasItemData = MutableLiveData(false)

        /**
         * Whether the session holds an item right now, set on the main thread; false once the service is gone. Lets a
         * screen follow playback without starting the service.
         */
        val hasItem: LiveData<Boolean> get() = hasItemData

        // The service from its onCreate to its onDestroy; used on the main thread.
        @SuppressLint("StaticFieldLeak")
        @Volatile
        private var running: AudioPlaybackService? = null

        fun refreshMediaNotificationIcon() {
            running?.refreshMediaNotificationIcon()
        }

        // A new queue can replace a renamed song with a new one at exactly the same URI.
        // Only the original MediaItem (also held by Cast and Undo) follows that rename.
        private val queueNames = MediaNames<MediaItem>(IdentityHashMap()) { it.mediaId }

        /** The controller has a copy of the playing item. Only the service has the decoder's identity. */
        internal fun currentName(mediaId: String): String? {
            val item = running?.activePlayer?.currentMediaItem?.takeIf { it.mediaId == mediaId } ?: return null
            return queueNames.current(item)?.let(MediaMemory::current)
        }

        /** Keep the persisted paths usable across a restart. Leave the live decoder and its position alone. */
        internal fun follow(changes: PathChanges) {
            val items = sequence {
                running?.let { service ->
                    for (queue in setOf(service.player, service.mediaSession.player)) {
                        for (i in 0 until queue.mediaItemCount) yield(queue.getMediaItemAt(i))
                    }
                }
                yieldAll(clearedQueue?.state?.mediaItems.orEmpty())
            }
            queueNames.follow(items, changes)
            running?.followPositions(changes)
            running?.lastQueue = null
        }

        internal fun forgetOpen(paths: Set<String>, fromPlayer: Boolean = false) {
            val ids = queueNames.matching(paths)
            clearedQueue?.let { clearedQueue = it.without(ids) }
            if (!fromPlayer) running?.takeOut(ids)
            queueNames.forget(ids)
        }

        /** Takes the file with this path URI, which went into the vault, out of the running queue and the saved one. */
        @WorkerThread
        fun forget(context: Context, pathUris: Set<String>, fromPlayer: Boolean, waitForQueue: Boolean = false) {
            // Read after any save triggered by taking the current item out, on the same thread.
            val remove = Runnable {
                forgetOpen(pathUris, fromPlayer)
                PlaybackStateStore(context).forget(pathUris)
            }
            val main = Looper.getMainLooper()
            if (!waitForQueue) {
                Handler(main).post(remove)
            } else if (Looper.myLooper() == main) {
                remove.run()
            } else {
                // A posted removal alone could be lost after the vault journal was cleared.
                val task = FutureTask(remove, Unit)
                check(Handler(main).post(task))
                task.get(10, java.util.concurrent.TimeUnit.SECONDS)
            }
        }

        private const val POSITION_SAVE_INTERVAL_MS = 5_000L
        private const val SLEEP_UPDATE_INTERVAL_MS = 250L
        private const val MAX_MARKED_LONG_FORM = 512

        // With the pauses of VideoBuffering.retryDelayMs about five minutes.
        private const val SERVER_RETRIES = 60

        private val PLAYBACK_COMMANDS = Player.Commands.Builder()
            .addAll(
                Player.COMMAND_PLAY_PAUSE,
                Player.COMMAND_PREPARE,
                Player.COMMAND_STOP,
                Player.COMMAND_SEEK_TO_DEFAULT_POSITION,
                Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
                Player.COMMAND_SEEK_TO_PREVIOUS,
                Player.COMMAND_SEEK_TO_NEXT,
                Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
                Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                Player.COMMAND_SEEK_TO_MEDIA_ITEM,
                Player.COMMAND_GET_CURRENT_MEDIA_ITEM,
                Player.COMMAND_GET_METADATA,
                Player.COMMAND_GET_TIMELINE,
                Player.COMMAND_SET_SPEED_AND_PITCH,
                // Only for "play X": the session callback turns away every item that is not a bare search.
                Player.COMMAND_SET_MEDIA_ITEM
            )
            .build()

        // Any app can connect and gets these: buttons and what is playing, not where it lies.
        private val FOREIGN_PLAYBACK_COMMANDS = PLAYBACK_COMMANDS.buildUpon()
            .removeAll(Player.COMMAND_GET_CURRENT_MEDIA_ITEM, Player.COMMAND_GET_TIMELINE)
            .build()

        /** [knownTitle] skips looking the name up (a query for a content:// item: not on the main thread). */
        fun mediaItem(pathUri: String, knownTitle: String? = null): MediaItem {
            val title = knownTitle ?: try {
                Paths.get(URI.create(pathUri)).fileName?.toString()
            } catch (_: Exception) {
                Uri.parse(pathUri).lastPathSegment
            }.orEmpty()
            return MediaItem.Builder()
                .setMediaId(pathUri)
                .setUri(Uri.parse(pathUri))
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setDisplayTitle(title)
                        .setIsPlayable(true)
                        .build()
                )
                .build()
        }
    }
}
