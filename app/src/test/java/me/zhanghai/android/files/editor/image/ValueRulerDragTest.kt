/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image

import org.junit.Assert.assertEquals
import org.junit.Test

class ValueRulerDragTest {
    @Test
    fun aDragLandsOnEveryFifthStep() {
        assertEquals(0f, dragValue(origin = 0f, steps = 2f, step = 1f), 1e-6f)
        assertEquals(5f, dragValue(origin = 0f, steps = 3f, step = 1f), 1e-6f)
        assertEquals(10f, dragValue(origin = 0f, steps = 9f, step = 1f), 1e-6f)
        assertEquals(-5f, dragValue(origin = 0f, steps = -4f, step = 1f), 1e-6f)
    }

    @Test
    fun aValueSetByMinusOrPlusSnapsToTheNearestFive() {
        // +3 from the buttons, then a short drag: 5, not 4 or 6.
        assertEquals(5f, dragValue(origin = 3f, steps = 1f, step = 1f), 1e-6f)
    }

    @Test
    fun fineStepsSnapToTheirOwnFives() {
        // Exposure steps 0.1 EV: a drag lands on 0.5 EV marks.
        assertEquals(0.5f, dragValue(origin = 0f, steps = 4f, step = .1f), 1e-5f)
    }
}
