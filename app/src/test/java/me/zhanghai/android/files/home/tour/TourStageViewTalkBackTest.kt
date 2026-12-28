/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.home.tour

import android.view.accessibility.AccessibilityManager
import androidx.test.core.app.ApplicationProvider
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.testing.useRobolectricApplication
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class TourStageViewTalkBackTest {
    @Before
    fun setUp() {
        useRobolectricApplication()
        Settings.MOTION.putValue("full")
    }

    @Test
    fun talkBackStopsTheSceneClockAtTheEnd() {
        val stage = TourStageView(ApplicationProvider.getApplicationContext())
        shadowOf(
            ApplicationProvider.getApplicationContext().getSystemService(AccessibilityManager::class.java)
        ).setTouchExplorationEnabled(true)
        stage.show(0, byHand = true)
        repeat(50) { stage.tick(200) }
        val seconds = TourStageView::class.java.getDeclaredField("seconds").apply { isAccessible = true }.getFloat(stage)
        assertEquals(TourStageView.SCENE_LENGTH, seconds, 0.01f)
    }
}