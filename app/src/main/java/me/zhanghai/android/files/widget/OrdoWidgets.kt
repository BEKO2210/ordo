/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.SizeF
import android.view.KeyEvent
import android.view.View
import android.widget.RemoteViews
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import java.net.URI
import java.util.concurrent.Executors
import java8.nio.file.Paths
import me.zhanghai.android.files.R
import me.zhanghai.android.files.filelist.OpenFileActivity
import me.zhanghai.android.files.player.AudioPlaybackService
import me.zhanghai.android.files.player.LongFormPositionStore
import me.zhanghai.android.files.player.OrdoMediaButtonReceiver
import me.zhanghai.android.files.player.PlaybackStateStore
import me.zhanghai.android.files.player.pathUriExists
import me.zhanghai.android.files.player.restorableState
import me.zhanghai.android.files.util.extraPath
import me.zhanghai.android.files.viewer.audio.AudioPlayerActivity
import me.zhanghai.android.files.viewer.audio.MusicLauncherActivity

/** What the playback service holds right now, handed to the widgets from its Player.Listener. */
data class NowPlaying(
    val mediaId: String,
    val title: CharSequence?,
    val artist: CharSequence?,
    val artwork: ByteArray?,
    /** The play button shows (paused, ended or idle), as Media3's Util.shouldShowPlayButton says. */
    val showPlay: Boolean,
    val hasNext: Boolean,
    val positionMs: Long,
    val durationMs: Long
)

/**
 * The music and the audiobook widget. Everything that reads files, tags or preferences runs on one worker thread;
 * the playback service only hands over what plays ([onPlayback]), the widgets' own receivers ask for a refresh.
 * The buttons send media keys the way Media3's notification does, so they need no connection to the session.
 */
object OrdoWidgets {
    private val worker = Executors.newSingleThreadExecutor()
    @Volatile private var nowPlaying: NowPlaying? = null

    /** From the playback service: what plays now, or null when the service ends. */
    fun onPlayback(context: Context, now: NowPlaying?) {
        nowPlaying = now
        val appContext = context.applicationContext
        worker.execute {
            updateMusic(appContext)
            updateAudiobook(appContext)
        }
    }

    internal fun refresh(context: Context, provider: Class<out AppWidgetProvider>, done: () -> Unit) {
        val appContext = context.applicationContext
        worker.execute {
            try {
                if (provider == MusicWidgetProvider::class.java) updateMusic(appContext) else updateAudiobook(appContext)
            } finally {
                done()
            }
        }
    }

    private fun ids(context: Context, provider: Class<*>): IntArray =
        AppWidgetManager.getInstance(context).getAppWidgetIds(ComponentName(context, provider))

    // Music

    internal class MusicState(
        val title: CharSequence,
        val artist: CharSequence,
        val mediaId: String?,
        val artwork: ByteArray?,
        /** null: nothing to play, the widget only opens Ordo Music. */
        val showPlay: Boolean?,
        val live: Boolean,
        val hasNext: Boolean,
        val positionMs: Long,
        val durationMs: Long
    )

    private fun musicState(context: Context): MusicState {
        nowPlaying?.let {
            return MusicState(
                it.title?.takeIf(CharSequence::isNotBlank) ?: context.getString(R.string.audio_player_unknown_title),
                it.artist?.takeIf(CharSequence::isNotBlank) ?: context.getString(R.string.audio_player_unknown_artist),
                it.mediaId, it.artwork, it.showPlay, true, it.hasNext, it.positionMs, it.durationMs
            )
        }
        // No service: the queue Ordo saved, which the play key restores (OrdoMediaButtonReceiver).
        val saved = PlaybackStateStore(context).read()?.let { restorableState(it, ::pathUriExists) }
        val mediaId = saved?.paths?.get(saved.currentIndex)
            ?: return MusicState(
                context.getString(R.string.widget_music_nothing_playing),
                context.getString(R.string.widget_music_open), null, null, null, false, false, 0L, 0L
            )
        val tags = WidgetArt.tags(mediaId)
        return MusicState(
            tags?.title ?: fileName(mediaId),
            tags?.artist ?: context.getString(R.string.audio_player_unknown_artist),
            mediaId, tags?.picture, true, false, false, saved.positionMs, 0L
        )
    }

    private fun updateMusic(context: Context) {
        val ids = ids(context, MusicWidgetProvider::class.java)
        if (ids.isEmpty()) return
        val state = musicState(context)
        val cover = state.mediaId?.let { WidgetArt.cover(context, it, state.artwork) }
        val manager = AppWidgetManager.getInstance(context)
        val build = { size: WidgetSize -> musicViews(context, size, state, cover) }
        for (id in ids) manager.updateAppWidget(id, sized(manager, id, MUSIC_SIZES, build))
    }

    internal fun musicViews(
        context: Context, size: WidgetSize, state: MusicState, cover: android.graphics.Bitmap?
    ): RemoteViews {
        val empty = state.showPlay == null
        val layout = when (size) {
            WidgetSize.SMALL -> R.layout.widget_music_small
            WidgetSize.ROW -> R.layout.widget_music_row
            WidgetSize.SQUARE -> R.layout.widget_music_square
            WidgetSize.TALL -> R.layout.widget_music_tall
            WidgetSize.WIDE -> R.layout.widget_music_wide
            WidgetSize.BIG -> R.layout.widget_music_big
        }
        return RemoteViews(context.packageName, layout).apply {
            setTextViewText(R.id.widget_title, state.title)
            setTextViewText(R.id.widget_subtitle, state.artist)
            bindCover(cover, R.drawable.audio_icon_white_24dp)
            val open = if (empty) {
                Intent(context, MusicLauncherActivity::class.java)
            } else {
                AudioPlayerActivity.createResumeIntent(context)
            }
            setOnClickPendingIntent(android.R.id.background, activity(context, REQUEST_OPEN_MUSIC, open))
            bindPlayButton(context, state.showPlay, state.live)
            if (empty) bindOpenButton(context, activity(context, REQUEST_OPEN_MUSIC, open))
            if (!empty && size != WidgetSize.SMALL && size != WidgetSize.SQUARE) {
                // Previous restarts the song too, so it stays usable on the first song of the queue.
                bindSkip(context, R.id.widget_previous, KeyEvent.KEYCODE_MEDIA_PREVIOUS, state.live)
                bindSkip(context, R.id.widget_next, KeyEvent.KEYCODE_MEDIA_NEXT, state.live && state.hasNext)
            }
            if (size == WidgetSize.TALL || size == WidgetSize.WIDE || size == WidgetSize.BIG) {
                // The widget only redraws on play, pause and track changes: a moving position would freeze.
                bindProgress(state.positionMs, state.durationMs, empty || state.showPlay == false)
            }
        }
    }

    private fun RemoteViews.bindSkip(context: Context, viewId: Int, keyCode: Int, enabled: Boolean) {
        setViewVisibility(viewId, View.VISIBLE)
        setFloat(viewId, "setAlpha", if (enabled) 1f else 0.38f)
        setBoolean(viewId, "setEnabled", enabled)
        if (enabled) setOnClickPendingIntent(viewId, serviceKey(context, keyCode, false))
    }

    /** Play or pause; [showPlay] null hides the button. Without a running service the play key resumes the queue. */
    private fun RemoteViews.bindPlayButton(context: Context, showPlay: Boolean?, live: Boolean) {
        if (showPlay == null) {
            setViewVisibility(R.id.widget_action, View.GONE)
            return
        }
        setViewVisibility(R.id.widget_action, View.VISIBLE)
        setImageViewResource(R.id.widget_play_icon, if (showPlay) R.drawable.play_icon_24dp else R.drawable.pause_icon_24dp)
        setContentDescription(
            R.id.widget_action,
            context.getString(if (showPlay) R.string.audio_player_play else R.string.audio_player_pause)
        )
        val intent = when {
            !live -> receiverPlay(context)
            showPlay -> serviceKey(context, KeyEvent.KEYCODE_MEDIA_PLAY, true)
            else -> serviceKey(context, KeyEvent.KEYCODE_MEDIA_PAUSE, false)
        }
        setOnClickPendingIntent(R.id.widget_action, intent)
    }

    /** Nothing to play: the round button stays as the card's call to action and opens Ordo Music. */
    private fun RemoteViews.bindOpenButton(context: Context, open: PendingIntent) {
        setViewVisibility(R.id.widget_action, View.VISIBLE)
        setImageViewResource(R.id.widget_play_icon, R.drawable.audio_icon_white_24dp)
        setContentDescription(R.id.widget_action, context.getString(R.string.widget_music_open))
        setOnClickPendingIntent(R.id.widget_action, open)
    }

    // Audiobooks and podcasts

    private fun updateAudiobook(context: Context) {
        val ids = ids(context, AudiobookWidgetProvider::class.java)
        if (ids.isEmpty()) return
        val entry = pickResume(LongFormPositionStore(context).read(), ::pathUriExists)
        val now = nowPlaying
        val live = now != null && entry != null && now.mediaId == entry.pathUri
        val tags = entry?.let { WidgetArt.tags(it.pathUri) }
        val cover = entry?.let { WidgetArt.cover(context, it.pathUri, tags?.picture) }
        val positionMs = if (live) now!!.positionMs else entry?.positionMs ?: 0L
        val durationMs = (if (live) now!!.durationMs else 0L).takeIf { it > 0L } ?: entry?.durationMs ?: 0L
        val manager = AppWidgetManager.getInstance(context)
        val build = build@{ size: WidgetSize ->
            val layout = when (size) {
                WidgetSize.SMALL -> R.layout.widget_music_small
                WidgetSize.ROW -> R.layout.widget_music_row
                WidgetSize.SQUARE -> R.layout.widget_music_square
                WidgetSize.TALL -> R.layout.widget_music_tall
                WidgetSize.WIDE -> R.layout.widget_music_wide
                WidgetSize.BIG -> R.layout.widget_music_big
            }
            RemoteViews(context.packageName, layout).apply {
                bindCover(cover, R.drawable.podcast_icon_white_24dp)
                if (entry == null) {
                    setTextViewText(R.id.widget_title, context.getString(R.string.widget_audiobook_empty))
                    setTextViewText(R.id.widget_subtitle, context.getString(R.string.widget_audiobook_empty_hint))
                    if (size == WidgetSize.TALL || size == WidgetSize.WIDE || size == WidgetSize.BIG) {
                        setViewVisibility(R.id.widget_progress, View.GONE)
                        setViewVisibility(R.id.widget_time, View.GONE)
                    }
                    val openMusic = activity(context, REQUEST_OPEN_MUSIC, Intent(context, MusicLauncherActivity::class.java))
                    setOnClickPendingIntent(android.R.id.background, openMusic)
                    bindOpenButton(context, openMusic)
                    return@apply
                }
                // A book's name is its album; a single file or episode has only its own title.
                setTextViewText(R.id.widget_title, tags?.album ?: tags?.title ?: fileName(entry.pathUri))
                setTextViewText(
                    R.id.widget_subtitle,
                    (if (tags?.album != null) tags.title else null) ?: tags?.artist ?: fileName(entry.pathUri)
                )
                if (size == WidgetSize.TALL || size == WidgetSize.WIDE || size == WidgetSize.BIG) {
                    bindProgress(positionMs, durationMs, live && !now!!.showPlay)
                }
                setViewVisibility(R.id.widget_action, View.VISIBLE)
                val open = if (live) {
                    activity(context, REQUEST_OPEN_MUSIC, AudioPlayerActivity.createResumeIntent(context))
                } else {
                    // The file list's way to open a file: the player then continues it at its stored position.
                    val path = Paths.get(URI.create(entry.pathUri))
                    activity(context, REQUEST_CONTINUE, Intent(context, OpenFileActivity::class.java)
                        .apply { extraPath = path })
                }
                setOnClickPendingIntent(android.R.id.background, open)
                if (size != WidgetSize.SMALL && size != WidgetSize.SQUARE) {
                    // Long-form playback uses the service's existing media-key contract.
                    bindSkip(context, R.id.widget_previous, KeyEvent.KEYCODE_MEDIA_PREVIOUS, live)
                    bindSkip(context, R.id.widget_next, KeyEvent.KEYCODE_MEDIA_NEXT, live && now!!.hasNext)
                }
                if (live && !now!!.showPlay) {
                    setImageViewResource(R.id.widget_play_icon, R.drawable.pause_icon_24dp)
                    setContentDescription(R.id.widget_action, context.getString(R.string.audio_player_pause))
                    setOnClickPendingIntent(R.id.widget_action, serviceKey(context, KeyEvent.KEYCODE_MEDIA_PAUSE, false))
                } else {
                    setImageViewResource(R.id.widget_play_icon, R.drawable.play_icon_24dp)
                    setContentDescription(R.id.widget_action, context.getString(R.string.widget_audiobook_continue))
                    setOnClickPendingIntent(
                        R.id.widget_action,
                        if (live) serviceKey(context, KeyEvent.KEYCODE_MEDIA_PLAY, true) else open
                    )
                }
            }
        }
        for (id in ids) manager.updateAppWidget(id, sized(manager, id, AUDIOBOOK_SIZES, build))
    }

    // Shared

    /** Every art well layers a real cover over the designed fallback tile. */
    private fun RemoteViews.bindCover(cover: android.graphics.Bitmap?, symbol: Int) {
        if (cover != null) {
            setImageViewBitmap(R.id.widget_cover, cover)
            setViewVisibility(R.id.widget_cover, View.VISIBLE)
            setViewVisibility(R.id.widget_cover_placeholder, View.GONE)
        } else {
            setImageViewResource(R.id.widget_cover_placeholder, symbol)
            setViewVisibility(R.id.widget_cover, View.GONE)
            setViewVisibility(R.id.widget_cover_placeholder, View.VISIBLE)
        }
    }

    private fun RemoteViews.bindProgress(positionMs: Long, durationMs: Long, hidden: Boolean) {
        val permille = progressPermille(positionMs, durationMs)
        val visible = !hidden && permille >= 0
        setViewVisibility(R.id.widget_progress, if (visible) View.VISIBLE else View.GONE)
        setProgressBar(R.id.widget_progress, 1_000, permille.coerceAtLeast(0), false)
        setContentDescription(R.id.widget_progress, positionText(positionMs, durationMs))
        setViewVisibility(R.id.widget_time, if (hidden) View.GONE else View.VISIBLE)
        if (!hidden) setTextViewText(R.id.widget_time, positionText(positionMs, durationMs))
    }

    /** One layout per size class; Android 12+ switches between them itself as the widget is resized. */
    internal fun sized(
        manager: AppWidgetManager,
        id: Int,
        sizes: List<SizeKey>,
        build: (WidgetSize) -> RemoteViews
    ): RemoteViews =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            RemoteViews(sizes.associate { SizeF(it.widthDp, it.heightDp) to build(it.size) })
        } else {
            // Portrait size, as the launcher reports it; the same choice Android 12+ makes from the map.
            val options = manager.getAppWidgetOptions(id)
            build(
                pickSize(
                    sizes, options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH).toFloat(),
                    options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT).toFloat()
                )
            )
        }

    internal fun activity(context: Context, requestCode: Int, intent: Intent): PendingIntent =
        PendingIntent.getActivity(
            context, requestCode, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

    /**
     * A media key straight to the running service, as Media3's DefaultActionFactory does for the notification: play
     * may have to bring the service to the foreground, the other keys reach it while it runs.
     */
    // Media3's unstable classes are only named here as intent targets.
    @OptIn(UnstableApi::class)
    private fun serviceKey(context: Context, keyCode: Int, foreground: Boolean): PendingIntent {
        val intent = Intent(Intent.ACTION_MEDIA_BUTTON)
            .setComponent(ComponentName(context, AudioPlaybackService::class.java))
            .putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        return if (foreground && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            PendingIntent.getForegroundService(context, keyCode, intent, flags)
        } else {
            PendingIntent.getService(context, keyCode, intent, flags)
        }
    }

    /** Play with no service: Ordo's media button receiver starts it only when a saved queue is left to resume. */
    @OptIn(UnstableApi::class)
    private fun receiverPlay(context: Context): PendingIntent =
        PendingIntent.getBroadcast(
            context, KeyEvent.KEYCODE_MEDIA_PLAY,
            Intent(Intent.ACTION_MEDIA_BUTTON).setClass(context, OrdoMediaButtonReceiver::class.java)
                .putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY)),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

    private fun fileName(mediaId: String): String =
        runCatching { Paths.get(URI.create(mediaId)).fileName?.toString() }.getOrNull()?.substringBeforeLast('.')
            ?: mediaId.substringAfterLast('/')

    private const val REQUEST_OPEN_MUSIC = 1
    private const val REQUEST_CONTINUE = 2

}

class MusicWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val result = goAsync()
        OrdoWidgets.refresh(context, MusicWidgetProvider::class.java) { result.finish() }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context, manager: AppWidgetManager, id: Int, newOptions: android.os.Bundle
    ) = onUpdate(context, manager, intArrayOf(id))
}

class AudiobookWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val result = goAsync()
        OrdoWidgets.refresh(context, AudiobookWidgetProvider::class.java) { result.finish() }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context, manager: AppWidgetManager, id: Int, newOptions: android.os.Bundle
    ) = onUpdate(context, manager, intArrayOf(id))
}
