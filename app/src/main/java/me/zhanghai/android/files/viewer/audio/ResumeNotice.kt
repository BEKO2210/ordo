/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.audio

import android.content.Context
import android.os.Bundle
import android.view.View
import androidx.core.os.bundleOf
import androidx.media3.session.MediaController
import com.google.android.material.snackbar.Snackbar
import me.zhanghai.android.files.R
import me.zhanghai.android.files.player.AudioPlayerCommands
import me.zhanghai.android.files.player.LongFormPositionStore

/**
 * "Continues at 1:23:45" with "From the beginning", when the service has just continued an audiobook or a podcast at
 * its stored position. Each notice shows once, on [view] (above [anchor] when that is given), and only while [active]:
 * snackbars are shown one at a time app-wide, so a screen in the background would replace the one in front.
 */
internal class ResumeNotice(
    private val context: Context,
    private val view: () -> View,
    private val anchor: () -> View? = { null },
    private val active: () -> Boolean = { true }
) {
    private var lastShownMs = 0L
    private var snackbar: Snackbar? = null

    fun show(controller: MediaController, extras: Bundle) {
        val at = extras.getLong(AudioPlayerCommands.EXTRA_RESUMED_AT)
        val mediaId = resumedMediaId(extras, controller.currentMediaItem?.mediaId) ?: return
        if (!active()) return
        if (!LongFormPositionStore.shouldAnnounce(
                mediaId, controller.currentMediaItem?.mediaId, at, lastShownMs, System.currentTimeMillis()
            )) return
        lastShownMs = at
        val position = extras.getLong(AudioPlayerCommands.EXTRA_RESUMED_POSITION_MS)
        snackbar?.dismiss()
        snackbar = Snackbar.make(
            view(), context.getString(R.string.music_resume_notice, LongFormPositionStore.clock(position)),
            NOTICE_MS
        ).setAction(R.string.music_resume_from_start) {
            controller.sendCustomCommand(
                AudioPlayerCommands.RESTART_FROM_BEGINNING, bundleOf(AudioPlayerCommands.EXTRA_MEDIA_ID to mediaId)
            )
        }.apply { anchor()?.let { anchorView = it } }
        snackbar?.show()
    }

    fun dismiss() {
        snackbar?.dismiss()
        snackbar = null
    }
}

/**
 * The track the extras announce as continued, when it is the one that plays ([currentMediaId]). The extras name it
 * only by a key, because other apps read them too; a key for another track is about one that is gone already.
 */
internal fun resumedMediaId(extras: Bundle, currentMediaId: String?): String? {
    val key = extras.getString(AudioPlayerCommands.EXTRA_RESUMED_KEY) ?: return null
    return currentMediaId?.takeIf { AudioPlayerCommands.resumeKey(it) == key }
}

// Longer than LENGTH_LONG: the action is read before it is tapped.
private const val NOTICE_MS = 6_000
