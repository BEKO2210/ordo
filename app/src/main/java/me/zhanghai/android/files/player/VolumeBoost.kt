/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.player

/**
 * One per player, deliberately outside the stored sound settings. The audio thread reads a single
 * immutable snapshot per buffer. It can start the next stream before the UI hears about the transition.
 */
internal class VolumeBoost(private val acknowledged: MutableSet<String> = headphoneOutputs) {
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

    // Only the main thread asks for or acknowledges a headphone warning.
    val needsWarning: Boolean get() = headphones?.let { it !in acknowledged } == true

    private fun publish(next: State) {
        if (state == next) return
        state = next
        onChanged?.invoke()
    }

    @Synchronized fun path(value: Path) {
        local = value
        if (!casting && state.path != value) publish(State(value, stream = state.stream + 1))
    }

    @Synchronized fun cast(active: Boolean) {
        if (active == casting) return
        casting = active
        publish(State(if (active) Path.CAST else local, stream = state.stream + 1))
    }

    @Synchronized fun route(ids: List<Int>, headphoneKey: String?) {
        if (ids == routeIds && headphones == headphoneKey) return
        routeIds = ids
        headphones = headphoneKey
        reset()
    }

    @Synchronized fun reset() = publish(State(state.path, stream = state.stream + 1))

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
        if (state.percent > NORMAL) set(percent)
    }

    private fun set(value: Int) {
        if (state.path != Path.PCM || (value > NORMAL && needsWarning)) return
        val percent = value.coerceIn(NORMAL, MAX) / STEP * STEP
        publish(state.copy(percent = percent, following = percent > NORMAL && state.following))
    }

    companion object {
        const val NORMAL = 100
        const val STEP = 10
        const val MAX = 200
        // Both players share only the acknowledgement, and only for this process.
        private val headphoneOutputs = mutableSetOf<String>()
    }
}
