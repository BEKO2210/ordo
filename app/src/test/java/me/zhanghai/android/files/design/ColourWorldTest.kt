/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.design

import android.graphics.Color
import androidx.core.graphics.ColorUtils
import me.zhanghai.android.files.theme.custom.ComboCatalogue
import me.zhanghai.android.files.theme.custom.Oklch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Whatever number somebody draws, it must look good: 1,000 from the whole catalogue. */
@RunWith(RobolectricTestRunner::class)
class ColourWorldTest {
    private val worlds = (1..ComboCatalogue.SIZE step 1000).map { checkNotNull(ColourWorld.of(it)) } +
        ColourWorld.PICKS.map { checkNotNull(ColourWorld.of(it)) }

    private fun forEveryTone(check: (String, KindTone) -> Unit) {
        for (world in worlds) for (step in 0 until ColourWorld.STEPS) check("#${world.id} tone $step", world.tone(step))
    }

    @Test
    fun whiteIsReadableOnEveryTone() = forEveryTone { name, tone ->
        val contrast = ColorUtils.calculateContrast(Color.WHITE, tone.at(ColourWorld.TEXT_AT))
        assertTrue("$name: $contrast", contrast >= 4.5)
        assertEquals(name, Color.WHITE, onTile(tone.at(0.5f)))
    }

    @Test
    fun noToneIsMud() = forEveryTone { name, tone ->
        for (color in listOf(tone.light, tone.deep)) {
            val (l, c, h) = Oklch.of(color).let { Triple(it.l, it.c, it.h) }
            assertTrue("$name: olive or mustard, hue $h", h <= 62 || h >= 138)
            assertTrue("$name: dull, chroma $c of ${Oklch.maxChroma(l, h)}", c >= Oklch.maxChroma(l, h) * 0.7)
        }
    }

    @Test
    fun theTonesDifferFromEndToEnd() {
        for (world in worlds) {
            val turn = Math.abs(Oklch.of(world.tone(0).deep).h - Oklch.of(world.tone(4).deep).h)
            assertTrue("#${world.id}: $turn", minOf(turn, 360 - turn) >= 40)
        }
    }

    @Test
    fun aNumberOutsideTheCatalogueIsNoWorld() {
        for (id in listOf(-1, 0, ComboCatalogue.SIZE + 1)) assertNull(ColourWorld.of(id))
    }
}
