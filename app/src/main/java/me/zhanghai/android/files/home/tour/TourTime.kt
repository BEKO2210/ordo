/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.home.tour

import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

// The drawn scenes are functions of the time: no state per piece, the same picture for the same second.

/** The way of a spring from 0 to 1, [seconds] after it was let go; ordoSpring's stiffness, a little livelier. */
internal fun springAt(seconds: Float, damping: Float = 0.62f, speed: Float = 12.6f): Float {
    if (seconds <= 0f) return 0f
    val bent = sqrt(1 - damping * damping)
    val swing = speed * bent * seconds
    return 1 - exp(-damping * speed * seconds) * (cos(swing) + damping / bent * sin(swing))
}

/** How much of the [length] seconds that start at [from] has passed, 0 to 1. */
internal fun phase(seconds: Float, from: Float, length: Float): Float = ((seconds - from) / length).coerceIn(0f, 1f)

/** [phase] with a soft start and end. */
internal fun softPhase(seconds: Float, from: Float, length: Float): Float =
    phase(seconds, from, length).let { it * it * (3 - 2 * it) }

internal fun mix(from: Float, to: Float, share: Float): Float = from + (to - from) * share

internal fun Int.withAlpha(share: Float): Int = (this and 0x00FFFFFF) or ((255 * share.coerceIn(0f, 1f)).toInt() shl 24)
