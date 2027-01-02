/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.player

import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioRouting
import android.media.AudioTrack
import android.os.Build
import android.os.Handler
import androidx.lifecycle.Observer
import me.zhanghai.android.files.player.headphones.HeadphoneOutput
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.viewer.video.sound.VideoDeviceDelay

/** Reuse the headphone route and the A/V delay's per-device key. Only the speaker's level is written to disk. */
internal class VolumeBoostOutput(
    private val manager: AudioManager,
    private val handler: Handler,
    private val boost: VolumeBoost,
    private val changed: (VolumeBoost) -> Unit
) : AudioRouting.OnRoutingChangedListener {
    @Volatile private var track: AudioTrack? = null
    private var notified = false
    private val speakerLevel = Observer<Int> { boost.speakerLevelChanged(it) }

    // The first route may become readable without a callback, even after a pause.
    private val watchNeeded get() = !boost.hasRoute || boost.state.percent > VolumeBoost.NORMAL
    private val watch = object : Runnable {
        override fun run() {
            if (track == null) return
            refresh()
            if (watchNeeded) handler.postDelayed(this, 500)
        }
    }

    private val update = Runnable {
        handler.removeCallbacks(watch)
        if (watchNeeded) handler.post(watch)
        changed(boost)
    }

    init {
        boost.onTrack = ::onTrack
        boost.checkRoute = ::refresh
        boost.onChanged = { handler.post(update) }
        Settings.SPEAKER_BOOST.observeForever(speakerLevel)
    }

    // Media3 creates and releases tracks on the playback thread.
    @Synchronized private fun onTrack(audio: AudioTrack, attached: Boolean) {
        if (boost.onTrack == null || (!attached && audio !== track)) return
        track?.removeOnRoutingChangedListener(this)
        track = audio.takeIf { attached }
        notified = false
        boost.awaitRoute()
        if (attached) audio.addOnRoutingChangedListener(this, handler)
    }

    @Synchronized override fun onRoutingChanged(router: AudioRouting) {
        if (router !== track) return
        // The first notification can be the new track's initial route, even if a poll already read it: refresh()
        // still ends the gain on another output. Later ones end it immediately.
        if (notified) boost.invalidateRoute()
        notified = true
        refresh()
    }

    @Synchronized fun refresh() {
        val current = track ?: return
        val devices = runCatching { routedDevices(current) }.getOrNull()
            ?.takeIf { list -> list.none { it.type == AudioDeviceInfo.TYPE_UNKNOWN } }.orEmpty()
        if (devices.isEmpty()) {
            if (boost.hasRoute) boost.awaitRoute()
            return
        }
        val phones = devices.firstOrNull(HeadphoneOutput::isHeadphones)
        boost.route(
            devices.map { it.id }.sorted(), phones?.let(VideoDeviceDelay::key),
            speaker = devices.all { it.type in OWN_SPEAKER }
        )
    }

    private fun routedDevices(audio: AudioTrack): List<AudioDeviceInfo> {
        if (Build.VERSION.SDK_INT >= 36) return audio.routedDevices
        val device = audio.routedDevice ?: return emptyList()
        // Before API 36 only the media route can reveal a second, mirrored headset.
        val media = HeadphoneOutput.routedDevices(manager)
        if (media.isNullOrEmpty()) return listOf(device)
        return if (media.any { it.id == device.id && it.type == device.type }) media else emptyList()
    }

    @Synchronized fun release() {
        Settings.SPEAKER_BOOST.removeObserver(speakerLevel)
        track?.removeOnRoutingChangedListener(this)
        track = null
        boost.onTrack = null
        boost.onChanged = null
        boost.checkRoute = null
        handler.removeCallbacks(watch)
        handler.removeCallbacks(update)
        boost.route(emptyList(), null)
        boost.path(VolumeBoost.Path.NONE)
    }

    private companion object {
        // 24 is TYPE_BUILTIN_SPEAKER_SAFE.
        val OWN_SPEAKER = setOf(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, 24)
    }
}
