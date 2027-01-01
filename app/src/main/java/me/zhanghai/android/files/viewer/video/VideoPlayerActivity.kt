/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.video

import me.zhanghai.android.files.filelist.OpenWith
import me.zhanghai.android.files.filelist.OwnWindow
import me.zhanghai.android.files.filelist.FileListActivity
import me.zhanghai.android.files.theme.custom.AppAccentActivity
import me.zhanghai.android.files.settings.SettingLiveData
import me.zhanghai.android.files.settings.Settings
import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import androidx.activity.result.contract.ActivityResultContracts
import android.content.ComponentName
import android.content.ContentResolver
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import me.zhanghai.android.files.vault.closeOnVaultLock
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.Menu
import android.view.MenuItem
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.accessibility.AccessibilityManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Toast
import androidx.annotation.DrawableRes
import androidx.annotation.OptIn
import androidx.annotation.StringRes
import androidx.core.content.getSystemService
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.core.view.marginTop
import androidx.core.view.updateLayoutParams
import androidx.activity.viewModels
import me.zhanghai.android.files.player.pathUriExists
import me.zhanghai.android.files.viewer.FilePlaceStore
import me.zhanghai.android.files.viewer.MediaMemory
import me.zhanghai.android.files.viewer.MediaWindow
import me.zhanghai.android.files.viewer.PathChanges
import me.zhanghai.android.files.viewer.ViewerDeleteViewModel
import me.zhanghai.android.files.viewer.ViewerDeleteResult
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.withStarted
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.media3.exoplayer.ExoPlayer
import me.zhanghai.android.files.viewer.ownPath
import me.zhanghai.android.files.viewer.video.sound.VideoAudioTrackSheet
import me.zhanghai.android.files.viewer.video.sound.VideoDelayStore
import me.zhanghai.android.files.viewer.video.sound.VideoSoundEngine
import me.zhanghai.android.files.viewer.video.sound.VideoSoundHost
import me.zhanghai.android.files.viewer.video.sound.VideoSoundSheet
import androidx.media3.exoplayer.mediacodec.MediaCodecDecoderException
import androidx.media3.exoplayer.mediacodec.MediaCodecRenderer
import androidx.media3.session.MediaSession
import androidx.media3.ui.AspectRatioFrameLayout
import com.google.android.material.slider.LabelFormatter
import com.google.android.material.slider.Slider
import java.net.URI
import java.text.NumberFormat
import java.util.Formatter
import java.util.UUID
import java8.nio.file.Path
import java8.nio.file.Paths
import java8.nio.file.attribute.BasicFileAttributes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.zhanghai.android.files.BuildConfig
import me.zhanghai.android.files.R
import me.zhanghai.android.files.about.RateOrdo
import me.zhanghai.android.files.app.AppActivity
import me.zhanghai.android.files.databinding.VideoPlayerActivityBinding
import me.zhanghai.android.files.file.loadFileItem
import me.zhanghai.android.files.filejob.toUserMessage
import me.zhanghai.android.files.player.AudioPlaybackService
import me.zhanghai.android.files.player.AudioQueueRequests
import me.zhanghai.android.files.viewer.audio.CastChooserSheet
import me.zhanghai.android.files.viewer.audio.KlangSheet
import me.zhanghai.android.files.viewer.audio.soundLabel
import me.zhanghai.android.files.player.VolumeBoost
import androidx.appcompat.widget.PopupMenu
import me.zhanghai.android.files.viewer.video.cast.VideoCastSession
import me.zhanghai.android.files.viewer.video.network.VideoNetworkPlayback
import me.zhanghai.android.files.viewer.video.library.VideoShelves
import me.zhanghai.android.files.viewer.video.library.VideoWatchedStore
import me.zhanghai.android.files.viewer.video.vault.VaultVideos
import me.zhanghai.android.files.viewer.confirmDeleteDialog
import me.zhanghai.android.files.viewer.deletablePath
import me.zhanghai.android.files.viewer.removeDeletedCurrent
import me.zhanghai.android.files.viewer.trashFailedDialog
import me.zhanghai.android.files.provider.common.readAttributes
import me.zhanghai.android.files.provider.linux.isLinuxPath
import me.zhanghai.android.files.ui.Motion
import me.zhanghai.android.files.util.valueCompat
import me.zhanghai.android.files.util.createOpenIntent
import me.zhanghai.android.files.util.startActivitySafe
import me.zhanghai.android.files.viewer.video.subtitles.SubtitleLead
import me.zhanghai.android.files.viewer.video.subtitles.SubtitleStore
import me.zhanghai.android.files.viewer.video.subtitles.VideoSubtitles
import me.zhanghai.android.files.viewer.video.subtitles.showSubtitleSheet
import me.zhanghai.android.files.viewer.video.background.VideoBackgroundController
import me.zhanghai.android.files.viewer.video.seek.SnapshotStore
import me.zhanghai.android.files.viewer.video.seek.VideoSeekPro
import me.zhanghai.android.files.viewer.video.picture.PictureAdjustStore
import me.zhanghai.android.files.viewer.video.picture.VideoPicture
import me.zhanghai.android.files.viewer.video.picture.showPictureAdjustSheet

/**
 * Ordo's video player. The activity owns its ExoPlayer and a MediaSession (media keys, `dumpsys media_session`); the
 * video stops with the screen unless "Sound only" or picture-in-picture keeps it (VideoBackgroundController).
 * Exported for ACTION_VIEW of every video type, with the same rule as the music player:
 * Ordo's own screens pass the folder's videos through [AudioQueueRequests] and only a token in the intent; from any
 * other caller only a `content://` URI with a read grant is played, and path extras are ignored.
 */
@OptIn(UnstableApi::class)
class VideoPlayerActivity : AppActivity(), AppAccentActivity, CastChooserSheet.Host, VideoSoundHost {
    override val appAccent: SettingLiveData<String>
        get() = Settings.VIDEO_ACCENT

    // Films from SMB/SFTP/WebDAV/FTP (buffer, reconnect) and on a TV; see docs/VIDEO-PLAYER.md.
    private var network: VideoNetworkPlayback? = null
    private val decoderFallback = VideoDecoderFallback()
    private var castSession: VideoCastSession? = null
    override val castController: VideoCastSession
        get() = castSession
            ?: VideoCastSession(binding.root, binding.rewind, binding.forward, { jumpMs }, castHost).also { castSession = it }

    private lateinit var binding: VideoPlayerActivityBinding
    // The new design's glass, orb and backdrop; null in the classic one.
    internal var look: VideoPlayerLook? = null
        private set
    private var player: ExoPlayer? = null
    private var pendingPlayerState: Bundle? = null
    override var videoSound: VideoSoundEngine? = null
        private set
    // Frame rate matching, picture enhancement and the signal path (viewer/video/picture).
    private var picture: VideoPicture? = null
    private var session: MediaSession? = null
    internal var background: VideoBackgroundController? = null
    private lateinit var controls: VideoControls
    internal var seekPro: VideoSeekPro? = null
    private lateinit var resumeStore: VideoResumeStore
    private var subtitles: VideoSubtitles? = null
    private val watchedStore by lazy { VideoWatchedStore(this) }
    // Playing Tresor videos: the screen closes when left, like the Tresor locks (no grant outlives it unseen).
    private var isVault = false
    private val handler = Handler(Looper.getMainLooper())
    private val timeBuilder = StringBuilder()
    private val timeFormatter = Formatter(timeBuilder)
    private var userSeeking = false
    private var showRemaining = false
    private var progressDescription: String? = null
    private var resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
    private var userOrientation = false
    // Resume keys of Ordo paths by media ID; content:// items of other apps never get one.
    private val resumeKeys = HashMap<String, String>()
    private var trackedMediaId: String? = null
    private var trackedPosition = 0L
    private var trackedDuration = 0L
    private var ticks = 0
    // Opened from Ordo Video's "Continue watching": the first video goes straight to its place, no pill.
    private var resumeDirectly = false
    // The video last counted for the rating hint; a pause, a seek or a retry in the same video is not a new one.
    private var countedMediaId: String? = null
    private var missingInARow = 0

    private val isPhone: Boolean
        get() = resources.configuration.smallestScreenWidthDp < 600

    private val touchExploration: Boolean
        get() = getSystemService<AccessibilityManager>()?.isTouchExplorationEnabled == true

    private val progressUpdater = object : Runnable {
        override fun run() {
            updateProgress()
            if (++ticks % SAVE_EVERY_TICKS == 0) saveResume()
            if (player?.isPlaying == true) handler.postDelayed(this, PROGRESS_UPDATE_INTERVAL_MS)
        }
    }

    private val hideHint = Runnable { binding.hint.isVisible = false }
    // The offer stays while the film is paused (nothing decided yet); it goes 5 s into playback.
    // Hiding the pill for lock or an error must not count as declining: [resumeUndecided] alone decides.
    private var resumeUndecided = false
    private val hideResumePill: Runnable = object : Runnable {
        override fun run() {
            if (player?.isPlaying == false) {
                handler.postDelayed(this, RESUME_PILL_MS)
            } else if (binding.resumePill.isVisible) {
                resumeUndecided = false
                binding.resumePill.isVisible = false
            }
        }
    }
    private val hideNotice = Runnable { binding.notice.isVisible = false }
    // The speed before "hold for 2×" while a finger holds; 0 otherwise.
    private var speedBeforeHold = 0f
    private var audioNoticeFor: String? = null
    private var repeatMode = VideoRepeatMode.STOP
    private var playlistPlayback = false
    private var playlistRepeat = Player.REPEAT_MODE_OFF
    private lateinit var playlistUi: me.zhanghai.android.files.viewer.audio.PlaylistUi
    private lateinit var musicPlaylistUi: me.zhanghai.android.files.viewer.audio.PlaylistUi
    private val videoSettings by lazy { applicationContext.getSharedPreferences(SETTINGS_NAME, MODE_PRIVATE) }
    private val jumpSeconds: Int
        get() = VideoPrefs.jumpSeconds(Settings.VIDEO_JUMP.valueCompat)
    private val jumpMs: Long
        get() = jumpSeconds * 1_000L

    private val playerListener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            if (events.containsAny(
                    Player.EVENT_PLAYBACK_STATE_CHANGED,
                    Player.EVENT_PLAY_WHEN_READY_CHANGED,
                    Player.EVENT_IS_PLAYING_CHANGED,
                    Player.EVENT_MEDIA_ITEM_TRANSITION,
                    Player.EVENT_MEDIA_METADATA_CHANGED,
                    Player.EVENT_AVAILABLE_COMMANDS_CHANGED,
                    Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED,
                    Player.EVENT_REPEAT_MODE_CHANGED
                )) {
                updateUi(player)
            }
        }

        override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
            if (oldPosition.mediaItem?.mediaId != trackedMediaId) return
            if (oldPosition.mediaItemIndex != newPosition.mediaItemIndex || reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION) {
                trackedPosition = oldPosition.positionMs
                saveResume()
            }
        }

        override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) {
            if (reason != Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) return
            val current = player ?: return
            val ids = (0 until current.mediaItemCount).map { current.getMediaItemAt(it).mediaId }
            mediaWindow.names.retain(ids.asSequence())
            AudioQueueRequests.update(intent.getStringExtra(EXTRA_QUEUE_TOKEN)) { request ->
                AudioQueueRequests.Request(emptyList(), current.currentMediaItemIndex, ids,
                    request.playlist, current.shuffleModeEnabled)
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            // The tracked values still belong to the video that just ended or was left; one that ran out is done.
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) trackedPosition = trackedDuration
            saveResume()
            seekPro?.hidePreview()
            startTracking(mediaItem)
            resumeDirectly = false
            showError(null)
            showEnd(false)
            binding.notice.isVisible = false
            resumeUndecided = false
            binding.resumePill.isVisible = false
            mediaItem?.let { offerResume(it, showPill = true) }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            // A retry after an error got through.
            if (playbackState == Player.STATE_READY) showError(null)
            if (playbackState == Player.STATE_ENDED) {
                // Watched to the end: the entry is forgotten (more than 95 %).
                trackedPosition = trackedDuration
                saveResume()
                showEnd(true)
            }
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            // "Stop at the end" pauses on the last frame (pauseAtEndOfMediaItems).
            if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) showEnd(true)
        }

        // Only real playback clears the end: play() on an ended player changes playWhenReady but plays nothing.
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) {
                missingInARow = 0
                showEnd(false)
                countPlay()
            }
            // The session (#100) stays commandable while casting (#97): the TV plays, the phone stays paused.
            if (isPlaying && castSession?.isCasting == true) player?.pause()
        }

        override fun onTracksChanged(tracks: Tracks) = checkAudioTracks(tracks)

        override fun onRepeatModeChanged(repeatMode: Int) {
            if (playlistPlayback) {
                playlistRepeat = repeatMode
                applyRepeatMode(VideoRepeatMode.NEXT)
            }
        }

        override fun onVideoSizeChanged(videoSize: VideoSize) = followVideoOrientation(videoSize)

        override fun onPlayerError(error: PlaybackException) {
            val current = player
            val missing = generateSequence<Throwable>(error) { it.cause }
                .any { it is java8.nio.file.NoSuchFileException || it is java.io.FileNotFoundException }
            if (playlistPlayback && missing && current != null && current.hasNextMediaItem() &&
                ++missingInARow < current.mediaItemCount) {
                current.seekToNextMediaItem()
                current.prepare()
                return
            }
            // The chip claimed the format but its decoder failed: once more with FFmpeg, at the same place.
            val renderer = error as? ExoPlaybackException
            val mimeType = renderer?.rendererFormat?.sampleMimeType
            val platformFailed = renderer?.type == ExoPlaybackException.TYPE_RENDERER && MimeTypes.isVideo(mimeType) &&
                generateSequence<Throwable>(error) { it.cause }.take(10).any {
                    it is MediaCodecRenderer.DecoderInitializationException || it is MediaCodecDecoderException ||
                        it is android.media.MediaCodec.CodecException
                }
            if (decoderFallback.blockAfterFailure(mimeType, platformFailed)) {
                android.util.Log.w(DECODER_TAG, "platform decoder failed for $mimeType, now FFmpeg", error)
                player?.prepare()
                return
            }
            showError(network?.errorMessage(this@VideoPlayerActivity, error) ?: errorMessage(error))
            // Only the pill: the saved place stays until the user accepts, declines or the offer times out.
            binding.resumePill.isVisible = false
            controls.setShown(true)
        }
    }

    private val mediaWindow by viewModels<MediaWindow>()
    private var pendingQueue: LaunchQueue? = null
    private val deleteModel by viewModels<ViewerDeleteViewModel>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Picked in Android's list for a file Ordo handed over itself: it opens the trusted way instead (#497).
        if (savedInstanceState == null && OpenWith.takeBack(this)) return
        applyVideoAccent()
        binding = VideoPlayerActivityBinding.inflate(layoutInflater)
        setContentView(binding.root)
        playlistUi = me.zhanghai.android.files.viewer.audio.PlaylistUi(this, binding.root,
            { me.zhanghai.android.files.viewer.audio.PlaylistStore.video() }, favorites = false) { _, _ -> }
        musicPlaylistUi = me.zhanghai.android.files.viewer.audio.PlaylistUi(this, binding.root,
            { me.zhanghai.android.files.viewer.audio.PlaylistStore.music() }) { _, _ -> }
        playlistUi.restore(savedInstanceState?.getBundle("playlistUi"))
        musicPlaylistUi.restore(savedInstanceState?.getBundle("musicPlaylistUi"))
        val request = AudioQueueRequests.from(intent.getStringExtra(EXTRA_QUEUE_TOKEN))
        playlistPlayback = savedInstanceState?.getBoolean("playlistPlayback") ?: (request?.playlist == true)
        playlistRepeat = savedInstanceState?.getInt("playlistRepeat") ?: Player.REPEAT_MODE_OFF
        if (Settings.isNewDesign) look = VideoPlayerLook(binding)
        resumeStore = VideoResumeStore(this)
        // Opened here off the main thread: the first save opened it on the main thread (StrictMode, A15: 116 ms).
        lifecycleScope.launch(Dispatchers.IO) { watchedStore }
        resumeDirectly = savedInstanceState == null && intent.getBooleanExtra(EXTRA_RESUME, false)
        resumeUndecided = savedInstanceState?.getBoolean(STATE_RESUME_UNDECIDED) == true
        val queue = resolveLaunchQueue(savedInstanceState)
        if (queue == null) {
            if (hasLaunchContent()) {
                Toast.makeText(this, R.string.video_player_external_refused, Toast.LENGTH_LONG).show()
            }
            finish()
            return
        }
        pendingQueue = queue
        openPlayers += this
        // "Picture format at start" from the settings; a recreated screen keeps what the button chose.
        resizeMode = savedInstanceState?.getInt(STATE_RESIZE_MODE)
            ?: when (Settings.VIDEO_RESIZE.valueCompat) {
                "fill" -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                "stretch" -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
            }
        setUpWindow()
        // A Tresor video stays out of screenshots and the recent-apps preview.
        isVault = queue.items.any { VaultVideos.isVault(it.mediaId) }
        if (isVault) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            closeOnVaultLock()
        }
        if (!isVault && request != null) OwnWindow.present(this)
        setUpControls()
        // Tresor videos never leave Ordo: no "Open with another app".
        if (isVault) {
            moreMenu.findItem(R.id.actionOpenWith)?.isVisible = false
            // Nor to a TV: the cast server would hand the decrypted file to the network (#97).
            binding.toolbar.menu.findItem(R.id.actionCast)?.isVisible = false
            binding.errorOpenWith.isVisible = false
        }
        binding.playerView.resizeMode = resizeMode
        userOrientation = savedInstanceState?.getBoolean(STATE_USER_ORIENTATION) == true
        val network = VideoNetworkPlayback.forUri(queue.items.getOrNull(queue.startIndex)?.mediaId)
        this.network = network
        pendingPlayerState = Bundle(savedInstanceState ?: Bundle()).apply {
            putString(STATE_MEDIA_ID, queue.items[queue.startIndex].mediaId)
            putInt(STATE_INDEX, queue.startIndex)
            putLong(STATE_POSITION, queue.positionMs)
            putInt(STATE_RESIZE_MODE, resizeMode)
            putBoolean(STATE_USER_ORIENTATION, userOrientation)
        }
        lifecycleScope.launch {
            val delayLoad = async { VideoDelayStore.load(applicationContext) }
            val subtitleLoad = async { SubtitleStore.load(applicationContext) }
            val pictureAdjustLoad = async { PictureAdjustStore.load(applicationContext) }
            val delayStore = delayLoad.await()
            val subtitleStore = subtitleLoad.await()
            val pictureAdjustStore = pictureAdjustLoad.await()
            // A stopped screen must not begin playback when its preferences finish loading.
            lifecycle.withStarted {
                val pending = pendingQueue ?: return@withStarted
                pendingQueue = null
                createPlayer(pending, savedInstanceState, network, delayStore, subtitleStore, pictureAdjustStore)
                pendingPlayerState = null
            }
        }
    }

    private fun createPlayer(
        queue: LaunchQueue, savedInstanceState: Bundle?, network: VideoNetworkPlayback, delayStore: VideoDelayStore,
        subtitleStore: SubtitleStore, pictureAdjustStore: PictureAdjustStore
    ) {
        val sound = VideoSoundEngine(this, delayStore).also { videoSound = it }
        val subtitleLead = SubtitleLead()
        val hdrGraph = me.zhanghai.android.files.viewer.video.picture.HdrGraph()
        // Klang chain + FFmpeg extension (AudioRenderersFactory sets EXTENSION_RENDERER_MODE_ON).
        val player = network.applyTo(ExoPlayer.Builder(this), this)
            .setRenderersFactory(
                subtitleLead.wrap(sound.renderersFactory(hdrGraph).setMediaCodecSelector(decoderFallback))
            )
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),
                true
            )
            .setHandleAudioBecomingNoisy(true)
            // As the music player: keeps Wi-Fi up for SMB/SFTP/WebDAV/FTP films.
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        this.player = player
        network.attach(player, binding.root)
        look?.attach(player)
        sound.onBoostChanged = { percent ->
            moreMenu.findItem(R.id.actionSound)?.title = soundLabel(R.string.video_sound_menu, percent)
        }
        sound.attach(player)
        // Its own ID: the music service's session lives in the same process.
        // Unique per screen (two can overlap while one closes). Controllers (media keys, the system) may play and seek
        // but never hand the player items of their own: that would bypass the launch rule above.
        // Background sound, picture-in-picture, sleep timer and the session (VideoBackgroundController).
        background = VideoBackgroundController(
            this, binding, moreMenu, player, "$SESSION_ID.${UUID.randomUUID()}", { repeatMode },
            { mode ->
                if (playlistPlayback) playlistRepeat = if (mode == VideoRepeatMode.ONE) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
                else Settings.VIDEO_END.putValue(mode.name)
                applyRepeatMode(mode)
            }, vault = isVault,
            onSubtitleTracksChosen = { subtitles?.dropFile() },
            sleepVolume = { videoSound?.volumeMix?.sleep = it },
            pauseTv = { castSession?.pause() }
        )
        session = background?.session
        binding.playerView.player = player
        picture = VideoPicture(
            this, binding.playerView, ::showPictureNotice, { videoSound?.signalStages().orEmpty() },
            { meter -> videoSound?.setMeter(meter?.let { it::addAudio }) }, hdrGraph, pictureAdjustStore, mediaWindow.names::current
        ).also {
            it.attach(player)
            moreMenu.findItem(R.id.actionPictureEnhance)?.isChecked = it.switchedOn
        }
        (savedInstanceState?.getFloat(STATE_SPEED)?.takeIf { it > 0f }
            ?: VideoPrefs.speed(Settings.VIDEO_SPEED.valueCompat)).let {
            player.setPlaybackSpeed(it)
            ViewCompat.setStateDescription(binding.speed, formatSpeed(it))
        }
        // The preferred sound track: the device's language, the film's main track, or German/English.
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().apply {
            when (val language = Settings.VIDEO_AUDIO_LANGUAGE.valueCompat) {
                "original" -> setPreferredAudioRoleFlags(C.ROLE_FLAG_MAIN)
                "de", "en" -> setPreferredAudioLanguage(language)
                else -> setPreferredAudioLanguage(java.util.Locale.getDefault().language)
            }
        }.build()
        applyRepeatMode(if (playlistPlayback) VideoRepeatMode.NEXT else VideoRepeatMode.decode(Settings.VIDEO_END.valueCompat))
        player.shuffleModeEnabled = savedInstanceState?.getBoolean("shuffle")
            ?: (AudioQueueRequests.from(intent.getStringExtra(EXTRA_QUEUE_TOKEN))?.shuffle == true)
        // Before the items: it hears the first one start (files next to it, the remembered choice).
        subtitles = VideoSubtitles(
            this, player, binding.playerView, binding.bottomBar, subtitleLead, subtitleStore, mediaWindow.names::current
        )
            .apply { holdActive = { speedBeforeHold > 0f } }
        // "Besser verstehen" (#98) also switches subtitles on (#99); without any, the sheet's hint says they help.
        sound.onUnderstandBetter = { on ->
            if (on && subtitles?.turnOnForUnderstanding() != true) {
                showHint(getString(R.string.video_sound_understand_summary), Gravity.CENTER)
            }
        }
        player.setMediaItems(queue.items, queue.startIndex, queue.positionMs)
        if (playlistPlayback) {
            val savedOrder = AudioQueueRequests.from(intent.getStringExtra(EXTRA_QUEUE_TOKEN))?.shuffleOrder
                ?.takeIf { me.zhanghai.android.files.player.cast.CastPlayback.isPermutation(it, queue.items.size) }
            val order = savedOrder ?: me.zhanghai.android.files.player.cast.CastPlayback.shuffledStartingWith(
                queue.items.size, queue.startIndex, kotlin.random.Random.Default)
            player.setShuffleOrder(androidx.media3.exoplayer.source.ShuffleOrder.DefaultShuffleOrder(order, System.nanoTime()))
        }
        // content:// names are a query to the app that owns them: off the main thread, the playing one first, each
        // into its item as soon as known (title bar, notification, queue); stops with the screen.
        val contentIds = queue.items.map { it.mediaId }.filter { isContentId(it) && !VaultVideos.isVault(it) }
        if (contentIds.isNotEmpty()) {
            val firstId = queue.items.getOrNull(queue.startIndex)?.mediaId
            lifecycleScope.launch {
                loadTitles(contentIds, contentIds.indexOf(firstId), { contentTitle(it) }) { id, title ->
                    this@VideoPlayerActivity.player?.let { setDisplayTitle(it, id, title) }
                }
            }
        }
        player.playWhenReady = savedInstanceState?.getBoolean(STATE_PLAY_WHEN_READY) ?: true
        // The picture decides first whether the player starts with its OpenGL pipeline (a quick probe of the file).
        prepareAfterError(player)
        // After setMediaItems, so the first item is not announced twice; a recreated screen offers no pill.
        player.addListener(playerListener)
        seekPro = VideoSeekPro(
            this, isVault, binding, moreMenu, player, ::playPause, ::seekBy, { jumpMs }, controls::toggle, { controls.isLocked }
        ) { showHint(it, Gravity.CENTER) }
        seekPro?.restoreState(savedInstanceState)
        savedInstanceState?.getLongArray(STATE_SLEEP)?.takeIf { it.size == 3 }?.let {
            background?.sleepTimer?.restore(it[0].toInt(), it[1], it[2] == 1L)
        }
        startTracking(player.currentMediaItem)
        player.currentMediaItem?.let { offerResume(it, showPill = savedInstanceState == null || resumeUndecided) }
        updateUi(player)
        (supportFragmentManager.findFragmentByTag(me.zhanghai.android.files.viewer.audio.PlayerQueueSheet.TAG)
            as? me.zhanghai.android.files.viewer.audio.PlayerQueueSheet)?.attachPlayer()
        deleteModel.results.observe(this) { results -> results.forEach(::showDeleteResult) }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean("playlistPlayback", playlistPlayback)
        outState.putInt("playlistRepeat", playlistRepeat)
        if (::playlistUi.isInitialized) outState.putBundle("playlistUi", playlistUi.save())
        if (::musicPlaylistUi.isInitialized) outState.putBundle("musicPlaylistUi", musicPlaylistUi.save())
        val player = player ?: run {
            pendingPlayerState?.let { outState.putAll(it) }
            return
        }
        AudioQueueRequests.update(intent.getStringExtra(EXTRA_QUEUE_TOKEN)) { request ->
            val timeline = player.currentTimeline
            val order = me.zhanghai.android.files.player.cast.CastPlayback.traversal(timeline.getFirstWindowIndex(true)) {
                timeline.getNextWindowIndex(it, Player.REPEAT_MODE_OFF, true)
            }
            AudioQueueRequests.Request(request.paths, player.currentMediaItemIndex, request.uris,
                request.playlist, player.shuffleModeEnabled, order)
        }
        outState.putBoolean("shuffle", player.shuffleModeEnabled)
        outState.putString(STATE_MEDIA_ID, player.currentMediaItem?.mediaId)
        outState.putInt(STATE_INDEX, player.currentMediaItemIndex)
        outState.putLong(STATE_POSITION, player.currentPosition)
        outState.putBoolean(STATE_PLAY_WHEN_READY, player.playWhenReady)
        // During "hold for 2×" the speed to keep is the one before it.
        outState.putFloat(
            STATE_SPEED, speedBeforeHold.takeIf { it > 0f }
                ?: subtitles?.userSpeed(player.playbackParameters.speed) ?: player.playbackParameters.speed
        )
        outState.putInt(STATE_RESIZE_MODE, resizeMode)
        outState.putBoolean(STATE_USER_ORIENTATION, userOrientation)
        outState.putBoolean(STATE_RESUME_UNDECIDED, resumeUndecided)
        seekPro?.saveState(outState)
        background?.sleepTimer?.takeIf { it.isActive }?.let {
            outState.putLongArray(STATE_SLEEP, longArrayOf(it.minutes.toLong(), it.remainingMs, if (it.endOfVideo) 1 else 0))
        }
    }

    private var resumeAfterSnapshot: String? = null
    private var permissionFor: String? = null
    private val snapshotPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val id = permissionFor
        permissionFor = null
        if (id != null && id == player?.currentMediaItem?.mediaId) {
            if (granted) seekPro?.saveFrame()
            else Toast.makeText(this, R.string.video_seek_snapshot_failed, Toast.LENGTH_SHORT).show()
        }
        resumeSnapshotPlayback()
    }
    private val snapshotViewer = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        resumeSnapshotPlayback()
    }

    /** An external launch on legacy storage may have permission to read the film but none to write a JPEG. */
    internal fun ensureSnapshotAccess(): Boolean {
        // The manifest still opts into legacy storage on Q.
        val legacy = Build.VERSION.SDK_INT == Build.VERSION_CODES.Q && android.os.Environment.isExternalStorageLegacy()
        if (!SnapshotStore.needsGrant(Build.VERSION.SDK_INT, legacy) ||
            checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED) return true
        if (permissionFor == null) {
            permissionFor = player?.currentMediaItem?.mediaId
            pauseForSnapshot()
            snapshotPermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
        return false
    }

    internal fun openSnapshot(intent: Intent) {
        pauseForSnapshot()
        try {
            snapshotViewer.launch(intent)
        } catch (_: RuntimeException) {
            resumeSnapshotPlayback()
            Toast.makeText(this, R.string.video_seek_snapshot_failed, Toast.LENGTH_SHORT).show()
        }
    }

    private fun pauseForSnapshot() {
        val player = player ?: return
        resumeAfterSnapshot = player.currentMediaItem?.mediaId?.takeIf { player.playWhenReady }
        player.pause()
    }

    private fun resumeSnapshotPlayback() {
        val id = resumeAfterSnapshot ?: return
        resumeAfterSnapshot = null
        if (id == player?.currentMediaItem?.mediaId && castSession?.isCasting != true) player?.play()
    }

    internal fun showSavedControls() = controls.setShown(true)
    internal fun scheduleHideAfterSnapshot() = controls.scheduleHide()

    override fun onStart() {
        super.onStart()
        subtitles?.setVisible(true)
        if (Settings.VIDEO_REMEMBER_BRIGHTNESS.valueCompat) {
            videoSettings.getFloat(KEY_BRIGHTNESS, -1f).takeIf { it > 0f }?.let { level ->
                window.attributes = window.attributes.apply { screenBrightness = level }
            }
        }
    }

    override fun onStop() {
        // A swipe's brightness belongs to the film: back to the system's when the screen goes (Next Player's
        // rememberPlayerBrightness = false).
        window.attributes = window.attributes.apply {
            screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        }
        if (::controls.isInitialized) controls.cancelGestures()
        seekPro?.hidePreview()
        // Picture-in-picture still shows lines; "Sound only" must not slow the audio for unseen text.
        subtitles?.setVisible(isInPictureInPictureMode)
        // The film pauses with the screen, its place is kept; "Sound only" keeps it playing without the picture.
        player?.let {
            trackedPosition = castSession?.positionOf(trackedMediaId) ?: it.currentPosition
            saveResume()
            // Not for recreate() (VideoPicture leaving its pipeline for an FFmpeg-decoded film): onSaveInstanceState
            // runs after onStop and would keep the pause, the new screen stood still at 0:00 (Tab, 20.11.2026).
            if (background?.onStop() != true && !isChangingConfigurations) it.pause()
        }
        // Also the guard against background playback (#100) or PiP showing a Tresor video: none outlives the screen.
        if (isVault && !isChangingConfigurations) finish()
        super.onStop()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        network?.release()
        // The film may have gone on on the TV since onStop.
        castSession?.positionOf(trackedMediaId)?.let {
            trackedPosition = it
            saveResume()
        }
        castSession?.release()
        subtitles?.release()
        // Before the frame loader shuts down: session teardown may still ask it for a cover bitmap.
        session?.release()
        session = null
        background?.release()
        background = null
        seekPro?.release()
        videoSound?.release()
        videoSound = null
        player?.release()
        player = null
        openPlayers -= this
        if (isFinishing) AudioQueueRequests.release(intent.getStringExtra(EXTRA_QUEUE_TOKEN))
        // Last: releasing the player still shows the controls (paused), which posts their hide again (heap dump rc1d).
        if (::controls.isInitialized) controls.release()
        super.onDestroy()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        // While a film plays on the TV, the volume keys set the TV's volume.
        val up = when (event.keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP -> true
            KeyEvent.KEYCODE_VOLUME_DOWN -> false
            else -> null
        }
        val cast = castSession?.takeIf { it.isCasting }
        if (up != null && cast != null) {
            if (event.action == KeyEvent.ACTION_DOWN) cast.onVolumeKey(up)
            return true
        }
        // Keyboard shortcuts (viewer/video/seek); not while casting, where the D-pad moves through the TV panel.
        if (cast == null && seekPro?.onKey(event) == true) return true
        return super.dispatchKeyEvent(event)
    }

    private fun showCastChooser() {
        if (isVault) return
        if (supportFragmentManager.findFragmentByTag(CastChooserSheet.TAG) == null) {
            CastChooserSheet().show(supportFragmentManager, CastChooserSheet.TAG)
        }
    }

    /** Phone → TV at the current place, TV → phone (paused) where the TV was. */
    private val castHost = object : VideoCastSession.Host {
        override fun castMedia(): VideoCastSession.Media? {
            if (isVault) return null
            val player = player ?: return null
            val item = player.currentMediaItem ?: return null
            return VideoCastSession.Media(
                item.mediaId, binding.toolbar.title?.toString().orEmpty(), player.currentPosition.coerceAtLeast(0L),
                player.playWhenReady || player.playbackState == Player.STATE_IDLE
            )
        }

        override fun onCastStarted() {
            seekPro?.setCasting(true)
            videoSound?.boost?.cast(true)
            seekPro?.hidePreview()
            player?.pause()
            controls.setShown(true)
        }

        override fun onCastEnded(positionMs: Long?) {
            seekPro?.setCasting(false)
            videoSound?.boost?.cast(false)
            val player = player ?: return
            if (positionMs != null) {
                player.seekTo(positionMs)
                trackedPosition = positionMs
                saveResume()
            }
            prepareAfterError(player)
            updateUi(player)
        }

        override fun onCastFailed(play: Boolean) {
            seekPro?.setCasting(false)
            videoSound?.boost?.cast(false)
            val player = player ?: return
            prepareAfterError(player)
            if (play) player.play()
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        background?.onUserLeaveHint()
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        background?.onPictureInPictureModeChanged(isInPictureInPictureMode)
        seekPro?.setPip(isInPictureInPictureMode)
        // The small window shows the whole picture: no swipe preview, no pinch zoom (the frame row is clipped
        // with the other controls).
        if (isInPictureInPictureMode) {
            seekPro?.hidePreview()
            seekPro?.resetZoom()
        }
    }

    override fun onMultiWindowModeChanged(isInMultiWindowMode: Boolean, newConfig: Configuration) {
        super.onMultiWindowModeChanged(isInMultiWindowMode, newConfig)
        background?.onMultiWindowModeChanged()
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (::controls.isInitialized) {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> controls.holdOpen()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> controls.scheduleHide()
            }
        }
        // Two fingers pinch and pan the picture (viewer/video/seek).
        if (seekPro?.onTouch(event) == true) return true
        return super.dispatchTouchEvent(event)
    }

    private class LaunchQueue(val items: List<MediaItem>, val startIndex: Int, val positionMs: Long)

    private fun hasLaunchContent(): Boolean =
        intent.getStringExtra(EXTRA_QUEUE_TOKEN) != null || intent.data != null

    /**
     * Ordo's own queue comes through its token (kept until the player closes, so a recreated screen finds it again);
     * after the process was gone only the video saved in the instance state is left. Anything else is an external
     * caller: only a `content://` URI that carries a read grant counts.
     */
    private fun resolveLaunchQueue(savedInstanceState: Bundle?): LaunchQueue? =
        try {
            val savedIndex = savedInstanceState?.getInt(STATE_INDEX) ?: 0
            val savedPosition = savedInstanceState?.getLong(STATE_POSITION) ?: 0L
            val request = AudioQueueRequests.from(intent.getStringExtra(EXTRA_QUEUE_TOKEN))
            val savedMediaId = savedInstanceState?.getString(STATE_MEDIA_ID)
            when {
                request != null && (request.paths.isNotEmpty() || request.uris.isNotEmpty()) -> {
                    val items = request.uris.ifEmpty { request.paths.map { it.toUri().toString() } }
                        .map(::queueItem)
                    if (savedInstanceState != null) {
                        // After a delete the live index belongs to the shortened queue; the token may still list the
                        // removed file. Prefer the media id written in onSaveInstanceState.
                        val index = resolveSavedIndex(items.map { it.mediaId }, savedIndex, savedMediaId)
                        LaunchQueue(items, index, savedPosition)
                    } else {
                        LaunchQueue(items, request.startIndex.coerceIn(items.indices), 0L)
                    }
                }
                // Written by this activity itself, so it is trusted like the token was.
                savedMediaId != null ->
                    LaunchQueue(listOf(queueItem(savedMediaId)), 0, savedPosition)
                else -> intent.data?.takeIf(::isAllowedExternalUri)
                    ?.let { LaunchQueue(listOf(queueItem(it.toString())), 0, 0L) }
            }
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }

    /**
     * A Tresor video gets an opaque item titled "Vault video" (its name never reaches the MediaSession). A content://
     * item starts with its URI's last segment: its name is a query to the app that owns it, made after onCreate.
     */
    private fun queueItem(mediaId: String): MediaItem =
        if (VaultVideos.isVault(mediaId)) VaultVideos.mediaItem(mediaId, getString(R.string.video_library_vault_title))
        else if (isContentId(mediaId)) AudioPlaybackService.mediaItem(mediaId, Uri.parse(mediaId).lastPathSegment.orEmpty())
        else AudioPlaybackService.mediaItem(mediaId)

    private fun isContentId(mediaId: String): Boolean = mediaId.startsWith("${ContentResolver.SCHEME_CONTENT}:")

    /** Every item of [mediaId] gets [title]; same URI, so ExoPlayer keeps playing it (no new preparation). */
    private fun setDisplayTitle(player: Player, mediaId: String, title: String) {
        for (index in 0 until player.mediaItemCount) {
            val item = player.getMediaItemAt(index)
            if (item.mediaId != mediaId || item.mediaMetadata.displayTitle?.toString() == title) continue
            player.replaceMediaItem(
                index, item.buildUpon().setMediaMetadata(item.mediaMetadata.buildUpon().setDisplayTitle(title).build())
                    .build()
            )
        }
    }

    // The same rule as AudioPlayerActivity: a caller never gets to point Ordo at a file through Ordo's own access.
    private fun isAllowedExternalUri(uri: Uri): Boolean {
        val authority = uri.authority
        return uri.scheme == ContentResolver.SCHEME_CONTENT
            && !authority.isNullOrEmpty()
            // "userId@authority" would slip past the own-authority check.
            && '@' !in authority
            && !isOwnAuthority(authority)
            && intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0
    }

    private fun isOwnAuthority(authority: String): Boolean =
        authority.startsWith(BuildConfig.APPLICATION_ID)
            || authority.startsWith(packageName)

    /**
     * Edge to edge, system bars hidden with the controls. BEHAVIOR_DEFAULT, not "transient bars by swipe": from
     * Android 12 the back gesture then goes straight through while the bars are hidden; the transient behaviour
     * spent the first edge swipe on showing the bars, so back needed two (Pixel 11 Pro XL, Android 16, 19.11.2026).
     * Controls sit inside the bars and 8 dp above the gesture strip; no gesture exclusion rects anywhere.
     */
    private fun setUpWindow() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.attributes = window.attributes.apply {
                // The full-screen video may use the cutout area on every rotation.
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            }
        }
        WindowCompat.getInsetsController(window, window.decorView).apply {
            // The immersive player is dark even when the device uses the light theme.
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_DEFAULT
        }
        val gap = resources.getDimensionPixelSize(R.dimen.phi_8)
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { _, insets ->
            // Ignoring visibility: the controls must not jump when the bars come and go.
            val bars = insets.getInsetsIgnoringVisibility(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            binding.controls.setPadding(bars.left, bars.top, bars.right, bars.bottom + gap)
            binding.resumePill.updateLayoutParams<FrameLayout.LayoutParams> {
                topMargin = bars.top + binding.toolbar.layoutParams.height + gap
            }
            binding.unlock.updateLayoutParams<FrameLayout.LayoutParams> { bottomMargin = bars.bottom + gap * 3 }
            val gestures = Insets.max(
                insets.getInsets(WindowInsetsCompat.Type.systemGestures()),
                insets.getInsets(WindowInsetsCompat.Type.mandatorySystemGestures())
            )
            if (::controls.isInitialized) {
                controls.gestureInsets = intArrayOf(
                    gestures.left, maxOf(gestures.top, bars.top), gestures.right, gestures.bottom
                )
            }
            insets
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setUpControls() {
        controls = VideoControls(
            binding.controls, binding.unlock,
            stayVisible = {
                touchExploration || userSeeking || seekPro?.isPreviewing == true || seekPro?.snapshotUi?.showing == true ||
                    player.let { it == null || Util.shouldShowPlayButton(it) } || binding.errorPanel.isVisible
            },
            onShownChanged = { shown ->
                val insetsController = WindowCompat.getInsetsController(window, window.decorView)
                subtitles?.onControlsShown(shown)
                if (shown) {
                    insetsController.show(WindowInsetsCompat.Type.systemBars())
                } else {
                    insetsController.hide(WindowInsetsCompat.Type.systemBars())
                }
            },
            onSeekTap = { forward, seconds ->
                seekBy(if (forward) jumpMs else -jumpMs)
                showHint(
                    getString(
                        if (forward) {
                            R.string.video_player_seek_forward_format
                        } else {
                            R.string.video_player_seek_back_format
                        },
                        seconds
                    ),
                    if (forward) Gravity.CENTER_VERTICAL or Gravity.END else Gravity.CENTER_VERTICAL or Gravity.START
                )
            },
            onPlayPauseTap = ::playPause,
            onLockedChanged = { locked ->
                if (locked) {
                    // Hide the pill only: locking must not count as declining the saved place.
                    binding.resumePill.isVisible = false
                    binding.hint.isVisible = false
                } else if (resumeUndecided) {
                    binding.resumePill.isVisible = true
                    handler.removeCallbacks(hideResumePill)
                    handler.postDelayed(hideResumePill, RESUME_PILL_MS)
                }
                ViewCompat.setStateDescription(
                    binding.playerView, if (locked) getString(R.string.video_player_locked) else null
                )
            },
            gesturesAllowed = { !touchExploration && player != null },
            gestureHandler = gestureHandler,
            gestureEnabled = { mode ->
                when (mode) {
                    VideoGestures.Mode.BRIGHTNESS -> Settings.VIDEO_GESTURE_BRIGHTNESS.valueCompat
                    VideoGestures.Mode.VOLUME -> Settings.VIDEO_GESTURE_VOLUME.valueCompat
                    VideoGestures.Mode.SEEK -> Settings.VIDEO_GESTURE_SEEK.valueCompat &&
                        castSession?.isCasting != true && (binding.seekBar.isEnabled ||
                            (currentDuration() == 0L && player?.isCurrentMediaItemLive == false))
                    else -> true
                }
            },
            doubleTapEnabled = { Settings.VIDEO_GESTURE_DOUBLE_TAP.valueCompat },
            holdEnabled = { Settings.VIDEO_GESTURE_HOLD.valueCompat },
            seekStepSeconds = { jumpSeconds }
        )
        binding.root.setOnTouchListener(controls::onTouch)
        ViewCompat.replaceAccessibilityAction(
            binding.unlock, AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_CLICK,
            getString(R.string.video_player_unlock), null
        )
        binding.toolbar.setNavigationOnClickListener { finish() }
        binding.toolbar.setOnMenuItemClickListener(::onPlayerAction)
        binding.playPause.setOnClickListener { playPause() }
        binding.rewind.setOnClickListener { seekBy(-jumpMs) }
        binding.forward.setOnClickListener { seekBy(jumpMs) }
        applyJumpButtons()
        binding.previous.setOnClickListener { player?.let { it.seekToPreviousMediaItem(); prepareAfterError(it) } }
        binding.next.setOnClickListener { player?.let { it.seekToNextMediaItem(); prepareAfterError(it) } }
        binding.speed.setOnClickListener { showSpeedSheet() }
        binding.resize.setOnClickListener { cycleResizeMode() }
        binding.lock.setOnClickListener { controls.setLocked(true) }
        binding.repeat.setOnClickListener {
            if (playlistPlayback) {
                playlistRepeat = when (playlistRepeat) {
                    Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                    Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                    else -> Player.REPEAT_MODE_OFF
                }
                applyRepeatMode(VideoRepeatMode.NEXT)
                ViewCompat.getStateDescription(it)?.let { name -> showHint(name.toString(), Gravity.CENTER) }
                return@setOnClickListener
            }
            val mode = repeatMode.next()
            Settings.VIDEO_END.putValue(mode.name)
            applyRepeatMode(mode)
            showHint(getString(repeatModeName(mode)), Gravity.CENTER)
        }
        binding.endReplay.setOnClickListener {
            player?.let { it.seekTo(0L); it.play() }
        }
        binding.endNext.setOnClickListener {
            player?.let { it.seekToNextMediaItem(); it.play() }
        }
        binding.rotate.isVisible = isPhone
        binding.rotate.setOnClickListener {
            userOrientation = true
            requestedOrientation =
                if (resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) {
                    ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                } else {
                    ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                }
        }
        binding.elapsed.setOnClickListener {
            showRemaining = !showRemaining
            updateProgress()
        }
        binding.errorOpenWith.setOnClickListener { openWithOtherApp() }
        // Mirror the positions, but keep the minus sign and the digits together in RTL.
        for (time in listOf(binding.elapsed, binding.duration)) {
            time.textDirection = View.TEXT_DIRECTION_LTR
        }
        binding.hint.textDirection = View.TEXT_DIRECTION_FIRST_STRONG_LTR
        fun positionAt(value: Float) = (currentDuration() * value.toDouble() / SEEK_MAX).toLong()
        binding.seekBar.setLabelFormatter { formatTime(positionAt(it)) }
        // Material reports a stop for both UP and CANCEL, including a pinch that took over the drag.
        var cancelled = false
        var origin = 0L
        binding.seekBar.setOnTouchListener { _, event ->
            cancelled = userSeeking && event.actionMasked == MotionEvent.ACTION_CANCEL
            false
        }
        binding.seekBar.addOnChangeListener { _, value, fromUser ->
            if (!fromUser || cancelled || currentDuration() <= 0) return@addOnChangeListener
            val position = positionAt(value)
            if (userSeeking) {
                if (binding.seekBar.isGrabbed) previewSeek(position, origin)
            } else {
                // Accessibility actions and keys step the bar without a touch.
                player?.seekTo(position)
                updateProgress()
            }
        }
        binding.seekBar.addOnSliderTouchListener(object : Slider.OnSliderTouchListener {
            override fun onStartTrackingTouch(slider: Slider) {
                userSeeking = true
                origin = player?.currentPosition ?: 0L
                // Keep the round thumb. Widening it changes the track length and the time under the finger.
                if (look != null) slider.thumbWidth = slider.thumbHeight
                slider.labelBehavior = LabelFormatter.LABEL_GONE
                // Let Material announce the formatted target on its usual delay, not the last playback time.
                progressDescription = null
                ViewCompat.setStateDescription(slider, null)
            }

            override fun onStopTrackingTouch(slider: Slider) {
                val landed = !cancelled && currentDuration() > 0 && castSession?.isCasting != true
                if (landed) player?.seekTo(positionAt(slider.value))
                userSeeking = false
                cancelled = false
                slider.labelBehavior = LabelFormatter.LABEL_FLOATING
                seekPro?.hidePreview(landed)
                updateProgress()
            }
        })
        // TalkBack: the picture offers what the double taps do, and a way to bring the controls back.
        ViewCompat.addAccessibilityAction(
            binding.playerView, getString(R.string.video_player_seek_back_n, jumpSeconds)
        ) { _, _ -> seekBy(-jumpMs); true }
        ViewCompat.addAccessibilityAction(
            binding.playerView, getString(R.string.video_player_seek_ahead_n, jumpSeconds)
        ) { _, _ -> seekBy(jumpMs); true }
        ViewCompat.addAccessibilityAction(binding.playerView, getString(R.string.video_player_show_controls)) { _, _ ->
            controls.setShown(true); true
        }
        ViewCompat.setStateDescription(binding.speed, formatSpeed(1f))
        ViewCompat.setStateDescription(binding.resize, getString(resizeModeName(resizeMode)))
    }

    /** A sheet that opens now was chosen in "More"; see [VideoMoreSheet.returnOnBack]. */
    internal var isMoreBehind = false

    /** The entries of ⋮ › More (res/menu/video_player_more.xml, plus VideoSeekPro's); VideoMoreSheet shows them. */
    internal val moreMenu: Menu by lazy {
        PopupMenu(this, binding.toolbar).apply {
            inflate(R.menu.video_player_more)
            setOnMenuItemClickListener(::onPlayerAction)
        }.menu
    }

    /** The top bar's actions and the entries of the "More" sheet. */
    private fun onPlayerAction(item: MenuItem): Boolean {
        when (item.itemId) {
            R.id.actionAddToPlaylist -> currentPath()?.takeIf { !isVault && it.isLinuxPath }?.let { playlistUi.pick(listOf(it.toString())) }
            R.id.actionAddToMusicPlaylist -> currentPath()?.takeIf { !isVault && it.isLinuxPath }?.let { musicPlaylistUi.pick(listOf(it.toString())) }
            R.id.actionPlayAsMusic -> currentPath()?.takeUnless { isVault }?.let { path ->
                player?.pause()
                val intent = Intent(this, me.zhanghai.android.files.viewer.audio.AudioPlayerActivity::class.java)
                me.zhanghai.android.files.viewer.audio.AudioPlayerActivity.putExtras(intent, listOf(path), 0)
                startActivitySafe(intent)
            }
            R.id.actionQueue -> if (supportFragmentManager.findFragmentByTag(me.zhanghai.android.files.viewer.audio.PlayerQueueSheet.TAG) == null) {
                me.zhanghai.android.files.viewer.audio.PlayerQueueSheet().show(supportFragmentManager,
                    me.zhanghai.android.files.viewer.audio.PlayerQueueSheet.TAG)
            }
            R.id.actionShuffle -> player?.let {
                it.shuffleModeEnabled = !it.shuffleModeEnabled
                item.isChecked = it.shuffleModeEnabled
            }
            R.id.actionMore -> VideoMoreSheet.show(this, moreMenu)
            R.id.actionOpenWith -> openWithOtherApp()
            R.id.actionFileInfo -> showFileInfo()
            R.id.actionShowInFolder -> ownPath(player?.currentMediaItem?.mediaId)?.let {
                startActivitySafe(FileListActivity.createShowInFolderIntent(it))
            }
            R.id.actionDelete -> confirmDelete()
            R.id.actionCast -> showCastChooser()
            R.id.actionSound -> VideoSoundSheet.show(this)
            R.id.actionAudioTrack -> player?.let { VideoAudioTrackSheet.show(this, it, videoSound) }
            R.id.actionSubtitles -> subtitles?.let { showSubtitleSheet(this, it) }
            R.id.actionSpeed -> showSpeedSheet()
            R.id.actionSleepTimer -> background?.showSleepTimerSheet()
            R.id.actionPip -> background?.enterPip()
            R.id.actionPictureEnhance -> picture?.let { picture ->
                item.isChecked = picture.toggle()
                showHint(picture.stateText(), Gravity.CENTER)
            }
            R.id.actionSignalPath -> picture?.showSignalPath()
            R.id.actionPictureAdjust -> picture?.let { showPictureAdjustSheet(this, it) }
            else -> return false
        }
        return true
    }

    /** The message with "Open with another app"; the centre buttons step aside so they never cover it. */
    private fun showError(message: String?) {
        message?.let { binding.errorText.text = it }
        binding.errorPanel.isVisible = message != null
        if (message != null) binding.endPanel.isVisible = false
        binding.centerControls.isInvisible = message != null || binding.endPanel.isVisible
        look?.makeRoom(binding.centerControls.isInvisible)
    }

    /**
     * Swipes on the picture: brightness of this window only (no permission, back to the system's in onStop), media
     * volume without the system's slider, a seek that shows where it lands and jumps only on release, and 2× while a
     * finger is held. Each shows its value in the hint pill; 0 and 100 % give a haptic tick.
     */
    private val gestureHandler = object : VideoControls.GestureHandler {
        private var startLevel = 0f
        private var startBoost = VolumeBoost.NORMAL
        private var startIndex = 0
        private var lastIndex = 0
        private var lastLevel = -1f
        private var startPositionMs = 0L
        private var hinted = false
        private val audioManager by lazy { getSystemService<AudioManager>() }

        override fun begin(mode: VideoGestures.Mode) {
            lastLevel = -1f
            hinted = false
            hideForGesture()
            when (mode) {
                VideoGestures.Mode.BRIGHTNESS -> startLevel = window.attributes.screenBrightness.takeIf { it >= 0f }
                    ?: (android.provider.Settings.System.getInt(
                        contentResolver, android.provider.Settings.System.SCREEN_BRIGHTNESS, 128
                    ) / 255f)
                VideoGestures.Mode.VOLUME -> {
                    val audio = audioManager ?: return
                    startIndex = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
                    lastIndex = startIndex
                    videoSound?.boost?.checkRoute?.invoke()
                    startBoost = videoSound?.boost?.state?.percent ?: VolumeBoost.NORMAL
                }
                VideoGestures.Mode.SEEK -> {
                    startPositionMs = player?.currentPosition ?: 0L
                    updateProgress()
                    controls.setShown(true)
                    controls.holdOpen()
                }
                else -> {}
            }
        }

        private fun target(dx: Float): Long {
            val distance = if (binding.seekBar.layoutDirection == View.LAYOUT_DIRECTION_RTL) -dx else dx
            return VideoGestures.seekTarget(startPositionMs, distance, binding.root.width, currentDuration())
        }

        override fun update(mode: VideoGestures.Mode, dx: Float, dy: Float) {
            when (mode) {
                VideoGestures.Mode.BRIGHTNESS -> {
                    val level = VideoGestures.levelAfter(startLevel, dy, binding.root.height)
                    // 0 would turn some screens fully off: the dimmest the window asks for is 1 %.
                    window.attributes = window.attributes.apply { screenBrightness = level.coerceAtLeast(0.01f) }
                    showLevel(level, R.string.video_player_brightness_format, R.drawable.settings_video_brightness_icon_white_24dp)
                }
                VideoGestures.Mode.VOLUME -> {
                    val audio = audioManager ?: return
                    if (audio.isVolumeFixed) return
                    val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                    val (index, percent) = VideoGestures.volume(
                        startIndex, max, startBoost, dy, binding.root.height, videoSound?.boost?.canSwipe == true
                    )
                    // Device check: setprop log.tag.OrdoVideoGesture DEBUG, logcat -s OrdoVideoGesture.
                    if (android.util.Log.isLoggable(GESTURE_TAG, android.util.Log.DEBUG)) {
                        android.util.Log.d(
                            GESTURE_TAG,
                            "volume dy=$dy height=${binding.root.height} start=$startIndex index=$index/$max"
                        )
                    }
                    if (index != lastIndex) setVolume(audio, index)
                    val boost = videoSound?.boost
                    // Android may refuse a volume increase. Never compensate for a system limit with extra gain.
                    if (boost != null && boost.canSwipe && boost.state.percent != percent &&
                        (percent < boost.state.percent || audio.getStreamVolume(AudioManager.STREAM_MUSIC) == max)) {
                        boost.checkRoute?.invoke()
                        boost.swipe(percent)
                    }
                    val level = if (index == max && max > 0) (boost?.state?.percent ?: 100) / 100f
                        else index.toFloat() / max.coerceAtLeast(1)
                    showLevel(level, R.string.video_player_volume_format, R.drawable.audio_volume_icon_24dp)
                }
                VideoGestures.Mode.SEEK -> {
                    val target = target(dx)
                    val delta = target - startPositionMs
                    val sign = if (delta < 0) "−" else "+"
                    hinted = true
                    previewSeek(target)
                    showHint(
                        getString(
                            R.string.video_player_seek_preview_format, formatTime(target),
                            sign + formatTime(kotlin.math.abs(delta))
                        ),
                        GESTURE_PILL, sticky = true
                    )
                }
                else -> {}
            }
        }

        override fun end(mode: VideoGestures.Mode, dx: Float, dy: Float) {
            // The swipe never leaves the stream muted: whatever volume it ends on above 0 is heard.
            if (mode == VideoGestures.Mode.VOLUME) audioManager?.let { if (lastIndex > 0) unmute(it) }
            val slop = ViewConfiguration.get(this@VideoPlayerActivity).scaledTouchSlop.toFloat()
            val jumped = mode == VideoGestures.Mode.SEEK && !VideoGestures.isCancelled(dx, slop) &&
                castSession?.isCasting != true
            if (mode == VideoGestures.Mode.SEEK) {
                if (jumped) player?.seekTo(target(dx))
                seekPro?.hidePreview(jumped)
                updateProgress()
                controls.scheduleHide()
            }
            // "Remember brightness": the next video (and the next visit) starts with it.
            if (mode == VideoGestures.Mode.BRIGHTNESS && Settings.VIDEO_REMEMBER_BRIGHTNESS.valueCompat) {
                window.attributes.screenBrightness.takeIf { it >= 0f }
                    ?.let { videoSettings.edit().putFloat(KEY_BRIGHTNESS, it).apply() }
            }
            // Only a value this swipe showed fades out (a fixed-volume device shows none).
            if (mode == VideoGestures.Mode.SEEK && !jumped) binding.hint.isVisible = false
            else if (hinted) showHint(binding.hint.text.toString(), GESTURE_PILL)
            // A jump leaves the end behind; otherwise what was there comes back.
            restoreAfterGesture(keepEnd = mode != VideoGestures.Mode.SEEK || !jumped)
        }

        override fun hold(held: Boolean) {
            val player = player ?: return
            if (held) {
                speedBeforeHold = subtitles?.userSpeed(player.playbackParameters.speed)
                    ?: player.playbackParameters.speed
                val holdSpeed = VideoPrefs.holdSpeed(Settings.VIDEO_HOLD_SPEED.valueCompat)
                player.setPlaybackSpeed(holdSpeed)
                binding.root.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                hideForGesture()
                showHint(formatSpeed(holdSpeed), GESTURE_PILL, sticky = true)
            } else if (speedBeforeHold > 0f) {
                player.setPlaybackSpeed(speedBeforeHold)
                speedBeforeHold = 0f
                showHint(formatSpeed(player.playbackParameters.speed), GESTURE_PILL)
                restoreAfterGesture(keepEnd = true)
            }
        }

        /**
         * Index 0 mutes the stream on Android (Pixel 11, 19.11.2026: still muted after `volume --set 8`); any step
         * above it unmutes first, so a swipe that passed 0 and came back is never silent.
         */
        private fun setVolume(audio: AudioManager, index: Int) {
            if (index > 0) unmute(audio)
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, index, 0)
            lastIndex = index
        }

        private fun unmute(audio: AudioManager) {
            if (audio.isStreamMute(AudioManager.STREAM_MUSIC)) {
                audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, 0)
            }
        }

        private fun showLevel(level: Float, @StringRes format: Int, @DrawableRes icon: Int) {
            val atEnd = level <= 0f || level == 1f || level == 2f
            if (atEnd && lastLevel != level) {
                binding.root.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
            }
            lastLevel = level
            hinted = true
            showHint(getString(format, kotlin.math.round(level * 100).toInt()), GESTURE_PILL, sticky = true, level.coerceAtMost(1f), icon)
        }
    }

    // While a finger swipes or holds, the centre buttons and the end panel make room for its value.
    private var gestureHid = false
    private var endBeforeGesture = false

    private fun hideForGesture() {
        if (gestureHid) return
        gestureHid = true
        endBeforeGesture = binding.endPanel.isVisible
        binding.endPanel.isVisible = false
        binding.centerControls.isInvisible = true
    }

    private fun restoreAfterGesture(keepEnd: Boolean) {
        if (!gestureHid) return
        gestureHid = false
        if (keepEnd && endBeforeGesture) showEnd(true)
        binding.centerControls.isInvisible = binding.errorPanel.isVisible || binding.endPanel.isVisible
    }

    private fun playPause() {
        val player = player ?: return
        if (deleteModel.isDeleting(player.currentMediaItem?.mediaId)) return
        if (binding.endPanel.isVisible) {
            player.seekTo(0L)
            player.play()
            return
        }
        prepareAfterError(player)
        Util.handlePlayPauseButtonAction(player)
    }

    /** After an error the player is idle; the next button or play gives the (next) video a new try. */
    private fun prepareAfterError(player: Player) {
        if (player.playbackState != Player.STATE_IDLE || deleteModel.isDeleting(player.currentMediaItem?.mediaId)) return
        // Through the picture (#104), which decides the pipeline first; a play press right after takes over at once.
        val exoPlayer = this.player
        val picture = picture
        if (exoPlayer != null && exoPlayer === player && picture != null) picture.prepare(exoPlayer) else player.prepare()
    }

    private fun seekBy(deltaMs: Long) {
        val player = player ?: return
        val duration = currentDuration()
        val target = (player.currentPosition + deltaMs).coerceAtLeast(0L)
        player.seekTo(if (duration > 0) target.coerceAtMost(duration) else target)
        updateProgress()
    }

    private fun updateUi(player: Player) {
        val playing = !Util.shouldShowPlayButton(player)
        binding.playPause.setImageResource(if (playing) R.drawable.pause_icon_24dp else R.drawable.play_icon_24dp)
        binding.playPause.contentDescription =
            getString(if (playing) R.string.video_player_pause else R.string.video_player_play)
        binding.previous.isEnabled = player.hasPreviousMediaItem()
        binding.next.isEnabled = player.hasNextMediaItem()
        binding.previous.alpha = if (binding.previous.isEnabled) 1f else DISABLED_CONTROL_ALPHA
        binding.next.alpha = if (binding.next.isEnabled) 1f else DISABLED_CONTROL_ALPHA
        look?.showSkips()
        binding.seekBar.isEnabled = player.isCommandAvailable(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM)
            && player.duration != C.TIME_UNSET
        // The file name without its extension, as Ordo Video's library shows it.
        val title = player.currentMediaItem?.mediaMetadata?.displayTitle?.toString()
            ?.let { name -> name.substringBeforeLast('.').ifEmpty { name } }
        binding.toolbar.title = title
        binding.playerView.contentDescription = title
        moreMenu.findItem(R.id.actionShowInFolder)?.isVisible = ownPath(player.currentMediaItem?.mediaId) != null
        moreMenu.findItem(R.id.actionAddToPlaylist)?.isVisible = !isVault && currentPath()?.isLinuxPath == true
        moreMenu.findItem(R.id.actionAddToMusicPlaylist)?.isVisible = !isVault && currentPath()?.isLinuxPath == true
        moreMenu.findItem(R.id.actionPlayAsMusic)?.isVisible = !isVault && currentPath() != null
        moreMenu.findItem(R.id.actionShuffle)?.isVisible = playlistPlayback
        moreMenu.findItem(R.id.actionShuffle)?.isChecked = player.shuffleModeEnabled
        moreMenu.findItem(R.id.actionDelete)?.isVisible = deletablePath(player.currentMediaItem?.mediaId) != null
        binding.playerView.keepScreenOn = player.isPlaying && Settings.VIDEO_KEEP_SCREEN_ON.valueCompat
        handler.removeCallbacks(progressUpdater)
        updateProgress()
        if (player.isPlaying) handler.postDelayed(progressUpdater, PROGRESS_UPDATE_INTERVAL_MS)
        // Paused or ended, the controls stay; a short rebuffer while playing does not bring them back.
        if (playing) controls.scheduleHide() else controls.setShown(true)
    }

    private fun previewSeek(target: Long, origin: Long? = null) {
        val duration = currentDuration()
        if (duration <= 0) return
        seekPro?.previewAt(target, origin)
        binding.elapsed.text = formatTime(target)
        binding.duration.text = "−${formatTime(duration - target)}"
    }

    private fun updateProgress() {
        if (userSeeking) return
        val player = player ?: return
        val duration = currentDuration()
        val position = player.currentPosition.coerceIn(0L, duration.coerceAtLeast(0L))
        if (player.currentMediaItem?.mediaId == trackedMediaId) {
            trackedPosition = position
            trackedDuration = duration
        }
        binding.seekBar.value = if (duration > 0) position.toFloat() / duration * SEEK_MAX else 0f
        // During a swipe only the real thumb follows the playing film.
        if (seekPro?.isPreviewing == true) return
        binding.elapsed.text = if (showRemaining) "−${formatTime(duration - position)}" else formatTime(position)
        binding.elapsed.contentDescription = getString(
            if (showRemaining) R.string.video_player_show_elapsed else R.string.video_player_show_remaining
        )
        binding.duration.text = formatTime(duration)
        look?.showLeft(formatTime(duration - position), showRemaining)
        val description = getString(R.string.video_player_progress_format, formatTime(position), formatTime(duration))
        if (description != progressDescription) {
            progressDescription = description
            ViewCompat.setStateDescription(binding.seekBar, description)
        }
    }

    private fun currentDuration(): Long = player?.duration?.takeIf { it > 0 && it != C.TIME_UNSET } ?: 0L

    private fun formatTime(milliseconds: Long): String =
        Util.getStringForTime(timeBuilder, timeFormatter, milliseconds.coerceAtLeast(0L))

    /** The current video as an Ordo path; null for a content:// video of another app. */
    private fun currentPath(): Path? = player?.currentMediaItem?.mediaId
        ?.let(mediaWindow.names::current)?.let(MediaMemory::current)?.let(::ordoPath)

    private fun ordoPath(mediaId: String): Path? =
        mediaId.takeIf { !it.startsWith("${ContentResolver.SCHEME_CONTENT}:") }
            ?.let { runCatching { Paths.get(URI.create(it)) }.getOrNull() }

    private fun startTracking(item: MediaItem?) {
        trackedMediaId = item?.mediaId
        trackedPosition = 0L
        trackedDuration = 0L
    }

    /** A video that really plays counts once for the rating hint (about/RateOrdo). */
    private fun countPlay() {
        val mediaId = player?.currentMediaItem?.mediaId ?: return
        if (mediaId == countedMediaId) return
        countedMediaId = mediaId
        lifecycleScope.launch(Dispatchers.IO) { RateOrdo.recordSuccess(applicationContext) }
    }

    private fun saveResume() {
        // "Don't remember places" in the settings.
        if (Settings.VIDEO_NO_HISTORY.valueCompat) return
        // While "Resume at" is still offered nothing is decided: closing then must not forget the place.
        // The pill may be hidden for lock or an error without that counting as a decline; a minute of watching from the
        // start does.
        if (resumeUndecided) {
            // A short film is watched to its end before that.
            val decided = if (trackedDuration > 0) minOf(RESUME_DECLINED_MS, trackedDuration * 9 / 10) else RESUME_DECLINED_MS
            if (trackedPosition < decided) return
            resumeUndecided = false
            binding.resumePill.isVisible = false
        }
        // Looping one video passes its end again and again: that never makes it "watched".
        if (repeatMode == VideoRepeatMode.ONE &&
            !VideoResumeStore.isWorthKeeping(trackedPosition, trackedDuration)) return
        val id = trackedMediaId ?: return
        val oldKey = resumeKeys[id] ?: return
        val name = mediaWindow.names.current(id) ?: return
        val position = trackedPosition
        val duration = trackedDuration
        MediaMemory.save(name) { uri ->
            val key = MediaMemory.resumeKey(uri, oldKey) ?: return@save
            resumeStore.write(key, position, duration)
            watchedStore.onProgress(key, position, duration)
            if (!pathUriExists(uri)) forgetProgress(key)
        }
    }

    private fun forgetProgress(key: String, currentName: String? = null) {
        resumeStore.forget(key)
        fun unwatch(resumeKey: String) {
            VideoShelves.watchedKeyFromResumeKey(resumeKey)?.let { watchedStore.set(listOf(it), false) }
        }
        unwatch(key)
        val original = VideoResumeStore.parseKey(key)?.first ?: return
        if (currentName != null && currentName != original) {
            resumeStore.forgetPath(currentName)
            // A watched mark only uses the path and size.
            unwatch(currentName + key.substring(original.length))
        }
    }

    /** Finds the video's key in the background; a saved place shows as a pill for 5 s, a tap goes there. */
    private fun offerResume(item: MediaItem, showPill: Boolean) {
        val mediaId = item.mediaId
        val name = mediaWindow.names.current(mediaId) ?: return
        val path = ordoPath(name) ?: return
        val offer = lifecycleScope.launch {
            val key = withContext(Dispatchers.IO) {
                runCatching {
                    val attributes = path.readAttributes(BasicFileAttributes::class.java)
                    VideoResumeStore.key(name, attributes.size(), attributes.lastModifiedTime().toMillis())
                }.getOrNull()
            }
            if (mediaWindow.names.current(mediaId) != name) {
                if (player?.currentMediaItem?.mediaId == mediaId) offerResume(item, showPill)
                return@launch
            }
            if (key == null) return@launch
            resumeKeys[mediaId] = key
            if (!showPill || startsAtBeginning()) return@launch
            val resume = VideoPrefs.resume(Settings.VIDEO_RESUME.valueCompat)
            if (Settings.VIDEO_NO_HISTORY.valueCompat || resume == VideoPrefs.Resume.NEVER) return@launch
            val position = withContext(Dispatchers.IO) { resumeStore.read(key) } ?: return@launch
            if (startsAtBeginning()) return@launch
            val player = player ?: return@launch
            if (player.currentMediaItem?.mediaId != mediaId || player.currentPosition >= position) return@launch
            if (resumeDirectly || playlistPlayback || resume == VideoPrefs.Resume.ALWAYS) {
                resumeDirectly = false
                player.seekTo(position)
                return@launch
            }
            binding.resumePill.text = getString(R.string.video_player_resume_format, formatTime(position))
            binding.resumePill.setOnClickListener {
                resumeUndecided = false
                binding.resumePill.isVisible = false
                if (this@VideoPlayerActivity.player?.currentMediaItem?.mediaId == mediaId) {
                    this@VideoPlayerActivity.player?.seekTo(position)
                }
            }
            resumeUndecided = true
            binding.resumePill.isVisible = true
            handler.removeCallbacks(hideResumePill)
            handler.postDelayed(hideResumePill, RESUME_PILL_MS)
        }
        // Nothing to ask after all (kept from the screen before): the place is saved again from here on.
        offer.invokeOnCompletion {
            if (it == null && trackedMediaId == mediaId && !binding.resumePill.isVisible && !controls.isLocked) {
                resumeUndecided = false
            }
        }
    }

    private fun followVideoOrientation(videoSize: VideoSize) {
        if (!isPhone || userOrientation || videoSize.width == 0 || videoSize.height == 0) return
        when (VideoPrefs.orientation(Settings.VIDEO_ORIENTATION.valueCompat)) {
            // "Like the system": the player never asks; the rotate button still can.
            VideoPrefs.Orientation.SYSTEM -> return
            VideoPrefs.Orientation.LANDSCAPE -> {
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                return
            }
            VideoPrefs.Orientation.VIDEO -> {}
        }
        // Like Next Player's "video orientation": wide films turn the phone, tall ones keep it upright.
        requestedOrientation = if (videoSize.width * videoSize.pixelWidthHeightRatio > videoSize.height) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
        }
    }

    /** The ±buttons show and say the jump from the settings: 5, 10 and 30 have their own symbol, 15 the plain one. */
    private fun applyJumpButtons() {
        val seconds = jumpSeconds
        val (back, ahead) = when (seconds) {
            5 -> R.drawable.video_replay_5_icon_24dp to R.drawable.video_forward_5_icon_24dp
            30 -> R.drawable.video_replay_30_icon_24dp to R.drawable.video_forward_30_icon_24dp
            15 -> R.drawable.reset_icon_white_24dp to R.drawable.reset_icon_white_24dp
            else -> R.drawable.video_replay_10_icon_24dp to R.drawable.video_forward_10_icon_24dp
        }
        binding.rewind.setImageResource(back)
        binding.forward.setImageResource(ahead)
        // The plain replay arrow, mirrored, points ahead.
        binding.forward.scaleX = if (seconds == 15) -1f else 1f
        binding.rewind.contentDescription = getString(R.string.video_player_seek_back_n, seconds)
        binding.forward.contentDescription = getString(R.string.video_player_seek_ahead_n, seconds)
    }

    private fun cycleResizeMode() {
        resizeMode = when (resizeMode) {
            AspectRatioFrameLayout.RESIZE_MODE_FIT -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
            AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_FILL
            else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
        }
        binding.playerView.resizeMode = resizeMode
        picture?.resizeModeChanged()
        look?.dock()
        val name = getString(resizeModeName(resizeMode))
        ViewCompat.setStateDescription(binding.resize, name)
        showHint(name, Gravity.CENTER)
    }

    private fun resizeModeName(mode: Int): Int = when (mode) {
        AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> R.string.video_player_resize_fill
        AspectRatioFrameLayout.RESIZE_MODE_FILL -> R.string.video_player_resize_stretch
        else -> R.string.video_player_resize_fit
    }

    /**
     * [sticky]: stays while a finger moves it (a swipe's value), fades after the finger lifts. [level] from 0 to 1 and [icon] of
     * a swipe's value show in the new design's bubble.
     */
    private fun showHint(
        text: String, gravity: Int, sticky: Boolean = false, level: Float? = null, @DrawableRes icon: Int = 0
    ) {
        val hint = binding.hint
        look?.hint(text, level, icon)
        // Speak the final target once. The slider has its own debounced accessibility events.
        hint.accessibilityLiveRegion = if (sticky && seekPro?.isPreviewing == true) View.ACCESSIBILITY_LIVE_REGION_NONE
            else View.ACCESSIBILITY_LIVE_REGION_POLITE
        hint.text = text
        hint.updateLayoutParams<FrameLayout.LayoutParams> {
            // A gesture's value sits in the upper third, below the title bar, clear of the centre buttons.
            if (gravity == GESTURE_PILL) {
                this.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                topMargin = maxOf(binding.resumePill.marginTop, binding.root.height / 6)
            } else {
                this.gravity = gravity
                topMargin = 0
            }
        }
        hint.animate().cancel()
        hint.alpha = 1f
        hint.isVisible = true
        handler.removeCallbacks(hideHint)
        if (sticky) return
        if (Motion.any) {
            hint.animate().alpha(0f).setStartDelay(HINT_MS).setDuration(FADE_MS).withEndAction(hideHint).start()
        } else {
            handler.postDelayed(hideHint, HINT_MS)
        }
    }

    private fun formatSpeed(speed: Float): String =
        getString(R.string.video_player_speed_format, NumberFormat.getInstance().format(speed.toDouble()))

    /**
     * Speeds as equal segments, at most three in a row, never a slider; the pitch stays (Media3's default for
     * setPlaybackSpeed). Above them Ordo Musik's sound track flows at the chosen speed.
     */
    private fun showSpeedSheet() {
        val player = player ?: return
        val speeds = VideoPrefs.SPEEDS
        val sheet = KlangSheet(this, R.drawable.audio_speed_icon_24dp, R.string.video_player_speed_title)
        // Without the reading aid's brief 0.9x: none of the speeds was marked while a fast line showed.
        val current = subtitles?.userSpeed(player.playbackParameters.speed) ?: player.playbackParameters.speed
        sheet.speeds(speeds.toList(), current, { formatSpeed(it) }) { speed ->
            player.setPlaybackSpeed(speed)
            ViewCompat.setStateDescription(binding.speed, formatSpeed(speed))
            sheet.dialog.dismiss()
        }
        sheet.showVideoSheet()
    }

    /**
     * The reason in words. A decoder that cannot start often surfaces only as "Unexpected runtime error" (W90, HEVC
     * 10-bit, 19.11.2026), so the cause chain and the tracks are read too: then the message names the format.
     */
    private fun errorMessage(error: PlaybackException): String {
        val causes = generateSequence<Throwable>(error) { it.cause }.take(10).toList()
        val decoderFailed = error.errorCode in 4000..4999 || causes.any {
            it is MediaCodecRenderer.DecoderInitializationException || it is MediaCodecDecoderException ||
                it is android.media.MediaCodec.CodecException
        }
        if (decoderFailed) {
            val format = player?.currentTracks?.groups
                ?.firstOrNull { it.type == C.TRACK_TYPE_VIDEO }?.mediaTrackGroup?.getFormat(0)
            val mimeType = format?.sampleMimeType
                ?: causes.firstNotNullOfOrNull { (it as? MediaCodecRenderer.DecoderInitializationException)?.mimeType }
            videoCodecName(mimeType, format?.codecs, format?.colorInfo?.lumaBitdepth ?: -1)?.let { (name, tenBit) ->
                val label = if (tenBit) getString(R.string.video_player_ten_bit_format, name) else name
                return getString(R.string.video_player_error_device_format, label)
            }
        }
        return getString(
            when (error.errorCode) {
                PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
                PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE -> R.string.video_player_error_damaged
                // Media3's code ranges: 2xxx input/output, 3xxx parsing, 4xxx decoding.
                in 2000..2999 -> R.string.video_player_error_read
                in 3000..4999 -> R.string.video_player_error_format
                else -> if (decoderFailed) R.string.video_player_error_format else R.string.video_player_error
            }
        )
    }

    /**
     * A sound track this device has no decoder for (AC3 on budget tablets) plays as silence without a word: say so
     * calmly, and when another sound track can play, take that one.
     */
    private fun checkAudioTracks(tracks: Tracks) {
        val player = player ?: return
        val mediaId = player.currentMediaItem?.mediaId ?: return
        // The sound engine switches audio off for a moment to change between Ordo's mix and the system's spatial audio.
        if (C.TRACK_TYPE_AUDIO in player.trackSelectionParameters.disabledTrackTypes) return
        // Per track, not per group: a group counts as supported as soon as any of its tracks is.
        val audio = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
            .flatMap { group -> (0 until group.length).map { group to it } }
        if (audio.isEmpty()) return
        val selected = audio.firstOrNull { (group, index) -> group.isTrackSelected(index) }
        if (selected != null && selected.first.isTrackSupported(selected.second)) return
        val unsupported = selected ?: audio.firstOrNull { (group, index) -> !group.isTrackSupported(index) } ?: return
        val format = unsupported.first.getTrackFormat(unsupported.second)
        val name = audioCodecName(format.sampleMimeType) ?: format.sampleMimeType ?: return
        val playable = audio.firstOrNull { (group, index) -> group.isTrackSupported(index) }
        if (playable != null) {
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                .setOverrideForType(TrackSelectionOverride(playable.first.mediaTrackGroup, playable.second))
                .build()
        }
        if (audioNoticeFor == mediaId) return
        audioNoticeFor = mediaId
        binding.notice.text = getString(
            if (playable != null) {
                R.string.video_player_audio_switched_format
            } else {
                R.string.video_player_audio_unsupported_format
            },
            name
        )
        binding.notice.updateLayoutParams<FrameLayout.LayoutParams> { topMargin = binding.resumePill.marginTop }
        binding.notice.isVisible = true
        handler.removeCallbacks(hideNotice)
        handler.postDelayed(hideNotice, NOTICE_MS)
    }

    /** The picture's one-time notice (the enhancement paused on a slow device), where the sound notices show. */
    private fun showPictureNotice(text: String) {
        binding.notice.text = text
        binding.notice.updateLayoutParams<FrameLayout.LayoutParams> { topMargin = binding.resumePill.marginTop }
        binding.notice.isVisible = true
        handler.removeCallbacks(hideNotice)
        handler.postDelayed(hideNotice, NOTICE_MS)
    }

    internal fun queuePlayer(): Player? = player

    private fun startsAtBeginning(): Boolean = playlistPlayback &&
        (player?.shuffleModeEnabled == true || player?.repeatMode != Player.REPEAT_MODE_OFF)

    private fun applyRepeatMode(mode: VideoRepeatMode) {
        if (playlistPlayback) {
            repeatMode = if (playlistRepeat == Player.REPEAT_MODE_ONE) VideoRepeatMode.ONE else VideoRepeatMode.NEXT
            player?.repeatMode = playlistRepeat
            player?.pauseAtEndOfMediaItems = false
            binding.repeat.setImageResource(if (playlistRepeat == Player.REPEAT_MODE_ONE)
                R.drawable.repeat_one_icon_24dp else R.drawable.repeat_icon_24dp)
            val label = when (playlistRepeat) {
                Player.REPEAT_MODE_ALL -> R.string.audio_player_repeat_all
                Player.REPEAT_MODE_ONE -> R.string.video_player_repeat_one
                else -> R.string.audio_player_repeat_off
            }
            binding.repeat.alpha = if (playlistRepeat == Player.REPEAT_MODE_OFF) INACTIVE_CONTROL_ALPHA else 1f
            ViewCompat.setStateDescription(binding.repeat, getString(label))
            return
        }
        repeatMode = mode
        player?.repeatMode = if (mode == VideoRepeatMode.ONE) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        player?.pauseAtEndOfMediaItems = mode == VideoRepeatMode.STOP
        binding.repeat.setImageResource(
            when (mode) {
                VideoRepeatMode.STOP -> R.drawable.repeat_icon_24dp
                VideoRepeatMode.ONE -> R.drawable.repeat_one_icon_24dp
                VideoRepeatMode.NEXT -> R.drawable.video_autoplay_icon_24dp
            }
        )
        // Off reads as off: the plain repeat symbol, dimmed like the music player's inactive toggles.
        // The new design tells the modes apart by their symbols alone: a grey one among white ones looked broken.
        binding.repeat.alpha = if (mode == VideoRepeatMode.STOP && look == null) INACTIVE_CONTROL_ALPHA else 1f
        ViewCompat.setStateDescription(binding.repeat, getString(repeatModeName(mode)))
    }

    private fun repeatModeName(mode: VideoRepeatMode): Int = when (mode) {
        VideoRepeatMode.STOP -> R.string.video_player_repeat_stop
        VideoRepeatMode.ONE -> R.string.video_player_repeat_one
        VideoRepeatMode.NEXT -> R.string.video_player_repeat_next
    }

    /** The end of a video that does not go on: watch again, or the next one; the centre buttons step aside. */
    private fun showEnd(shown: Boolean) {
        binding.endPanel.isVisible = shown
        binding.endNext.isVisible = shown && player?.hasNextMediaItem() == true
        binding.centerControls.isInvisible = binding.errorPanel.isVisible || shown
        look?.makeRoom(binding.centerControls.isInvisible)
        if (shown) controls.setShown(true)
    }

    /** "Open with another app": every app but this player. Foreign content stays read-only. */
    private fun openWithOtherApp() {
        if (VaultVideos.isVault(player?.currentMediaItem?.mediaId)) return
        player?.pause()
        val path = currentPath()
        if (path == null) {
            val uri = player?.currentMediaItem?.mediaId?.let(Uri::parse) ?: return
            // getType is a query to the app that owns the URI: off the main thread, like title loading.
            lifecycleScope.launch {
                val type = intent.type
                    ?: withContext(Dispatchers.IO) { contentResolver.getType(uri) }
                    ?: "video/*"
                startChooser(Intent(Intent.ACTION_VIEW).setDataAndType(uri, type)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
            }
            return
        }
        lifecycleScope.launch {
            val file = withContext(Dispatchers.IO) { runCatching { path.loadFileItem() }.getOrNull() } ?: return@launch
            startChooser(path.createOpenIntent(file.mimeType))
        }
    }

    private fun startChooser(view: Intent) {
        startActivitySafe(Intent.createChooser(view, null).putExtra(
            Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(ComponentName(this, VideoPlayerActivity::class.java))
        ))
    }

    /**
     * "Delete": the file list's question. The player lets go of the file first; then the next video plays, or the
     * player closes after the last one. A failed delete shows why and leaves the video paused where it was.
     */
    private fun confirmDelete() {
        val mediaId = player?.currentMediaItem?.mediaId
        val path = deletablePath(mediaId) ?: return
        player?.pause()
        confirmDeleteDialog(this, path) { permanently -> deleteCurrent(mediaId, path, permanently) }.show()
    }

    private fun deleteCurrent(mediaId: String?, path: Path, permanently: Boolean) {
        if (mediaId == null) return
        player?.takeIf { it.currentMediaItem?.mediaId == mediaId }?.stop()
        deleteModel.delete(mediaId, path, permanently)
    }

    private fun showDeleteResult(result: ViewerDeleteResult) {
        val player = player ?: return
        deleteModel.consume(result)
        val failure = result.failure
        if (failure != null) {
            failure.printStackTrace()
            if (player.currentMediaItem?.mediaId == result.mediaId) prepareAfterError(player)
            if (result.permanently) {
                Toast.makeText(this, failure.toUserMessage(this), Toast.LENGTH_LONG).show()
            } else if (!isFinishing && !isDestroyed) {
                trashFailedDialog(this, result.path, failure.toUserMessage(this)) {
                    deleteCurrent(result.mediaId, result.path, true)
                }.show()
            }
            return
        }
        val wasCurrent = player.currentMediaItem?.mediaId == result.mediaId
        if (wasCurrent) startTracking(null)
        dropFromQueueRequest(setOf(result.mediaId))
        if (!removeDeletedCurrent(player, result.mediaId)) {
            finish()
        } else if (wasCurrent && !deleteModel.isDeleting(player.currentMediaItem?.mediaId)) {
            prepareAfterError(player)
            player.play()
        }
    }

    /** The file went into the vault: its place is not saved again, and the player goes on as after a delete. */
    private fun letGo(paths: Set<String>, fromPlayer: Boolean) {
        // A subtitle may belong to a film that stays open, even when no queue item matches.
        val removed = PathChanges(paths.associateWith { null })
        subtitles?.follow(removed)
        val mediaIds = mediaWindow.names.matching(paths)
        for (id in resumeKeys.keys.filter { it in mediaIds }) {
            val key = resumeKeys.remove(id) ?: continue
            val name = mediaWindow.names.current(id)?.takeIf { it in paths }
            FilePlaceStore.enqueue { forgetProgress(key, name) }
        }
        mediaWindow.names.follow(openIds(), removed)
        // The deleting player advances its own queue when it receives the result.
        if (fromPlayer) return
        pendingQueue?.let { queue ->
            val left = queue.items.filterNot { it.mediaId in mediaIds }
            if (left.size == queue.items.size) return
            mediaWindow.names.forget(mediaIds)
            dropFromQueueRequest(mediaIds)
            val index = queue.items.take(queue.startIndex).count { it.mediaId !in mediaIds }
            val currentGone = queue.items[queue.startIndex].mediaId in mediaIds
            pendingQueue = if (index in left.indices) LaunchQueue(left, index, if (currentGone) 0L else queue.positionMs) else null
            if (pendingQueue == null) finish()
            return
        }
        castSession?.forget(mediaIds)
        val player = player ?: return
        if ((0 until player.mediaItemCount).none { player.getMediaItemAt(it).mediaId in mediaIds }) return
        val currentRemoved = player.currentMediaItem?.mediaId in mediaIds
        if (currentRemoved) {
            seekPro?.hidePreview()
            binding.playerView.findViewById<View>(androidx.media3.ui.R.id.exo_shutter)?.visibility = View.VISIBLE
        }
        val close = currentRemoved && !player.hasNextMediaItem()
        if (close) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            binding.root.visibility = View.INVISIBLE
            player.stop()
        }
        dropFromQueueRequest(mediaIds)
        for (index in player.mediaItemCount - 1 downTo 0) {
            if (player.getMediaItemAt(index).mediaId in mediaIds) player.removeMediaItem(index)
        }
        // The transition reads the next film's choice before this batch reaches the preferences.
        if (currentRemoved) subtitles?.follow(removed)
        if (close || player.mediaItemCount == 0) finish()
    }

    /** Keeps the token's queue in line with the live playlist so a recreate does not bring a deleted film back. */
    private fun dropFromQueueRequest(mediaIds: Set<String>) {
        AudioQueueRequests.update(intent.getStringExtra(EXTRA_QUEUE_TOKEN)) { request ->
            AudioQueueRequests.Request(
                request.paths.filter { it.toUri().toString() !in mediaIds },
                request.startIndex,
                request.uris.filter { it !in mediaIds }, request.playlist, request.shuffle
            )
        }
    }

    /**
     * "Video info": what plays (from the player's tracks, any source), plus size, folder and recording date for Ordo's
     * own paths. The raw file properties stay one tap further ("All file details").
     */
    private fun showFileInfo() {
        val player = player ?: return
        val path = currentPath()
        val name = player.currentMediaItem?.mediaMetadata?.displayTitle?.toString()
        val info = VideoInfo.fromTracks(
            binding.toolbar.title?.toString().orEmpty(), name, currentDuration(), player.currentTracks,
            getString(R.string.video_info_not_playable)
        ).let { it.copy(subtitles = it.subtitles + subtitles?.infoRows().orEmpty()) }
        lifecycleScope.launch {
            val withFile = if (path == null) info else withContext(Dispatchers.IO) {
                runCatching {
                    val attributes = path.readAttributes(BasicFileAttributes::class.java)
                    info.copy(
                        size = attributes.size(), folder = path.parent?.toString(),
                        recordedMs = if (path.isLinuxPath) VideoInfo.recordedAt(path.toString())
                        else attributes.lastModifiedTime().toMillis()
                    )
                }.getOrDefault(info)
            }
            if (isFinishing || supportFragmentManager.isStateSaved) return@launch
            showVideoInfo(withFile, path, onSignalPath = picture?.let { it::showSignalPath })
        }
    }

    private fun openIds() = player?.let { player ->
        (0 until player.mediaItemCount).asSequence().map { player.getMediaItemAt(it).mediaId }
    } ?: pendingQueue?.items.orEmpty().asSequence().map { it.mediaId }

    companion object {
        // A file job with no open screens need not wait for the UI thread.
        private val openPlayers = java.util.concurrent.CopyOnWriteArraySet<VideoPlayerActivity>()

        internal fun follow(changes: PathChanges) {
            for (screen in openPlayers) {
                screen.mediaWindow.names.follow(screen.openIds(), changes)
                screen.subtitles?.follow(changes)
            }
        }

        /** Takes the film with this path URI, which went into the vault, out of every open player. */
        fun forget(pathUris: Set<String>, fromPlayer: Boolean = false) {
            if (openPlayers.isEmpty()) return
            MediaWindow.dispatchAndWait { openPlayers.forEach { it.letGo(pathUris, fromPlayer) } }
        }

        private const val EXTRA_QUEUE_TOKEN = "me.zhanghai.android.files.viewer.video.extra.QUEUE_TOKEN"
        private const val EXTRA_RESUME = "me.zhanghai.android.files.viewer.video.extra.RESUME"
        private const val STATE_MEDIA_ID = "mediaId"
        private const val STATE_INDEX = "index"
        private const val STATE_POSITION = "position"
        private const val STATE_PLAY_WHEN_READY = "playWhenReady"
        private const val STATE_SPEED = "speed"
        private const val STATE_SLEEP = "sleepTimer"
        private const val STATE_RESIZE_MODE = "resizeMode"
        private const val STATE_USER_ORIENTATION = "userOrientation"
        private const val STATE_RESUME_UNDECIDED = "resumeUndecided"

        /**
         * Index for a recreated player: the media id from the instance state wins over [savedIndex], which can still
         * belong to a shortened live playlist while the token lists every original file.
         */
        internal fun resolveSavedIndex(mediaIds: List<String>, savedIndex: Int, savedMediaId: String?): Int {
            if (mediaIds.isEmpty()) return 0
            val byId = savedMediaId?.let { id -> mediaIds.indexOfFirst { it == id } }?.takeIf { it >= 0 }
            return (byId ?: savedIndex).coerceIn(mediaIds.indices)
        }
        private const val SESSION_ID = "video"
        private const val SEEK_MAX = 1_000
        private const val PROGRESS_UPDATE_INTERVAL_MS = 1_000L
        // The place is written every 5 s while the film plays (and when it stops or changes).
        private const val SAVE_EVERY_TICKS = 5
        private const val RESUME_PILL_MS = 5_000L
        private const val RESUME_DECLINED_MS = 60_000L
        private const val HINT_MS = 700L
        private const val FADE_MS = 200L
        private const val DISABLED_CONTROL_ALPHA = 0.38f
        private const val GESTURE_TAG = "OrdoVideoGesture"
        private const val DECODER_TAG = "OrdoVideoDecoder"
        // Not a real gravity: showHint's marker for "a gesture's value, upper third".
        private const val GESTURE_PILL = -1
        private const val SETTINGS_NAME = "video_settings"
        private const val KEY_BRIGHTNESS = "brightness"
        private const val NOTICE_MS = 6_000L
        private const val INACTIVE_CONTROL_ALPHA = 0.70f

        /** Tresor videos as `ordo-vault:` URIs ([VaultVideos]); same token as [putExtras]. */
        fun putVaultExtras(intent: Intent, uris: List<String>, position: Int) {
            intent.putExtra(
                EXTRA_QUEUE_TOKEN,
                AudioQueueRequests.register(AudioQueueRequests.Request(emptyList(), position, uris))
            )
        }

        /** The folder's videos stay in this process; the intent only carries the token to take them over. */
        fun putExtras(
            intent: Intent, paths: List<Path>, position: Int, resume: Boolean = false,
            playlist: Boolean = false, shuffle: Boolean = false
        ) {
            intent.putExtra(
                EXTRA_QUEUE_TOKEN, AudioQueueRequests.register(AudioQueueRequests.Request(paths, position, playlist = playlist, shuffle = shuffle))
            )
            // Only seeks within the file the token names; a forged extra alone opens nothing.
            if (resume) intent.putExtra(EXTRA_RESUME, true)
        }
    }
}

/** The name the owning app gives a content:// item (a query to it: never on the main thread). */
private fun contentTitle(mediaId: String): String? =
    AudioPlaybackService.mediaItem(mediaId).mediaMetadata.displayTitle?.toString()

/**
 * Looks [ids] up one by one on the IO threads, from [first] on and then the ones before it, and hands each known name
 * to [publish] at once. Cancelling (the screen is gone) stops before the next lookup.
 * shortcut: a lookup already running finishes (a provider query cannot be interrupted), then nothing follows.
 */
internal suspend fun loadTitles(
    ids: List<String>,
    first: Int,
    lookup: (String) -> String?,
    publish: (String, String) -> Unit
) {
    val start = first.coerceIn(0, ids.size)
    for (id in (ids.drop(start) + ids.take(start)).distinct()) {
        val title = withContext(Dispatchers.IO) { lookup(id) }
        if (!title.isNullOrEmpty()) publish(id, title)
    }
}
