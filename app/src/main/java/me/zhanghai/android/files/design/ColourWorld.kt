/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.design

import android.util.LruCache
import kotlin.math.abs
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.theme.custom.ComboCatalogue
import me.zhanghai.android.files.theme.custom.Oklch
import me.zhanghai.android.files.util.valueCompat

/**
 * The colours of the new design made from one pair of Combo Studio's catalogue: five tones that flow over the home
 * tiles along the diagonal, and the accent. Every number looks good by construction: lightness and chroma are set
 * here, white text is readable on each tone, and the hues never pass through olive and mustard, which turn to mud in
 * deep tones.
 */
class ColourWorld private constructor(val id: Int) {
    private val tones: List<KindTone>

    /** What the theme's accent is made from: the tone in the middle. The pair's own colour can be a yellow or a near
     *  black, which would turn folders brown and buttons grey. */
    val accent: Int
        get() = tones[STEPS / 2].light

    init {
        val pair = ComboCatalogue.pair(id)
        val a = Oklch.of(pair.a)
        val b = Oklch.of(pair.b)
        val (vivid, other) = if (a.c >= b.c) a to b else b to a
        val chroma = (vivid.c / maxOf(0.001, Oklch.maxChroma(vivid.l, vivid.h))).coerceIn(0.84, 1.0)
        // The circle of hues without its muddy part, laid out straight.
        val start = (if (vivid.h < 105) vivid.h + 360 else vivid.h).coerceIn(FIRST_HUE, LAST_HUE)
        val turn = (other.h - vivid.h + 540) % 360 - 180
        val length = when (pair.style) {
            ComboCatalogue.Style.COMPLEMENT, ComboCatalogue.Style.SPLIT -> (abs(turn) * 0.8).coerceIn(85.0, 125.0)
            ComboCatalogue.Style.TONAL -> 50.0
            else -> 68.0
        }
        val wanted = if (turn < 0) -length else length
        val sweep = if (start + wanted in FIRST_HUE..LAST_HUE) wanted else -wanted
        tones = List(STEPS) { tone((start + sweep * it / (STEPS - 1)) % 360, chroma) }
    }

    /** One of the [STEPS] tones, 0 to 4 from the first home tile to the last. */
    fun tone(step: Int): KindTone = tones[step]

    private fun tone(hue: Double, chroma: Double): KindTone {
        fun colour(l: Double) = Oklch(l, Oklch.maxChroma(l, hue) * chroma * 0.95, hue).toColor()
        var deep = 0.45
        while (true) {
            val tone = KindTone(colour(deep + 0.25), colour(deep))
            if (deep < 0.2 || ComboCatalogue.contrast(0xFFFFFFFF.toInt(), tone.at(TEXT_AT)) >= 4.5) return tone
            deep -= 0.01
        }
    }

    companion object {
        const val STEPS = 5

        /** Where white text starts on a tile, from its top. */
        const val TEXT_AT = 0.55f

        private const val FIRST_HUE = 145.0
        private const val LAST_HUE = 403.0

        /** Some that show the range; the first ones of the sheet. */
        val PICKS = listOf(5000, 888888, 555, 60000, 123456, 246810, 1989)

        // Enough for the covers of a music library on screen (TitleCoverDrawable).
        private val cache = LruCache<Int, ColourWorld>(64)

        /** Null for a number outside of the catalogue. */
        fun of(id: Int): ColourWorld? {
            if (id !in 1..ComboCatalogue.SIZE) return null
            return cache[id] ?: ColourWorld(id).also { cache.put(id, it) }
        }

        /** The chosen world, or null for Ordo's own colours and in the classic design. */
        val current: ColourWorld?
            get() = if (Settings.isNewDesign) of(Settings.COLOUR_WORLD.valueCompat) else null
    }
}
