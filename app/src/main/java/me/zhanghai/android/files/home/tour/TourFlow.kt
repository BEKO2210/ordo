/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.home.tour

/** The steps of the first start, one idea each. */
enum class TourStep { WELCOME, LOOK, STAGE, ACCESS, READY }

/**
 * Where the tour goes. [asksAccess] is false when the tour is opened again from the settings and Ordo already has its access:
 * there is nothing left to ask then.
 */
class TourFlow(val asksAccess: Boolean, start: Int = 0) {
    val steps: List<TourStep> = TourStep.entries.filter { it != TourStep.ACCESS || asksAccess }

    var index: Int = start.coerceIn(steps.indices)
        private set

    val step: TourStep
        get() = steps[index]

    /** False at the end: the tour is over. */
    fun next(): Boolean = move(index + 1)

    /** False on the first step: there is nothing before it. */
    fun back(): Boolean = move(index - 1)

    /** To the one step that must not be missed, once; false when the tour is over instead. */
    fun skip(hasAccess: Boolean): Boolean {
        val access = steps.indexOf(TourStep.ACCESS)
        return !hasAccess && index < access && move(access)
    }

    private fun move(to: Int): Boolean {
        if (to !in steps.indices) return false
        index = to
        return true
    }
}
