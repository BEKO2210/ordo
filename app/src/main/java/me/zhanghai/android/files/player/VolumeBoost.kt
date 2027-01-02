/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.player

import android.media.AudioTrack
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
        val stream: Long = 0,
        val routed: Boolean = false
    ) {
        // Keep the choice visible in Sound while a replacement AudioTrack finds its output.
        val outputPercent: Int get() = if (routed) percent else NORMAL
    }

    @Volatile var state = State()
        private set
    @Volatile var onChanged: (() -> Unit)? = null
    @Volatile var onTrack: ((AudioTrack, Boolean) -> Unit)? = null
    var checkRoute: (() -> Unit)? = null

    private var local = Path.NONE
    private var casting = false
    private var routeIds = emptyList<Int>()
    val hasRoute: Boolean get() = state.routed
    private var headphones: String? = null

    /** Only the device's own speaker plays, so its level is remembered. */
    @Volatile var onSpeaker = false
        private set

    /** Whether a swipe may go beyond 100 %: always on the speaker, elsewhere only after a deliberate step in Sound. */
    val canSwipe: Boolean get() = canSwipeFrom(state)
    private fun canSwipeFrom(start: State) =
        start.routed && start.path == Path.PCM && (onSpeaker || start.percent > NORMAL)

    // Only the main thread asks for or acknowledges a headphone warning.
    val needsWarning: Boolean get() = headphones?.let { it !in acknowledged } == true

    private fun publish(next: State) {
        if (state == next) return
        state = next
        onChanged?.invoke()
    }

    private fun start(path: Path, routed: Boolean = hasRoute) = publish(State(
        path,
        if (path == Path.PCM && onSpeaker) speakerLevel.get().coerceIn(NORMAL, MAX) / STEP * STEP else NORMAL,
        stream = state.stream + 1, routed = routed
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

    @Synchronized fun awaitRoute() = publish(state.copy(routed = false, stream = state.stream + 1))

    @Synchronized fun route(ids: List<Int>, headphoneKey: String?, speaker: Boolean = false) {
        val routed = ids.isNotEmpty()
        if (ids == routeIds && headphones == headphoneKey && onSpeaker == speaker) {
            if (routed && !hasRoute) publish(state.copy(routed = true, stream = state.stream + 1))
            return
        }
        routeIds = ids
        onSpeaker = routed && speaker && headphoneKey == null
        headphones = headphoneKey.takeIf { routed }
        start(state.path, routed)
    }

    @Synchronized fun invalidateRoute() {
        // Even two unresolved routes must not share a swipe.
        if (routeIds.isNotEmpty()) route(emptyList(), null) else reset()
    }

    @Synchronized fun reset() = start(state.path)

    @Synchronized fun speakerLevelChanged(level: Int) {
        // A reduction in the other player also ends any swipe that started at the higher level.
        if (onSpeaker && state.path == Path.PCM && level < state.percent) reset()
    }

    @Synchronized fun nextItem() {
        if (state.following) publish(state.copy(stream = state.stream + 1)) else reset()
    }

    @Synchronized fun follow(on: Boolean) {
        if (state.percent > NORMAL) publish(state.copy(following = on))
    }

    @Synchronized fun confirm(warning: State) {
        if (!hasRoute || state !== warning || state.path != Path.PCM || state.percent != NORMAL) return
        acknowledged.add(headphones ?: return)
        step(1)
    }

    @Synchronized fun step(direction: Int) = set(state.percent + direction.coerceIn(-1, 1) * STEP)

    /** A manual return to 100 % glides down. A change of stream or route resets immediately. */
    @Synchronized fun resetLevel() = set(NORMAL)

    @Synchronized fun swipe(percent: Int, start: State = state) {
        if (state.stream == start.stream && canSwipeFrom(start)) set(percent)
    }

    private fun set(value: Int) {
        if (!hasRoute || state.path != Path.PCM || (value > NORMAL && needsWarning)) return
        val percent = value.coerceIn(NORMAL, MAX) / STEP * STEP
        publish(state.copy(percent = percent, following = percent > NORMAL && state.following))
        if (onSpeaker && speakerLevel.get() != percent) speakerLevel.set(percent)
    }

    companion object {
        const val NORMAL = 100
        const val STEP = 10
        const val MAX = 200
        // Headphone consent lasts only for this process.
        private val headphoneOutputs = mutableSetOf<String>()
        private var storedSpeakerLevel: Int
            get() = Settings.SPEAKER_BOOST.valueCompat
            set(value) = Settings.SPEAKER_BOOST.putValue(value)
    }
}
