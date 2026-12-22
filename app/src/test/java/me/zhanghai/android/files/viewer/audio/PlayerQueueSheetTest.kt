/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.audio

import android.app.Activity
import androidx.recyclerview.widget.RecyclerView
import me.zhanghai.android.files.testing.useRobolectricApplication
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@LooperMode(LooperMode.Mode.PAUSED)
class PlayerQueueSheetTest {
    @Test
    fun queueRefreshIsPostedUntilAfterTheCurrentLayoutCallback() {
        useRobolectricApplication()
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val recyclerView = RecyclerView(activity)
        activity.setContentView(recyclerView)
        var refreshed = false

        postQueueRefresh(recyclerView) { refreshed = true }

        assertFalse(refreshed)
        shadowOf(activity.mainLooper).idle()
        assertTrue(refreshed)
    }
}
