/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.video.background

import android.os.Handler
import android.os.Looper
import androidx.media3.common.Player
import io.mockk.mockk
import io.mockk.verify
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class VideoSleepTimerTest {
    /** While casting the phone's player is paused already: only the TV is heard. */
    @Test
    fun theTvStopsToo() {
        val player = mockk<Player>(relaxed = true)
        var tvPauses = 0
        val timer = VideoSleepTimer(player, Handler(Looper.getMainLooper()), {}, { tvPauses++ })
        timer.set(1, false)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(50))
        assertEquals(0, tvPauses)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(15))
        assertEquals(1, tvPauses)
        verify(exactly = 1) { player.pause() }
        assertFalse(timer.isActive)
    }
}
