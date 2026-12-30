/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.text

import android.graphics.Color
import androidx.core.graphics.ColorUtils
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CodeColorsTest {
    /** Whatever colour the phone takes from its wallpaper, on paper from white to black, tinted or not. */
    @Test
    fun codeIsReadableInEveryColour() {
        val alike = mutableListOf<String>()
        for (hue in 0 until 360 step 15) for (lightness in listOf(0f, 0.06f, 0.12f, 0.17f, 0.9f, 0.95f, 1f)) {
            val paper = ColorUtils.HSLToColor(floatArrayOf(hue.toFloat(), 0.25f, lightness))
            val accent = ColorUtils.HSLToColor(floatArrayOf(hue.toFloat(), 0.8f, if (lightness < 0.5f) 0.75f else 0.35f))
            val mark = ColorUtils.setAlphaComponent(accent, 0x40)
            val colors = codeColors(paper, accent, mark)
            for ((name, color) in colors) for (behind in listOf(paper, ColorUtils.compositeColors(mark, paper))) {
                val contrast = ColorUtils.calculateContrast(color, behind)
                assertTrue("$name on hue $hue, $lightness: $contrast", contrast >= 4.5)
            }
            val list = colors.toList()
            for (i in list.indices) for (j in 0 until i) {
                val apart = distance(list[i].second, list[j].second)
                if (apart < 12) alike += "${list[i].first} and ${list[j].first} on hue $hue, $lightness: $apart"
            }
        }
        assertEquals("", alike.joinToString("\n"))
    }

    @Test
    fun aColourThatCanBeReadStays() {
        assertEquals(0xFF2458C5.toInt(), readableOn(0xFF2458C5.toInt(), Color.WHITE))
    }

    private fun distance(one: Int, other: Int): Double {
        val (a, b) = listOf(one, other).map { color -> DoubleArray(3).also { ColorUtils.colorToLAB(color, it) } }
        return sqrt((0..2).sumOf { (a[it] - b[it]) * (a[it] - b[it]) })
    }
}
