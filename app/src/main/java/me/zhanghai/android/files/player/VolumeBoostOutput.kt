/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.player

import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import me.zhanghai.android.files.player.headphones.HeadphoneOutput
import me.zhanghai.android.files.viewer.video.sound.VideoDeviceDelay

/** Reuse the headphone route and the A/V delay's per-device key. Only the speaker's level is written to disk. */
internal class VolumeBoostOutput(
    private val manager: AudioManager,
    private val handler: Handler,
    private val boost: VolumeBoost,
    private val changed: (VolumeBoost) -> Unit
) {
    // Switching between already connected outputs doesn't always add or remove a device.
    private val watch = object : Runnable {
        override fun run() {
            if (boost.state.percent <= VolumeBoost.NORMAL) return
            refresh()
            handler.postDelayed(this, 500)
        }
    }

    private val update = Runnable {
        handler.removeCallbacks(watch)
        if (boost.state.percent > VolumeBoost.NORMAL) handler.post(watch)
        changed(boost)
    }

    init {
        boost.checkRoute = ::refresh
        boost.onChanged = { handler.post(update) }
        refresh()
    }

    fun refresh() {
        // On older Android versions a route cannot be queried. Reset on any change of the
        // connected outputs then, including USB and HDMI. Don't miss a second, mirrored headset.
        val devices = HeadphoneOutput.routedDevices(manager)?.takeIf { it.isNotEmpty() }
            ?: manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList()
        val phones = devices.firstOrNull(HeadphoneOutput::isHeadphones)
        boost.route(
            devices.map { it.id }.sorted(), phones?.let(VideoDeviceDelay::key),
            speaker = devices.isNotEmpty() && devices.all { it.type in OWN_SPEAKER }
        )
    }

    fun release() {
        boost.onChanged = null
        boost.checkRoute = null
        handler.removeCallbacks(watch)
        handler.removeCallbacks(update)
        boost.path(VolumeBoost.Path.NONE)
    }

    private companion object {
        // Without a route, Android lists the earpiece and the phone line next to the speaker. 24: TYPE_BUILTIN_SPEAKER_SAFE.
        val OWN_SPEAKER = setOf(
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, 24, AudioDeviceInfo.TYPE_BUILTIN_EARPIECE, AudioDeviceInfo.TYPE_TELEPHONY
        )
    }
}
