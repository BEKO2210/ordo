/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.theme.custom

/**
 * A colour by lightness (0..1), chroma and hue in degrees, evenly spaced for the eye (OKLab, Björn Ottosson). The
 * arithmetic is that of Combo Studio (src/color.ts) step by step, so that a catalogue number gives the same pair in
 * both; hence StrictMath, which computes like the browser. No Android types, so it is unit-tested.
 */
class Oklch(val l: Double, val c: Double, val h: Double) {
    /** The nearest sRGB colour, opaque: outside of sRGB only the chroma gives way. */
    fun toColor(): Int {
        val lightness = l.coerceIn(0.0, 1.0)
        var linear = toLinear(lightness, maxOf(0.0, c), h)
        if (!inGamut(linear)) linear = toLinear(lightness, minOf(maxOf(0.0, c), maxChroma(lightness, h)), h)
        fun channel(x: Double) = StrictMath.round(gamma(x.coerceIn(0.0, 1.0)).coerceIn(0.0, 1.0) * 255).toInt()
        return 0xFF shl 24 or (channel(linear[0]) shl 16) or (channel(linear[1]) shl 8) or channel(linear[2])
    }

    companion object {
        fun of(color: Int): Oklch {
            val r = linear((color shr 16 and 255) / 255.0)
            val g = linear((color shr 8 and 255) / 255.0)
            val b = linear((color and 255) / 255.0)
            val l = StrictMath.cbrt(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b)
            val m = StrictMath.cbrt(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b)
            val s = StrictMath.cbrt(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b)
            val y = 0.2104542553 * l + 0.793617785 * m - 0.0040720468 * s
            val u = 1.9779984951 * l - 2.428592205 * m + 0.4505937099 * s
            val v = 0.0259040371 * l + 0.7827717662 * m - 0.808675766 * s
            val c = StrictMath.hypot(u, v)
            return Oklch(y, c, if (c < 1e-4) 0.0 else (StrictMath.atan2(v, u) * 180 / Math.PI + 360) % 360)
        }

        /** The largest chroma sRGB has at this lightness and hue, from a table that fills itself as needed. */
        fun maxChroma(l: Double, h: Double): Double {
            val x = l.coerceIn(0.0, 1.0) * LIGHTNESS_STEPS
            val y = (h % 360 + 360) % 360
            val i = minOf(LIGHTNESS_STEPS - 1, StrictMath.floor(x).toInt())
            val j = minOf(HUE_STEPS - 1, StrictMath.floor(y).toInt())
            val fx = x - i
            val fy = y - j
            val top = tabled(i, j) * (1 - fy) + tabled(i, j + 1) * fy
            val bottom = tabled(i + 1, j) * (1 - fy) + tabled(i + 1, j + 1) * fy
            return maxOf(0.0, top * (1 - fx) + bottom * fx - 0.0005)
        }

        internal fun linear(x: Double): Double =
            if (x <= 0.04045) x / 12.92 else StrictMath.pow((x + 0.055) / 1.055, 2.4)

        private fun gamma(x: Double): Double =
            if (x <= 0.0031308) 12.92 * x else 1.055 * StrictMath.pow(x, 1 / 2.4) - 0.055

        private const val LIGHTNESS_STEPS = 400
        private const val HUE_STEPS = 360
        private const val EPSILON = 1e-6

        // Written by several threads at worst with the same value.
        private val table = FloatArray((LIGHTNESS_STEPS + 1) * (HUE_STEPS + 1)) { Float.NaN }

        private fun tabled(i: Int, j: Int): Double {
            val index = i * (HUE_STEPS + 1) + j
            if (table[index].isNaN()) table[index] = searchMaxChroma(i.toDouble() / LIGHTNESS_STEPS, j.toDouble()).toFloat()
            return table[index].toDouble()
        }

        private fun searchMaxChroma(l: Double, h: Double): Double {
            var low = 0.0
            var high = 0.4
            repeat(22) {
                val middle = (low + high) / 2
                if (inGamut(toLinear(l, middle, h))) low = middle else high = middle
            }
            return low
        }

        private fun inGamut(linear: DoubleArray) = linear.all { it >= -EPSILON && it <= 1 + EPSILON }

        private fun toLinear(l: Double, c: Double, h: Double): DoubleArray {
            val angle = h * Math.PI / 180
            val a = c * StrictMath.cos(angle)
            val b = c * StrictMath.sin(angle)
            fun cube(x: Double) = StrictMath.pow(x, 3.0)
            val x = cube(l + 0.3963377774 * a + 0.2158037573 * b)
            val y = cube(l - 0.1055613458 * a - 0.0638541728 * b)
            val z = cube(l - 0.0894841775 * a - 1.291485548 * b)
            return doubleArrayOf(
                4.0767416621 * x - 3.3077115913 * y + 0.2309699292 * z,
                -1.2684380046 * x + 2.6097574011 * y - 0.3413193965 * z,
                -0.0041960863 * x - 0.7034186147 * y + 1.707614701 * z
            )
        }
    }
}
