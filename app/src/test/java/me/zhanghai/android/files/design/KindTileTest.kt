/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.design

import android.graphics.Color
import androidx.core.graphics.ColorUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
class KindTileTest {
    @Test
    fun whiteIsReadableOnEveryKindByDay() = assertWhiteOnEveryKind()

    @Test
    @Config(qualifiers = "night")
    fun whiteIsReadableOnEveryKindByNight() = assertWhiteOnEveryKind()

    private fun assertWhiteOnEveryKind() {
        val context = RuntimeEnvironment.getApplication()
        for (kind in Kind.entries) {
            val name = kind.name
            val tone = kind.tone(context, world = null)
            assertEquals(name, Color.WHITE, onTile(tone.at(0.5f)))
            // The name on a home tile stands just below its middle.
            val contrast = ColorUtils.calculateContrast(Color.WHITE, tone.at(0.55f))
            assertTrue("$name: $contrast", contrast >= 4.5)
        }
    }
}
