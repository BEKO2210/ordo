/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.theme.custom

import kotlin.math.abs

/**
 * Combo Studio's catalogue of two-colour pairs (https://combo.it-handwerk-stuttgart.de, CC0): a number from 1 to
 * [SIZE] always gives the same pair as on that page, computed here without the network. Each pair passed the same
 * gate there and here: WCAG 3:1 and APCA Lc 60 both ways, then the best looking of 14 candidates.
 * ComboCatalogueTest compares 400 numbers with the original.
 */
object ComboCatalogue {
    const val SIZE = 1_000_000

    enum class Style { NEON, TONAL, NEUTRAL, COMPLEMENT, SPLIT }

    class Pair(val a: Int, val b: Int, val style: Style)

    fun pair(id: Int): Pair {
        val random = Random((id * -0x61c8864f) xor 0x5bd1e995)
        repeat(20) {
            val candidates = List(14) {
                val style = random.pick(Style.entries)
                val seed = seedColor(random)
                val a = seed.toColor()
                val b = partner(seed, style, random).toColor()
                if (random.next() < 0.5) Pair(a, b, style) else Pair(b, a, style)
            }
            best(candidates, random)?.let { return it }
        }
        return Pair(0xFF21F1A8.toInt(), 0xFF171717.toInt(), Style.NEON)
    }

    /** mulberry32 */
    private class Random(private var state: Int) {
        fun next(): Double {
            state += 0x6d2b79f5
            var x = (state xor (state ushr 15)) * (1 or state)
            x = (x + (x xor (x ushr 7)) * (61 or x)) xor x
            return (x xor (x ushr 14)).toUInt().toDouble() / 4294967296.0
        }

        fun between(low: Double, high: Double): Double = low + (high - low) * next()

        fun <T> pick(values: List<T>): T = values[(next() * values.size).toInt()]
    }

    private fun hue(h: Double) = (h % 360 + 360) % 360

    private fun seedColor(random: Random): Oklch {
        val h = random.between(0.0, 360.0)
        val kind = random.next()
        val (l, relative) = when {
            kind < 0.35 -> random.between(0.78, 0.93) to random.between(0.8, 1.0)
            kind < 0.6 -> random.between(0.55, 0.7) to random.between(0.85, 1.0)
            kind < 0.85 -> random.between(0.22, 0.4) to random.between(0.45, 0.9)
            else -> random.between(0.86, 0.95) to random.between(0.3, 0.55)
        }
        return Oklch(l, Oklch.maxChroma(l, h) * relative, h)
    }

    private fun partner(x: Oklch, style: Style, random: Random): Oklch {
        val light = x.l >= 0.6
        return when (style) {
            Style.NEON -> {
                val l = if (light) random.between(0.13, 0.22) else random.between(0.88, 0.97)
                val h = hue(x.h + random.between(-6.0, 6.0))
                val c = if (light) random.between(0.003, 0.02) else Oklch.maxChroma(l, h) * random.between(0.85, 1.0)
                Oklch(l, c, h)
            }
            Style.NEUTRAL -> {
                val l = if (light) random.between(0.15, 0.24) else random.between(0.95, 0.99)
                val c = random.between(0.004, 0.022)
                Oklch(l, c, hue(x.h + random.between(-10.0, 10.0)))
            }
            Style.TONAL -> {
                val l = if (light) random.between(0.2, 0.34) else random.between(0.82, 0.94)
                val h = hue(x.h + random.between(-12.0, 12.0))
                Oklch(l, Oklch.maxChroma(l, h) * random.between(0.5, 0.95), h)
            }
            Style.COMPLEMENT, Style.SPLIT -> {
                val turn = if (style == Style.COMPLEMENT) {
                    180 + random.between(-15.0, 15.0)
                } else {
                    random.pick(listOf(-1, 1)) * random.between(120.0, 150.0)
                }
                val h = hue(x.h + turn)
                val l = if (light) random.between(0.17, 0.32) else random.between(0.8, 0.93)
                val relative = if (light) random.between(0.25, 0.7) else random.between(0.75, 1.0)
                Oklch(l, Oklch.maxChroma(l, h) * relative, h)
            }
        }
    }

    private fun best(candidates: List<Pair>, random: Random): Pair? {
        val good = candidates.filter { passes(it.a, it.b) }.map { it to score(it.a, it.b) }.sortedByDescending { it.second }
        if (good.isEmpty()) return null
        return good[(random.next() * minOf(3, good.size)).toInt()].first
    }

    internal fun passes(a: Int, b: Int): Boolean =
        contrast(a, b) >= 3 && abs(apca(a, b)) >= 60 && abs(apca(b, a)) >= 60

    private fun score(a: Int, b: Int): Double {
        val x = Oklch.of(a)
        val y = Oklch.of(b)
        val lc = minOf(abs(apca(a, b)), abs(apca(b, a)))
        var score = ((lc - 60) / 20).coerceIn(0.0, 1.0) * 0.5
        val vivid = if (x.c >= y.c) x else y
        val most = Oklch.maxChroma(vivid.l, vivid.h)
        if (most > 0) score += vivid.c / most * 0.9 + minOf(vivid.c, 0.25) * 3
        for (color in listOf(x, y)) {
            val relative = color.c / maxOf(0.001, Oklch.maxChroma(color.l, color.h))
            // Half-hearted chroma at medium lightness looks dirty.
            if (color.l > 0.38 && color.l < 0.68 && relative > 0.12 && relative < 0.45) score -= 0.6
        }
        for (color in listOf(x, y)) {
            // Olive and mustard
            if (color.h > 85 && color.h < 125 && color.l > 0.35 && color.l < 0.62 && color.c > 0.05) score -= 0.4
        }
        return score
    }

    /** WCAG 2 */
    internal fun contrast(a: Int, b: Int): Double {
        val x = luminance(a)
        val y = luminance(b)
        return (maxOf(x, y) + 0.05) / (minOf(x, y) + 0.05)
    }

    private fun luminance(color: Int): Double =
        0.2126 * Oklch.linear((color shr 16 and 255) / 255.0) + 0.7152 * Oklch.linear((color shr 8 and 255) / 255.0) +
            0.0722 * Oklch.linear((color and 255) / 255.0)

    /** APCA 0.0.98G-4g: lightness contrast of [text] on [ground], negative for light on dark. */
    private fun apca(text: Int, ground: Int): Double {
        fun y(color: Int): Double {
            fun part(x: Int) = StrictMath.pow((x and 255) / 255.0, 2.4)
            val y = 0.2126729 * part(color shr 16) + 0.7151522 * part(color shr 8) + 0.072175 * part(color)
            return if (y > 0.022) y else y + StrictMath.pow(0.022 - y, 1.414)
        }
        val t = y(text)
        val g = y(ground)
        if (abs(g - t) < 0.0005) return 0.0
        if (g > t) {
            val contrast = (StrictMath.pow(g, 0.56) - StrictMath.pow(t, 0.57)) * 1.14
            return if (contrast < 0.1) 0.0 else (contrast - 0.027) * 100
        }
        val contrast = (StrictMath.pow(g, 0.65) - StrictMath.pow(t, 0.62)) * 1.14
        return if (contrast > -0.1) 0.0 else (contrast + 0.027) * 100
    }
}
