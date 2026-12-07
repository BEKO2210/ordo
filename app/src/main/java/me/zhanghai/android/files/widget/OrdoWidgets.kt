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

    private class MusicState(
        val title: CharSequence,
        val artist: CharSequence,
        val mediaId: String?,
        val artwork: ByteArray?,
        /** null: nothing to play, the widget only opens Ordo Music. */
        val showPlay: Boolean?,
        val live: Boolean,
        val hasNext: Boolean
    )

    private fun musicState(context: Context): MusicState {
        nowPlaying?.let {
            return MusicState(
                it.title?.takeIf(CharSequence::isNotBlank) ?: context.getString(R.string.audio_player_unknown_title),
                it.artist?.takeIf(CharSequence::isNotBlank) ?: context.getString(R.string.audio_player_unknown_artist),
                it.mediaId, it.artwork, it.showPlay, true, it.hasNext
            )
        }
        // No service: the queue Ordo saved, which the play key restores (OrdoMediaButtonReceiver).
        val saved = PlaybackStateStore(context).read()?.let { restorableState(it, ::pathUriExists) }
        val mediaId = saved?.paths?.get(saved.currentIndex)
            ?: return MusicState(
                context.getString(R.string.widget_music_nothing_playing),
                context.getString(R.string.widget_music_open), null, null, null, false, false
            )
        val tags = WidgetArt.tags(mediaId)
        return MusicState(
            tags?.title ?: fileName(mediaId),
            tags?.artist ?: context.getString(R.string.audio_player_unknown_artist),
            mediaId, tags?.picture, true, false, false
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

    private fun musicViews(
        context: Context, size: WidgetSize, state: MusicState, cover: android.graphics.Bitmap?
    ): RemoteViews {
        val empty = state.showPlay == null
        if (empty && size == WidgetSize.WIDE) return emptyViews(context, R.drawable.widget_cover_music, state.title, null)
        val layout = when (size) {
            WidgetSize.SMALL -> R.layout.widget_music_small
            WidgetSize.ROW -> R.layout.widget_music_row
            WidgetSize.LARGE -> R.layout.widget_music_large
            WidgetSize.WIDE -> R.layout.widget_music_wide
        }
        return RemoteViews(context.packageName, layout).apply {
            setTextViewText(R.id.widget_title, state.title)
            setTextViewText(R.id.widget_subtitle, state.artist)
            bindCover(cover, size == WidgetSize.WIDE, R.drawable.audio_icon_white_24dp, R.drawable.widget_cover_music)
            val open = if (empty) {
                Intent(context, MusicLauncherActivity::class.java)
            } else {
                AudioPlayerActivity.createResumeIntent(context)
            }
            setOnClickPendingIntent(android.R.id.background, activity(context, REQUEST_OPEN_MUSIC, open))
            // Nothing to control: the tall card centres its text instead of keeping an empty button row.
            if (size == WidgetSize.LARGE) setViewVisibility(R.id.widget_controls, if (empty) View.GONE else View.VISIBLE)
            bindPlayButton(context, state.showPlay, state.live)
            if (size != WidgetSize.SMALL) {
                // Previous restarts the song too, so it stays usable on the first song of the queue.
                bindSkip(context, R.id.widget_previous, KeyEvent.KEYCODE_MEDIA_PREVIOUS, state.live)
                bindSkip(context, R.id.widget_next, KeyEvent.KEYCODE_MEDIA_NEXT, state.live && state.hasNext)
            }
        }
    }

    private fun RemoteViews.bindSkip(context: Context, viewId: Int, keyCode: Int, enabled: Boolean) {
        setViewVisibility(viewId, if (enabled) View.VISIBLE else View.INVISIBLE)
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
            if (entry == null && size == WidgetSize.WIDE) {
                return@build emptyViews(
                    context, R.drawable.widget_cover_podcast, context.getString(R.string.widget_audiobook_empty),
                    context.getString(R.string.widget_audiobook_empty_hint)
                )
            }
            val layout = when (size) {
                WidgetSize.WIDE -> R.layout.widget_audiobook_wide
                WidgetSize.LARGE -> R.layout.widget_audiobook_large
                else -> R.layout.widget_audiobook_small
            }
            RemoteViews(context.packageName, layout).apply {
                bindCover(cover, size == WidgetSize.WIDE, R.drawable.podcast_icon_white_24dp, R.drawable.widget_cover_podcast)
                if (size == WidgetSize.LARGE) {
                    setViewVisibility(R.id.widget_controls, if (entry == null) View.GONE else View.VISIBLE)
                }
                if (entry == null) {
                    setTextViewText(R.id.widget_title, context.getString(R.string.widget_audiobook_empty))
                    setTextViewText(R.id.widget_subtitle, context.getString(R.string.widget_audiobook_empty_hint))
                    setViewVisibility(R.id.widget_progress, View.GONE)
                    setViewVisibility(R.id.widget_time, View.GONE)
                    setViewVisibility(R.id.widget_action, View.GONE)
                    setOnClickPendingIntent(
                        android.R.id.background,
                        activity(context, REQUEST_OPEN_MUSIC, Intent(context, MusicLauncherActivity::class.java))
                    )
                    return@apply
                }
                // A book's name is its album; a single file or episode has only its own title.
                setTextViewText(R.id.widget_title, tags?.album ?: tags?.title ?: fileName(entry.pathUri))
                setTextViewText(
                    R.id.widget_subtitle,
                    (if (tags?.album != null) tags.title else null) ?: tags?.artist ?: fileName(entry.pathUri)
                )
                val permille = progressPermille(positionMs, durationMs)
                setViewVisibility(R.id.widget_progress, if (permille < 0) View.GONE else View.VISIBLE)
                setProgressBar(R.id.widget_progress, 1_000, permille.coerceAtLeast(0), false)
                setViewVisibility(R.id.widget_time, View.VISIBLE)
                setTextViewText(R.id.widget_time, positionText(positionMs, durationMs))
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
                if (live && !now!!.showPlay) {
                    setImageViewResource(R.id.widget_play_icon, R.drawable.pause_icon_24dp)
                    setContentDescription(R.id.widget_action, context.getString(R.string.audio_player_pause))
                    setTextViewText(R.id.widget_action_label, context.getString(R.string.audio_player_pause))
                    setOnClickPendingIntent(R.id.widget_action, serviceKey(context, KeyEvent.KEYCODE_MEDIA_PAUSE, false))
                } else {
                    setImageViewResource(R.id.widget_play_icon, R.drawable.play_icon_24dp)
                    setContentDescription(R.id.widget_action, context.getString(R.string.widget_audiobook_continue))
                    setTextViewText(R.id.widget_action_label, context.getString(R.string.widget_audiobook_continue))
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

    /** The wide and tall card with nothing to show: a large symbol, the state and a button that opens Ordo Music. */
    private fun emptyViews(context: Context, symbol: Int, title: CharSequence, subtitle: CharSequence?): RemoteViews =
        RemoteViews(context.packageName, R.layout.widget_music_empty).apply {
            setImageViewResource(R.id.widget_cover, symbol)
            setTextViewText(R.id.widget_title, title)
            setViewVisibility(R.id.widget_subtitle, if (subtitle == null) View.GONE else View.VISIBLE)
            subtitle?.let { setTextViewText(R.id.widget_subtitle, it) }
            val open = activity(context, REQUEST_OPEN_MUSIC, Intent(context, MusicLauncherActivity::class.java))
            setOnClickPendingIntent(android.R.id.background, open)
            setOnClickPendingIntent(R.id.widget_action, open)
        }

    /** [square]: the wide layouts' one image view, sized by the widget's height; else a cover over a symbol. */
    private fun RemoteViews.bindCover(cover: android.graphics.Bitmap?, square: Boolean, symbol: Int, squareSymbol: Int) {
        if (square) {
            if (cover != null) setImageViewBitmap(R.id.widget_cover, cover)
            else setImageViewResource(R.id.widget_cover, squareSymbol)
            return
        }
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
