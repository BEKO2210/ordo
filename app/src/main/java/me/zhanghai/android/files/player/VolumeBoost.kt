/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.player

import kotlin.reflect.KMutableProperty0
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.util.valueCompat

/**
 * One per player. The device's own speaker keeps its level for good, as some are simply too quiet (#630); any other
 * output starts at 100 % again. The audio thread reads a single immutable snapshot per buffer. It can start the next
 * stream before the UI hears about the transition.
 */
internal class VolumeBoost(
    private val acknowledged: MutableSet<String> = headphoneOutputs,
    private val speakerLevel: KMutableProperty0<Int> = Companion::storedSpeakerLevel
) {
    enum class Path { NONE, PCM, PASSTHROUGH, USB, OFFLOAD, CAST }

    data class State(
        val path: Path = Path.NONE,
        val percent: Int = NORMAL,
        val following: Boolean = false,
        val stream: Long = 0
    )

    @Volatile var state = State()
        private set
    @Volatile var onChanged: (() -> Unit)? = null
    var checkRoute: (() -> Unit)? = null

    private var local = Path.NONE
    private var casting = false
    private var routeIds = emptyList<Int>()
    private var headphones: String? = null

    /** Only the device's own speaker plays, so its level is remembered. */
    @Volatile var onSpeaker = false
        private set

    /** Whether a swipe may go beyond 100 %: always on the speaker, elsewhere only after a deliberate step in Sound. */
    val canSwipe: Boolean get() = state.path == Path.PCM && (onSpeaker || state.percent > NORMAL)

    // Only the main thread asks for or acknowledges a headphone warning.
    val needsWarning: Boolean get() = headphones?.let { it !in acknowledged } == true

    private fun publish(next: State) {
        if (state == next) return
        state = next
        onChanged?.invoke()
    }

    private fun start(path: Path) = publish(State(
        path,
        if (path == Path.PCM && onSpeaker) speakerLevel.get().coerceIn(NORMAL, MAX) / STEP * STEP else NORMAL,
        stream = state.stream + 1
    ))

    @Synchronized fun path(value: Path) {
        local = value
        if (!casting && state.path != value) start(value)
    }

    @Synchronized fun cast(active: Boolean) {
        if (active == casting) return
        casting = active
        start(if (active) Path.CAST else local)
    }

    @Synchronized fun route(ids: List<Int>, headphoneKey: String?, speaker: Boolean = false) {
        if (ids == routeIds && headphones == headphoneKey && onSpeaker == speaker) return
        routeIds = ids
        onSpeaker = speaker
        headphones = headphoneKey
        reset()
    }

    @Synchronized fun reset() = start(state.path)

    @Synchronized fun nextItem() {
        if (state.following) publish(state.copy(stream = state.stream + 1)) else reset()
    }

    @Synchronized fun follow(on: Boolean) {
        if (state.percent > NORMAL) publish(state.copy(following = on))
    }

    @Synchronized fun confirm(warning: State) {
        if (state !== warning || state.path != Path.PCM || state.percent != NORMAL) return
        acknowledged.add(headphones ?: return)
        step(1)
    }

    @Synchronized fun step(direction: Int) = set(state.percent + direction.coerceIn(-1, 1) * STEP)

    /** A manual return to 100 % glides down. A change of stream or route resets immediately. */
    @Synchronized fun resetLevel() = set(NORMAL)

    @Synchronized fun swipe(percent: Int) {
        if (canSwipe) set(percent)
    }

    private fun set(value: Int) {
        if (state.path != Path.PCM || (value > NORMAL && needsWarning)) return
        val percent = value.coerceIn(NORMAL, MAX) / STEP * STEP
        publish(state.copy(percent = percent, following = percent > NORMAL && state.following))
        if (onSpeaker && speakerLevel.get() != percent) speakerLevel.set(percent)
    }

    companion object {
        const val NORMAL = 100
        const val STEP = 10
        const val MAX = 200
        // Both players share only the acknowledgement, and only for this process.
        private val headphoneOutputs = mutableSetOf<String>()
        private var storedSpeakerLevel: Int
            get() = Settings.SPEAKER_BOOST.valueCompat
            set(value) = Settings.SPEAKER_BOOST.putValue(value)
    }
}
