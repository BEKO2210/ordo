/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.home.tour

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TourFlowTest {
    @Test
    fun theStepsComeInOrderAndBackAgain() {
        val flow = TourFlow(asksAccess = true)
        val seen = mutableListOf(flow.step)
        while (flow.next()) seen += flow.step
        assertEquals(listOf(TourStep.WELCOME, TourStep.LOOK, TourStep.STAGE, TourStep.ACCESS, TourStep.READY), seen)
        assertEquals("the end stays where it is", TourStep.READY, flow.step)

        repeat(4) { assertTrue(flow.back()) }
        assertEquals(TourStep.WELCOME, flow.step)
        assertFalse(flow.back())
    }

    @Test
    fun skippingStopsOnceAtAMissingAccess() {
        for (start in 0..2) {
            val flow = TourFlow(asksAccess = true, start = start)
            assertTrue(flow.skip(hasAccess = false))
            assertEquals(TourStep.ACCESS, flow.step)
            assertFalse("the second skip goes into the app", flow.skip(hasAccess = false))
        }
        assertFalse(TourFlow(asksAccess = true).skip(hasAccess = true))
    }

    @Test
    fun aTourFromTheSettingsDoesNotAskForAnAccessThatIsThere() {
        val flow = TourFlow(asksAccess = false)
        assertEquals(TourStep.entries - TourStep.ACCESS, flow.steps)
        assertFalse(flow.skip(hasAccess = true))
        // Taken away meanwhile: there is still no such step, the home screen asks.
        assertFalse(flow.skip(hasAccess = false))
    }

    @Test
    fun aStoredStepOutsideTheTourIsHarmless() {
        assertEquals(TourStep.READY, TourFlow(asksAccess = true, start = 99).step)
        assertEquals(TourStep.WELCOME, TourFlow(asksAccess = true, start = -1).step)
    }

    @Test
    fun aSpringStartsAtRestAndArrives() {
        assertEquals(0f, springAt(-1f), 0f)
        assertEquals(0f, springAt(0f), 0f)
        assertEquals(1f, springAt(3f), 0.001f)
        assertTrue("it swings a little over", (1..100).any { springAt(it / 50f) > 1.03f })
    }
}
